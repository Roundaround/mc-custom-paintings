package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.IssueMarks;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.client.gui.screen.editor.PaintingFilter;
import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.PaintingScreen;
import me.roundaround.custompaintings.client.gui.widget.ImageButtonWidget;
import me.roundaround.custompaintings.client.gui.widget.SelectBox;
import me.roundaround.custompaintings.client.gui.widget.TextButton;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.util.StringUtil;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.util.Axis;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.EmptyWidget;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.ParentElementEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.observable.Observable;
import me.roundaround.trove.observable.Subject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.CommonColors;

/**
 * The pack's paintings: search, filters, selection for removal, and issue marks on each row. Rows are
 * read-only; details are edited in the painting editor.
 */
public class PaintingsTab extends PackTab {
  private static final int PANEL_MIN_WIDTH = 140;
  private static final int BUTTON_HEIGHT = 20;

  private final Subject<PaintingFilter> filter = Subject.of(PaintingFilter.NONE);
  private final EditBox searchBox;
  private final PanelList sidePanel;
  private List<PackData.Painting> visible = List.of();
  private @Nullable PackData.Painting rangeAnchor;
  private LabelWidget countLabel;
  private LabelWidget selectionLabel;
  private SelectBox selectAllBox;
  private Button removeButton;
  private Button splitButton;
  private Button clearFiltersButton;

  public PaintingsTab(
      @NotNull Minecraft client,
      @NotNull State state,
      @NotNull PackScreen screen) {
    super(client, state, screen, Component.translatable("custompaintings.editor.editor.paintings.title"));

    this.layout.flowAxis(Axis.HORIZONTAL)
        .spacing(GuiUtil.PADDING)
        .padding(GuiUtil.PADDING);

    this.sidePanel = this.layout.add(new PanelList(this.client), (parent, self) -> {
      self.setSize(this.getPanelWidth(parent), parent.getInnerHeight());
    });

    LinearLayoutWidget listColumn = LinearLayoutWidget.vertical()
        .defaultOffAxisContentAlignCenter()
        .spacing(GuiUtil.PADDING);

    LinearLayoutWidget searchRow = listColumn.add(
        LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
        (parent, self) -> self.setDimensions(listColumn.getWidth(), BUTTON_HEIGHT + GuiUtil.PADDING));
    this.searchBox = searchRow.add(
        new EditBox(this.client.font, 0, BUTTON_HEIGHT,
            Component.translatable("custompaintings.editor.editor.paintings.search")),
        (parent, self) -> self.setWidth(parent.getUnusedSpace(self)));
    this.searchBox.setHint(Component.translatable("custompaintings.editor.editor.paintings.search"));
    this.searchBox.setResponder((text) -> this.filter.set(this.filter.get().withSearch(text)));
    searchRow.add(IconButtonWidget.builder(BuiltinIcon.CLOSE_13, Constants.MOD_ID)
        .medium()
        .messageAndTooltip(Component.translatable("custompaintings.editor.editor.paintings.clear"))
        .onPress((button) -> this.searchBox.setValue(""))
        .build());

    listColumn.add(new PaintingList(this.client, this), (parent, self) -> {
      self.setSize(parent.getInnerWidth(), parent.getUnusedSpace(self));
    });

    this.layout.add(listColumn, (parent, self) -> {
      self.setDimensions(parent.getUnusedSpace(self), parent.getInnerHeight());
    });

    this.buildSidePanel();
    this.subscriptions.add(this.filter.subscribe((value) -> {
      if (this.clearFiltersButton != null) {
        this.clearFiltersButton.active = value.isFiltering();
      }
    }));

    this.layout.arrangeElements();
  }

  private int getPanelWidth(LinearLayoutWidget layout) {
    return Math.max(PANEL_MIN_WIDTH, Math.round(layout.getInnerWidth() * 0.3f));
  }

  // --- Called by the pack screen ---

  public PaintingFilter getFilter() {
    return this.filter.get();
  }

  public void setFilter(PaintingFilter filter) {
    this.filter.set(filter);
    if (!this.searchBox.getValue().equals(filter.search())) {
      this.searchBox.setValue(filter.search());
    }
    this.buildSidePanel();
  }

  public EditBox getSearchBox() {
    return this.searchBox;
  }

  public void selectAllVisible() {
    this.state.select(this.visible);
  }

