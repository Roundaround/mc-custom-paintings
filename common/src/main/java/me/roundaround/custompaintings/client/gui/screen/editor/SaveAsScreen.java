package me.roundaround.custompaintings.client.gui.screen.editor;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.resource.library.PackInstaller;
import me.roundaround.custompaintings.resource.library.PackLibrary;
import me.roundaround.trove.client.gui.layout.linear.LinearLayoutWidget;
import me.roundaround.trove.client.gui.layout.screen.ThreeSectionLayoutWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.util.GuiUtil;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

/**
 * Where to save: this world's packs folder, the pack library or any folder, a file name, and .zip or folder format. What's
 * at the chosen name is only looked at when Save is pressed, so it can't go stale while the screen is
 * open: it's replaced after {@link ReplacePackScreen} asks. Changing the format in the pack's own folder
 * warns that the old copy may still be there, with a box to remove it; another pack in the folder with the
 * same ID gets a warning too.
 */
public class SaveAsScreen extends EditorScreen {
  private static final int COLUMN_WIDTH = 310;
  private static final int LABEL_WIDTH = 70;
  private static final int NOTICE_LINES = 3;
  private static final int WARNING_COLOR = 0xFFFFD65A;
  private static final int ERROR_COLOR = 0xFFFF7B7B;

  public interface Target {
    /**
     * Saves to {@code path}, replacing whatever pack is there (keeping a backup when {@code keepBackup}),
     * with project information when {@code keepProject}, then deletes {@code removeAfter} when it isn't
     * null.
     */
    void save(Path path, PackWriter.Format format, boolean keepBackup, boolean keepProject,
        @Nullable Path removeAfter);
  }

  private enum Destination {
    THIS_WORLD,
    LIBRARY,
    FOLDER
  }

  private final Target target;
  private final String packId;
  private final @Nullable Path worldDir;
  private final Path libraryDir = PackLibrary.dir();
  /** Where the pack was opened from, when it's a pack this format can sit beside. */
  private final @Nullable PackLocation current;

  private Destination destination;
  private Path folder;
  private String fileName;
  private PackWriter.Format format;
  private boolean removeOld = false;
  private boolean keepProject;
  private List<Path> sameId = List.of();
  private @Nullable Path sameIdFolder;

  private ThreeSectionLayoutWidget layout;
  private LabelWidget folderLabel;
  private Button browseButton;
  private LabelWidget noticeLabel;
  private @Nullable Checkbox removeOldBox;
  private Button saveButton;

