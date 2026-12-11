package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.gui.widget.ImageButtonWidget;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.util.StringUtil;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.ParentElementEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Util;

/**
 * Every image being added, on one screen: its ID, name and block size, and how it fits. Images come in
 * exactly as they are; changing them is the painting editor's job. Import adds them all as one undo
 * step; Cancel adds nothing.
 */
public class ImportReviewScreen extends EditorScreen {
  private static final int THUMB_SIZE = 40;
  private static final int NAME_COLUMN = 118;
  private static final int BLOCKS_FIELD = 24;
  private static final int MUTED_COLOR = IssueMarks.NOTICE_COLOR;

  public interface Target {
    void importPaintings(List<PackData.Painting> paintings);
  }

  /** One file and the choices made for it. */
  private static final class Row {
    final PaintingImporter.Candidate candidate;
    String id;
    String name;
    int blockWidth;
    int blockHeight;

    Row(PaintingImporter.Candidate candidate) {
      this.candidate = candidate;
      this.id = candidate.id();
      this.name = candidate.name();
      this.blockWidth = candidate.blockWidth();
      this.blockHeight = candidate.blockHeight();
    }
  }

  private final List<Row> rows;
  private final Set<String> packIds;
  private final int targetScale;
  private final Target target;
  private final EditorTextures.Holder textures = new EditorTextures.Holder();
  private final ArrayList<Runnable> rowRefreshers = new ArrayList<>();
  private boolean importing = false;

  // Rebuilt on resize, like the other list screens whose rows depend on the width.
  private ThreeSectionLayoutWidget layout;
  private LabelWidget summaryLabel;
  private Button importButton;

