package me.roundaround.custompaintings.mixin;

import net.minecraft.core.Direction;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.Transparency;
import me.roundaround.custompaintings.client.registry.ItemManager;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BakedQuad.MaterialInfo.class)
public abstract class BlockModelWrapperMixin {
  @ModifyReturnValue(
      method = "of", at = @At("RETURN")
  )
  private static BakedQuad.MaterialInfo useCustomPaintingsAtlas(
      BakedQuad.MaterialInfo original,
      final Material.Baked material,
      final Transparency transparency,
      final int tintIndex,
      final Direction shadeDirectionOverride,
      final int lightEmission
  ) {
    TextureAtlasSprite sprite = material.sprite();
    Identifier atlasId = sprite.atlasLocation();
    if (!ItemManager.PAINTING_ITEM_TEXTURE_ID.equals(atlasId)) {
      return original;
    }

    // 26.3 carries glint render types alongside; keep vanilla's item-sheet glints, swap only the base
    // item render type onto the painting atlas.
    RenderType itemRenderType = transparency.hasTranslucent() ?
        RenderTypes.entityTranslucentCull(atlasId) :
        RenderTypes.entityCutoutCull(atlasId);
    return new BakedQuad.MaterialInfo(
        sprite,
        ChunkSectionLayer.byTransparency(transparency),
        itemRenderType,
        original.itemGlintRenderType(),
        original.itemGlintSpecialRenderType(),
        tintIndex,
        shadeDirectionOverride,
        lightEmission
    );
  }
}
