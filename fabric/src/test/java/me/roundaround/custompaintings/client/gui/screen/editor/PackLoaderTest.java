package me.roundaround.custompaintings.client.gui.screen.editor;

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
import java.util.List;

import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import me.roundaround.custompaintings.testing.TestPacks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class PackLoaderTest extends BaseMinecraftTest {
  private static final String JSON = """
      {
        "format": 1,
        "id": "mypack",
        "name": "My Pack",
        "description": "Described",
        "paintings": [
          { "id": "foo", "name": "Foo", "artist": "A", "height": 2, "width": 3 },
          { "id": "gone", "height": 1, "width": 1 }
        ],
        "migrations": [ { "id": "m1", "description": "moved", "pairs": [["old:a", "mypack:foo"]] } ]
      }
      """;

  @Test
  void loadsEverythingSaveNeeds(@TempDir Path dir) throws IOException {
    byte[] foo = TestPacks.pngBytes(6, 4, 0xFF336699);
    byte[] icon = TestPacks.pngBytes(8, 8, 0xFF996633);
    Path pack = TestPacks.builder()
        .file("custompaintings.json", JSON)
        .file("images/foo.png", foo)
        .file("icon.png", icon)
        .writeZip(dir.resolve("mypack.zip"));

    PackLoader.Loaded loaded = PackLoader.load(pack);
    PackData data = loaded.pack();

    assertEquals(PackWriter.Format.ZIP, loaded.location().format());
    assertFalse(loaded.location().legacy());
    assertEquals("Described", data.description());
    assertEquals(List.of(new Migration("m1", "moved", List.of(List.of("old:a", "mypack:foo")))), data.migrations());
    assertArrayEquals(icon, data.iconPng());

    PackData.Painting first = data.paintings().getFirst();
    assertEquals(3, first.blockWidth());
    assertEquals(2, first.blockHeight());
    assertArrayEquals(foo, first.png(), "the original bytes are kept for a byte-for-byte save");
    assertNull(data.paintings().get(1).image(), "a painting whose image is missing is kept, without one");
  }

  @Test
  void saveThenLoadGivesTheSamePack(@TempDir Path dir) throws IOException {
    Path source = TestPacks.builder()
        .file("custompaintings.json", JSON)
        .file("images/foo.png", TestPacks.pngBytes(6, 4, 0xFF336699))
        .writeDirectory(dir.resolve("source"));
    PackData data = PackLoader.load(source).pack();

    Path saved = dir.resolve("saved.zip");
    PackWriter.write(saved, PackWriter.Format.ZIP, data.toJson(), data.iconFile(), data.imageFiles());

    assertEquals(data, PackLoader.load(saved).pack());
  }

  @Test
  void loadsPacksWithNoPaintings(@TempDir Path dir) throws IOException {
    Path pack = TestPacks.builder()
        .file("custompaintings.json", "{ \"id\": \"empty\", \"name\": \"Empty\", \"paintings\": [] }")
        .writeDirectory(dir.resolve("empty"));

    PackData data = PackLoader.load(pack).pack();
    assertEquals("empty", data.id());
    assertTrue(data.paintings().isEmpty());
  }

  @Test
  void legacyPacksPointBackAtTheirSource(@TempDir Path dir) throws IOException {
    Path pack = TestPacks.builder()
        .file("custompaintings.json", "{ \"id\": \"old\", \"name\": \"Old\", \"paintings\": [ { \"id\": \"p\" } ] }")
        .file("pack.mcmeta", "{ \"pack\": { \"pack_format\": 6, \"description\": \"Legacy\" } }")
        .png("assets/old/textures/painting/p.png", 2, 2)
        .writeDirectory(dir.resolve("old"));

    PackLoader.Loaded loaded = PackLoader.load(pack);

    assertTrue(loaded.location().legacy());
    assertFalse(loaded.location().canSaveInPlace());
    assertNotNull(loaded.pack().sourceLegacyPack());
    assertEquals("Legacy", loaded.pack().description());
    assertNotNull(loaded.pack().paintings().getFirst().image());
  }

  @Test
  void failuresExplainThemselves(@TempDir Path dir) throws IOException {
    Path noJson = Files.createDirectories(dir.resolve("nojson"));
    IOException missing = assertThrows(IOException.class, () -> PackLoader.load(noJson));
    assertTrue(missing.getMessage().contains("custompaintings.json"), missing.getMessage());

    Path broken = TestPacks.builder()
        .file("custompaintings.json", "{ \"id\": [1, 2] }")
        .writeDirectory(dir.resolve("broken"));
    IOException unparsable = assertThrows(IOException.class, () -> PackLoader.load(broken));
    assertTrue(unparsable.getMessage().startsWith("Couldn't read custompaintings.json"), unparsable.getMessage());

    Path text = Files.writeString(dir.resolve("notes.txt"), "hi");
    assertThrows(IOException.class, () -> PackLoader.load(text));
  }

  @Test
  void aFolderPackIsPickedByItsJson(@TempDir Path dir) {
    Path pack = dir.resolve("mypack");
    assertEquals(pack, PackLoader.packRoot(pack.resolve("custompaintings.json")));
    assertEquals(pack, PackLoader.packRoot(pack.resolve("CustomPaintings.JSON")));
    assertEquals(pack.resolve("other.json"), PackLoader.packRoot(pack.resolve("other.json")));
    assertEquals(dir.resolve("pack.zip"), PackLoader.packRoot(dir.resolve("pack.zip")));
  }
}
