package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.util.List;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.resource.file.EditOperation;
import org.lwjgl.sdl.SDLMouse;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;

import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.util.IntRect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.network.chat.Component;
import net.minecraft.util.CommonColors;

/**
 * Crop: a box over the image, moved by dragging inside it and resized by its handles, or drawn anew by
 * dragging outside it. Its shape follows the painting's unless unlocked.
 */
public class CropScreen extends ToolScreen {
  private static final int HANDLE = 5;
  private static final int GRAB = 4;
  private static final int OUTSIDE_DIM = 0xB0000000;

  // Vanilla offers no diagonal resize cursors; SDL has them.
  private static final class DiagonalCursors {
    static final CursorType NWSE = CursorType.createStandardCursor(SDLMouse.SDL_SYSTEM_CURSOR_NWSE_RESIZE,
        "custompaintings_resize_nwse", CursorType.DEFAULT);
    static final CursorType NESW = CursorType.createStandardCursor(SDLMouse.SDL_SYSTEM_CURSOR_NESW_RESIZE,
        "custompaintings_resize_nesw", CursorType.DEFAULT);
  }

  /** What pressing at a point would do: which edges a resize moves. */
  private record Hit(Drag drag, boolean left, boolean right, boolean top, boolean bottom) {
    CursorType cursor() {
      return switch (this.drag) {
        case MOVE -> CursorTypes.RESIZE_ALL;
        case NEW -> CursorTypes.CROSSHAIR;
        case RESIZE -> (this.left && this.top) || (this.right && this.bottom) ? DiagonalCursors.NWSE
            : (this.right && this.top) || (this.left && this.bottom) ? DiagonalCursors.NESW
            : this.left || this.right ? CursorTypes.RESIZE_EW
            : CursorTypes.RESIZE_NS;
        case NONE -> null;
      };
    }
  }

  private enum Drag {
    NONE,
    MOVE,
    RESIZE,
    NEW
  }

  private final int sourceWidth;
  private final int sourceHeight;
  private final int blockWidth;
  private final int blockHeight;
  private int x;
  private int y;
  private int width;
  private int height;
  private boolean keepShape;

  private IntField xField;
  private IntField yField;
  private IntField widthField;
  private IntField heightField;

  private IntRect imageBounds;
  private Drag drag = Drag.NONE;
  // Resizing: which edges move. New box: the corner it grows from.
  private boolean dragLeft;
  private boolean dragRight;
  private boolean dragTop;
  private boolean dragBottom;
  private double pressX;
  private double pressY;
  private int startX;
  private int startY;
  private int startWidth;
  private int startHeight;

