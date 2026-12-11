package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.Comparator;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;

/**
 * How the editor marks problems: the part of a painting a problem is about is marked (vanilla's
 * Select World "!" on an image, a red or yellow ID or size), and a problem line says what it is.
 * Clean paintings get no mark.
 */
public final class IssueMarks {
  public static final int ERROR_COLOR = 0xFFFF7B7B;
  public static final int WARNING_COLOR = 0xFFFFD65A;
  public static final int NOTICE_COLOR = 0xFFBDBDBD;
  public static final int OK_COLOR = 0xFF7EE07E;

  private static final Identifier WARNING_SPRITE = Identifier.withDefaultNamespace("world_list/warning_highlighted");
  private static final Identifier ERROR_SPRITE = Identifier.withDefaultNamespace("world_list/error_highlighted");
  // The 32 × 32 sprite's "!" spans x 6–11, y 5–26; at 16 px it lands 2 px in from the box's corner.
  private static final int SPRITE_SIZE = 16;
  private static final int SPRITE_OFFSET_X = -1;
  private static final int SPRITE_OFFSET_Y = 0;
  /** Room the mark needs when it leads a line of text rather than sitting on an image. */
  public static final int INLINE_WIDTH = 6;

  /** Errors and warnings, worst first; notices only show on the painting itself. */
  public static List<PackValidator.Issue> problems(List<PackValidator.Issue> issues) {
    return issues.stream()
        .filter((issue) -> issue.isError() || issue.isWarning())
        .sorted(Comparator.comparing(PackValidator.Issue::severity))
        .toList();
  }

  /** The worst error or warning, or null when there is none. */
  public static @Nullable PackValidator.Severity worst(List<PackValidator.Issue> issues) {
    List<PackValidator.Issue> problems = problems(issues);
    return problems.isEmpty() ? null : problems.getFirst().severity();
  }

  /** The worst error or warning about {@code field}, or null when there is none. */
  public static @Nullable PackValidator.Severity worst(List<PackValidator.Issue> issues, PackValidator.Field field) {
    return worst(issues.stream().filter((issue) -> issue.field() == field).toList());
  }

  public static int color(PackValidator.Severity severity) {
    return switch (severity) {
      case ERROR -> ERROR_COLOR;
      case WARNING -> WARNING_COLOR;
      case NOTICE -> NOTICE_COLOR;
    };
  }

  public static int color(@Nullable PackValidator.Severity severity, int fallback) {
    return severity == null ? fallback : color(severity);
  }

  /** One issue per line, each in its own colour, for a tooltip; null when there are none. */
  public static @Nullable Component lines(List<PackValidator.Issue> issues) {
    if (issues.isEmpty()) {
      return null;
    }
    MutableComponent text = Component.empty();
    for (int i = 0; i < issues.size(); i++) {
      if (i > 0) {
        text.append("\n");
      }
      text.append(issues.get(i).message().copy().withColor(color(issues.get(i).severity())));
    }
    return text;
  }

  /** "+2 more" after the problem line, or empty when it is the only one. */
  public static Component more(int others) {
    return others <= 0 ? Component.empty() : Component.translatable("custompaintings.editor.issue.more", others);
  }

  /** Vanilla's Select World "!" in the top-left corner of the box at {@code x}, {@code y}. */
  public static void drawMark(GuiGraphicsExtractor context, @Nullable PackValidator.Severity severity, int x, int y) {
    if (severity == null || severity == PackValidator.Severity.NOTICE) {
      return;
    }
    Identifier sprite = severity == PackValidator.Severity.ERROR ? ERROR_SPRITE : WARNING_SPRITE;
    context.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x + SPRITE_OFFSET_X, y + SPRITE_OFFSET_Y, SPRITE_SIZE,
        SPRITE_SIZE);
  }

  private IssueMarks() {
  }
}
