package me.roundaround.custompaintings.resource.file;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import me.roundaround.custompaintings.resource.file.PackWriter.Format;
import me.roundaround.custompaintings.resource.file.PackWriter.ImageFile;
import me.roundaround.custompaintings.resource.file.json.CustomPaintingsJson;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import me.roundaround.custompaintings.testing.TestPacks;
import me.roundaround.custompaintings.util.CustomId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class PackWriterTest extends BaseMinecraftTest {
  private static final Migration MIGRATION = new Migration("m1", "Renamed", List.of(List.of("old:a", "mypack:b")));

  private static CustomPaintingsJson json(String... paintingIds) {
    List<Painting> paintings = java.util.Arrays.stream(paintingIds)
        .map((id) -> new Painting(id, id.toUpperCase(), "Artist", 1, 2))
        .toList();
    return new CustomPaintingsJson(1, "mypack", "My Pack", "Described", null, paintings, List.of(MIGRATION));
  }

  private static ImageFile image(int width, int height, int argb) throws IOException {
    byte[] png = TestPacks.pngBytes(width, height, argb);
    return new ImageFile(Image.read(png), png);
  }

  private static Map<String, ImageFile> images(Object... idsAndImages) {
    HashMap<String, ImageFile> images = new HashMap<>();
    for (int i = 0; i < idsAndImages.length; i += 2) {
      images.put((String) idsAndImages[i], (ImageFile) idsAndImages[i + 1]);
    }
    return images;
  }

  @Test
  void zipRoundTripsThroughPackReader(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack.zip");
    ImageFile zebra = image(4, 2, 0xFF102030);
    ImageFile apple = image(2, 4, 0xFF405060);
    ImageFile icon = image(8, 8, 0xFF708090);

    PackWriter.write(target, Format.ZIP, json("zebra", "apple"), icon, images("zebra", zebra, "apple", apple));

    Metadata metadata = PackReader.readMetadata(target);
    assertNotNull(metadata);
    assertFalse(metadata.isLegacy());
    assertEquals("mypack", metadata.pack().id());
    assertEquals("Described", metadata.pack().description());
    assertEquals(List.of("zebra", "apple"), metadata.pack().paintings().stream().map(Painting::id).toList(),
        "paintings keep their order");
    assertEquals(List.of(MIGRATION), metadata.pack().migrations());
    assertEquals(icon.image(), metadata.icon());

    HashMap<CustomId, Image> read = PackReader.readPaintingImages(metadata);
    assertEquals(zebra.image(), read.get(new CustomId("mypack", "zebra")));
    assertEquals(apple.image(), read.get(new CustomId("mypack", "apple")));

    try (ZipFile zip = new ZipFile(target.toFile())) {
      List<String> names = Collections.list(zip.entries()).stream().map(ZipEntry::getName).toList();
      assertEquals(List.of("custompaintings.json", "icon.png", "images/zebra.png", "images/apple.png"), names);
    }
    assertFalse(Files.exists(dir.resolve("mypack.zip.tmp")));
    assertFalse(Files.exists(dir.resolve("mypack.zip.bak")), "a new file has nothing to back up");
  }

  @Test
  void writesSuppliedPngBytesUnchanged(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack.zip");
    ImageFile original = image(3, 3, 0xFFABCDEF);

    PackWriter.write(target, Format.ZIP, json("a"), null, images("a", original));

    PackReader.ImageFiles files = PackReader.readImageFiles(PackReader.readMetadata(target));
    assertArrayEquals(original.png(), files.paintings().get("a"));
    assertNull(files.icon());
  }

  @Test
  void encodesImagesWithoutSourceBytes(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack.zip");
    Image inverted = image(2, 2, 0xFF000000).image().apply(Image.Operation.invert());

    PackWriter.write(target, Format.ZIP, json("a"), null, Map.of("a", ImageFile.of(inverted)));

    Metadata metadata = PackReader.readMetadata(target);
    assertEquals(inverted, PackReader.readPaintingImages(metadata).get(new CustomId("mypack", "a")));
  }

  @Test
  void zipKeepsThePreviousFileAsBackup(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack.zip");
    PackWriter.write(target, Format.ZIP, json("first"), null, images("first", image(1, 1, 0xFF000000)));
    byte[] before = Files.readAllBytes(target);

    PackWriter.write(target, Format.ZIP, json("second"), null, images("second", image(1, 1, 0xFFFFFFFF)));

    assertArrayEquals(before, Files.readAllBytes(dir.resolve("mypack.zip.bak")));
    assertEquals(List.of("second"), PackReader.readMetadata(target).pack().paintings().stream()
        .map(Painting::id).toList());
  }

  @Test
  void paintingsWithoutImagesAreWrittenWithoutAnImageEntry(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack.zip");
    PackWriter.write(target, Format.ZIP, json("has", "lacks"), null, images("has", image(1, 1, 0xFF000000)));

    Metadata metadata = PackReader.readMetadata(target);
    assertEquals(2, metadata.pack().paintings().size());
    assertEquals(1, PackReader.readPaintingImages(metadata).size());
  }

  @Test
  void folderReplacesOwnFilesAndLeavesOthersAlone(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack");
    Files.createDirectories(target.resolve(".git"));
    Files.writeString(target.resolve(".git").resolve("HEAD"), "ref: refs/heads/main");
    Files.writeString(target.resolve("README.md"), "notes");

    PackWriter.write(target, Format.FOLDER, json("keep", "drop"), image(8, 8, 0xFF112233),
        images("keep", image(2, 2, 0xFF000000), "drop", image(2, 2, 0xFFFFFFFF)));
    assertTrue(Files.exists(target.resolve("images").resolve("drop.png")));

    PackWriter.write(target, Format.FOLDER, json("keep"), null, images("keep", image(2, 2, 0xFF000000)));

    assertTrue(Files.exists(target.resolve("images").resolve("keep.png")));
    assertFalse(Files.exists(target.resolve("images").resolve("drop.png")), "removed paintings lose their image");
    assertFalse(Files.exists(target.resolve("icon.png")), "a removed icon is deleted");
    assertEquals("notes", Files.readString(target.resolve("README.md")));
    assertEquals("ref: refs/heads/main", Files.readString(target.resolve(".git").resolve("HEAD")));
    try (var files = Files.walk(target)) {
      assertTrue(files.noneMatch((path) -> path.getFileName().toString().endsWith(".tmp")));
    }

    Metadata metadata = PackReader.readMetadata(target);
    assertEquals(List.of("keep"), metadata.pack().paintings().stream().map(Painting::id).toList());
    assertNull(metadata.icon());
  }

  @Test
  void folderKeepsAnExistingPackPngAsTheIcon(@TempDir Path dir) throws IOException {
    Path target = TestPacks.builder()
        .file("custompaintings.json", "{}")
        .png("pack.png", 4, 4)
        .writeDirectory(dir.resolve("mypack"));
    ImageFile icon = image(8, 8, 0xFF445566);

    PackWriter.write(target, Format.FOLDER, json("a"), icon, images("a", image(1, 1, 0xFF000000)));

    assertFalse(Files.exists(target.resolve("icon.png")));
    assertEquals(icon.image(), PackReader.readMetadata(target).icon());
  }

  @Test
  void unchangedFolderFilesAreNotRewritten(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack");
    Map<String, ImageFile> images = images("a", image(2, 2, 0xFF000000));
    PackWriter.write(target, Format.FOLDER, json("a"), null, images);
    Path png = target.resolve("images").resolve("a.png");
    Files.setLastModifiedTime(png, java.nio.file.attribute.FileTime.fromMillis(0));

    PackWriter.write(target, Format.FOLDER, json("a"), null, images);

    assertEquals(0, Files.getLastModifiedTime(png).toMillis());
  }

  @Test
  void replacingAPackLeavesNothingOfIt(@TempDir Path dir) throws IOException {
    Path folder = dir.resolve("mypack");
    PackWriter.write(folder, Format.FOLDER, json("a"), null, images("a", image(16, 32, 0xFF102030)));
    Files.writeString(folder.resolve("notes.txt"), "kept by a plain folder write");

    PackWriter.writeReplacing(folder, Format.FOLDER, json("a"), null, images("a", image(16, 32, 0xFF405060)), false);

    assertFalse(Files.exists(folder.resolve("notes.txt")), "nothing of the replaced pack is left");
    assertTrue(Files.exists(folder.resolve("custompaintings.json")));
    assertEquals(List.of("mypack"), names(dir), "no staged or set-aside copies are left behind");
  }

  @Test
  void aReplacedFolderIsBackedUpAsAZipThatNeverLoads(@TempDir Path dir) throws IOException {
    Path folder = dir.resolve("mypack");
    PackWriter.write(folder, Format.FOLDER, json("a"), null, images("a", image(16, 32, 0xFF102030)));
    Files.writeString(folder.resolve("notes.txt"), "old");

    PackWriter.writeReplacing(folder, Format.FOLDER, json("a"), null, images("a", image(16, 32, 0xFF405060)), true);

    Path backup = dir.resolve("mypack.bak");
    assertEquals(List.of("mypack", "mypack.bak"), names(dir));
    assertFalse(PackReader.isPackCandidate(backup), "the backup never loads as a second pack");
    try (ZipFile zip = new ZipFile(backup.toFile())) {
      assertNotNull(zip.getEntry("notes.txt"));
      assertNotNull(zip.getEntry("custompaintings.json"));
      assertNotNull(zip.getEntry("images/a.png"));
    }
  }

  @Test
  void aReplacedZipIsBackedUpBesideIt(@TempDir Path dir) throws IOException {
    Path zip = dir.resolve("mypack.zip");
    PackWriter.write(zip, Format.ZIP, json("a"), null, images("a", image(16, 32, 0xFF102030)));
    byte[] old = Files.readAllBytes(zip);

    PackWriter.writeReplacing(zip, Format.ZIP, json("a"), null, images("a", image(16, 32, 0xFF405060)), true);

    assertEquals(List.of("mypack.zip", "mypack.zip.bak"), names(dir));
    assertArrayEquals(old, Files.readAllBytes(dir.resolve("mypack.zip.bak")));
  }

  @Test
  void aFailedReplaceLeavesTheOldPackAlone(@TempDir Path dir) throws IOException {
    Path folder = dir.resolve("mypack");
    PackWriter.write(folder, Format.FOLDER, json("a"), null, images("a", image(16, 32, 0xFF102030)));

    assertThrows(IOException.class, () -> PackWriter.writeReplacing(folder, Format.FOLDER, json("../escape"), null,
        Map.of(), false));

    assertTrue(Files.exists(folder.resolve("custompaintings.json")));
    assertEquals(List.of("mypack"), names(dir));
  }

  private static List<String> names(Path dir) throws IOException {
    try (var stream = Files.list(dir)) {
      return stream.map((path) -> path.getFileName().toString()).sorted().toList();
    }
  }

  @Test
  void rejectsPaintingIdsThatAreNotFileNames(@TempDir Path dir) {
    Path target = dir.resolve("mypack.zip");
    for (String id : List.of("../escape", "a/b", "a\\b", "..", "what?")) {
      assertThrows(IOException.class,
          () -> PackWriter.write(target, Format.ZIP, json(id), null, Map.of()), id);
    }
    assertFalse(Files.exists(target));
    assertFalse(Files.exists(dir.resolve("mypack.zip.tmp")));
  }

  @Test
  void packCandidatesAreFoldersAndZips(@TempDir Path dir) throws IOException {
    Files.createDirectories(dir.resolve("folderpack"));
    Files.createDirectories(dir.resolve(".hidden"));
    for (String name : List.of("pack.zip", "SHOUT.ZIP", "pack.zip.bak", "pack.zip.tmp", "pack.zip_old",
        ".DS_Store", "desktop.ini")) {
      Files.writeString(dir.resolve(name), "");
    }

    assertTrue(PackReader.isPackCandidate(dir.resolve("folderpack")));
    assertTrue(PackReader.isPackCandidate(dir.resolve("pack.zip")));
    assertTrue(PackReader.isPackCandidate(dir.resolve("SHOUT.ZIP")));
    for (String name : List.of(".hidden", "pack.zip.bak", "pack.zip.tmp", "pack.zip_old", ".DS_Store",
        "desktop.ini")) {
      assertFalse(PackReader.isPackCandidate(dir.resolve(name)), name);
    }
  }
}
