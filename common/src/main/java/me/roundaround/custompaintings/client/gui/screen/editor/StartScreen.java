package me.roundaround.custompaintings.client.gui.screen.editor;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.client.gui.widget.VersionStamp;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.Metadata;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.legacy.LegacyPackConverter;
import me.roundaround.custompaintings.resource.library.PackLibrary;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.Axis;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.NarratableEntryListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.util.PathAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.navigation.ScreenDirection;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * The way into a pack, laid out like Select World: one list of the packs you can open (this world's,
 * then recent ones), with Edit Selected, Create New, Browse… and Done under it. Packs are read on a
 * worker thread.
 */
public class StartScreen extends EditorScreen {
  private static final int MUTED_COLOR = 0xFFBDBDBD;
  private static final int HEADING_COLOR = 0xFFFFD65A;
  private static final int MISSING_COLOR = 0xFF808080;
  private static final int BUTTON_WIDTH = 150;
  private static final String NEW_PACK_ID = "my_paintings";

  /** A pack the list can open. Paintings is -1 when the pack couldn't be read. */
  public record PackInfo(Path path, String name, @Nullable String id, int paintings, @Nullable Image icon,
                         boolean missing) {
  }

  private record Scan(@Nullable List<PackInfo> world, List<PackInfo> library, List<PackInfo> recent) {
  }

  private final EditorTextures.Holder icons = new EditorTextures.Holder();
  private ThreeSectionLayoutWidget layout;
  private PackList list;
  private Button primaryButton;
  private Button createButton;
  private Button browseButton;
  private boolean built = false;
  private @Nullable List<PackInfo> worldPacks;
  private @Nullable List<PackInfo> libraryPacks;
  private @Nullable List<PackInfo> recentPacks;
  private int legacyPacks = 0;
  private @Nullable String opening;
  private @Nullable Path selectedPath;

  public StartScreen(@NotNull ScreenParent parent, @NotNull Minecraft minecraft) {
    super(Component.translatable("custompaintings.editor.zero.title"), parent, minecraft);
  }

  @Override
  public void added() {
    super.added();
    this.icons.hold(this.allIcons());
    if (this.built) {
      this.rebuildWidgets();
    }
    this.scanPacks();
    this.scanLegacyPacks();
  }

  @Override
  public void removed() {
    super.removed();
    this.icons.close();
  }

  @Override
  protected void init() {
    this.built = true;
    this.primaryButton = null;
    this.layout = new ThreeSectionLayoutWidget(this, GuiUtil.DEFAULT_HEADER_FOOTER_HEIGHT,
        GuiUtil.DEFAULT_HEADER_FOOTER_HEIGHT + Button.DEFAULT_HEIGHT + GuiUtil.PADDING);
    this.layout.addHeader(this.font, this.title);
    this.layout.addHeader(LabelWidget.builder(this.font, this.opening == null
            ? this.text("drop")
            : Component.translatable("custompaintings.editor.start.opening", this.opening))
        .hideBackground()
        .showShadow()
        .build());

    this.list = this.layout.addBody(new PackList(this.minecraft, this.layout, this::onSelect));
    this.fillList();

    this.layout.getFooter().flowAxis(Axis.VERTICAL).spacing(GuiUtil.PADDING);
    LinearLayoutWidget top = this.layout.addFooter(LinearLayoutWidget.horizontal().spacing(2 * GuiUtil.PADDING));
    Button primary = top.add(this.button(this.text("button.editSelected"), this::pressPrimary));
    this.createButton = top.add(this.button(this.text("button.createNew"), this::newPack));
    LinearLayoutWidget bottom = this.layout.addFooter(LinearLayoutWidget.horizontal().spacing(2 * GuiUtil.PADDING));
    this.browseButton = bottom.add(this.button(this.text("button.browse"), () -> FileDialogs.openPack(this::open)));
    bottom.add(Button.builder(CommonComponents.GUI_DONE, this::done).width(BUTTON_WIDTH).build());
    this.primaryButton = primary;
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
    if (this.opening != null || paths.isEmpty()) {
      return;
    }
    if (paths.stream().anyMatch(PaintingImporter::isImage)) {
      PackScreen screen = this.newPackScreen();
      this.minecraft.gui.setScreen(screen);
      screen.addImages(paths);
      return;
    }
    this.open(paths.getFirst());
  }

  public PackList getList() {
    return this.list;
  }

