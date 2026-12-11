package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.EnumMap;
import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.custompaintings.resource.file.EditOperation.Filter;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.util.IntRect;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.CommonColors;

/**
 * Scale: a size in pixels and a filter. The preview shows every filter's result side by side, so the
 * choice is made by eye; click one to pick it. A result too big for its cell shows its centre at
 * actual size.
 */
public class ScaleScreen extends ToolScreen {
  private static final int[] PRESETS = {16, 32, 64, 128};
  private static final int SELECTED_COLOR = 0xFFFFD65A;
  private static final int CELL_GAP = 6;
  // Settings must stay this long before the previews are worked out again.
  private static final int SETTLE_TICKS = 4;

  private final int sourceWidth;
  private final int sourceHeight;
  private final int blockWidth;
  private final int blockHeight;
  private int width;
  private int height;
  private Filter filter;
  // Until a filter is picked, it follows the size: see Filter.suggested.
  private boolean filterChosen;
  private boolean keepProportions;

  private final EnumMap<Filter, Image> previews = new EnumMap<>(Filter.class);
  private final EnumMap<Filter, IntRect> cells = new EnumMap<>(Filter.class);
  private boolean windowed;
  private int previewWidth;
  private int previewHeight;
  private int unsettledTicks = -1;

  private IntField widthField;
  private IntField heightField;
  private CycleButton<Filter> filterButton;
  private LabelWidget filterHint;
  private LabelWidget result;

