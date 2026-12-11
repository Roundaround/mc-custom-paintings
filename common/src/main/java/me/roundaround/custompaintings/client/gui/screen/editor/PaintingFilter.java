package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import net.minecraft.network.chat.Component;

/** Which paintings the Paintings tab shows: a search plus the side panel's filters. */
public record PaintingFilter(
    String search,
    boolean missingImage,
    boolean missingId,
    boolean hasProblems,
    Compare widthCompare,
    int width,
    Compare heightCompare,
    int height) {
  public static final PaintingFilter NONE = new PaintingFilter("", false, false, false, Compare.ANY, 1, Compare.ANY, 1);

  public enum Compare {
    ANY("any"),
    EQUAL("="),
    LESS("<"),
    GREATER(">");

    private final String symbol;

    Compare(String symbol) {
      this.symbol = symbol;
    }

    public Component label() {
      return this == ANY
          ? Component.translatable("custompaintings.editor.filter.any")
          : Component.literal(this.symbol);
    }

    public boolean test(int value, int against) {
      return switch (this) {
        case ANY -> true;
        case EQUAL -> value == against;
        case LESS -> value < against;
        case GREATER -> value > against;
      };
    }
  }

  /** Any filter besides the search. */
  public boolean isFiltering() {
    return this.missingImage || this.missingId || this.hasProblems
        || this.widthCompare != Compare.ANY || this.heightCompare != Compare.ANY;
  }

  public PaintingFilter withSearch(String search) {
    return new PaintingFilter(search, this.missingImage, this.missingId, this.hasProblems, this.widthCompare,
        this.width, this.heightCompare, this.height);
  }

  public PaintingFilter withMissingImage(boolean missingImage) {
    return new PaintingFilter(this.search, missingImage, this.missingId, this.hasProblems, this.widthCompare,
        this.width, this.heightCompare, this.height);
  }

  public PaintingFilter withMissingId(boolean missingId) {
    return new PaintingFilter(this.search, this.missingImage, missingId, this.hasProblems, this.widthCompare,
        this.width, this.heightCompare, this.height);
  }

  public PaintingFilter withHasProblems(boolean hasProblems) {
    return new PaintingFilter(this.search, this.missingImage, this.missingId, hasProblems, this.widthCompare,
        this.width, this.heightCompare, this.height);
  }

  public PaintingFilter withWidth(Compare compare, int width) {
    return new PaintingFilter(this.search, this.missingImage, this.missingId, this.hasProblems, compare, width,
        this.heightCompare, this.height);
  }

  public PaintingFilter withHeight(Compare compare, int height) {
    return new PaintingFilter(this.search, this.missingImage, this.missingId, this.hasProblems, this.widthCompare,
        this.width, compare, height);
  }

  /** Keeps the search, drops every other filter. */
  public PaintingFilter cleared() {
    return NONE.withSearch(this.search);
  }

  public boolean matches(PackData.Painting painting, List<PackValidator.Issue> issues) {
    if (this.missingImage && painting.image() != null && !painting.image().isEmpty()) {
      return false;
    }
    if (this.missingId && !painting.id().isBlank()) {
      return false;
    }
    if (this.hasProblems && issues.stream().noneMatch((issue) -> issue.isError() || issue.isWarning())) {
      return false;
    }
    if (!this.widthCompare.test(painting.blockWidth(), this.width)
        || !this.heightCompare.test(painting.blockHeight(), this.height)) {
      return false;
    }
    String query = sanitize(this.search);
    return query.isEmpty() || Stream.of(painting.id(), painting.name(), painting.artist())
        .map(PaintingFilter::sanitize)
        .anyMatch((value) -> value.contains(query));
  }

  private static String sanitize(String text) {
    return text == null ? "" : text.toLowerCase(Locale.ROOT).replace(" ", "");
  }
}
