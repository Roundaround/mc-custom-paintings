package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.function.IntUnaryOperator;

import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.ParentElementEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;

/**
 * A scrolling side panel of rows, each a few widgets side by side: the Paintings tab's tools and the
 * painting editor's Details. No list background, so it sits on the screen like the rest of the tab.
 */
public class PanelList extends ParentElementEntryListWidget<PanelList.Row> {
  public static final int HEADING_COLOR = 0xFFFFD65A;

  public PanelList(Minecraft client) {
    super(client, 0, 0, 100, 100);
    this.setRowSpacing(GuiUtil.PADDING / 2);
  }

  @Override
  protected void renderListBackground(GuiGraphicsExtractor context) {
  }

  @Override
  protected void renderListBorders(GuiGraphicsExtractor context) {
  }

  public void add(int height, AbstractWidget... widgets) {
    this.add(height, new int[widgets.length], widgets);
  }

  /** {@code widths} of 0 share what's left equally. */
  public void add(int height, int[] widths, AbstractWidget... widgets) {
    this.addEntry((index, left, top, width) -> new Row(index, left, top, width, height, widths, widgets));
  }

  /** A row whose height follows the panel's width, for text that wraps. */
  public void add(IntUnaryOperator heightForWidth, int[] widths, AbstractWidget... widgets) {
    this.addEntry((index, left, top, width) -> new Row(index, left, top, width, heightForWidth.applyAsInt(width),
        widths, widgets));
  }

  /** Wrapped text, its row as tall as the lines it takes at the panel's width. */
  public LabelWidget addText(Font font, Component text) {
    LabelWidget label = LabelWidget.builder(font, text)
        .alignTextLeft()
        .alignTextTop()
        .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
        .lineSpacing(1)
        .hideBackground()
        .showShadow()
        .build();
    this.add((rowWidth) -> {
      // Wrapped narrower than the label: the row's padding and the scrollbar take some of its width.
      int width = Math.max(20, rowWidth - 4 * GuiUtil.PADDING - GuiUtil.SCROLLBAR_WIDTH);
      int lines = Math.max(1, font.split(text, width).size());
      int height = lines * (font.lineHeight + 1) - 1;
      label.setMaxLines(lines);
      label.setHeight(height);
      return height;
    }, new int[]{0}, label);
    return label;
  }

  /** Nothing, for a row with fewer widgets than its neighbours. */
  public AbstractWidget emptyCell() {
    return LabelWidget.builder(this.client.font, Component.empty()).hideBackground().build();
  }

  /** A section heading, in the panel's heading colour. */
  public static LabelWidget heading(Font font, Component text) {
    return LabelWidget.builder(font, text)
        .alignTextLeft()
        .alignTextBottom()
        .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
        .hideBackground()
        .showShadow()
        .color(HEADING_COLOR)
        .build();
  }

  public static class Row extends ParentElementEntryListWidget.Entry {
    Row(int index, int x, int y, int width, int height, int[] widths, AbstractWidget[] widgets) {
      super(index, x, y, width, height);
      LinearLayoutWidget layout = this.addLayout(
          LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING / 2).defaultOffAxisContentAlignCenter(),
          (self) -> self.setPositionAndDimensions(
              this.getContentLeft(),
              this.getContentTop(),
              this.getContentWidth(),
              this.getContentHeight()));
      for (int i = 0; i < widgets.length; i++) {
        int fixed = widths[i];
        layout.add(widgets[i], (parent, self) -> {
          int flexible = 0;
          int used = parent.getSpacing() * (widgets.length - 1);
          for (int w : widths) {
            if (w > 0) {
              used += w;
            } else {
              flexible++;
            }
          }
          int share = flexible == 0 ? 0 : Math.max(0, (parent.getWidth() - used) / flexible);
          self.setWidth(fixed > 0 ? fixed : share);
          self.setHeight(Math.min(self.getHeight() == 0 ? height : self.getHeight(), height));
        });
      }
      layout.visitWidgets(this::addDrawableChild);
    }
  }
}
