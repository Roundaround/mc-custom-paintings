package me.roundaround.custompaintings.resource.file;

/** The Oklab colour space, where distances and lightness steps match how colours look. */
public record Oklab(double l, double a, double b) {
  public static Oklab fromArgb(int argb) {
    double r = toLinear(((argb >> 16) & 0xFF) / 255.0);
    double g = toLinear(((argb >> 8) & 0xFF) / 255.0);
    double bl = toLinear((argb & 0xFF) / 255.0);
    double l = Math.cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * bl);
    double m = Math.cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * bl);
    double s = Math.cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * bl);
    return new Oklab(
        0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s);
  }

  /** Opaque, with each channel clamped into range. */
  public int toArgb() {
    double l = Math.pow(this.l + 0.3963377774 * this.a + 0.2158037573 * this.b, 3);
    double m = Math.pow(this.l - 0.1055613458 * this.a - 0.0638541728 * this.b, 3);
    double s = Math.pow(this.l - 0.0894841775 * this.a - 1.2914855480 * this.b, 3);
    int r = toByte(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s);
    int g = toByte(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s);
    int bl = toByte(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s);
    return 0xFF000000 | (r << 16) | (g << 8) | bl;
  }

  public Oklab withLightness(double l) {
    return new Oklab(Math.clamp(l, 0, 1), this.a, this.b);
  }

  public double distanceSquared(Oklab other) {
    double dl = this.l - other.l;
    double da = this.a - other.a;
    double db = this.b - other.b;
    return dl * dl + da * da + db * db;
  }

  /** How far towards red and yellow the hue leans; wood tones score high. */
  public double warmth() {
    return this.a + this.b;
  }

  private static double toLinear(double channel) {
    return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
  }

  private static int toByte(double linear) {
    double clamped = Math.clamp(linear, 0, 1);
    double srgb = clamped <= 0.0031308 ? clamped * 12.92 : 1.055 * Math.pow(clamped, 1 / 2.4) - 0.055;
    return (int) Math.round(srgb * 255);
  }
}
