package me.roundaround.custompaintings.client.gui.widget;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.CommonColors;
import org.jetbrains.annotations.Nullable;

/**
 * A vanilla-looking checkbox that tells its listener whether Shift was held, for range selection. It can
 * show a dash for "some selected" and its message as a label, like a table's header checkbox.
 */
public class SelectBox extends AbstractButton {
  public static final int SIZE = 17;

  private static final Identifier SPRITE = Identifier.withDefaultNamespace("widget/checkbox");
  private static final Identifier HIGHLIGHTED_SPRITE = Identifier.withDefaultNamespace("widget/checkbox_highlighted");
  private static final Identifier SELECTED_SPRITE = Identifier.withDefaultNamespace("widget/checkbox_selected");
  private static final Identifier SELECTED_HIGHLIGHTED_SPRITE =
      Identifier.withDefaultNamespace("widget/checkbox_selected_highlighted");

  public interface Listener {
    void toggle(boolean extendRange);
  }

  private final Listener listener;
  private boolean selected;
  private boolean partial;
  private @Nullable Font labelFont;

  public SelectBox(Component message, boolean selected, Listener listener) {
    super(0, 0, SIZE, SIZE, message);
    this.selected = selected;
    this.listener = listener;
  }

  public boolean isSelected() {
    return this.selected;
  }

  public void setSelected(boolean selected) {
    this.selected = selected;
  }

  public void setPartial(boolean partial) {
    this.partial = partial;
  }

  /** Draws the message to the right of the box; the widget is then as wide as its layout makes it. */
  public SelectBox withLabel(Font font) {
    this.labelFont = font;
    return this;
  }

  @Override
  public void onPress(InputWithModifiers input) {
    this.listener.toggle(input.hasShiftDown());
  }

  @Override
  protected void extractContents(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    boolean highlighted = this.isHoveredOrFocused();
    Identifier sprite = this.selected
        ? (highlighted ? SELECTED_HIGHLIGHTED_SPRITE : SELECTED_SPRITE)
        : (highlighted ? HIGHLIGHTED_SPRITE : SPRITE);
    int x = this.getX();
    int y = this.getY() + (this.getHeight() - SIZE) / 2;
    context.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, SIZE, SIZE);
    if (this.partial && !this.selected) {
      context.fill(x + 4, y + 7, x + SIZE - 4, y + SIZE - 7, this.active ? CommonColors.WHITE : CommonColors.GRAY);
    }
    if (this.labelFont != null) {
      int color = this.active ? CommonColors.WHITE : CommonColors.GRAY;
      int textY = this.getY() + (this.getHeight() - this.labelFont.lineHeight) / 2 + 1;
      context.text(this.labelFont, this.getMessage(), x + SIZE + 4, textY, color, true);
    }
  }

  @Override
  protected void updateWidgetNarration(NarrationElementOutput output) {
    this.defaultButtonNarrationText(output);
  }
}
