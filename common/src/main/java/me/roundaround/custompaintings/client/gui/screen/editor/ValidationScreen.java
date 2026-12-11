package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.function.IntConsumer;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.ParentElementEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/**
 * The validation gate Save goes through. Errors block saving; with warnings only, Save anyway goes
 * ahead. Errors and warnings each get a section with one row per painting, headed by its number and its
 * problem (with the painting's name below), or "Multiple errors" / "Multiple warnings" over a list of
 * them; Go to opens it.
 */
public class ValidationScreen extends EditorScreen {

  private final PackValidator.Result result;
  private final List<PackData.Painting> paintings;
  private final IntConsumer goToPainting;
  private final Runnable goToPack;
  private final Component proceedLabel;
  private final @Nullable Runnable saveAnyway;

  // Rebuilt on resize: each row's height depends on how its message wraps.
  private ThreeSectionLayoutWidget layout;

  public ValidationScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      PackValidator.Result result,
      List<PackData.Painting> paintings,
      IntConsumer goToPainting,
      Runnable goToPack,
      Component proceedLabel,
      @Nullable Runnable saveAnyway) {
    super(Component.translatable(result.hasErrors()
        ? "custompaintings.editor.validation.errorsTitle"
        : "custompaintings.editor.validation.warningsTitle"), parent, minecraft);
    this.result = result;
    this.paintings = paintings;
    this.goToPainting = goToPainting;
    this.goToPack = goToPack;
    this.proceedLabel = proceedLabel;
    this.saveAnyway = saveAnyway;
  }

  @Override
  protected void init() {
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);
    this.layout.addHeader(LabelWidget.builder(this.font, summary(this.result))
        .alignTextCenterX()
        .hideBackground()
        .showShadow()
        .build());
    this.layout.setHeaderHeight(GuiUtil.DEFAULT_HEADER_FOOTER_HEIGHT + this.font.lineHeight + GuiUtil.PADDING);

    IssueList list = this.layout.addBody(new IssueList(this.minecraft, this.layout));
    List<PackValidator.Issue> problems = IssueMarks.problems(this.result.issues());
    for (PackValidator.Severity severity : List.of(PackValidator.Severity.ERROR, PackValidator.Severity.WARNING)) {
      TreeMap<Integer, List<PackValidator.Issue>> byPainting = new TreeMap<>();
      problems.stream()
          .filter((issue) -> issue.severity() == severity)
          .forEach((issue) -> byPainting.computeIfAbsent(issue.paintingIndex(), (index) -> new ArrayList<>()).add(issue));
      if (byPainting.isEmpty()) {
        continue;
      }
      list.addEntry(SectionEntry.factory(this.font, Component.translatable(severity == PackValidator.Severity.ERROR
          ? "custompaintings.editor.validation.section.errors"
          : "custompaintings.editor.validation.section.warnings").withColor(IssueMarks.color(severity))));
      byPainting.forEach((paintingIndex, issues) -> list.addEntry(IssueEntry.factory(
          this.font,
          severity,
          heading(paintingIndex, issues, severity),
          this.body(paintingIndex, issues),
          () -> this.goTo(paintingIndex))));
    }

    if (!this.result.hasErrors() && this.saveAnyway != null) {
      this.layout.addFooter(Button.builder(this.proceedLabel, (button) -> this.saveAnyway.run()).build());
    }
    this.layout.addFooter(Button.builder(CommonComponents.GUI_BACK, this::done).build());

    this.layout.visitWidgets(this::addRenderableWidget);
    this.layout.arrangeElements();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.rebuildWidgets();
    }
  }

  public static Component summary(PackValidator.Result result) {
    int errors = result.errors().size();
    int warnings = result.warnings().size();
    Component errorText = count("error", errors);
    Component warningText = count("warning", warnings);
    if (errors > 0 && warnings > 0) {
      return Component.translatable("custompaintings.editor.validation.and", errorText, warningText);
    }
    return errors > 0 ? errorText : warningText;
  }

  private static Component count(String noun, int count) {
    return count == 1
        ? Component.translatable("custompaintings.editor.validation." + noun)
        : Component.translatable("custompaintings.editor.validation." + noun + "s", count);
  }

  /**
   * "#10 • ID is longer than 32 characters": the number the Paintings tab shows, then the painting's one
   * problem in this section, or "Multiple errors" / "Multiple warnings".
   */
  private static Component heading(int paintingIndex, List<PackValidator.Issue> issues,
      PackValidator.Severity severity) {
    Component which = paintingIndex < 0
        ? Component.translatable("custompaintings.editor.validation.pack")
        : Component.translatable("custompaintings.editor.validation.index", paintingIndex + 1);
    Component what = issues.size() == 1
        ? issues.getFirst().message()
        : Component.translatable(severity == PackValidator.Severity.ERROR
            ? "custompaintings.editor.validation.multiple.errors"
            : "custompaintings.editor.validation.multiple.warnings");
    return Component.translatable("custompaintings.editor.validation.heading", which, what)
        .withColor(IssueMarks.color(severity));
  }

  /** The painting's name (or ID) under a single problem; each problem on a line of its own under several. */
  private Component body(int paintingIndex, List<PackValidator.Issue> issues) {
    if (issues.size() > 1) {
      MutableComponent body = Component.empty();
      for (int i = 0; i < issues.size(); i++) {
        if (i > 0) {
          body.append("\n");
        }
        body.append(Component.translatable("custompaintings.editor.validation.listed", issues.get(i).message()));
      }
      return body;
    }
    return paintingIndex < 0
        ? Component.empty()
        : PackValidator.displayName(this.paintings.get(paintingIndex)).copy().withColor(GuiUtil.LABEL_COLOR);
  }

  private void goTo(int paintingIndex) {
    if (paintingIndex < 0) {
      this.goToPack.run();
    } else {
      this.goToPainting.accept(paintingIndex);
    }
  }

  private static class IssueList extends ParentElementEntryListWidget<ParentElementEntryListWidget.Entry> {
    public IssueList(Minecraft minecraft, ThreeSectionLayoutWidget layout) {
      super(minecraft, layout);
    }
  }

  /** "Errors" or "Warnings", over that section's rows. */
  private static class SectionEntry extends ParentElementEntryListWidget.Entry {
    SectionEntry(Font font, int index, int left, int top, int width, Component text) {
      super(index, left, top, width, font.lineHeight + GuiUtil.PADDING);
      LinearLayoutWidget layout = this.addLayout(
          LinearLayoutWidget.horizontal(),
          (self) -> self.setPositionAndDimensions(
              this.getContentLeft(),
              this.getContentTop(),
              this.getContentWidth(),
              this.getContentHeight()));
      layout.add(LabelWidget.builder(font, text)
              .alignTextLeft()
              .alignTextBottom()
              .hideBackground()
              .showShadow()
              .build(),
          (parent, self) -> self.setSize(parent.getWidth(), parent.getHeight()));
      layout.visitWidgets(this::addDrawableChild);
    }

    static FlowListWidget.EntryFactory<SectionEntry> factory(Font font, Component text) {
      return (index, left, top, width) -> new SectionEntry(font, index, left, top, width, text);
    }
  }
}
