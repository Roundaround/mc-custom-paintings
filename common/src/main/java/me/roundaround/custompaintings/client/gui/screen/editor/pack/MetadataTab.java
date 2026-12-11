package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.util.ArrayList;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.EmptyWidget;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.ParentElementEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.observable.Observable;
import me.roundaround.trove.observable.Subject;
import me.roundaround.trove.observable.Subscription;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;

/** The pack's ID, name and description, each with a revert to the last save. */
public class MetadataTab extends PackTab {
  private static final int MIN_WIDTH = 240;
  private static final int NAME_MAX_LENGTH = 128;
  private static final int DESCRIPTION_MAX_LENGTH = 255;

  private final MetadataList list;
  private final ArrayList<Subscription> entrySubscriptions = new ArrayList<>();
  private int builtWidth = -1;

  public MetadataTab(
      @NotNull Minecraft client,
      @NotNull State state,
      @NotNull PackScreen screen) {
    super(client,
        state,
        screen,
        Component.translatable("custompaintings.editor.editor.metadata.title"));

    this.list = this.layout.add(new MetadataList(
            this.client,
            this.getWidth(this.layout),
            this.layout.getHeight()),
        (parent, self) -> {
          self.setRectangle(
              this.getWidth(parent),
              parent.getHeight(),
              parent.getX(),
              parent.getY());
        });

    this.layout.arrangeElements();
  }

  /** The rows are built once the tab knows its width: vanilla fixes a text area's wrap width when it's created. */
  @Override
  public void doLayout(ScreenRectangle tabArea) {
    super.doLayout(tabArea);
    if (this.list.getWidth() != this.builtWidth) {
      this.builtWidth = this.list.getWidth();
      this.populate();
      this.layout.arrangeElements();
    }
  }

  @Override
  public void clearSubscriptions() {
    super.clearSubscriptions();
    this.entrySubscriptions.forEach(Subscription::close);
    this.entrySubscriptions.clear();
  }

  private void populate() {
    this.entrySubscriptions.forEach(Subscription::close);
    this.entrySubscriptions.clear();
    this.list.clearEntries();

    this.list.addEntry(MetadataList.FieldEntry.factory(
        this.client.font,
        "id",
        MetadataList.FieldEntry.HEIGHT,
        (label, width) -> textField(this.client.font, label, this.state.id, PackValidator.MAX_ID_LENGTH),
        this.state.id,
        this.state.idDirty,
        this.state::getLastSavedId,
        PackValidator::checkId,
        this.entrySubscriptions::add));
    this.list.addEntry(MetadataList.FieldEntry.factory(
        this.client.font,
        "name",
        MetadataList.FieldEntry.HEIGHT,
        (label, width) -> textField(this.client.font, label, this.state.name, NAME_MAX_LENGTH),
        this.state.name,
        this.state.nameDirty,
        this.state::getLastSavedName,
        null,
        this.entrySubscriptions::add));
    this.list.addEntry(MetadataList.FieldEntry.factory(
        this.client.font,
        "description",
        // Room below the box for its character counter.
        MetadataList.FieldEntry.HEIGHT * 3 + this.client.font.lineHeight + 4,
        (label, width) -> descriptionBox(this.client.font, label, width, this.state.description),
        this.state.description,
        this.state.descriptionDirty,
        this.state::getLastSavedDescription,
        null,
        this.entrySubscriptions::add));
    this.list.addEntry(MetadataList.TargetScaleEntry.factory(
        this.client.font,
        this.state.targetScale,
        this.entrySubscriptions::add));
  }

  private int getWidth(LinearLayoutWidget layout) {
    return Math.max(MIN_WIDTH, Math.round(layout.getWidth() * 0.8f));
  }

  private static ValueWidget textField(Font font, Component label, Subject<String> value, int maxLength) {
    EditBox field = new EditBox(font, 0, MetadataList.FieldEntry.HEIGHT, label);
    field.setMaxLength(maxLength);
    field.setValue(value.get());
    field.setCursorPosition(0);
    field.setHighlightPos(0);
    field.setResponder(value::set);
    return new ValueWidget(field, (text) -> {
      if (!field.getValue().equals(text)) {
        field.setValue(text);
        field.setCursorPosition(0);
        field.setHighlightPos(0);
      }
    }, (problem) -> field.setTextColor(problem == null ? GuiUtil.LABEL_COLOR : GuiUtil.ERROR_COLOR));
  }

