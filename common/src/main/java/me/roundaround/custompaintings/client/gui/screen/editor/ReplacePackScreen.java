package me.roundaround.custompaintings.client.gui.screen.editor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.booleans.BooleanConsumer;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Asked when Save As finds something already at the chosen file name: replace it, optionally keeping a
 * backup, or go back. Something that isn't a painting pack can't be replaced. Cancel, and Esc, go back.
 */
public class ReplacePackScreen extends EditorScreen {
  private final @Nullable String backupName;
  private final BooleanConsumer replace;
  private boolean keepBackup = false;

  private ThreeSectionLayoutWidget layout;

  /** {@code backupName}: where a backup would go, or null when what's there isn't a pack. */
  public ReplacePackScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      String fileName,
      @Nullable String backupName,
      BooleanConsumer replace) {
    super(Component.translatable("custompaintings.editor.replace.title", fileName), parent, minecraft);
    this.backupName = backupName;
    this.replace = replace;
  }

  @Override
  protected void init() {
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);

    LinearLayoutWidget column = this.layout.addBody(
        LinearLayoutWidget.vertical().spacing(2 * GuiUtil.PADDING).defaultOffAxisContentAlignCenter());
    column.add(LabelWidget.builder(this.font, Component.translatable(this.backupName == null
            ? "custompaintings.editor.replace.notAPack"
            : "custompaintings.editor.replace.body"))
        .alignTextCenterX()
        .hideBackground()
        .showShadow()
        .build());

    if (this.backupName == null) {
      this.layout.addFooter(Button.builder(CommonComponents.GUI_BACK, this::done).build());
    } else {
      Checkbox backupBox = column.add(Checkbox.builder(Component.translatable("custompaintings.editor.saveAs.backup"),
              this.font)
          .selected(this.keepBackup)
          .onValueChange((checkbox, value) -> this.keepBackup = value)
          .build());
      backupBox.setTooltip(Tooltip.create(
          Component.translatable("custompaintings.editor.saveAs.backupHint", this.backupName)));
      this.layout.addFooter(Button.builder(Component.translatable("custompaintings.editor.saveAs.replace"),
          (button) -> this.replace.accept(this.keepBackup)).build());
      this.layout.addFooter(Button.builder(CommonComponents.GUI_CANCEL, this::done).build());
    }

    this.layout.visitWidgets(this::addRenderableWidget);
    this.repositionElements();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.layout.arrangeElements();
    }
  }
}