  public CropScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      State state,
      int editIndex,
      @Nullable EditOperation.Crop existing) {
    super(Component.translatable(KEY + "crop"), parent, minecraft, state, editIndex);
    this.sourceWidth = this.source.width();
    this.sourceHeight = this.source.height();
    this.blockWidth = state.blockWidth.get();
    this.blockHeight = state.blockHeight.get();
    if (existing != null) {
      this.x = existing.x();
      this.y = existing.y();
      this.width = existing.width();
      this.height = existing.height();
      this.keepShape = PackValidator.aspectMatches(this.width, this.height, this.blockWidth, this.blockHeight);
    } else {
      this.keepShape = true;
      this.fitShape();
    }
    this.clampToImage();
  }

  /** The largest box with the painting's shape, centred. */
  private static EditOperation.Crop largestAtShape(int width, int height, int blockWidth, int blockHeight) {
    double ratio = (double) blockWidth / blockHeight;
    int w = width;
    int h = (int) Math.round(w / ratio);
    if (h > height) {
      h = height;
      w = (int) Math.round(h * ratio);
    }
    w = Math.clamp(w, 1, width);
    h = Math.clamp(h, 1, height);
    return new EditOperation.Crop((width - w) / 2, (height - h) / 2, w, h);
  }

  @Override
  protected void buildControls() {
    this.showImages(List.of(this.source));
    Component left = Component.translatable(KEY + "crop.left");
    Component top = Component.translatable(KEY + "crop.top");
    Component widthLabel = Component.translatable("custompaintings.editor.painting.width");
    Component heightLabel = Component.translatable("custompaintings.editor.painting.height");
    int labelWidth = this.labelWidth(left, top, widthLabel, heightLabel);

    this.xField = this.addIntRow(labelWidth, left, 0, this.sourceWidth - 1, this.x, (value) -> {
      this.x = value;
      this.clampToImage();
      this.changed();
    });
    this.yField = this.addIntRow(labelWidth, top, 0, this.sourceHeight - 1, this.y, (value) -> {
      this.y = value;
      this.clampToImage();
      this.changed();
    });
    this.widthField = this.addIntRow(labelWidth, widthLabel, 1, this.sourceWidth, this.width, (value) -> {
      this.width = value;
      if (this.keepShape) {
        this.height = this.heightFor(value);
      }
      this.clampToImage();
      this.changed();
    });
    this.heightField = this.addIntRow(labelWidth, heightLabel, 1, this.sourceHeight, this.height, (value) -> {
      this.height = value;
      if (this.keepShape) {
        this.width = this.widthFor(value);
      }
      this.clampToImage();
      this.changed();
    });

    Checkbox keep = Checkbox.builder(Component.translatable(KEY + "crop.keepShape"), this.font)
        .selected(this.keepShape)
        .onValueChange((checkbox, value) -> {
          this.keepShape = value;
          if (value) {
            this.height = this.heightFor(this.width);
            this.clampToImage();
            this.changed();
          }
        })
        .build();
    this.panel.add(Button.DEFAULT_HEIGHT, keep);
    this.panel.add(Button.DEFAULT_HEIGHT, Button.builder(Component.translatable(KEY + "crop.fit"), (button) -> {
      this.fitShape();
      this.changed();
    }).build());
  }

  @Override
  protected Component hint() {
    return Component.translatable(KEY + "crop.hint");
  }

  @Override
  protected EditOperation operation() {
    return new EditOperation.Crop(this.x, this.y, this.width, this.height);
  }

  @Override
  protected boolean changesImage() {
    return this.width < this.sourceWidth || this.height < this.sourceHeight;
  }

  private void fitShape() {
    EditOperation.Crop crop = largestAtShape(this.sourceWidth, this.sourceHeight, this.blockWidth, this.blockHeight);
    this.x = crop.x();
    this.y = crop.y();
    this.width = crop.width();
    this.height = crop.height();
  }

  private int heightFor(int width) {
    return Math.max(1, (int) Math.round((double) width * this.blockHeight / this.blockWidth));
  }

  private int widthFor(int height) {
    return Math.max(1, (int) Math.round((double) height * this.blockWidth / this.blockHeight));
  }

  /** Shrinks the box to the image, keeping its shape when locked, then moves it inside. */
  private void clampToImage() {
    if (this.width > this.sourceWidth) {
      this.width = this.sourceWidth;
      if (this.keepShape) {
        this.height = this.heightFor(this.width);
      }
    }
    if (this.height > this.sourceHeight) {
      this.height = this.sourceHeight;
      if (this.keepShape) {
        this.width = this.widthFor(this.height);
      }
    }
    this.width = Math.clamp(this.width, 1, this.sourceWidth);
    this.height = Math.clamp(this.height, 1, this.sourceHeight);
    this.x = Math.clamp(this.x, 0, this.sourceWidth - this.width);
    this.y = Math.clamp(this.y, 0, this.sourceHeight - this.height);
  }

  private record Settings(int x, int y, int width, int height, boolean keepShape) {
  }

  @Override
  protected Object settings() {
    return new Settings(this.x, this.y, this.width, this.height, this.keepShape);
  }

  @Override
  protected void restoreSettings(Object settings) {
    Settings saved = (Settings) settings;
    this.x = saved.x();
    this.y = saved.y();
    this.width = saved.width();
    this.height = saved.height();
    this.keepShape = saved.keepShape();
  }

  private void changed() {
    if (this.isSimulating()) {
      return;
    }
    if (this.xField != null) {
      this.xField.setInt(this.x);
      this.yField.setInt(this.y);
      this.widthField.setInt(this.width);
      this.heightField.setInt(this.height);
    }
    this.settingsChanged();
  }

  @Override
  protected void drawPreview(GuiGraphicsExtractor context, IntRect bounds, int mouseX, int mouseY) {
    // Inset so the handles, which straddle the box's edge, stay clear of the caption.
    this.imageBounds = fit(this.aboveCaption(bounds).reduce(HANDLE), this.sourceWidth, this.sourceHeight);
    drawImage(context, this.source, this.imageBounds);

    IntRect box = this.boxOnScreen();
    IntRect image = this.imageBounds;
    context.fill(image.left(), image.top(), image.right(), box.top(), OUTSIDE_DIM);
    context.fill(image.left(), box.bottom(), image.right(), image.bottom(), OUTSIDE_DIM);
    context.fill(image.left(), box.top(), box.left(), box.bottom(), OUTSIDE_DIM);
    context.fill(box.right(), box.top(), image.right(), box.bottom(), OUTSIDE_DIM);
    GuiUtil.drawStrokedRectangle(context, box, CommonColors.WHITE);
    for (int hx : new int[]{box.left(), (box.left() + box.right()) / 2, box.right()}) {
      for (int hy : new int[]{box.top(), (box.top() + box.bottom()) / 2, box.bottom()}) {
        if (hx == (box.left() + box.right()) / 2 && hy == (box.top() + box.bottom()) / 2) {
          continue;
        }
        IntRect handle = IntRect.byDimensions(hx - HANDLE / 2, hy - HANDLE / 2, HANDLE, HANDLE);
        context.fill(handle.left(), handle.top(), handle.right(), handle.bottom(), CommonColors.WHITE);
        GuiUtil.drawStrokedRectangle(context, handle, CommonColors.BLACK, true);
      }
    }

    this.drawCaption(context, bounds, Component.translatable(KEY + "crop.caption", this.width, this.height,
        PackValidator.ratio(this.width, this.height), this.sourceWidth, this.sourceHeight));
  }

  private double scale() {
    return this.imageBounds.getWidth() / (double) this.sourceWidth;
  }

  private IntRect boxOnScreen() {
    double scale = this.scale();
    return IntRect.byBounds(
        this.imageBounds.left() + (int) Math.round(this.x * scale),
        this.imageBounds.top() + (int) Math.round(this.y * scale),
        this.imageBounds.left() + (int) Math.round((this.x + this.width) * scale),
        this.imageBounds.top() + (int) Math.round((this.y + this.height) * scale));
  }

  @Override
  protected void onPreviewPress(double mouseX, double mouseY) {
    if (this.imageBounds == null) {
      return;
    }
    IntRect box = this.boxOnScreen();
    this.pressX = mouseX;
    this.pressY = mouseY;
    this.startX = this.x;
    this.startY = this.y;
    this.startWidth = this.width;
    this.startHeight = this.height;

    Hit hit = this.hit(mouseX, mouseY);
    this.drag = hit.drag();
    this.dragLeft = hit.left();
    this.dragRight = hit.right();
    this.dragTop = hit.top();
    this.dragBottom = hit.bottom();
    if (this.drag == Drag.NEW) {
      this.startX = this.toSourceX(mouseX);
      this.startY = this.toSourceY(mouseY);
    }
  }

  private Hit hit(double mouseX, double mouseY) {
    IntRect box = this.boxOnScreen();
    boolean withinX = mouseX >= box.left() - GRAB && mouseX <= box.right() + GRAB;
    boolean withinY = mouseY >= box.top() - GRAB && mouseY <= box.bottom() + GRAB;
    boolean left = withinY && Math.abs(mouseX - box.left()) <= GRAB;
    boolean right = withinY && !left && Math.abs(mouseX - box.right()) <= GRAB;
    boolean top = withinX && Math.abs(mouseY - box.top()) <= GRAB;
    boolean bottom = withinX && !top && Math.abs(mouseY - box.bottom()) <= GRAB;
    if (left || right || top || bottom) {
      return new Hit(Drag.RESIZE, left, right, top, bottom);
    }
    if (mouseX > box.left() && mouseX < box.right() && mouseY > box.top() && mouseY < box.bottom()) {
      return new Hit(Drag.MOVE, false, false, false, false);
    }
    return new Hit(contains(this.imageBounds, mouseX, mouseY) ? Drag.NEW : Drag.NONE, false, false, false, false);
  }

  @Override
  protected @Nullable CursorType previewCursor(double mouseX, double mouseY, boolean dragging) {
    if (this.imageBounds == null) {
      return null;
    }
    return dragging
        ? new Hit(this.drag, this.dragLeft, this.dragRight, this.dragTop, this.dragBottom).cursor()
        : this.hit(mouseX, mouseY).cursor();
  }

  @Override
  protected void onPreviewDrag(double mouseX, double mouseY) {
    switch (this.drag) {
      case MOVE -> {
        double scale = this.scale();
        this.x = this.startX + (int) Math.round((mouseX - this.pressX) / scale);
        this.y = this.startY + (int) Math.round((mouseY - this.pressY) / scale);
        this.clampToImage();
      }
      case RESIZE -> this.resize(mouseX, mouseY);
      case NEW -> {
        int mx = this.toSourceX(mouseX);
        int my = this.toSourceY(mouseY);
        if (mx == this.startX || my == this.startY) {
          return;
        }
        this.spanFrom(this.startX, this.startY, mx, my);
      }
      default -> {
        return;
      }
    }
    this.changed();
  }

  @Override
  protected void onPreviewRelease() {
    this.drag = Drag.NONE;
  }

  private void resize(double mouseX, double mouseY) {
    int mx = this.toSourceX(mouseX);
    int my = this.toSourceY(mouseY);
    int left = this.startX;
    int top = this.startY;
    int right = this.startX + this.startWidth;
    int bottom = this.startY + this.startHeight;
    boolean horizontal = this.dragLeft || this.dragRight;
    boolean vertical = this.dragTop || this.dragBottom;

    if (!this.keepShape) {
      if (this.dragLeft) {
        left = Math.min(mx, right - 1);
      } else if (this.dragRight) {
        right = Math.max(mx, left + 1);
      }
      if (this.dragTop) {
        top = Math.min(my, bottom - 1);
      } else if (this.dragBottom) {
        bottom = Math.max(my, top + 1);
      }
      this.x = left;
      this.y = top;
      this.width = right - left;
      this.height = bottom - top;
      this.clampToImage();
      return;
    }

    // With the shape locked, the box grows from the corner or edge opposite the one dragged.
    int anchorX = this.dragLeft ? right : left;
    int anchorY = this.dragTop ? bottom : top;
    int freeX = horizontal ? mx : (this.dragLeft ? left : right);
    int freeY = vertical ? my : (this.dragTop ? top : bottom);
    if (!horizontal) {
      int w = this.widthFor(Math.abs(freeY - anchorY));
      anchorX = (left + right) / 2 - w / 2;
      freeX = anchorX + w;
    } else if (!vertical) {
      int h = this.heightFor(Math.abs(freeX - anchorX));
      anchorY = (top + bottom) / 2 - h / 2;
      freeY = anchorY + h;
    }
    this.spanFrom(anchorX, anchorY, freeX, freeY);
  }

  /** The box from a fixed corner towards another point, keeping the shape when locked. */
  private void spanFrom(int anchorX, int anchorY, int toX, int toY) {
    int w = Math.max(1, Math.abs(toX - anchorX));
    int h = Math.max(1, Math.abs(toY - anchorY));
    boolean towardsRight = toX >= anchorX;
    boolean towardsBottom = toY >= anchorY;
    int roomX = towardsRight ? this.sourceWidth - anchorX : anchorX;
    int roomY = towardsBottom ? this.sourceHeight - anchorY : anchorY;
    if (this.keepShape) {
      w = Math.max(w, this.widthFor(h));
      h = this.heightFor(w);
      if (w > roomX) {
        w = roomX;
        h = this.heightFor(w);
      }
      if (h > roomY) {
        h = roomY;
        w = this.widthFor(h);
      }
    } else {
      w = Math.min(w, roomX);
      h = Math.min(h, roomY);
    }
    this.width = Math.max(1, w);
    this.height = Math.max(1, h);
    this.x = towardsRight ? anchorX : anchorX - this.width;
    this.y = towardsBottom ? anchorY : anchorY - this.height;
    this.clampToImage();
  }

  private int toSourceX(double mouseX) {
    return Math.clamp(Math.round((mouseX - this.imageBounds.left()) / this.scale()), 0, this.sourceWidth);
  }

  private int toSourceY(double mouseY) {
    return Math.clamp(Math.round((mouseY - this.imageBounds.top()) / this.scale()), 0, this.sourceHeight);
  }
}