  public SaveAsScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      String packId,
      @Nullable PackLocation current,
      Target target) {
    this(parent, minecraft, Component.translatable("custompaintings.editor.saveAs.title"), packId, current, target);
  }

  public SaveAsScreen(
      @NotNull ScreenParent parent,
      @NotNull Minecraft minecraft,
      Component title,
      String packId,
      @Nullable PackLocation current,
      Target target) {
    super(title, parent, minecraft);
    this.target = target;
    this.packId = packId;
    this.worldDir = EditorFiles.worldPacksDir(minecraft);
    this.current = current != null && !current.legacy() ? current : null;

    if (this.current != null) {
      this.folder = this.current.path().getParent();
      this.fileName = stripZip(this.current.fileName());
      this.format = this.current.format();
      this.keepProject = this.current.keepProject();
    } else {
      this.folder = EditorFiles.lastFolder();
      this.fileName = packId.isBlank() ? "my_paintings" : packId;
      this.format = PackWriter.Format.ZIP;
    }
    this.destination = this.destinationFor(this.current == null ? null : this.folder);
  }

  /** Starts in {@code folder} rather than the last one used, for a new pack saved beside another. */
  public SaveAsScreen inFolder(@Nullable Path folder) {
    if (folder != null && this.current == null) {
      this.folder = folder.toAbsolutePath().normalize();
      this.destination = this.destinationFor(this.folder);
    }
    return this;
  }

  /** Starts with {@code fileName} rather than the pack's ID, for a new pack. */
  public SaveAsScreen named(String fileName) {
    if (this.current == null && !fileName.isBlank()) {
      this.fileName = fileName;
    }
    return this;
  }

  @Override
  protected void init() {
    // Made afresh each time: coming back from ReplacePackScreen runs init again.
    this.layout = new ThreeSectionLayoutWidget(this);
    this.layout.addHeader(this.font, this.title);

    LinearLayoutWidget column = this.layout.addBody(
        LinearLayoutWidget.vertical().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignStart(),
        (parent, self) -> self.setWidth(Math.min(COLUMN_WIDTH, parent.getWidth() - 2 * GuiUtil.PADDING)));

    List<Destination> destinations = this.worldDir == null
        ? List.of(Destination.LIBRARY, Destination.FOLDER)
        : List.of(Destination.THIS_WORLD, Destination.LIBRARY, Destination.FOLDER);
    column.add(CycleButton.builder(SaveAsScreen::destinationText, this.destination)
            .withValues(destinations)
            .create(0, 0, COLUMN_WIDTH, Button.DEFAULT_HEIGHT,
                Component.translatable("custompaintings.editor.saveAs.destination"),
                (button, value) -> {
                  this.destination = value;
                  this.onFolderChanged();
                }),
        (parent, self) -> self.setWidth(parent.getWidth()));

    LinearLayoutWidget folderRow = column.add(
        LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
        (parent, self) -> self.setDimensions(parent.getWidth(), Button.DEFAULT_HEIGHT));
    this.folderLabel = folderRow.add(LabelWidget.builder(this.font, Component.empty())
            .alignTextLeft()
            .alignTextCenterY()
            .overflowBehavior(LabelWidget.OverflowBehavior.SCROLL)
            .hideBackground()
            .showShadow()
            .build(),
        (parent, self) -> self.setSize(parent.getUnusedSpace(self), Button.DEFAULT_HEIGHT));
    this.browseButton = folderRow.add(Button.builder(
        Component.translatable("custompaintings.editor.browse"),
        (button) -> this.browse()).width(80).build());

    LinearLayoutWidget nameRow = column.add(
        LinearLayoutWidget.horizontal().spacing(GuiUtil.PADDING).defaultOffAxisContentAlignCenter(),
        (parent, self) -> self.setDimensions(parent.getWidth(), Button.DEFAULT_HEIGHT));
    nameRow.add(LabelWidget.builder(this.font, Component.translatable("custompaintings.editor.saveAs.fileName"))
        .alignTextLeft()
        .hideBackground()
        .showShadow()
        .width(LABEL_WIDTH)
        .build());
    EditBox nameField = nameRow.add(
        new EditBox(this.font, 0, Button.DEFAULT_HEIGHT,
            Component.translatable("custompaintings.editor.saveAs.fileName")),
        (parent, self) -> self.setWidth(parent.getUnusedSpace(self)));
    nameField.setMaxLength(64);
    nameField.setValue(this.fileName);
    // Created zero-wide: without this the view stays scrolled past the end of the text.
    nameField.setCursorPosition(0);
    nameField.setHighlightPos(0);
    nameField.setResponder((value) -> {
      this.fileName = value.trim();
      this.update();
    });

    column.add(CycleButton.builder(SaveAsScreen::formatText, this.format)
            .withValues(PackWriter.Format.ZIP, PackWriter.Format.FOLDER)
            .create(0, 0, COLUMN_WIDTH, Button.DEFAULT_HEIGHT,
                Component.translatable("custompaintings.editor.saveAs.format"),
                (button, value) -> {
                  this.format = value;
                  this.update();
                }),
        (parent, self) -> self.setWidth(parent.getWidth()));

    column.add(Checkbox.builder(Component.translatable("custompaintings.editor.saveAs.keepProject"), this.font)
        .selected(this.keepProject)
        .tooltip(Tooltip.create(Component.translatable("custompaintings.editor.saveAs.keepProject.hint")))
        .onValueChange((checkbox, value) -> this.keepProject = value)
        .build());

    // Always the same height: the column is centred, so a notice changing length would move everything.
    this.noticeLabel = column.add(LabelWidget.builder(this.font, Component.empty())
            .alignTextLeft()
            .alignTextTop()
            .overflowBehavior(LabelWidget.OverflowBehavior.WRAP)
            .maxLines(NOTICE_LINES)
            .lineSpacing(1)
            .hideBackground()
            .showShadow()
            .build(),
        (parent, self) -> self.setSize(parent.getWidth(), NOTICE_LINES * (this.font.lineHeight + 1) - 1));

    if (this.current != null) {
      this.removeOldBox = column.add(Checkbox.builder(
              Component.translatable("custompaintings.editor.saveAs.removeOld", this.current.fileName()), this.font)
          .selected(this.removeOld)
          .onValueChange((checkbox, value) -> this.removeOld = value)
          .build());
    }

    this.saveButton = this.layout.addFooter(Button.builder(
        Component.translatable("custompaintings.editor.save"),
        (button) -> this.save()).build());
    this.layout.addFooter(Button.builder(CommonComponents.GUI_CANCEL, this::done).build());

    this.layout.visitWidgets(this::addRenderableWidget);
    this.onFolderChanged();
  }

  @Override
  protected void repositionElements() {
    if (this.layout != null) {
      this.layout.arrangeElements();
    }
  }

  private void browse() {
    FileDialogs.chooseFolder((chosen) -> {
      this.folder = chosen.toAbsolutePath().normalize();
      if (this.minecraft.gui.screen() == this) {
        this.onFolderChanged();
      }
    });
  }

  /** Checks the folder now, not before: whatever is at the name gets a confirm, so nothing goes stale. */
  private void save() {
    Path target = this.targetPath();
    Path removeAfter = this.formatChangedInPlace() && this.removeOld ? this.current.path() : null;
    if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
      this.target.save(target, this.format, false, this.keepProject, removeAfter);
      return;
    }
    boolean isPack = PackReader.isPackCandidate(target) && PackReader.readMetadata(target) != null;
    this.minecraft.gui.setScreen(new ReplacePackScreen(
        new ScreenParent(this),
        this.minecraft,
        target.getFileName().toString(),
        isPack ? PackWriter.backupPathFor(target).getFileName().toString() : null,
        (keepBackup) -> this.target.save(target, this.format, keepBackup, this.keepProject, removeAfter)));
  }

  private Path currentFolder() {
    return switch (this.destination) {
      case THIS_WORLD -> this.worldDir != null ? this.worldDir : this.folder;
      case LIBRARY -> this.libraryDir;
      case FOLDER -> this.folder;
    };
  }

  /** This world or the library when {@code folder} is one of them; a new pack, with no folder, goes to either. */
  private Destination destinationFor(@Nullable Path folder) {
    if (folder == null) {
      return this.worldDir != null ? Destination.THIS_WORLD : Destination.LIBRARY;
    }
    Path normalized = folder.toAbsolutePath().normalize();
    if (this.worldDir != null && this.worldDir.toAbsolutePath().normalize().equals(normalized)) {
      return Destination.THIS_WORLD;
    }
    return this.libraryDir.equals(normalized) ? Destination.LIBRARY : Destination.FOLDER;
  }

  private Path targetPath() {
    String name = this.format == PackWriter.Format.ZIP ? this.fileName + ".zip" : this.fileName;
    return this.currentFolder().resolve(name);
  }

  /** Saving in the pack's own folder as the other format, so its old copy may still be there beside it. */
  private boolean formatChangedInPlace() {
    return this.current != null
        && this.format != this.current.format()
        && this.currentFolder().toAbsolutePath().normalize()
        .equals(this.current.path().getParent().toAbsolutePath().normalize());
  }

  private void onFolderChanged() {
    boolean choosing = this.destination == Destination.FOLDER;
    this.browseButton.setVisible(choosing);
    this.folderLabel.setText(switch (this.destination) {
      case THIS_WORLD -> Component.translatable("custompaintings.editor.saveAs.worldFolder");
      case LIBRARY -> Component.translatable("custompaintings.editor.saveAs.libraryFolder");
      case FOLDER -> Component.literal(this.folder.toString());
    });
    this.findSameId();
    this.update();
  }

  private void findSameId() {
    Path folder = this.currentFolder();
    this.sameIdFolder = folder;
    this.sameId = List.of();
    if (this.packId.isBlank()) {
      return;
    }
    CompletableFuture.supplyAsync(() -> PackInstaller.findById(folder, this.packId), Util.ioPool())
        .whenCompleteAsync((found, error) -> {
          if (error == null && folder.equals(this.sameIdFolder)) {
            this.sameId = found;
            this.update();
          }
        }, this.minecraft);
  }

  /** Another pack in the folder with this pack's ID, other than the one at the chosen name. */
  private @Nullable Path sameIdTwin() {
    Path target = this.targetPath().toAbsolutePath().normalize();
    return this.sameId.stream()
        .filter((path) -> !path.toAbsolutePath().normalize().equals(target))
        .findFirst()
        .orElse(null);
  }

  private void update() {
    if (this.saveButton == null) {
      return;
    }

    boolean formatChanged = this.formatChangedInPlace();
    Component notice;
    int color = GuiUtil.LABEL_COLOR;
    boolean canSave = true;
    Path twin;
    if (!isValidFileName(this.fileName)) {
      notice = Component.translatable("custompaintings.editor.saveAs.badName");
      color = ERROR_COLOR;
      canSave = false;
    } else if (formatChanged) {
      notice = Component.translatable("custompaintings.editor.saveAs.formatChanged", this.current.fileName());
      color = WARNING_COLOR;
    } else if ((twin = this.sameIdTwin()) != null) {
      notice = Component.translatable(this.destination == Destination.LIBRARY
          ? "custompaintings.editor.saveAs.sameId.library"
          : "custompaintings.editor.saveAs.sameId", twin.getFileName().toString());
      color = WARNING_COLOR;
    } else {
      notice = Component.empty();
    }

    int noticeColor = color;
    this.noticeLabel.batchUpdates(() -> {
      this.noticeLabel.setText(notice);
      this.noticeLabel.setColor(noticeColor);
    });
    // Hidden rather than removed, so it keeps its space and nothing moves when the format changes.
    if (this.removeOldBox != null) {
      this.removeOldBox.setVisible(formatChanged);
    }
    this.saveButton.active = canSave;
    this.layout.arrangeElements();
  }

  private static boolean isValidFileName(String name) {
    return PackWriter.isSafeFileName(name) && !name.endsWith(".") && !name.endsWith(" ");
  }

  private static String stripZip(String fileName) {
    return fileName.toLowerCase().endsWith(".zip") ? fileName.substring(0, fileName.length() - 4) : fileName;
  }

  private static Component destinationText(Destination destination) {
    return Component.translatable(switch (destination) {
      case THIS_WORLD -> "custompaintings.editor.saveAs.thisWorld";
      case LIBRARY -> "custompaintings.editor.saveAs.library";
      case FOLDER -> "custompaintings.editor.saveAs.folder";
    });
  }

  private static Component formatText(PackWriter.Format format) {
    return Component.translatable(format == PackWriter.Format.ZIP
        ? "custompaintings.editor.saveAs.zip"
        : "custompaintings.editor.saveAs.folderFormat");
  }
}
