package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.concurrent.CompletionException;

import org.jetbrains.annotations.NotNull;

import me.roundaround.trove.client.gui.scaffold.BaseScreen;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * An editor screen. Over a world it dims what vanilla's blur lets through, so text stays readable
 * however bright the world behind it is, or with the blur turned off.
 */
public abstract class EditorScreen extends BaseScreen {
  private static final int WORLD_DIM = 0x80000000;

  protected EditorScreen(@NotNull Component title, @NotNull ScreenParent parent, @NotNull Minecraft minecraft) {
    super(title, parent, minecraft);
  }

  @Override
  public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
    super.extractBackground(graphics, mouseX, mouseY, a);
    dimWorld(graphics, this.minecraft, this.width, this.height);
  }

  /** The failure under the wrapping a worker thread adds, for a message fit to show. */
  protected static Throwable rootCause(Throwable error) {
    Throwable cause = error;
    while (cause.getCause() != null && (cause instanceof CompletionException || cause.getMessage() == null)) {
      cause = cause.getCause();
    }
    return cause;
  }

  /** The editor's dimming, for screens that can't extend this one. */
  public static void dimWorld(GuiGraphicsExtractor graphics, Minecraft minecraft, int width, int height) {
    if (minecraft.level != null) {
      graphics.fill(0, 0, width, height, WORLD_DIM);
    }
  }
}
