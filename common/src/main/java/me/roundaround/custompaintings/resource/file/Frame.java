package me.roundaround.custompaintings.resource.file;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import me.roundaround.custompaintings.resource.file.Image.Hashless;
import net.minecraft.network.chat.Component;

/**
 * A ring drawn around a painting's image, the way vanilla paintings have one: one block pixel thick
 * (more at higher resolutions), grained with shades of one colour. It goes on after every edit, so a
 * later scale never blurs it, and follows the painting's block size.
 */
public record Frame(Source source, Scheme scheme, @Nullable String vanilla, Style style, int grain, long seed) {
  public static final String KEY = "custompaintings.editor.frame.";
  public static final int BLOCK_PIXELS = 16;
  public static final int DEFAULT_GRAIN = 60;

  public Frame {
    grain = Math.clamp(grain, 0, 100);
  }

  public static Frame defaults() {
    return new Frame(Source.SCHEME, Scheme.OAK, null, Style.THIN, DEFAULT_GRAIN, 1);
  }

  public Frame withSource(Source source) {
    return new Frame(source, this.scheme, this.vanilla, this.style, this.grain, this.seed);
  }

  public Frame withScheme(Scheme scheme) {
    return new Frame(this.source, scheme, this.vanilla, this.style, this.grain, this.seed);
  }

  public Frame withVanilla(@Nullable String vanilla) {
    return new Frame(this.source, this.scheme, vanilla, this.style, this.grain, this.seed);
  }

  public Frame withStyle(Style style) {
    return new Frame(this.source, this.scheme, this.vanilla, style, this.grain, this.seed);
  }

  public Frame withGrain(int grain) {
    return new Frame(this.source, this.scheme, this.vanilla, this.style, grain, this.seed);
  }

  public Frame withSeed(long seed) {
    return new Frame(this.source, this.scheme, this.vanilla, this.style, this.grain, seed);
  }

  public enum Source {
    SCHEME("scheme"),
    PAINTING("painting"),
    VANILLA("vanilla");

    private final String key;

    Source(String key) {
      this.key = key;
    }

    public String key() {
      return this.key;
    }

    public Component label() {
      return Component.translatable(KEY + "source." + this.key);
    }
  }

  public enum Style {
    THIN("thin", 1),
    THICK("thick", 3),
    BEVEL("bevel", 2);

    private final String key;
    /** In block pixels. */
    public final int layers;

    Style(String key, int layers) {
      this.key = key;
      this.layers = layers;
    }

    public String key() {
      return this.key;
    }

    public Component label() {
      return Component.translatable(KEY + "style." + this.key);
    }
  }

  /**
   * Ring colours measured from the vanilla painting textures, the most common first. Where the
   * measured shades were too far apart in brightness for a frame, they are drawn halfway back towards
   * the main colour's.
   */
  public enum Scheme {
    OAK("oak", 1, -1, 0x4d2c0e, 0x4b3712, 0x4e240f, 0x4c2b0e),
    WALNUT("walnut", 1, -1, 0x361f0a, 0x3e220b, 0x3f2007, 0x452c18),
    CHARCOAL("charcoal", 1, -1, 0x130f0b, 0x130e0c, 0x1a0f05, 0x09090d),
    ROSEWOOD("rosewood", 0.5, -1, 0x8a443f, 0x6a282d, 0x361b19, 0x2a1012),
    AMBER("amber", 1, -1, 0xa8571b, 0xaa621f, 0xa77929, 0x90411e),
    SPRUCE("spruce", 1, -1, 0x6b3d14, 0x6a3518, 0x602e13),
    SLATE("slate", 0.5, -1, 0x171f26, 0x423931, 0x423c32),
    VERDIGRIS("verdigris", 0.5, -1, 0x335353, 0x244141, 0x193232, 0x001e34),
    EBONY("ebony", 1, -1, 0x000000),
    EARTH("earth", 0.5, 0x603720, 0x482714, 0x180d07, 0x995933),
    FIRE("fire", 0.5, 0xe6872d, 0xcd7018, 0xad5f14, 0xf0b67f),
    WATER("water", 0.5, 0xa1d4f7, 0x95c7e9, 0x5c97b7, 0xdbf3ff),
    WIND("wind", 0.5, 0xd5d2b3, 0xc1b98f, 0x978c53, 0xf8f9ec);

