package me.roundaround.custompaintings.resource.file;

import static org.junit.jupiter.api.Assertions.assertEquals;

import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import org.junit.jupiter.api.Test;

public class ItemIconFilterGoldenTest extends BaseMinecraftTest {
  @Test
  void itemIconFilterOutputIsUnchanged() {
    Image framed = framedGradient(40, 60);
    Image icon = framed.apply(Image.Operation.scale(9, 13,
        Image.Resampler.combine(0.2f, Image.Resampler.EDGE_WEIGHTED, Image.Resampler.NEAREST_NEIGHBOR_FRAME_PRESERVING)));
    assertEquals("f2ddadc9e253f42b379167b8dcbb540148c832bdf726aac21b331340e5dd02d7", icon.hash());
  }

  static Image framedGradient(int width, int height) {
    int[] pixels = new int[width * height];
    for (int x = 0; x < width; x++) {
      for (int y = 0; y < height; y++) {
        boolean frame = x < 2 || y < 2 || x >= width - 2 || y >= height - 2;
        boolean hole = x > width / 2 && x < width / 2 + 4 && y > height / 2 && y < height / 2 + 3;
        int argb = frame ? 0xFF3A2A1A
            : hole ? 0
            : 0xFF000000 | ((x * 255 / width) << 16) | ((y * 255 / height) << 8) | ((x * y) & 0xFF);
        pixels[Image.getIndex(height, x, y)] = argb;
      }
    }
    return Image.fromPixels(pixels, width, height);
  }
}
