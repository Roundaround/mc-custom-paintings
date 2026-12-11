package me.roundaround.custompaintings.resource.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import me.roundaround.custompaintings.resource.file.Frame.Scheme;
import me.roundaround.custompaintings.resource.file.Frame.Source;
import me.roundaround.custompaintings.resource.file.Frame.Style;
import me.roundaround.custompaintings.resource.file.Image.Hashless;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

public class FrameTest extends BaseMinecraftTest {
  private static final int WHITE = 0xFFFFFFFF;
  private static final int RED = 0xFFFF0000;
  private static final int OAK = 0xFF4D2C0E;

  private static Hashless solid(int width, int height, int argb) {
    int[] pixels = new int[width * height];
    Arrays.fill(pixels, argb);
    return new Hashless(pixels, width, height);
  }

  private static Frame oak(int grain) {
    return Frame.defaults().withGrain(grain);
  }

  @Test
  void aThinRingIsOneBlockPixelThick() {
    Hashless framed = oak(0).apply(solid(16, 16, WHITE), 1, 1, null);
    assertEquals(OAK, framed.getARGB(5, 0, 0), "the top edge, without grain, is the main colour");
    assertEquals(OAK, framed.getARGB(0, 7, 0));
    assertEquals(WHITE, framed.getARGB(1, 1, 0), "the art starts one pixel in");

    Hashless big = oak(0).apply(solid(32, 32, WHITE), 1, 1, null);
    assertEquals(OAK, big.getARGB(10, 1, 0), "at 32 px per block, a block pixel is 2 image pixels");
    assertEquals(WHITE, big.getARGB(2, 2, 0));
  }

  @Test
  void cornersTakeTheLightestShade() {
    Hashless framed = oak(0).apply(solid(16, 16, WHITE), 1, 1, null);
    int lightest = Arrays.stream(Scheme.OAK.colors()).boxed()
        .max((a, b) -> Double.compare(Oklab.fromArgb(a).l(), Oklab.fromArgb(b).l()))
        .orElseThrow();
    assertEquals(lightest, framed.getARGB(0, 0, 0));
    assertEquals(lightest, framed.getARGB(15, 15, 0));
  }

  @Test
  void grainMixesTheSchemesShadesAndFollowsTheSeed() {
    Hashless art = solid(64, 32, WHITE);
    Hashless framed = oak(100).apply(art, 4, 2, null);
    ArrayList<Integer> shades = new ArrayList<>();
    for (int x = 1; x < 63; x++) {
      shades.add(framed.getARGB(x, 0, 0));
    }
    assertTrue(shades.stream().distinct().count() > 1, "full grain uses several shades: " + shades);
    for (int shade : shades) {
      assertTrue(Arrays.stream(Scheme.OAK.colors()).anyMatch((c) -> c == shade), "only the scheme's shades");
    }
    assertEquals(framed.toImage(), oak(100).apply(art, 4, 2, null).toImage(), "the same seed gives the same ring");
    assertNotEquals(framed.toImage(), oak(100).withSeed(2).apply(art, 4, 2, null).toImage(), "Reroll changes it");
  }

  @Test
  void thickRingsHaveAnInnerTone() {
    Frame earth = oak(0).withScheme(Scheme.EARTH).withStyle(Style.THICK);
    Hashless framed = earth.apply(solid(32, 32, WHITE), 2, 2, null);
    int darkest = Arrays.stream(Scheme.EARTH.colors()).boxed()
        .min((a, b) -> Double.compare(Oklab.fromArgb(a).l(), Oklab.fromArgb(b).l()))
        .orElseThrow();
    assertEquals(0xFF482714, framed.getARGB(10, 0, 0), "the outer band is the main colour");
    assertEquals(darkest, framed.getARGB(10, 2, 0), "the inner band is the darkest shade");
    assertTrue(Oklab.fromArgb(framed.getARGB(10, 1, 0)).l() > Oklab.fromArgb(framed.getARGB(10, 0, 0)).l(),
        "between them, a lighter tone");
    assertEquals(WHITE, framed.getARGB(10, 3, 0));
  }

