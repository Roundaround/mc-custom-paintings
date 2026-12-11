package me.roundaround.custompaintings.client.gui.screen.editor;

import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/**
 * Vanilla's confirm screen, dimmed over a world like the rest of the editor, with room for a line of
 * details and one more widget under the message.
 */
public class EditorConfirmScreen extends ConfirmScreen {
  private @Nullable Component details;
  private @Nullable AbstractWidget extra;
  private @Nullable Runnable onEscape;

  public EditorConfirmScreen(
      BooleanConsumer callback,
      Component title,
      Component message,
      Component yesButton,
      Component noButton) {
    super(callback, title, message, yesButton, noButton);
  }

  public EditorConfirmScreen details(Component details) {
    this.details = details;
    return this;
  }

  public EditorConfirmScreen extra(AbstractWidget extra) {
    this.extra = extra;
    return this;
  }

  /** Esc runs {@code onEscape} instead of choosing No, for dialogs where No still goes ahead. */
  public EditorConfirmScreen onEscape(Runnable onEscape) {
    this.onEscape = onEscape;
    return this;
  }

  @Override
  protected void addAdditionalText() {
    if (this.details != null) {
      this.layout.addChild(new MultiLineTextWidget(this.details, this.font)
          .setMaxWidth(this.width - 50)
          .setMaxRows(4)
          .setCentered(true));
    }
    if (this.extra != null) {
      this.layout.addChild(this.extra);
    }
  }

  @Override
  public boolean keyPressed(KeyEvent event) {
    if (this.onEscape != null && event.isEscape()) {
      this.onEscape.run();
      return true;
    }
    return super.keyPressed(event);
  }

  @Override
  public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
    super.extractBackground(graphics, mouseX, mouseY, a);
    EditorScreen.dimWorld(graphics, this.minecraft, this.width, this.height);
  }
}