  /** The header checkbox: selects every painting shown, or clears the selection once they all are. */
  private void toggleSelectAll() {
    if (this.allVisibleSelected()) {
      this.state.clearSelection();
    } else {
      this.selectAllVisible();
    }
  }

  private boolean allVisibleSelected() {
    return !this.visible.isEmpty() && this.visible.stream().allMatch(this.state::isSelected);
  }

  public void confirmRemoveSelected() {
    List<PackData.Painting> selected = this.state.selectedPaintings();
    this.screen.confirmRemove(selected, () -> this.state.removeSelected());
  }

  // --- Rows ---

  private void toggle(PackData.Painting painting, boolean extendRange) {
    int anchorIndex = this.rangeAnchor == null ? -1 : this.visible.indexOf(this.rangeAnchor);
    int index = this.visible.indexOf(painting);
    if (extendRange && anchorIndex >= 0 && index >= 0) {
      ArrayList<PackData.Painting> selection = new ArrayList<>(this.state.selectedPaintings());
      for (int i = Math.min(anchorIndex, index); i <= Math.max(anchorIndex, index); i++) {
        selection.add(this.visible.get(i));
      }
      this.state.select(selection);
    } else {
      this.state.setSelected(painting, !this.state.isSelected(painting));
    }
    this.rangeAnchor = painting;
  }

  private void updateVisible(List<PackData.Painting> visible, int total) {
    this.visible = visible;
    Component text;
    if (total == 0) {
      text = Component.translatable("custompaintings.editor.editor.paintings.empty");
    } else if (visible.isEmpty()) {
      text = Component.translatable("custompaintings.editor.editor.paintings.noMatches");
    } else if (visible.size() < total) {
      text = Component.translatable("custompaintings.editor.editor.paintings.shown", visible.size(), total);
    } else if (total == 1) {
      text = Component.translatable("custompaintings.editor.editor.paintings.count.one");
    } else {
      text = Component.translatable("custompaintings.editor.editor.paintings.count", total);
    }
    if (this.countLabel != null) {
      this.countLabel.setText(text);
    }
    this.refreshSelection();
  }

  private void refreshSelection() {
    if (this.selectionLabel == null) {
      return;
    }
    int count = this.state.selection.get().size();
    this.selectionLabel.setText(count == 0
        ? Component.translatable("custompaintings.editor.selection.none")
        : Component.translatable(count == 1
            ? "custompaintings.editor.selection.one"
            : "custompaintings.editor.selection", count));
    boolean all = this.allVisibleSelected();
    this.selectAllBox.setSelected(all);
    this.selectAllBox.setPartial(!all && this.visible.stream().anyMatch(this.state::isSelected));
    this.selectAllBox.active = !this.visible.isEmpty();
    this.removeButton.active = count > 0;
    this.splitButton.active = count > 0;
  }

  // --- Side panel ---

  private void buildSidePanel() {
    PanelList panel = this.sidePanel;
    panel.clearEntries();
    Font font = this.client.font;

    panel.add(BUTTON_HEIGHT, Button.builder(
        Component.translatable("custompaintings.editor.editor.paintings.add"),
        (button) -> this.screen.browseImages()).build());
    panel.add(2 * font.lineHeight + 2, wrapped(font,
        Component.translatable("custompaintings.editor.editor.paintings.dropHint"), GuiUtil.LABEL_COLOR));
    this.countLabel = wrapped(font, Component.empty(), GuiUtil.LABEL_COLOR);
    panel.add(font.lineHeight + 2, this.countLabel);

    this.selectionLabel = PanelList.heading(font, Component.empty());
    panel.add(font.lineHeight + 4, this.selectionLabel);
    this.selectAllBox = new SelectBox(Component.translatable("custompaintings.editor.selection.all"), false,
        (extendRange) -> this.toggleSelectAll()).withLabel(font);
    panel.add(BUTTON_HEIGHT, this.selectAllBox);
    this.removeButton = Button.builder(Component.translatable("custompaintings.editor.selection.remove"),
        (button) -> this.confirmRemoveSelected()).build();
    panel.add(BUTTON_HEIGHT, this.removeButton);
    this.splitButton = Button.builder(Component.translatable("custompaintings.editor.selection.split"),
            (button) -> this.screen.split(this.state.selectedPaintings()))
        .tooltip(Tooltip.create(Component.translatable("custompaintings.editor.selection.split.hint")))
        .build();
    panel.add(BUTTON_HEIGHT, this.splitButton);
    this.updateVisible(this.visible, this.state.paintings.get().size());

    PaintingFilter filter = this.filter.get();
    panel.add(font.lineHeight + 4, PanelList.heading(font, Component.translatable("custompaintings.editor.filter.title")));
    panel.add(BUTTON_HEIGHT, checkbox(font, "missingImage", filter.missingImage(),
        (value) -> this.filter.set(this.filter.get().withMissingImage(value))));
    panel.add(BUTTON_HEIGHT, checkbox(font, "missingId", filter.missingId(),
        (value) -> this.filter.set(this.filter.get().withMissingId(value))));
    panel.add(BUTTON_HEIGHT, checkbox(font, "hasProblems", filter.hasProblems(),
        (value) -> this.filter.set(this.filter.get().withHasProblems(value))));
    this.addSizeFilter(panel, font, true);
    this.addSizeFilter(panel, font, false);
    this.clearFiltersButton = Button.builder(Component.translatable("custompaintings.editor.filter.clear"),
        (button) -> this.setFilter(this.filter.get().cleared())).build();
    this.clearFiltersButton.active = filter.isFiltering();
    panel.add(BUTTON_HEIGHT, this.clearFiltersButton);
    panel.arrangeElements();
  }