  private static ValueWidget descriptionBox(Font font, Component label, int width, Subject<String> value) {
    MultiLineEditBox box = MultiLineEditBox.builder().build(font, width, MetadataList.FieldEntry.HEIGHT * 3, label);
    box.setCharacterLimit(DESCRIPTION_MAX_LENGTH);
    Consumer<String> show = (text) -> {
      box.setValue(text, true);
      box.setScrollAmount(0);
    };
    show.accept(value.get());
    box.setValueListener(value::set);
    return new ValueWidget(box, (text) -> {
      if (!box.getValue().equals(text)) {
        show.accept(text);
      }
    }, (problem) -> {
    });
  }

  /** An input, how to show a new value in it, and how to mark it invalid. */
  private record ValueWidget(AbstractWidget widget, Consumer<String> show, Consumer<Component> markProblem) {
  }

  static class MetadataList extends ParentElementEntryListWidget<ParentElementEntryListWidget.Entry> {
    public MetadataList(Minecraft client, int width, int height) {
      super(client, 0, 0, width, height);
      this.setContentPadding(GuiUtil.PADDING);
    }

    @Override
    protected void renderListBackground(GuiGraphicsExtractor context) {
      // Disable background
    }

    @Override
    protected void renderListBorders(GuiGraphicsExtractor context) {
      // Disable borders
    }

    /** The editor-only scale new images are suggested and checked against: 16 px per block times it. */
    static class TargetScaleEntry extends ParentElementEntryListWidget.Entry {

      public TargetScaleEntry(
          Font font,
          int index,
          int x,
          int y,
          int width,
          Subject<Integer> value,
          Consumer<Subscription> addSubscription) {
        super(index, x, y, width, FieldEntry.HEIGHT + 2 + 2 * font.lineHeight + 1);

        LinearLayoutWidget column = LinearLayoutWidget.vertical().spacing(2);
        LinearLayoutWidget layout = column.add(LinearLayoutWidget.horizontal()
                .spacing(GuiUtil.PADDING)
                .defaultOffAxisContentAlignCenter(),
            (parent, self) -> self.setDimensions(parent.getWidth(), FieldEntry.HEIGHT));
        Component hint = Component.translatable("custompaintings.editor.editor.metadata.targetScale.hint");
        layout.add(LabelWidget.builder(font, Component.translatable("custompaintings.editor.editor.metadata.targetScale"))
                .alignTextLeft()
                .alignTextCenterY()
                .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
                .hideBackground()
                .showShadow()
                .tooltip(hint)
                .build(),
            (parent, self) -> self.setSize(
                parent.getWidth() - FieldEntry.controlWidth(this.getContentWidth()) - parent.getSpacing(),
                FieldEntry.HEIGHT));

        IconButtonWidget minus = layout.add(IconButtonWidget.builder(BuiltinIcon.MINUS_18, Constants.MOD_ID)
            .vanillaSize()
            .messageAndTooltip(Component.translatable("custompaintings.editor.editor.metadata.targetScale.decrease"))
            .onPress((button) -> value.set(PackValidator.clampTargetScale(value.get() - 1)))
            .build());
        LabelWidget valueLabel = layout.add(LabelWidget.builder(font, Component.empty())
                .alignTextCenterX()
                .alignTextCenterY()
                .hideBackground()
                .showShadow()
                .tooltip(hint)
                .build(),
            (parent, self) -> self.setSize(FieldEntry.controlWidth(this.getContentWidth())
                - 2 * IconButtonWidget.SIZE_V - 2 * parent.getSpacing(), FieldEntry.HEIGHT));
        IconButtonWidget plus = layout.add(IconButtonWidget.builder(BuiltinIcon.PLUS_18, Constants.MOD_ID)
            .vanillaSize()
            .messageAndTooltip(Component.translatable("custompaintings.editor.editor.metadata.targetScale.increase"))
            .onPress((button) -> value.set(PackValidator.clampTargetScale(value.get() + 1)))
            .build());

        addSubscription.accept(value.subscribe((scale) -> {
          valueLabel.setText(Component.translatable("custompaintings.editor.editor.metadata.targetScale.value",
              scale, PackValidator.targetPixelsPerBlock(scale)));
          minus.active = scale > PackValidator.MIN_TARGET_SCALE;
          plus.active = scale < PackValidator.MAX_TARGET_SCALE;
        }));

        LinearLayoutWidget below = column.add(LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING),
            (parent, self) -> self.setDimensions(parent.getWidth(), 2 * font.lineHeight + 1));
        below.add(new EmptyWidget(), (parent, self) -> self.setWidth(
            parent.getWidth() - FieldEntry.controlWidth(this.getContentWidth()) - parent.getSpacing()));
        below.add(LabelWidget.builder(font,
                    Component.translatable("custompaintings.editor.editor.metadata.targetScale.description"))
                .alignTextLeft()
                .alignTextTop()
                .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
                .maxLines(2)
                .hideBackground()
                .showShadow()
                .build(),
            (parent, self) -> self.setSize(FieldEntry.controlWidth(this.getContentWidth()), parent.getHeight()));

