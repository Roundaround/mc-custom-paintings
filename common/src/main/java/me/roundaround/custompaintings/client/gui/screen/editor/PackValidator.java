package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.resource.file.Image;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * The checks Save runs, and the resolution fit every painting is held to. Errors block saving;
 * warnings are counted and confirmed once; notices only show on the painting itself.
 */
public final class PackValidator {
  public static final int MAX_ID_LENGTH = 32;
  public static final int MIN_BLOCKS = 1;
  public static final int MAX_BLOCKS = 32;
  /** Vanilla's largest paintings; bigger ones are allowed but warned about. */
  public static final int STABLE_BLOCKS = 4;
  public static final int MAX_IMAGE_SIZE = 4096;
  public static final int LARGE_IMAGE_SIZE = 1024;
  public static final int MIN_TARGET_SCALE = 1;
  public static final int MAX_TARGET_SCALE = 10;
  public static final int VANILLA_PIXELS_PER_BLOCK = 16;
  public static final int MAX_USEFUL_PIXELS_PER_BLOCK = 160;
  public static final double ASPECT_TOLERANCE = 0.02;

  /** Whitespace, {@code : ' "} break the mod's IDs; the rest can't appear in the file names IDs become. */
  private static final String FORBIDDEN_ID_CHARS = ":'\"/\\*?<>|";

  public enum Severity {
    ERROR,
    WARNING,
    NOTICE
  }

  /** What an issue is about, so the editor can mark that part of a painting. */
  public enum Field {
    ID,
    BLOCKS,
    IMAGE
  }

  /** A problem with the pack ({@code paintingIndex} -1) or with one painting. */
  public record Issue(Severity severity, int paintingIndex, Field field, Component message) {
    public boolean isError() {
      return this.severity == Severity.ERROR;
    }

    public boolean isWarning() {
      return this.severity == Severity.WARNING;
    }

    /** The longer explanation a painting's problems page shows: the message's key plus ".detail". */
    public Component detail() {
      return this.message.getContents() instanceof TranslatableContents contents
          ? Component.translatable(contents.getKey() + ".detail", contents.getArgs())
          : Component.empty();
    }
  }

  public record Result(List<Issue> issues) {
    public Result {
      issues = List.copyOf(issues);
    }

    public List<Issue> errors() {
      return this.issues.stream().filter(Issue::isError).toList();
    }

    public List<Issue> warnings() {
      return this.issues.stream().filter(Issue::isWarning).toList();
    }

    public boolean hasErrors() {
      return this.issues.stream().anyMatch(Issue::isError);
    }

    /** Errors or warnings: what the save gate and the status bar count. */
    public boolean hasProblems() {
      return this.issues.stream().anyMatch((issue) -> issue.isError() || issue.isWarning());
    }

    public List<Issue> forPainting(int paintingIndex) {
      return this.issues.stream().filter((issue) -> issue.paintingIndex() == paintingIndex).toList();
    }

    public Severity worstFor(int paintingIndex) {
      Severity worst = null;
      for (Issue issue : this.forPainting(paintingIndex)) {
        if (worst == null || issue.severity().ordinal() < worst.ordinal()) {
          worst = issue.severity();
        }
      }
      return worst;
    }
  }

  /** Null when {@code id} is a valid pack or painting ID, otherwise why it isn't. */
  public static @Nullable Component checkId(String id) {
    if (id == null || id.isEmpty()) {
      return Component.translatable("custompaintings.editor.issue.id.missing");
    }
    if (id.length() > MAX_ID_LENGTH) {
      return Component.translatable("custompaintings.editor.issue.id.long", MAX_ID_LENGTH);
    }
    if (id.equals(".") || id.equals("..") || id.chars().anyMatch(PackValidator::isForbiddenIdChar)) {
      return Component.translatable("custompaintings.editor.issue.id.invalid");
    }
    return null;
  }

  private static boolean isForbiddenIdChar(int c) {
    return Character.isWhitespace(c) || Character.isISOControl(c) || FORBIDDEN_ID_CHARS.indexOf(c) >= 0;
  }

  public static Result validate(String packId, List<PackData.Painting> paintings, int targetScale) {
    ArrayList<Issue> issues = new ArrayList<>();

    Component packIdProblem = checkId(packId);
    if (packIdProblem != null) {
      issues.add(new Issue(Severity.ERROR, -1, Field.ID,
          Component.translatable("custompaintings.editor.issue.packId", packIdProblem)));
    }

    HashMap<String, Integer> firstWithId = new HashMap<>();
    for (int i = 0; i < paintings.size(); i++) {
      PackData.Painting painting = paintings.get(i);

      Component idProblem = checkId(painting.id());
      if (idProblem != null) {
        issues.add(new Issue(Severity.ERROR, i, Field.ID, idProblem));
      } else {
        Integer first = firstWithId.putIfAbsent(painting.id(), i);
        if (first != null) {
          String firstName = paintings.get(first).name();
          issues.add(new Issue(Severity.ERROR, i, Field.ID, firstName == null || firstName.isBlank()
              ? Component.translatable("custompaintings.editor.issue.id.duplicate.unnamed", first + 1)
              : Component.translatable("custompaintings.editor.issue.id.duplicate", first + 1, firstName)));
        }
      }

      issues.addAll(fit(i, painting.image(), painting.blockWidth(), painting.blockHeight(), targetScale));
    }

    return new Result(issues);
  }

