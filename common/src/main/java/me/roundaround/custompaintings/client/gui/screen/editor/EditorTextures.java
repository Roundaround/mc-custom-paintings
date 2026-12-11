package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.file.Image;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

/**
 * GPU textures for the editor's images, shared by everything that shows them: the same image is
 * uploaded once and freed when its last holder lets go.
 */
public final class EditorTextures {
  private static final Lock lock = new ReentrantLock();
  private static final HashMap<Identifier, Integer> refCounts = new HashMap<>();
  private static final HashMap<Identifier, TextureResources> textures = new HashMap<>();

  /** The texture an image draws with; null and empty images draw as the missing texture. */
  public static Identifier textureId(Image image) {
    if (image == null || image.isEmpty()) {
      return MissingTextureAtlasSprite.getLocation();
    }
    String path = image.width() + "_" + image.height() + "_" + image.hash();
    return Identifier.fromNamespaceAndPath(Constants.MOD_ID, path);
  }

  private static void acquire(Image image) {
    Identifier key = textureId(image);
    lock.lock();
    try {
      if (refCounts.merge(key, 1, Integer::sum) == 1) {
        try (NativeImage nativeImage = image.toNativeImage()) {
          TextureResources texture = TextureResources.from2dImage(image::hash, nativeImage);
          Minecraft.getInstance().getTextureManager().registerProvider(key, new ExternalTextureProvider(texture));
          textures.put(key, texture);
        }
      }
    } finally {
      lock.unlock();
    }
  }

  private static void release(Identifier key) {
    lock.lock();
    try {
      Integer refCount = refCounts.get(key);
      if (refCount == null) {
        return;
      }
      if (refCount > 1) {
        refCounts.put(key, refCount - 1);
        return;
      }
      refCounts.remove(key);
      Minecraft.getInstance().getTextureManager().release(key);
      TextureResources texture = textures.remove(key);
      if (texture != null) {
        texture.close();
      }
    } finally {
      lock.unlock();
    }
  }

  /** Holds exactly one reference per distinct image in the set it was last given. */
  public static final class Holder implements AutoCloseable {
    private final HashSet<Identifier> held = new HashSet<>();

    public void hold(Collection<Image> images) {
      HashSet<Identifier> inUse = new HashSet<>();
      for (Image image : images) {
        if (image == null || image.isEmpty()) {
          continue;
        }
        Identifier key = textureId(image);
        if (inUse.add(key) && !this.held.contains(key)) {
          acquire(image);
        }
      }
      for (Identifier key : this.held) {
        if (!inUse.contains(key)) {
          release(key);
        }
      }
      this.held.clear();
      this.held.addAll(inUse);
    }

    @Override
    public void close() {
      this.held.forEach(EditorTextures::release);
      this.held.clear();
    }
  }

  private EditorTextures() {
  }
}
