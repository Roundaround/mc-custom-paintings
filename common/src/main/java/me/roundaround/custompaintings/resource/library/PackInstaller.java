package me.roundaround.custompaintings.resource.library;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.resource.file.Pack;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.resource.file.Painting;

/**
 * Copies packs between folders by pack ID: a folder never ends up with two packs sharing one, so a copy
 * replaces whatever pack has its ID there, keeping a backup. Used for the library and for worlds alike.
 */
public final class PackInstaller {
  /** Above this, installing warns that the pack has to reach every player who joins. */
  public static final long LARGE_PACK_BYTES = 50L * 1024 * 1024;

  /** Where a copy will go, and the packs with the same ID it replaces. */
  public record Placement(Path target, List<Path> replaced) {
    public boolean replaces() {
      return !this.replaced.isEmpty();
    }
  }

  public enum State {
    NOT_INSTALLED,
    SAME,
    SOURCE_NEWER,
    COPY_NEWER
  }

  /**
   * How a folder's copy of a pack compares with the source: {@code copy} is null when it has none, and
   * {@code dropped} counts the copy's paintings the source no longer has.
   */
  public record Comparison(State state, @Nullable Path copy, int dropped) {
  }

  public static Placement plan(Path source, String packId, Path dir) throws IOException {
    List<Path> sameId = findById(dir, packId);
    String name = source.getFileName().toString();
    Path target = dir.resolve(name);
    if (Files.exists(target, LinkOption.NOFOLLOW_LINKS) && !sameId.contains(target)) {
      target = freePath(dir, name, Files.isDirectory(source));
    }
    return new Placement(target, sameId);
  }

  /** Copies the pack at {@code source} into {@code dir}, replacing any pack there with its ID. */
  public static Path place(Path source, Path dir) throws IOException {
    Pack pack = PackReader.readPack(source);
    if (pack.id() == null || pack.id().isBlank()) {
      throw new IOException("The pack has no ID");
    }
    Files.createDirectories(dir);
    Placement placement = plan(source, pack.id(), dir);
    PackWriter.copyReplacing(source, placement.target(), true);
    for (Path replaced : placement.replaced()) {
      if (!replaced.equals(placement.target())) {
        PackWriter.retire(replaced);
      }
    }
    return placement.target();
  }

  /** {@code <name>_2.zip}, {@code <name>_3.zip} and so on, or the same without .zip for a folder. */
  public static Path freePath(Path dir, String fileName, boolean folder) {
    String base = fileName;
    String extension = "";
    if (!folder && fileName.toLowerCase(Locale.ROOT).endsWith(".zip")) {
      base = fileName.substring(0, fileName.length() - 4);
      extension = fileName.substring(fileName.length() - 4);
    }
    Path target = dir.resolve(fileName);
    for (int i = 2; Files.exists(target, LinkOption.NOFOLLOW_LINKS); i++) {
      target = dir.resolve(base + "_" + i + extension);
    }
    return target;
  }

  /** The packs in {@code dir} with this ID, in file name order. */
  public static List<Path> findById(Path dir, String packId) {
    ArrayList<Path> found = new ArrayList<>();
    for (Path path : candidates(dir)) {
      String id = PackIds.read(path);
      if (packId.equals(id)) {
        found.add(path);
      }
    }
    return found;
  }

  public static Comparison compare(Path source, String packId, Path dir) throws IOException {
    List<Path> copies = findById(dir, packId);
    if (copies.isEmpty()) {
      return new Comparison(State.NOT_INSTALLED, null, 0);
    }
    Path copy = copies.getFirst();
    int dropped = droppedPaintings(source, copy);
    if (contentHash(source).equals(contentHash(copy))) {
      return new Comparison(State.SAME, copy, dropped);
    }
    State state = lastModified(source) >= lastModified(copy) ? State.SOURCE_NEWER : State.COPY_NEWER;
    return new Comparison(state, copy, dropped);
  }

  /** How many of {@code replaced}'s paintings {@code source} doesn't have. */
  public static int droppedPaintings(Path source, Path replaced) throws IOException {
    Set<String> kept = PackReader.readPack(source).paintings().stream().map(Painting::id).collect(Collectors.toSet());
    return (int) PackReader.readPack(replaced).paintings().stream()
        .map(Painting::id)
        .filter(Objects::nonNull)
        .filter((id) -> !kept.contains(id))
        .count();
  }

  /**
   * A hash of a pack's files, their paths and bytes, so a .zip and a folder with the same files match and
   * a re-zipped pack with nothing changed matches its old self.
   */
  public static String contentHash(Path pack) throws IOException {
    MessageDigest digest = sha256();
    if (Files.isDirectory(pack, LinkOption.NOFOLLOW_LINKS)) {
      TreeMap<String, Path> files = new TreeMap<>();
      try (Stream<Path> walk = Files.walk(pack)) {
        walk.filter(Files::isRegularFile)
            .forEach((file) -> files.put(pack.relativize(file).toString().replace('\\', '/'), file));
      }
      for (var entry : files.entrySet()) {
        hashEntry(digest, entry.getKey(), Files.readAllBytes(entry.getValue()));
      }
    } else {
      try (ZipFile zip = new ZipFile(pack.toFile())) {
        TreeMap<String, ZipEntry> entries = new TreeMap<>();
        zip.stream().filter((entry) -> !entry.isDirectory()).forEach((entry) -> entries.put(entry.getName(), entry));
        for (var entry : entries.entrySet()) {
          try (InputStream in = zip.getInputStream(entry.getValue())) {
            hashEntry(digest, entry.getKey(), in.readAllBytes());
          }
        }
      }
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  /** A .zip's own time, or a folder's newest file. */
  public static long lastModified(Path pack) throws IOException {
    if (!Files.isDirectory(pack, LinkOption.NOFOLLOW_LINKS)) {
      return Files.getLastModifiedTime(pack).toMillis();
    }
    try (Stream<Path> walk = Files.walk(pack)) {
      long newest = 0;
      for (Path file : walk.filter(Files::isRegularFile).toList()) {
        newest = Math.max(newest, Files.getLastModifiedTime(file).toMillis());
      }
      return newest;
    }
  }

  public static List<Path> candidates(Path dir) {
    ArrayList<Path> paths = new ArrayList<>();
    if (!Files.isDirectory(dir)) {
      return paths;
    }
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
      for (Path path : stream) {
        if (PackReader.isPackCandidate(path)) {
          paths.add(path);
        }
      }
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't list packs in {}", dir, e);
    }
    paths.sort(null);
    return paths;
  }

  private static void hashEntry(MessageDigest digest, String name, byte[] bytes) {
    byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
    digest.update(ByteBuffer.allocate(4).putInt(nameBytes.length).array());
    digest.update(nameBytes);
    digest.update(ByteBuffer.allocate(8).putLong(bytes.length).array());
    digest.update(bytes);
  }

  private static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private PackInstaller() {
  }
}
