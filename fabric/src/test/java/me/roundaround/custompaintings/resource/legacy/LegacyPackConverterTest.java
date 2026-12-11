package me.roundaround.custompaintings.resource.legacy;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.Metadata;
import me.roundaround.custompaintings.resource.file.Pack;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import me.roundaround.custompaintings.testing.TestPacks;
import me.roundaround.custompaintings.util.CustomId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The legacy → current round trip: build a pre-3.0 pack on disk, convert it through the editor's reader and
 * {@code PackWriter}, then read the result back as a current-format pack that points at its source.
 */
public class LegacyPackConverterTest extends BaseMinecraftTest {
  private static final String LEGACY_JSON = """
      {
        "id": "mypack",
        "name": "My Pack",
        "paintings": [ { "id": "foo", "name": "Foo", "artist": "Artist", "height": 2, "width": 3 } ],
        "migrations": [ { "id": "m1", "description": "moved", "pairs": [["a", "b"]] } ]
      }
      """;
  private static final String MCMETA = """
      { "pack": { "pack_format": 6, "description": "Legacy description" } }
      """;
  private static final String TWO_PAINTINGS_JSON = """
      {
        "id": "mypack",
        "name": "My Pack",
        "paintings": [
          { "id": "present", "height": 1, "width": 1 },
          { "id": "missing", "height": 1, "width": 1 }
        ]
      }
      """;

  private static Path writeLegacyPack(Path dir) throws Exception {
    return TestPacks.builder()
        .file("custompaintings.json", LEGACY_JSON)
        .file("pack.mcmeta", MCMETA)
        .png("assets/mypack/textures/painting/foo.png", 4, 4)
        .png("pack.png", 8, 8)
        .writeDirectory(dir.resolve("mypack"));
  }

  private static Path writeTwoPaintingPack(Path dir) throws Exception {
    return TestPacks.builder()
        .file("custompaintings.json", TWO_PAINTINGS_JSON)
        .file("pack.mcmeta", MCMETA)
        .png("assets/mypack/textures/painting/present.png", 2, 2)
        .writeDirectory(dir.resolve("mypack"));
  }

  @Test
  void convertsLegacyPackIntoReadableCurrentPack(@TempDir Path dir) throws Exception {
    Path source = writeLegacyPack(dir.resolve("resourcepacks"));
    String sourceUid = PackReader.readMetadata(source).fileUid().stringValue();

    Path output = dir.resolve("converted").resolve("mypack.zip");
    LegacyPackConvertResult result = LegacyPackConverter.convert(source, output);

    assertEquals(output, result.target());
    assertEquals(List.of(), result.skippedPaintings(), "every painting has an image, so none are left out");
    assertTrue(Files.isRegularFile(output), "a zip archive is written at the output path");

    Metadata reread = PackReader.readMetadata(output);
    assertNotNull(reread);
    assertFalse(reread.isLegacy(), "the converted pack has no pack.mcmeta, so it reads as current-format");

    Pack pack = reread.pack();
    assertEquals(1, pack.format(), "converted packs are written at format 1");
    assertEquals("mypack", pack.id());
    assertEquals("My Pack", pack.name());
    assertEquals("Legacy description", pack.description(), "the mcmeta description carries over");
    assertEquals(sourceUid, pack.sourceLegacyPack(), "the converted pack records its source's file ID");
  }

  @Test
  void keepsPaintingsMigrationsAndImages(@TempDir Path dir) throws Exception {
    Path output = dir.resolve("mypack.zip");
    LegacyPackConverter.convert(writeLegacyPack(dir.resolve("resourcepacks")), output);

    Metadata reread = PackReader.readMetadata(output);
    Pack pack = reread.pack();
    assertEquals(1, pack.paintings().size());
    assertEquals("foo", pack.paintings().getFirst().id());
    assertEquals("Foo", pack.paintings().getFirst().name());
    assertEquals(3, pack.paintings().getFirst().width());
    assertEquals(2, pack.paintings().getFirst().height());
    assertEquals(1, pack.migrations().size());
    assertEquals("m1", pack.migrations().getFirst().id());
    assertEquals(List.of(List.of("a", "b")), pack.migrations().getFirst().pairs());
    assertNotNull(reread.icon(), "the pack icon is carried over");

    HashMap<CustomId, Image> images = PackReader.readPaintingImages(reread);
    assertEquals(4, images.get(new CustomId("mypack", "foo")).width(),
        "painting images move to the current images/ layout");
  }

