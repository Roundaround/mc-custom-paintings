package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.util.List;
import java.util.function.Consumer;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.EditorScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.MigrationWriter;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * Moves the selected paintings into a new pack: its ID, name and description, whether they leave this
 * pack, and whether the new pack carries a migration so placed copies follow them. Where it's saved is
 * asked next, on the Save As screen.
 */
public class SplitScreen extends EditorScreen {
  private static final String KEY = "custompaintings.editor.split.";
  private static final int COLUMN_WIDTH = 320;
  private static final int MAX_NAMES = 12;
  private static final int SUMMARY_LINES = 3;
  private static final int ERROR_COLOR = 0xFFFF7B7B;

  public interface Target {
    void split(SplitScreen screen, PackData pack, boolean remove);
  }

  private final State state;
  private final List<PackData.Painting> moving;
  private final Target target;
  private final @Nullable String savedPackId;
  private String id = "";
  private String name = "";
  private String description;
  private boolean remove = true;
  private boolean addMigration = true;

  private ThreeSectionLayoutWidget layout;
  private LabelWidget noticeLabel;
  private LabelWidget summaryLabel;
  private Checkbox migrationBox;
  private Button splitButton;

  public SplitScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      State state,
      List<PackData.Painting> moving,
      Target target) {
    super(Component.translatable(moving.size() == 1 ? KEY + "title.one" : KEY + "title", moving.size()), parent,
        minecraft);
    this.state = state;
    this.moving = List.copyOf(moving);
    this.target = target;
    this.savedPackId = state.isNew() ? null : state.getLastSavedId();
    this.description = Component.translatable(KEY + "from", packName(state)).getString();
  }

  @Override
  protected void init() {
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);
    PanelList panel = this.layout.addBody(new PanelList(this.minecraft),
        (parent, self) -> self.setSize(Math.min(COLUMN_WIDTH, parent.getWidth() - 2 * GuiUtil.PADDING),
            parent.getHeight()));
    this.splitButton = this.layout.addFooter(Button.builder(Component.translatable(KEY + "confirm"),
        (button) -> this.split()).build());
    this.layout.addFooter(Button.builder(CommonComponents.GUI_CANCEL, (button) -> this.onClose()).build());
    this.layout.visitWidgets(this::addRenderableWidget);
    // Laid out first: the wrapped list of names measures its height at the panel's width.
    this.layout.arrangeElements();

    panel.add(this.font.lineHeight + 4, PanelList.heading(this.font, Component.translatable(KEY + "moving")));
    panel.addText(this.font, this.names());

    panel.add(this.font.lineHeight + 4, PanelList.heading(this.font, Component.translatable(KEY + "newPack")));
    Component idLabel = Component.translatable(KEY + "id");
    Component nameLabel = Component.translatable(KEY + "name");
    Component descriptionLabel = Component.translatable(KEY + "description");
    int labelWidth = Math.max(this.font.width(idLabel), Math.max(this.font.width(nameLabel),
        this.font.width(descriptionLabel))) + GuiUtil.PADDING;
    panel.add(Button.DEFAULT_HEIGHT, new int[]{labelWidth, 0}, this.label(idLabel),
        this.field(idLabel, this.id, 64, (text) -> this.id = text.trim(), Component.translatable(KEY + "id.hint")));
    panel.add(Button.DEFAULT_HEIGHT, new int[]{labelWidth, 0}, this.label(nameLabel),
        this.field(nameLabel, this.name, 128, (text) -> this.name = text.trim(), null));
    panel.add(Button.DEFAULT_HEIGHT, new int[]{labelWidth, 0}, this.label(descriptionLabel),
        this.field(descriptionLabel, this.description, 256, (text) -> this.description = text.trim(), null));
    this.noticeLabel = LabelWidget.builder(this.font, Component.empty())
        .alignTextLeft()
        .alignTextTop()
        .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
        .maxLines(2)
        .hideBackground()
        .showShadow()
        .color(ERROR_COLOR)
        .build();
    panel.add(2 * this.font.lineHeight + 2, this.noticeLabel);

    panel.add(Button.DEFAULT_HEIGHT, Checkbox.builder(Component.translatable(KEY + "remove"), this.font)
        .selected(this.remove)
        .tooltip(Tooltip.create(Component.translatable(KEY + "remove.hint")))
        .onValueChange((checkbox, value) -> this.remove = value)
        .build());
    this.migrationBox = Checkbox.builder(Component.translatable(KEY + "migration"), this.font)
        .selected(this.addMigration)
        .tooltip(Tooltip.create(Component.translatable(KEY + "migration.hint")))
        .onValueChange((checkbox, value) -> {
          this.addMigration = value;
          this.refresh();
        })
        .build();
    panel.add(Button.DEFAULT_HEIGHT, this.migrationBox);
    this.summaryLabel = LabelWidget.builder(this.font, Component.empty())
        .alignTextLeft()
        .alignTextTop()
        .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
        .maxLines(SUMMARY_LINES)
        .lineSpacing(1)
        .hideBackground()
        .showShadow()
        .build();
    panel.add(SUMMARY_LINES * (this.font.lineHeight + 1) - 1, this.summaryLabel);

    panel.arrangeElements();
    this.refresh();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.rebuildWidgets();
    }
  }

  private Component names() {
    List<String> names = this.moving.stream()
        .limit(MAX_NAMES)
        .map((painting) -> PackValidator.displayName(painting).getString())
        .toList();
    String joined = String.join(", ", names);
    return this.moving.size() > MAX_NAMES
        ? Component.translatable("custompaintings.editor.migration.andMore", joined, this.moving.size() - MAX_NAMES)
        : Component.literal(joined);
  }

  private EditBox field(Component narration, String value, int maxLength, Consumer<String> onChange,
      @Nullable Component hint) {
    EditBox field = new EditBox(this.font, 0, Button.DEFAULT_HEIGHT, narration);
    field.setMaxLength(maxLength);
    field.setValue(value);
    field.setCursorPosition(0);
    field.setHighlightPos(0);
    if (hint != null) {
      field.setHint(hint);
    }
    field.setResponder((text) -> {
      onChange.accept(text);
      this.refresh();
    });
    return field;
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

  private List<List<String>> pairs() {
    return MigrationWriter.movePairs(this.savedPackId, this.id.isEmpty() ? "…" : this.id, this.moving);
  }

  private void refresh() {
    if (this.splitButton == null) {
      return;
    }
    Component problem = this.problem();
    this.noticeLabel.setText(problem == null ? Component.empty() : problem);
    this.splitButton.active = problem == null;

    List<List<String>> pairs = this.pairs();
    this.migrationBox.active = !pairs.isEmpty();
    if (pairs.isEmpty()) {
      this.summaryLabel.setText(Component.translatable(KEY + "migration.none"));
    } else {
      this.summaryLabel.setText(this.addMigration ? MigrationWriter.summary(pairs) : Component.empty());
    }
  }

  private @Nullable Component problem() {
    if (this.id.isEmpty()) {
      return Component.translatable(KEY + "problem.noId");
    }
    Component idProblem = PackValidator.checkId(this.id);
    if (idProblem != null) {
      return idProblem;
    }
    if (this.id.equals(this.state.id.get())) {
      return Component.translatable(KEY + "problem.sameId");
    }
    List<PackData.Painting> paintings = this.moving.stream().map((painting) -> painting.withSavedId(null)).toList();
    boolean paintingErrors = PackValidator.validate(this.id, paintings, this.state.targetScale.get())
        .errors()
        .stream()
        .anyMatch((issue) -> issue.paintingIndex() >= 0);
    return paintingErrors ? Component.translatable(KEY + "problem.paintings") : null;
  }

  private void split() {
    if (this.problem() != null) {
      return;
    }
    List<PackData.Painting> paintings = this.moving.stream().map((painting) -> painting.withSavedId(null)).toList();
    PackData pack = PackData.create(this.id, this.name)
        .withMetadata(this.id, this.name, this.description)
        .withPaintings(paintings)
        .withTargetScale(this.state.targetScale.get());
    List<List<String>> pairs = this.pairs();
    if (this.addMigration && !pairs.isEmpty()) {
      pack = pack.withMigrations(List.of(new Migration(String.valueOf(System.currentTimeMillis()),
          Component.translatable(KEY + "from", packName(this.state)).getString(), pairs)));
    }
    this.target.split(this, pack, this.remove);
  }

  private static String packName(State state) {
    String name = state.name.get();
    return name == null || name.isBlank() ? state.id.get() : name;
  }
}
