package me.roundaround.custompaintings.client.gui.screen.editor;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;

import org.jetbrains.annotations.Nullable;

/** How the start screen shows where a pack is: short, and cut from the middle to fit. */
public final class PathDisplay {
  public static final String ELLIPSIS = "…";

  /** Relative to the game folder or, failing that, the home folder (as ~), else the full path. */
  public static String relative(Path path, @Nullable Path gameDir, @Nullable Path home) {
    Path absolute = path.toAbsolutePath().normalize();
    String separator = absolute.getFileSystem().getSeparator();
    if (gameDir != null) {
      Path game = gameDir.toAbsolutePath().normalize();
      if (absolute.startsWith(game) && !absolute.equals(game)) {
        return game.relativize(absolute).toString();
      }
    }
    if (home != null) {
      Path base = home.toAbsolutePath().normalize();
      if (absolute.startsWith(base) && !absolute.equals(base)) {
        return "~" + separator + base.relativize(absolute);
      }
    }
    return absolute.toString();
  }

  /**
   * Fits a path into a width by dropping whole folders after the first, keeping the file name; failing
   * that, by cutting characters from the middle.
   */
  public static String fit(String path, int maxWidth, ToIntFunction<String> width) {
    if (width.applyAsInt(path) <= maxWidth) {
      return path;
    }

    String separator = path.contains("\\") ? "\\" : "/";
    List<String> parts = List.of(path.split(separator.equals("\\") ? "\\\\" : "/", -1));
    if (parts.size() > 2) {
      for (int keep = parts.size() - 2; keep >= 1; keep--) {
        List<String> tail = parts.subList(parts.size() - keep, parts.size());
        String candidate = parts.getFirst() + separator + ELLIPSIS + separator + String.join(separator, tail);
        if (width.applyAsInt(candidate) <= maxWidth) {
          return candidate;
        }
      }
    }

    // Cut from the middle, keeping more of the end, where the file name is.
    for (int kept = path.length() - 1; kept > 0; kept--) {
      int head = kept / 3;
      String candidate = path.substring(0, head) + ELLIPSIS + path.substring(path.length() - (kept - head));
      if (width.applyAsInt(candidate) <= maxWidth) {
        return candidate;
      }
    }
    return ELLIPSIS;
  }

  /** Splits a path into lines no wider than maxWidth, breaking only just after a separator. */
  public static List<String> wrap(String path, int maxWidth, ToIntFunction<String> width) {
    ArrayList<String> lines = new ArrayList<>();
    StringBuilder line = new StringBuilder();
    for (String piece : path.split("(?<=[\\\\/])")) {
      if (!line.isEmpty() && width.applyAsInt(line + piece) > maxWidth) {
        lines.add(line.toString());
        line.setLength(0);
      }
      line.append(piece);
    }
    if (!line.isEmpty()) {
      lines.add(line.toString());
    }
    return lines;
  }

  private PathDisplay() {
  }
}
