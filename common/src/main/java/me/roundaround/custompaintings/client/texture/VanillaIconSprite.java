package me.roundaround.custompaintings.client.texture;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.server.packs.resources.IoSupplier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.resources.Identifier;

import java.io.InputStream;
import java.util.List;
import java.util.stream.Stream;

public class VanillaIconSprite {
  public static SpriteContents create(Minecraft client, Identifier spriteId, String profileId) {
    Pack profile = client.getResourcePackRepository().getPack(profileId);
    if (profile == null) {
      return MissingTextureAtlasSprite.create();
    }

    // 26.3: a pack can open to several resource sets; the icon lives in whichever carries pack.png.
    List<PackResources> resourcePacks;
    try (Stream<PackResources> opened = profile.open()) {
      resourcePacks = opened.toList();
    } catch (Exception e) {
      return MissingTextureAtlasSprite.create();
    }
    try {
      for (PackResources resourcePack : resourcePacks) {
        IoSupplier<InputStream> inputSupplier = resourcePack.getRootResource("pack.png");
        if (inputSupplier == null) {
          continue;
        }
        try (InputStream inputStream = inputSupplier.get()) {
          NativeImage nativeImage = NativeImage.read(inputStream);
          int width = nativeImage.getWidth();
          int height = nativeImage.getHeight();
          return new SpriteContents(spriteId, new FrameSize(width, height), nativeImage);
        }
      }
      return MissingTextureAtlasSprite.create();
    } catch (Exception e) {
      return MissingTextureAtlasSprite.create();
    } finally {
      resourcePacks.forEach(PackResources::close);
    }
  }
}
