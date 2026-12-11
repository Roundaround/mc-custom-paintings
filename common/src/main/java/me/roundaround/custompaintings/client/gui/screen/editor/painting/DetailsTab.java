package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import me.roundaround.custompaintings.client.gui.screen.editor.IssueMarkWidget;
import me.roundaround.custompaintings.client.gui.screen.editor.IssueMarks;
import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.observable.Observable;
import me.roundaround.trove.observable.Subject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.network.chat.Component;

/**
 * ID, name, artist and block size, then the image's size, resolution, the pack's target and its shape,
 * and the painting's problems, each on its own labelled line. The panel scrolls when it doesn't fit.
 */
public class DetailsTab extends PaintingTab {
  private static final int TEXT_MAX_LENGTH = 256;
  private static final int FIELD_HEIGHT = Button.DEFAULT_HEIGHT;
  private static final int LINE_SPACING = 1;
  private static final String KEY = "custompaintings.editor.painting.";

  private record Problem(PackValidator.Severity severity, Component message) {
  }

  private final PanelList panel;
  private final int labelWidth;
  private final LabelWidget imageValue;
  private final LabelWidget resolutionValue;
  private final LabelWidget targetValue;
  private final LabelWidget shapeValue;
  // Rows above this index never change; the problem rows after it are rebuilt as the painting changes.
  private int fixedRows = -1;
  private int builtWidth = -1;

  public DetailsTab(Minecraft client, State state) {
    super(client, state, Component.translatable(KEY + "details"));
    this.labelWidth = Stream.of("id", "name", "artist", "width", "height", "info.image", "info.resolution",
            "info.target", "info.shape")
        .mapToInt((key) -> this.textRenderer.width(Component.translatable(KEY + key)))
        .max()
        .orElse(1) + GuiUtil.PADDING;

    this.panel = this.layout.add(new PanelList(client),
        (parent, self) -> self.setSize(parent.getInnerWidth(), parent.getInnerHeight()));

    EditBox idField = this.addTextRow("id", this.state.id, PackValidator.MAX_ID_LENGTH);
    this.addTextRow("name", this.state.name, TEXT_MAX_LENGTH);
    this.addTextRow("artist", this.state.artist, TEXT_MAX_LENGTH);
    this.addBlocksRow("width", this.state.blockWidth);
    this.addBlocksRow("height", this.state.blockHeight);

    this.panel.add(GuiUtil.PADDING, this.text(Component.empty(), GuiUtil.LABEL_COLOR));
    this.imageValue = this.addInfoRow("info.image");
    this.resolutionValue = this.addInfoRow("info.resolution");
    this.targetValue = this.addInfoRow("info.target");
    this.shapeValue = this.addInfoRow("info.shape");
    this.panel.add(this.textRenderer.lineHeight + 4,
        PanelList.heading(this.textRenderer, Component.translatable(KEY + "problems")));
    this.fixedRows = this.panel.getEntryCount();

    this.subscriptions.add(this.state.idProblem.subscribe((problem) -> {
      idField.setTextColor(problem == null ? GuiUtil.LABEL_COLOR : IssueMarks.ERROR_COLOR);
      this.rebuildProblems();
    }));
    this.subscriptions.add(Observable.subscribeAll(
        this.state.image,
        this.state.blockWidth,
        this.state.blockHeight,
        (image, width, height) -> this.update(image, width, height)));
  }

  @Override
  public void doLayout(ScreenRectangle tabArea) {
    super.doLayout(tabArea);
    // Problem rows are as tall as their wrapped text, which depends on the panel's width.
    if (tabArea.width() != this.builtWidth) {
      this.builtWidth = tabArea.width();
      this.rebuildProblems();
    }
  }

  private void update(Image image, int blockWidth, int blockHeight) {
    boolean hasImage = image != null && !image.isEmpty();
    this.imageValue.setText(hasImage
        ? Component.translatable(KEY + "info.size", image.width(), image.height())
        : Component.translatable(KEY + "noImage"));
    this.resolutionValue.setText(hasImage
        ? perBlock((double) image.width() / blockWidth, (double) image.height() / blockHeight)
        : Component.translatable(KEY + "info.none"));
    int target = PackValidator.targetPixelsPerBlock(this.state.targetScale);
    this.targetValue.setText(perBlock(target, target));
    String blockRatio = PackValidator.ratio(blockWidth, blockHeight);
    this.shapeValue.setText(!hasImage || PackValidator.aspectMatches(image.width(), image.height(), blockWidth,
        blockHeight)
        ? Component.literal(blockRatio)
        : Component.translatable(KEY + "info.shapeMismatch", PackValidator.ratio(image.width(), image.height()),
            blockRatio));
    this.rebuildProblems();
  }

  private static Component perBlock(double x, double y) {
    return x == y
        ? Component.translatable(KEY + "info.perBlock", PackValidator.formatPixels(x))
        : Component.translatable(KEY + "info.perBlockXY", PackValidator.formatPixels(x), PackValidator.formatPixels(y));
  }

  /** The ID's problem, then the size and image problems, worst first; notices are covered by the lines above. */
  private List<Problem> problems() {
    ArrayList<Problem> problems = new ArrayList<>();
    Component idProblem = this.state.idProblem.get();
    if (idProblem != null) {
      problems.add(new Problem(PackValidator.Severity.ERROR, idProblem));
    }
    IssueMarks.problems(PackValidator.fit(0, this.state.image.get(), this.state.blockWidth.get(),
            this.state.blockHeight.get(), this.state.targetScale))
        .forEach((issue) -> problems.add(new Problem(issue.severity(), issue.message())));
    return problems;
  }

