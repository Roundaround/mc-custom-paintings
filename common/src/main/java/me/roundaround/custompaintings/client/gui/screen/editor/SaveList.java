package me.roundaround.custompaintings.client.gui.screen.editor;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Image;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.util.Util;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.LevelSummary;

/** The game's saves, the way Select World lists them, for copying packs into worlds that aren't open. */
public final class SaveList {
  public record World(String id, String name, Path dir, @Nullable Image icon, boolean current) {
    public Path packsDir() {
      return this.dir.resolve(Constants.MOD_ID);
    }
  }

  /** The open single-player world first, then the rest from the last played. */
  public static CompletableFuture<List<World>> load(Minecraft minecraft) {
    Path openPacks = EditorFiles.worldPacksDir(minecraft);
    Path open = openPacks == null ? null : openPacks.getParent();
    IntegratedServer server = minecraft.getSingleplayerServer();
    String openName = open == null || server == null ? null : server.getWorldData().getLevelName();
    LevelStorageSource source = minecraft.getLevelSource();
    return CompletableFuture.supplyAsync(() -> {
      try {
        LevelStorageSource.LevelCandidates candidates = source.findLevelCandidates();
        List<LevelSummary> summaries = candidates.isEmpty()
            ? List.of()
            : source.loadLevelSummaries(candidates).join();
        ArrayList<World> worlds = new ArrayList<>();
        for (LevelSummary summary : summaries) {
          if (summary.isDisabled()) {
            continue;
          }
          Path dir = source.getLevelPath(summary.getLevelId()).toAbsolutePath().normalize();
          worlds.add(new World(summary.getLevelId(), summary.getLevelName(), dir, readIcon(summary.getIcon()),
              dir.equals(open)));
        }
        // The game can't read the open world's lock while it holds it, so its summary is missing.
        if (open != null && worlds.stream().noneMatch(World::current)) {
          worlds.add(new World(open.getFileName().toString(), openName, open, readIcon(open.resolve("icon.png")), true));
        }
        worlds.sort(Comparator.comparing((World world) -> !world.current()));
        return worlds;
      } catch (Exception e) {
        throw new CompletionException(e);
      }
    }, Util.ioPool());
  }

  /** The packs folders of every save, for counting which worlds have a pack. */
  public static List<Path> packsDirs(List<World> worlds) {
    return worlds.stream().map(World::packsDir).toList();
  }

  private static @Nullable Image readIcon(@Nullable Path file) {
    if (file == null || !Files.isRegularFile(file)) {
      return null;
    }
    try (InputStream in = Files.newInputStream(file)) {
      return Image.read(in);
    } catch (Exception e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't read world icon {}", file, e);
      return null;
    }
  }

  private SaveList() {
  }
}