  @Test
  void leavesOutAndReportsPaintingsWithNoImage(@TempDir Path dir) throws Exception {
    Path output = dir.resolve("mypack.zip");
    LegacyPackConvertResult result = LegacyPackConverter.convert(writeTwoPaintingPack(dir.resolve("resourcepacks")),
        output);

    assertEquals(List.of("missing"), result.skippedPaintings());
    Pack pack = PackReader.readMetadata(output).pack();
    assertEquals(List.of("present"), pack.paintings().stream().map((painting) -> painting.id()).toList());
  }

  @Test
  void keepsPaintingOrderAndBacksUpAnEarlierConversion(@TempDir Path dir) throws Exception {
    TestPacks.PackBuilder builder = TestPacks.builder()
        .file("custompaintings.json", """
            {
              "id": "mypack",
              "name": "My Pack",
              "paintings": [
                { "id": "zulu", "height": 1, "width": 1 },
                { "id": "alpha", "height": 1, "width": 1 },
                { "id": "mike", "height": 1, "width": 1 },
                { "id": "bravo", "height": 1, "width": 1 }
              ]
            }
            """)
        .file("pack.mcmeta", MCMETA);
    for (String id : List.of("zulu", "alpha", "mike", "bravo")) {
      builder.png("assets/mypack/textures/painting/" + id + ".png", 2, 2);
    }
    Path source = builder.writeDirectory(dir.resolve("resourcepacks").resolve("mypack"));
    Path output = dir.resolve("converted").resolve("mypack.zip");

    LegacyPackConverter.convert(source, output);
    byte[] first = Files.readAllBytes(output);
    LegacyPackConverter.convert(source, output);

    assertEquals(
        List.of("zulu", "alpha", "mike", "bravo"),
        PackReader.readMetadata(output).pack().paintings().stream().map((painting) -> painting.id()).toList());
    assertArrayEquals(first, Files.readAllBytes(output.resolveSibling("mypack.zip.bak")),
        "re-converting keeps the earlier output as a .bak");
  }

  @Test
  void scanCountsMissingImagesAndFindsConversionsButNotBackups(@TempDir Path dir) throws Exception {
    Path resourcePacks = dir.resolve("resourcepacks");
    Path source = writeTwoPaintingPack(resourcePacks);
    TestPacks.builder()
        .file("custompaintings.json", "{ \"format\": 1, \"id\": \"current\", \"paintings\": [ { \"id\": \"x\" } ] }")
        .png("images/x.png", 1, 1)
        .writeZip(resourcePacks.resolve("current.zip"));
    Path output = dir.resolve("out");

    List<LegacyPackConverter.Found> before = LegacyPackConverter.scan(resourcePacks, output);
    assertEquals(1, before.size(), "only the legacy pack is listed, not the current-format one");
    assertEquals(source, before.getFirst().path());
    assertEquals(1, before.getFirst().missingImages());
    assertFalse(before.getFirst().isConverted(), "the output folder doesn't exist yet");

    Path converted = output.resolve("mypack.zip");
    LegacyPackConverter.convert(source, converted);
    LegacyPackConverter.convert(source, converted);
    assertTrue(Files.exists(output.resolve("mypack.zip.bak")));

    List<LegacyPackConverter.Found> after = LegacyPackConverter.scan(resourcePacks, output);
    assertEquals(converted, after.getFirst().converted(), "matched by sourceLegacyPack; the .bak is skipped");
    assertNotNull(after.getFirst().convertedAt());
  }

  @Test
  void outputPathNumbersAroundOtherPacks(@TempDir Path dir) throws Exception {
    Path zipSource = Files.createFile(dir.resolve("Famous.zip"));
    Path folderSource = Files.createDirectories(dir.resolve("Folder.pack"));
    Path out = Files.createDirectories(dir.resolve("out"));

    assertEquals(out.resolve("Famous.zip"), LegacyPackConverter.outputPath(out, zipSource));
    assertEquals(out.resolve("Folder.pack.zip"), LegacyPackConverter.outputPath(out, folderSource));

    Files.createFile(out.resolve("Famous.zip"));
    Files.createFile(out.resolve("Famous_2.zip"));
    assertEquals(out.resolve("Famous_3.zip"), LegacyPackConverter.outputPath(out, zipSource));
  }

  @Test
  void findConvertedIgnoresFolderWithoutOne(@TempDir Path dir) {
    assertTrue(LegacyPackConverter.findConverted(dir.resolve("absent")).isEmpty());
    assertNull(LegacyPackConverter.findConverted(dir).get("anything"));
  }
}