  public ScaleScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      State state,
      int editIndex,
      @Nullable EditOperation.Scale existing) {
    super(Component.translatable(KEY + "scale"), parent, minecraft, state, editIndex);
    this.sourceWidth = this.source.width();
    this.sourceHeight = this.source.height();
    this.blockWidth = state.blockWidth.get();
    this.blockHeight = state.blockHeight.get();
    if (existing != null) {
      this.width = existing.width();
      this.height = existing.height();
      this.filter = existing.filter();
      this.filterChosen = true;
    } else {
      int pixels = PackValidator.targetPixelsPerBlock(state.targetScale);
      this.width = this.blockWidth * pixels;
      this.height = this.blockHeight * pixels;
      this.filter = Filter.suggested(this.sourceWidth, this.sourceHeight, this.width, this.height);
    }
    this.keepProportions = (long) this.width * this.sourceHeight == (long) this.height * this.sourceWidth;
    this.computePreviews();
  }

  @Override
  protected void buildControls() {
    Component widthLabel = Component.translatable("custompaintings.editor.painting.width");
    Component heightLabel = Component.translatable("custompaintings.editor.painting.height");
    int labelWidth = this.labelWidth(widthLabel, heightLabel);
    this.widthField = this.addIntRow(labelWidth, widthLabel, 1, PackValidator.MAX_IMAGE_SIZE, this.width,
        (value) -> {
          this.width = value;
          if (this.keepProportions) {
            this.height = Math.clamp(Math.round((double) value * this.sourceHeight / this.sourceWidth), 1,
                PackValidator.MAX_IMAGE_SIZE);
          }
          this.changed();
        });
    this.heightField = this.addIntRow(labelWidth, heightLabel, 1, PackValidator.MAX_IMAGE_SIZE, this.height,
        (value) -> {
          this.height = value;
          if (this.keepProportions) {
            this.width = Math.clamp(Math.round((double) value * this.sourceWidth / this.sourceHeight), 1,
                PackValidator.MAX_IMAGE_SIZE);
          }
          this.changed();
        });
    this.panel.add(Button.DEFAULT_HEIGHT, Checkbox.builder(Component.translatable(KEY + "scale.keepProportions"),
            this.font)
        .selected(this.keepProportions)
        .onValueChange((checkbox, value) -> this.keepProportions = value)
        .build());

    this.panel.add(this.font.lineHeight + 2, this.label(Component.translatable(KEY + "scale.perBlock")));
    int target = PackValidator.targetPixelsPerBlock(this.state.targetScale);
    Button[] presets = new Button[PRESETS.length];
    for (int i = 0; i < PRESETS.length; i++) {
      int pixels = PRESETS[i];
      presets[i] = Button.builder(Component.literal(String.valueOf(pixels)), (button) -> {
        this.width = this.blockWidth * pixels;
        this.height = this.blockHeight * pixels;
        this.changed();
      }).tooltip(Tooltip.create(Component.translatable(pixels == target ? KEY + "scale.preset.target"
          : KEY + "scale.preset", pixels, this.blockWidth * pixels, this.blockHeight * pixels))).build();
    }
    this.panel.add(Button.DEFAULT_HEIGHT, presets);
    this.result = this.addText(this.resultText());

    this.filterButton = CycleButton.builder(Filter::label, this.filter)
        .withValues(Filter.values())
        .create(0, 0, 100, Button.DEFAULT_HEIGHT, Component.translatable(KEY + "scale.filter"),
            (button, value) -> {
              this.filter = value;
              this.filterChosen = true;
              this.changed();
            });
    this.panel.add(Button.DEFAULT_HEIGHT, this.filterButton);
    this.filterHint = this.addText(this.filter.hint());
  }

  @Override
  protected EditOperation operation() {
    return new EditOperation.Scale(this.width, this.height, this.filter);
  }

  @Override
  protected boolean changesImage() {
    return this.width != this.sourceWidth || this.height != this.sourceHeight;
  }

  @Override
  public void tick() {
    if (this.unsettledTicks >= 0 && ++this.unsettledTicks >= SETTLE_TICKS) {
      this.unsettledTicks = -1;
      this.computePreviews();
    }
  }

  private record Settings(int width, int height, Filter filter, boolean keepProportions) {
  }

  @Override
  protected Object settings() {
    return new Settings(this.width, this.height, this.filter, this.keepProportions);
  }

  @Override
  protected void restoreSettings(Object settings) {
    Settings saved = (Settings) settings;
    this.width = saved.width();
    this.height = saved.height();
    this.filter = saved.filter();
    this.keepProportions = saved.keepProportions();
  }

  private void changed() {
    if (this.isSimulating()) {
      return;
    }
    if (!this.filterChosen) {
      this.filter = Filter.suggested(this.sourceWidth, this.sourceHeight, this.width, this.height);
    }
    if (this.widthField != null) {
      this.widthField.setInt(this.width);
      this.heightField.setInt(this.height);
      this.filterButton.setValue(this.filter);
      this.filterHint.setText(this.filter.hint());
      this.result.setText(this.resultText());
    }
    this.unsettledTicks = 0;
    this.settingsChanged();
  }

  private Component resultText() {
    double x = (double) this.width / this.blockWidth;
    double y = (double) this.height / this.blockHeight;
    Component perBlock = x == y
        ? Component.translatable("custompaintings.editor.painting.info.perBlock", PackValidator.formatPixels(x))
        : Component.translatable("custompaintings.editor.painting.info.perBlockXY", PackValidator.formatPixels(x),
            PackValidator.formatPixels(y));
    return Component.translatable(KEY + "scale.result", perBlock);
  }

  /** Each filter's result, or its centre at actual size when the result is bigger than a cell could show. */
  private void computePreviews() {
    if (this.width == this.previewWidth && this.height == this.previewHeight) {
      return;
    }
    this.previewWidth = this.width;
    this.previewHeight = this.height;
    int maxSide = 192;
    this.windowed = this.width > maxSide || this.height > maxSide;
    int ww = Math.min(this.width, maxSide);
    int wh = Math.min(this.height, maxSide);
    int x0 = (this.width - ww) / 2;
    int y0 = (this.height - wh) / 2;
    Image.Hashless source = Image.Hashless.fromImage(this.source);
    this.previews.clear();
    for (Filter filter : Filter.values()) {
      this.previews.put(filter, filter.window(source, this.width, this.height, x0, y0, ww, wh).toImage());
    }
    this.showImages(this.previews.values());
  }

  @Override
  protected void drawPreview(GuiGraphicsExtractor context, IntRect bounds, int mouseX, int mouseY) {
    IntRect area = this.aboveCaption(bounds);
    Filter[] filters = Filter.values();
    int columns = area.getWidth() >= area.getHeight() * 2 ? filters.length : 3;
    int rows = (filters.length + columns - 1) / columns;
    // Room for two lines, so a long filter name wraps inside its cell.
    int labelHeight = 2 * (this.font.lineHeight + 1) + 1;
    int cellWidth = (area.getWidth() - CELL_GAP * (columns - 1)) / columns;
    int cellHeight = (area.getHeight() - CELL_GAP * (rows - 1)) / rows;

    this.cells.clear();
    for (int i = 0; i < filters.length; i++) {
      Filter filter = filters[i];
      int column = i % columns;
      int row = i / columns;
      IntRect cell = IntRect.byDimensions(area.left() + column * (cellWidth + CELL_GAP),
          area.top() + row * (cellHeight + CELL_GAP), cellWidth, cellHeight);
      this.cells.put(filter, cell);

      Image preview = this.previews.get(filter);
      IntRect imageArea = IntRect.byBounds(cell.left() + 2, cell.top() + 2, cell.right() - 2,
          cell.bottom() - labelHeight);
      if (preview != null) {
        drawImage(context, preview, fit(imageArea, preview.width(), preview.height()));
      }
      boolean selected = filter == this.filter;
      boolean hovered = contains(cell, mouseX, mouseY);
      int color = selected ? SELECTED_COLOR : GuiUtil.LABEL_COLOR;
      List<FormattedCharSequence> lines = this.font.split(filter.label(), cell.getWidth() - 4);
      int lineY = cell.bottom() - labelHeight + 2;
      for (FormattedCharSequence line : lines.subList(0, Math.min(2, lines.size()))) {
        context.centeredText(this.font, line, (cell.left() + cell.right()) / 2, lineY, color);
        lineY += this.font.lineHeight + 1;
      }
      if (selected || hovered) {
        GuiUtil.drawStrokedRectangle(context, cell, selected ? SELECTED_COLOR : CommonColors.LIGHT_GRAY);
      }
    }

    this.drawCaption(context, bounds, Component.translatable(this.windowed ? KEY + "scale.caption.center"
        : KEY + "scale.caption", this.width, this.height));
  }

  @Override
  protected @Nullable CursorType previewCursor(double mouseX, double mouseY, boolean dragging) {
    return this.cells.values().stream().anyMatch((cell) -> contains(cell, mouseX, mouseY))
        ? CursorTypes.POINTING_HAND
        : null;
  }

  @Override
  protected void onPreviewPress(double mouseX, double mouseY) {
    this.cells.forEach((filter, cell) -> {
      if (contains(cell, mouseX, mouseY) && filter != this.filter) {
        this.filter = filter;
        this.filterChosen = true;
        this.changed();
      }
    });
  }
}
