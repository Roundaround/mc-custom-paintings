package me.roundaround.custompaintings.gametest;

import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.server.registry.ServerPaintingRegistry;
import me.roundaround.trove.gametest.GameTestAssertionException;
import me.roundaround.trove.gametest.ServerTestContext;
import me.roundaround.trove.util.PathAccessor;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Builds real painting packs (folder form: {@code custompaintings.json} + {@code images/*.png}) in
 * the server's per-world pack directory, and reloads them through the mod's own command.
 */
final class PackFixtures {
  private PackFixtures() {
  }

  /** A painting definition for {@link #writePack}: {@code id} doubles as the PNG file name. */
  record Painting(String id, String name, String artist, int width, int height) {
  }

  static Path packsDir() {
    Path dir = PathAccessor.get().getPerWorldModDir(Constants.MOD_ID);
    if (dir == null) {
      throw new GameTestAssertionException("no per-world pack directory (world dir not attached)");
    }
    return dir;
  }

  /** Write a pack folder named {@code folder}; deleted again at teardown. */
  static Path writePack(ServerTestContext context, String folder, String packId, String name, Painting... paintings) {
    Path dir = packsDir().resolve(folder);
    context.onCleanup(() -> deleteTree(dir));
    return writePackAt(dir, packId, name, paintings);
  }

  /** Write a pack folder at {@code dir}, for a world that isn't open; the caller cleans up. */
  static Path writePackAt(Path dir, String packId, String name, Painting... paintings) {
    try {
      Files.createDirectories(dir.resolve("images"));
      StringBuilder json = new StringBuilder()
          .append("{\n  \"id\": \"").append(packId).append("\",\n")
          .append("  \"name\": \"").append(name).append("\",\n")
          .append("  \"paintings\": [\n");
      for (int i = 0; i < paintings.length; i++) {
        Painting p = paintings[i];
        json.append("    {\"id\": \"").append(p.id())
            .append("\", \"name\": \"").append(p.name())
            .append("\", \"artist\": \"").append(p.artist())
            .append("\", \"width\": ").append(p.width())
            .append(", \"height\": ").append(p.height()).append("}")
            .append(i + 1 < paintings.length ? ",\n" : "\n");
        writePng(dir.resolve("images").resolve(p.id() + ".png"), p.width() * 16, p.height() * 16);
      }
      json.append("  ]\n}\n");
      Files.writeString(dir.resolve("custompaintings.json"), json.toString());
    } catch (IOException e) {
      throw new GameTestAssertionException("could not write test pack " + dir.getFileName() + ": " + e, e);
    }
    return dir;
  }

  /** Write a pack folder whose {@code custompaintings.json} is not JSON at all; deleted at teardown. */
  static void writeBrokenPack(ServerTestContext context, String folder) {
    Path dir = packsDir().resolve(folder);
    context.onCleanup(() -> deleteTree(dir));
    try {
      Files.createDirectories(dir.resolve("images"));
      Files.writeString(dir.resolve("custompaintings.json"), "this is not json {");
    } catch (IOException e) {
      throw new GameTestAssertionException("could not write broken test pack " + folder + ": " + e, e);
    }
  }

  /** Run {@code /custompaintings reload} and block until the registry satisfies {@code loaded}. */
  static void reloadUntil(ServerTestContext context, Predicate<ServerPaintingRegistry> loaded) {
    context.runCommand("custompaintings reload");
    try {
      context.waitFor((server) -> loaded.test(ServerPaintingRegistry.getInstance()), 200);
    } catch (GameTestAssertionException e) {
      throw new GameTestAssertionException("pack reload did not reach the expected state; packs now: "
          + ServerPaintingRegistry.getInstance().getPacks().keySet());
    }
  }

  /** Reload and wait for every pack this test wrote to be gone; used by the pack teardown. */
  static void reloadClean(ServerTestContext context) {
    context.runCommand("custompaintings reload");
    context.waitFor((server) -> {
      ServerPaintingRegistry registry = ServerPaintingRegistry.getInstance();
      return registry.getPacks().keySet().stream().noneMatch((id) -> id.startsWith("test"));
    }, 200);
  }

  static void check(boolean condition, String message) {
    if (!condition) {
      throw new GameTestAssertionException(message);
    }
  }

  private static void writePng(Path file, int width, int height) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    for (int x = 0; x < width; x++) {
      for (int y = 0; y < height; y++) {
        image.setRGB(x, y, 0xFF000000 | (x * 255 / width) << 16 | (y * 255 / height) << 8);
      }
    }
    ImageIO.write(image, "png", file.toFile());
  }

  private static void deleteTree(Path dir) {
    if (!Files.exists(dir)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(dir)) {
      walk.sorted(Comparator.reverseOrder()).forEach((path) -> {
        try {
          Files.delete(path);
        } catch (IOException e) {
          throw new RuntimeException(e);
        }
      });
    } catch (IOException | RuntimeException e) {
      System.err.println("[custompaintings-gametest] could not delete " + dir + ": " + e);
    }
  }
}
