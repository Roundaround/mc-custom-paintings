package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.ArrayList;
import java.util.List;

import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.ParentElementEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/**
 * The image tools, then the list of edits made so far: each can be changed in its tool or removed,
 * and Undo and Redo step through them.
 */
public class ImageTab extends PaintingTab {
  private static final String KEY = "custompaintings.editor.image.";
  private static final int EDIT_ROW_HEIGHT = IconButtonWidget.SIZE_M + 2;
  private static final int EDIT_ROW_MARGIN = 1;

  private final PaintingScreen screen;
  private final ArrayList<Button> needImage = new ArrayList<>();
  private final EditList editList;

  public ImageTab(Minecraft client, State state, PaintingScreen screen) {
    super(client, state, Component.translatable("custompaintings.editor.painting.image"));
    this.screen = screen;

    this.toolRow(this.tool("replace", false, screen::browseReplacement));
    this.toolRow(
        this.tool("crop", true, () -> screen.openNewTool(EditOperation.Crop.class)),
        this.tool("scale", true, () -> screen.openNewTool(EditOperation.Scale.class)));
    this.toolRow(
        this.tool("invert", true, () -> state.addOperation(new EditOperation.Invert())),
        this.tool("rotate", true, () -> state.addOperation(new EditOperation.Rotate(1))));
    this.toolRow(
        this.tool("flipH", true, () -> state.addOperation(new EditOperation.Flip(true))),
        this.tool("flipV", true, () -> state.addOperation(new EditOperation.Flip(false))));

    LinearLayoutWidget header = this.layout.add(
        LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING / 2).defaultOffAxisContentAlignCenter(),
        (parent, self) -> self.setDimensions(parent.getInnerWidth(), Button.DEFAULT_HEIGHT));
    header.add(LabelWidget.builder(this.textRenderer, Component.translatable(KEY + "edits"))
            .alignTextLeft()
            .alignTextCenterY()
            .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
            .hideBackground()
            .showShadow()
            .color(PanelList.HEADING_COLOR)
            .build(),
        (parent, self) -> self.setSize(parent.getUnusedSpace(self), Button.DEFAULT_HEIGHT));
    IconButtonWidget undo = header.add(IconButtonWidget.builder(BuiltinIcon.UNDO_18, Constants.MOD_ID)
        .vanillaSize()
        .messageAndTooltip(Component.translatable(KEY + "undo"))
        .onPress((button) -> state.undo())
        .build());
    IconButtonWidget redo = header.add(IconButtonWidget.builder(BuiltinIcon.REDO_18, Constants.MOD_ID)
        .vanillaSize()
        .messageAndTooltip(Component.translatable(KEY + "redo"))
        .onPress((button) -> state.redo())
        .build());

    this.editList = this.layout.add(new EditList(client, this),
        (parent, self) -> self.setSize(parent.getInnerWidth(), parent.getUnusedSpace(self)));

    this.subscriptions.add(state.canUndo.subscribe((canUndo) -> undo.active = canUndo));
    this.subscriptions.add(state.canRedo.subscribe((canRedo) -> redo.active = canRedo));
    this.subscriptions.add(state.original.subscribe((original) -> {
      boolean hasImage = state.hasImage();
      this.needImage.forEach((button) -> button.active = hasImage);
    }));
    this.subscriptions.add(state.operations.subscribe(this.editList::setOperations));
  }

  private Button tool(String key, boolean needsImage, Runnable onPress) {
    Button button = Button.builder(Component.translatable(KEY + key), (b) -> onPress.run())
        .tooltip(Tooltip.create(Component.translatable(KEY + key + ".hint")))
        .build();
    if (needsImage) {
      this.needImage.add(button);
    }
    return button;
  }

  private void toolRow(Button only) {
    this.layout.add(only, (parent, self) -> self.setWidth(parent.getInnerWidth()));
  }

  private void toolRow(Button left, Button right) {
    LinearLayoutWidget row = this.layout.add(LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING),
        (parent, self) -> self.setDimensions(parent.getInnerWidth(), Button.DEFAULT_HEIGHT));
    row.add(left, (parent, self) -> self.setWidth((parent.getWidth() - parent.getSpacing()) / 2));
    row.add(right, (parent, self) -> self.setWidth(parent.getWidth() - parent.getSpacing() - left.getWidth()));
  }

  private static boolean hasTool(EditOperation operation) {
    return operation instanceof EditOperation.Crop || operation instanceof EditOperation.Scale;
  }

  private static class EditList extends ParentElementEntryListWidget<ParentElementEntryListWidget.Entry> {
    private final ImageTab tab;

    EditList(Minecraft client, ImageTab tab) {
      super(client, 0, 0, 100, 100);
      this.tab = tab;
    }

    void setOperations(List<EditOperation> operations) {
      this.clearEntries();
      if (operations.isEmpty()) {
        this.addEntry((index, left, top, width) -> new EmptyEntry(this.client.font, index, left, top, width));
      }
      for (int i = 0; i < operations.size(); i++) {
        int number = i;
        EditOperation operation = operations.get(i);
        this.addEntry((index, left, top, width) -> new EditEntry(this.tab, this.client.font, index, left, top,
            width, number, operation));
      }
      this.arrangeElements();
    }
  }

  private static class EmptyEntry extends ParentElementEntryListWidget.Entry {
    EmptyEntry(Font font, int index, int left, int top, int width) {
      super(index, left, top, width, EDIT_ROW_HEIGHT);
      this.setMarginY(EDIT_ROW_MARGIN);
      LinearLayoutWidget layout = this.addLayout(LinearLayoutWidget.horizontal().defaultOffAxisContentAlignCenter(),
          (self) -> self.setPositionAndDimensions(this.getContentLeft(), this.getContentTop(), this.getContentWidth(),
              this.getContentHeight()));
      layout.add(LabelWidget.builder(font, Component.translatable(KEY + "noEdits"))
              .alignTextLeft()
              .hideBackground()
              .showShadow()
              .build(),
          (parent, self) -> self.setWidth(parent.getWidth()));
      layout.visitWidgets(this::addDrawableChild);
    }
  }

  private static class EditEntry extends ParentElementEntryListWidget.Entry {
    EditEntry(ImageTab tab, Font font, int index, int left, int top, int width, int number,
        EditOperation operation) {
      super(index, left, top, width, EDIT_ROW_HEIGHT);
      this.setMarginY(EDIT_ROW_MARGIN);
      LinearLayoutWidget layout = this.addLayout(
          LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING / 2).defaultOffAxisContentAlignCenter(),
          (self) -> self.setPositionAndDimensions(this.getContentLeft(), this.getContentTop(),
              this.getContentWidth(), this.getContentHeight()));
      layout.add(LabelWidget.builder(font, Component.translatable(KEY + "entry", number + 1, operation.getName()))
              .alignTextLeft()
              .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
              .hideBackground()
              .showShadow()
              .build(),
          (parent, self) -> self.setWidth(parent.getUnusedSpace(self)));
      if (hasTool(operation)) {
        layout.add(IconButtonWidget.builder(BuiltinIcon.SLIDERS_13, Constants.MOD_ID)
            .medium()
            .messageAndTooltip(Component.translatable(KEY + "change"))
            .onPress((button) -> tab.screen.openTool(number, operation))
            .build());
      }
      layout.add(IconButtonWidget.builder(BuiltinIcon.CANCEL_13, Constants.MOD_ID)
          .medium()
          .messageAndTooltip(Component.translatable(KEY + "remove"))
          .onPress((button) -> tab.state.removeOperation(number))
          .build());
      layout.visitWidgets(this::addDrawableChild);
    }
  }
}
