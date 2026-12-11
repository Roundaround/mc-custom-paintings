package me.roundaround.custompaintings.client.gui.screen.editor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import javax.imageio.ImageIO;

import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import me.roundaround.custompaintings.testing.TestPacks;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class PaintingImporterTest extends BaseMinecraftTest {
  private static Path writeImage(Path file, String format, int width, int height, int rgb) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < width; x++) {
      for (int y = 0; y < height; y++) {
        image.setRGB(x, y, rgb);
      }
    }
    ImageIO.write(image, format, file.toFile());
    return file;
  }

  private static String key(PaintingImporter.Candidate candidate) {
    return ((TranslatableContents) candidate.problem().getContents()).getKey();
  }

  @Test
  void pngsKeepTheirBytesInFileNameOrder(@TempDir Path dir) throws IOException {
    byte[] wide = TestPacks.pngBytes(32, 16, 0xFF112233);
    Path zebra = Files.write(dir.resolve("Zebra Crossing.png"), wide);
    Path apple = Files.write(dir.resolve("apple.PNG"), TestPacks.pngBytes(16, 16, 0xFF445566));

    List<PaintingImporter.Candidate> candidates = PaintingImporter.read(List.of(zebra, apple), Set.of(), 1);

    assertEquals(List.of("apple", "zebra_crossing"), candidates.stream().map(PaintingImporter.Candidate::id).toList());
    PaintingImporter.Candidate second = candidates.get(1);
    assertEquals("Zebra Crossing", second.name());
    assertEquals(2, second.blockWidth());
    assertEquals(1, second.blockHeight());
    assertArrayEquals(wide, second.png(), "the file's own bytes are kept for saving");
    assertNull(second.note());
  }

  @Test
  void otherFormatsAreConvertedWithANote(@TempDir Path dir) throws IOException {
    for (String format : List.of("jpg", "gif", "bmp", "tiff")) {
      Path file = writeImage(dir.resolve("photo." + format), format.equals("jpg") ? "jpeg" : format, 64, 32, 0x336699);

      PaintingImporter.Candidate candidate = PaintingImporter.read(List.of(file), Set.of(), 1).getFirst();

      assertTrue(candidate.importable(), format);
      assertEquals(64, candidate.image().width(), format);
      assertNull(candidate.png(), format + " is re-encoded as PNG on save");
      assertNotNull(candidate.note(), format);
    }
  }

  @Test
  void idsAvoidThePackAndEachOther(@TempDir Path dir) throws IOException {
    Path a = Files.write(dir.resolve("sunset.png"), TestPacks.pngBytes(16, 16, 0xFF000000));
    Path sub = Files.createDirectories(dir.resolve("more"));
    Path b = Files.write(sub.resolve("Sunset.png"), TestPacks.pngBytes(16, 16, 0xFFFFFFFF));

    List<PaintingImporter.Candidate> candidates = PaintingImporter.read(List.of(a, b), Set.of("sunset"), 1);

    assertEquals(List.of("sunset_2", "sunset_3"), candidates.stream().map(PaintingImporter.Candidate::id).toList());
  }

  @Test
  void unsupportedFilesAreListedWithTheReason(@TempDir Path dir) throws IOException {
    Path webp = Files.writeString(dir.resolve("modern.webp"), "RIFF");
    Path text = Files.writeString(dir.resolve("notes.txt"), "hi");
    Path broken = Files.writeString(dir.resolve("broken.png"), "not a png");

    List<PaintingImporter.Candidate> candidates = PaintingImporter.read(List.of(webp, text, broken), Set.of(), 1);

    assertTrue(candidates.stream().noneMatch(PaintingImporter.Candidate::importable));
    assertEquals("custompaintings.editor.import.problem.unreadable", key(candidates.get(0)));
    assertEquals("custompaintings.editor.import.problem.webp", key(candidates.get(1)));
    assertEquals("custompaintings.editor.import.problem.notImage", key(candidates.get(2)));
    assertFalse(PaintingImporter.isImage(text));
    assertTrue(PaintingImporter.isImage(webp));
  }
}
