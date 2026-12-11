package me.roundaround.custompaintings.client.gui.screen.editor;

import me.roundaround.trove.client.gui.widget.drawable.DrawableWidget;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Vanilla's Select World "!" leading a line of text about a problem. */
public class IssueMarkWidget extends DrawableWidget {
  private final PackValidator.Severity severity;

  public IssueMarkWidget(Font font, PackValidator.Severity severity) {
    super(IssueMarks.INLINE_WIDTH, font.lineHeight);
    this.severity = severity;
  }

  @Override
  public void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    IssueMarks.drawMark(context, this.severity, this.getX(), this.getY() - 2);
  }
}