    private final String key;
    /** The thick style's middle band, or -1 to lighten the main colour instead. */
    private final int inner;
    private final int[] colors;

    Scheme(String key, double contrast, int inner, int... measured) {
      this.key = key;
      this.colors = new int[measured.length];
      for (int i = 0; i < measured.length; i++) {
        this.colors[i] = i == 0 ? measured[0] : soften(measured[i], measured[0], contrast);
      }
      this.inner = inner < 0 ? -1 : soften(inner, measured[0], contrast);
    }

    /** {@code rgb} with its lightness moved towards {@code main}'s, keeping {@code contrast} of the gap. */
    private static int soften(int rgb, int main, double contrast) {
      if (contrast == 1) {
        return rgb;
      }
      Oklab lab = Oklab.fromArgb(0xFF000000 | rgb);
      double mainLightness = Oklab.fromArgb(0xFF000000 | main).l();
      return lab.withLightness(mainLightness + (lab.l() - mainLightness) * contrast).toArgb() & 0xFFFFFF;
    }

    public String key() {
      return this.key;
    }

    public Component label() {
      return Component.translatable(KEY + "scheme." + this.key);
    }

    /** Opaque ARGB, the most common first. */
    public int[] colors() {
      return Arrays.stream(this.colors).map((rgb) -> 0xFF000000 | rgb).toArray();
    }

    public static Scheme byKey(String key) {
      for (Scheme scheme : values()) {
        if (scheme.key.equals(key)) {
          return scheme;
        }
      }
      throw new IllegalArgumentException(key);
    }
  }

  /** A ring's shades from dark to light, how often each appears, and which one the ring is mostly made of. */
  record Shades(int[] colors, double[] weights, int base, int inner) {
    int lightest() {
      return this.colors[this.colors.length - 1];
    }

    int darkest() {
      return this.colors[0];
    }

    /** The shade at {@code quantile} of the weighted spread, dark to light. */
    int at(double quantile) {
      double total = 0;
      for (int i = 0; i < this.colors.length; i++) {
        total += this.weights[i];
        if (quantile < total) {
          return this.colors[i];
        }
      }
      return this.lightest();
    }
  }

  /**
   * The art with the ring drawn over its outer block pixels, as vanilla paintings have it.
   * {@code vanillaTexture} is the vanilla painting to copy the ring from, when the source is
   * {@link Source#VANILLA}; without one, the ring falls back to the scheme.
   */
  public Hashless apply(Hashless art, int blockWidth, int blockHeight, @Nullable Hashless vanillaTexture) {
    int width = art.width();
    int height = art.height();
    if (width == 0 || height == 0 || blockWidth <= 0 || blockHeight <= 0) {
      return art;
    }
    int cellX = Math.max(1, (int) Math.round(width / (double) (blockWidth * BLOCK_PIXELS)));
    int cellY = Math.max(1, (int) Math.round(height / (double) (blockHeight * BLOCK_PIXELS)));
    int layers = this.style.layers;

    boolean copyVanilla = this.source == Source.VANILLA && vanillaTexture != null && vanillaTexture.width() > 0;
    Shades shades = copyVanilla ? null : this.shades(art);
    int cellsWide = Math.max(1, width / cellX);
    int cellsHigh = Math.max(1, height / cellY);
    int[] pixels = art.copyPixels();
    for (int x = 0; x < width; x++) {
      int fromLeft = x / cellX;
      int fromRight = (width - 1 - x) / cellX;
      for (int y = 0; y < height; y++) {
        int fromTop = y / cellY;
        int fromBottom = (height - 1 - y) / cellY;
        int layer = Math.min(Math.min(fromLeft, fromRight), Math.min(fromTop, fromBottom));
        if (layer >= layers) {
          continue;
        }
        int color;
        if (copyVanilla) {
          color = vanillaTexture.getARGB(
              Math.min(vanillaTexture.width() - 1, (int) ((long) x * vanillaTexture.width() / width)),
              Math.min(vanillaTexture.height() - 1, (int) ((long) y * vanillaTexture.height() / height)), 0);
        } else {
          color = this.ringColor(shades, layer, x / cellX, y / cellY, cellsWide, cellsHigh, fromLeft, fromRight,
              fromTop, fromBottom);
        }
        pixels[Image.getIndex(height, x, y)] = color;
      }
    }
    return new Hashless(pixels, width, height);
  }

