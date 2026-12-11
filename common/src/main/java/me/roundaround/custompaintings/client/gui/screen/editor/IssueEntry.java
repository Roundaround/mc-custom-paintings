package me.roundaround.custompaintings.client.gui.screen.editor;

import org.jetbrains.annotations.Nullable;

import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.EmptyWidget;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.ParentElementEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * One problem in a list: its mark, a heading on one line and a body wrapped below it, with a Go to
 * button when there is somewhere to go. Its height follows the wrapped body, so lists of these are
 * rebuilt on resize.
 */
public class IssueEntry extends ParentElementEntryListWidget.Entry {
  private static final int BUTTON_WIDTH = 60;
  private static final int LINE_HEIGHT_PADDING = 1;

  private final PackValidator.Severity severity;

  private IssueEntry(
      Font font,
      int index,
      int x,
      int y,
      int width,
      PackValidator.Severity severity,
      Component heading,
      Component body,
      @Nullable Runnable goTo) {
    super(index, x, y, width, height(font, width, body, goTo != null));
    this.severity = severity;
    int lineHeight = font.lineHeight + LINE_HEIGHT_PADDING;
    int bodyLines = bodyLines(font, width, body, goTo != null);
    int buttonSpace = goTo == null ? 0 : BUTTON_WIDTH + GuiUtil.PADDING;

    LinearLayoutWidget layout = this.addLayout(
        LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
        (self) -> self.setPositionAndDimensions(
            this.getContentLeft(),
            this.getContentTop(),
            this.getContentWidth(),
            this.getContentHeight()));

    layout.add(new EmptyWidget(), (parent, self) -> self.setSize(IssueMarks.INLINE_WIDTH, this.getContentHeight()));
    LinearLayoutWidget text = layout.add(
        LinearLayoutWidget.vertical().spacing(0).defaultOffAxisContentAlignStart(),
        (parent, self) -> self.setDimensions(
            parent.getWidth() - IssueMarks.INLINE_WIDTH - parent.getSpacing() - buttonSpace,
            this.getContentHeight()));
    text.add(LabelWidget.builder(font, heading)
            .alignTextLeft()
            .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
            .hideBackground()
            .showShadow()
            .build(),
        (parent, self) -> self.setSize(parent.getWidth(), lineHeight));
    text.add(LabelWidget.builder(font, body)
            .alignTextLeft()
            .alignTextTop()
            .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
            .maxLines(bodyLines)
            .lineSpacing(LINE_HEIGHT_PADDING)
            .hideBackground()
            .showShadow()
            .color(IssueMarks.NOTICE_COLOR)
            .build(),
        (parent, self) -> self.setSize(parent.getWidth(), bodyLines * lineHeight));

    if (goTo != null) {
      layout.add(Button.builder(Component.translatable("custompaintings.editor.validation.goTo"), (b) -> goTo.run())
          .width(BUTTON_WIDTH)
          .build());
    }

    layout.visitWidgets(this::addDrawableChild);
  }

  @Override
  protected void renderContent(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    super.renderContent(context, mouseX, mouseY, delta);
    IssueMarks.drawMark(context, this.severity, this.getContentLeft(), this.getContentTop() - 2);
  }

  // The entry's padding isn't known until it exists, so wrap a little narrower than the label will be.
  private static int textWidth(int entryWidth, boolean hasButton) {
    int buttonSpace = hasButton ? BUTTON_WIDTH + GuiUtil.PADDING : 0;
    return Math.max(40, entryWidth - IssueMarks.INLINE_WIDTH - buttonSpace - 4 * GuiUtil.PADDING);
  }

  private static int bodyLines(Font font, int entryWidth, Component body, boolean hasButton) {
    return body.getString().isEmpty() ? 0 : Math.max(1, font.split(body, textWidth(entryWidth, hasButton)).size());
  }

  private static int height(Font font, int entryWidth, Component body, boolean hasButton) {
    int lines = 1 + bodyLines(font, entryWidth, body, hasButton);
    return Math.max(Button.DEFAULT_HEIGHT, lines * (font.lineHeight + LINE_HEIGHT_PADDING));
  }

  public static FlowListWidget.EntryFactory<IssueEntry> factory(
      Font font,
      PackValidator.Severity severity,
      Component heading,
      Component body,
      @Nullable Runnable goTo) {
    return (index, left, top, width) -> new IssueEntry(font, index, left, top, width, severity, heading, body, goTo);
  }
}
