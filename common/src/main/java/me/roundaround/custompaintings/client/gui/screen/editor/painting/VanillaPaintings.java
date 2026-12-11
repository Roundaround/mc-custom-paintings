package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.resource.file.Frame;
import me.roundaround.custompaintings.resource.file.Image;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * The painting textures in the game's loaded resources, vanilla's and any resource pack's or mod's, for
 * frames copied from one. Read once per resource reload.
 */
public final class VanillaPaintings {
  private static final String FOLDER = "textures/painting";
  private static final String BACK = "back";

  public record Entry(String id, int blockWidth, int blockHeight) {
    public Component label() {
      Identifier identifier = Identifier.parse(this.id);
      return Component.translatableWithFallback(
          "painting." + identifier.getNamespace() + "." + identifier.getPath() + ".title", identifier.getPath());
    }
  }

  private static ResourceManager cachedFor;
  private static final HashMap<String, Image> textures = new HashMap<>();
  private static List<Entry> entries = List.of();

  /** Those {@code blockWidth × blockHeight} blocks at 16 px per block, by name. */
  public static List<Entry> matching(Minecraft minecraft, int blockWidth, int blockHeight) {
    load(minecraft);
    return entries.stream()
        .filter((entry) -> entry.blockWidth() == blockWidth && entry.blockHeight() == blockHeight)
        .toList();
  }

  public static @Nullable Image texture(Minecraft minecraft, String id) {
    load(minecraft);
    return textures.get(id);
  }

  private static synchronized void load(Minecraft minecraft) {
    ResourceManager resources = minecraft.getResourceManager();
    if (resources == cachedFor) {
      return;
    }
    cachedFor = resources;
    textures.clear();
    ArrayList<Entry> found = new ArrayList<>();
    for (Map.Entry<Identifier, Resource> resource : resources.listResources(FOLDER,
        (identifier) -> identifier.getPath().endsWith(".png")).entrySet()) {
      String path = resource.getKey().getPath();
      String name = path.substring(FOLDER.length() + 1, path.length() - ".png".length());
      if (name.equals(BACK) || name.contains("/")) {
        continue;
      }
      try (InputStream stream = resource.getValue().open()) {
        Image image = Image.read(stream);
        int size = Frame.BLOCK_PIXELS;
        if (image == null || image.width() % size != 0 || image.height() % size != 0) {
          continue;
        }
        String id = resource.getKey().getNamespace() + ":" + name;
        textures.put(id, image);
        found.add(new Entry(id, image.width() / size, image.height() / size));
      } catch (IOException | RuntimeException e) {
        CustomPaintingsMod.LOGGER.warn("Couldn't read painting texture {}", resource.getKey(), e);
      }
    }
    found.sort(Comparator.comparing(Entry::id));
    entries = List.copyOf(found);
  }

  private VanillaPaintings() {
  }
}
