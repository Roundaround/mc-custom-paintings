package me.roundaround.custompaintings.resource.file;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import me.roundaround.custompaintings.resource.file.EditOperation.Crop;
import me.roundaround.custompaintings.resource.file.EditOperation.Filter;
import me.roundaround.custompaintings.resource.file.EditOperation.Flip;
import me.roundaround.custompaintings.resource.file.EditOperation.Invert;
import me.roundaround.custompaintings.resource.file.EditOperation.Rotate;
import me.roundaround.custompaintings.resource.file.EditOperation.Scale;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

public class EditOperationTest extends BaseMinecraftTest {
  private static final int A = 0xFF000001;
  private static final int B = 0xFF000002;
  private static final int C = 0xFF000003;
  private static final int D = 0xFF000004;
  private static final int E = 0xFF000005;
  private static final int F = 0xFF000006;

  /** 3 × 2: A B C on top, D E F below. */
  private static Image sample() {
    return image(3, 2, A, B, C, D, E, F);
  }

  @Test
  void nearestEnlargesANarrowImageWithoutReadingPastTheEdge() {
    assertRows(image(1, 1, A).apply(new Scale(3, 3, Filter.NEAREST)), A, A, A, A, A, A, A, A, A);
    assertRows(image(2, 1, A, B).apply(new Scale(4, 1, Filter.NEAREST)), A, A, B, B);
    assertRows(image(4, 1, A, B, C, D).apply(new Scale(2, 1, Filter.NEAREST)), B, D);
  }

  @Test
  void bilinearInterpolatesBetweenPixelCentres() {
    Image source = image(2, 2, grey(0), grey(100), grey(200), grey(255));
    assertRows(source.apply(new Scale(3, 3, Filter.BILINEAR)),
        grey(0), grey(50), grey(100),
        grey(100), grey(139), grey(178),
        grey(200), grey(228), grey(255));
  }

  @Test
  void bilinearDoesNotDarkenTowardsTransparency() {
    Image source = image(2, 1, 0xFFFFFFFF, 0x00000000);
    assertRows(source.apply(new Scale(3, 1, Filter.BILINEAR)), 0xFFFFFFFF, 0x80FFFFFF, 0x00000000);
  }

  @Test
  void trilinearMatchesBoxAtWholePowersOfTwo() {
    int[] quadrants = new int[64];
    for (int x = 0; x < 8; x++) {
      for (int y = 0; y < 8; y++) {
        quadrants[Image.getIndex(8, x, y)] = x < 4 ? (y < 4 ? A : C) : (y < 4 ? B : D);
      }
    }
    Image source = Image.fromPixels(quadrants, 8, 8);
    assertRows(source.apply(new Scale(2, 2, Filter.TRILINEAR)), A, B, C, D);
    assertEquals(source.apply(new Scale(2, 2, Filter.BOX)), source.apply(new Scale(2, 2, Filter.TRILINEAR)));
  }

  @Test
  void everyFilterKeepsASolidColourBetweenLevels() {
    int[] solid = new int[40 * 24];
    java.util.Arrays.fill(solid, 0xFF336699);
    Image source = Image.fromPixels(solid, 40, 24);
    for (Filter filter : Filter.values()) {
      Image scaled = source.apply(new Scale(7, 5, filter));
      assertEquals(7, scaled.width(), filter.name());
      assertEquals(5, scaled.height(), filter.name());
      for (int pixel : scaled.pixels()) {
        assertEquals(0xFF336699, pixel, filter.name());
      }
    }
  }

  @Test
  void aFiltersWindowMatchesThatPartOfItsWholeResult() {
    int[] pixels = new int[37 * 23];
    for (int i = 0; i < pixels.length; i++) {
      pixels[i] = ((i * 37) % 256) << 24 | (i * 7919) & 0xFFFFFF;
    }
    Image.Hashless source = new Image.Hashless(pixels, 37, 23);
    for (int[] size : new int[][]{{19, 9}, {80, 50}}) {
      for (Filter filter : Filter.values()) {
        Image.Hashless whole = filter.scale(source, size[0], size[1]);
        Image.Hashless window = filter.window(source, size[0], size[1], 5, 3, 6, 4);
        for (int x = 0; x < 6; x++) {
          for (int y = 0; y < 4; y++) {
            assertEquals(whole.getARGB(x + 5, y + 3, 0), window.getARGB(x, y, 0), filter + " at " + x + ", " + y);
          }
        }
      }
    }
  }

  @Test
  void boxAveragesWhatEachPixelCovers() {
    Image source = image(2, 2, 0xFF000000, 0xFFFFFFFF, 0xFF000000, 0xFFFFFFFF);
    assertRows(source.apply(new Scale(1, 1, Filter.BOX)), 0xFF808080);
    Image grown = source.apply(new Scale(4, 4, Filter.BOX));
    assertEquals(source.getARGB(0, 0), grown.getARGB(1, 1), "whole-number enlarging copies pixels exactly");
  }

