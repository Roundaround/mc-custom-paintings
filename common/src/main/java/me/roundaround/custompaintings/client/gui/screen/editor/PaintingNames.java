package me.roundaround.custompaintings.client.gui.screen.editor;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

/** Derives IDs, names and block sizes for paintings added from image files. */
public final class PaintingNames {
  private static final String FALLBACK_ID = "painting";

  /** Accents folded, lowercased, spaces and dashes to {@code _}, anything outside a–z 0–9 {@code _ .} removed. */
  public static String idFromFileName(String fileName, Set<String> taken) {
    String id = Normalizer.normalize(stripExtension(fileName), Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT)
        .replaceAll("[\\s-]+", "_")
        .replaceAll("[^a-z0-9_.]", "");
    id = id.replaceAll("^[._]+", "").replaceAll("[._]+$", "");
    if (id.isEmpty()) {
      id = FALLBACK_ID;
    }
    return unique(id, taken);
  }

  /** {@code base}, or {@code base_2}, {@code base_3}… cut to fit, whichever isn't taken. */
  public static String unique(String base, Set<String> taken) {
    String id = truncate(base, PackValidator.MAX_ID_LENGTH);
    for (int n = 2; taken.contains(id); n++) {
      String suffix = "_" + n;
      id = truncate(base, PackValidator.MAX_ID_LENGTH - suffix.length()) + suffix;
    }
    return id;
  }

  /** Separators become spaces and each word is capitalised: {@code water-lilies_2.png} → "Water Lilies 2". */
  public static String nameFromFileName(String fileName) {
    String[] words = stripExtension(fileName).trim().split("[\\s_.-]+");
    StringBuilder name = new StringBuilder();
    for (String word : words) {
      if (word.isEmpty()) {
        continue;
      }
      if (!name.isEmpty()) {
        name.append(' ');
      }
      name.appendCodePoint(Character.toUpperCase(word.codePointAt(0)));
      name.append(word, Character.charCount(word.codePointAt(0)), word.length());
    }
    return name.toString();
  }

  /**
   * Among sizes up to {@link PackValidator#STABLE_BLOCKS} on each side, the one closest to the image's
   * aspect ratio; among equally close ones, the one whose pixels per block is nearest
   * {@code 16 × targetScale}. Returns {width, height}.
   */
  public static int[] suggestBlocks(int imageWidth, int imageHeight, int targetScale) {
    if (imageWidth <= 0 || imageHeight <= 0) {
      return new int[]{1, 1};
    }
    double imageRatio = Math.log((double) imageWidth / imageHeight);
    double targetPixels = 16.0 * Math.max(1, targetScale);

    int bestWidth = 1;
    int bestHeight = 1;
    double bestRatioError = Double.MAX_VALUE;
    double bestScaleError = Double.MAX_VALUE;
    for (int width = 1; width <= PackValidator.STABLE_BLOCKS; width++) {
      for (int height = 1; height <= PackValidator.STABLE_BLOCKS; height++) {
        double ratioError = Math.abs(imageRatio - Math.log((double) width / height));
        double scaleError = Math.abs(Math.log(((double) imageWidth / width) / targetPixels));
        boolean closerRatio = ratioError < bestRatioError - 1e-9;
        boolean sameRatio = Math.abs(ratioError - bestRatioError) <= 1e-9;
        if (closerRatio || (sameRatio && scaleError < bestScaleError)) {
          bestWidth = width;
          bestHeight = height;
          bestRatioError = ratioError;
          bestScaleError = scaleError;
        }
      }
    }
    return new int[]{bestWidth, bestHeight};
  }

  private static String stripExtension(String fileName) {
    int dot = fileName.lastIndexOf('.');
    return dot > 0 ? fileName.substring(0, dot) : fileName;
  }

  private static String truncate(String value, int length) {
    return value.length() <= length ? value : value.substring(0, length);
  }

  private PaintingNames() {
  }
}
