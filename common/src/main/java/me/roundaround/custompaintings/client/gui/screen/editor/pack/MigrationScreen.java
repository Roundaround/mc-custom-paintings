package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.EditorScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.IssueMarks;
import me.roundaround.custompaintings.client.gui.screen.editor.MigrationCheck;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * One migration: its ID, description and pairs, each mapping an old {@code pack:painting} to a new
 * one. Both sides suggest IDs as you type: the old side from IDs this pack has used, the new side from
 * its paintings.
 */
public class MigrationScreen extends EditorScreen {
  private static final String KEY = "custompaintings.editor.migration.";
  private static final int COLUMN_WIDTH = 360;
  private static final String ARROW = "→";

  private final State state;
  private final Set<String> otherIds;
  private final Consumer<Migration> onDone;
  private String id;
  private String description;
  private final ArrayList<String[]> pairs = new ArrayList<>();

  private ThreeSectionLayoutWidget layout;
  private PanelList panel;
  private Button doneButton;
  private EditBox idField;
  private final ArrayList<EditBox[]> pairFields = new ArrayList<>();

  public MigrationScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      State state,
      @Nullable Migration existing,
      Consumer<Migration> onDone) {
    super(Component.translatable(KEY + (existing == null ? "title.new" : "title.edit")), parent, minecraft);
    this.state = state;
    this.onDone = onDone;
    this.otherIds = state.migrations.get()
        .stream()
        .map(Migration::id)
        .filter((id) -> existing == null || !id.equals(existing.id()))
        .collect(Collectors.toSet());
    if (existing != null) {
      this.id = existing.id();
      this.description = existing.description() == null ? "" : existing.description();
      existing.pairs().forEach((pair) -> this.pairs.add(new String[]{pair.getFirst(), pair.getLast()}));
    } else {
      this.id = String.valueOf(System.currentTimeMillis());
      this.description = "";
      this.pairs.add(new String[]{"", ""});
    }
  }

  @Override
  protected void init() {
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);
    this.panel = this.layout.addBody(new PanelList(this.minecraft),
        (parent, self) -> self.setSize(Math.min(COLUMN_WIDTH, parent.getWidth() - 2 * GuiUtil.PADDING),
            parent.getHeight()));
    this.doneButton = this.layout.addFooter(Button.builder(CommonComponents.GUI_DONE, (button) -> this.done())
        .build());
    this.layout.addFooter(Button.builder(CommonComponents.GUI_CANCEL, (button) -> this.onClose()).build());
    this.layout.visitWidgets(this::addRenderableWidget);
    this.layout.arrangeElements();
    this.buildRows();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.rebuildWidgets();
    }
  }

  private void buildRows() {
    this.panel.clearEntries();
    this.pairFields.clear();

    Component idLabel = Component.translatable(KEY + "id");
    Component descriptionLabel = Component.translatable(KEY + "description");
    int labelWidth = Math.max(this.font.width(idLabel), this.font.width(descriptionLabel)) + GuiUtil.PADDING;
    this.idField = new EditBox(this.font, 0, Button.DEFAULT_HEIGHT, idLabel);
    this.idField.setMaxLength(64);
    this.idField.setValue(this.id);
    this.idField.setCursorPosition(0);
    this.idField.setHighlightPos(0);
    this.idField.setResponder((text) -> {
      this.id = text;
      this.refresh();
    });
    this.panel.add(Button.DEFAULT_HEIGHT, new int[]{labelWidth, 0}, this.label(idLabel), this.idField);
    EditBox descriptionField = new EditBox(this.font, 0, Button.DEFAULT_HEIGHT, descriptionLabel);
    descriptionField.setMaxLength(256);
    descriptionField.setValue(this.description);
    descriptionField.setCursorPosition(0);
    descriptionField.setHighlightPos(0);
    descriptionField.setResponder((text) -> this.description = text);
    this.panel.add(Button.DEFAULT_HEIGHT, new int[]{labelWidth, 0}, this.label(descriptionLabel), descriptionField);

    int arrowWidth = this.font.width(ARROW) + GuiUtil.PADDING;
    int removeWidth = IconButtonWidget.SIZE_V;
    this.panel.add(this.font.lineHeight + 6, new int[]{0, arrowWidth, 0, removeWidth},
        PanelList.heading(this.font, Component.translatable(KEY + "from")), this.label(Component.empty()),
        PanelList.heading(this.font, Component.translatable(KEY + "to")), this.label(Component.empty()));

    for (int i = 0; i < this.pairs.size(); i++) {
      String[] pair = this.pairs.get(i);
      SuggestingField from = new SuggestingField(this.font, Component.translatable(KEY + "from"), pair[0],
          this::oldIdSuggestions, (text) -> {
        pair[0] = text;
        this.refresh();
      });
      SuggestingField to = new SuggestingField(this.font, Component.translatable(KEY + "to"), pair[1],
          this::newIdSuggestions, (text) -> {
        pair[1] = text;
        this.refresh();
      });
      from.setHint(Component.translatable(KEY + "placeholder"));
      to.setHint(Component.translatable(KEY + "placeholder"));
      int index = i;
      IconButtonWidget remove = IconButtonWidget.builder(BuiltinIcon.CANCEL_18, Constants.MOD_ID)
          .vanillaSize()
          .messageAndTooltip(Component.translatable(KEY + "removePair"))
          .onPress((button) -> {
            this.pairs.remove(index);
            this.buildRows();
          })
          .build();
      this.pairFields.add(new EditBox[]{from, to});
      this.panel.add(Button.DEFAULT_HEIGHT, new int[]{0, arrowWidth, 0, removeWidth}, from,
          this.label(Component.literal(ARROW)), to, remove);
    }

    this.panel.add(Button.DEFAULT_HEIGHT, Button.builder(Component.translatable(KEY + "addPair"), (button) -> {
      this.pairs.add(new String[]{"", ""});
      this.buildRows();
    }).build());
    this.panel.arrangeElements();
    this.refresh();
  }

  private LabelWidget label(Component text) {
    return LabelWidget.builder(this.font, text)
        .alignTextLeft()
        .alignTextCenterY()
        .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
        .hideBackground()
        .showShadow()
        .build();
  }

  private List<List<String>> pairList() {
    return this.pairs.stream().map((pair) -> List.of(pair[0].trim(), pair[1].trim())).toList();
  }

  private void refresh() {
    Set<String> paintingIds = this.state.paintings.get()
        .stream()
        .map(PackData.Painting::id)
        .collect(Collectors.toSet());
    MigrationCheck.Result result = MigrationCheck.check(this.id.trim(), this.pairList(), this.otherIds,
        this.state.id.get(), paintingIds);
    mark(this.idField, result.id());
    for (int i = 0; i < this.pairFields.size(); i++) {
      mark(this.pairFields.get(i)[0], result.from().get(i));
      mark(this.pairFields.get(i)[1], result.to().get(i));
    }
    if (this.doneButton != null) {
      this.doneButton.active = !result.hasErrors();
    }
  }

  private static void mark(EditBox field, MigrationCheck.@Nullable Problem problem) {
    field.setTextColor(problem == null ? GuiUtil.LABEL_COLOR : IssueMarks.color(problem.severity()));
    field.setTooltip(problem == null ? null : Tooltip.create(problem.message()));
  }

  /** IDs this pack had at its last save, and every ID its migrations mention. */
  private List<String> oldIdSuggestions() {
    LinkedHashSet<String> ids = new LinkedHashSet<>();
    PackData saved = this.state.getLastSaved();
    if (saved != null && !saved.id().isEmpty()) {
      this.state.paintings.get()
          .stream()
          .filter(PackData.Painting::wasSaved)
          .forEach((painting) -> ids.add(saved.id() + ":" + painting.savedId()));
    }
    this.state.migrations.get().forEach((migration) -> migration.pairs().forEach(ids::addAll));
    return List.copyOf(ids);
  }

  /** This pack's paintings. */
  private List<String> newIdSuggestions() {
    String packId = this.state.id.get();
    return this.state.paintings.get().stream().map((painting) -> packId + ":" + painting.id()).toList();
  }

  private void done() {
    this.onDone.accept(new Migration(this.id.trim(), this.description.trim(), this.pairList()));
  }
}