  private void fillList() {
    if (this.legacyPacks > 0) {
      this.list.addEntry(NoticeEntry.factory(this.font,
          (this.legacyPacks == 1
              ? Component.translatable("custompaintings.editor.start.legacy.found.one")
              : Component.translatable("custompaintings.editor.start.legacy.found", this.legacyPacks))
              .withColor(HEADING_COLOR),
          Button.builder(this.text("button.legacy.convert"),
                  (button) -> this.minecraft.gui.setScreen(new LegacyPacksScreen(new ScreenParent(this), this.minecraft)))
              .width(80)
              .build()));
    }

    boolean inWorld = EditorFiles.worldPacksDir(this.minecraft) != null;
    if (inWorld) {
      this.list.addEntry(HeadingEntry.factory(this.font, this.text("world").copy().withColor(HEADING_COLOR)));
      if (this.worldPacks == null) {
        this.list.addEntry(MessageEntry.factory(this.font, this.muted(this.text("reading"))));
      } else if (this.worldPacks.isEmpty()) {
        this.list.addEntry(MessageEntry.factory(this.font, this.muted(this.text("world.empty"))));
      } else {
        this.worldPacks.forEach((pack) -> this.addPack(pack, pack.path().getFileName().toString()));
      }
    }

    boolean hasLibrary = this.libraryPacks != null && !this.libraryPacks.isEmpty();
    if (hasLibrary) {
      this.list.addEntry(HeadingEntry.factory(this.font, this.text("library").copy().withColor(HEADING_COLOR)));
      this.libraryPacks.forEach((pack) -> this.addPack(pack, pack.path().getFileName().toString()));
    }

    if (this.recentPacks != null && !this.recentPacks.isEmpty()) {
      this.list.addEntry(HeadingEntry.factory(this.font, this.text("recent").copy().withColor(HEADING_COLOR)));
      Path gameDir = PathAccessor.get().getGameDir();
      Path home = Path.of(System.getProperty("user.home"));
      this.recentPacks.forEach((pack) -> this.addPack(pack, PathDisplay.relative(pack.path(), gameDir, home)));
    } else if (!inWorld && !hasLibrary) {
      this.list.addEntry(MessageEntry.factory(this.font,
          this.muted(this.text(this.recentPacks == null ? "reading" : "empty"))));
    }

    PackEntry selected = this.selectedPath == null ? null : this.list.find(this.selectedPath);
    if (selected != null) {
      this.list.setSelected(selected);
    } else {
      this.selectedPath = null;
    }
  }

  private void addPack(PackInfo pack, String where) {
    Function<String, Component> detail;
    if (pack.missing()) {
      detail = (path) -> Component.translatable("custompaintings.editor.start.recent.missing", path)
          .withColor(MISSING_COLOR);
    } else if (pack.paintings() < 0) {
      detail = (path) -> this.muted(Component.literal(path));
    } else if (pack.paintings() == 1) {
      detail = (path) -> this.muted(Component.translatable("custompaintings.editor.start.world.detail.one", path));
    } else {
      detail = (path) -> this.muted(
          Component.translatable("custompaintings.editor.start.world.detail", path, pack.paintings()));
    }
    this.list.addEntry(PackEntry.factory(this.font, pack, where, detail, () -> this.open(pack.path())));
  }

  private void onSelect(@Nullable PackEntry entry) {
    this.selectedPath = entry == null ? null : entry.getPack().path();
    this.updateButtons();
  }

  private @Nullable PackEntry selectedEntry() {
    return this.list != null && this.list.getSelected() instanceof PackEntry entry ? entry : null;
  }

  private void updateButtons() {
    if (this.primaryButton == null) {
      return;
    }
    PackEntry selected = this.selectedEntry();
    boolean idle = this.opening == null;
    boolean missing = selected != null && selected.getPack().missing();
    this.primaryButton.setMessage(this.text(missing ? "button.removeFromList" : "button.editSelected"));
    this.primaryButton.active = idle && selected != null;
    this.createButton.active = idle;
    this.browseButton.active = idle;
  }

  private void pressPrimary() {
    PackEntry selected = this.selectedEntry();
    if (selected == null) {
      return;
    }
    Path path = selected.getPack().path();
    if (!selected.getPack().missing()) {
      this.open(path);
      return;
    }
    EditorFiles.removeRecent(path);
    if (this.recentPacks != null) {
      this.recentPacks = this.recentPacks.stream().filter((pack) -> !pack.path().equals(path)).toList();
    }
    this.selectedPath = null;
    this.rebuildWidgets();
  }

  private void newPack() {
    if (this.opening == null) {
      this.minecraft.gui.setScreen(this.newPackScreen());
    }
  }

