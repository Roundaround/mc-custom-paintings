package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.EditorConfirmScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** The pack's migrations, one row each, opened in the migration editor. */
public class MigrationsTab extends PackTab {
  private static final String KEY = "custompaintings.editor.editor.migrations.";
  private static final int WIDTH = 360;

  private final PanelList panel;
  private int builtWidth = -1;

  public MigrationsTab(
      @NotNull Minecraft client,
      @NotNull State state,
      @NotNull PackScreen screen) {
    super(client, state, screen, Component.translatable(KEY + "title"));

    this.layout.padding(GuiUtil.PADDING);
    this.panel = this.layout.add(new PanelList(this.client), (parent, self) -> {
      self.setSize(Math.min(WIDTH, parent.getInnerWidth()), parent.getInnerHeight());
    });
    this.subscriptions.add(this.state.migrations.subscribe(this::build));
  }

  @Override
  public void doLayout(ScreenRectangle tabArea) {
    super.doLayout(tabArea);
    // Wrapped rows measure their height when added, so a new width needs new rows.
    if (this.panel.getWidth() != this.builtWidth) {
      this.build(this.state.migrations.get());
    }
  }

  private void build(List<Migration> migrations) {
    this.builtWidth = this.panel.getWidth();
    this.panel.clearEntries();
    this.panel.addText(this.client.font, Component.translatable(KEY + "hint"));
    this.panel.add(Button.DEFAULT_HEIGHT, Button.builder(Component.translatable(KEY + "new"),
        (button) -> this.edit(-1)).build());

    if (migrations.isEmpty()) {
      this.panel.addText(this.client.font, Component.translatable(KEY + "empty"));
    }
    int editWidth = this.client.font.width(Component.translatable(KEY + "edit")) + 2 * GuiUtil.PADDING;
    int rowHeight = 2 * this.client.font.lineHeight + 4;
    for (int i = 0; i < migrations.size(); i++) {
      Migration migration = migrations.get(i);
      int index = i;
      LabelWidget label = LabelWidget.builder(this.client.font, lines(migration))
          .alignTextLeft()
          .alignTextCenterY()
          .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
          .lineSpacing(2)
          .hideBackground()
          .showShadow()
          .build();
      Button edit = Button.builder(Component.translatable(KEY + "edit"), (button) -> this.edit(index)).build();
      IconButtonWidget remove = IconButtonWidget.builder(BuiltinIcon.CANCEL_18, Constants.MOD_ID)
          .vanillaSize()
          .messageAndTooltip(Component.translatable(KEY + "remove"))
          .onPress((button) -> this.confirmRemove(index))
          .build();
      this.panel.add(rowHeight, new int[]{0, editWidth, IconButtonWidget.SIZE_V}, label, edit, remove);
    }
    this.panel.arrangeElements();
  }

  private static List<Component> lines(Migration migration) {
    int count = migration.pairs().size();
    Component pairs = Component.translatable(count == 1 ? KEY + "pairs.one" : KEY + "pairs", count);
    String description = migration.description() == null ? "" : migration.description();
    return List.of(
        Component.literal(migration.id()),
        description.isEmpty() ? pairs : Component.translatable(KEY + "line", description, pairs));
  }

  /** Opens the migration editor on the migration at {@code index}, or on a new one for -1. */
  private void edit(int index) {
    List<Migration> migrations = this.state.migrations.get();
    @Nullable Migration existing = index >= 0 && index < migrations.size() ? migrations.get(index) : null;
    this.client.gui.setScreen(new MigrationScreen(new ScreenParent(this.screen), this.client, this.state, existing,
        (migration) -> {
          this.client.gui.setScreen(this.screen);
          ArrayList<Migration> updated = new ArrayList<>(this.state.migrations.get());
          if (existing != null && updated.indexOf(existing) >= 0) {
            updated.set(updated.indexOf(existing), migration);
          } else {
            updated.add(migration);
          }
          this.state.migrations.set(List.copyOf(updated));
        }));
  }

  private void confirmRemove(int index) {
    List<Migration> migrations = this.state.migrations.get();
    if (index < 0 || index >= migrations.size()) {
      return;
    }
    Migration migration = migrations.get(index);
    this.client.gui.setScreen(new EditorConfirmScreen(
        (confirmed) -> {
          this.client.gui.setScreen(this.screen);
          if (confirmed) {
            ArrayList<Migration> updated = new ArrayList<>(this.state.migrations.get());
            updated.remove(migration);
            this.state.migrations.set(List.copyOf(updated));
          }
        },
        Component.translatable(KEY + "remove.title", migration.id()),
        Component.translatable(KEY + "remove.body"),
        Component.translatable(KEY + "remove.confirm"),
        CommonComponents.GUI_CANCEL));
  }
}