  @Test
  void boxIgnoresTheColourOfTransparentPixels() {
    int shrunk = image(1, 2, 0x00FFFFFF, 0xFFFF0000).apply(new Scale(1, 1, Filter.BOX)).getARGB(0, 0);
    assertEquals(0xFF0000, shrunk & 0xFFFFFF, "a transparent white neighbour doesn't wash out the red");
  }

  @Test
  void cropKeepsTheRectangleAndClampsToTheImage() {
    assertRows(sample().apply(new Crop(1, 0, 2, 2)), B, C, E, F);
    assertRows(sample().apply(new Crop(2, 1, 5, 5)), F);
    assertEquals(sample(), sample().apply(new Crop(5, 5, 2, 2)));
  }

  @Test
  void rotateTurnsClockwise() {
    assertRows(sample().apply(new Rotate(1)), D, A, E, B, F, C);
    assertRows(sample().apply(new Rotate(2)), F, E, D, C, B, A);
    assertRows(sample().apply(new Rotate(3)), C, F, B, E, A, D);
    assertEquals(sample(), sample().apply(new Rotate(1), new Rotate(3)));
    assertEquals(sample(), sample().apply(new Rotate(1), new Rotate(1), new Rotate(1), new Rotate(1)));
  }

  @Test
  void flipMirrorsEachAxis() {
    assertRows(sample().apply(new Flip(true)), C, B, A, F, E, D);
    assertRows(sample().apply(new Flip(false)), D, E, F, A, B, C);
    assertEquals(sample(), sample().apply(new Flip(true), new Flip(true)));
  }

  @Test
  void invertKeepsAlpha() {
    assertRows(image(1, 1, 0x80102030).apply(new Invert()), 0x80EFDFCF);
  }

  @Test
  void everyEditRoundTripsThroughJson() {
    List<EditOperation> edits = List.of(new Invert(), new Crop(3, 4, 5, 6),
        new Scale(64, 96, Filter.NEAREST_KEEP_EDGES), new Rotate(3), new Flip(true), new Flip(false));
    for (EditOperation edit : edits) {
      assertEquals(edit, EditOperation.fromJson(edit.toJson()), edit.toJson().toString());
    }
  }

  @Test
  void unknownOrMalformedEditsReadAsNull() {
    assertNull(EditOperation.fromJson(JsonParser.parseString("{\"type\": \"twirl\"}")));
    assertNull(EditOperation.fromJson(JsonParser.parseString("{\"type\": \"scale\", \"width\": 0, "
        + "\"height\": 5, \"filter\": \"box\"}")));
    assertNull(EditOperation.fromJson(JsonParser.parseString("{\"type\": \"scale\", \"width\": 4, "
        + "\"height\": 5, \"filter\": \"blurry\"}")));
    assertNull(EditOperation.fromJson(JsonParser.parseString("[1, 2]")));
  }

  @Test
  void everyOperationAndFilterHasText() throws IOException {
    JsonObject lang;
    try (InputStream in = EditOperationTest.class.getResourceAsStream("/assets/custompaintings/lang/en_us.json")) {
      assertNotNull(in);
      lang = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
    }
    ArrayList<String> keys = new ArrayList<>();
    for (EditOperation operation : List.of(new Invert(), new Crop(0, 0, 1, 1), new Scale(1, 1, Filter.BOX),
        new Rotate(1), new Rotate(2), new Rotate(3), new Flip(true),
        new Flip(false))) {
      keys.add(((TranslatableContents) operation.getName().getContents()).getKey());
    }
    for (Filter filter : Filter.values()) {
      keys.add(((TranslatableContents) filter.label().getContents()).getKey());
      keys.add(((TranslatableContents) filter.hint().getContents()).getKey());
    }
    for (String key : keys) {
      assertTrue(lang.has(key), key);
    }
  }

  private static int grey(int value) {
    return 0xFF000000 | (value << 16) | (value << 8) | value;
  }

  /** Pixels given row by row. */
  private static Image image(int width, int height, int... rows) {
    int[] pixels = new int[width * height];
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        pixels[Image.getIndex(height, x, y)] = rows[y * width + x];
      }
    }
    return Image.fromPixels(pixels, width, height);
  }

  private static void assertRows(Image image, int... rows) {
    int[] actual = new int[image.width() * image.height()];
    for (int y = 0; y < image.height(); y++) {
      for (int x = 0; x < image.width(); x++) {
        actual[y * image.width() + x] = image.getARGB(x, y);
      }
    }
    assertArrayEquals(rows, actual, "pixels row by row, " + image.width() + " × " + image.height());
  }
}
