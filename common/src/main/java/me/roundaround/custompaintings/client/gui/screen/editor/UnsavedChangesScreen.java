package me.roundaround.custompaintings.client.gui.screen.editor;

import org.jetbrains.annotations.NotNull;

import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Asked before unsaved changes would be lost. Cancel, and Esc, return to the editor. */
public class UnsavedChangesScreen extends EditorScreen {
  private final ThreeSectionLayoutWidget layout = new ThreeSectionLayoutWidget(this);
  private final String packName;
  private final Runnable save;
  private final Runnable discard;

  public UnsavedChangesScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      String packName,
      Runnable save,
      Runnable discard) {
    super(Component.translatable("custompaintings.editor.unsaved.title"), parent, minecraft);
    this.packName = packName;
    this.save = save;
    this.discard = discard;
  }

  @Override
  protected void init() {
    this.layout.addHeader(this.font, this.title);
    this.layout.addBody(LabelWidget.builder(
            this.font,
            Component.translatable("custompaintings.editor.unsaved.body", this.packName))
        .alignTextCenterX()
        .hideBackground()
        .showShadow()
        .build());

    this.layout.addFooter(Button.builder(
        Component.translatable("custompaintings.editor.save"),
        (button) -> this.save.run()).build());
    this.layout.addFooter(Button.builder(
        Component.translatable("custompaintings.editor.unsaved.discard"),
        (button) -> this.discard.run()).build());
    this.layout.addFooter(Button.builder(CommonComponents.GUI_CANCEL, this::done).build());

    this.layout.visitWidgets(this::addRenderableWidget);
    this.repositionElements();
  }

  @Override
  protected void repositionElements() {
    this.layout.arrangeElements();
  }
}
