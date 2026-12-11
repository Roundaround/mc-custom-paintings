package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.IntConsumer;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.cursor.CursorType;

import me.roundaround.custompaintings.client.gui.screen.editor.EditorScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorTextures;
import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.Axis;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.util.IntRect;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.CommonColors;
import net.minecraft.util.FormattedCharSequence;

/**
 * A tool that needs settings: its controls on the left, a large preview on the right, and Apply. It
 * adds a new edit, or with {@code editIndex} changes that one, starting from the image as it was
 * just before it.
 */
abstract class ToolScreen extends EditorScreen {
  protected static final String KEY = "custompaintings.editor.tool.";
  private static final int PANEL_MIN_WIDTH = 140;
  private static final int CHECKER_CELL = 4;
  private static final int CHECKER_LIGHT = 0xFF8B8B8B;
  private static final int CHECKER_DARK = 0xFF6B6B6B;
  private static final int CAPTION_GAP = 4;
  private static final int HINT_LINE_SPACING = 1;

  private record Stepper(IntField field, IntConsumer onChange, IconButtonWidget minus, IconButtonWidget plus) {
  }

  protected final State state;
  protected final int editIndex;
  protected final Image source;
  private final EditorTextures.Holder textures = new EditorTextures.Holder();
  private final ArrayList<Stepper> steppers = new ArrayList<>();
  private boolean simulating;
  private ThreeSectionLayoutWidget layout;
  private Button applyButton;
  protected PanelList panel;

  ToolScreen(
      Component title,
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      State state,
      int editIndex) {
    super(title, parent, minecraft);
    this.state = state;
    this.editIndex = editIndex;
    this.source = state.imageAfter(editIndex < 0 ? state.operations.get().size() : editIndex);
  }

  /** The rows of controls, added to {@link #panel}. */
  protected abstract void buildControls();

  /** The edit the current settings make. */
  protected abstract EditOperation operation();

  /** Every setting, as a value that compares equal when nothing differs. */
  protected abstract Object settings();

  protected abstract void restoreSettings(Object settings);

  /** True while a step is being tried out; a tool's change handler then leaves its widgets alone. */
  protected boolean isSimulating() {
    return this.simulating;
  }

  /** Whether Apply would change anything. */
  protected abstract boolean changesImage();

  protected abstract void drawPreview(GuiGraphicsExtractor context, IntRect bounds, int mouseX, int mouseY);

  /** The cursor over the preview at a point, or while dragging on it; null for the normal arrow. */
  protected @Nullable CursorType previewCursor(double mouseX, double mouseY, boolean dragging) {
    return null;
  }

  /** How to use the preview, shown under its caption; null for none. */
  protected @Nullable Component hint() {
    return null;
  }

  protected void onPreviewPress(double mouseX, double mouseY) {
  }

  protected void onPreviewDrag(double mouseX, double mouseY) {
  }

  protected void onPreviewRelease() {
  }

  @Override
  protected void init() {
    this.steppers.clear();
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);
    this.layout.getBody().flowAxis(Axis.HORIZONTAL).spacing(GuiUtil.PADDING).padding(GuiUtil.PADDING);

    this.panel = this.layout.addBody(new PanelList(this.minecraft), (parent, self) -> self.setSize(
        Math.max(PANEL_MIN_WIDTH, Math.round(parent.getInnerWidth() * 0.4f)), parent.getInnerHeight()));
    this.buildControls();
    this.layout.addBody(new Preview(), (parent, self) -> self.setSize(parent.getUnusedSpace(self),
        parent.getInnerHeight()));

    this.applyButton = this.layout.addFooter(Button.builder(Component.translatable(KEY + "apply"), (button) -> {
      if (this.editIndex < 0) {
        this.state.addOperation(this.operation());
      } else {
        this.state.replaceOperation(this.editIndex, this.operation());
      }
      this.onClose();
    }).build());
    this.layout.addFooter(Button.builder(CommonComponents.GUI_CANCEL, (button) -> this.onClose()).build());

