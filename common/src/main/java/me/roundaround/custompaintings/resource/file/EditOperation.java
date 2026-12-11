package me.roundaround.custompaintings.resource.file;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import me.roundaround.custompaintings.resource.file.Image.Hashless;
import me.roundaround.custompaintings.resource.file.Image.Resampler;
import net.minecraft.network.chat.Component;

/**
 * The image edits the painting editor offers. Each is a record of its parameters, so it can be listed,
 * reopened in its tool, and saved with a pack's project information.
 */
public sealed interface EditOperation extends Image.Operation {
  String KEY = "custompaintings.editor.operation.";
  int MAX_SIZE = 16384;

  /** How a pack's project information stores the edit. */
  default JsonObject toJson() {
    JsonObject json = new JsonObject();
    switch (this) {
      case Invert ignored -> json.addProperty("type", "invert");
      case Crop crop -> {
        json.addProperty("type", "crop");
        json.addProperty("x", crop.x());
        json.addProperty("y", crop.y());
        json.addProperty("width", crop.width());
        json.addProperty("height", crop.height());
      }
      case Scale scale -> {
        json.addProperty("type", "scale");
        json.addProperty("width", scale.width());
        json.addProperty("height", scale.height());
        json.addProperty("filter", scale.filter().key());
      }
      case Rotate rotate -> {
        json.addProperty("type", "rotate");
        json.addProperty("quarterTurns", rotate.quarterTurns());
      }
      case Flip flip -> {
        json.addProperty("type", "flip");
        json.addProperty("direction", flip.horizontal() ? "horizontal" : "vertical");
      }
    }
    return json;
  }

