package me.roundaround.custompaintings.resource.file;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

import javax.imageio.ImageIO;

import com.google.common.hash.Hashing;
import com.google.common.io.ByteSource;

import io.netty.buffer.ByteBuf;
import me.roundaround.custompaintings.CustomPaintingsMod;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.chat.Component;
import com.mojang.datafixers.util.Pair;
import net.minecraft.util.Mth;

public record Image(int[] pixels, int width, int height, String hash) {
  public static final StreamCodec<ByteBuf, Image> PACKET_CODEC = StreamCodec.ofMember(
      Image::writeToByteBuf, Image::fromByteBuf);

  public static Image empty() {
    return new Image(new int[0], 0, 0, "");
  }

  public static Image fromBytes(byte[] bytes, int width, int height) {
    int size = width * height;
    if (bytes.length < size * 4) {
      bytes = Arrays.copyOf(bytes, size * 4);
    }
    int[] pixels = new int[size];
    for (int i = 0; i < size; i++) {
      int ref = i * 4;
      pixels[i] = Color.getAsInt(bytes[ref + 3], bytes[ref], bytes[ref + 1], bytes[ref + 2]);
    }
    return new Image(pixels, width, height, getHash(bytes));
  }

  public static Image fromPixels(int[] pixels, int width, int height) {
    return new Image(pixels, width, height, getHash(pixels));
  }

  public static Image fromPixels(Color[] pixels, int width, int height) {
    int[] argb = new int[pixels.length];
    for (int i = 0; i < pixels.length; i++) {
      argb[i] = pixels[i].getARGB();
    }
    return fromPixels(argb, width, height);
  }

  public static Image read(BufferedImage image) {
    int width = image.getWidth();
    int height = image.getHeight();
    int[] pixels = new int[width * height];

    // Translate the pixels (read in as rows, stored as columns).
    int[] rawARGB = image.getRGB(0, 0, width, height, null, 0, width);
    for (int x = 0; x < width; x++) {
      for (int y = 0; y < height; y++) {
        pixels[getIndex(height, x, y)] = rawARGB[y * width + x];
      }
    }

    return new Image(pixels, width, height, getHash(pixels));
  }

  public static Image read(InputStream stream) throws IOException {
    BufferedImage image = ImageIO.read(stream);
    if (image == null) {
      return null;
    }

    return read(image);
  }

