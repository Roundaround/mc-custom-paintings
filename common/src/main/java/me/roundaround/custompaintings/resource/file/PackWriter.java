package me.roundaround.custompaintings.resource.file;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.imageio.ImageIO;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.resource.file.json.CustomPaintingsJson;

/**
 * Writes a pack in the current format, as a .zip or a folder. Every pack the mod writes goes through
 * here, so entry names always use {@code /} and a failed write never leaves a half-written pack.
 */
public final class PackWriter {
  public static final String CUSTOMPAINTINGS_JSON = "custompaintings.json";
  public static final String ICON_PNG = "icon.png";
  public static final String PACK_PNG = "pack.png";
  public static final String IMAGES_DIR = "images";
  public static final String EDITOR_DIR = "editor";
  public static final String ORIGINALS_DIR = "originals";
  public static final String BACKUP_SUFFIX = ".bak";
  public static final String TEMP_SUFFIX = ".tmp";
  public static final String REPLACED_SUFFIX = ".replaced";
  private static final int RENAME_ATTEMPTS = 10;

  public enum Format {
    ZIP,
    FOLDER;

    public static Format of(Path path) {
      return Files.isDirectory(path) ? FOLDER : ZIP;
    }
  }

  /**
   * An image to write. {@code png}, when set, holds the exact bytes the image was read from, and is
   * written as is instead of re-encoding the image.
   */
  public record ImageFile(Image image, byte @Nullable [] png) {
    public static ImageFile of(Image image) {
      return new ImageFile(image, null);
    }

    public byte[] bytes() throws IOException {
      return this.png != null ? this.png : encode(this.image);
    }
  }

  /**
   * Writes {@code json}, the icon and one {@code images/<id>.png} per painting in {@code images}.
   * <ul>
   *   <li>Zip: writes {@code <name>.tmp} beside the target, copies an existing target to
   *   {@code <name>.bak}, then moves the new file over it.</li>
   *   <li>Folder: replaces each file in place through a temporary file, leaves files it doesn't own
   *   alone, and deletes {@code images/*.png} that no painting uses any more.</li>
   * </ul>
   */
  public static void write(
      Path target,
      Format format,
      CustomPaintingsJson json,
      @Nullable ImageFile icon,
      Map<String, ImageFile> images) throws IOException {
    write(target, format, json, icon, images, Map.of());
  }

  /**
   * As {@link #write(Path, Format, CustomPaintingsJson, ImageFile, Map)}, plus {@code originals}: the
   * images project information keeps, one {@code editor/originals/<id>.png} per painting in it.
   */
  public static void write(
      Path target,
      Format format,
      CustomPaintingsJson json,
      @Nullable ImageFile icon,
      Map<String, ImageFile> images,
      Map<String, ImageFile> originals) throws IOException {
    checkFileNames(json);
    switch (format) {
      case ZIP -> writeZip(target, json, icon, images, originals);
      case FOLDER -> writeFolder(target, json, icon, images, originals);
    }
  }

  /**
   * Writes the pack to {@code target}, replacing whatever pack is already there outright: nothing of it
   * is left behind except, when {@code keepBackup}, a backup beside it that the packs folder never loads
   * ({@code <name>.zip.bak} for a .zip, the folder zipped into {@code <name>.bak}). The new pack is
   * written first under a hidden name, then the old one is moved aside and the new one moved into place;
   * if either step fails, the old pack is put back.
   */
  public static void writeReplacing(
      Path target,
      Format format,
      CustomPaintingsJson json,
      @Nullable ImageFile icon,
      Map<String, ImageFile> images,
      boolean keepBackup) throws IOException {
    writeReplacing(target, format, json, icon, images, Map.of(), keepBackup);
  }

  public static void writeReplacing(
      Path target,
      Format format,
      CustomPaintingsJson json,
      @Nullable ImageFile icon,
      Map<String, ImageFile> images,
      Map<String, ImageFile> originals,
      boolean keepBackup) throws IOException {
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      write(target, format, json, icon, images, originals);
      return;
    }

    Path staged = hiddenSibling(target, TEMP_SUFFIX);
    deleteTree(staged);
    try {
      write(staged, format, json, icon, images, originals);
    } catch (IOException | RuntimeException e) {
      deleteTree(staged);
      throw e;
    }

