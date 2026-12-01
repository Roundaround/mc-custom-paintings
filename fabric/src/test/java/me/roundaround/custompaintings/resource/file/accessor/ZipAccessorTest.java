package me.roundaround.custompaintings.resource.file.accessor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;

import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.Metadata;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import me.roundaround.custompaintings.testing.TestPacks;
import me.roundaround.custompaintings.util.CustomId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class ZipAccessorTest extends BaseMinecraftTest {
  private static final String JSON = """
      { "format": 1, "id": "mypack", "name": "My Pack", "paintings": [ { "id": "foo", "height": 1, "width": 1 } ] }
      """;

  @Test
  void findsEntriesNamedWithBackslashes(@TempDir Path dir) throws IOException {
    byte[] png = TestPacks.pngBytes(4, 4);
    Path zip = TestPacks.builder().file("images\\foo.png", png).writeZip(dir.resolve("pack.zip"));

    try (ZipAccessor accessor = new ZipAccessor(zip)) {
      assertTrue(accessor.hasFile("images/foo.png"));
      assertFalse(accessor.hasFile("images\\foo.png"));
      try (InputStream stream = accessor.getInputStream("images/foo.png")) {
        assertArrayEquals(png, stream.readAllBytes());
      }
    }
  }

  @Test
  void stripsBackslashFolderPrefix(@TempDir Path dir) throws IOException {
    Path zip = TestPacks.builder()
        .file("nested\\", new byte[0])
        .file("nested\\custompaintings.json", JSON)
        .png("nested\\images\\foo.png", 4, 4)
        .writeZip(dir.resolve("pack.zip"));

    try (ZipAccessor accessor = new ZipAccessor(zip)) {
      assertTrue(accessor.hasFile("custompaintings.json"));
      assertTrue(accessor.hasFile("images/foo.png"));
    }
  }

  @Test
  void missingEntryThrowsFileNotFound(@TempDir Path dir) throws IOException {
    Path zip = TestPacks.builder().file("custompaintings.json", JSON).writeZip(dir.resolve("pack.zip"));

    try (ZipAccessor accessor = new ZipAccessor(zip)) {
      assertThrows(FileNotFoundException.class, () -> accessor.getInputStream("images/foo.png"));
    }
  }

  @Test
  void packWithBackslashImageEntriesLoadsItsImages(@TempDir Path dir) throws IOException {
    Path zip = TestPacks.builder()
        .file("custompaintings.json", JSON)
        .png("images\\foo.png", 4, 4)
        .writeZip(dir.resolve("pack.zip"));

    Metadata metadata = PackReader.readMetadata(zip);
    HashMap<CustomId, Image> images = PackReader.readPaintingImages(metadata);
    assertEquals(4, images.get(new CustomId("mypack", "foo")).width());
  }
}
