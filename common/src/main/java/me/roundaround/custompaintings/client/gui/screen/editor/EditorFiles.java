package me.roundaround.custompaintings.client.gui.screen.editor;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.config.CustomPaintingsConfig;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.trove.util.PathAccessor;
import net.minecraft.client.Minecraft;

/** The editor's remembered files: recent packs, the last folder used, and this world's packs folder. */
public final class EditorFiles {
  public static final int MAX_RECENT = 8;

  public static List<Path> recentPacks() {
    ArrayList<Path> paths = new ArrayList<>();
    for (String value : config().editorRecentPacks.getValue()) {
      Path path = parse(value);
      if (path != null) {
        paths.add(path);
      }
    }
    return paths;
  }

  public static void addRecent(Path path) {
    String value = path.toAbsolutePath().normalize().toString();
    ArrayList<String> values = new ArrayList<>(config().editorRecentPacks.getValue());
    values.remove(value);
    values.addFirst(value);
    while (values.size() > MAX_RECENT) {
      values.removeLast();
    }
    config().editorRecentPacks.setValue(values);
    config().writeToStore();
  }

  public static void removeRecent(Path path) {
    String value = path.toAbsolutePath().normalize().toString();
    ArrayList<String> values = new ArrayList<>(config().editorRecentPacks.getValue());
    if (values.remove(value)) {
      config().editorRecentPacks.setValue(values);
      config().writeToStore();
    }
  }

  /** The folder file dialogs open in: the last one used, else the game folder. */
  public static Path lastFolder() {
    Path path = parse(config().editorLastFolder.getValue());
    if (path != null && Files.isDirectory(path)) {
      return path;
    }
    return PathAccessor.get().getGameDir();
  }

  public static void setLastFolder(Path folder) {
    config().editorLastFolder.setValue(folder.toAbsolutePath().normalize().toString());
    config().writeToStore();
  }

  /** The open single-player world's packs folder, or null outside one. */
  public static @Nullable Path worldPacksDir(Minecraft minecraft) {
    if (!minecraft.hasSingleplayerServer()) {
      return null;
    }
    Path dir = PathAccessor.get().getPerWorldModDir(Constants.MOD_ID);
    return dir == null ? null : dir.toAbsolutePath().normalize();
  }

  public static boolean isInWorldPacksDir(Minecraft minecraft, Path path) {
    Path dir = worldPacksDir(minecraft);
    Path parent = path.toAbsolutePath().normalize().getParent();
    return dir != null && dir.equals(parent);
  }

  private static @Nullable Path parse(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Path.of(value);
    } catch (InvalidPathException e) {
      return null;
    }
  }

  private static CustomPaintingsConfig config() {
    return CustomPaintingsConfig.getInstance();
  }

  private EditorFiles() {
  }
}