  private void addSizeFilter(PanelList panel, Font font, boolean width) {
    PaintingFilter filter = this.filter.get();
    PaintingFilter.Compare compare = width ? filter.widthCompare() : filter.heightCompare();
    int value = width ? filter.width() : filter.height();
    Component label = Component.translatable(width
        ? "custompaintings.editor.filter.width"
        : "custompaintings.editor.filter.height");

    EditBox number = new EditBox(font, 0, BUTTON_HEIGHT, label) {
      @Override
      public boolean charTyped(CharacterEvent event) {
        return Character.isDigit(event.codepoint()) && super.charTyped(event);
      }
    };
    number.setMaxLength(2);
    number.setValue(String.valueOf(value));
    number.setCursorPosition(0);
    number.setHighlightPos(0);
    CycleButton<PaintingFilter.Compare> compareButton = CycleButton.builder(PaintingFilter.Compare::label, compare)
        .withValues(PaintingFilter.Compare.values())
        .displayOnlyValue()
        .create(0, 0, 40, BUTTON_HEIGHT, label, (button, next) -> this.applySizeFilter(width, next, number));
    setNumberEnabled(number, compare != PaintingFilter.Compare.ANY);
    number.setResponder((text) -> this.applySizeFilter(width, compareButton.getValue(), number));

    panel.add(BUTTON_HEIGHT, new int[]{0, 40, 28}, label(font, label), compareButton, number);
  }

  private static void setNumberEnabled(EditBox number, boolean enabled) {
    number.active = enabled;
    number.setEditable(enabled);
  }

  private void applySizeFilter(boolean width, PaintingFilter.Compare compare, EditBox number) {
    setNumberEnabled(number, compare != PaintingFilter.Compare.ANY);
    int value = StringUtil.inRange(number.getValue(), 0, PackValidator.MAX_BLOCKS)
        ? Integer.parseInt(number.getValue())
        : 1;
    this.filter.set(width
        ? this.filter.get().withWidth(compare, value)
        : this.filter.get().withHeight(compare, value));
  }

  private static LabelWidget wrapped(Font font, Component text, int color) {
    return LabelWidget.builder(font, text)
        .alignTextLeft()
        .alignTextTop()
        .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
        .maxLines(2)
        .hideBackground()
        .showShadow()
        .color(color)
        .build();
  }

  private static LabelWidget label(Font font, Component text) {
    return LabelWidget.builder(font, text)
        .alignTextLeft()
        .alignTextCenterY()
        .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
        .hideBackground()
        .showShadow()
        .build();
  }

  private static Checkbox checkbox(Font font, String key, boolean selected, Consumer<Boolean> onChange) {
    return Checkbox.builder(Component.translatable("custompaintings.editor.filter." + key), font)
        .selected(selected)
        .onValueChange((checkbox, value) -> onChange.accept(value))
        .build();
  }

  /** The side panel: a scrolling column of rows, each one or more widgets side by side. */
  static class PaintingList extends ParentElementEntryListWidget<PaintingList.Entry> {
    private final PaintingsTab tab;

