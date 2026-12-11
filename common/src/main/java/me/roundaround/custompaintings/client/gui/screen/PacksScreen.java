package me.roundaround.custompaintings.client.gui.screen;

import com.mojang.blaze3d.Blaze3D;
import com.mojang.blaze3d.platform.InputConstants;
import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorConfirmScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorTextures;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorToasts;
import me.roundaround.custompaintings.client.gui.screen.editor.IssueMarks;
import me.roundaround.custompaintings.client.gui.screen.editor.LibraryScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.PackIconWidget;
import me.roundaround.custompaintings.client.gui.widget.LoadingButtonWidget;
import me.roundaround.custompaintings.client.gui.widget.SpriteWidget;
import me.roundaround.custompaintings.client.gui.widget.VersionStamp;
import me.roundaround.custompaintings.client.network.ClientNetworking;
import me.roundaround.custompaintings.client.registry.ClientPaintingRegistry;
import me.roundaround.custompaintings.client.toast.CustomSystemToasts;
import me.roundaround.custompaintings.entity.decoration.painting.PackData;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.ResourceUtil;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.resource.library.PackInstaller;
import me.roundaround.custompaintings.resource.library.PackLibrary;
import me.roundaround.custompaintings.util.StringUtil;
import me.roundaround.trove.client.gui.layout.FillerWidget;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.util.Alignment;
import me.roundaround.trove.client.gui.util.Axis;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.util.Spacing;
import me.roundaround.trove.client.gui.icon.BuiltinIcon;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.NarratableEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.DrawableWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.util.PathAccessor;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.CommonColors;
import net.minecraft.util.Util;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public class PacksScreen extends Screen implements PacksLoadedListener {
  private static final Component TITLE_MANAGE = Component.translatable("custompaintings.packs.manage");
  private static final Component TITLE_VIEW = Component.translatable("custompaintings.packs.view");
  private static final Component LIST_INACTIVE = Component.translatable("custompaintings.packs.inactive");
  private static final Component LIST_ACTIVE = Component.translatable("custompaintings.packs.active");
  private static final int BUTTON_HEIGHT = Button.DEFAULT_HEIGHT;
  private static final int BUTTON_WIDTH = Button.SMALL_WIDTH;
  private static final int LIBRARY_BUTTON_WIDTH = 110;
  private static final int LIST_WIDTH = 200;
  private static final int HEADING_COLOR = 0xFFFFD65A;
  private static final int MUTED_COLOR = 0xFFBDBDBD;
  private static final Identifier SELECT_TEXTURE = Identifier.withDefaultNamespace("transferable_list/select");
  private static final Identifier SELECT_HIGHLIGHTED_TEXTURE = Identifier.withDefaultNamespace(
      "transferable_list/select_highlighted");
  private static final Identifier UNSELECT_TEXTURE = Identifier.withDefaultNamespace("transferable_list/unselect");
  private static final Identifier UNSELECT_HIGHLIGHTED_TEXTURE = Identifier.withDefaultNamespace(
      "transferable_list/unselect_highlighted");

  private final ThreeSectionLayoutWidget layout = new ThreeSectionLayoutWidget(this);
  private final Screen parent;
  private final boolean editMode;
  private final ArrayList<PackData> inactivePacks = new ArrayList<>();
  private final ArrayList<PackData> activePacks = new ArrayList<>();
  private final HashSet<String> toActivate = new HashSet<>();
  private final HashSet<String> toDeactivate = new HashSet<>();

  private final EditorTextures.Holder icons = new EditorTextures.Holder();

  private PackList inactiveList;
  private PackList activeList;
  private LoadingButtonWidget reloadButton;
  /** Library packs and how this world's copies compare with them; null while being read. */
  private @Nullable List<LibraryState> library;
  private boolean busy = false;
  private int scans = 0;

  private record LibraryState(PackLibrary.LibraryPack pack, PackInstaller.Comparison comparison) {
  }

  public PacksScreen(Screen parent, boolean editMode) {
    super(editMode ? TITLE_MANAGE : TITLE_VIEW);
    this.parent = parent;
    this.editMode = editMode;
  }

  @Override
  public void added() {
    super.added();
    this.holdIcons();
    this.scanLibrary();
  }

  @Override
  public void removed() {
    super.removed();
    this.icons.close();
  }

  @Override
  protected void init() {
    this.resetPacks();

    boolean inSinglePlayer = this.minecraft.isLocalServer();
    boolean showLibrary = this.showsLibrary();
    int footerWidth = showLibrary ? LIBRARY_BUTTON_WIDTH : BUTTON_WIDTH;

    this.layout.addHeader(this.font, this.title);
    if (inSinglePlayer) {
      this.layout.addHeader(
          this.font,
          Component.translatable("custompaintings.packs.drop")
      );
    }

    if (this.editMode) {
      this.layout.getBody().flowAxis(Axis.HORIZONTAL).spacing(30);
      this.inactiveList = this.layout.addBody(
          new PackList(
              this.minecraft,
              LIST_WIDTH,
              this.layout.getBodyHeight(),
              LIST_INACTIVE,
              SELECT_TEXTURE,
              SELECT_HIGHLIGHTED_TEXTURE,
              this::activatePack,
              this.inactivePacks
          ), (parent, self) -> {
            self.setSize(LIST_WIDTH, parent.getHeight());
          }
      );
      this.activeList = this.layout.addBody(
          new PackList(
              this.minecraft,
              LIST_WIDTH,
              this.layout.getBodyHeight(),
              LIST_ACTIVE,
              UNSELECT_TEXTURE,
              UNSELECT_HIGHLIGHTED_TEXTURE,
              this::deactivatePack,
              this.activePacks
          ), (parent, self) -> {
            self.setSize(LIST_WIDTH, parent.getHeight());
          }
      );

      this.inactiveList.setExtras(this::extrasFor, this::appendLibrary);
      this.activeList.setExtras(this::extrasFor, (list) -> {
      });

      if (showLibrary) {
        this.layout.addFooter(Button.builder(Component.translatable("custompaintings.main.library"),
            (b) -> this.minecraft.gui.setScreen(new LibraryScreen(new ScreenParent(this), this.minecraft)))
            .width(footerWidth)
            .build());
      }

      this.reloadButton = this.layout.addFooter(new LoadingButtonWidget(
          0,
          0,
          footerWidth,
          BUTTON_HEIGHT,
          Component.nullToEmpty("Reload Packs"),
          (b) -> this.reloadPacks()
      ));

      Button openDirButton = this.layout.addFooter(Button.builder(
          Component.translatable("custompaintings.packs.open"),
          (b) -> this.openPackDir()
      ).width(footerWidth).build());
      if (!inSinglePlayer) {
        openDirButton.active = false;
        openDirButton.setTooltip(Tooltip.create(Component.translatable("custompaintings.packs.open.notInWorld")));
      }
    } else {
      this.activeList = this.layout.addBody(new PackList(this.minecraft, this.layout, LIST_ACTIVE, this.activePacks));
    }

    this.layout.addFooter(Button.builder(CommonComponents.GUI_DONE, (b) -> this.onClose()).width(footerWidth).build());

    VersionStamp.create(this.font, this.layout);

    this.layout.visitWidgets(this::addRenderableWidget);
    this.repositionElements();
  }

  @Override
  protected void repositionElements() {
    this.layout.arrangeElements();
  }

  @Override
  public void onFilesDrop(@NotNull List<Path> paths) {
    if (!this.minecraft.isLocalServer()) {
      return;
    }

    List<Path> packPaths = paths.stream().filter(ResourceUtil::isPaintingPack).toList();

    if (packPaths.isEmpty()) {
      return;
    }

    Path packsDirectory = PathAccessor.get().getPerWorldModDir(Constants.MOD_ID);
    String packList = packPaths.stream().map(Path::getFileName).map(Path::toString).collect(Collectors.joining(", "));

    this.minecraft.gui.setScreen(new ConfirmScreen(
        (confirmed) -> {
          if (confirmed) {
            boolean allSuccessful = true;

            this.ensurePacksDirExists(packsDirectory);

            for (Path src : packPaths) {
              if (!ResourceUtil.isPaintingPack(src)) {
                CustomPaintingsMod.LOGGER.warn("Entry is not a painting pack; skipping: {}", src);
                allSuccessful = false;
                continue;
              }

              Path dest = packsDirectory.resolve(src.getFileName());
              try {
                Files.copy(src, dest);
              } catch (IOException e) {
                CustomPaintingsMod.LOGGER.warn(
                    String.format("Failed to copy painting pack from %s to %s", src, dest),
                    e
                );
                allSuccessful = false;
              }
            }

            if (!allSuccessful) {
              CustomSystemToasts.addPackCopyFailure(this.minecraft, packsDirectory.toString());
            }

            this.reloadPacks();
          }

          this.minecraft.gui.setScreen(this);
        }, Component.translatable("custompaintings.packs.copyConfirm"), Component.nullToEmpty(packList)
    ));
  }

  @Override
  public void onClose() {
    if (!this.toActivate.isEmpty() || !this.toDeactivate.isEmpty()) {
      this.reloadPacks();
    }
    this.minecraft.gui.setScreen(this.parent);
  }

  @Override
  public void onPacksLoaded() {
    if (this.reloadButton != null) {
      this.reloadButton.setLoading(false);
    }
    this.resetPacks();
    this.scanLibrary();
  }

  @Override
  public void onPackTexturesInitialized() {
    if (this.inactiveList != null) {
      this.inactiveList.refresh();
    }
    if (this.activeList != null) {
      this.activeList.refresh();
    }
  }

  private void resetPacks() {
    this.inactivePacks.clear();
    this.activePacks.clear();
    this.toActivate.clear();
    this.toDeactivate.clear();

    ClientPaintingRegistry registry = ClientPaintingRegistry.getInstance();
    this.inactivePacks.addAll(registry.getInactivePacks());
    this.activePacks.addAll(registry.getActivePacks());
    this.resetLists();
  }

  private void resetLists() {
    if (this.inactiveList != null) {
      this.inactiveList.setPacks(this.inactivePacks);
    }
    if (this.activeList != null) {
      this.activeList.setPacks(this.activePacks);
    }
  }

  private void activatePack(PackData pack) {
    if (!this.editMode) {
      return;
    }

    if (this.inactivePacks.remove(pack)) {
      this.activePacks.add(pack);

      String packFileUid = pack.packFileUid();
      this.toDeactivate.remove(packFileUid);
      this.toActivate.add(packFileUid);

      this.resetLists();
    }
  }

  private void deactivatePack(PackData pack) {
    if (!this.editMode) {
      return;
    }

    if (this.activePacks.remove(pack)) {
      this.inactivePacks.add(pack);

      String packFileUid = pack.packFileUid();
      this.toActivate.remove(packFileUid);
      this.toDeactivate.add(packFileUid);

      this.resetLists();
    }
  }

  private void reloadPacks() {
    if (this.reloadButton != null) {
      this.reloadButton.setLoading(true);
    }
    Util.ioPool().execute(() -> {
      ClientNetworking.sendReloadPacket(List.copyOf(this.toActivate), List.copyOf(this.toDeactivate));
    });
  }

  private void openPackDir() {
    if (!this.minecraft.isLocalServer()) {
      return;
    }

    Path path = PathAccessor.get().getPerWorldModDir(Constants.MOD_ID);
    this.ensurePacksDirExists(path);
    Blaze3D.openUri(path.toUri());
  }

  /** Library packs show among the inactive packs while editing a world whose folder this game can write to. */
  private boolean showsLibrary() {
    return this.editMode && MainMenuScreen.editorEnabled();
  }

  private boolean canWriteWorld() {
    return this.minecraft.isLocalServer() && PathAccessor.get().getPerWorldModDir(Constants.MOD_ID) != null;
  }

  private void scanLibrary() {
    if (!this.showsLibrary() || !this.canWriteWorld()) {
      return;
    }
    int scan = ++this.scans;
    Path worldDir = PathAccessor.get().getPerWorldModDir(Constants.MOD_ID);
    CompletableFuture.supplyAsync(() -> {
      ArrayList<LibraryState> states = new ArrayList<>();
      for (PackLibrary.LibraryPack pack : PackLibrary.scan(PackLibrary.dir())) {
        if (pack.legacy() || pack.id().isBlank()) {
          continue;
        }
        try {
          states.add(new LibraryState(pack, PackInstaller.compare(pack.path(), pack.id(), worldDir)));
        } catch (Exception e) {
          CustomPaintingsMod.LOGGER.warn("Couldn't compare library pack {} with this world's copy", pack.path(), e);
        }
      }
      return states;
    }, Util.ioPool()).whenCompleteAsync((states, error) -> {
      if (scan != this.scans) {
        return;
      }
      if (error != null) {
        CustomPaintingsMod.LOGGER.warn("Couldn't read the pack library", error);
      }
      this.library = error != null ? List.of() : states;
      this.holdIcons();
      this.refreshLists();
    }, this.minecraft);
  }

  private void holdIcons() {
    if (this.library != null) {
      this.icons.hold(this.library.stream()
          .map((state) -> state.pack().meta().icon())
          .filter((icon) -> icon != null)
          .toList());
    }
  }

  private void refreshLists() {
    if (this.inactiveList != null) {
      this.inactiveList.refresh();
    }
    if (this.activeList != null) {
      this.activeList.refresh();
    }
  }

  private void appendLibrary(PackList list) {
    if (!this.showsLibrary()) {
      return;
    }
    if (!this.canWriteWorld()) {
      list.addText(Component.translatable("custompaintings.packs.library"), true);
      list.addText(Component.translatable("custompaintings.packs.library.server").withColor(MUTED_COLOR), false);
      return;
    }
    if (this.library == null) {
      list.addText(Component.translatable("custompaintings.packs.library"), true);
      list.addText(Component.translatable("custompaintings.library.reading").withColor(MUTED_COLOR), false);
      return;
    }
    List<PackLibrary.LibraryPack> notInstalled = this.library.stream()
        .filter((state) -> state.comparison().state() == PackInstaller.State.NOT_INSTALLED)
        .map(LibraryState::pack)
        .toList();
    if (notInstalled.isEmpty()) {
      return;
    }
    list.addText(Component.translatable("custompaintings.packs.library"), true);
    notInstalled.forEach((pack) -> list.addLibraryPack(pack, () -> this.installFromLibrary(pack, false)));
  }

  private Extras extrasFor(PackData pack, boolean active) {
    if (!this.showsLibrary() || !this.canWriteWorld()) {
      return Extras.NONE;
    }
    ArrayList<AbstractWidget> actions = new ArrayList<>();
    Component status = null;
    LibraryState state = this.library == null
        ? null
        : this.library.stream().filter((s) -> s.pack().id().equals(pack.id())).findFirst().orElse(null);
    if (state != null && state.comparison().state() == PackInstaller.State.SOURCE_NEWER) {
      status = Component.translatable("custompaintings.packs.library.newer").withColor(IssueMarks.WARNING_COLOR);
      actions.add(this.rowButton(BuiltinIcon.DOWN_18, "custompaintings.packs.library.update",
          () -> this.confirmUpdate(state)));
    } else if (state != null && state.comparison().state() == PackInstaller.State.COPY_NEWER) {
      status = Component.translatable("custompaintings.packs.library.older").withColor(IssueMarks.WARNING_COLOR);
      actions.add(this.rowButton(BuiltinIcon.UP_18, "custompaintings.packs.library.save",
          () -> this.confirmSaveToLibrary(pack, state)));
    }
    if (!active) {
      actions.add(this.rowButton(BuiltinIcon.CANCEL_18, "custompaintings.packs.delete", () -> this.confirmDelete(pack)));
    }
    return new Extras(status, actions);
  }

  private IconButtonWidget rowButton(BuiltinIcon icon, String key, Runnable onPress) {
    return IconButtonWidget.builder(icon, Constants.MOD_ID)
        .vanillaSize()
        .messageAndTooltip(Component.translatable(key))
        .onPress((button) -> {
          if (!this.busy) {
            onPress.run();
          }
        })
        .build();
  }

  private void installFromLibrary(PackLibrary.LibraryPack pack, boolean update) {
    this.copyThenReload(pack.path(), PathAccessor.get().getPerWorldModDir(Constants.MOD_ID), true,
        () -> EditorToasts.installed(this.minecraft, pack.name(), 1, update));
  }

  private void confirmUpdate(LibraryState state) {
    int dropped = state.comparison().dropped();
    if (dropped == 0) {
      this.installFromLibrary(state.pack(), true);
      return;
    }
    this.minecraft.gui.setScreen(new EditorConfirmScreen(
        (confirmed) -> {
          this.minecraft.gui.setScreen(this);
          if (confirmed) {
            this.installFromLibrary(state.pack(), true);
          }
        },
        Component.translatable("custompaintings.packs.library.update.title", state.pack().name()),
        dropped == 1
            ? Component.translatable("custompaintings.library.install.dropped.one")
            : Component.translatable("custompaintings.library.install.dropped", dropped),
        Component.translatable("custompaintings.packs.library.update.confirm"),
        CommonComponents.GUI_CANCEL));
  }

  private void confirmSaveToLibrary(PackData pack, LibraryState state) {
    Path copy = state.comparison().copy();
    if (copy == null) {
      return;
    }
    this.minecraft.gui.setScreen(new EditorConfirmScreen(
        (confirmed) -> {
          this.minecraft.gui.setScreen(this);
          if (confirmed) {
            this.copyThenReload(copy, PackLibrary.dir(), false,
                () -> EditorToasts.savedToLibrary(this.minecraft, pack.name()));
          }
        },
        Component.translatable("custompaintings.packs.library.save.title", pack.name()),
        Component.translatable("custompaintings.packs.library.save.body", state.pack().fileName()),
        Component.translatable("custompaintings.packs.library.save.confirm"),
        CommonComponents.GUI_CANCEL));
  }

  /** Copies a pack into {@code dir}, then reloads this world's packs when it was copied into them. */
  private void copyThenReload(Path source, Path dir, boolean intoWorld, Runnable onCopied) {
    this.busy = true;
    CompletableFuture.runAsync(() -> {
      try {
        PackInstaller.place(source, dir);
      } catch (IOException e) {
        throw new CompletionException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((ignored, error) -> {
      this.busy = false;
      if (error != null) {
        CustomPaintingsMod.LOGGER.warn("Couldn't copy {} into {}", source, dir, error);
        CustomSystemToasts.addPackCopyFailure(this.minecraft, dir.toString());
      } else {
        onCopied.run();
      }
      if (intoWorld && error == null) {
        this.reloadPacks();
      } else {
        this.scanLibrary();
      }
    }, this.minecraft);
  }

  private void confirmDelete(PackData pack) {
    this.minecraft.gui.setScreen(new EditorConfirmScreen(
        (confirmed) -> {
          this.minecraft.gui.setScreen(this);
          if (confirmed) {
            this.delete(pack);
          }
        },
        Component.translatable("custompaintings.packs.delete.title", pack.name()),
        Component.translatable("custompaintings.packs.delete.body"),
        Component.translatable("custompaintings.library.delete.confirm"),
        CommonComponents.GUI_CANCEL));
  }

  private void delete(PackData pack) {
    Path worldDir = PathAccessor.get().getPerWorldModDir(Constants.MOD_ID);
    this.busy = true;
    CompletableFuture.runAsync(() -> {
      try {
        for (Path path : PackInstaller.findById(worldDir, pack.id())) {
          PackWriter.delete(path);
        }
      } catch (IOException e) {
        throw new CompletionException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((ignored, error) -> {
      this.busy = false;
      if (error != null) {
        CustomPaintingsMod.LOGGER.warn("Couldn't delete pack {} from this world", pack.id(), error);
      }
      this.reloadPacks();
    }, this.minecraft);
  }

  private void ensurePacksDirExists(Path path) {
    try {
      if (Files.notExists(path)) {
        Files.createDirectories(path);
      }
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn(String.format("Failed to create packs directory %s", path), e);
    }
  }

  /** Extra text and buttons a world pack's row shows, from how it compares with the library. */
  private record Extras(@Nullable Component status, List<AbstractWidget> actions) {
    static final Extras NONE = new Extras(null, List.of());
  }

  private static class PackList extends NarratableEntryListWidget<PackList.Entry> {
    private final Component title;
    private final Identifier buttonTexture;
    private final Identifier highlightedButtonTexture;
    private final Consumer<PackData> transferAction;
    private final ArrayList<PackData> packs = new ArrayList<>();
    private BiFunction<PackData, Boolean, Extras> extras = (pack, active) -> Extras.NONE;
    private Consumer<PackList> appendix = (list) -> {
    };

    public PackList(
        Minecraft client,
        int width,
        int height,
        Component title,
        Identifier buttonTexture,
        Identifier highlightedButtonTexture,
        Consumer<PackData> transferAction,
        Collection<PackData> packs
    ) {
      super(client, 0, 0, width, height);

      this.title = title;
      this.buttonTexture = buttonTexture;
      this.highlightedButtonTexture = highlightedButtonTexture;
      this.transferAction = transferAction;
      this.packs.addAll(packs);

      this.setShouldHighlightSelectionDuringHover(true);
      Spacing padding = this.contentPadding.expand(Spacing.of((int) (client.font.lineHeight * 1.5f), 0, 0, 0));
      this.setContentPadding(padding);

      this.init();
    }

    public PackList(Minecraft client, ThreeSectionLayoutWidget layout, Component title, Collection<PackData> packs) {
      super(client, layout);

      this.title = title;
      this.buttonTexture = null;
      this.highlightedButtonTexture = null;
      this.transferAction = null;
      this.packs.addAll(packs);

      this.setShouldHighlightHover(false);
      this.setShouldHighlightSelection(false);
      this.setAlternatingRowShading(true);
      Spacing padding = this.contentPadding.expand(Spacing.of((int) (client.font.lineHeight * 1.5f), 0, 0, 0));
      this.setContentPadding(padding);

      this.init();
    }

    @Override
    protected void renderEntries(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
      Font textRenderer = this.client.font;
      Component tile = Component.empty().append(this.title).withStyle(ChatFormatting.UNDERLINE, ChatFormatting.BOLD);
      int centerX = this.getX() + this.getWidth() / 2;
      int posY = (this.getY() + this.getContentTop() - textRenderer.lineHeight) / 2;
      GuiUtil.drawText(context, textRenderer, tile, centerX, posY, CommonColors.WHITE, false, 0, Alignment.CENTER);

      super.renderEntries(context, mouseX, mouseY, delta);
    }

    /** Rows the screen adds per pack, and after the packs; both are asked again on every refresh. */
    public void setExtras(BiFunction<PackData, Boolean, Extras> extras, Consumer<PackList> appendix) {
      this.extras = extras;
      this.appendix = appendix;
      this.init();
    }

    public void setPacks(Collection<PackData> packs) {
      this.packs.clear();
      this.packs.addAll(packs);
      this.init();
    }

    public void refresh() {
      this.init();
    }

    public void addText(Component text, boolean heading) {
      this.addEntry(TextEntry.factory(this.client.font, text, heading));
    }

    public void addLibraryPack(PackLibrary.LibraryPack pack, Runnable install) {
      Font font = this.client.font;
      int paintings = pack.pack().paintings().size();
      List<Component> lines = List.of(
          Component.literal(pack.name()),
          Component.literal(pack.fileName()).withStyle(ChatFormatting.GRAY),
          Component.translatable(paintings == 1 ? "custompaintings.packs.library.notInstalled.one"
              : "custompaintings.packs.library.notInstalled", paintings));
      this.addEntry(PackEntry.factory(font, Component.literal(pack.name()),
          () -> new PackIconWidget(pack.meta().icon(), PackEntry.PACK_ICON_SIZE), lines, this.buttonTexture,
          this.highlightedButtonTexture, install, List.of()));
    }

    private void init() {
      this.clearEntries();

      boolean active = this.buttonTexture == null || this.buttonTexture.equals(UNSELECT_TEXTURE);
      for (PackData pack : this.packs) {
        Extras extras = this.extras.apply(pack, active);
        List<Component> lines = List.of(
            Component.nullToEmpty(pack.name()),
            Component.literal(pack.id()).withStyle(ChatFormatting.GRAY),
            Component.translatable("custompaintings.packs.paintings", pack.paintings().size()),
            extras.status() != null ? extras.status() : Component.nullToEmpty(StringUtil.formatBytes(pack.fileSize())));
        Runnable transfer = this.transferAction == null ? null : () -> this.transferAction.accept(pack);
        this.addEntry(PackEntry.factory(
            this.client.font,
            Component.nullToEmpty(pack.name()),
            () -> SpriteWidget.create(ClientPaintingRegistry.getInstance().getPackIcon(pack.id())),
            lines,
            this.buttonTexture,
            this.highlightedButtonTexture,
            transfer,
            extras.actions()
        ));
      }
      this.appendix.accept(this);

      this.arrangeElements();
    }

    private static abstract class Entry extends NarratableEntryListWidget.Entry {
      protected Entry(int index, int left, int top, int width, int contentHeight) {
        super(index, left, top, width, contentHeight);
      }
    }

    /** A heading or a note between packs; it can't be selected. */
    private static class TextEntry extends Entry {
      private final Component text;

      protected TextEntry(int index, int left, int top, int width, Font font, Component text, boolean heading) {
        super(index, left, top, width, heading ? font.lineHeight : lines(font, text, width) * font.lineHeight);
        this.text = text;
        LabelWidget label = LabelWidget.builder(font, heading ? text.copy().withColor(HEADING_COLOR) : text)
            .alignTextLeft()
            .alignTextCenterY()
            .overflowBehavior(heading ? LabelWidget.OverflowBehavior.SCROLL : LabelWidget.OverflowBehavior.WRAP)
            .hideBackground()
            .showShadow()
            .build();
        this.addLayout(LinearLayoutWidget.horizontal(), (self) -> {
          self.setPositionAndDimensions(this.getContentLeft(), this.getContentTop(), this.getContentWidth(),
              this.getContentHeight());
          label.setSize(self.getWidth(), self.getHeight());
        }).add(label);
        this.addDrawable(label);
      }

      private static int lines(Font font, Component text, int width) {
        int contentWidth = width - DEFAULT_MARGIN.left() - DEFAULT_MARGIN.right();
        return Math.max(1, font.split(text, Math.max(1, contentWidth)).size());
      }

      public static FlowListWidget.EntryFactory<TextEntry> factory(Font font, Component text, boolean heading) {
        return (index, left, top, width) -> new TextEntry(index, left, top, width, font, text, heading);
      }

      @Override
      public Component getNarration() {
        return this.text;
      }

      @Override
      public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        return false;
      }

      @Override
      protected void renderHoverBackground(GuiGraphicsExtractor context) {
      }

      @Override
      protected void renderHoverHighlight(GuiGraphicsExtractor context) {
      }
    }

    private static class PackEntry extends Entry {
      private static final int HEIGHT = 40;
      private static final int PACK_ICON_SIZE = 32;

      private final Component narration;
      private final Identifier buttonTexture;
      private final Identifier highlightedButtonTexture;
      private final Runnable transferAction;
      private final List<AbstractWidget> actions;
      private final AbstractWidget icon;
      private final DrawableWidget button;

      protected PackEntry(
          int index,
          int left,
          int top,
          int width,
          Font textRenderer,
          Component narration,
          Supplier<AbstractWidget> icon,
          List<Component> lines,
          Identifier buttonTexture,
          Identifier highlightedButtonTexture,
          Runnable transferAction,
          List<AbstractWidget> actions
      ) {
        super(index, left, top, width, HEIGHT);

        this.narration = narration;
        this.buttonTexture = buttonTexture;
        this.highlightedButtonTexture = highlightedButtonTexture;
        this.transferAction = transferAction;
        this.actions = actions;

        LinearLayoutWidget layout = this.addLayout(
            LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlign(Alignment.CENTER),
            (self) -> {
              self.setPositionAndDimensions(
                  this.getContentLeft(),
                  this.getContentTop(),
                  this.getContentWidth(),
                  this.getContentHeight()
              );
            }
        );

        this.icon = layout.add(icon.get(), (parent, self) -> {
          self.setSize(PACK_ICON_SIZE, PACK_ICON_SIZE);
        });

        layout.add(FillerWidget.empty());

        LinearLayoutWidget textSection = LinearLayoutWidget.vertical().spacing(GuiUtil.PADDING / 2);
        for (Component line : lines) {
          textSection.add(
              LabelWidget.builder(textRenderer, line)
                  .alignTextLeft()
                  .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
                  .hideBackground()
                  .showShadow()
                  .build(), (parent, self) -> self.setWidth(parent.getWidth())
          );
        }
        layout.add(
            textSection, (parent, self) -> {
              int textSectionWidth = this.getContentWidth();
              textSectionWidth -= (parent.getChildren().size() - 1) * parent.getSpacing();
              for (LayoutElement widget : parent.getChildren()) {
                if (widget != self) {
                  textSectionWidth -= widget.getWidth();
                }
              }
              self.setWidth(textSectionWidth);
            }
        );
        actions.forEach(layout::add);

        layout.visitWidgets(this::addDrawable);

        if (this.transferAction == null) {
          this.button = null;
          return;
        }

        this.button = this.addDrawable(new DrawableWidget() {
          @Override
          protected void extractWidgetRenderState(
              @NotNull GuiGraphicsExtractor context,
              int mouseX,
              int mouseY,
              float delta
          ) {
            PackEntry that = PackEntry.this;
            if (!that.isMouseOver(mouseX, mouseY) && !that.isFocused()) {
              return;
            }

            Identifier buttonTexture = this.isHovered() ? that.highlightedButtonTexture : that.buttonTexture;
            context.fill(this.getX(), this.getY(), this.getRight(), this.getBottom(), -1601138544);
            context.blitSprite(
                RenderPipelines.GUI_TEXTURED,
                buttonTexture,
                this.getX(),
                this.getY(),
                this.getWidth(),
                this.getHeight(),
                -1
            );
          }

          @Override
          public void onClick(@NotNull MouseButtonEvent click, boolean doubled) {
            PackEntry.this.transferAction.run();
          }

          // Trove's drawables never take the mouse; this one is the row's select arrow, so it must.
          @Override
          public boolean isMouseOver(double mouseX, double mouseY) {
            return this.visible && mouseX >= this.getX() && mouseY >= this.getY() && mouseX < this.getRight()
                && mouseY < this.getBottom();
          }

          @Override
          protected boolean isValidClickButton(MouseButtonInfo input) {
            return input.button() == InputConstants.MOUSE_BUTTON_LEFT;
          }
        });
      }

      public static FlowListWidget.EntryFactory<PackEntry> factory(
          Font textRenderer,
          Component narration,
          Supplier<AbstractWidget> icon,
          List<Component> lines,
          Identifier buttonTexture,
          Identifier highlightedButtonTexture,
          Runnable transferAction,
          List<AbstractWidget> actions
      ) {
        return (index, left, top, width) -> new PackEntry(
            index,
            left,
            top,
            width,
            textRenderer,
            narration,
            icon,
            lines,
            buttonTexture,
            highlightedButtonTexture,
            transferAction,
            actions
        );
      }

      @Override
      public Component getNarration() {
        return this.narration;
      }

      @Override
      public void arrangeElements() {
        super.arrangeElements();
        if (this.button != null) {
          this.button.setRectangle(this.icon.getWidth(), this.icon.getHeight(), this.icon.getX(), this.icon.getY());
        }
      }

      // The row's own buttons aren't children the list knows about, so clicks reach them from here.
      @Override
      public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        for (AbstractWidget action : this.actions) {
          if (action.isMouseOver(click.x(), click.y())) {
            action.mouseClicked(click, doubled);
            return true;
          }
        }
        if (this.button != null) {
          this.button.mouseClicked(click, doubled);
        }
        return true;
      }
    }
  }
}