  @Test
  void highContrastSchemesAreSoftenedTowardsTheirMainColour() {
    // Earth's measured shades span about 0.39 in Oklab lightness; halfway back leaves about 0.2.
    double[] earth = Arrays.stream(Scheme.EARTH.colors()).mapToDouble((c) -> Oklab.fromArgb(c).l()).toArray();
    double spread = Arrays.stream(earth).max().orElseThrow() - Arrays.stream(earth).min().orElseThrow();
    assertTrue(spread > 0.15 && spread < 0.25, "Earth spans " + spread);
    assertEquals(0xFF482714, Scheme.EARTH.colors()[0], "the main colour stays as measured");
    assertEquals(0xFF4E240F, Scheme.OAK.colors()[2], "a low-contrast scheme stays as measured");
  }

  @Test
  void bevelLightensTopAndLeftAndDarkensBottomAndRight() {
    Hashless framed = oak(0).withStyle(Style.BEVEL).apply(solid(16, 16, WHITE), 1, 1, null);
    double top = Oklab.fromArgb(framed.getARGB(7, 0, 0)).l();
    double bottom = Oklab.fromArgb(framed.getARGB(7, 15, 0)).l();
    assertTrue(top > bottom, "top " + top + " is lighter than bottom " + bottom);
  }

  @Test
  void aVanillaRingIsCopiedPixelForPixel() {
    int[] ring = new int[16 * 16];
    for (int i = 0; i < ring.length; i++) {
      ring[i] = 0xFF000000 | i * 977;
    }
    Hashless vanilla = new Hashless(ring, 16, 16);
    Frame copy = oak(0).withSource(Source.VANILLA).withVanilla("minecraft:alban");
    Hashless framed = copy.apply(solid(16, 16, WHITE), 1, 1, vanilla);
    assertEquals(vanilla.getARGB(4, 0, 0), framed.getARGB(4, 0, 0));
    assertEquals(vanilla.getARGB(15, 9, 0), framed.getARGB(15, 9, 0));
    assertEquals(WHITE, framed.getARGB(4, 4, 0));

    Hashless big = copy.apply(solid(32, 32, WHITE), 1, 1, vanilla);
    assertEquals(vanilla.getARGB(4, 0, 0), big.getARGB(9, 1, 0), "scaled up with the art");
  }

  @Test
  void thePaintingsOwnColourIsDarkAndStandsOutFromItsEdge() {
    int sky = 0xFF8CC8F0;
    int bark = 0xFF5A3A1E;
    int[] pixels = new int[32 * 32];
    for (int x = 0; x < 32; x++) {
      for (int y = 0; y < 32; y++) {
        pixels[Image.getIndex(32, x, y)] = x > 12 && x < 20 && y > 8 ? bark : sky;
      }
    }
    Oklab picked = Frame.fromPainting(new Hashless(pixels, 32, 32));
    assertNotNull(picked);
    assertTrue(picked.distanceSquared(Oklab.fromArgb(bark)) < 0.001,
        "the bark, not the sky: " + Integer.toHexString(picked.toArgb()));
  }

  @Test
  void framesRoundTripThroughJson() {
    Frame frame = new Frame(Source.VANILLA, Scheme.WATER, "minecraft:wind", Style.THICK, 35, -77);
    assertEquals(frame, Frame.fromJson(frame.toJson()));
    JsonObject broken = frame.toJson();
    broken.addProperty("style", "wavy");
    assertNull(Frame.fromJson(broken));
  }

  @Test
  void everyChoiceHasText() throws IOException {
    JsonObject lang;
    try (InputStream in = FrameTest.class.getResourceAsStream("/assets/custompaintings/lang/en_us.json")) {
      assertNotNull(in);
      lang = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
    }
    ArrayList<String> keys = new ArrayList<>();
    Arrays.stream(Source.values()).forEach((v) -> keys.add(key(v.label())));
    Arrays.stream(Style.values()).forEach((v) -> keys.add(key(v.label())));
    Arrays.stream(Scheme.values()).forEach((v) -> keys.add(key(v.label())));
    for (String key : keys) {
      assertTrue(lang.has(key), key);
    }
  }

  private static String key(net.minecraft.network.chat.Component component) {
    return ((TranslatableContents) component.getContents()).getKey();
  }
}