    PaintingList(Minecraft client, PaintingsTab tab) {
      super(client, 0, 0, 100, 100);
      this.tab = tab;
      this.setContentPadding(GuiUtil.PADDING);
      this.setRowSpacing(GuiUtil.PADDING / 2);

      State state = tab.state;
      tab.subscriptions.add(Observable.subscribeAll(
          tab.filter,
          state.paintings,
          state.validation,
          state.selection,
          (filter, paintings, validation, selection) -> this.update(filter, paintings, validation, selection)));
    }

    private void update(
        PaintingFilter filter,
        List<PackData.Painting> paintings,
        PackValidator.Result validation,
        List<String> selection) {
      ArrayList<PackData.Painting> visible = new ArrayList<>();
      ArrayList<Integer> indices = new ArrayList<>();
      for (int i = 0; i < paintings.size(); i++) {
        if (filter.matches(paintings.get(i), validation.forPainting(i))) {
          visible.add(paintings.get(i));
          indices.add(i);
        }
      }

      // A row with a problem is a line taller, so rows are rebuilt from the first one whose height changes.
      int keep = 0;
      while (keep < this.getEntryCount() && keep < visible.size()
          && this.getEntry(keep).hasProblemLine() == hasProblems(validation, indices.get(keep))) {
        keep++;
      }
      while (this.getEntryCount() > keep) {
        this.removeEntry();
      }
      for (int i = this.getEntryCount(); i < visible.size(); i++) {
        boolean problemLine = hasProblems(validation, indices.get(i));
        this.addEntry((index, left, top, width) -> new Entry(index, left, top, width, this.tab, problemLine));
      }

      int indexWidth = this.client.font.width(String.valueOf(Math.max(1, paintings.size())));
      for (int i = 0; i < visible.size(); i++) {
        int paintingIndex = indices.get(i);
        this.getEntry(i).setData(
            visible.get(i),
            paintingIndex,
            paintings.size(),
            indexWidth,
            selection.contains(visible.get(i).id()),
            validation.forPainting(paintingIndex));
      }
      this.tab.updateVisible(visible, paintings.size());
    }

    private static boolean hasProblems(PackValidator.Result validation, int paintingIndex) {
      return IssueMarks.worst(validation.forPainting(paintingIndex)) != null;
    }

    static class Entry extends ParentElementEntryListWidget.Entry {
      private static final Component LINE_ID = Component.translatable("custompaintings.editor.editor.paintings.id");
      private static final Component LINE_NAME = Component.translatable("custompaintings.editor.editor.paintings.name");
      private static final Component LINE_ARTIST = Component.translatable(
          "custompaintings.editor.editor.paintings.artist");
      private static final Component LINE_BLOCKS = Component.translatable(
          "custompaintings.editor.editor.paintings.blocks");
      private static final Component NO_ID = Component.translatable("custompaintings.editor.editor.paintings.noId");
      private static final Component IMAGE_HINT = Component.translatable(
          "custompaintings.editor.editor.paintings.image");
      private static final Component PROBLEMS_HINT = Component.translatable(
          "custompaintings.editor.editor.paintings.problems");

      private final Font font;
      private final LinearLayoutWidget layout;
      private final SelectBox selectBox;
      private final ImageButtonWidget imageButton;
      private final LabelWidget idLabel;
      private final LabelWidget nameLabel;
      private final LabelWidget artistLabel;
      private final LabelWidget blocksLabel;
      private final @Nullable TextButton problemButton;
      private final @Nullable TextButton moreButton;
      private final LabelWidget indexLabel;
      private final IconButtonWidget moveUpButton;
      private final IconButtonWidget moveDownButton;

      private PackData.Painting painting;
      private int paintingIndex;
      private @Nullable PackValidator.Severity imageSeverity;

