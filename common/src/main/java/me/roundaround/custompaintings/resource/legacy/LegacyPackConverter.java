package me.roundaround.custompaintings.resource.legacy;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackLoader;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Metadata;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.trove.util.PathAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Finds packs from before 3.0.0 in {@code resourcepacks/} and converts them through the editor's reader and
 * writer. A converted pack records the legacy file's ID in {@code sourceLegacyPack}, which is how the scan
 * knows it was converted.
 */
public final class LegacyPackConverter {
  /** A legacy pack, how many of its paintings have no image, and its conversion in the folder scanned. */
  public record Found(Metadata meta, int missingImages, @Nullable Path converted, @Nullable FileTime convertedAt) {
    public Path path() {
      return this.meta.path();
    }

    public String fileName() {
      return this.meta.path().getFileName().toString();
    }

    public boolean isConverted() {
      return this.converted != null;
    }
  }

  public static CompletableFuture<List<Metadata>> checkForLegacyPacks(Minecraft client) {
    Path resourcePackDir = client.getResourcePackDirectory();
    return CompletableFuture.supplyAsync(() -> findLegacyPacks(resourcePackDir), Util.ioPool());
  }

  public static List<Metadata> findLegacyPacks(Path resourcePackDir) {
    ArrayList<Metadata> metas = new ArrayList<>();
    if (!Files.isDirectory(resourcePackDir)) {
      return metas;
    }
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(resourcePackDir)) {
      for (Path path : stream) {
        if (!PackReader.isPackCandidate(path)) {
          continue;
        }
        Metadata metadata = PackReader.readMetadata(path);
        if (metadata != null && metadata.isLegacy()) {
          metas.add(metadata);
        }
      }
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Error while checking for legacy packs in {}", resourcePackDir, e);
    }
    metas.sort(Comparator.comparing((Metadata meta) -> meta.path().getFileName().toString(),
        String.CASE_INSENSITIVE_ORDER));
    return metas;
  }

  /** The legacy packs in {@code resourcePackDir}, each matched with its conversion in {@code outputDir}. */
  public static List<Found> scan(Path resourcePackDir, @Nullable Path outputDir) {
    Map<String, Path> converted = outputDir == null ? Map.of() : findConverted(outputDir);
    ArrayList<Found> found = new ArrayList<>();
    for (Metadata meta : findLegacyPacks(resourcePackDir)) {
      int missing;
      try {
        missing = PackReader.countMissingImages(meta);
      } catch (IOException e) {
        CustomPaintingsMod.LOGGER.warn("Couldn't check the images of legacy pack {}", meta.path(), e);
        missing = 0;
      }
      Path output = converted.get(meta.fileUid().stringValue());
      FileTime convertedAt = null;
      if (output != null) {
        try {
          convertedAt = Files.getLastModifiedTime(output);
        } catch (IOException ignored) {
        }
      }
      found.add(new Found(meta, missing, output, convertedAt));
    }
    return found;
  }

  /** The packs in {@code dir} converted from a legacy pack, by that legacy file's ID. */
  public static Map<String, Path> findConverted(Path dir) {
    HashMap<String, Path> map = new HashMap<>();
    if (!Files.isDirectory(dir)) {
      return map;
    }
    try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
      for (Path path : stream) {
        if (!PackReader.isPackCandidate(path)) {
          continue;
        }
        String source = Files.isDirectory(path) ? readSourceFromFolder(path) : readSourceFromZip(path);
        if (source != null && !source.isBlank()) {
          map.put(source, path);
        }
      }
    } catch (IOException e) {
      CustomPaintingsMod.LOGGER.warn("Error while looking up already-converted packs in {}", dir, e);
    }
    return map;
  }

  /** Where converted packs went before the editor: {@code data/custompaintings/converted/}. */
  public static Path convertedPacksDir() {
    return PathAccessor.get()
        .getGameDir()
        .resolve("data")
        .resolve(Constants.MOD_ID)
        .resolve("converted")
        .toAbsolutePath()
        .normalize();
  }

  /** The legacy file's name as a .zip in {@code dir}, numbered when another pack already has that name. */
  public static Path outputPath(Path dir, Path legacyPack) {
    String name = legacyPack.getFileName().toString();
    if (Files.isRegularFile(legacyPack) && name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
      name = name.substring(0, name.length() - 4);
    }
    Path target = dir.resolve(name + ".zip");
    for (int i = 2; Files.exists(target); i++) {
      target = dir.resolve(name + "_" + i + ".zip");
    }
    return target;
  }

  /**
   * Converts the legacy pack at {@code source} into a .zip at {@code target} as is, replacing whatever is
   * there and keeping it as a backup. Paintings with no image are left out.
   */
  public static LegacyPackConvertResult convert(Path source, Path target) throws IOException {
    PackData pack = PackLoader.load(source).pack();
    ArrayList<PackData.Painting> kept = new ArrayList<>();
    ArrayList<String> skipped = new ArrayList<>();
    for (PackData.Painting painting : pack.paintings()) {
      if (painting.image() == null) {
        CustomPaintingsMod.LOGGER.warn("Leaving out painting \"{}\" while converting legacy pack {}: it has no image",
            painting.id(), source.getFileName());
        skipped.add(painting.id());
      } else {
        kept.add(painting);
      }
    }
    PackData converted = pack.withPaintings(kept);
    Files.createDirectories(target.toAbsolutePath().getParent());
    PackWriter.writeReplacing(target, PackWriter.Format.ZIP, converted.toJson(false), converted.iconFile(),
        converted.imageFiles(), true);
    return new LegacyPackConvertResult(target, List.copyOf(skipped));
  }

  private static @Nullable String readSourceFromFolder(Path path) {
    try (Reader reader = Files.newBufferedReader(path.resolve(PackWriter.CUSTOMPAINTINGS_JSON))) {
      return readSource(reader);
    } catch (Exception e) {
      return null;
    }
  }

  private static @Nullable String readSourceFromZip(Path path) {
    try (ZipFile zip = new ZipFile(path.toFile())) {
      ZipEntry entry = zip.getEntry(PackWriter.CUSTOMPAINTINGS_JSON);
      if (entry == null) {
        return null;
      }
      try (InputStream stream = zip.getInputStream(entry)) {
        return readSource(new InputStreamReader(stream, StandardCharsets.UTF_8));
      }
    } catch (Exception e) {
      return null;
    }
  }

  private static @Nullable String readSource(Reader reader) {
    SourceLegacyPack parsed = CustomPaintingsMod.GSON.fromJson(reader, SourceLegacyPack.class);
    return parsed == null ? null : parsed.sourceLegacyPack();
  }

  private record SourceLegacyPack(String sourceLegacyPack) {
  }

  private LegacyPackConverter() {
  }
}
