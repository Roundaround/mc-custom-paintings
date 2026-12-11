package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.util.List;
import java.util.stream.Stream;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.IssueEntry;
import me.roundaround.custompaintings.client.gui.screen.editor.IssueMarks;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.client.gui.screen.editor.ValidationScreen;
import me.roundaround.custompaintings.client.gui.widget.ImageButtonWidget;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorScreen;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.ParentElementEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.CommonColors;

/**
 * Everything wrong with one painting, opened from its problem line: the painting as its row shows it,
 * then each problem with a longer explanation of what it means and how to fix it.
 */
public class ProblemsScreen extends EditorScreen {
  private final PackData.Painting painting;
  private final List<PackValidator.Issue> issues;

  // Rebuilt on resize: each problem's height depends on how its explanation wraps.
  private ThreeSectionLayoutWidget layout;

  public ProblemsScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      int paintingIndex,
      PackData.Painting painting,
      List<PackValidator.Issue> issues) {
    super(Component.translatable("custompaintings.editor.problems.title", paintingIndex + 1), parent, minecraft);
    this.painting = painting;
    this.issues = issues;
  }

  @Override
  protected void init() {
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);
    this.layout.addHeader(LabelWidget.builder(this.font, ValidationScreen.summary(new PackValidator.Result(this.issues)))
        .alignTextCenterX()
        .hideBackground()
        .showShadow()
        .build());
    this.layout.setHeaderHeight(GuiUtil.DEFAULT_HEADER_FOOTER_HEIGHT + this.font.lineHeight + GuiUtil.PADDING);

    ProblemList list = this.layout.addBody(new ProblemList(this.minecraft, this.layout));
    list.addEntry(PaintingEntry.factory(this.font, this.painting, this.issues));
    for (PackValidator.Issue issue : IssueMarks.problems(this.issues)) {
      list.addEntry(IssueEntry.factory(
          this.font,
          issue.severity(),
          issue.message().copy().withColor(IssueMarks.color(issue.severity())),
          issue.detail(),
          null));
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

  private static class ProblemList extends ParentElementEntryListWidget<ParentElementEntryListWidget.Entry> {
    ProblemList(Minecraft minecraft, ThreeSectionLayoutWidget layout) {
      super(minecraft, layout);
    }
  }

  /** The painting's image and its ID, Name, Artist and Blocks lines, marked as on the Paintings tab. */
  private static class PaintingEntry extends ParentElementEntryListWidget.Entry {
    private static final Component LINE_ID = Component.translatable("custompaintings.editor.editor.paintings.id");
    private static final Component LINE_NAME = Component.translatable("custompaintings.editor.editor.paintings.name");
    private static final Component LINE_ARTIST = Component.translatable(
        "custompaintings.editor.editor.paintings.artist");
    private static final Component LINE_BLOCKS = Component.translatable(
        "custompaintings.editor.editor.paintings.blocks");
    private static final Component NO_ID = Component.translatable("custompaintings.editor.editor.paintings.noId");
    private static final int GAP_BELOW = 2 * GuiUtil.PADDING;

    private final ImageButtonWidget image;
    private final @Nullable PackValidator.Severity imageSeverity;

    PaintingEntry(
        Font font,
        int index,
        int left,
        int top,
        int width,
        PackData.Painting painting,
        List<PackValidator.Issue> issues) {
      super(index, left, top, width, 4 * font.lineHeight + 3 + GAP_BELOW);
      this.imageSeverity = IssueMarks.worst(issues, PackValidator.Field.IMAGE);

      LinearLayoutWidget layout = this.addLayout(
          LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
          (self) -> self.setPositionAndDimensions(
              this.getContentLeft(),
              this.getContentTop(),
              this.getContentWidth(),
              this.getContentHeight() - GAP_BELOW));

      this.image = layout.add(
          new ImageButtonWidget(Component.empty(), (button) -> {
          }, State::getImageTextureId, painting.image()),
          (parent, self) -> self.setSize(parent.getHeight(), parent.getHeight()));
      this.image.active = false;

      LinearLayoutWidget text = layout.add(
          LinearLayoutWidget.vertical().spacing(1).defaultOffAxisContentAlignStart(),
          (parent, self) -> self.setWidth(parent.getUnusedSpace(self)));
      int headerWidth = Stream.of(LINE_ID, LINE_NAME, LINE_ARTIST, LINE_BLOCKS)
          .mapToInt(font::width)
          .max()
          .orElse(1);
      boolean noId = painting.id() == null || painting.id().isEmpty();
      line(text, font, headerWidth, LINE_ID, noId ? NO_ID : Component.literal(painting.id()),
          IssueMarks.color(IssueMarks.worst(issues, PackValidator.Field.ID), GuiUtil.LABEL_COLOR));
      line(text, font, headerWidth, LINE_NAME, Component.nullToEmpty(painting.name()), GuiUtil.LABEL_COLOR);
      line(text, font, headerWidth, LINE_ARTIST, Component.nullToEmpty(painting.artist()), GuiUtil.LABEL_COLOR);
      line(text, font, headerWidth, LINE_BLOCKS,
          Component.translatable("custompaintings.editor.editor.paintings.blocks.value", painting.blockWidth(),
              painting.blockHeight()),
          IssueMarks.color(IssueMarks.worst(issues, PackValidator.Field.BLOCKS), GuiUtil.LABEL_COLOR));

      layout.visitWidgets(this::addDrawableChild);
    }

    private static void line(
        LinearLayoutWidget text,
        Font font,
        int headerWidth,
        Component header,
        Component value,
        int color) {
      LinearLayoutWidget line = LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING / 2);
      line.add(LabelWidget.builder(font, header)
          .hideBackground()
          .showShadow()
          .width(headerWidth)
          .color(CommonColors.LIGHT_GRAY)
          .build());
      line.add(LabelWidget.builder(font, value)
              .alignTextLeft()
              .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
              .hideBackground()
              .showShadow()
              .color(color)
              .build(),
          (parent, self) -> self.setWidth(parent.getWidth() - parent.getSpacing() - headerWidth));
      text.add(line, (parent, self) -> self.setWidth(parent.getWidth()));
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
      super.renderContent(context, mouseX, mouseY, delta);
      IssueMarks.drawMark(context, this.imageSeverity, this.image.getImageBounds().left(),
          this.image.getImageBounds().top());
    }

    static FlowListWidget.EntryFactory<PaintingEntry> factory(
        Font font,
        PackData.Painting painting,
        List<PackValidator.Issue> issues) {
      return (index, left, top, width) -> new PaintingEntry(font, index, left, top, width, painting, issues);
    }
  }
}
