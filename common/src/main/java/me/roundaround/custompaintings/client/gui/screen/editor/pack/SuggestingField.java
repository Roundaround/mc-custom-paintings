package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

/** A text box that shows the rest of the first matching candidate in grey; Tab takes it. */
class SuggestingField extends EditBox {
  private final Supplier<List<String>> candidates;
  private @Nullable String completion;

  SuggestingField(Font font, Component narration, String value, Supplier<List<String>> candidates,
      Consumer<String> onChange) {
    super(font, 0, Button.DEFAULT_HEIGHT, narration);
    this.candidates = candidates;
    this.setMaxLength(128);
    this.setValue(value);
    this.setCursorPosition(0);
    this.setHighlightPos(0);
    this.setResponder((text) -> {
      this.suggest();
      onChange.accept(text);
    });
  }

  private void suggest() {
    String value = this.getValue();
    this.completion = value.isEmpty() ? null : this.candidates.get()
        .stream()
        .filter((candidate) -> candidate.startsWith(value) && candidate.length() > value.length())
        .findFirst()
        .orElse(null);
    this.setSuggestion(this.completion == null ? null : this.completion.substring(value.length()));
  }

  @Override
  public boolean keyPressed(KeyEvent event) {
    if (this.completion != null && event.isCycleFocus() && !event.hasShiftDown()) {
      this.setValue(this.completion);
      return true;
    }
    return super.keyPressed(event);
  }

  @Override
  public void setFocused(boolean focused) {
    super.setFocused(focused);
    if (focused) {
      this.suggest();
    } else {
      this.setSuggestion(null);
      this.completion = null;
    }
  }
}