      Entry(int index, int left, int top, int width, PaintingsTab tab, boolean problemLine) {
        super(index, left, top, width, lines(tab.client.font, problemLine ? 5 : 4));
        this.font = tab.client.font;
        State state = tab.state;

        this.layout = LinearLayoutWidget.horizontal()
            .spacing(GuiUtil.PADDING)
            .defaultOffAxisContentAlignCenter()
            .mainAxisContentAlignCenter();

        this.selectBox = this.layout.add(new SelectBox(
            Component.translatable("custompaintings.editor.editor.paintings.select"),
            false,
            (extendRange) -> tab.toggle(this.painting, extendRange)));

        this.imageButton = this.layout.add(
            new ImageButtonWidget(
                Component.translatable("custompaintings.editor.editor.paintings.image"),
                (button) -> tab.screen.openPainting(this.paintingIndex, PaintingScreen.TAB_IMAGE),
                State::getImageTextureId,
                null),
            (parent, self) -> self.setSize(lines(this.font, 4), lines(this.font, 4)));

        LinearLayoutWidget textSection = LinearLayoutWidget.vertical()
            .spacing(1)
            .defaultOffAxisContentAlignStart();
        int headerWidth = Stream.of(LINE_ID, LINE_NAME, LINE_ARTIST, LINE_BLOCKS)
            .mapToInt(this.font::width)
            .max()
            .orElse(1);
        this.idLabel = this.textLine(textSection, headerWidth, LINE_ID);
        this.nameLabel = this.textLine(textSection, headerWidth, LINE_NAME);
        this.artistLabel = this.textLine(textSection, headerWidth, LINE_ARTIST);
        this.blocksLabel = this.textLine(textSection, headerWidth, LINE_BLOCKS);
        if (problemLine) {
          LinearLayoutWidget line = LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING);
          Consumer<TextButton> showProblems = (button) -> tab.screen.showPaintingProblems(this.paintingIndex);
          TextButton more = new TextButton(this.font, Component.empty(), IssueMarks.NOTICE_COLOR, showProblems);
          this.problemButton = line.add(new TextButton(this.font, Component.empty(), GuiUtil.LABEL_COLOR, showProblems),
              (parent, self) -> self.setWidth(Math.max(0, parent.getWidth() - more.getWidth()
                  - (more.visible ? parent.getSpacing() : 0))));
          this.moreButton = line.add(more);
          textSection.add(line, (parent, self) -> self.setWidth(parent.getWidth()));
        } else {
          this.problemButton = null;
          this.moreButton = null;
        }
        this.layout.add(textSection, (parent, self) -> self.setWidth(parent.getUnusedSpace(self)));

        this.layout.add(IconButtonWidget.builder(BuiltinIcon.SLIDERS_18, Constants.MOD_ID)
            .vanillaSize()
            .messageAndTooltip(Component.translatable("custompaintings.editor.editor.paintings.edit"))
            .onPress((button) -> tab.screen.openPainting(this.paintingIndex, PaintingScreen.TAB_DETAILS))
            .build());
        this.layout.add(IconButtonWidget.builder(BuiltinIcon.CANCEL_18, Constants.MOD_ID)
            .vanillaSize()
            .messageAndTooltip(Component.translatable("custompaintings.editor.editor.paintings.remove"))
            .onPress((button) -> tab.screen.removePainting(this.paintingIndex))
            .build());

        this.layout.add(new EmptyWidget());

        this.indexLabel = this.layout.add(LabelWidget.builder(this.font, Component.empty())
            .alignTextRight()
            .hideBackground()
            .showShadow()
            .build());

        LinearLayoutWidget moveControls = LinearLayoutWidget.vertical().spacing(GuiUtil.PADDING / 2);
        this.moveUpButton = moveControls.add(IconButtonWidget.builder(BuiltinIcon.UP_9, Constants.MOD_ID)
            .small()
            .messageAndTooltip(Component.translatable("custompaintings.editor.editor.paintings.up"))
            .onPress((button) -> state.movePaintingUp(this.paintingIndex))
            .build());
        this.moveDownButton = moveControls.add(IconButtonWidget.builder(BuiltinIcon.DOWN_9, Constants.MOD_ID)
            .small()
            .messageAndTooltip(Component.translatable("custompaintings.editor.editor.paintings.down"))
            .onPress((button) -> state.movePaintingDown(this.paintingIndex))
            .build());
        this.layout.add(moveControls);

        this.addLayout(this.layout, (self) -> self.setPositionAndDimensions(
            this.getContentLeft(),
            this.getContentTop(),
            this.getContentWidth(),
            this.getContentHeight()));
        this.layout.visitWidgets(this::addDrawableChild);
      }

      private LabelWidget textLine(LinearLayoutWidget textSection, int headerWidth, Component header) {
        LinearLayoutWidget line = LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING / 2);
        line.add(LabelWidget.builder(this.font, header)
            .hideBackground()
            .showShadow()
            .width(headerWidth)
            .color(CommonColors.LIGHT_GRAY)
            .build());
        LabelWidget valueLabel = line.add(
            LabelWidget.builder(this.font, Component.empty())
                .alignTextLeft()
                .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
                .hideBackground()
                .showShadow()
                .build(),
            (parent, self) -> self.setWidth(parent.getWidth() - parent.getSpacing() - headerWidth));
        textSection.add(line, (parent, self) -> self.setWidth(parent.getWidth()));
        return valueLabel;
      }