  public ImportReviewScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      List<PaintingImporter.Candidate> candidates,
      Set<String> packIds,
      int targetScale,
      Target target) {
    super(Component.translatable("custompaintings.editor.import.title"), parent, minecraft);
    this.rows = candidates.stream().map(Row::new).toList();
    this.packIds = Set.copyOf(packIds);
    this.targetScale = targetScale;
    this.target = target;
    this.textures.hold(candidates.stream().map(PaintingImporter.Candidate::image).toList());
  }

  @Override
  protected void init() {
    this.rowRefreshers.clear();
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);
    this.summaryLabel = this.layout.addHeader(LabelWidget.builder(this.font, Component.empty())
        .alignTextCenterX()
        .hideBackground()
        .showShadow()
        .build());
    this.layout.setHeaderHeight(GuiUtil.DEFAULT_HEADER_FOOTER_HEIGHT + this.font.lineHeight + GuiUtil.PADDING);

    LinearLayoutWidget body = this.layout.addBody(
        LinearLayoutWidget.vertical().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
        (parent, self) -> self.setDimensions(parent.getWidth(), parent.getHeight()));
    ReviewList list = body.add(new ReviewList(this.minecraft, this.width, 0),
        (parent, self) -> self.setSize(parent.getWidth(), parent.getUnusedSpace(self)));
    for (Row row : this.rows) {
      list.addEntry(ReviewList.Entry.factory(this, row));
    }

    this.importButton = this.layout.addFooter(Button.builder(Component.empty(), (button) -> this.importAll()).build());
    this.layout.addFooter(Button.builder(CommonComponents.GUI_CANCEL, this::done).build());

    this.layout.visitWidgets(this::addRenderableWidget);
    this.refresh();
    this.layout.arrangeElements();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.rebuildWidgets();
    }
  }

  @Override
  public void removed() {
    this.textures.close();
    super.removed();
  }

  /** Recolours every row's verdict and updates the summary and the Import button. */
  private void refresh() {
    this.rowRefreshers.forEach(Runnable::run);
    long importable = this.rows.stream().filter((row) -> row.candidate.importable()).count();
    long failed = this.rows.size() - importable;
    boolean idProblems = this.rows.stream()
        .filter((row) -> row.candidate.importable())
        .anyMatch((row) -> this.idProblem(row) != null);

    MutableComponent summary = Component.translatable(this.rows.size() == 1
        ? "custompaintings.editor.import.summary.one"
        : "custompaintings.editor.import.summary", this.rows.size());
    if (failed > 0) {
      summary.append(Component.translatable("custompaintings.editor.import.summary.failed", failed));
    }
    if (idProblems) {
      summary.append(Component.translatable("custompaintings.editor.import.summary.fixIds"));
    }
    this.summaryLabel.setText(summary);
    this.importButton.setMessage(Component.translatable("custompaintings.editor.import.button", importable));
    this.importButton.active = !this.importing && importable > 0 && !idProblems;
  }

  /** Why a row's ID can't be used: invalid, already in the pack, or taken by an earlier row. */
  private @Nullable Component idProblem(Row row) {
    Component problem = PackValidator.checkId(row.id);
    if (problem != null) {
      return problem;
    }
    if (this.packIds.contains(row.id)) {
      return Component.translatable("custompaintings.editor.issue.id.taken");
    }
    for (Row other : this.rows) {
      if (other == row) {
        break;
      }
      if (other.candidate.importable() && other.id.equals(row.id)) {
        return Component.translatable("custompaintings.editor.import.idRepeated");
      }
    }
    return null;
  }

  /** The verdict line for a row and the full list for its tooltip. */
  private Verdict verdict(Row row) {
    PaintingImporter.Candidate candidate = row.candidate;
    if (!candidate.importable()) {
      return new Verdict(candidate.problem(), IssueMarks.ERROR_COLOR, List.of(), PackValidator.Severity.ERROR, null);
    }

    ArrayList<Component> lines = new ArrayList<>();
    Component idProblem = this.idProblem(row);
    Image image = candidate.image();
    int pixels = PackValidator.targetPixelsPerBlock(this.targetScale);
    int width = image.width();
    int height = image.height();
    List<PackValidator.Issue> issues = PackValidator.fit(0, width, height, row.blockWidth, row.blockHeight,
        this.targetScale);
    issues.forEach((issue) -> lines.add(issue.message().copy().withColor(IssueMarks.color(issue.severity()))));
    if (candidate.note() != null) {
      lines.add(candidate.note());
    }
    PackValidator.Severity imageMark = IssueMarks.worst(issues, PackValidator.Field.IMAGE);
    PackValidator.Severity blocksMark = IssueMarks.worst(issues, PackValidator.Field.BLOCKS);

    if (idProblem != null) {
      lines.addFirst(idProblem.copy().withColor(IssueMarks.ERROR_COLOR));
      return new Verdict(idProblem, IssueMarks.ERROR_COLOR, lines, imageMark, blocksMark);
    }
    for (PackValidator.Severity severity : PackValidator.Severity.values()) {
      for (PackValidator.Issue issue : issues) {
        if (issue.severity() == severity) {
          return new Verdict(issue.message(), IssueMarks.color(severity), lines, imageMark, blocksMark);
        }
      }
    }
    if (width == row.blockWidth * pixels && height == row.blockHeight * pixels) {
      return new Verdict(Component.translatable("custompaintings.editor.issue.fit.exact", this.targetScale),
          IssueMarks.OK_COLOR, lines, null, null);
    }
    return new Verdict(candidate.note() == null ? Component.empty() : candidate.note(), MUTED_COLOR, lines, null,
        null);
  }

  /** The verdict line and its tooltip, and the marks for the image and the block size. */
  private record Verdict(
      Component text,
      int color,
      List<Component> details,
      @Nullable PackValidator.Severity image,
      @Nullable PackValidator.Severity blocks) {
  }

  private void importAll() {
    if (this.importing) {
      return;
    }
    this.importing = true;
    this.refresh();

    record Choice(PaintingImporter.Candidate candidate, String id, String name, int width, int height) {
    }
    List<Choice> choices = this.rows.stream()
        .filter((row) -> row.candidate.importable())
        .map((row) -> new Choice(row.candidate, row.id, row.name, row.blockWidth, row.blockHeight))
        .toList();

    CompletableFuture.supplyAsync(() -> choices.stream().map((choice) -> new PackData.Painting(choice.id(),
        choice.name(), "", choice.width(), choice.height(), choice.candidate().image(), choice.candidate().png()))
        .toList(), Util.backgroundExecutor()).whenCompleteAsync((paintings, error) -> {
      this.importing = false;
      if (error != null) {
        CustomPaintingsMod.LOGGER.warn("Failed to import images", error);
        this.refresh();
        return;
      }
      this.target.importPaintings(paintings);
    }, this.minecraft);
  }

  private static class ReviewList extends ParentElementEntryListWidget<ReviewList.Entry> {
    public ReviewList(Minecraft minecraft, int width, int height) {
      super(minecraft, 0, 0, width, height);
      this.setContentPadding(GuiUtil.PADDING);
      this.setRowSpacing(GuiUtil.PADDING);
    }

    private static class Entry extends ParentElementEntryListWidget.Entry {
      private static final int HEIGHT = 2 * Button.DEFAULT_HEIGHT + GuiUtil.PADDING;

      private final ImageButtonWidget thumbnail;
      private @Nullable PackValidator.Severity imageSeverity;

      public Entry(int index, int x, int y, int width, ImportReviewScreen screen, Row row) {
        super(index, x, y, width, HEIGHT);
        Font font = screen.font;
        PaintingImporter.Candidate candidate = row.candidate;

        LinearLayoutWidget layout = this.addLayout(
            LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
            (self) -> self.setPositionAndDimensions(
                this.getContentLeft(),
                this.getContentTop(),
                this.getContentWidth(),
                this.getContentHeight()));

        this.thumbnail = layout.add(new ImageButtonWidget(Component.empty(), (button) -> {
        }, EditorTextures::textureId, candidate.image()), (parent, self) -> self.setSize(THUMB_SIZE, THUMB_SIZE));
        this.thumbnail.active = false;

        int fixedColumns = candidate.importable()
            ? namesColumnWidth(font) + blocksColumnWidth(font) + 2 * GuiUtil.PADDING
            : 0;
        LinearLayoutWidget info = layout.add(
            LinearLayoutWidget.vertical().spacing(2).defaultOffAxisContentAlignStart(),
            (parent, self) -> self.setDimensions(
                parent.getWidth() - THUMB_SIZE - fixedColumns - parent.getSpacing(),
                HEIGHT));
        info.add(label(font, Component.literal(candidate.fileName()), GuiUtil.LABEL_COLOR),
            (parent, self) -> self.setSize(parent.getWidth(), font.lineHeight + 2));
        LabelWidget verdictLabel = info.add(LabelWidget.builder(font, Component.empty())
                .alignTextLeft()
                .alignTextTop()
                .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
                .maxLines(2)
                .lineSpacing(1)
                .hideBackground()
                .showShadow()
                .color(MUTED_COLOR)
                .build(),
            (parent, self) -> self.setSize(parent.getWidth(), 2 * (font.lineHeight + 1)));

        if (candidate.importable()) {
          LinearLayoutWidget names = layout.add(
              LinearLayoutWidget.vertical().spacing(GuiUtil.PADDING),
              (parent, self) -> self.setDimensions(namesColumnWidth(font), HEIGHT));
          EditBox idField = labelledField(names, font, "id", textField(font, "id", row.id,
              PackValidator.MAX_ID_LENGTH, (value) -> {
                row.id = value;
                screen.refresh();
              }));
          EditBox nameField = labelledField(names, font, "name",
              textField(font, "name", row.name, 256, (value) -> row.name = value));
          nameField.setTooltip(Tooltip.create(Component.translatable("custompaintings.editor.import.nameHint")));

          LinearLayoutWidget blocks = layout.add(
              LinearLayoutWidget.horizontal().spacing(2).defaultOffAxisContentAlignEnd(),
              (parent, self) -> self.setDimensions(blocksColumnWidth(font), sizeControlHeight(font)));
          EditBox widthField = sizeControl(screen, blocks, font, "width", () -> row.blockWidth, (value) -> {
            row.blockWidth = value;
            screen.refresh();
          });
          blocks.add(label(font, Component.literal("×"), MUTED_COLOR),
              (parent, self) -> self.setSize(font.width("×"), Button.DEFAULT_HEIGHT));
          EditBox heightField = sizeControl(screen, blocks, font, "height", () -> row.blockHeight, (value) -> {
            row.blockHeight = value;
            screen.refresh();
          });
          screen.rowRefreshers.add(() -> {
            PackValidator.Severity severity = screen.verdict(row).blocks();
            markBlocks(widthField, severity);
            markBlocks(heightField, severity);
          });

          screen.rowRefreshers.add(() -> {
            Component problem = screen.idProblem(row);
            idField.setTextColor(problem == null ? GuiUtil.LABEL_COLOR : GuiUtil.ERROR_COLOR);
            idField.setTooltip(Tooltip.create(problem == null
                ? Component.translatable("custompaintings.editor.import.idHint")
                : problem));
          });
        }

        screen.rowRefreshers.add(() -> {
          Verdict verdict = screen.verdict(row);
          this.imageSeverity = verdict.image();
          verdictLabel.batchUpdates(() -> {
            verdictLabel.setText(verdict.text());
            verdictLabel.setColor(verdict.color());
          });
          verdictLabel.setTooltip(verdict.details().isEmpty() ? null : Tooltip.create(join(verdict.details())));
        });

        layout.visitWidgets(this::addDrawableChild);
      }

      private static int blocksColumnWidth(Font font) {
        return 2 * (BLOCKS_FIELD + 2 + IconButtonWidget.SIZE_S) + font.width("×") + 4;
      }

      /**
       * A block-size field with + and - stacked beside it, as Trove's config screens lay out number
       * fields. The buttons go through the field, so typing and clicking behave the same.
       */
      /** The names column: the ID and Name fields, each with its label to the left. */
      private static int namesColumnWidth(Font font) {
        return NAME_COLUMN + nameLabelWidth(font) + GuiUtil.PADDING;
      }

      private static int nameLabelWidth(Font font) {
        return Math.max(font.width(Component.translatable("custompaintings.editor.painting.id")),
            font.width(Component.translatable("custompaintings.editor.painting.name")));
      }

      private static EditBox labelledField(LinearLayoutWidget names, Font font, String key, EditBox field) {
        LinearLayoutWidget row = names.add(
            LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
            (parent, self) -> self.setDimensions(parent.getWidth(), Button.DEFAULT_HEIGHT));
        row.add(label(font, Component.translatable("custompaintings.editor.painting." + key), GuiUtil.LABEL_COLOR),
            (parent, self) -> self.setSize(nameLabelWidth(font), Button.DEFAULT_HEIGHT));
        return row.add(field, (parent, self) -> self.setWidth(parent.getUnusedSpace(self)));
      }

      /** A size field's label above it, then the field. */
      private static int sizeControlHeight(Font font) {
        return font.lineHeight + 2 + Button.DEFAULT_HEIGHT;
      }

      private static EditBox sizeControl(
          ImportReviewScreen screen,
          LinearLayoutWidget blocks,
          Font font,
          String key,
          IntSupplier value,
          IntConsumer onChange) {
        int controlWidth = BLOCKS_FIELD + 2 + IconButtonWidget.SIZE_S;
        LinearLayoutWidget column = blocks.add(
            LinearLayoutWidget.vertical().spacing(2).defaultOffAxisContentAlignStart(),
            (parent, self) -> self.setDimensions(controlWidth, sizeControlHeight(font)));
        column.add(label(font, Component.translatable("custompaintings.editor.painting." + key), GuiUtil.LABEL_COLOR),
            (parent, self) -> self.setSize(controlWidth, font.lineHeight));
        LinearLayoutWidget control = column.add(
            LinearLayoutWidget.horizontal().spacing(2).defaultOffAxisContentAlignCenter(),
            (parent, self) -> self.setDimensions(controlWidth, Button.DEFAULT_HEIGHT));
        EditBox field = control.add(blocksField(font, key, value.getAsInt(), onChange));
        field.setTooltip(Tooltip.create(Component.translatable("custompaintings.editor.import." + key + "Hint",
            PackValidator.MIN_BLOCKS, PackValidator.MAX_BLOCKS)));
        LinearLayoutWidget steps = control.add(
            LinearLayoutWidget.vertical().spacing(Button.DEFAULT_HEIGHT - 2 * IconButtonWidget.SIZE_S));
        IconButtonWidget plus = steps.add(IconButtonWidget.builder(BuiltinIcon.PLUS_9, Constants.MOD_ID)
            .small()
            .messageAndTooltip(Component.translatable("custompaintings.editor.painting.increase"))
            .onPress((button) -> field.setValue(String.valueOf(
                Math.min(PackValidator.MAX_BLOCKS, value.getAsInt() + 1))))
            .build());
        IconButtonWidget minus = steps.add(IconButtonWidget.builder(BuiltinIcon.MINUS_9, Constants.MOD_ID)
            .small()
            .messageAndTooltip(Component.translatable("custompaintings.editor.painting.decrease"))
            .onPress((button) -> field.setValue(String.valueOf(
                Math.max(PackValidator.MIN_BLOCKS, value.getAsInt() - 1))))
            .build());
        screen.rowRefreshers.add(() -> {
          plus.active = value.getAsInt() < PackValidator.MAX_BLOCKS;
          minus.active = value.getAsInt() > PackValidator.MIN_BLOCKS;
        });
        return field;
      }

      private static Component join(List<Component> lines) {
        MutableComponent text = Component.empty();
        for (int i = 0; i < lines.size(); i++) {
          if (i > 0) {
            text.append("\n");
          }
          text.append(lines.get(i));
        }
        return text;
      }

      private static LabelWidget label(Font font, Component text, int color) {
        return LabelWidget.builder(font, text)
            .alignTextLeft()
            .alignTextCenterY()
            .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
            .hideBackground()
            .showShadow()
            .color(color)
            .build();
      }

      private static EditBox textField(
          Font font,
          String key,
          String value,
          int maxLength,
          java.util.function.Consumer<String> onChange) {
        EditBox field = new EditBox(font, 0, Button.DEFAULT_HEIGHT,
            Component.translatable("custompaintings.editor.painting." + key));
        field.setMaxLength(maxLength);
        field.setValue(value);
        field.setCursorPosition(0);
        field.setHighlightPos(0);
        field.setHint(Component.translatable("custompaintings.editor.import." + key + "Placeholder"));
        field.setResponder(onChange);
        return field;
      }

      @Override
      protected void renderContent(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
        super.renderContent(context, mouseX, mouseY, delta);
        IssueMarks.drawMark(context, this.imageSeverity, this.thumbnail.getImageBounds().left(),
            this.thumbnail.getImageBounds().top());
      }

      /** Yellow or red when the size has a problem; text that isn't a valid size stays red either way. */
      private static void markBlocks(EditBox field, @Nullable PackValidator.Severity severity) {
        if (StringUtil.inRange(field.getValue(), PackValidator.MIN_BLOCKS, PackValidator.MAX_BLOCKS)) {
          field.setTextColor(IssueMarks.color(severity, GuiUtil.LABEL_COLOR));
        }
      }

      private static EditBox blocksField(Font font, String key, int value, IntConsumer onChange) {
        EditBox field = new EditBox(font, BLOCKS_FIELD, Button.DEFAULT_HEIGHT,
            Component.translatable("custompaintings.editor.painting." + key)) {
          @Override
          public boolean charTyped(CharacterEvent event) {
            return Character.isDigit(event.codepoint()) && super.charTyped(event);
          }
        };
        field.setMaxLength(2);
        field.setValue(String.valueOf(value));
        field.setCursorPosition(0);
        field.setHighlightPos(0);
        field.setResponder((text) -> {
          try {
            int parsed = Integer.parseInt(text);
            if (parsed >= PackValidator.MIN_BLOCKS && parsed <= PackValidator.MAX_BLOCKS) {
              field.setTextColor(GuiUtil.LABEL_COLOR);
              onChange.accept(parsed);
              return;
            }
          } catch (NumberFormatException ignored) {
          }
          field.setTextColor(GuiUtil.ERROR_COLOR);
        });
        return field;
      }

      public static FlowListWidget.EntryFactory<Entry> factory(ImportReviewScreen screen, Row row) {
        return (index, left, top, width) -> new Entry(index, left, top, width, screen, row);
      }
    }
  }
}
