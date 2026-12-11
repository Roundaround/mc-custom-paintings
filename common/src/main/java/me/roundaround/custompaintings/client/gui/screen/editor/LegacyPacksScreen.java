package me.roundaround.custompaintings.client.gui.screen.editor;

import com.mojang.blaze3d.Blaze3D;
import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.Pack;
import me.roundaround.custompaintings.resource.legacy.LegacyPackConvertResult;
import me.roundaround.custompaintings.resource.legacy.LegacyPackConverter;
import me.roundaround.custompaintings.resource.library.PackLibrary;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.util.PathAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Packs from before 3.0.0 found in {@code resourcepacks/}. Each opens in the editor to review and fix, or
 * converts as is through the same reader and writer. Save to picks where conversions go, and which earlier
 * conversions count.
 */
public class LegacyPacksScreen extends EditorScreen {
  private static final String KEY = "custompaintings.editor.legacy.";
  private static final int COLUMN_WIDTH = 440;
  private static final int ICON_SIZE = 32;
  private static final int ROW_BUTTON_WIDTH = 96;
  private static final int BROWSE_WIDTH = 80;
  private static final int FOOTER_BUTTON_WIDTH = 120;
  // Vanilla tooltips wrap at this width, mid-word if they must.
  private static final int TOOLTIP_WIDTH = 170;
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM);

  private enum Destination {
    THIS_WORLD,
    LIBRARY,
    CONVERTED,
    FOLDER
  }

  private record Batch(int converted, int skipped, int failed) {
  }

  private final EditorTextures.Holder icons = new EditorTextures.Holder();
  private final @Nullable Path worldDir;
  private final HashSet<Path> converting = new HashSet<>();
  private Destination destination;
  private Path folder;
  private @Nullable List<LegacyPackConverter.Found> packs;
  private boolean scanFailed = false;
  private boolean convertingAll = false;
  private boolean opening = false;
  private int scans = 0;
  private double scroll = 0;

  private ThreeSectionLayoutWidget layout;
  private PanelList panel;
  private Button convertAllButton;

  public LegacyPacksScreen(@NotNull ScreenParent parent, @NotNull Minecraft minecraft) {
    super(Component.translatable(KEY + "title"), parent, minecraft);
    this.worldDir = EditorFiles.worldPacksDir(minecraft);
    this.destination = this.worldDir != null ? Destination.THIS_WORLD : Destination.LIBRARY;
    this.folder = EditorFiles.lastFolder();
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
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);
    this.panel = this.layout.addBody(new PanelList(this.minecraft),
        (parent, self) -> self.setSize(Math.min(COLUMN_WIDTH, parent.getWidth() - 2 * GuiUtil.PADDING),
            parent.getHeight()));
    this.convertAllButton = this.layout.addFooter(Button.builder(Component.empty(), (button) -> this.convertAll())
        .width(FOOTER_BUTTON_WIDTH)
        .build());
    this.layout.addFooter(Button.builder(Component.translatable(KEY + "openFolder"), (button) -> this.openFolder())
        .width(FOOTER_BUTTON_WIDTH)
        .build());
    this.layout.addFooter(Button.builder(CommonComponents.GUI_DONE, (button) -> this.onClose())
        .width(FOOTER_BUTTON_WIDTH)
        .build());
    this.layout.visitWidgets(this::addRenderableWidget);
    // Laid out first: wrapped text measures its height at the panel's width.
    this.layout.arrangeElements();

    this.fillPanel();
    this.panel.arrangeElements();
    this.panel.setScrollAmount(this.scroll);
    this.updateButtons();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.rebuild();
    }
  }

  private void rebuild() {
    if (this.panel != null) {
      this.scroll = this.panel.getScrollAmount();
    }
    this.rebuildWidgets();
  }

  private void fillPanel() {
    this.panel.addText(this.font, Component.translatable(KEY + "hint"));

    List<Destination> destinations = this.worldDir == null
        ? List.of(Destination.LIBRARY, Destination.CONVERTED, Destination.FOLDER)
        : List.of(Destination.THIS_WORLD, Destination.LIBRARY, Destination.CONVERTED, Destination.FOLDER);
    CycleButton<Destination> destinationButton = CycleButton.builder(LegacyPacksScreen::destinationText,
            this.destination)
        .withValues(destinations)
        .create(0, 0, 0, Button.DEFAULT_HEIGHT, Component.translatable("custompaintings.editor.saveAs.destination"),
            (button, value) -> this.setDestination(value));
    destinationButton.active = !this.isBusy();
    if (this.destination == Destination.FOLDER) {
      Button browseButton = Button.builder(Component.translatable("custompaintings.editor.browse"),
          (button) -> this.browse()).build();
      browseButton.active = !this.isBusy();
      this.panel.add(Button.DEFAULT_HEIGHT, new int[]{0, BROWSE_WIDTH}, destinationButton, browseButton);
    } else {
      this.panel.add(Button.DEFAULT_HEIGHT, destinationButton);
    }
    this.panel.addText(this.font, Component.translatable(KEY + "folder", this.displayPath(this.outputDir())));

    if (this.scanFailed) {
      this.panel.addText(this.font, Component.translatable(KEY + "failed"));
    } else if (this.packs == null) {
      this.panel.addText(this.font, Component.translatable(KEY + "looking"));
    } else if (this.packs.isEmpty()) {
      this.panel.addText(this.font, Component.translatable(KEY + "none"));
    } else {
      this.packs.forEach(this::addPack);
    }
  }

  private void addPack(LegacyPackConverter.Found found) {
    Component text = this.packText(found);
    LabelWidget label = LabelWidget.builder(this.font, text)
        .alignTextLeft()
        .alignTextCenterY()
        .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
        .lineSpacing(1)
        .hideBackground()
        .showShadow()
        .build();
    List<String> fullPath = PathDisplay.wrap(found.path().toAbsolutePath().toString(), TOOLTIP_WIDTH,
        this.font::width);
    label.setTooltip(Tooltip.create(Component.literal(String.join("\n", fullPath))));

    Button first;
    Button second;
    if (found.isConverted()) {
      Path converted = Objects.requireNonNull(found.converted());
      first = this.rowButton("openConverted", () -> this.open(converted, false));
      second = this.rowButton("reconvert", () -> this.convert(found, converted));
    } else {
      first = this.rowButton("open", () -> this.open(found.path(), true));
      second = this.rowButton("quickConvert", () -> this.convert(found, null));
    }
    boolean idle = !this.isBusy() && !this.converting.contains(found.path());
    first.active = idle;
    second.active = idle;

    int fixed = ICON_SIZE + 2 * ROW_BUTTON_WIDTH + 3 * (GuiUtil.PADDING / 2);
    this.panel.add((rowWidth) -> {
      // Wrapped narrower than the label: the row's padding and the scrollbar take some of its width.
      int width = Math.max(20, rowWidth - 4 * GuiUtil.PADDING - GuiUtil.SCROLLBAR_WIDTH - fixed);
      int lines = Math.max(1, this.font.split(text, width).size());
      int height = Math.max(ICON_SIZE, lines * (this.font.lineHeight + 1) - 1);
      label.setMaxLines(lines);
      label.setHeight(height);
      return height;
    }, new int[]{ICON_SIZE, 0, ROW_BUTTON_WIDTH, ROW_BUTTON_WIDTH}, new PackIconWidget(found.meta().icon(),
        ICON_SIZE), label, first, second);
  }

  private Component packText(LegacyPackConverter.Found found) {
    Pack pack = found.meta().pack();
    String name = pack.name() == null || pack.name().isBlank() ? Objects.requireNonNullElse(pack.id(), "") : pack.name();
    int count = pack.paintings().size();
    Component detail = Component.translatable(count == 1 ? KEY + "detail.one" : KEY + "detail", found.fileName(),
        count);

    Component status;
    if (this.converting.contains(found.path())) {
      status = Component.translatable(KEY + "status.converting");
    } else if (found.isConverted()) {
      String fileName = Objects.requireNonNull(found.converted()).getFileName().toString();
      FileTime at = found.convertedAt();
      status = (at == null
          ? Component.translatable(KEY + "status.converted", fileName)
          : Component.translatable(KEY + "status.convertedOn", DATE.format(at.toInstant().atZone(ZoneId.systemDefault())),
              fileName)).withColor(IssueMarks.OK_COLOR);
    } else if (found.missingImages() > 0) {
      status = (found.missingImages() == 1
          ? Component.translatable(KEY + "status.missing.one")
          : Component.translatable(KEY + "status.missing", found.missingImages())).withColor(IssueMarks.WARNING_COLOR);
    } else {
      status = Component.translatable(KEY + "status.none");
    }
    return Component.empty().append(name).append("\n").append(detail).append("\n").append(status);
  }

  private Button rowButton(String key, Runnable onPress) {
    return Button.builder(Component.translatable(KEY + key), (button) -> onPress.run()).build();
  }

  private void updateButtons() {
    long pending = this.pending().size();
    this.convertAllButton.setMessage(Component.translatable(KEY + "convertAll", pending));
    this.convertAllButton.active = !this.isBusy() && pending > 0;
  }

  private List<LegacyPackConverter.Found> pending() {
    if (this.packs == null) {
      return List.of();
    }
    return this.packs.stream()
        .filter((found) -> !found.isConverted() && !this.converting.contains(found.path()))
        .toList();
  }

  private boolean isBusy() {
    return this.convertingAll || this.opening;
  }

  private Path outputDir() {
    return switch (this.destination) {
      case THIS_WORLD -> Objects.requireNonNull(this.worldDir);
      case LIBRARY -> PackLibrary.dir();
      case CONVERTED -> LegacyPackConverter.convertedPacksDir();
      case FOLDER -> this.folder;
    };
  }

  private String displayPath(Path path) {
    return PathDisplay.relative(path, PathAccessor.get().getGameDir(), Path.of(System.getProperty("user.home")));
  }

  private void setDestination(Destination destination) {
    this.destination = destination;
    this.packs = null;
    this.scan();
    this.rebuild();
  }

  private void browse() {
    FileDialogs.chooseFolder((chosen) -> {
      this.folder = chosen.toAbsolutePath().normalize();
      this.packs = null;
      this.scan();
      if (this.minecraft.gui.screen() == this) {
        this.rebuild();
      }
    });
  }

  private void scan() {
    int scan = ++this.scans;
    Path resourcePacks = this.minecraft.getResourcePackDirectory();
    Path output = this.outputDir();
    CompletableFuture.supplyAsync(() -> LegacyPackConverter.scan(resourcePacks, output), Util.ioPool())
        .whenCompleteAsync((found, error) -> {
          if (scan != this.scans) {
            return;
          }
          this.scanFailed = error != null;
          if (error != null) {
            CustomPaintingsMod.LOGGER.warn("Couldn't look for legacy packs", error);
          }
          this.packs = error != null ? List.of() : found;
          if (this.minecraft.gui.screen() == this) {
            this.icons.hold(this.allIcons());
            if (this.layout != null) {
              this.rebuild();
            }
          }
        }, this.minecraft);
  }

  private List<Image> allIcons() {
    return this.packs == null
        ? List.of()
        : this.packs.stream().map((found) -> found.meta().icon()).filter(Objects::nonNull).toList();
  }

  /** Opens a pack in the editor; a legacy one is saved where Save to points, as a new current-format pack. */
  private void open(Path path, boolean legacy) {
    if (this.isBusy()) {
      return;
    }
    this.opening = true;
    this.rebuild();
    Path saveFolder = this.outputDir();
    CompletableFuture.supplyAsync(() -> {
      try {
        return PackLoader.load(path);
      } catch (IOException e) {
        throw new CompletionException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((loaded, error) -> {
      this.opening = false;
      if (this.minecraft.gui.screen() != this) {
        return;
      }
      if (error != null) {
        Throwable cause = rootCause(error);
        CustomPaintingsMod.LOGGER.warn("Failed to open pack {}", path, cause);
        EditorToasts.openFailed(this.minecraft, path.getFileName().toString(), String.valueOf(cause.getMessage()));
        this.rebuild();
        return;
      }
      PackScreen screen = new PackScreen(new ScreenParent(this), this.minecraft, loaded.pack(), loaded.location());
      if (legacy) {
        screen.saveIn(saveFolder);
      } else {
        EditorFiles.addRecent(path);
      }
      this.minecraft.gui.setScreen(screen);
    }, this.minecraft);
  }

  /** Converts as is, to {@code target} or a new file in the Save to folder when it's null. */
  private void convert(LegacyPackConverter.Found found, @Nullable Path target) {
    if (this.isBusy() || this.converting.contains(found.path())) {
      return;
    }
    Path dir = this.outputDir();
    this.converting.add(found.path());
    this.rebuild();
    CompletableFuture.supplyAsync(() -> {
      try {
        return LegacyPackConverter.convert(found.path(),
            target != null ? target : LegacyPackConverter.outputPath(dir, found.path()));
      } catch (IOException e) {
        throw new CompletionException(e);
      }
    }, Util.ioPool()).whenCompleteAsync((result, error) -> {
      this.converting.remove(found.path());
      if (error != null) {
        Throwable cause = rootCause(error);
        CustomPaintingsMod.LOGGER.warn("Failed to convert legacy pack {}", found.path(), cause);
        EditorToasts.convertFailed(this.minecraft, found.fileName(), String.valueOf(cause.getMessage()));
      } else {
        EditorToasts.converted(this.minecraft, found.fileName(), result.target().getFileName().toString(),
            result.skippedPaintings().size());
      }
      this.scan();
    }, this.minecraft);
  }

  private void convertAll() {
    List<LegacyPackConverter.Found> pending = this.pending();
    if (this.isBusy() || pending.isEmpty()) {
      return;
    }
    Path dir = this.outputDir();
    this.convertingAll = true;
    pending.forEach((found) -> this.converting.add(found.path()));
    this.rebuild();
    CompletableFuture.supplyAsync(() -> {
      int converted = 0;
      int skipped = 0;
      int failed = 0;
      for (LegacyPackConverter.Found found : pending) {
        try {
          LegacyPackConvertResult result = LegacyPackConverter.convert(found.path(),
              LegacyPackConverter.outputPath(dir, found.path()));
          converted++;
          skipped += result.skippedPaintings().size();
        } catch (Exception e) {
          CustomPaintingsMod.LOGGER.warn("Failed to convert legacy pack {}", found.path(), e);
          failed++;
        }
      }
      return new Batch(converted, skipped, failed);
    }, Util.ioPool()).whenCompleteAsync((batch, error) -> {
      this.convertingAll = false;
      pending.forEach((found) -> this.converting.remove(found.path()));
      if (batch != null) {
        if (batch.converted() > 0) {
          EditorToasts.convertedAll(this.minecraft, batch.converted(), batch.skipped(), this.displayPath(dir));
        }
        if (batch.failed() > 0) {
          EditorToasts.convertAllFailed(this.minecraft, batch.failed());
        }
      }
      this.scan();
    }, this.minecraft);
  }

  private void openFolder() {
    Path dir = this.outputDir();
    try {
      Files.createDirectories(dir);
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't create {}", dir, e);
      return;
    }
    Blaze3D.openUri(dir.toUri());
  }

  private static Component destinationText(Destination destination) {
    return Component.translatable(switch (destination) {
      case THIS_WORLD -> "custompaintings.editor.saveAs.thisWorld";
      case LIBRARY -> "custompaintings.editor.saveAs.library";
      case CONVERTED -> KEY + "converted";
      case FOLDER -> "custompaintings.editor.saveAs.folder";
    });
  }
}
