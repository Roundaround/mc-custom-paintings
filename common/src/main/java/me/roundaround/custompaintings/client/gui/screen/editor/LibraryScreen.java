package me.roundaround.custompaintings.client.gui.screen.editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.Blaze3D;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.client.gui.widget.VersionStamp;
import me.roundaround.custompaintings.resource.ResourceUtil;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.resource.legacy.LegacyPackConvertResult;
import me.roundaround.custompaintings.resource.legacy.LegacyPackConverter;
import me.roundaround.custompaintings.resource.library.PackIds;
import me.roundaround.custompaintings.resource.library.PackInstaller;
import me.roundaround.custompaintings.resource.library.PackLibrary;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.Axis;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Util;

/**
 * The packs in {@code paintingpacks/}, shared by every world through copies: add them by dropping, install
 * them into worlds, edit, delete or create them. A legacy pack is converted in place before it can be
 * installed.
 */
public class LibraryScreen extends EditorScreen {
  private static final String KEY = "custompaintings.library.";
  private static final int MUTED_COLOR = 0xFFBDBDBD;
  private static final int BUTTON_WIDTH = 120;
  private static final String NEW_PACK_ID = "my_paintings";

  private record Added(int count, @Nullable String failure) {
  }

  private final EditorTextures.Holder icons = new EditorTextures.Holder();
  private final Path dir = PackLibrary.dir();
  private @Nullable List<PackLibrary.LibraryPack> packs;
  private @Nullable HashMap<String, Integer> worldCounts;
  private @Nullable Path selectedPath;
  private boolean busy = false;
  private int scans = 0;

  private ThreeSectionLayoutWidget layout;
  private StartScreen.PackList list;
  private Button installButton;
  private Button createButton;
  private Button editButton;
  private Button deleteButton;

  public LibraryScreen(@NotNull ScreenParent parent, @NotNull Minecraft minecraft) {
    super(Component.translatable(KEY + "title"), parent, minecraft);
  }

  @Override
  public void added() {
    super.added();
    this.icons.hold(this.allIcons());
    this.scan();
  }

  @Override
  public void removed() {
    super.removed();
    this.icons.close();
  }

