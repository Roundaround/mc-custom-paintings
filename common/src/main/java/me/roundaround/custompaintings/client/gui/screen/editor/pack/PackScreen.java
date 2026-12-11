package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.platform.InputConstants;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.gui.screen.PacksLoadedListener;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorFiles;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorToasts;
import me.roundaround.custompaintings.client.gui.screen.editor.FileDialogs;
import me.roundaround.custompaintings.client.gui.screen.editor.ImportReviewScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.InstallScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.MigrationWriter;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackLocation;
import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator;
import me.roundaround.custompaintings.client.gui.screen.editor.PaintingImporter;
import me.roundaround.custompaintings.client.gui.screen.editor.SaveAsScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.SaveList;
import me.roundaround.custompaintings.client.gui.screen.editor.UnsavedChangesScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.ValidationScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.PaintingScreen;
import me.roundaround.custompaintings.client.gui.widget.TextButton;
import me.roundaround.custompaintings.client.gui.widget.VersionStamp;
import me.roundaround.custompaintings.client.network.ClientNetworking;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.resource.library.PackInstaller;
import me.roundaround.custompaintings.resource.library.PackLibrary;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorScreen;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.Axis;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.observable.Observable;
import me.roundaround.trove.observable.Subscription;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.components.tabs.TabManager;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorConfirmScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Util;

public class PackScreen extends EditorScreen implements PacksLoadedListener {
  public static final int TAB_PACK = 0;
  public static final int TAB_PAINTINGS = 1;
  public static final int TAB_MIGRATIONS = 2;

  private static final Identifier TAB_HEADER_BACKGROUND_TEXTURE = Identifier
      .withDefaultNamespace("textures/gui/tab_header_background.png");
  private static final int STATUS_HEIGHT = IconButtonWidget.SIZE_M;

  private record OlderCopies(PackLibrary.LibraryPack pack, List<String> worlds) {
  }

  private static final int ERROR_COLOR = 0xFFFF7B7B;
  private static final int WARNING_COLOR = 0xFFFFD65A;
  private static final int BANNER_FILL = 0x26FFD65A;
  private static final int BANNER_PADDING = 6;

  private final ThreeSectionLayoutWidget layout = new ThreeSectionLayoutWidget(this);
  private final TabManager tabManager = new TabManager(
      this::addRenderableWidget,
      this::removeWidget);

  // Child screens return to this same instance, and a screen runs init() only once, so whatever
  // init() subscribes lives until the editor closes.
  private final ArrayList<PackTab> tabs = new ArrayList<>();
  private final ArrayList<Subscription> subscriptions = new ArrayList<>();
  private final State state;

  private TabNavigationBar tabNavigation;
  private final int initialTab;
  private boolean saving = false;
  private boolean offerReload = false;
  private @Nullable OlderCopies offerInstall;
  private int olderCopyChecks = 0;
  private boolean closed = false;
  private Button saveButton;
  private Button saveAsButton;
  private Button closeButton;
  private IconButtonWidget afterSaveButton;
  private LabelWidget fileLabel;
  private TextButton issuesLabel;
  private @Nullable Path saveFolder;
  private boolean bannerDismissed = false;
  private final ArrayList<AbstractWidget> bannerWidgets = new ArrayList<>();
  private @Nullable LinearLayoutWidget banner;
  private @Nullable LabelWidget bannerLabel;

