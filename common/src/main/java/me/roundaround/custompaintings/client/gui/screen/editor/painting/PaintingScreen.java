package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;

import me.roundaround.custompaintings.client.gui.screen.editor.EditorTextures;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorToasts;
import me.roundaround.custompaintings.client.gui.screen.editor.FileDialogs;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PaintingImporter;
import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.custompaintings.client.gui.widget.VersionStamp;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.layout.FillerWidget;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorScreen;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.Axis;
import me.roundaround.trove.client.gui.util.FloatRect;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.util.IntRect;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.drawable.DrawableWidget;
import me.roundaround.trove.observable.Observable;
import me.roundaround.trove.observable.Subject;
import me.roundaround.trove.observable.Subscription;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.util.Util;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.components.tabs.MenuTabBar;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.CommonColors;

public class PaintingScreen extends EditorScreen {
  public static final int TAB_DETAILS = 0;
  public static final int TAB_IMAGE = 1;
  public static final int TAB_FRAME = 2;

  private static final int PANEL_MIN_WIDTH = 140;
  private static final Identifier IMAGE_TEXTURE = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "image_editor");
  private static final Identifier SHADOW_TEXTURE = Identifier.fromNamespaceAndPath(Constants.MOD_ID, "shadow_8px");
  private static final Component SHOW_BACKGROUND_TEXT = Component.translatable(
      "custompaintings.editor.painting.showBackground");
  private static final Component HIDE_BACKGROUND_TEXT = Component.translatable(
      "custompaintings.editor.painting.hideBackground");
  private static final int GRID_COLOR = 0x80FFFFFF;

  private final ThreeSectionLayoutWidget layout = new ThreeSectionLayoutWidget(this);
  private final TabManager tabManager = new TabManager(
      (element) -> this.addRenderableWidget(element),
      (child) -> this.removeWidget(child));
  private final Consumer<PackData.Painting> saveCallback;
  private final State state;
  private TextureResources texture;
  private final Subject<IntRect> imageRegionBounds = Subject.of(null);
  private final Subject<Boolean> showBackground = Subject.of(true);
  private final EditorTextures.Holder originalTexture = new EditorTextures.Holder();
  private boolean showGrid;
  private boolean comparing;
  private final ArrayList<Subscription> subscriptions = new ArrayList<>();
  private final ArrayList<PaintingTab> tabs = new ArrayList<>();
  private int selectedTab;
  private boolean closed;

  private MenuTabBar tabNavigation;
  private FillerWidget tabRegion;
  private IntRect frameBounds;
  private float pixelsPerBlock;
  private FloatRect imageBounds;
  private Background background = Background.DARK_OAK;

  public PaintingScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft client,
      List<PackData.Painting> paintings,
      int paintingIndex,
      int selectedTab,
      int targetScale,
      Consumer<PackData.Painting> saveCallback) {
    super(Component.translatable("custompaintings.editor.painting.title"), parent, client);
    this.saveCallback = saveCallback;
    this.selectedTab = selectedTab;

    PackData.Painting painting = paintings.get(paintingIndex);
    HashSet<String> otherIds = new HashSet<>();
    for (int i = 0; i < paintings.size(); i++) {
      if (i != paintingIndex) {
        otherIds.add(paintings.get(i).id());
      }
    }
    this.state = new State(painting, otherIds, targetScale, (id) -> VanillaPaintings.texture(client, id));
    this.uploadImage(painting.image());
  }

  @Override
  public void init() {
    this.closeSubscriptions();

    this.tabs.add(new DetailsTab(this.minecraft, this.state));
    this.tabs.add(new ImageTab(this.minecraft, this.state, this));
    this.tabs.add(new FrameTab(this.minecraft, this.state));
    MenuTabBar.Builder tabBar = MenuTabBar.builder(this.tabManager, this.width);
    this.tabs.forEach((tab) -> tabBar.addTab(tab.getTabTitle(), tab));
    this.tabNavigation = tabBar.build();
    this.addRenderableWidget(this.tabNavigation);

    this.layout.getBody()
        .flowAxis(Axis.HORIZONTAL)
        .spacing(GuiUtil.PADDING)
        .padding(GuiUtil.PADDING);

    this.tabRegion = this.layout.addBody(FillerWidget.empty(), (parent, self) -> {
      self.setDimensions(this.getPanelWidth(parent), parent.getInnerHeight());
    });

    LinearLayoutWidget imageRegion = this.layout.addBody(
        LinearLayoutWidget.vertical()
            .spacing(GuiUtil.PADDING)
            .defaultOffAxisContentAlignCenter(),
        (parent, self) -> {
          self.setDimensions(parent.getUnusedSpace(self), parent.getInnerHeight());
        });

    imageRegion.add(new ImagePreviewWidget(), (parent, self) -> {
      self.setSize(parent.getInnerWidth(), parent.getUnusedSpace(self));
      this.imageRegionBounds.set(IntRect.fromWidget(self));
    });

    LinearLayoutWidget buttonRow = LinearLayoutWidget.horizontal()
        .spacing(GuiUtil.PADDING);

    IconButtonWidget showBackgroundButton = buttonRow.add(
        IconButtonWidget.builder(BuiltinIcon.SHOW_18, Constants.MOD_ID)
            .vanillaSize()
            .messageAndTooltip(HIDE_BACKGROUND_TEXT)
            .onPress((button) -> {
              this.showBackground.update((showBackground) -> !showBackground);
            })
            .build());
    IconButtonWidget changeBackgroundButton = buttonRow.add(
        IconButtonWidget.builder(BuiltinIcon.BRUSH_18, Constants.MOD_ID)
            .vanillaSize()
            .messageAndTooltip(Component.translatable("custompaintings.editor.painting.changeBackground"))
            .onPress((button) -> {
              this.background = this.background.next();
            })
            .build());

    this.subscriptions.add(this.showBackground.subscribe((showBackground) -> {
      showBackgroundButton.setTexture(showBackground ? BuiltinIcon.HIDE_18 : BuiltinIcon.SHOW_18, Constants.MOD_ID);
      Component message = showBackground ? HIDE_BACKGROUND_TEXT : SHOW_BACKGROUND_TEXT;
      showBackgroundButton.setMessage(message);
      showBackgroundButton.setTooltip(Tooltip.create(message));

      changeBackgroundButton.active = showBackground;
    }));

    Component gridLabel = Component.translatable("custompaintings.editor.painting.grid");
    Component gridTooltip = Component.translatable("custompaintings.editor.painting.grid.hint");
    int gridWidth = this.font.width(CommonComponents.optionNameValue(gridLabel, CommonComponents.OPTION_OFF))
        + 2 * GuiUtil.PADDING + 4;
    buttonRow.add(CycleButton.onOffBuilder(this.showGrid)
        .withTooltip((value) -> Tooltip.create(gridTooltip))
        .create(0, 0, gridWidth, Button.DEFAULT_HEIGHT, gridLabel, (button, value) -> this.showGrid = value));
    CompareButton compare = buttonRow.add(new CompareButton(this.font));
    this.subscriptions.add(Observable.subscribeAll(this.state.operations, this.state.frame,
        (operations, frame) -> compare.active = !operations.isEmpty() || frame != null));
    this.subscriptions.add(this.state.original.subscribe((original) ->
        this.originalTexture.hold(original == null ? List.of() : List.of(original))));

    imageRegion.add(buttonRow);

    this.layout.addFooter(Button.builder(
        CommonComponents.GUI_DONE,
        (b) -> {
          this.saveCallback.accept(this.state.getPainting());
          this.onClose();
        })
        .build());
    this.layout.addFooter(Button.builder(
        CommonComponents.GUI_CANCEL,
        (b) -> this.onClose())
        .build());

    VersionStamp.create(this.font, this.layout);

    this.layout.visitWidgets((child) -> {
      child.setTabOrderGroup(1);
      this.addRenderableWidget(child);
    });
    this.tabNavigation.selectTab(Math.clamp(this.selectedTab, 0, this.tabs.size() - 1), false);
    this.repositionElements();

    this.subscriptions.add(this.state.image.subscribe((image) -> {
      this.uploadImage(image);
      this.repositionElements();
    }));

    this.subscriptions.add(Observable.subscribeAll(
        this.imageRegionBounds,
        this.state.blockWidth,
        this.state.blockHeight,
        this.showBackground,
        (region, width, height, showBackground) -> {
          if (region == null) {
            return;
          }

          int regionWidth = region.getWidth();
          int regionHeight = region.getHeight();
          int blockWidth = width + (showBackground ? 2 : 0);
          int blockHeight = height + (showBackground ? 2 : 0);

          float scale = Math.min(
              (float) regionWidth / blockWidth,
              (float) regionHeight / blockHeight);
          int scaledWidth = Math.round(scale * blockWidth);
          int scaledHeight = Math.round(scale * blockHeight);

          this.pixelsPerBlock = (float) scaledWidth / blockWidth;
          this.frameBounds = IntRect.byDimensions(
              region.left() + (regionWidth - scaledWidth) / 2,
              region.top() + (regionHeight - scaledHeight) / 2,
              scaledWidth,
              scaledHeight);
          this.imageBounds = this.frameBounds
              .toFloatRect()
              .reduce(showBackground ? this.pixelsPerBlock : 0);

          this.layout.arrangeElements();
        }));
  }

  private void closeSubscriptions() {
    this.tabs.forEach(PaintingTab::clearSubscriptions);
    this.tabs.clear();
    this.subscriptions.forEach(Subscription::close);
    this.subscriptions.clear();
  }

  @Override
  protected void repositionElements() {
    if (this.tabNavigation == null) {
      return;
    }

    this.tabNavigation.arrangeElements(this.width);

    int headerFooterHeight = this.tabNavigation.getRectangle().bottom();
    this.layout.setHeaderHeight(headerFooterHeight);

    this.layout.arrangeElements();

    ScreenRectangle tabArea = new ScreenRectangle(
        this.tabRegion.getX(),
        this.tabRegion.getY(),
        this.tabRegion.getWidth(),
        this.tabRegion.getHeight());
    this.tabManager.setTabArea(tabArea);
  }

  @Override
  public void onClose() {
    this.closed = true;
    this.state.close();
    super.onClose();
  }

  @Override
  public void removed() {
    // A tool's screen returns to this one, and a screen shown again doesn't run init() again.
    if (!this.closed) {
      return;
    }
    this.closeSubscriptions();
    this.originalTexture.close();
    this.minecraft.getTextureManager().release(IMAGE_TEXTURE);
    this.texture.close();
  }

  private void uploadImage(Image image) {
    try (NativeImage pixels = getNativeImage(image)) {
      if (this.texture != null
          && this.texture.texture().getWidth(0) == pixels.getWidth()
          && this.texture.texture().getHeight(0) == pixels.getHeight()) {
        pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), this.texture.texture());
        return;
      }
      // A GPU texture's size is fixed, so a resized image needs a new one.
      TextureResources old = this.texture;
      this.texture = TextureResources.from2dImage(() -> "Image Editor", pixels);
      this.minecraft.getTextureManager().registerProvider(IMAGE_TEXTURE, new ExternalTextureProvider(this.texture));
      if (old != null) {
        old.close();
      }
    }
  }

  public State getState() {
    return this.state;
  }

  @Override
  public boolean keyPressed(KeyEvent event) {
    if (!(this.getFocused() instanceof EditBox) && event.hasControlDownWithQuirk()) {
      // The layout's key, as vanilla's own shortcuts read it: lower-case letters.
      int key = event.shortcutKey();
      if (key == 'z' && !event.hasShiftDown()) {
        this.state.undo();
        return true;
      }
      if (key == 'y' || (key == 'z' && event.hasShiftDown())) {
        this.state.redo();
        return true;
      }
    }
    return super.keyPressed(event);
  }

  @Override
  public void onFilesDrop(List<Path> paths) {
    paths.stream().filter(PaintingImporter::isImage).findFirst().ifPresent(this::replaceImage);
  }

  void browseReplacement() {
    FileDialogs.openImage(this::replaceImage);
  }

  /** Starts over from another image file, read on a worker thread; Undo brings back the old image. */
  void replaceImage(Path file) {
    int targetScale = this.state.targetScale;
    CompletableFuture.supplyAsync(() -> PaintingImporter.read(List.of(file), Set.of(), targetScale).getFirst(),
            Util.backgroundExecutor())
        .thenAcceptAsync((candidate) -> {
          if (this.minecraft.gui.screen() != this) {
            return;
          }
          if (!candidate.importable()) {
            EditorToasts.replaceFailed(this.minecraft, candidate.fileName(), candidate.problem());
            return;
          }
          this.state.replaceImage(candidate.image(), candidate.png());
        }, this.minecraft);
  }

  /** Opens an edit's tool to change it. */
  void openTool(int index, EditOperation operation) {
    this.navigateTo(this.toolScreen(operation.getClass(), index, operation));
  }

  /** Opens a tool for a new edit. */
  void openNewTool(Class<? extends EditOperation> kind) {
    if (this.state.hasImage()) {
      this.navigateTo(this.toolScreen(kind, -1, null));
    }
  }

  private ToolScreen toolScreen(Class<?> kind, int index, @Nullable EditOperation existing) {
    ScreenParent parent = new ScreenParent(this);
    if (kind == EditOperation.Scale.class) {
      return new ScaleScreen(parent, this.minecraft, this.state, index, (EditOperation.Scale) existing);
    }
    return new CropScreen(parent, this.minecraft, this.state, index, (EditOperation.Crop) existing);
  }

  private int getPanelWidth(LinearLayoutWidget layout) {
    return Math.max(PANEL_MIN_WIDTH, Math.round(layout.getInnerWidth() * 0.4f));
  }

  private static NativeImage getNativeImage(Image image) {
    if (image == null || image.isEmpty()) {
      // NativeImage rejects 0x0, which is what Image.empty() converts to; a single transparent pixel
      // stands in for a painting with no image.
      return new NativeImage(1, 1, true);
    }
    return image.toNativeImage();
  }

  private class ImagePreviewWidget extends DrawableWidget {
    private ImagePreviewWidget() {
      super(0, 0, 0, 0);
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor context) {
      if (PaintingScreen.this.imageBounds == null) {
        return;
      }

      IntRect imageBounds = PaintingScreen.this.imageBounds.round();

      if (!PaintingScreen.this.showBackground.get()) {
        GuiUtil.drawStrokedRectangle(context, imageBounds, CommonColors.BLACK, true);
        drawImage(context, imageBounds);
        return;
      }

      GuiUtil.drawStrokedRectangle(context, PaintingScreen.this.frameBounds, CommonColors.BLACK, true);

      float pixelsPerBlock = PaintingScreen.this.pixelsPerBlock;
      for (int x = 0; x < PaintingScreen.this.state.blockWidth.get() + 2; x++) {
        for (int y = 0; y < PaintingScreen.this.state.blockHeight.get() + 2; y++) {
          float posX = PaintingScreen.this.frameBounds.left() + (x * pixelsPerBlock);
          float posY = PaintingScreen.this.frameBounds.top() + (y * pixelsPerBlock);
          GuiUtil.drawTexturedQuad(
              context,
              PaintingScreen.this.background.get(),
              Math.round(posX),
              Math.round(posX + pixelsPerBlock),
              Math.round(posY),
              Math.round(posY + pixelsPerBlock));
        }
      }

      float shadow1Size = 2f * pixelsPerBlock / 16; // 2 "block pixels"
      GuiUtil.drawSpriteNineSliced(
          context,
          GuiPipeline.TEXTURED,
          SHADOW_TEXTURE,
          Math.round(PaintingScreen.this.imageBounds.left() - shadow1Size),
          Math.round(PaintingScreen.this.imageBounds.top() - shadow1Size),
          Math.round(PaintingScreen.this.imageBounds.getWidth() + shadow1Size * 2),
          Math.round(PaintingScreen.this.imageBounds.getHeight() + shadow1Size * 2),
          32,
          32,
          GuiUtil.genColorInt(1f, 1f, 1f, 0.15f),
          8);

      float shadow2Size = 1.25f * pixelsPerBlock / 16; // 1.25 "block pixels"
      GuiUtil.drawSpriteNineSliced(
          context,
          GuiPipeline.TEXTURED,
          SHADOW_TEXTURE,
          Math.round(PaintingScreen.this.imageBounds.left() - shadow2Size),
          Math.round(PaintingScreen.this.imageBounds.top() - shadow2Size),
          Math.round(PaintingScreen.this.imageBounds.getWidth() + shadow2Size * 2),
          Math.round(PaintingScreen.this.imageBounds.getHeight() + shadow2Size * 2),
          32,
          32,
          GuiUtil.genColorInt(1f, 1f, 1f, 0.15f),
          8);

      drawImage(context, imageBounds);
    }

    private void drawImage(GuiGraphicsExtractor context, IntRect imageBounds) {
      Image original = PaintingScreen.this.state.original.get();
      boolean compare = PaintingScreen.this.comparing && original != null;
      GuiUtil.drawTexturedQuad(
          context,
          compare ? EditorTextures.textureId(original) : IMAGE_TEXTURE,
          imageBounds.left(),
          imageBounds.right(),
          imageBounds.top(),
          imageBounds.bottom());

      if (PaintingScreen.this.showGrid) {
        int blockWidth = PaintingScreen.this.state.blockWidth.get();
        int blockHeight = PaintingScreen.this.state.blockHeight.get();
        for (int x = 1; x < blockWidth; x++) {
          int lineX = imageBounds.left() + Math.round(x * imageBounds.getWidth() / (float) blockWidth);
          context.fill(lineX, imageBounds.top(), lineX + 1, imageBounds.bottom(), GRID_COLOR);
        }
        for (int y = 1; y < blockHeight; y++) {
          int lineY = imageBounds.top() + Math.round(y * imageBounds.getHeight() / (float) blockHeight);
          context.fill(imageBounds.left(), lineY, imageBounds.right(), lineY + 1, GRID_COLOR);
        }
      }
    }
  }

  /** Shows the image without its edits while held down. */
  private class CompareButton extends AbstractButton {
    CompareButton(Font font) {
      super(0, 0, font.width(Component.translatable("custompaintings.editor.painting.compare")) + 2 * GuiUtil.PADDING
          + 4, Button.DEFAULT_HEIGHT, Component.translatable("custompaintings.editor.painting.compare"));
      this.setTooltip(Tooltip.create(Component.translatable("custompaintings.editor.painting.compare.hint")));
    }

    @Override
    public void onClick(MouseButtonEvent click, boolean doubled) {
      PaintingScreen.this.comparing = true;
    }

    @Override
    public void onRelease(MouseButtonEvent click) {
      PaintingScreen.this.comparing = false;
    }

    @Override
    public void onPress(InputWithModifiers input) {
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor context) {
      this.extractDefaultSprite(context);
      this.extractDefaultLabel(context.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput builder) {
      this.defaultButtonNarrationText(builder);
    }
  }

  private enum Background {
    DARK_OAK(Identifier.withDefaultNamespace("textures/block/dark_oak_planks.png")),
    DEEPSLATE(Identifier.withDefaultNamespace("textures/block/deepslate_bricks.png")),
    QUARTZ(Identifier.withDefaultNamespace("textures/block/quartz_block_side.png"));

    private Identifier id;

    Background(Identifier id) {
      this.id = id;
    }

    public Identifier get() {
      return this.id;
    }

    public Background next() {
      return values()[(this.ordinal() + 1) % values().length];
    }
  }
}
