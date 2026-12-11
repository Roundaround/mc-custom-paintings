package me.roundaround.custompaintings.client.gui.screen.editor;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import me.roundaround.custompaintings.CustomPaintingsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The OS file dialogs, through tinyfd. Call from the render thread. The dialogs don't block the game:
 * each runs on its own thread, the result is handed to the render thread, and only one dialog is open
 * at a time. The folder a dialog was left in is remembered.
 */
public final class FileDialogs {
  private static final AtomicBoolean OPEN = new AtomicBoolean(false);

  public static boolean isOpen() {
    return OPEN.get();
  }

  /**
   * A pack: a .zip, or a folder pack picked by its custompaintings.json. No OS dialog accepts both
   * files and folders.
   */
  public static void openPack(Consumer<Path> onChosen) {
    openFiles(Component.translatable("custompaintings.editor.dialog.openPack"),
        Component.translatable("custompaintings.editor.dialog.packFilter"), List.of("zip", "json"), false,
        (paths) -> paths.stream().findFirst().ifPresent(onChosen));
  }

  /** A folder, for choosing where to save. */
  public static void chooseFolder(Consumer<Path> onChosen) {
    show((start) -> {
      String chosen = TinyFileDialogs.tinyfd_selectFolderDialog(null, start);
      return chosen == null ? List.of() : List.of(chosen);
    }, true, (paths) -> paths.stream().findFirst().ifPresent(onChosen));
  }

  /** One image. */
  public static void openImage(Consumer<Path> onChosen) {
    openFiles(null, Component.translatable("custompaintings.editor.dialog.imageFilter"),
        PaintingImporter.DIALOG_EXTENSIONS, false, (paths) -> paths.stream().findFirst().ifPresent(onChosen));
  }

  /** Any number of images. */
  public static void openImages(Consumer<List<Path>> onChosen) {
    openFiles(null, Component.translatable("custompaintings.editor.dialog.imageFilter"),
        PaintingImporter.DIALOG_EXTENSIONS, true, (paths) -> {
          if (!paths.isEmpty()) {
            onChosen.accept(paths);
          }
        });
  }

  private static void openFiles(
      @Nullable Component title,
      Component filterName,
      List<String> extensions,
      boolean many,
      Consumer<List<Path>> onClosed) {
    String titleText = title == null ? null : title.getString();
    String filterText = filterName.getString();
    show((start) -> {
      try (MemoryStack stack = MemoryStack.stackPush()) {
        PointerBuffer patterns = stack.mallocPointer(extensions.size());
        extensions.forEach((extension) -> patterns.put(stack.UTF8("*." + extension)));
        patterns.flip();
        String chosen = TinyFileDialogs.tinyfd_openFileDialog(titleText, start, patterns, filterText, many);
        // Several files come back as one string, separated by |.
        return chosen == null ? List.of() : List.of(chosen.split("\\|"));
      }
    }, false, onClosed);
  }

  private static void show(Function<String, List<String>> dialog, boolean folder, Consumer<List<Path>> onClosed) {
    if (!OPEN.compareAndSet(false, true)) {
      return;
    }

    Minecraft minecraft = Minecraft.getInstance();
    String start = withSeparator(EditorFiles.lastFolder());
    Thread thread = new Thread(() -> {
      List<Path> paths = new ArrayList<>();
      try {
        for (String value : dialog.apply(start)) {
          try {
            paths.add(Path.of(value));
          } catch (InvalidPathException e) {
            CustomPaintingsMod.LOGGER.warn("File dialog returned an unusable path: {}", value);
          }
        }
      } catch (RuntimeException | LinkageError e) {
        CustomPaintingsMod.LOGGER.warn("Couldn't open a file dialog", e);
      }
      minecraft.execute(() -> {
        OPEN.set(false);
        if (!paths.isEmpty()) {
          Path first = paths.getFirst().toAbsolutePath();
          Path lastFolder = folder ? first : first.getParent();
          if (lastFolder != null) {
            EditorFiles.setLastFolder(lastFolder);
          }
        }
        onClosed.accept(paths);
      });
    }, "Custom Paintings file dialog");
    thread.setDaemon(true);
    thread.start();
  }

  private static String withSeparator(Path folder) {
    String value = folder.toAbsolutePath().toString();
    return value.endsWith(File.separator) ? value : value + File.separator;
  }

  private FileDialogs() {
  }
}