  public PackScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft client,
      @NotNull PackData pack,
      @Nullable PackLocation location) {
    this(parent, client, new State(pack, location),
        location == null || pack.paintings().isEmpty() ? TAB_PACK : TAB_PAINTINGS);
  }

  public PackScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft client,
      @NotNull State state,
      int selectedTab) {
    super(Component.translatable("custompaintings.editor.editor.title"), parent, client);
    this.state = state;
    this.initialTab = selectedTab;
  }

  /** Where Save As starts for a pack imported from a legacy one, which has nowhere of its own yet. */
  public PackScreen saveIn(@Nullable Path folder) {
    this.saveFolder = folder;
    return this;
  }

  @Override
  protected void init() {
    this.closeSubscriptions();

    this.tabs.add(new MetadataTab(this.minecraft, this.state, this));
    this.tabs.add(new PaintingsTab(this.minecraft, this.state, this));
    this.tabs.add(new MigrationsTab(this.minecraft, this.state, this));
    this.tabNavigation = TabNavigationBar.builder(this.tabManager, this.width)
        .addTabs(this.tabs.toArray(PackTab[]::new))
        .build();
    this.addRenderableWidget(this.tabNavigation);

    this.layout.setFooterHeight(GuiUtil.DEFAULT_HEADER_FOOTER_HEIGHT + STATUS_HEIGHT);
    this.layout.getFooter().flowAxis(Axis.VERTICAL).spacing(GuiUtil.PADDING / 2);

    LinearLayoutWidget statusRow = this.layout.addFooter(
        LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
        (parent, self) -> self.setDimensions(parent.getWidth() - 4 * GuiUtil.PADDING, STATUS_HEIGHT));
    IconButtonWidget undoButton = statusRow.add(IconButtonWidget.builder(BuiltinIcon.UNDO_13, Constants.MOD_ID)
        .medium()
        .messageAndTooltip(Component.translatable("custompaintings.editor.undo"))
        .onPress((button) -> this.state.undo())
        .build());
    IconButtonWidget redoButton = statusRow.add(IconButtonWidget.builder(BuiltinIcon.REDO_13, Constants.MOD_ID)
        .medium()
        .messageAndTooltip(Component.translatable("custompaintings.editor.redo"))
        .onPress((button) -> this.state.redo())
        .build());
    this.subscriptions.add(this.state.canUndo.subscribe((canUndo) -> undoButton.active = canUndo));
    this.subscriptions.add(this.state.canRedo.subscribe((canRedo) -> redoButton.active = canRedo));
    this.fileLabel = statusRow.add(this.statusLabel(), (parent, self) -> {
      int icons = 3 * (IconButtonWidget.SIZE_M + parent.getSpacing()) + parent.getSpacing();
      self.setSize(Math.max(0, parent.getWidth() - icons - this.issuesWidth(parent)), STATUS_HEIGHT);
    });
    this.afterSaveButton = statusRow.add(IconButtonWidget.builder(BuiltinIcon.ROTATE_13, Constants.MOD_ID)
        .medium()
        .messageAndTooltip(Component.translatable("custompaintings.editor.reload"))
        .onPress((button) -> this.afterSave())
        .build());
    this.issuesLabel = statusRow.add(
        new TextButton(this.font, Component.empty(), WARNING_COLOR, (button) -> this.showProblems())
            .align(TextButton.Align.END),
        (parent, self) -> self.setSize(this.issuesWidth(parent), STATUS_HEIGHT));
    this.issuesLabel.setTooltip(Tooltip.create(Component.translatable("custompaintings.editor.status.showProblems")));

    LinearLayoutWidget buttonRow = this.layout.addFooter(LinearLayoutWidget.horizontal().spacing(2 * GuiUtil.PADDING));
    this.saveButton = buttonRow.add(Button.builder(
        Component.translatable("custompaintings.editor.save"),
        (button) -> this.save()).build());
    this.saveAsButton = buttonRow.add(Button.builder(
        Component.translatable("custompaintings.editor.saveAs"),
        (button) -> this.saveAs()).build());
    this.closeButton = buttonRow.add(Button.builder(
        Component.translatable("custompaintings.editor.close"),
        (button) -> this.onClose()).build());

    this.subscriptions.add(Observable.subscribeAll(this.state.dirty, this.state.location,
        (dirty, location) -> this.updateButtons()));
    this.subscriptions.add(this.state.validation.subscribe((result) -> {
      this.issuesLabel.setMessage(result.hasProblems() ? ValidationScreen.summary(result) : Component.empty());
      this.issuesLabel.setColor(result.hasErrors() ? ERROR_COLOR : WARNING_COLOR);
      this.issuesLabel.active = result.hasProblems();
      this.layout.arrangeElements();
    }));

    VersionStamp.create(this.font, this.layout);

    this.layout.visitWidgets((child) -> {
      child.setTabOrderGroup(1);
      this.addRenderableWidget(child);
    });
    this.subscriptions.add(this.state.location.subscribe((location) -> this.updateBanner()));
    this.tabNavigation.selectTab(Math.clamp(this.initialTab, 0, this.tabs.size() - 1), false);
    this.updateButtons();
    this.repositionElements();
  }

  /** The issue count's own width, up to half the status line; the file name gets the rest. */
  private int issuesWidth(LinearLayoutWidget row) {
    // Layout hooks also run as each widget is added, before this label exists.
    return this.issuesLabel == null ? 0 : Math.min(this.issuesLabel.getTextWidth(), row.getWidth() / 2);
  }

  private LabelWidget statusLabel() {
    return LabelWidget.builder(this.font, Component.empty())
        .alignTextLeft()
        .alignTextCenterY()
        .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
        .hideBackground()
        .showShadow()
        .build();
  }

  private Component fileStatus() {
    boolean dirty = this.state.dirty.get();
    PackLocation location = this.state.location.get();
    if (this.saving) {
      return Component.translatable("custompaintings.editor.status.saving");
    }
    Component file = location == null
        ? Component.translatable("custompaintings.editor.status.new")
        : Component.literal(location.fileName());
    return dirty ? Component.translatable("custompaintings.editor.status.unsaved", file) : file;
  }

  private void updateButtons() {
    if (this.saveButton == null) {
      return;
    }
    this.saveButton.active = !this.saving && this.state.dirty.get();
    this.saveAsButton.active = !this.saving;
    this.closeButton.active = !this.saving;
    boolean install = this.offerInstall != null;
    this.afterSaveButton.visible = (install || this.offerReload) && !this.saving;
    this.afterSaveButton.setTexture(install ? BuiltinIcon.DOWN_13 : BuiltinIcon.ROTATE_13, Constants.MOD_ID);
    Component afterSave = Component.translatable(
        install ? "custompaintings.editor.installToWorlds" : "custompaintings.editor.reload");
    this.afterSaveButton.setMessage(afterSave);
    this.afterSaveButton.setTooltip(Tooltip.create(afterSave));
    this.fileLabel.setText(this.fileStatus());
    this.layout.arrangeElements();
  }

  @Override
  protected void repositionElements() {
    if (this.tabNavigation == null) {
      return;
    }

    this.tabNavigation.updateWidth(this.width);
    this.tabNavigation.arrangeElements();

    int headerFooterHeight = this.tabNavigation.getRectangle().bottom();
    this.layout.setHeaderHeight(headerFooterHeight);

    this.layout.arrangeElements();
    int top = headerFooterHeight;
    if (this.banner != null) {
      int width = this.width - 4 * GuiUtil.PADDING;
      int height = this.bannerHeight(width);
      this.banner.setPositionAndDimensions(2 * GuiUtil.PADDING, top + GuiUtil.PADDING, width, height);
      this.banner.arrangeElements();
      top += GuiUtil.PADDING + height;
    }
    ScreenRectangle tabArea = new ScreenRectangle(
        0,
        top,
        this.width,
        this.height - this.layout.getFooterHeight() - top);
    this.tabManager.setTabArea(tabArea);
  }

  @Override
  public void extractRenderState(GuiGraphicsExtractor context, int mouseX, int mouseY, float deltaTicks) {
    super.extractRenderState(context, mouseX, mouseY, deltaTicks);
    context.blit(
        RenderPipelines.GUI_TEXTURED,
        FOOTER_SEPARATOR,
        0,
        this.height - this.layout.getFooterHeight(),
        0.0f,
        0.0f,
        this.width,
        2,
        32,
        2);
  }

  @Override
  public void extractBackground(GuiGraphicsExtractor context, int mouseX, int mouseY, float a) {
    super.extractBackground(context, mouseX, mouseY, a);
    if (this.banner != null) {
      int x = this.banner.getX();
      int y = this.banner.getY();
      context.fill(x, y, x + this.banner.getWidth(), y + this.banner.getHeight(), BANNER_FILL);
      context.outline(x, y, this.banner.getWidth(), this.banner.getHeight(), WARNING_COLOR);
    }
  }

  @Override
  protected void extractMenuBackground(GuiGraphicsExtractor context) {
    context.blit(
        RenderPipelines.GUI_TEXTURED,
        TAB_HEADER_BACKGROUND_TEXTURE,
        0,
        0,
        0.0f,
        0.0f,
        this.width,
        this.layout.getHeaderHeight(),
        16,
        16);
    this.extractMenuBackground(context, 0, this.layout.getHeaderHeight(), this.width, this.height);
  }

  @Override
  public boolean keyPressed(KeyEvent event) {
    if (event.hasControlDown() && !this.saving
        && (event.key() == InputConstants.KEY_Z || event.key() == InputConstants.KEY_Y)) {
      if (event.key() == InputConstants.KEY_Y || event.hasShiftDown()) {
        this.state.redo();
      } else {
        this.state.undo();
      }
      return true;
    }
    if (this.handlePaintingsKey(event)) {
      return true;
    }
    if (event.hasControlDown() && event.key() == InputConstants.KEY_S && !this.saving) {
      if (event.hasShiftDown()) {
        this.saveAs();
      } else {
        this.save();
      }
      return true;
    }
    return super.keyPressed(event);
  }

  /** Ctrl+F searches; on the Paintings tab, Ctrl+A selects what's shown and Delete removes the selection. */
  private boolean handlePaintingsKey(KeyEvent event) {
    PaintingsTab tab = this.paintingsTab();
    if (tab == null || this.saving) {
      return false;
    }
    if (event.hasControlDown() && event.key() == InputConstants.KEY_F) {
      this.selectTab(TAB_PAINTINGS);
      this.setFocused(tab.getSearchBox());
      return true;
    }
    boolean onPaintings = this.tabManager.getCurrentTab() == tab;
    if (!onPaintings || this.isTyping()) {
      return false;
    }
    if (event.isSelectAll()) {
      tab.selectAllVisible();
      return true;
    }
    if (event.key() == InputConstants.KEY_DELETE && !this.state.selection.get().isEmpty()) {
      tab.confirmRemoveSelected();
      return true;
    }
    return false;
  }

  /** A text box anywhere down the focus path, such as one inside a list row, keeps its own keys. */
  private boolean isTyping() {
    GuiEventListener focused = this.getFocused();
    while (focused instanceof ContainerEventHandler container && !(focused instanceof EditBox)) {
      focused = container.getFocused();
    }
    return focused instanceof EditBox;
  }

  private @Nullable PaintingsTab paintingsTab() {
    return this.tabs.size() > TAB_PAINTINGS && this.tabs.get(TAB_PAINTINGS) instanceof PaintingsTab tab ? tab : null;
  }

  /** The status bar's count: switch to Paintings and show only paintings with errors or warnings. */
  private void showProblems() {
    PaintingsTab tab = this.paintingsTab();
    if (tab == null) {
      return;
    }
    this.selectTab(TAB_PAINTINGS);
    tab.setFilter(tab.getFilter().cleared().withHasProblems(true));
  }

  @Override
  public boolean shouldCloseOnEsc() {
    return !this.saving;
  }

  /** Close and Esc: through the unsaved-changes prompt when there is anything to lose. */
  @Override
  public void onClose() {
    if (this.saving) {
      return;
    }
    if (!this.state.dirty.get()) {
      this.closeEditor();
      return;
    }
    this.navigateTo(new UnsavedChangesScreen(
        new ScreenParent(this),
        this.minecraft,
        this.state.name.get().isBlank() ? this.state.id.get() : this.state.name.get(),
        () -> {
          this.minecraft.setScreen(this);
          this.save(this::closeEditor);
        },
        this::closeEditor));
  }

  private void closeEditor() {
    this.closed = true;
    this.closeSubscriptions();
    this.state.close();
    this.minecraft.setScreenAndShow(this.parent.get());
  }

  @Override
  public void onFilesDrop(List<Path> paths) {
    this.addImages(paths);
  }

  public void browseImages() {
    FileDialogs.openImages(this::addImages);
  }

  /**
   * Reads the files on a worker thread, then opens Import review; what it imports is appended as one
   * undo step.
   */
  public void addImages(List<Path> files) {
    Set<String> taken = this.state.paintings.get()
        .stream()
        .map(PackData.Painting::id)
        .collect(Collectors.toSet());
    int targetScale = this.state.targetScale.get();
    CompletableFuture.supplyAsync(() -> PaintingImporter.read(files, taken, targetScale), Util.backgroundExecutor())
        .thenAcceptAsync((candidates) -> {
          if (this.closed || candidates.isEmpty() || this.minecraft.screen != this) {
            return;
          }
          this.navigateTo(new ImportReviewScreen(
              new ScreenParent(this),
              this.minecraft,
              candidates,
              taken,
              targetScale,
              (paintings) -> {
                this.minecraft.setScreen(this);
                this.state.addPaintings(paintings);
                this.state.select(paintings);
                this.selectTab(TAB_PAINTINGS);
              }));
        }, this.minecraft);
  }

  /** Removes a painting after a confirm. */
  public void removePainting(int paintingIndex) {
    List<PackData.Painting> paintings = this.state.paintings.get();
    if (paintingIndex < 0 || paintingIndex >= paintings.size()) {
      return;
    }
    PackData.Painting painting = paintings.get(paintingIndex);
    this.confirmRemove(List.of(painting), () -> {
      if (this.state.paintings.get().indexOf(painting) == paintingIndex) {
        this.state.removePainting(paintingIndex);
      }
    });
  }

  /**
   * Asks before {@code remove} takes {@code removing} out. When worlds may have any of them placed, it
   * also offers a painting to replace them with, written as a migration in the same undo step.
   */
  public void confirmRemove(List<PackData.Painting> removing, Runnable remove) {
    if (removing.isEmpty()) {
      return;
    }
    int count = removing.size();
    Component title = count == 1
        ? Component.translatable("custompaintings.editor.remove.title", PackValidator.displayName(removing.getFirst()))
        : Component.translatable("custompaintings.editor.remove.selected", count);
    PackLocation location = this.state.location.get();
    boolean deletesImages = location != null && location.canSaveInPlace() && removing.stream()
        .anyMatch((painting) -> painting.wasSaved() && painting.image() != null);
    Component body = Component.translatable(deletesImages
        ? count == 1 ? "custompaintings.editor.remove.body" : "custompaintings.editor.remove.body.many"
        : count == 1 ? "custompaintings.editor.remove.ask" : "custompaintings.editor.remove.ask.many");

    List<PackData.Painting> candidates = this.state.isNew() || removing.stream().noneMatch(PackData.Painting::wasSaved)
        ? List.of()
        : this.state.paintings.get()
            .stream()
            .filter((painting) -> !removing.contains(painting) && PackValidator.checkId(painting.id()) == null)
            .toList();
    CycleButton<Optional<PackData.Painting>> replacement = null;
    if (!candidates.isEmpty()) {
      ArrayList<Optional<PackData.Painting>> values = new ArrayList<>();
      values.add(Optional.empty());
      candidates.forEach((painting) -> values.add(Optional.of(painting)));
      replacement = CycleButton.<Optional<PackData.Painting>>builder((value) -> value
              .map((painting) -> Component.translatable("custompaintings.editor.remove.replace",
                  PackValidator.displayName(painting)))
              .orElse(Component.translatable("custompaintings.editor.remove.replace.none")), Optional.empty())
          .withValues(values)
          .displayOnlyValue()
          .withTooltip((value) -> Tooltip.create(Component.translatable("custompaintings.editor.remove.replace.hint")))
          .create(0, 0, 260, Button.DEFAULT_HEIGHT, Component.translatable("custompaintings.editor.remove.replace.label"));
    }

    CycleButton<Optional<PackData.Painting>> chosen = replacement;
    EditorConfirmScreen screen = new EditorConfirmScreen(
        (confirmed) -> {
          this.minecraft.setScreen(this);
          if (!confirmed) {
            return;
          }
          Optional<PackData.Painting> with = chosen == null ? Optional.empty() : chosen.getValue();
          this.state.batch(() -> {
            remove.run();
            with.ifPresent((painting) -> this.addMigration("removals", "custompaintings.editor.migration.removed",
                MigrationWriter.replacementPairs(this.state.getLastSavedId(), this.state.id.get(), removing, painting)));
          });
        },
        title,
        body,
        Component.translatable("custompaintings.editor.remove.confirm"),
        CommonComponents.GUI_CANCEL);
    if (replacement != null) {
      screen.extra(replacement);
    }
    this.navigateTo(screen);
  }

  /** Appends a migration of {@code pairs} named {@code base} and today's date. */
  private void addMigration(String base, String descriptionKey, List<List<String>> pairs) {
    if (pairs.isEmpty()) {
      return;
    }
    ArrayList<Migration> migrations = new ArrayList<>(this.state.migrations.get());
    migrations.add(new Migration(MigrationWriter.datedId(base, migrations),
        Component.translatable(descriptionKey).getString(), pairs));
    this.state.migrations.set(List.copyOf(migrations));
  }

  /** Pairs for every painting whose full ID changed since the last save, minus those already migrated. */
  private List<List<String>> pendingRenamePairs() {
    if (this.state.isNew()) {
      return List.of();
    }
    Set<List<String>> written = new HashSet<>();
    this.state.migrations.get().forEach((migration) -> written.addAll(migration.pairs()));
    return MigrationWriter.renamePairs(this.state.getLastSavedId(), this.state.id.get(), this.state.paintings.get())
        .stream()
        .filter((pair) -> !written.contains(pair))
        .toList();
  }

  @Override
  public void onPacksLoaded() {
    this.offerReload = false;
    this.updateButtons();
  }

  private void closeSubscriptions() {
    this.tabs.forEach(PackTab::clearSubscriptions);
    this.tabs.clear();
    this.subscriptions.forEach(Subscription::close);
    this.subscriptions.clear();
  }

  public State getState() {
    return this.state;
  }

  /**
   * The notice over a pack imported from a legacy one, that saving makes a new file. It stays until the pack
   * is first saved, or until dismissed.
   */
  private void updateBanner() {
    PackLocation location = this.state.location.get();
    boolean show = location != null && location.legacy() && !this.bannerDismissed;
    if (show == (this.banner != null)) {
      return;
    }
    this.bannerWidgets.forEach(this::removeWidget);
    this.bannerWidgets.clear();
    this.banner = null;
    this.bannerLabel = null;

    if (show) {
      LinearLayoutWidget row = LinearLayoutWidget.horizontal()
          .spacing(GuiUtil.PADDING)
          .defaultOffAxisContentAlignCenter()
          .padding(BANNER_PADDING);
      this.bannerLabel = row.add(LabelWidget.builder(this.font, Component.translatable(
                  "custompaintings.editor.legacy.banner", Component.literal(location.fileName()).withColor(WARNING_COLOR)))
              .alignTextLeft()
              .alignTextCenterY()
              .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
              .lineSpacing(1)
              .hideBackground()
              .showShadow()
              .build(),
          (parent, self) -> self.setSize(parent.getUnusedSpace(self), parent.getInnerHeight()));
      row.add(IconButtonWidget.builder(BuiltinIcon.CANCEL_18, Constants.MOD_ID)
          .vanillaSize()
          .messageAndTooltip(Component.translatable("custompaintings.editor.legacy.banner.dismiss"))
          .onPress((button) -> {
            this.bannerDismissed = true;
            this.updateBanner();
          })
          .build());
      row.visitWidgets((widget) -> {
        this.bannerWidgets.add(widget);
        this.addRenderableWidget(widget);
      });
      this.banner = row;
    }
    this.repositionElements();
  }

  /** The banner's height at {@code width}: as many lines as its text wraps to, and room for its button. */
  private int bannerHeight(int width) {
    if (this.bannerLabel == null) {
      return 0;
    }
    int textWidth = Math.max(20, width - 2 * BANNER_PADDING - IconButtonWidget.SIZE_V - GuiUtil.PADDING);
    int lines = Math.max(1, this.font.split(this.bannerLabel.getText(), textWidth).size());
    this.bannerLabel.setMaxLines(lines);
    return Math.max(Button.DEFAULT_HEIGHT, lines * (this.font.lineHeight + 1) - 1) + 2 * BANNER_PADDING;
  }

  public void selectTab(int index) {
    if (this.tabNavigation != null) {
      this.tabNavigation.selectTab(index, false);
    }
  }

  /** Opens the painting editor, returning here when it closes. */
  public void openPainting(int paintingIndex, int tab) {
    List<PackData.Painting> paintings = this.state.paintings.get();
    if (paintingIndex < 0 || paintingIndex >= paintings.size()) {
      return;
    }

    this.minecraft.setScreen(new PaintingScreen(
        new ScreenParent(this),
        this.minecraft,
        paintings,
        paintingIndex,
        tab,
        this.state.targetScale.get(),
        (painting) -> this.state.setPainting(paintingIndex, painting)));
  }

  /** One painting's problems on a page of their own, each explained in full. */
  public void showPaintingProblems(int paintingIndex) {
    List<PackData.Painting> paintings = this.state.paintings.get();
    if (paintingIndex < 0 || paintingIndex >= paintings.size()) {
      return;
    }

    this.navigateTo(new ProblemsScreen(
        new ScreenParent(this),
        this.minecraft,
        paintingIndex,
        paintings.get(paintingIndex),
        this.state.validation.get().forPainting(paintingIndex)));
  }

  public void save() {
    this.save(() -> {
    });
  }

  private void save(Runnable afterSave) {
    PackLocation location = this.state.location.get();
    if (location == null || !location.canSaveInPlace()) {
      this.saveAs(afterSave);
      return;
    }
    this.saveTo(location.path(), location.format(), location.keepProject(), false, afterSave);
  }

  public void saveAs() {
    this.saveAs(() -> {
    });
  }

  /** The Save check comes first, so nobody picks a destination for a pack that can't be saved yet. */
  private void saveAs(Runnable afterSave) {
    PackValidator.Result result = this.state.validation.get();
    if (result.hasProblems()) {
      this.navigateTo(this.validationScreen(result,
          Component.translatable("custompaintings.editor.validation.continueAnyway"),
          () -> this.openSaveAs(afterSave)));
      return;
    }
    this.openSaveAs(afterSave);
  }

  private void openSaveAs(Runnable afterSave) {
    SaveAsScreen saveAs = new SaveAsScreen(
        new ScreenParent(this),
        this.minecraft,
        this.state.id.get(),
        this.state.location.get(),
        (path, format, keepBackup, keepProject, removeAfter) -> {
          this.minecraft.setScreen(this);
          this.write(path, format, keepProject, (pack) -> {
            PackWriter.writeReplacing(path, format, pack.toJson(keepProject), pack.iconFile(), pack.imageFiles(),
                keepProject ? pack.originalFiles() : Map.of(), keepBackup);
            if (removeAfter != null && !removeAfter.equals(path)) {
              PackWriter.delete(removeAfter);
            }
          }, () -> {
            if (removeAfter != null) {
              EditorFiles.removeRecent(removeAfter);
            }
            afterSave.run();
          });
        });
    PackLocation location = this.state.location.get();
    if (location == null) {
      saveAs.inFolder(this.saveFolder);
    } else if (location.legacy()) {
      String name = location.fileName();
      if (location.format() == PackWriter.Format.ZIP && name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
        name = name.substring(0, name.length() - 4);
      }
      saveAs.inFolder(this.saveFolder).named(name);
    }
    this.navigateTo(saveAs);
  }

  /** Runs the validation gate, then writes the pack on a worker thread. */
  private void saveTo(
      Path target,
      PackWriter.Format format,
      boolean keepProject,
      boolean warningsConfirmed,
      Runnable afterSave) {
    PackValidator.Result result = this.state.validation.get();
    if (result.hasErrors() || (!warningsConfirmed && !result.warnings().isEmpty())) {
      this.navigateTo(this.validationScreen(result,
          Component.translatable("custompaintings.editor.validation.saveAnyway"),
          () -> {
            this.minecraft.setScreen(this);
            this.saveTo(target, format, keepProject, true, afterSave);
          }));
      return;
    }
    this.write(target, format, keepProject, (pack) -> PackWriter.write(target, format, pack.toJson(keepProject),
        pack.iconFile(), pack.imageFiles(), keepProject ? pack.originalFiles() : Map.of()), afterSave);
  }

  private ValidationScreen validationScreen(PackValidator.Result result, Component proceedLabel, Runnable proceed) {
    return new ValidationScreen(
        new ScreenParent(this),
        this.minecraft,
        result,
        this.state.paintings.get(),
        (paintingIndex) -> this.openPainting(paintingIndex, PaintingScreen.TAB_DETAILS),
        () -> {
          this.minecraft.setScreen(this);
          this.selectTab(TAB_PACK);
        },
        proceedLabel,
        proceed);
  }

  private interface PackWrite {
    void write(PackData pack) throws IOException;
  }

  /**
   * Offers a migration when saved paintings have new full IDs, so worlds can follow them, then writes
   * the pack. Esc goes back to the editor without saving.
   */
  private void write(
      Path target,
      PackWriter.Format format,
      boolean keepProject,
      PackWrite writer,
      Runnable afterSave) {
    List<List<String>> pairs = this.pendingRenamePairs();
    if (pairs.isEmpty()) {
      this.writeNow(target, format, keepProject, writer, afterSave);
      return;
    }

    String savedId = this.state.getLastSavedId();
    String id = this.state.id.get();
    Component body;
    if (!savedId.equals(id)) {
      body = Component.translatable("custompaintings.editor.migration.offer.pack", savedId, pairs.size(), id);
    } else if (pairs.size() == 1) {
      body = Component.translatable("custompaintings.editor.migration.offer.painting");
    } else {
      body = Component.translatable("custompaintings.editor.migration.offer.paintings", pairs.size());
    }
    this.navigateTo(new EditorConfirmScreen(
        (add) -> {
          this.minecraft.setScreen(this);
          if (add) {
            this.addMigration("renames", "custompaintings.editor.migration.renamed", pairs);
          }
          this.writeNow(target, format, keepProject, writer, afterSave);
        },
        Component.translatable("custompaintings.editor.migration.offer.title"),
        body,
        Component.translatable("custompaintings.editor.migration.offer.add"),
        Component.translatable("custompaintings.editor.migration.offer.skip"))
        .details(MigrationWriter.summary(pairs))
        .onEscape(() -> this.minecraft.setScreen(this)));
  }

  private void saveFailed(Path target, Throwable error) {
    Throwable cause = error.getCause() instanceof RuntimeException runtime && runtime.getCause() != null
        ? runtime.getCause()
        : error.getCause() != null ? error.getCause() : error;
    CustomPaintingsMod.LOGGER.warn("Failed to save pack to {}", target, cause);
    EditorToasts.saveFailed(this.minecraft, target.getFileName().toString(), String.valueOf(cause.getMessage()));
    this.updateButtons();
  }

  /** Moves {@code moving} into a new pack: the Split dialog, then where to save it. */
  public void split(List<PackData.Painting> moving) {
    if (moving.isEmpty()) {
      return;
    }
    this.navigateTo(new SplitScreen(new ScreenParent(this), this.minecraft, this.state, moving,
        (splitScreen, pack, remove) -> this.minecraft.setScreen(new SaveAsScreen(
            new ScreenParent(splitScreen),
            this.minecraft,
            Component.translatable("custompaintings.editor.split.saveTitle"),
            pack.id(),
            null,
            (path, format, keepBackup, keepProject, removeAfter) -> {
              this.minecraft.setScreen(this);
              this.writeSplit(pack, path, format, keepBackup, keepProject, moving, remove);
            }).inFolder(this.state.location.get() == null ? null : this.state.location.get().path().getParent()))));
  }

  /** Writes the split-off pack, then takes its paintings out of this one when {@code remove}. */
  private void writeSplit(
      PackData pack,
      Path target,
      PackWriter.Format format,
      boolean keepBackup,
      boolean keepProject,
      List<PackData.Painting> moving,
      boolean remove) {
    this.saving = true;
    this.updateButtons();
    CompletableFuture.runAsync(() -> {
      try {
        PackWriter.writeReplacing(target, format, pack.toJson(keepProject), pack.iconFile(), pack.imageFiles(),
            keepProject ? pack.originalFiles() : Map.of(), keepBackup);
      } catch (IOException e) {
        throw new RuntimeException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((ignored, error) -> {
      this.saving = false;
      if (error != null) {
        this.saveFailed(target, error);
        return;
      }
      EditorFiles.addRecent(target);
      EditorToasts.split(this.minecraft, moving.size(), target.getFileName().toString());
      if (remove) {
        this.state.paintings.set(this.state.paintings.get()
            .stream()
            .filter((painting) -> !moving.contains(painting))
            .toList());
      }
      this.offerReload = EditorFiles.isInWorldPacksDir(this.minecraft, target) && canReload(this.minecraft.player);
      this.updateButtons();
    }, this.minecraft);
  }

  /** Writes the pack on a worker thread with {@code writer}, then records where it now lives. */
  private void writeNow(
      Path target,
      PackWriter.Format format,
      boolean keepProject,
      PackWrite writer,
      Runnable afterSave) {
    PackData pack = this.state.getPack();
    this.saving = true;
    this.updateButtons();
    CompletableFuture.runAsync(() -> {
      try {
        writer.write(pack);
      } catch (IOException e) {
        throw new RuntimeException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((ignored, error) -> {
      this.saving = false;
      String fileName = target.getFileName().toString();
      if (error != null) {
        this.saveFailed(target, error);
        return;
      }

      this.state.markSaved(pack, PackLocation.saved(target, format, keepProject));
      EditorFiles.addRecent(target);
      EditorToasts.saved(this.minecraft, fileName);
      this.findOlderCopies(target);
      this.offerReload = EditorFiles.isInWorldPacksDir(this.minecraft, target) && canReload(this.minecraft.player);
      this.updateButtons();
      afterSave.run();
    }, this.minecraft);
  }

  private void afterSave() {
    OlderCopies offer = this.offerInstall;
    if (offer == null) {
      this.reloadPacks();
      return;
    }
    this.offerInstall = null;
    this.updateButtons();
    this.minecraft.setScreen(new InstallScreen(new ScreenParent(this), this.minecraft, offer.pack(), offer.worlds()));
  }

  /** After a library pack is saved, offers to install it into the worlds that have an older copy. */
  private void findOlderCopies(Path target) {
    this.offerInstall = null;
    int check = ++this.olderCopyChecks;
    if (!PackLibrary.contains(target)) {
      return;
    }
    SaveList.load(this.minecraft).thenApplyAsync((worlds) -> {
      PackLibrary.LibraryPack pack;
      try {
        pack = new PackLibrary.LibraryPack(target, PackReader.readForEditing(target));
      } catch (IOException e) {
        throw new CompletionException(e);
      }
      ArrayList<String> older = new ArrayList<>();
      for (SaveList.World world : worlds) {
        try {
          if (PackInstaller.compare(target, pack.id(), world.packsDir()).state() == PackInstaller.State.SOURCE_NEWER) {
            older.add(world.id());
          }
        } catch (IOException e) {
          CustomPaintingsMod.LOGGER.warn("Couldn't compare {} with the copy in {}", target, world.packsDir(), e);
        }
      }
      return new OlderCopies(pack, older);
    }, Util.ioPool()).whenCompleteAsync((found, error) -> {
      if (check != this.olderCopyChecks || this.closed) {
        return;
      }
      if (error != null) {
        CustomPaintingsMod.LOGGER.warn("Couldn't look for older copies of {}", target, error);
        return;
      }
      if (found.worlds().isEmpty()) {
        return;
      }
      this.offerInstall = found;
      EditorToasts.olderCopies(this.minecraft, found.worlds().size());
      this.updateButtons();
    }, this.minecraft);
  }

  private void reloadPacks() {
    this.offerReload = false;
    this.updateButtons();
    Util.ioPool().execute(ClientNetworking::sendReloadPacket);
  }

  private static boolean canReload(@Nullable LocalPlayer player) {
    return player != null && player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
  }
}
