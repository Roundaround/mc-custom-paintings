package me.roundaround.custompaintings.client.gui.screen.editor;

import me.roundaround.custompaintings.resource.file.Image;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

/**
 * A pack's icon fitted into a square, or vanilla's unknown icon when it has none. Its texture must be held, as by
 * {@link EditorTextures.Holder}, while it's shown.
 */
public class PackIconWidget extends AbstractWidget {
  public static final Identifier UNKNOWN_PACK = Identifier.withDefaultNamespace("textures/misc/unknown_pack.png");
  public static final Identifier UNKNOWN_WORLD = Identifier.withDefaultNamespace("textures/misc/unknown_server.png");

  private final @Nullable Image icon;
  private final Identifier fallback;

  public PackIconWidget(@Nullable Image icon, int size) {
    this(icon, size, UNKNOWN_PACK);
  }

  public PackIconWidget(@Nullable Image icon, int size, Identifier fallback) {
    super(0, 0, size, size, Component.empty());
    this.icon = icon;
    this.fallback = fallback;
    this.active = false;
  }

  @Override
  protected void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    draw(context, this.icon, this.fallback, this.getX(), this.getY(), Math.min(this.getWidth(), this.getHeight()));
  }

  public static void draw(GuiGraphicsExtractor context, @Nullable Image icon, int x, int y, int size) {
    draw(context, icon, UNKNOWN_PACK, x, y, size);
  }

  public static void draw(
      GuiGraphicsExtractor context, @Nullable Image icon, Identifier fallback, int x, int y, int size) {
    if (icon != null && !icon.isEmpty()) {
      float scale = Math.min((float) size / icon.width(), (float) size / icon.height());
      int w = Math.max(1, Math.round(icon.width() * scale));
      int h = Math.max(1, Math.round(icon.height() * scale));
      context.blit(RenderPipelines.GUI_TEXTURED, EditorTextures.textureId(icon), x + (size - w) / 2,
          y + (size - h) / 2, 0, 0, w, h, icon.width(), icon.height(), icon.width(), icon.height());
    } else {
      context.blit(RenderPipelines.GUI_TEXTURED, fallback, x, y, 0, 0, size, size, size, size);
    }
  }

  @Override
  protected void updateWidgetNarration(NarrationElementOutput output) {
  }
}