  private void rebuildProblems() {
    if (this.fixedRows < 0) {
      return;
    }
    while (this.panel.getEntryCount() > this.fixedRows) {
      this.panel.removeEntry();
    }

    List<Problem> problems = this.problems();
    if (problems.isEmpty()) {
      this.panel.add(this.textRenderer.lineHeight,
          this.text(Component.translatable(KEY + "problems.none"), GuiUtil.LABEL_COLOR));
    }
    for (Problem problem : problems) {
      IssueMarkWidget mark = new IssueMarkWidget(this.textRenderer, problem.severity());
      LabelWidget text = this.text(problem.message(), IssueMarks.color(problem.severity()));
      this.panel.add((rowWidth) -> {
        // The row's own padding isn't known until it exists, so wrap a little narrower than the label.
        int textWidth = Math.max(20, rowWidth - IssueMarks.INLINE_WIDTH - 4 * GuiUtil.PADDING);
        int lines = Math.max(1, this.textRenderer.split(problem.message(), textWidth).size());
        int height = lines * (this.textRenderer.lineHeight + LINE_SPACING) - LINE_SPACING;
        text.setMaxLines(lines);
        text.setHeight(height);
        mark.setHeight(height);
        return height;
      }, new int[]{IssueMarks.INLINE_WIDTH, 0}, mark, text);
    }
    this.panel.arrangeElements();
  }

  private LabelWidget text(Component text, int color) {
    return LabelWidget.builder(this.textRenderer, text)
        .alignTextLeft()
        .alignTextTop()
        .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
        .lineSpacing(LINE_SPACING)
        .hideBackground()
        .showShadow()
        .color(color)
        .build();
  }

  private LabelWidget rowLabel(String key) {
    return LabelWidget.builder(this.textRenderer, Component.translatable(KEY + key))
        .alignTextLeft()
        .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
        .hideBackground()
        .showShadow()
        .build();
  }

  private LabelWidget addInfoRow(String key) {
    LabelWidget value = LabelWidget.builder(this.textRenderer, Component.empty())
        .alignTextLeft()
        .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
        .hideBackground()
        .showShadow()
        .build();
    this.panel.add(this.textRenderer.lineHeight + 2, new int[]{this.labelWidth, 0}, this.rowLabel(key), value);
    return value;
  }

  private EditBox addTextRow(String key, Subject<String> value, int maxLength) {
    EditBox field = new EditBox(this.textRenderer, 0, FIELD_HEIGHT, Component.translatable(KEY + key));
    field.setMaxLength(maxLength);
    setValueFromStart(field, value.get());
    field.setResponder(value::set);
    this.subscriptions.add(value.subscribe((text) -> {
      if (!field.getValue().equals(text)) {
        setValueFromStart(field, text);
      }
    }));
    this.panel.add(FIELD_HEIGHT, new int[]{this.labelWidth, 0}, this.rowLabel(key), field);
    return field;
  }

  private void addBlocksRow(String key, Subject<Integer> value) {
    IconButtonWidget minus = IconButtonWidget.builder(BuiltinIcon.MINUS_18, Constants.MOD_ID)
        .vanillaSize()
        .messageAndTooltip(Component.translatable(KEY + "decrease"))
        .onPress((button) -> value.set(Math.max(PackValidator.MIN_BLOCKS, value.get() - 1)))
        .build();
    EditBox field = new EditBox(this.textRenderer, 0, FIELD_HEIGHT, Component.translatable(KEY + key)) {
      @Override
      public boolean charTyped(CharacterEvent event) {
        return Character.isDigit(event.codepoint()) && super.charTyped(event);
      }
    };
    IconButtonWidget plus = IconButtonWidget.builder(BuiltinIcon.PLUS_18, Constants.MOD_ID)
        .vanillaSize()
        .messageAndTooltip(Component.translatable(KEY + "increase"))
        .onPress((button) -> value.set(Math.min(PackValidator.MAX_BLOCKS, value.get() + 1)))
        .build();

    field.setMaxLength(2);
    setValueFromStart(field, value.get().toString());
    field.setResponder((text) -> {
      int parsed = parseBlocks(text);
      if (parsed > 0) {
        field.setTextColor(GuiUtil.LABEL_COLOR);
        value.set(parsed);
      } else {
        field.setTextColor(IssueMarks.ERROR_COLOR);
      }
    });
    this.subscriptions.add(value.subscribe((blocks) -> {
      if (parseBlocks(field.getValue()) != blocks) {
        setValueFromStart(field, blocks.toString());
      }
      minus.active = blocks > PackValidator.MIN_BLOCKS;
      plus.active = blocks < PackValidator.MAX_BLOCKS;
    }));
    this.panel.add(FIELD_HEIGHT, new int[]{this.labelWidth, minus.getWidth(), 0, plus.getWidth()},
        this.rowLabel(key), minus, field, plus);
  }

  /** 1 to 32, or -1. */
  private static int parseBlocks(String text) {
    try {
      int value = Integer.parseInt(text);
      return value >= PackValidator.MIN_BLOCKS && value <= PackValidator.MAX_BLOCKS ? value : -1;
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  // A field still zero-wide when its text is set would otherwise keep its view scrolled past the end.
  private static void setValueFromStart(EditBox field, String text) {
    field.setValue(text);
    field.setCursorPosition(0);
    field.setHighlightPos(0);
  }
}
