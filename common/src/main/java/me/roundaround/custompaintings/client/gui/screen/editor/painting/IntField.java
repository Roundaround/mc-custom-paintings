package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.function.IntConsumer;

import me.roundaround.custompaintings.client.gui.screen.editor.IssueMarks;
import me.roundaround.trove.client.gui.util.GuiUtil;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.network.chat.Component;

/** Digits only; a value outside {@code min..max} turns red and isn't passed on. */
class IntField extends EditBox {
  private final int min;
  private final int max;
  private boolean updating;

  IntField(Font font, Component narration, int min, int max, int value, IntConsumer onChange) {
    super(font, 0, Button.DEFAULT_HEIGHT, narration);
    this.min = min;
    this.max = max;
    this.setMaxLength(String.valueOf(max).length());
    this.setInt(value);
    this.setResponder((text) -> {
      if (this.updating) {
        return;
      }
      int parsed = this.parse(text);
      this.setTextColor(parsed < 0 ? IssueMarks.ERROR_COLOR : GuiUtil.LABEL_COLOR);
      if (parsed >= 0) {
        onChange.accept(parsed);
      }
    });
  }

  @Override
  public boolean charTyped(CharacterEvent event) {
    return Character.isDigit(event.codepoint()) && super.charTyped(event);
  }

  /** Shows {@code value} unless the field already reads it, without passing it on. */
  void setInt(int value) {
    if (this.parse(this.getValue()) == value) {
      return;
    }
    this.updating = true;
    this.setValue(String.valueOf(value));
    this.setCursorPosition(0);
    this.setHighlightPos(0);
    this.setTextColor(GuiUtil.LABEL_COLOR);
    this.updating = false;
  }

  /** The value shown, or -1 when it isn't a number in range. */
  int getInt() {
    return this.parse(this.getValue());
  }

  int getMin() {
    return this.min;
  }

  int getMax() {
    return this.max;
  }

  /** Steps the value by {@code delta} within its range, passing it on as if typed. */
  void step(int delta) {
    int current = this.getInt();
    int next = Math.clamp((long) (current < 0 ? this.min : current) + delta, this.min, this.max);
    this.setValue(String.valueOf(next));
    this.setCursorPosition(0);
    this.setHighlightPos(0);
  }

  /** The value, or -1 when it isn't a number in range. */
  private int parse(String text) {
    try {
      int value = Integer.parseInt(text);
      return value >= this.min && value <= this.max ? value : -1;
    } catch (NumberFormatException e) {
      return -1;
    }
  }
}