  public static Image read(byte[] bytes) throws IOException {
    return read(new ByteArrayInputStream(bytes));
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof Image image)) {
      return false;
    }
    return this.hash.equals(image.hash) && this.width == image.width && this.height == image.height;
  }

  @Override
  public int hashCode() {
    return Objects.hash(this.hash, this.width, this.height);
  }

  public BufferedImage toBufferedImage() {
    BufferedImage bufferedImage = new BufferedImage(this.width, this.height, BufferedImage.TYPE_INT_ARGB);
    for (int x = 0; x < this.width; x++) {
      for (int y = 0; y < this.height; y++) {
        bufferedImage.setRGB(x, y, this.getARGB(x, y));
      }
    }
    return bufferedImage;
  }

  public NativeImage toNativeImage() {
    NativeImage nativeImage = new NativeImage(this.width(), this.height(), false);
    for (int x = 0; x < this.width(); x++) {
      for (int y = 0; y < this.height(); y++) {
        nativeImage.setPixel(x, y, this.getARGB(x, y));
      }
    }
    return nativeImage;
  }

  public byte[] getBytes() {
    return getBytes(this.pixels);
  }

  public int getSize() {
    return this.pixels.length * 4;
  }

  public ByteSource getByteSource() {
    return ByteSource.wrap(this.getBytes());
  }

  public boolean isEmpty() {
    return this.width == 0 || this.height == 0;
  }

  public int getARGB(int x, int y) {
    return this.pixels[this.getIndex(x, y)];
  }

  public int getABGR(int x, int y) {
    int argb = this.getARGB(x, y);
    return (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >> 16) & 0xFF);
  }

  public Color getPixel(int x, int y) {
    return this.getPixel(x, y, Color.transparent());
  }

  public Color getPixel(int x, int y, Color empty) {
    if (x < 0 || x >= this.width || y < 0 || y >= this.height) {
      return empty;
    }
    return Color.fromARGB(this.getARGB(x, y));
  }

  public Image apply(Operation... operations) {
    Hashless hashless = Hashless.fromImage(this);
    for (Operation operation : operations) {
      hashless = operation.apply(hashless);
    }
    return hashless.toImage();
  }

  public Image apply(Iterable<Operation> operations) {
    Hashless hashless = Hashless.fromImage(this);
    for (Operation operation : operations) {
      hashless = operation.apply(hashless);
    }
    return hashless.toImage();
  }

  public static int getIndex(int height, int x, int y) {
    return (x * height + y);
  }

  private int getIndex(int x, int y) {
    return getIndex(this.height, x, y);
  }

  private static byte[] getBytes(int[] pixels) {
    byte[] bytes = new byte[pixels.length * 4];
    for (int i = 0; i < pixels.length; i++) {
      int argb = pixels[i];
      bytes[i * 4] = (byte) (argb >> 16);
      bytes[i * 4 + 1] = (byte) (argb >> 8);
      bytes[i * 4 + 2] = (byte) argb;
      bytes[i * 4 + 3] = (byte) (argb >> 24);
    }
    return bytes;
  }

  private static String getHash(byte[] bytes) {
    try {
      return ByteSource.wrap(bytes).hash(Hashing.sha256()).toString();
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Exception raised while generating hash.", e);
      return "";
    }
  }

  private static String getHash(int[] pixels) {
    return getHash(getBytes(pixels));
  }

  public void writeToByteBuf(ByteBuf buf) {
    buf.writeInt(this.width);
    buf.writeInt(this.height);
    buf.writeBytes(this.getBytes());
  }

  public static Image fromByteBuf(ByteBuf buf) {
    int width = buf.readInt();
    int height = buf.readInt();
    byte[] bytes = new byte[width * height * 4];
    buf.readBytes(bytes);
    return fromBytes(bytes, width, height);
  }

  public record Color(byte r, byte g, byte b, byte a) {
    public Color(int r, int g, int b, int a) {
      this((byte) r, (byte) g, (byte) b, (byte) a);
    }

    public static Color fromARGB(int color) {
      return new Color((color >> 16) & 0xFF, (color >> 8) & 0xFF, color & 0xFF, (color >> 24) & 0xFF);
    }

    public static Color transparent() {
      return new Color(0, 0, 0, 0);
    }

    public int getARGB() {
      return getAsInt(this.a, this.r, this.g, this.b);
    }

    public int getABGR() {
      return getAsInt(this.a, this.b, this.g, this.r);
    }

    public Color invert() {
      return new Color(
          255 - this.getRed(),
          255 - this.getGreen(),
          255 - this.getBlue(),
          this.getAlpha());
    }

    public Color darken(float amount) {
      int intAmount = (int) (amount * 255);
      return new Color(
          Math.max(0, this.getRed() - intAmount),
          Math.max(0, this.getGreen() - intAmount),
          Math.max(0, this.getBlue() - intAmount),
          this.getAlpha());
    }

    public Color removeAlpha() {
      return new Color(this.r, this.g, this.b, -1);
    }

    public boolean isTransparent() {
      return this.a == 0;
    }

    public int getRed() {
      return this.r & 0xFF;
    }

    public int getGreen() {
      return this.g & 0xFF;
    }

    public int getBlue() {
      return this.b & 0xFF;
    }

    public int getAlpha() {
      return this.a & 0xFF;
    }

    public float getRedFloat() {
      return this.getRed() / 255f;
    }

    public float getGreenFloat() {
      return this.getGreen() / 255f;
    }

    public float getBlueFloat() {
      return this.getBlue() / 255f;
    }

    public float getAlphaFloat() {
      return this.getAlpha() / 255f;
    }

    public static Color layer(Color top, Color bottom) {
      if (top.isTransparent()) {
        return bottom;
      }
      if (bottom.isTransparent()) {
        return top;
      }

      float topAlpha = top.getAlphaFloat();
      float bottomAlpha = bottom.getAlphaFloat();

      float alpha = topAlpha + bottomAlpha * (1 - topAlpha);

      return new Color(
          floatToInt(top.getRed() * topAlpha + bottom.getRed() * bottomAlpha * (1 - topAlpha) / alpha),
          floatToInt(top.getGreen() * topAlpha + bottom.getGreen() * bottomAlpha * (1 - topAlpha) / alpha),
          floatToInt(top.getBlue() * topAlpha + bottom.getBlue() * bottomAlpha * (1 - topAlpha) / alpha),
          floatToInt(alpha));
    }

    public static Color average(Color... colors) {
      return average(Arrays.asList(colors));
    }

    public static Color average(Collection<Color> colors) {
      if (colors.isEmpty()) {
        return transparent();
      }

      long red = 0;
      long green = 0;
      long blue = 0;
      long alpha = 0;
      for (Color color : colors) {
        red += color.getRed();
        green += color.getGreen();
        blue += color.getBlue();
        alpha += color.getAlpha();
      }
      return new Color(
          Math.round((float) red / colors.size()),
          Math.round((float) green / colors.size()),
          Math.round((float) blue / colors.size()),
          Math.round((float) alpha / colors.size()));
    }

    public static Color weightedAverage(Collection<Pair<Color, Float>> colors) {
      if (colors.isEmpty()) {
        return transparent();
      }

      float totalWeight = 0;

      float red = 0;
      float green = 0;
      float blue = 0;
      float alpha = 0;

      for (Pair<Color, Float> color : colors) {
        float weight = color.getSecond();
        totalWeight += weight;
        red += color.getFirst().getRed() * weight;
        green += color.getFirst().getGreen() * weight;
        blue += color.getFirst().getBlue() * weight;
        alpha += color.getFirst().getAlpha() * weight;
      }

      return new Color(
          floatToInt(red / totalWeight),
          floatToInt(green / totalWeight),
          floatToInt(blue / totalWeight),
          floatToInt(alpha / totalWeight));
    }

    private static int getAsInt(byte first, byte second, byte third, byte fourth) {
      return ((first & 0xFF) << 24) | ((second & 0xFF) << 16) | ((third & 0xFF) << 8) | (fourth & 0xFF);
    }

    private static int floatToInt(float value) {
      return Math.clamp(Math.round(value), 0, 255);
    }
  }

  public record Hashless(int[] pixels, int width, int height) {
    public Image toImage() {
      return new Image(this.pixels, this.width, this.height, getHash(this.pixels));
    }

    public static Hashless fromImage(Image image) {
      return new Hashless(image.pixels, image.width, image.height);
    }

    public int getARGB(int x, int y, int empty) {
      if (x < 0 || x >= this.width || y < 0 || y >= this.height) {
        return empty;
      }
      return this.pixels[getIndex(this.height, x, y)];
    }

    public Color getPixel(int x, int y) {
      return this.getPixel(x, y, Color.transparent());
    }

    public Color getPixel(int x, int y, Color empty) {
      if (x < 0 || x >= this.width || y < 0 || y >= this.height) {
        return empty;
      }
      return Color.fromARGB(this.pixels[getIndex(this.height, x, y)]);
    }

    public int[] copyPixels() {
      return this.pixels.clone();
    }
  }

  @FunctionalInterface
  public interface Resampler {
    public static final Resampler NEAREST_NEIGHBOR = (
        Hashless source,
        int targetWidth,
        int targetHeight,
        int x,
        int y) -> {
      int sourceX = Math.round(x * (source.width / (float) targetWidth));
      int sourceY = Math.round(y * (source.height / (float) targetHeight));
      return source.pixels[getIndex(source.height, sourceX, sourceY)];
    };

    public static final Resampler NEAREST_NEIGHBOR_FRAME_PRESERVING = (
        Hashless source,
        int targetWidth,
        int targetHeight,
        int x,
        int y) -> {
      int maxX = targetWidth - 1;
      int maxY = targetHeight - 1;
      int maxSourceX = source.width - 1;
      int maxSourceY = source.height - 1;
      float cx = maxX / 2f;
      float cy = maxY / 2f;
      float sx = x * (maxSourceX / (float) maxX);
      float sy = y * (maxSourceY / (float) maxY);

      int ix = Math.clamp(x <= cx ? Mth.floor(sx) : Mth.ceil(sx), 0, maxSourceX);
      int iy = Math.clamp(y <= cy ? Mth.floor(sy) : Mth.ceil(sy), 0, maxSourceY);

      return source.pixels[getIndex(source.height, ix, iy)];
    };

    public static final Resampler BILINEAR = (
        Hashless source,
        int targetWidth,
        int targetHeight,
        int x,
        int y) -> {
      int sampleSizeX = Math.max(1, Math.round(source.width / (float) targetWidth));
      int sampleSizeY = Math.max(1, Math.round(source.height / (float) targetHeight));
      int maxDistance = sampleSizeX * sampleSizeX + sampleSizeY * sampleSizeY;

      ArrayList<Pair<Color, Float>> samples = new ArrayList<>();
      float sx = x * (source.width / (float) targetWidth);
      float sy = y * (source.height / (float) targetHeight);

      int cx = Math.round(sx);
      int cy = Math.round(sy);

      for (int dx = -sampleSizeX; dx <= sampleSizeX; dx++) {
        for (int dy = -sampleSizeY; dy <= sampleSizeY; dy++) {
          Color sample = source.getPixel(cx + dx, cy + dy);
          if (!sample.isTransparent()) {
            samples.add(Pair.of(sample, (dx * dx + dy * dy) / (float) maxDistance));
          }
        }
      }

      return Color.weightedAverage(samples).getARGB();
    };

    public static Resampler combine(float topWeight, Resampler top, Resampler bottom) {
      return (source, targetWidth, targetHeight, x, y) -> {
        Color topColor = Color.fromARGB(top.resample(source, targetWidth, targetHeight, x, y));
        Color bottomColor = Color.fromARGB(bottom.resample(source, targetWidth, targetHeight, x, y));

        return Color.weightedAverage(
            List.of(
                Pair.of(topColor, topWeight),
                Pair.of(bottomColor, 1f - topWeight))).getARGB();
      };
    }

    int resample(
        Hashless source,
        int targetWidth,
        int targetHeight,
        int x,
        int y);
  }

  public interface Operation {
    Component getName();

    Hashless apply(Hashless image);

    static Operation invert() {
      return new Operation() {
        @Override
        public Component getName() {
          // TODO: i18n
          return Component.nullToEmpty("Invert");
        }

        @Override
        public Hashless apply(Hashless source) {
          int[] pixels = new int[source.pixels.length];
          for (int i = 0; i < source.pixels.length; i++) {
            pixels[i] = source.pixels[i] ^ 0x00FFFFFF;
          }
          return new Hashless(pixels, source.width, source.height);
        }
      };
    }

    static Operation scale(int width, int height) {
      return scale(width, height, Resampler.BILINEAR);
    }

    static Operation scale(int width, int height, Resampler resampler) {
      return new Operation() {
        @Override
        public Component getName() {
          return Component.nullToEmpty("Scale");
        }

        @Override
        public Hashless apply(Hashless source) {
          int[] pixels = new int[width * height];
          for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
              pixels[getIndex(height, x, y)] = resampler.resample(source, width, height, x, y);
            }
          }
          return new Hashless(pixels, width, height);
        }
      };
    }

    static Operation translate(int x, int y) {
      return translate(x, y, Color.transparent());
    }

    static Operation translate(int x, int y, Color empty) {
      int emptyARGB = empty.getARGB();
      return new Operation() {
        @Override
        public Component getName() {
          return Component.nullToEmpty("Translate");
        }

        @Override
        public Hashless apply(Hashless source) {
          int[] pixels = new int[source.pixels.length];
          for (int cx = 0; cx < source.width; cx++) {
            for (int cy = 0; cy < source.height; cy++) {
              pixels[getIndex(source.height, cx, cy)] = source.getARGB(cx - x, cy - y, emptyARGB);
            }
          }
          return new Hashless(pixels, source.width, source.height);
        }
      };
    }

    static Operation resize(int width, int height) {
      return resize(width, height, Color.transparent());
    }

    static Operation resize(int width, int height, Color empty) {
      int emptyARGB = empty.getARGB();
      return new Operation() {
        @Override
        public Component getName() {
          return Component.nullToEmpty("Resize");
        }

        @Override
        public Hashless apply(Hashless source) {
          int[] pixels = new int[width * height];
          for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
              pixels[getIndex(height, x, y)] = source.getARGB(x, y, emptyARGB);
            }
          }
          return new Hashless(pixels, width, height);
        }
      };
    }

    static Operation embed(Image image, int x, int y) {
      return embed(image, x, y, false);
    }

    static Operation embed(Image image, int x, int y, boolean behind) {
      return new Operation() {
        @Override
        public Component getName() {
          return Component.nullToEmpty("Embed");
        }

        @Override
        public Hashless apply(Hashless source) {
          int[] pixels = source.copyPixels();
          for (int ix = 0; ix < image.width; ix++) {
            int sx = ix + x;
            if (sx < 0 || sx >= source.width) {
              continue;
            }

            for (int iy = 0; iy < image.height; iy++) {
              int sy = iy + y;
              if (sy < 0 || sy >= source.height) {
                continue;
              }

              Color sourceColor = source.getPixel(sx, sy);
              Color imageColor = image.getPixel(ix, iy);
              pixels[getIndex(source.height, sx, sy)] = Color.layer(imageColor, sourceColor).getARGB();
            }
          }

          return new Hashless(pixels, source.width, source.height);
        }
      };
    }
  }
}