    this.layout.visitWidgets(this::addRenderableWidget);
    this.layout.arrangeElements();
    this.settingsChanged();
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
  }

  @Override
  public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
    super.extractBackground(context, mouseX, mouseY, delta);
    if (this.layout == null) {
      return;
    }
    context.blit(RenderPipelines.GUI_TEXTURED, FlowListWidget.Textures.borderTop(this.minecraft), 0,
        this.layout.getHeaderHeight() - 2, 0, 0, this.width, 2, 32, 2);
    context.blit(RenderPipelines.GUI_TEXTURED, FlowListWidget.Textures.borderBottom(this.minecraft), 0,
        this.height - this.layout.getFooterHeight(), 0, 0, this.width, 2, 32, 2);
  }

  /** Call after any setting changes. */
  protected void settingsChanged() {
    if (this.applyButton != null) {
      this.applyButton.active = this.changesImage();
    }
    for (Stepper stepper : this.steppers) {
      stepper.minus().active = this.wouldChange(stepper, -1);
      stepper.plus().active = this.wouldChange(stepper, 1);
    }
  }

  /** Tries the step on the settings, through the tool's own clamping, and puts them back. */
  private boolean wouldChange(Stepper stepper, int delta) {
    int current = stepper.field().getInt();
    if (current < 0) {
      return true;
    }
    int next = Math.clamp((long) current + delta, stepper.field().getMin(), stepper.field().getMax());
    if (next == current) {
      return false;
    }
    Object before = this.settings();
    this.simulating = true;
    try {
      stepper.onChange().accept(next);
      return !before.equals(this.settings());
    } finally {
      this.restoreSettings(before);
      this.simulating = false;
    }
  }

  /** Keeps the textures for exactly these images; anything drawn with {@link #drawImage} must be here. */
  protected void showImages(Collection<Image> images) {
    this.textures.hold(images);
  }

  protected LabelWidget label(Component text) {
    return LabelWidget.builder(this.font, text)
        .alignTextLeft()
        .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
        .hideBackground()
        .showShadow()
        .build();
  }

  /** Wrapped text, as tall as it needs for the panel's width. */
  protected LabelWidget addText(Component text) {
    return this.panel.addText(this.font, text);
  }

  /** A labelled number field between − and + buttons. */
  protected IntField addIntRow(int labelWidth, Component label, int min, int max, int value, IntConsumer onChange) {
    IntField field = new IntField(this.font, label, min, max, value, onChange);
    IconButtonWidget minus = IconButtonWidget.builder(BuiltinIcon.MINUS_18, Constants.MOD_ID)
        .vanillaSize()
        .messageAndTooltip(Component.translatable(KEY + "decrease"))
        .onPress((button) -> field.step(-1))
        .build();
    IconButtonWidget plus = IconButtonWidget.builder(BuiltinIcon.PLUS_18, Constants.MOD_ID)
        .vanillaSize()
        .messageAndTooltip(Component.translatable(KEY + "increase"))
        .onPress((button) -> field.step(1))
        .build();
    this.steppers.add(new Stepper(field, onChange, minus, plus));
    this.panel.add(Button.DEFAULT_HEIGHT, new int[]{labelWidth, minus.getWidth(), 0, plus.getWidth()},
        this.label(label), minus, field, plus);
    return field;
  }

  protected int labelWidth(Component... labels) {
    int width = 0;
    for (Component label : labels) {
      width = Math.max(width, this.font.width(label));
    }
    return width + GuiUtil.PADDING;
  }

  /** The largest rectangle with the image's shape that fits in {@code box}, centred. */
  protected static IntRect fit(IntRect box, int width, int height) {
    if (width <= 0 || height <= 0) {
      return IntRect.byDimensions(box.left(), box.top(), 0, 0);
    }
    float scale = Math.min(box.getWidth() / (float) width, box.getHeight() / (float) height);
    int w = Math.max(1, Math.round(width * scale));
    int h = Math.max(1, Math.round(height * scale));
    return IntRect.byDimensions(box.left() + (box.getWidth() - w) / 2, box.top() + (box.getHeight() - h) / 2, w, h);
  }

  protected static boolean contains(IntRect rect, double x, double y) {
    return x >= rect.left() && x < rect.right() && y >= rect.top() && y < rect.bottom();
  }

  /** The image over a checkerboard, so transparent parts show, with a dark outline. */
  protected static void drawImage(GuiGraphicsExtractor context, Image image, IntRect bounds) {
    drawChecker(context, bounds);
    GuiUtil.drawTexturedQuad(context, EditorTextures.textureId(image), bounds.left(), bounds.right(),
        bounds.top(), bounds.bottom());
    GuiUtil.drawStrokedRectangle(context, bounds, CommonColors.BLACK, true);
  }

  protected static void drawChecker(GuiGraphicsExtractor context, IntRect bounds) {
    for (int x = bounds.left(); x < bounds.right(); x += CHECKER_CELL) {
      for (int y = bounds.top(); y < bounds.bottom(); y += CHECKER_CELL) {
        boolean light = ((x - bounds.left()) / CHECKER_CELL + (y - bounds.top()) / CHECKER_CELL) % 2 == 0;
        context.fill(x, y, Math.min(x + CHECKER_CELL, bounds.right()), Math.min(y + CHECKER_CELL, bounds.bottom()),
            light ? CHECKER_LIGHT : CHECKER_DARK);
      }
    }
  }

  /** The preview's area above its one-line caption and the hint. */
  protected IntRect aboveCaption(IntRect bounds) {
    return IntRect.byBounds(bounds.left(), bounds.top(), bounds.right(),
        bounds.bottom() - this.font.lineHeight - CAPTION_GAP - this.hintHeight(bounds.getWidth()));
  }

  /** The caption, centred under the preview, then the hint wrapped beneath it. */
  protected void drawCaption(GuiGraphicsExtractor context, IntRect bounds, Component caption) {
    int centreX = (bounds.left() + bounds.right()) / 2;
    List<FormattedCharSequence> hint = this.hintLines(bounds.getWidth());
    int y = bounds.bottom() - this.hintHeight(bounds.getWidth()) - this.font.lineHeight;
    context.centeredText(this.font, caption, centreX, y, GuiUtil.LABEL_COLOR);
    y += this.font.lineHeight + CAPTION_GAP;
    for (FormattedCharSequence line : hint) {
      context.centeredText(this.font, line, centreX, y, GuiUtil.LABEL_COLOR);
      y += this.font.lineHeight + HINT_LINE_SPACING;
    }
  }

  private List<FormattedCharSequence> hintLines(int width) {
    Component hint = this.hint();
    return hint == null ? List.of() : this.font.split(hint, width);
  }

  private int hintHeight(int width) {
    int lines = this.hintLines(width).size();
    return lines == 0 ? 0 : CAPTION_GAP + lines * (this.font.lineHeight + HINT_LINE_SPACING) - HINT_LINE_SPACING;
  }

  private class Preview extends AbstractWidget {
    private int mouseX;
    private int mouseY;
    private boolean dragging;

    Preview() {
      super(0, 0, 0, 0, Component.empty());
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
      this.mouseX = mouseX;
      this.mouseY = mouseY;
      ToolScreen.this.drawPreview(context, IntRect.fromWidget(this), mouseX, mouseY);
      // Each widget type asks for its own cursor; nothing calls this for a plain AbstractWidget.
      this.handleCursor(context);
    }

    @Override
    protected void handleCursor(GuiGraphicsExtractor context) {
      if (this.isHovered() || this.dragging) {
        CursorType cursor = ToolScreen.this.previewCursor(this.mouseX, this.mouseY, this.dragging);
        if (cursor != null) {
          context.requestCursor(cursor);
        }
      }
    }

    @Override
    public void onClick(MouseButtonEvent click, boolean doubled) {
      this.dragging = true;
      ToolScreen.this.onPreviewPress(click.x(), click.y());
    }

    @Override
    protected void onDrag(MouseButtonEvent click, double deltaX, double deltaY) {
      ToolScreen.this.onPreviewDrag(click.x(), click.y());
    }

    @Override
    public void onRelease(MouseButtonEvent click) {
      this.dragging = false;
      ToolScreen.this.onPreviewRelease();
    }

    @Override
    public void playDownSound(SoundManager soundManager) {
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput builder) {
    }
  }
}