  /** A new pack named my_paintings, or my_paintings_2 and so on when this world already has one. */
  private PackScreen newPackScreen() {
    Set<String> taken = this.worldPacks == null
        ? Set.of()
        : this.worldPacks.stream()
            .flatMap((pack) -> Stream.of(pack.id(), stripZip(pack.path().getFileName().toString())))
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    String id = PaintingNames.unique(NEW_PACK_ID, taken);
    String name = Component.translatable("custompaintings.editor.start.newName").getString();
    if (!id.equals(NEW_PACK_ID)) {
      name = name + " " + id.substring(NEW_PACK_ID.length() + 1);
    }
    return new PackScreen(new ScreenParent(this), this.minecraft, PackData.create(id, name), null);
  }

  private void open(Path chosen) {
    if (this.opening != null) {
      return;
    }
    Path path = PackLoader.packRoot(chosen);
    String fileName = path.getFileName().toString();
    this.opening = fileName;
    this.rebuildWidgets();

    CompletableFuture.supplyAsync(() -> {
      try {
        return PackLoader.load(path);
      } catch (Exception e) {
        throw new RuntimeException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((loaded, error) -> {
      this.opening = null;
      if (this.minecraft.gui.screen() != this) {
        return;
      }
      if (error != null) {
        Throwable cause = error;
        while (cause.getCause() != null && (cause instanceof RuntimeException || cause.getMessage() == null)) {
          cause = cause.getCause();
        }
        CustomPaintingsMod.LOGGER.warn("Failed to open pack {}", path, cause);
        EditorToasts.openFailed(this.minecraft, fileName, String.valueOf(cause.getMessage()));
        this.rebuildWidgets();
        return;
      }
      EditorFiles.addRecent(path);
      this.minecraft.gui.setScreen(
          new PackScreen(new ScreenParent(this), this.minecraft, loaded.pack(), loaded.location()));
    }, this.minecraft);
  }

  private void scanPacks() {
    Path worldDir = EditorFiles.worldPacksDir(this.minecraft);
    Path libraryDir = PackLibrary.dir();
    List<Path> recent = EditorFiles.recentPacks();
    CompletableFuture.supplyAsync(
        () -> new Scan(worldDir == null ? null : readWorldPacks(worldDir), readWorldPacks(libraryDir),
            readRecentPacks(recent, worldDir, libraryDir)),
        Util.ioPool()).thenAcceptAsync((scan) -> {
      this.worldPacks = scan.world();
      this.libraryPacks = scan.library();
      this.recentPacks = scan.recent();
      if (this.minecraft.gui.screen() == this) {
        this.icons.hold(this.allIcons());
        if (this.built) {
          this.rebuildWidgets();
        }
      }
    }, this.minecraft);
  }

  private List<Image> allIcons() {
    return Stream.of(this.worldPacks, this.libraryPacks, this.recentPacks)
        .filter(Objects::nonNull)
        .flatMap(List::stream)
        .map(PackInfo::icon)
        .filter(Objects::nonNull)
        .toList();
  }

  private static List<PackInfo> readWorldPacks(Path dir) {
    ArrayList<PackInfo> packs = new ArrayList<>();
    if (!Files.isDirectory(dir)) {
      return packs;
    }
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
      for (Path path : stream) {
        if (!PackReader.isPackCandidate(path)) {
          continue;
        }
        try {
          packs.add(read(path));
        } catch (Exception e) {
          CustomPaintingsMod.LOGGER.warn("Couldn't read pack {}", path, e);
        }
      }
    } catch (Exception e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't list packs in {}", dir, e);
    }
    packs.sort(Comparator.comparing(PackInfo::name, String.CASE_INSENSITIVE_ORDER));
    return packs;
  }

  /** Recent packs, leaving out any already listed under this world's packs or the library. */
  private static List<PackInfo> readRecentPacks(List<Path> paths, @Nullable Path worldDir, Path libraryDir) {
    ArrayList<PackInfo> packs = new ArrayList<>();
    for (Path path : paths) {
      Path parent = path.toAbsolutePath().normalize().getParent();
      if (libraryDir.equals(parent) || (worldDir != null && worldDir.equals(parent))) {
        continue;
      }
      String fileName = path.getFileName().toString();
      if (!Files.exists(path)) {
        packs.add(new PackInfo(path, fileName, null, -1, null, true));
        continue;
      }
      try {
        packs.add(read(path));
      } catch (Exception e) {
        CustomPaintingsMod.LOGGER.warn("Couldn't read recent pack {}", path, e);
        packs.add(new PackInfo(path, fileName, null, -1, null, false));
      }
    }
    return packs;
  }

  private static PackInfo read(Path path) throws Exception {
    Metadata metadata = PackReader.readForEditing(path);
    String name = metadata.pack().name();
    String id = metadata.pack().id();
    return new PackInfo(path, name == null || name.isBlank() ? Objects.requireNonNullElse(id, "") : name, id,
        metadata.pack().paintings().size(), metadata.icon(), false);
  }

  private void scanLegacyPacks() {
    LegacyPackConverter.checkForLegacyPacks(this.minecraft).thenAcceptAsync((metas) -> {
      int count = metas == null ? 0 : metas.size();
      if (count != this.legacyPacks) {
        this.legacyPacks = count;
        if (this.minecraft.gui.screen() == this && this.built) {
          this.rebuildWidgets();
        }
      }
    }, this.minecraft);
  }

  private Component text(String key) {
    return Component.translatable("custompaintings.editor.start." + key);
  }

  private Component muted(Component text) {
    return text.copy().withColor(MUTED_COLOR);
  }

  private Button button(Component label, Runnable onPress) {
    return Button.builder(label, (b) -> onPress.run()).width(BUTTON_WIDTH).build();
  }

  private static String stripZip(String fileName) {
    return fileName.toLowerCase().endsWith(".zip") ? fileName.substring(0, fileName.length() - 4) : fileName;
  }

  /** Packs with headings and notices between them; only the packs can be selected. */
  public static class PackList extends NarratableEntryListWidget<PackList.Entry> {
    private final Consumer<@Nullable PackEntry> onSelect;

    public PackList(Minecraft minecraft, ThreeSectionLayoutWidget layout, Consumer<@Nullable PackEntry> onSelect) {
      super(minecraft, layout);
      this.onSelect = onSelect;
      this.setShouldHighlightSelectionDuringHover(true);
    }

    @Override
    protected int getPreferredContentWidth() {
      return VANILLA_LIST_WIDTH_L;
    }

    @Override
    public void setSelected(Entry entry) {
      if (entry != null && !(entry instanceof PackEntry)) {
        return;
      }
      super.setSelected(entry);
      this.onSelect.accept((PackEntry) entry);
    }

    @Override
    protected Entry getNeighboringEntry(ScreenDirection direction, Predicate<Entry> predicate, Entry selected) {
      return super.getNeighboringEntry(direction, predicate.and((entry) -> entry instanceof PackEntry), selected);
    }

    public @Nullable PackEntry find(Path path) {
      return this.children()
          .stream()
          .filter((entry) -> entry instanceof PackEntry pack && pack.getPack().path().equals(path))
          .map(PackEntry.class::cast)
          .findFirst()
          .orElse(null);
    }

    public abstract static class Entry extends NarratableEntryListWidget.Entry {
      protected Entry(int index, int left, int top, int width, int contentHeight) {
        super(index, left, top, width, contentHeight);
      }
    }
  }

  /** A row with no hover or selection of its own. */
  abstract static class StaticEntry extends PackList.Entry {
    private final Component narration;

    protected StaticEntry(Component narration, int index, int left, int top, int width, int contentHeight) {
      super(index, left, top, width, contentHeight);
      this.narration = narration;
    }

    @Override
    public Component getNarration() {
      return this.narration;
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

    protected LabelWidget addLabel(Font font, Component text, LabelWidget.OverflowBehavior overflow, int right) {
      LabelWidget label = LabelWidget.builder(font, text)
          .alignTextLeft()
          .alignTextCenterY()
          .overflowBehavior(overflow)
          .hideBackground()
          .showShadow()
          .build();
      this.addLayout(LinearLayoutWidget.horizontal(), (self) -> {
        self.setPositionAndDimensions(this.getContentLeft(), this.getContentTop(), this.getContentWidth() - right,
            this.getContentHeight());
        label.setSize(self.getWidth(), self.getHeight());
      }).add(label);
      this.addDrawable(label);
      return label;
    }
  }

  static class HeadingEntry extends StaticEntry {
    HeadingEntry(Font font, Component text, int index, int left, int top, int width) {
      super(text, index, left, top, width, font.lineHeight);
      this.addLabel(font, text, LabelWidget.OverflowBehavior.SCROLL, 0);
    }

    static FlowListWidget.EntryFactory<HeadingEntry> factory(Font font, Component text) {
      return (index, left, top, width) -> new HeadingEntry(font, text, index, left, top, width);
    }
  }

  /** Wrapped text, for the list's empty and loading states. */
  static class MessageEntry extends StaticEntry {
    MessageEntry(Font font, Component text, int index, int left, int top, int width) {
      super(text, index, left, top, width, lines(font, text, width) * font.lineHeight);
      this.addLabel(font, text, LabelWidget.OverflowBehavior.WRAP, 0);
    }

    private static int lines(Font font, Component text, int width) {
      int contentWidth = width - DEFAULT_MARGIN.left() - DEFAULT_MARGIN.right();
      return Math.max(1, font.split(text, Math.max(1, contentWidth)).size());
    }

    static FlowListWidget.EntryFactory<MessageEntry> factory(Font font, Component text) {
      return (index, left, top, width) -> new MessageEntry(font, text, index, left, top, width);
    }
  }

  /** A line of text with a button, such as the legacy packs notice. */
  private static class NoticeEntry extends StaticEntry {
    private final Button button;

    NoticeEntry(Font font, Component text, Button button, int index, int left, int top, int width) {
      super(text, index, left, top, width, Button.DEFAULT_HEIGHT);
      this.button = button;
      this.addLabel(font, text, LabelWidget.OverflowBehavior.SCROLL, button.getWidth() + GuiUtil.PADDING);
      this.addLayout(LinearLayoutWidget.horizontal(), (self) -> {
        self.setPositionAndDimensions(this.getContentRight() - button.getWidth(), this.getContentTop(),
            button.getWidth(), this.getContentHeight());
        button.setPosition(self.getX(), self.getY());
      }).add(button);
      this.addDrawable(button);
    }

    // The button isn't a child the list knows about, so clicks reach it from here.
    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
      if (this.button.isMouseOver(click.x(), click.y())) {
        this.button.mouseClicked(click, doubled);
      }
      return false;
    }

    static FlowListWidget.EntryFactory<NoticeEntry> factory(Font font, Component text, Button button) {
      return (index, left, top, width) -> new NoticeEntry(font, text, button, index, left, top, width);
    }
  }

  /** A pack: its icon, name, and where it is with its painting count. */
  public static class PackEntry extends PackList.Entry {
    private static final int ICON_SIZE = 32;
    // Vanilla tooltips wrap at this width, mid-word if they must.
    private static final int TOOLTIP_WIDTH = 170;

    private final PackInfo pack;
    private final Runnable onOpen;

    PackEntry(
        Font font,
        PackInfo pack,
        String where,
        Function<String, Component> detail,
        Runnable onOpen,
        int index,
        int left,
        int top,
        int width) {
      super(index, left, top, width, ICON_SIZE);
      this.pack = pack;
      this.onOpen = onOpen;

      Component name = Component.literal(pack.name());
      LabelWidget label = LabelWidget.builder(font, List.of(pack.missing() ? name.copy().withColor(MISSING_COLOR) : name,
              detail.apply(where)))
          .alignTextLeft()
          .alignTextCenterY()
          .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
          .lineSpacing(2)
          .hideBackground()
          .showShadow()
          .build();
      List<String> fullPath = PathDisplay.wrap(pack.path().toAbsolutePath().toString(), TOOLTIP_WIDTH, font::width);
      label.setTooltip(Tooltip.create(Component.literal(String.join("\n", fullPath))));
      this.addLayout(LinearLayoutWidget.horizontal(), (self) -> {
        int offset = ICON_SIZE + GuiUtil.PADDING;
        self.setPositionAndDimensions(this.getContentLeft() + offset, this.getContentTop(),
            this.getContentWidth() - offset, this.getContentHeight());
        // Shorten the path, never the painting count after it.
        int room = self.getWidth() - GuiUtil.PADDING;
        String fitted = PathDisplay.fit(where, room, (candidate) -> font.width(detail.apply(candidate)));
        label.setText(List.of(label.getLines().getFirst(), detail.apply(fitted)));
        label.setSize(self.getWidth(), self.getHeight());
      }).add(label);
      this.addDrawable(label);
    }

    public PackInfo getPack() {
      return this.pack;
    }

    @Override
    public Component getNarration() {
      return Component.literal(this.pack.name());
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
      if (doubled && !this.pack.missing()) {
        this.onOpen.run();
      }
      return true;
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
      if (input.isConfirmation() && !this.pack.missing()) {
        this.onOpen.run();
        return true;
      }
      return false;
    }

    @Override
    protected void renderContent(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta) {
      PackIconWidget.draw(context, this.pack.icon(), this.getContentLeft(), this.getContentTop(), ICON_SIZE);
      super.renderContent(context, mouseX, mouseY, delta);
    }

    static FlowListWidget.EntryFactory<PackEntry> factory(
        Font font,
        PackInfo pack,
        String where,
        Function<String, Component> detail,
        Runnable onOpen) {
      return (index, left, top, width) -> new PackEntry(font, pack, where, detail, onOpen, index, left, top, width);
    }
  }
}