    swapIn(staged, target, keepBackup);
  }

  /**
   * Copies the pack at {@code source} to {@code target} byte for byte, replacing whatever is there the way
   * {@link #writeReplacing} does. The copy is made under a hidden name first, so a half-copied pack is
   * never loaded.
   */
  public static void copyReplacing(Path source, Path target, boolean keepBackup) throws IOException {
    Path staged = hiddenSibling(target, TEMP_SUFFIX);
    deleteTree(staged);
    try {
      copyTree(source, staged);
    } catch (IOException | RuntimeException e) {
      deleteTree(staged);
      throw e;
    }
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      try {
        rename(staged, target);
      } catch (IOException | RuntimeException e) {
        deleteTree(staged);
        throw e;
      }
      return;
    }
    swapIn(staged, target, keepBackup);
  }

  /** Backs a pack up beside itself, the way a replaced pack is, then deletes it. */
  public static void retire(Path pack) throws IOException {
    if (!Files.exists(pack, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    backUp(pack, pack);
    deleteTree(pack);
  }

  private static void swapIn(Path staged, Path target, boolean keepBackup) throws IOException {
    Path aside = hiddenSibling(target, REPLACED_SUFFIX);
    deleteTree(aside);
    rename(target, aside);
    try {
      rename(staged, target);
    } catch (IOException | RuntimeException e) {
      try {
        rename(aside, target);
      } catch (IOException restoreError) {
        e.addSuppressed(restoreError);
      }
      deleteTree(staged);
      throw e;
    }

    try {
      if (keepBackup) {
        backUp(aside, target);
      }
      deleteTree(aside);
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't back up or delete the replaced pack at {}", aside, e);
    }
  }

  private static void copyTree(Path source, Path target) throws IOException {
    if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
      Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
      return;
    }
    try (Stream<Path> walk = Files.walk(source)) {
      for (Path entry : walk.sorted().toList()) {
        Path copy = target.resolve(source.relativize(entry).toString());
        if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
          Files.createDirectories(copy);
        } else if (Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
          Files.copy(entry, copy, StandardCopyOption.COPY_ATTRIBUTES);
        }
      }
    }
  }

  /** Where a replaced pack is backed up: {@code <name>.zip.bak}, or {@code <name>.bak} for a folder. */
  public static Path backupPathFor(Path target) {
    return Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)
        ? target.resolveSibling(target.getFileName() + ".bak")
        : backupPath(target);
  }

  private static void backUp(Path replaced, Path target) throws IOException {
    if (!Files.isDirectory(replaced, LinkOption.NOFOLLOW_LINKS)) {
      Files.copy(replaced, backupPath(target), StandardCopyOption.REPLACE_EXISTING);
      return;
    }
    Path backup = target.resolveSibling(target.getFileName() + ".bak");
    try (OutputStream out = Files.newOutputStream(backup);
        ZipOutputStream zip = new ZipOutputStream(out);
        Stream<Path> walk = Files.walk(replaced)) {
      for (Path file : walk.filter(Files::isRegularFile).sorted().toList()) {
        zip.putNextEntry(new ZipEntry(replaced.relativize(file).toString().replace('\\', '/')));
        Files.copy(file, zip);
        zip.closeEntry();
      }
    }
  }

  public static byte[] encode(Image image) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    if (!ImageIO.write(image.toBufferedImage(), "png", out)) {
      throw new IOException("No PNG writer available");
    }
    return out.toByteArray();
  }

  public static Path backupPath(Path target) {
    return target.resolveSibling(target.getFileName() + BACKUP_SUFFIX);
  }

  private static void writeZip(
      Path target,
      CustomPaintingsJson json,
      @Nullable ImageFile icon,
      Map<String, ImageFile> images,
      Map<String, ImageFile> originals) throws IOException {
    if (Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
      throw new IOException("A folder already exists at " + target);
    }
    Files.createDirectories(target.toAbsolutePath().getParent());

    Path temp = target.resolveSibling(target.getFileName() + TEMP_SUFFIX);
    try (OutputStream out = Files.newOutputStream(temp); ZipOutputStream zip = new ZipOutputStream(out)) {
      putEntry(zip, CUSTOMPAINTINGS_JSON, jsonBytes(json));
      if (icon != null && !icon.image().isEmpty()) {
        putEntry(zip, ICON_PNG, icon.bytes());
      }
      for (Painting painting : json.paintings()) {
        ImageFile image = images.get(painting.id());
        if (image != null && !image.image().isEmpty()) {
          putEntry(zip, imagePath(painting.id()), image.bytes());
        }
      }
      for (Painting painting : json.paintings()) {
        ImageFile original = originals.get(painting.id());
        if (original != null && !original.image().isEmpty()) {
          putEntry(zip, originalPath(painting.id()), original.bytes());
        }
      }
    } catch (IOException | RuntimeException e) {
      Files.deleteIfExists(temp);
      throw e;
    }

    if (Files.exists(target)) {
      Files.copy(target, backupPath(target), StandardCopyOption.REPLACE_EXISTING);
    }
    moveReplacing(temp, target);
  }

  private static void writeFolder(
      Path target,
      CustomPaintingsJson json,
      @Nullable ImageFile icon,
      Map<String, ImageFile> images,
      Map<String, ImageFile> originals) throws IOException {
    if (Files.exists(target) && !Files.isDirectory(target)) {
      throw new IOException("A file already exists at " + target);
    }
    Path imagesDir = target.resolve(IMAGES_DIR);
    Files.createDirectories(imagesDir);

    writeFile(target.resolve(CUSTOMPAINTINGS_JSON), jsonBytes(json));

    // The reader prefers pack.png, so a folder that already has one keeps using it.
    Path iconPath = target.resolve(Files.exists(target.resolve(PACK_PNG)) ? PACK_PNG : ICON_PNG);
    if (icon != null && !icon.image().isEmpty()) {
      writeFile(iconPath, icon.bytes());
    } else {
      Files.deleteIfExists(target.resolve(PACK_PNG));
      Files.deleteIfExists(target.resolve(ICON_PNG));
    }

    Set<String> written = new HashSet<>();
    for (Painting painting : json.paintings()) {
      ImageFile image = images.get(painting.id());
      if (image != null && !image.image().isEmpty()) {
        String fileName = painting.id() + ".png";
        writeFile(imagesDir.resolve(fileName), image.bytes());
        written.add(fileName);
      }
    }

    try (DirectoryStream<Path> stream = Files.newDirectoryStream(imagesDir, "*.png")) {
      for (Path file : stream) {
        if (!written.contains(file.getFileName().toString())) {
          Files.delete(file);
        }
      }
    }

    Path editorDir = target.resolve(EDITOR_DIR);
    Path originalsDir = editorDir.resolve(ORIGINALS_DIR);
    Set<String> writtenOriginals = new HashSet<>();
    for (Painting painting : json.paintings()) {
      ImageFile original = originals.get(painting.id());
      if (original != null && !original.image().isEmpty()) {
        Files.createDirectories(originalsDir);
        String fileName = painting.id() + ".png";
        writeFile(originalsDir.resolve(fileName), original.bytes());
        writtenOriginals.add(fileName);
      }
    }
    if (Files.isDirectory(originalsDir)) {
      try (DirectoryStream<Path> stream = Files.newDirectoryStream(originalsDir, "*.png")) {
        for (Path file : stream) {
          if (!writtenOriginals.contains(file.getFileName().toString())) {
            Files.delete(file);
          }
        }
      }
      deleteIfEmpty(originalsDir);
      deleteIfEmpty(editorDir);
    }
  }

  private static void deleteIfEmpty(Path dir) throws IOException {
    try (Stream<Path> entries = Files.list(dir)) {
      if (entries.findAny().isEmpty()) {
        Files.delete(dir);
      }
    }
  }

  private static String imagePath(String paintingId) {
    return IMAGES_DIR + "/" + paintingId + ".png";
  }

  public static String originalPath(String paintingId) {
    return EDITOR_DIR + "/" + ORIGINALS_DIR + "/" + paintingId + ".png";
  }

  private static void checkFileNames(CustomPaintingsJson json) throws IOException {
    for (Painting painting : json.paintings()) {
      if (!isSafeFileName(painting.id())) {
        throw new IOException("Painting ID \"" + painting.id() + "\" can't be used as a file name");
      }
    }
  }

  public static boolean isSafeFileName(String name) {
    return name != null
        && !name.isEmpty()
        && !name.equals(".")
        && !name.equals("..")
        && name.chars().noneMatch((c) -> c < 0x20 || "/\\*?<>|:\"".indexOf(c) >= 0);
  }

  private static byte[] jsonBytes(CustomPaintingsJson json) {
    return CustomPaintingsMod.GSON.toJson(json, CustomPaintingsJson.class).getBytes(StandardCharsets.UTF_8);
  }

  private static void putEntry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
    zip.putNextEntry(new ZipEntry(name));
    zip.write(bytes);
    zip.closeEntry();
  }

  private static void writeFile(Path file, byte[] bytes) throws IOException {
    // Leaving an unchanged file untouched keeps version control quiet for folder packs.
    if (Files.isRegularFile(file) && Arrays.equals(Files.readAllBytes(file), bytes)) {
      return;
    }
    Path temp = file.resolveSibling(file.getFileName() + TEMP_SUFFIX);
    try {
      Files.write(temp, bytes);
    } catch (IOException e) {
      Files.deleteIfExists(temp);
      throw e;
    }
    moveReplacing(temp, file);
  }

  // A leading dot keeps it out of the world's pack loading while it exists.
  private static Path hiddenSibling(Path path, String suffix) {
    return path.resolveSibling("." + path.getFileName() + suffix);
  }

  /** Deletes a pack, a folder with everything in it or a single file; nothing when it isn't there. */
  public static void delete(Path path) throws IOException {
    deleteTree(path);
  }

  private static void deleteTree(Path path) throws IOException {
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
      try (Stream<Path> walk = Files.walk(path)) {
        for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) {
          Files.delete(entry);
        }
      }
    } else {
      Files.delete(path);
    }
  }

  // Windows refuses to rename a folder while a virus scanner still holds a file just written into it.
  private static void rename(Path from, Path to) throws IOException {
    for (int attempt = 1; ; attempt++) {
      try {
        Files.move(from, to);
        return;
      } catch (AccessDeniedException e) {
        if (attempt == RENAME_ATTEMPTS) {
          throw e;
        }
        try {
          Thread.sleep(50L * attempt);
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw e;
        }
      }
    }
  }

  private static void moveReplacing(Path source, Path target) throws IOException {
    try {
      Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private PackWriter() {
  }
}