      void setData(
          PackData.Painting painting,
          int paintingIndex,
          int totalCount,
          int indexWidth,
          boolean selected,
          List<PackValidator.Issue> issues) {
        this.painting = painting;
        this.paintingIndex = paintingIndex;

        this.selectBox.setSelected(selected);
        boolean noId = painting.id() == null || painting.id().isEmpty();
        markField(this.idLabel, noId ? NO_ID : Component.literal(painting.id()), issues, PackValidator.Field.ID);
        this.nameLabel.setText(Component.nullToEmpty(painting.name()));
        this.artistLabel.setText(Component.nullToEmpty(painting.artist()));
        markField(this.blocksLabel, Component.translatable("custompaintings.editor.editor.paintings.blocks.value",
            painting.blockWidth(), painting.blockHeight()), issues, PackValidator.Field.BLOCKS);
        this.imageButton.setImage(painting.image());
        List<PackValidator.Issue> imageProblems = problemsWith(issues, PackValidator.Field.IMAGE);
        this.imageSeverity = imageProblems.isEmpty() ? null : imageProblems.getFirst().severity();
        this.imageButton.setTooltip(Tooltip.create(imageProblems.isEmpty()
            ? IMAGE_HINT
            : Component.empty().append(IMAGE_HINT).append("\n").append(IssueMarks.lines(imageProblems))));
        this.setProblemLine(issues);
        this.moveUpButton.active = paintingIndex > 0;
        this.moveDownButton.active = paintingIndex < totalCount - 1;
        this.indexLabel.batchUpdates(() -> {
          this.indexLabel.setText(Component.literal(String.valueOf(paintingIndex + 1)));
          this.indexLabel.setWidth(indexWidth);
        });

        this.arrangeElements();
      }

      boolean hasProblemLine() {
        return this.problemButton != null;
      }

      /**
       * The worst problem, in its colour, and how many more there are; every problem is in its tooltip,
       * and clicking either opens them on a page of their own.
       */
      private void setProblemLine(List<PackValidator.Issue> issues) {
        List<PackValidator.Issue> problems = IssueMarks.problems(issues);
        TextButton problemButton = this.problemButton;
        TextButton moreButton = this.moreButton;
        if (problemButton == null || moreButton == null || problems.isEmpty()) {
          return;
        }
        PackValidator.Issue worst = problems.getFirst();
        Component more = IssueMarks.more(problems.size() - 1);
        Tooltip tooltip = Tooltip.create(Component.empty()
            .append(IssueMarks.lines(problems))
            .append("\n")
            .append(PROBLEMS_HINT.copy().withColor(IssueMarks.NOTICE_COLOR)));
        problemButton.setMessage(worst.message());
        problemButton.setColor(IssueMarks.color(worst.severity()));
        problemButton.setTooltip(tooltip);
        moreButton.setMessage(more);
        moreButton.setWidth(this.font.width(more));
        moreButton.visible = problems.size() > 1;
        moreButton.setTooltip(tooltip);
      }

      private static List<PackValidator.Issue> problemsWith(
          List<PackValidator.Issue> issues,
          PackValidator.Field field) {
        return IssueMarks.problems(issues.stream().filter((issue) -> issue.field() == field).toList());
      }

      /** Colours a field's value red or yellow when a problem is about it, with those problems as its tooltip. */
      private static void markField(
          LabelWidget label,
          Component text,
          List<PackValidator.Issue> issues,
          PackValidator.Field field) {
        List<PackValidator.Issue> problems = problemsWith(issues, field);
        label.batchUpdates(() -> {
          label.setText(text);
          label.setColor(problems.isEmpty() ? GuiUtil.LABEL_COLOR : IssueMarks.color(problems.getFirst().severity()));
        });
        Component lines = IssueMarks.lines(problems);
        label.setTooltip(lines == null ? null : Tooltip.create(lines));
      }

      @Override
      protected void renderContent(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        super.renderContent(context, mouseX, mouseY, delta);
        IssueMarks.drawMark(context, this.imageSeverity, this.imageButton.getImageBounds().left(),
            this.imageButton.getImageBounds().top());
      }

      private static int lines(Font font, int count) {
        return font.lineHeight * count + (count - 1);
      }
    }
  }
}