        // Leaves the revert column the other rows have empty, so the controls line up.
        this.addLayout(column, (self) -> self.setPositionAndDimensions(
            this.getContentLeft(),
            this.getContentTop(),
            this.getContentWidth() - IconButtonWidget.SIZE_V - GuiUtil.PADDING,
            this.getContentHeight()));
        column.visitWidgets(this::addDrawableChild);
      }

      static FlowListWidget.EntryFactory<TargetScaleEntry> factory(
          Font font,
          Subject<Integer> value,
          Consumer<Subscription> addSubscription) {
        return (index, left, top, width) -> new TargetScaleEntry(font, index, left, top, width, value, addSubscription);
      }
    }

    static class FieldEntry extends ParentElementEntryListWidget.Entry {
      protected static final int HEIGHT = 20;
      protected static final int CONTROL_MIN_WIDTH = 140;

      public FieldEntry(
          Font font,
          int index,
          int x,
          int y,
          int width,
          String id,
          int height,
          BiFunction<Component, Integer, ValueWidget> control,
          Subject<String> value,
          Observable<Boolean> dirty,
          Supplier<String> lastSaved,
          @Nullable Function<String, Component> problem,
          Consumer<Subscription> addSubscription) {
        super(index, x, y, width, height);

        Component label = Component.translatable("custompaintings.editor.editor.metadata." + id);

        LinearLayoutWidget layout = LinearLayoutWidget.horizontal()
            .spacing(GuiUtil.PADDING)
            .defaultOffAxisContentAlignStart();

        layout.add(
            LabelWidget.builder(font, label)
                .alignTextLeft()
                .alignTextCenterY()
                .height(HEIGHT)
                .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
                .hideBackground()
                .showShadow()
                .build(),
            (parent, self) -> self.setSize(parent.getUnusedSpace(self), HEIGHT));

        ValueWidget input = control.apply(label, this.getControlWidth(this.getContentWidth()));
        layout.add(input.widget(), (parent, self) -> self.setWidth(this.getControlWidth(parent)));
        addSubscription.accept(value.subscribe((text) -> {
          input.show().accept(text);
          if (problem != null) {
            Component message = problem.apply(text);
            input.markProblem().accept(message);
            input.widget().setTooltip(message == null ? null : Tooltip.create(message));
          }
        }));

        IconButtonWidget resetButton = layout.add(IconButtonWidget.builder(BuiltinIcon.UNDO_18, Constants.MOD_ID)
            .vanillaSize()
            .messageAndTooltip(Component.translatable("custompaintings.editor.editor.revert"))
            .onPress((button) -> value.set(lastSaved.get()))
            .build());
        addSubscription.accept(dirty.subscribe((isDirty) -> resetButton.active = isDirty));

        this.addLayout(layout, (self) -> {
          self.setPositionAndDimensions(
              this.getContentLeft(),
              this.getContentTop(),
              this.getContentWidth(),
              this.getContentHeight());
        });
        layout.visitWidgets(this::addDrawableChild);
      }

      private int getControlWidth(LinearLayoutWidget layout) {
        return this.getControlWidth(layout.getWidth());
      }

      private int getControlWidth(int rowWidth) {
        return controlWidth(rowWidth);
      }

      static int controlWidth(int rowWidth) {
        return Math.max(CONTROL_MIN_WIDTH, Math.round(rowWidth * 0.6f));
      }

      static FlowListWidget.EntryFactory<FieldEntry> factory(
          Font font,
          String id,
          int height,
          BiFunction<Component, Integer, ValueWidget> control,
          Subject<String> value,
          Observable<Boolean> dirty,
          Supplier<String> lastSaved,
          @Nullable Function<String, Component> problem,
          Consumer<Subscription> addSubscription) {
        return (index, left, top, width) -> new FieldEntry(
            font,
            index,
            left,
            top,
            width,
            id,
            height,
            control,
            value,
            dirty,
            lastSaved,
            problem,
            addSubscription);
      }
    }
  }
}
