package me.roundaround.custompaintings.client.gui.screen.editor;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.resource.file.Image;
import net.minecraft.network.chat.Component;

/**
 * Reads image files for Import review: PNGs as they are, JPEG, GIF (first frame), BMP and TIFF
 * converted to PNG, each named after its file with a suggested block size. Blocking: call it off the
 * render thread.
 */
public final class PaintingImporter {
  /** Extensions javax.imageio reads, by the format name shown when converting. */
  private static final Map<String, String> CONVERTED = Map.of(
      "jpg", "JPEG",
      "jpeg", "JPEG",
      "gif", "GIF",
      "bmp", "BMP",
      "tif", "TIFF",
      "tiff", "TIFF");

  /** Every extension the file dialog offers; WebP is listed so it can say it isn't supported. */
  public static final List<String> DIALOG_EXTENSIONS = List.of("png", "jpg", "jpeg", "gif", "bmp", "tif", "tiff", "webp");

  /**
   * One file. Importable when {@code image} is set; otherwise {@code problem} says why not.
   * {@code png} holds the file's own bytes when it was already a PNG.
   */
  public record Candidate(
      Path file,
      @Nullable Image image,
      byte @Nullable [] png,
      @Nullable Component note,
      @Nullable Component problem,
      String id,
      String name,
      int blockWidth,
      int blockHeight) {
    public boolean importable() {
      return this.image != null;
    }

    public String fileName() {
      return this.file.getFileName().toString();
    }
  }

  public static boolean isImage(Path path) {
    String extension = extension(path);
    return extension.equals("png") || CONVERTED.containsKey(extension) || extension.equals("webp");
  }

  /** In file-name order; IDs avoid {@code takenIds} and each other. */
  public static List<Candidate> read(List<Path> files, Set<String> takenIds, int targetScale) {
    HashSet<String> taken = new HashSet<>(takenIds);
    ArrayList<Candidate> candidates = new ArrayList<>();
    List<Path> sorted = files.stream()
        .sorted(Comparator.comparing((Path path) -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
        .toList();
    for (Path file : sorted) {
      Candidate candidate = readOne(file, taken, targetScale);
      if (candidate.importable()) {
        taken.add(candidate.id());
      }
      candidates.add(candidate);
    }
    return candidates;
  }

  private static Candidate readOne(Path file, Set<String> taken, int targetScale) {
    String fileName = file.getFileName().toString();
    String extension = extension(file);
    String id = PaintingNames.idFromFileName(fileName, taken);
    String name = PaintingNames.nameFromFileName(fileName);

    if (!Files.isRegularFile(file)) {
      return failed(file, id, name, Component.translatable("custompaintings.editor.import.problem.notFile"));
    }
    if (extension.equals("webp")) {
      return failed(file, id, name, Component.translatable("custompaintings.editor.import.problem.webp"));
    }
    if (!extension.equals("png") && !CONVERTED.containsKey(extension)) {
      return failed(file, id, name, Component.translatable("custompaintings.editor.import.problem.notImage"));
    }

    try {
      Image image;
      byte[] png = null;
      Component note = null;
      if (extension.equals("png")) {
        png = Files.readAllBytes(file);
        image = Image.read(png);
      } else {
        BufferedImage buffered = ImageIO.read(file.toFile());
        image = buffered == null ? null : Image.read(buffered);
        note = Component.translatable("custompaintings.editor.import.note.converted", CONVERTED.get(extension));
      }
      if (image == null || image.isEmpty()) {
        return failed(file, id, name, Component.translatable("custompaintings.editor.import.problem.unreadable"));
      }
      int[] blocks = PaintingNames.suggestBlocks(image.width(), image.height(), targetScale);
      return new Candidate(file, image, png, note, null, id, name, blocks[0], blocks[1]);
    } catch (IOException | RuntimeException e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't read image {}", file, e);
      return failed(file, id, name, Component.translatable("custompaintings.editor.import.problem.unreadable"));
    }
  }

  private static Candidate failed(Path file, String id, String name, Component problem) {
    return new Candidate(file, null, null, null, problem, id, name, 1, 1);
  }

  private static String extension(Path path) {
    String name = path.getFileName().toString();
    int dot = name.lastIndexOf('.');
    return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  private PaintingImporter() {
  }
}