  /**
   * How an image fits its block size at the target scale: the image errors, the block-size checks,
   * and the resolution warnings and notices. Used for the whole pack, Import review and the Details tab.
   */
  public static List<Issue> fit(int index, @Nullable Image image, int blockWidth, int blockHeight, int targetScale) {
    boolean missing = image == null || image.isEmpty();
    return fit(index, missing ? 0 : image.width(), missing ? 0 : image.height(), blockWidth, blockHeight, targetScale);
  }

  /** {@link #fit(int, Image, int, int, int)} for an image of this size; 0 × 0 means no image. */
  public static List<Issue> fit(int index, int width, int height, int blockWidth, int blockHeight, int targetScale) {
    ArrayList<Issue> issues = new ArrayList<>();

    boolean blocksValid = blockWidth >= MIN_BLOCKS && blockHeight >= MIN_BLOCKS
        && blockWidth <= MAX_BLOCKS && blockHeight <= MAX_BLOCKS;
    if (!blocksValid) {
      issues.add(new Issue(Severity.ERROR, index, Field.BLOCKS,
          Component.translatable("custompaintings.editor.issue.blocks.range", MIN_BLOCKS, MAX_BLOCKS)));
    } else if (blockWidth > STABLE_BLOCKS || blockHeight > STABLE_BLOCKS) {
      issues.add(new Issue(Severity.WARNING, index, Field.BLOCKS,
          Component.translatable("custompaintings.editor.issue.blocks.large")));
    }

    if (width <= 0 || height <= 0) {
      issues.add(new Issue(Severity.ERROR, index, Field.IMAGE,
          Component.translatable("custompaintings.editor.issue.image.missing")));
      return issues;
    }
    if (width > MAX_IMAGE_SIZE || height > MAX_IMAGE_SIZE) {
      issues.add(new Issue(Severity.ERROR, index, Field.IMAGE,
          Component.translatable("custompaintings.editor.issue.image.tooLarge", MAX_IMAGE_SIZE)));
      return issues;
    }
    if (!blocksValid) {
      return issues;
    }

    double pixelsX = (double) width / blockWidth;
    double pixelsY = (double) height / blockHeight;
    boolean aspectMatches = aspectMatches(width, height, blockWidth, blockHeight);
    if (!aspectMatches) {
      issues.add(new Issue(Severity.WARNING, index, Field.IMAGE, Component.translatable(
          "custompaintings.editor.issue.fit.aspect", ratio(width, height), ratio(blockWidth, blockHeight))));
    }
    if (Math.min(pixelsX, pixelsY) < VANILLA_PIXELS_PER_BLOCK) {
      issues.add(new Issue(Severity.WARNING, index, Field.IMAGE,
          Component.translatable("custompaintings.editor.issue.fit.lowRes")));
    }
    if (Math.max(pixelsX, pixelsY) > MAX_USEFUL_PIXELS_PER_BLOCK) {
      issues.add(new Issue(Severity.WARNING, index, Field.IMAGE,
          Component.translatable("custompaintings.editor.issue.fit.plenty", MAX_USEFUL_PIXELS_PER_BLOCK)));
    }
    if (width > LARGE_IMAGE_SIZE || height > LARGE_IMAGE_SIZE) {
      issues.add(new Issue(Severity.WARNING, index, Field.IMAGE,
          Component.translatable("custompaintings.editor.issue.fit.large", LARGE_IMAGE_SIZE)));
    }

    int target = targetPixelsPerBlock(targetScale);
    if (aspectMatches && (pixelsX != target || pixelsY != target)) {
      issues.add(new Issue(Severity.NOTICE, index, Field.IMAGE, Component.translatable(
          "custompaintings.editor.issue.fit.offTarget", target, formatPixels(pixelsX))));
    }
    if (pixelsX != Math.rint(pixelsX) || pixelsY != Math.rint(pixelsY)) {
      issues.add(new Issue(Severity.NOTICE, index, Field.IMAGE, Component.translatable(
          "custompaintings.editor.issue.fit.uneven", formatPixels(Math.min(pixelsX, pixelsY)))));
    }
    return issues;
  }

  public static boolean isExactFit(@Nullable Image image, int blockWidth, int blockHeight, int targetScale) {
    int target = targetPixelsPerBlock(targetScale);
    return image != null && !image.isEmpty()
        && image.width() == blockWidth * target
        && image.height() == blockHeight * target;
  }

  /** Whether an image this size fills a painting this many blocks without visible stretching. */
  public static boolean aspectMatches(int width, int height, int blockWidth, int blockHeight) {
    double pixelsX = (double) width / blockWidth;
    double pixelsY = (double) height / blockHeight;
    return Math.abs(pixelsX / pixelsY - 1) <= ASPECT_TOLERANCE;
  }

  public static int targetPixelsPerBlock(int targetScale) {
    return VANILLA_PIXELS_PER_BLOCK * clampTargetScale(targetScale);
  }

  public static int clampTargetScale(int targetScale) {
    return Math.clamp(targetScale, MIN_TARGET_SCALE, MAX_TARGET_SCALE);
  }

  public static String formatPixels(double value) {
    return value == Math.rint(value) ? String.valueOf((long) value) : String.format("%.1f", value);
  }

  /** "4:3" for small whole ratios, otherwise "1.33:1". */
  public static String ratio(int width, int height) {
    int divisor = gcd(width, height);
    int a = width / divisor;
    int b = height / divisor;
    if (a <= 32 && b <= 32) {
      return a + ":" + b;
    }
    return String.format("%.2f:1", (double) width / height);
  }

  private static int gcd(int a, int b) {
    return b == 0 ? Math.max(1, a) : gcd(b, a % b);
  }

  public static Component displayName(PackData.Painting painting) {
    return Component.literal(painting.name().isBlank() ? painting.id() : painting.name());
  }

  private PackValidator() {
  }
}