  private int ringColor(Shades shades, int layer, int cellX, int cellY, int cellsWide, int cellsHigh, int fromLeft,
      int fromRight, int fromTop, int fromBottom) {
    boolean top = fromTop == layer;
    boolean bottom = !top && fromBottom == layer;
    boolean left = fromLeft == layer;
    boolean right = !left && fromRight == layer;
    boolean corner = (top || bottom) && (left || right);

    if (this.style == Style.THICK && layer == 1) {
      return shades.inner();
    }
    if (this.style == Style.THICK && layer == 2) {
      return shades.darkest();
    }
    if (this.style == Style.BEVEL && layer == 1) {
      return shades.colors()[shades.base()];
    }
    if (corner && layer == 0) {
      return shades.lightest();
    }

    // Along the ring, clockwise from the top left, in block pixels.
    double along = top ? cellX
        : right ? cellsWide + cellY
        : bottom ? cellsWide + cellsHigh + (cellsWide - cellX)
        : 2.0 * cellsWide + cellsHigh + (cellsHigh - cellY);
    int color = this.grained(shades, along);
    if (this.style == Style.BEVEL) {
      Oklab lab = Oklab.fromArgb(color);
      return lab.withLightness(lab.l() + (top || left ? 0.08 : -0.08)).toArgb();
    }
    return color;
  }

  /** The main shade, or with a chance set by the grain, one picked by noise running along the ring. */
  private int grained(Shades shades, double along) {
    if (hash(this.seed ^ 0x5DEECE66DL, (long) along) >= this.grain / 100.0) {
      return shades.colors()[shades.base()];
    }
    return shades.at(valueNoise(this.seed, along / 2.0));
  }

  Shades shades(Hashless art) {
    if (this.source == Source.PAINTING) {
      Oklab base = fromPainting(art);
      if (base != null) {
        double[] steps = {-0.12, -0.06, 0, 0.06};
        int[] colors = new int[steps.length];
        for (int i = 0; i < steps.length; i++) {
          colors[i] = base.withLightness(base.l() + steps[i]).toArgb();
        }
        return new Shades(colors, new double[]{0.25, 0.35, 0.25, 0.15}, 2,
            base.withLightness(base.l() + 0.1).toArgb());
      }
    }

    int[] measured = this.scheme.colors();
    Integer[] order = new Integer[measured.length];
    for (int i = 0; i < order.length; i++) {
      order[i] = i;
    }
    Arrays.sort(order, Comparator.comparingDouble((i) -> Oklab.fromArgb(measured[i]).l()));
    int[] colors = new int[measured.length];
    double[] weights = new double[measured.length];
    int base = 0;
    for (int i = 0; i < order.length; i++) {
      colors[i] = measured[order[i]];
      weights[i] = order[i] == 0 ? 0.4 : 0.6 / Math.max(1, measured.length - 1);
      if (order[i] == 0) {
        base = i;
      }
    }
    if (measured.length == 1) {
      weights[0] = 1;
    }
    Oklab main = Oklab.fromArgb(measured[0]);
    int inner = this.scheme.inner >= 0 ? 0xFF000000 | this.scheme.inner : main.withLightness(main.l() + 0.1).toArgb();
    return new Shades(colors, weights, base, inner);
  }

  /**
   * The painting's own frame colour: of six colour clusters, the one darker than the image's median
   * that stands out most in lightness from its outer tenth, favouring warmer hues on a near tie.
   */
  static @Nullable Oklab fromPainting(Hashless art) {
    int width = art.width();
    int height = art.height();
    int step = Math.max(1, (int) Math.sqrt(width * (double) height / 4096));
    ArrayList<Oklab> samples = new ArrayList<>();
    double borderLightness = 0;
    int borderCount = 0;
    int borderX = Math.max(1, width / 10);
    int borderY = Math.max(1, height / 10);
    for (int x = 0; x < width; x += step) {
      for (int y = 0; y < height; y += step) {
        int argb = art.getARGB(x, y, 0);
        if ((argb >>> 24) < 128) {
          continue;
        }
        Oklab lab = Oklab.fromArgb(argb);
        samples.add(lab);
        if (x < borderX || y < borderY || x >= width - borderX || y >= height - borderY) {
          borderLightness += lab.l();
          borderCount++;
        }
      }
    }
    if (samples.isEmpty()) {
      return null;
    }
    double border = borderCount == 0 ? 0.5 : borderLightness / borderCount;
    double[] lightness = samples.stream().mapToDouble(Oklab::l).sorted().toArray();
    double median = lightness[lightness.length / 2];

    List<Oklab> clusters = kMeans(samples, 6);
    List<Oklab> darker = clusters.stream().filter((c) -> c.l() < median).toList();
    List<Oklab> candidates = darker.isEmpty() ? clusters : darker;
    return candidates.stream()
        .max(Comparator.comparingDouble((Oklab c) -> Math.round(Math.abs(c.l() - border) * 50))
            .thenComparingDouble(Oklab::warmth))
        .orElse(null);
  }