  /** The edit {@link #toJson} wrote, or null for one this version doesn't know or that is malformed. */
  static @Nullable EditOperation fromJson(JsonElement element) {
    try {
      JsonObject json = element.getAsJsonObject();
      return switch (json.get("type").getAsString()) {
        case "invert" -> new Invert();
        case "crop" -> new Crop(json.get("x").getAsInt(), json.get("y").getAsInt(), size(json, "width"),
            size(json, "height"));
        case "scale" -> new Scale(size(json, "width"), size(json, "height"),
            Filter.byKey(json.get("filter").getAsString()));
        case "rotate" -> new Rotate(json.get("quarterTurns").getAsInt());
        case "flip" -> new Flip(switch (json.get("direction").getAsString()) {
          case "horizontal" -> true;
          case "vertical" -> false;
          default -> throw new IllegalArgumentException("direction");
        });
        default -> null;
      };
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static int size(JsonObject json, String name) {
    int value = json.get(name).getAsInt();
    if (value < 1 || value > MAX_SIZE) {
      throw new IllegalArgumentException(name);
    }
    return value;
  }

  record Invert() implements EditOperation {
    @Override
    public Component getName() {
      return Component.translatable(KEY + "invert");
    }

    @Override
    public Hashless apply(Hashless source) {
      int[] pixels = new int[source.pixels().length];
      for (int i = 0; i < pixels.length; i++) {
        pixels[i] = source.pixels()[i] ^ 0x00FFFFFF;
      }
      return new Hashless(pixels, source.width(), source.height());
    }
  }

  /** Keeps the rectangle at {@code x, y}; the part of it outside the image is dropped. */
  record Crop(int x, int y, int width, int height) implements EditOperation {
    @Override
    public Component getName() {
      return Component.translatable(KEY + "crop", this.width, this.height, this.x, this.y);
    }

    @Override
    public Hashless apply(Hashless source) {
      int left = Math.clamp(this.x, 0, source.width());
      int top = Math.clamp(this.y, 0, source.height());
      int right = Math.clamp((long) this.x + this.width, left, source.width());
      int bottom = Math.clamp((long) this.y + this.height, top, source.height());
      if (right == left || bottom == top) {
        return source;
      }
      return copy(source, right - left, bottom - top, (x, y) -> source.getARGB(x + left, y + top, 0));
    }
  }

  record Scale(int width, int height, Filter filter) implements EditOperation {
    @Override
    public Component getName() {
      return Component.translatable(KEY + "scale", this.width, this.height, this.filter.label());
    }

    @Override
    public Hashless apply(Hashless source) {
      if (source.width() == 0 || source.height() == 0) {
        return source;
      }
      return this.filter.scale(source, this.width, this.height);
    }
  }

  /** Quarter turns clockwise: 1, 2 or 3. */
  record Rotate(int quarterTurns) implements EditOperation {
    public Rotate {
      quarterTurns = Math.floorMod(quarterTurns, 4);
    }

    @Override
    public Component getName() {
      return Component.translatable(KEY + "rotate." + this.quarterTurns);
    }

    @Override
    public Hashless apply(Hashless source) {
      int w = source.width();
      int h = source.height();
      return switch (this.quarterTurns) {
        case 1 -> copy(source, h, w, (x, y) -> source.getARGB(y, h - 1 - x, 0));
        case 2 -> copy(source, w, h, (x, y) -> source.getARGB(w - 1 - x, h - 1 - y, 0));
        case 3 -> copy(source, h, w, (x, y) -> source.getARGB(w - 1 - y, x, 0));
        default -> source;
      };
    }
  }

  record Flip(boolean horizontal) implements EditOperation {
    @Override
    public Component getName() {
      return Component.translatable(KEY + (this.horizontal ? "flip.horizontal" : "flip.vertical"));
    }

    @Override
    public Hashless apply(Hashless source) {
      int w = source.width();
      int h = source.height();
      return this.horizontal
          ? copy(source, w, h, (x, y) -> source.getARGB(w - 1 - x, y, 0))
          : copy(source, w, h, (x, y) -> source.getARGB(x, h - 1 - y, 0));
    }
  }

  enum Filter {
    BOX("box"),
    BILINEAR("bilinear"),
    TRILINEAR("trilinear"),
    NEAREST("nearest"),
    NEAREST_KEEP_EDGES("nearestKeepEdges");

    private final String key;

    Filter(String key) {
      this.key = key;
    }

    public String key() {
      return this.key;
    }

    public Component label() {
      return Component.translatable("custompaintings.editor.resampler." + this.key);
    }

    public Component hint() {
      return Component.translatable("custompaintings.editor.resampler." + this.key + ".hint");
    }

    public Hashless scale(Hashless source, int width, int height) {
      return this.window(source, width, height, 0, 0, width, height);
    }

    /** Just the {@code ww × wh} part at {@code x0, y0} of scaling to {@code width × height}. */
    public Hashless window(Hashless source, int width, int height, int x0, int y0, int ww, int wh) {
      return switch (this) {
        case BOX -> Resampler.resampleWindow(source, width, height, x0, y0, ww, wh, Resampler.BOX);
        case BILINEAR -> Resampler.resampleWindow(source, width, height, x0, y0, ww, wh, Resampler.BILINEAR);
        case TRILINEAR -> Resampler.trilinear(source, width, height, x0, y0, ww, wh);
        case NEAREST -> Resampler.resampleWindow(source, width, height, x0, y0, ww, wh, Resampler.NEAREST_NEIGHBOR);
        case NEAREST_KEEP_EDGES -> Resampler.resampleWindow(source, width, height, x0, y0, ww, wh,
            Resampler.NEAREST_NEIGHBOR_FRAME_PRESERVING);
      };
    }

    /** Box when shrinking, Bilinear when enlarging, Nearest for whole-number enlargements of pixel art. */
    public static Filter byKey(String key) {
      for (Filter filter : values()) {
        if (filter.key.equals(key)) {
          return filter;
        }
      }
      throw new IllegalArgumentException(key);
    }

    public static Filter suggested(int fromWidth, int fromHeight, int toWidth, int toHeight) {
      if (toWidth <= fromWidth && toHeight <= fromHeight) {
        return BOX;
      }
      boolean wholeNumber = toWidth % fromWidth == 0 && toHeight % fromHeight == 0;
      boolean pixelArt = fromWidth <= 64 && fromHeight <= 64;
      return wholeNumber && pixelArt ? NEAREST : BILINEAR;
    }
  }

  @FunctionalInterface
  interface PixelSource {
    int get(int x, int y);
  }

  private static Hashless copy(Hashless source, int width, int height, PixelSource pixel) {
    int[] pixels = new int[width * height];
    for (int x = 0; x < width; x++) {
      for (int y = 0; y < height; y++) {
        pixels[Image.getIndex(height, x, y)] = pixel.get(x, y);
      }
    }
    return new Hashless(pixels, width, height);
  }
}
