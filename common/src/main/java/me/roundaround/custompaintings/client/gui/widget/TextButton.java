package me.roundaround.custompaintings.client.gui.widget;

import java.util.function.Consumer;

import me.roundaround.trove.client.gui.util.GuiUtil;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.network.chat.Component;

/**
 * Coloured text that acts as a button, underlined while hovered and cut short with "…" when it doesn't
 * fit: status counts, problem lines.
 */
public class TextButton extends AbstractButton {
  public enum Align {
    START,
    CENTER,
    END
  }

  private final Font font;
  private final Consumer<TextButton> onPress;
  private int color;
  private Align align = Align.START;

  public TextButton(Font font, Component message, int color, Consumer<TextButton> onPress) {
    super(0, 0, font.width(message), font.lineHeight, message);
    this.font = font;
    this.color = color;
    this.onPress = onPress;
  }

  public TextButton align(Align align) {
    this.align = align;
    return this;
  }

  public void setColor(int color) {
    this.color = color;
  }

  public int getTextWidth() {
    return this.font.width(this.getMessage());
  }

  @Override
  public void onPress(InputWithModifiers input) {
    this.onPress.accept(this);
  }

  @Override
  protected void extractContents(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    Component text = this.isHoveredOrFocused() && this.active
        ? this.getMessage().copy().withStyle((style) -> style.withUnderlined(true))
        : this.getMessage();
    int textWidth = this.font.width(text);
    int y = this.getY() + (this.getHeight() - this.font.lineHeight + 1) / 2;
    if (textWidth > this.getWidth()) {
      GuiUtil.drawTruncatedText(context, this.font, text, this.getX(), y, this.color, true, this.getWidth());
      return;
    }
    int x = switch (this.align) {
      case START -> this.getX();
      case CENTER -> this.getX() + (this.getWidth() - textWidth) / 2;
      case END -> this.getX() + this.getWidth() - textWidth;
    };
    context.text(this.font, text, x, y, this.color, true);
  }

  @Override
  protected void updateWidgetNarration(NarrationElementOutput output) {
    this.defaultButtonNarrationText(output);
  }
}