  @Override
  protected void init() {
    this.installButton = null;
    this.layout = new ThreeSectionLayoutWidget(this, GuiUtil.DEFAULT_HEADER_FOOTER_HEIGHT,
        GuiUtil.DEFAULT_HEADER_FOOTER_HEIGHT + Button.DEFAULT_HEIGHT + GuiUtil.PADDING);
    this.layout.addHeader(this.font, this.title);
    this.layout.addHeader(LabelWidget.builder(this.font, Component.translatable(KEY + "drop"))
        .hideBackground()
        .showShadow()
        .build());

    this.list = this.layout.addBody(new StartScreen.PackList(this.minecraft, this.layout, this::onSelect));
    this.fillList();

    this.layout.getFooter().flowAxis(Axis.VERTICAL).spacing(GuiUtil.PADDING);
    LinearLayoutWidget top = this.layout.addFooter(LinearLayoutWidget.horizontal().spacing(2 * GuiUtil.PADDING));
    Button install = top.add(this.button(Component.translatable(KEY + "install"), this::installOrConvert));
    this.createButton = top.add(this.button(Component.translatable(KEY + "create"), this::create));
    this.editButton = top.add(this.button(Component.translatable(KEY + "edit"), this::editSelected));
    LinearLayoutWidget bottom = this.layout.addFooter(LinearLayoutWidget.horizontal().spacing(2 * GuiUtil.PADDING));
    this.deleteButton = bottom.add(this.button(Component.translatable(KEY + "delete"), this::confirmDelete));
    bottom.add(this.button(Component.translatable(KEY + "openFolder"), this::openFolder));
    bottom.add(this.button(CommonComponents.GUI_DONE, this::onClose));
    this.installButton = install;
    VersionStamp.create(this.font, this.layout);

    this.layout.visitWidgets(this::addRenderableWidget);
    this.repositionElements();
    this.updateButtons();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.layout.arrangeElements();
    }
  }

  @Override
  public void onFilesDrop(List<Path> paths) {
    if (this.busy || paths.isEmpty()) {
      return;
    }
    List<Path> packs = paths.stream().filter(ResourceUtil::isPaintingPack).toList();
    if (packs.isEmpty()) {
      List<Path> images = paths.stream().filter(PaintingImporter::isImage).toList();
      if (!images.isEmpty()) {
        PackScreen screen = this.newPackScreen();
        this.minecraft.gui.setScreen(screen);
        screen.addImages(images);
      }
      return;
    }
    this.confirmAdd(packs);
  }

  public StartScreen.PackList getList() {
    return this.list;
  }

  private void fillList() {
    if (this.packs == null) {
      this.list.addEntry(StartScreen.MessageEntry.factory(this.font, this.muted(Component.translatable(KEY + "reading"))));
    } else if (this.packs.isEmpty()) {
      this.list.addEntry(StartScreen.MessageEntry.factory(this.font, this.muted(Component.translatable(KEY + "empty"))));
    } else {
      this.packs.forEach(this::addPack);
    }

    StartScreen.PackEntry selected = this.selectedPath == null ? null : this.list.find(this.selectedPath);
    if (selected != null) {
      this.list.setSelected(selected);
    } else {
      this.selectedPath = null;
    }
  }

  private void addPack(PackLibrary.LibraryPack pack) {
    String name = pack.legacy() ? Component.translatable(KEY + "legacyName", pack.name()).getString() : pack.name();
    int paintings = pack.pack().paintings().size();
    StartScreen.PackInfo info = new StartScreen.PackInfo(pack.path(), name, pack.id(), paintings,
        pack.meta().icon(), false);
    this.list.addEntry(StartScreen.PackEntry.factory(this.font, info, pack.fileName(),
        (where) -> this.detail(pack, where, paintings), this::editSelected));
  }

  private Component detail(PackLibrary.LibraryPack pack, String where, int paintings) {
    MutableComponent text = Component.literal(where).append(" · ");
    if (pack.legacy()) {
      return this.muted(text.append(Component.translatable(KEY + "detail.legacy")));
    }
    text.append(paintings == 1
        ? Component.translatable(KEY + "detail.paintings.one")
        : Component.translatable(KEY + "detail.paintings", paintings));
    if (this.worldCounts != null) {
      int worlds = this.worldCounts.getOrDefault(pack.id(), 0);
      text.append(" · ").append(switch (worlds) {
        case 0 -> Component.translatable(KEY + "detail.worlds.none");
        case 1 -> Component.translatable(KEY + "detail.worlds.one");
        default -> Component.translatable(KEY + "detail.worlds", worlds);
      });
    }
    String twin = this.sameId(pack);
    if (twin != null) {
      text.append(" · ").append(Component.translatable(KEY + "detail.sameId", twin).withColor(IssueMarks.WARNING_COLOR));
    }
    return this.muted(text);
  }

  private @Nullable String sameId(PackLibrary.LibraryPack pack) {
    if (this.packs == null || pack.id().isEmpty()) {
      return null;
    }
    return this.packs.stream()
        .filter((other) -> other != pack && !other.legacy() && other.id().equals(pack.id()))
        .map(PackLibrary.LibraryPack::fileName)
        .findFirst()
        .orElse(null);
  }

  private void onSelect(@Nullable StartScreen.PackEntry entry) {
    this.selectedPath = entry == null ? null : entry.getPack().path();
    this.updateButtons();
  }

  private @Nullable PackLibrary.LibraryPack selected() {
    if (this.packs == null || this.selectedPath == null) {
      return null;
    }
    return this.packs.stream().filter((pack) -> pack.path().equals(this.selectedPath)).findFirst().orElse(null);
  }

  private void updateButtons() {
    if (this.installButton == null) {
      return;
    }
    PackLibrary.LibraryPack selected = this.selected();
    boolean legacy = selected != null && selected.legacy();
    this.installButton.setMessage(Component.translatable(legacy ? KEY + "convert" : KEY + "install"));
    this.installButton.active = !this.busy && selected != null;
    this.createButton.active = !this.busy;
    this.editButton.active = !this.busy && selected != null;
    this.deleteButton.active = !this.busy && selected != null;
  }

  private void scan() {
    int scan = ++this.scans;
    CompletableFuture.supplyAsync(() -> PackLibrary.scan(this.dir), Util.ioPool())
        .whenCompleteAsync((packs, error) -> {
          if (scan != this.scans) {
            return;
          }
          if (error != null) {
            CustomPaintingsMod.LOGGER.warn("Couldn't read the pack library", error);
          }
          this.packs = error != null ? List.of() : packs;
          this.refresh();
          this.countWorlds(scan);
        }, this.minecraft);
  }

  private void countWorlds(int scan) {
    SaveList.load(this.minecraft)
        .thenApplyAsync((worlds) -> PackIds.countFolders(SaveList.packsDirs(worlds)), Util.ioPool())
        .whenCompleteAsync((counts, error) -> {
          if (scan != this.scans) {
            return;
          }
          if (error != null) {
            CustomPaintingsMod.LOGGER.warn("Couldn't count the worlds that have library packs", rootCause(error));
            return;
          }
          this.worldCounts = counts;
          this.refresh();
        }, this.minecraft);
  }

  private void refresh() {
    if (this.minecraft.gui.screen() == this) {
      this.icons.hold(this.allIcons());
      if (this.layout != null) {
        this.rebuildWidgets();
      }
    }
  }

  private List<Image> allIcons() {
    return this.packs == null
        ? List.of()
        : this.packs.stream().map((pack) -> pack.meta().icon()).filter(Objects::nonNull).toList();
  }

  private void installOrConvert() {
    PackLibrary.LibraryPack selected = this.selected();
    if (this.busy || selected == null) {
      return;
    }
    if (selected.legacy()) {
      this.confirmConvert(selected);
      return;
    }
    this.minecraft.gui.setScreen(new InstallScreen(new ScreenParent(this), this.minecraft, selected));
  }

  private void confirmConvert(PackLibrary.LibraryPack pack) {
    boolean zip = !Files.isDirectory(pack.path());
    Path target = zip ? pack.path() : PackInstaller.freePath(this.dir, pack.fileName() + ".zip", false);
    String backup = zip
        ? PackWriter.backupPath(pack.path()).getFileName().toString()
        : pack.fileName() + PackWriter.BACKUP_SUFFIX;
    int missing;
    try {
      missing = PackReader.countMissingImages(pack.meta());
    } catch (IOException e) {
      missing = 0;
    }
    EditorConfirmScreen confirm = new EditorConfirmScreen(
        (confirmed) -> {
          this.minecraft.gui.setScreen(this);
          if (confirmed) {
            this.convert(pack, target);
          }
        },
        Component.translatable(KEY + "convert.title", pack.name()),
        Component.translatable(KEY + "convert.body", target.getFileName().toString(), backup),
        Component.translatable(KEY + "convert.confirm"),
        CommonComponents.GUI_CANCEL);
    if (missing > 0) {
      confirm.details((missing == 1
          ? Component.translatable(KEY + "convert.missing.one")
          : Component.translatable(KEY + "convert.missing", missing)).withColor(IssueMarks.WARNING_COLOR));
    }
    this.minecraft.gui.setScreen(confirm);
  }

  private void convert(PackLibrary.LibraryPack pack, Path target) {
    this.setBusy(true);
    CompletableFuture.supplyAsync(() -> {
      try {
        LegacyPackConvertResult result = LegacyPackConverter.convert(pack.path(), target);
        if (!target.equals(pack.path())) {
          PackWriter.retire(pack.path());
        }
        return result;
      } catch (IOException e) {
        throw new CompletionException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((result, error) -> {
      this.setBusy(false);
      if (error != null) {
        Throwable cause = rootCause(error);
        CustomPaintingsMod.LOGGER.warn("Failed to convert legacy pack {}", pack.path(), cause);
        EditorToasts.convertFailed(this.minecraft, pack.fileName(), String.valueOf(cause.getMessage()));
      } else {
        EditorToasts.converted(this.minecraft, pack.fileName(), result.target().getFileName().toString(),
            result.skippedPaintings().size());
        this.selectedPath = result.target().toAbsolutePath().normalize();
      }
      this.scan();
    }, this.minecraft);
  }

  private void create() {
    if (!this.busy) {
      this.minecraft.gui.setScreen(this.newPackScreen());
    }
  }

  /** A new pack named my_paintings, or my_paintings_2 and so on when the library already has one. */
  private PackScreen newPackScreen() {
    Set<String> taken = this.packs == null
        ? Set.of()
        : this.packs.stream()
            .flatMap((pack) -> Stream.of(pack.id(), stripZip(pack.fileName())))
            .collect(Collectors.toSet());
    String id = PaintingNames.unique(NEW_PACK_ID, taken);
    String name = Component.translatable("custompaintings.editor.start.newName").getString();
    if (!id.equals(NEW_PACK_ID)) {
      name = name + " " + id.substring(NEW_PACK_ID.length() + 1);
    }
    return new PackScreen(new ScreenParent(this), this.minecraft, PackData.create(id, name), null).saveIn(this.dir);
  }

  private void editSelected() {
    PackLibrary.LibraryPack selected = this.selected();
    if (this.busy || selected == null) {
      return;
    }
    Path path = selected.path();
    this.setBusy(true);
    CompletableFuture.supplyAsync(() -> {
      try {
        return PackLoader.load(path);
      } catch (IOException e) {
        throw new CompletionException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((loaded, error) -> {
      this.setBusy(false);
      if (this.minecraft.gui.screen() != this) {
        return;
      }
      if (error != null) {
        Throwable cause = rootCause(error);
        CustomPaintingsMod.LOGGER.warn("Failed to open pack {}", path, cause);
        EditorToasts.openFailed(this.minecraft, selected.fileName(), String.valueOf(cause.getMessage()));
        return;
      }
      PackScreen screen = new PackScreen(new ScreenParent(this), this.minecraft, loaded.pack(), loaded.location());
      if (selected.legacy()) {
        screen.saveIn(this.dir);
      } else {
        EditorFiles.addRecent(path);
      }
      this.minecraft.gui.setScreen(screen);
    }, this.minecraft);
  }

  private void confirmDelete() {
    PackLibrary.LibraryPack selected = this.selected();
    if (this.busy || selected == null) {
      return;
    }
    this.minecraft.gui.setScreen(new EditorConfirmScreen(
        (confirmed) -> {
          this.minecraft.gui.setScreen(this);
          if (confirmed) {
            this.delete(selected);
          }
        },
        Component.translatable(KEY + "delete.title", selected.name()),
        Component.translatable(KEY + "delete.body", selected.fileName()),
        Component.translatable(KEY + "delete.confirm"),
        CommonComponents.GUI_CANCEL));
  }

  private void delete(PackLibrary.LibraryPack pack) {
    this.setBusy(true);
    CompletableFuture.runAsync(() -> {
      try {
        PackWriter.delete(pack.path());
      } catch (IOException e) {
        throw new CompletionException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((ignored, error) -> {
      this.setBusy(false);
      if (error != null) {
        Throwable cause = rootCause(error);
        CustomPaintingsMod.LOGGER.warn("Couldn't delete {}", pack.path(), cause);
        EditorToasts.libraryFailed(this.minecraft, Component.translatable(KEY + "delete.failed", pack.fileName()),
            String.valueOf(cause.getMessage()));
      } else {
        EditorToasts.deletedFromLibrary(this.minecraft, pack.name());
      }
      this.selectedPath = null;
      this.scan();
    }, this.minecraft);
  }

  /** Asks once for every dropped pack, naming the library packs they replace because they share an ID. */
  private void confirmAdd(List<Path> sources) {
    ArrayList<String> replacing = new ArrayList<>();
    for (Path source : sources) {
      try {
        String id = PackReader.readPack(source).id();
        if (id == null || id.isBlank()) {
          continue;
        }
        PackInstaller.plan(source, id, this.dir)
            .replaced()
            .forEach((path) -> replacing.add(path.getFileName().toString()));
      } catch (IOException e) {
        CustomPaintingsMod.LOGGER.warn("Couldn't read dropped pack {}", source, e);
      }
    }
    String files = sources.stream().map((path) -> path.getFileName().toString()).collect(Collectors.joining(", "));
    EditorConfirmScreen confirm = new EditorConfirmScreen(
        (confirmed) -> {
          this.minecraft.gui.setScreen(this);
          if (confirmed) {
            this.add(sources);
          }
        },
        Component.translatable(KEY + "add.title"),
        Component.literal(files),
        Component.translatable(KEY + "add.confirm"),
        CommonComponents.GUI_CANCEL);
    if (!replacing.isEmpty()) {
      confirm.details(Component.translatable(KEY + "add.replaces", String.join(", ", replacing))
          .withColor(IssueMarks.WARNING_COLOR));
    }
    this.minecraft.gui.setScreen(confirm);
  }

  private void add(List<Path> sources) {
    this.setBusy(true);
    CompletableFuture.supplyAsync(() -> {
      int added = 0;
      String failure = null;
      for (Path source : sources) {
        try {
          PackInstaller.place(source, this.dir);
          added++;
        } catch (Exception e) {
          CustomPaintingsMod.LOGGER.warn("Couldn't add {} to the pack library", source, e);
          failure = source.getFileName() + ": " + e.getMessage();
        }
      }
      return new Added(added, failure);
    }, Util.ioPool()).whenCompleteAsync((result, error) -> {
      this.setBusy(false);
      if (result.count() > 0) {
        EditorToasts.addedToLibrary(this.minecraft, result.count());
      }
      if (result.failure() != null) {
        EditorToasts.libraryFailed(this.minecraft, Component.translatable(KEY + "add.failed"), result.failure());
      }
      this.scan();
    }, this.minecraft);
  }

  private void openFolder() {
    try {
      Files.createDirectories(this.dir);
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't create {}", this.dir, e);
      return;
    }
    Blaze3D.openUri(this.dir.toUri());
  }

  private void setBusy(boolean busy) {
    this.busy = busy;
    this.updateButtons();
  }

  private Component muted(Component text) {
    return text.copy().withColor(MUTED_COLOR);
  }

  private Button button(Component label, Runnable onPress) {
    return Button.builder(label, (b) -> onPress.run()).width(BUTTON_WIDTH).build();
  }

  private static String stripZip(String fileName) {
    return fileName.toLowerCase(Locale.ROOT).endsWith(".zip") ? fileName.substring(0, fileName.length() - 4) : fileName;
  }
}