  private static List<Oklab> kMeans(List<Oklab> samples, int k) {
    Random random = new Random(42);
    ArrayList<Oklab> centres = new ArrayList<>();
    centres.add(samples.get(random.nextInt(samples.size())));
    // k-means++: each further centre is picked with odds by its distance from the nearest so far.
    while (centres.size() < Math.min(k, samples.size())) {
      double[] distances = new double[samples.size()];
      double total = 0;
      for (int i = 0; i < samples.size(); i++) {
        double nearest = Double.MAX_VALUE;
        for (Oklab centre : centres) {
          nearest = Math.min(nearest, samples.get(i).distanceSquared(centre));
        }
        distances[i] = nearest;
        total += nearest;
      }
      if (total == 0) {
        break;
      }
      double pick = random.nextDouble() * total;
      int chosen = 0;
      while (chosen < distances.length - 1 && (pick -= distances[chosen]) > 0) {
        chosen++;
      }
      centres.add(samples.get(chosen));
    }

    int[] assignment = new int[samples.size()];
    for (int iteration = 0; iteration < 12; iteration++) {
      for (int i = 0; i < samples.size(); i++) {
        int best = 0;
        for (int c = 1; c < centres.size(); c++) {
          if (samples.get(i).distanceSquared(centres.get(c)) < samples.get(i).distanceSquared(centres.get(best))) {
            best = c;
          }
        }
        assignment[i] = best;
      }
      for (int c = 0; c < centres.size(); c++) {
        double l = 0;
        double a = 0;
        double b = 0;
        int count = 0;
        for (int i = 0; i < samples.size(); i++) {
          if (assignment[i] == c) {
            Oklab sample = samples.get(i);
            l += sample.l();
            a += sample.a();
            b += sample.b();
            count++;
          }
        }
        if (count > 0) {
          centres.set(c, new Oklab(l / count, a / count, b / count));
        }
      }
    }
    return centres;
  }

  private static double valueNoise(long seed, double t) {
    long i = (long) Math.floor(t);
    double f = t - i;
    double smooth = f * f * (3 - 2 * f);
    return hash(seed, i) * (1 - smooth) + hash(seed, i + 1) * smooth;
  }

  /** A repeatable number in [0, 1) for a seed and position. */
  private static double hash(long seed, long position) {
    long x = seed * 0x9E3779B97F4A7C15L + position * 0xBF58476D1CE4E5B9L;
    x ^= x >>> 31;
    x *= 0x94D049BB133111EBL;
    x ^= x >>> 29;
    return (x >>> 11) * 0x1.0p-53;
  }

  public JsonObject toJson() {
    JsonObject json = new JsonObject();
    json.addProperty("source", this.source.key);
    json.addProperty("scheme", this.scheme.key);
    if (this.vanilla != null) {
      json.addProperty("vanilla", this.vanilla);
    }
    json.addProperty("style", this.style.key);
    json.addProperty("grain", this.grain);
    json.addProperty("seed", this.seed);
    return json;
  }

  /** The frame {@link #toJson} wrote, or null when it is malformed or from a later version. */
  public static @Nullable Frame fromJson(JsonElement element) {
    try {
      JsonObject json = element.getAsJsonObject();
      return new Frame(
          byKey(Source.values(), json.get("source").getAsString(), (source) -> source.key),
          Scheme.byKey(json.get("scheme").getAsString()),
          json.has("vanilla") ? json.get("vanilla").getAsString() : null,
          byKey(Style.values(), json.get("style").getAsString(), (style) -> style.key),
          json.get("grain").getAsInt(),
          json.get("seed").getAsLong());
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static <T> T byKey(T[] values, String key, java.util.function.Function<T, String> keyOf) {
    for (T value : values) {
      if (keyOf.apply(value).equals(key)) {
        return value;
      }
    }
    throw new IllegalArgumentException(key);
  }
}
