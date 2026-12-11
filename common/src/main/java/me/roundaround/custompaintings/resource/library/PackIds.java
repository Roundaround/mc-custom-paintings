package me.roundaround.custompaintings.resource.library;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.resource.ResourceUtil;
import me.roundaround.custompaintings.resource.file.PackReader;

/** Pack IDs read from {@code custompaintings.json} alone, remembered until the file changes. */
public final class PackIds {
  private record Cached(long modified, long size, @Nullable String id) {
  }

  private static final ConcurrentHashMap<Path, Cached> CACHE = new ConcurrentHashMap<>();

  /** The pack's ID, or null when it can't be read. */
  public static @Nullable String read(Path pack) {
    Path key = pack.toAbsolutePath().normalize();
    long modified = ResourceUtil.lastModified(key);
    long size = Files.isDirectory(key) ? -1 : ResourceUtil.fileSize(key);
    Cached cached = CACHE.get(key);
    if (cached != null && cached.modified() == modified && cached.size() == size && !Files.isDirectory(key)) {
      return cached.id();
    }
    String id;
    try {
      id = PackReader.readPack(key).id();
    } catch (Exception e) {
      id = null;
    }
    CACHE.put(key, new Cached(modified, size, id));
    return id;
  }

  /** How many of {@code packDirs} hold a pack with each ID. */
  public static HashMap<String, Integer> countFolders(List<Path> packDirs) {
    HashMap<String, Integer> counts = new HashMap<>();
    for (Path dir : packDirs) {
      PackInstaller.candidates(dir)
          .stream()
          .map(PackIds::read)
          .filter((id) -> id != null && !id.isBlank())
          .distinct()
          .forEach((id) -> counts.merge(id, 1, Integer::sum));
    }
    return counts;
  }

  private PackIds() {
  }
}
