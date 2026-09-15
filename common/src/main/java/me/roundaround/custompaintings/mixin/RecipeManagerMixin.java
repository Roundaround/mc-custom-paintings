package me.roundaround.custompaintings.mixin;

import net.minecraft.core.HolderOwner;
import net.minecraft.core.Holder;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import me.roundaround.custompaintings.config.CustomPaintingsPerWorldConfig;
import me.roundaround.custompaintings.entity.decoration.painting.PaintingData;
import me.roundaround.custompaintings.server.registry.ServerPaintingRegistry;
import me.roundaround.custompaintings.server.registry.SyntheticRecipeLookup;
import me.roundaround.trove.config.option.BooleanConfigOption;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.decoration.painting.PaintingVariant;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.HashSet;

@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin {
  // 26.3: recipes are a reloadable registry and RecipeManager builds its RecipeMap straight from the
  // registry lookup in its constructor. Wrap that build with a lookup that also lists the synthetic
  // stonecutter recipes, so they land in byType/byKey like data-pack recipes do.
  @WrapOperation(
      method = "<init>", at = @At(
      value = "INVOKE",
      target = "Lnet/minecraft/world/item/crafting/RecipeMap;create(Lnet/minecraft/core/HolderLookup;)" +
               "Lnet/minecraft/world/item/crafting/RecipeMap;"
  )
  )
  @SuppressWarnings("unchecked")
  private RecipeMap appendPreparedRecipes(
      HolderLookup<Recipe<?>> recipes, Operation<RecipeMap> original, @Local(argsOnly = true) HolderLookup.Provider registries
  ) {
    CustomPaintingsPerWorldConfig config = CustomPaintingsPerWorldConfig.getInstance();
    BooleanConfigOption customOption = config.pickPaintingWithStoneCutter;
    BooleanConfigOption vanillaOption = config.pickVanillaPaintingWithStoneCutter;
    boolean addCustom = customOption != null && customOption.getValue();
    boolean addVanilla = vanillaOption != null && vanillaOption.getValue();
    if (!addCustom && !addVanilla) {
      return original.call(recipes);
    }
    HolderOwner<Recipe<?>> owner = recipes instanceof HolderOwner<?> ? (HolderOwner<Recipe<?>>) recipes : new HolderOwner<>() {};

    Ingredient ingredient = Ingredient.of(Items.PAINTING);

    ArrayList<Holder.Reference<Recipe<?>>> extra = new ArrayList<>();

    HashSet<Identifier> added = new HashSet<>();

    if (addCustom) {
      ServerPaintingRegistry.getInstance().getActivePacks().forEach((pack) -> {
        pack.paintings().forEach((painting) -> {
          Identifier id = painting.id().toIdentifier();
          if (added.contains(id)) {
            return;
          }

          CompoundTag nbt = new CompoundTag();
          nbt.putString(PaintingData.PACK_NBT_KEY, pack.name());
          nbt.putString(PaintingData.PAINTING_NBT_KEY, id.toString());

          DataComponentPatch patch = DataComponentPatch.builder()
              .set(DataComponents.CUSTOM_DATA, CustomData.of(nbt))
              .build();
          ItemStackTemplate template = new ItemStackTemplate(Items.PAINTING, patch);

          extra.add(new SyntheticRecipeLookup.SyntheticRecipe(
              owner,
              ResourceKey.create(Registries.RECIPE, id),
              new StonecutterRecipe(new Recipe.CommonInfo(true), ingredient, template)
          ));
          added.add(id);
        });
      });
    }

    if (addVanilla) {
      registries.lookup(Registries.PAINTING_VARIANT).ifPresent((variantLookup) -> {
        variantLookup.listElements().forEach((entry) -> {
          PaintingVariant variant = entry.value();
          Identifier id = variant.assetId();
          if (added.contains(id)) {
            return;
          }

          DataComponentPatch patch = DataComponentPatch.builder()
              .set(DataComponents.PAINTING_VARIANT, entry)
              .build();
          ItemStackTemplate template = new ItemStackTemplate(Items.PAINTING, patch);

          extra.add(new SyntheticRecipeLookup.SyntheticRecipe(
              owner,
              ResourceKey.create(Registries.RECIPE, id),
              new StonecutterRecipe(new Recipe.CommonInfo(true), ingredient, template)
          ));
          added.add(id);
        });
      });
    }

    if (extra.isEmpty()) {
      return original.call(recipes);
    }
    return original.call(new SyntheticRecipeLookup(recipes, extra));
  }
}
