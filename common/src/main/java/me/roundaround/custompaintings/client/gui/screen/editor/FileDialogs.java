package me.roundaround.custompaintings.client.gui.screen.editor;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

import me.roundaround.custompaintings.CustomPaintingsMod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The OS file dialogs, through SDL3 (26.3 dropped GLFW and tinyfd). Call from the render thread. The
 * dialogs don't block the game: SDL reports back on its own thread, the result is handed to the render
 * thread, and only one dialog is open at a time. The folder a dialog was left in is remembered.
 */
public final class FileDialogs {
  private static final AtomicBoolean OPEN = new AtomicBoolean(false);

  private enum Kind {
    OPEN_FILE,
    OPEN_FOLDER
  }

  public static boolean isOpen() {
    return OPEN.get();
  }

  /**
   * A pack: a .zip, or a folder pack picked by its custompaintings.json. No OS dialog accepts both
   * files and folders.
   */
  public static void openPack(Consumer<Path> onChosen) {
    show(Kind.OPEN_FILE, Component.translatable("custompaintings.editor.dialog.openPack"),
        Component.translatable("custompaintings.editor.dialog.packFilter"), "zip;json", false,
        (paths) -> paths.stream().findFirst().ifPresent(onChosen));
  }

  /** A folder, for choosing where to save. */
  public static void chooseFolder(Consumer<Path> onChosen) {
    show(Kind.OPEN_FOLDER, null, null, null, false, (paths) -> paths.stream().findFirst().ifPresent(onChosen));
  }

  /** One image. */
  public static void openImage(Consumer<Path> onChosen) {
    show(Kind.OPEN_FILE, null, Component.translatable("custompaintings.editor.dialog.imageFilter"),
        String.join(";", PaintingImporter.DIALOG_EXTENSIONS), false,
        (paths) -> paths.stream().findFirst().ifPresent(onChosen));
  }

  /** Any number of images. */
  public static void openImages(Consumer<List<Path>> onChosen) {
    show(Kind.OPEN_FILE, null, Component.translatable("custompaintings.editor.dialog.imageFilter"),
        String.join(";", PaintingImporter.DIALOG_EXTENSIONS), true,
        (paths) -> {
          if (!paths.isEmpty()) {
            onChosen.accept(paths);
          }
        });
  }

  private static void show(
      Kind kind,
      @Nullable Component title,
      @Nullable Component filterName,
      @Nullable String filterPattern,
      boolean many,
      Consumer<List<Path>> onClosed) {
    if (!OPEN.compareAndSet(false, true)) {
      return;
    }

    Minecraft minecraft = Minecraft.getInstance();
    // The filters are read after the call returns, so they live until the callback has run.
    ByteBuffer name = filterName == null ? null : MemoryUtil.memUTF8(filterName.getString());
    ByteBuffer pattern = filterPattern == null ? null : MemoryUtil.memUTF8(filterPattern);
    SDL_DialogFileFilter.Buffer filters = null;
    if (name != null && pattern != null) {
      filters = SDL_DialogFileFilter.calloc(1);
      filters.get(0).name(name).pattern(pattern);
    }
    SDL_DialogFileFilter.Buffer filtersToFree = filters;
    SDL_DialogFileCallback[] callback = new SDL_DialogFileCallback[1];
    Runnable free = () -> {
      if (callback[0] != null) {
        callback[0].free();
      }
      MemoryUtil.memFree(name);
      MemoryUtil.memFree(pattern);
      if (filtersToFree != null) {
        filtersToFree.free();
      }
      OPEN.set(false);
    };

    callback[0] = SDL_DialogFileCallback.create((userdata, fileList, filter) -> {
      // The list belongs to SDL and is only valid during this call.
      List<Path> paths = readFileList(fileList);
      minecraft.execute(() -> {
        free.run();
        if (!paths.isEmpty()) {
          Path first = paths.getFirst().toAbsolutePath();
          Path folder = kind == Kind.OPEN_FOLDER ? first : first.getParent();
          if (folder != null) {
            EditorFiles.setLastFolder(folder);
          }
        }
        onClosed.accept(paths);
      });
    });

    int props = 0;
    try {
      // Strings are copied into the properties, which SDL's own dialog wrappers free right after the call.
      props = SDLProperties.SDL_CreateProperties();
      SDLProperties.SDL_SetPointerProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_WINDOW_POINTER,
          minecraft.getWindow().handle());
      SDLProperties.SDL_SetStringProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_LOCATION_STRING,
          withSeparator(EditorFiles.lastFolder()));
      SDLProperties.SDL_SetBooleanProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_MANY_BOOLEAN, many);
      if (filters != null) {
        SDLProperties.SDL_SetPointerProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_FILTERS_POINTER, filters.address());
        SDLProperties.SDL_SetNumberProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_NFILTERS_NUMBER, filters.remaining());
      }
      if (title != null) {
        SDLProperties.SDL_SetStringProperty(props, SDLDialog.SDL_PROP_FILE_DIALOG_TITLE_STRING, title.getString());
      }
      int type = kind == Kind.OPEN_FOLDER ? SDLDialog.SDL_FILEDIALOG_OPENFOLDER : SDLDialog.SDL_FILEDIALOG_OPENFILE;
      SDLDialog.SDL_ShowFileDialogWithProperties(type, callback[0], 0L, props);
    } catch (RuntimeException | LinkageError e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't open a file dialog", e);
      free.run();
    } finally {
      if (props != 0) {
        SDLProperties.SDL_DestroyProperties(props);
      }
    }
  }

  private static List<Path> readFileList(long fileList) {
    ArrayList<Path> paths = new ArrayList<>();
    if (fileList == MemoryUtil.NULL) {
      CustomPaintingsMod.LOGGER.warn("File dialog failed: {}", SDLError.SDL_GetError());
      return paths;
    }
    for (int i = 0; ; i++) {
      long entry = MemoryUtil.memGetAddress(fileList + (long) i * Pointer.POINTER_SIZE);
      if (entry == MemoryUtil.NULL) {
        return paths;
      }
      String value = MemoryUtil.memUTF8(entry);
      try {
        paths.add(Path.of(value));
      } catch (InvalidPathException e) {
        CustomPaintingsMod.LOGGER.warn("File dialog returned an unusable path: {}", value);
      }
    }
  }

  private static String withSeparator(Path folder) {
    String value = folder.toAbsolutePath().toString();
    return value.endsWith(File.separator) ? value : value + File.separator;
  }

  private FileDialogs() {
  }
}
