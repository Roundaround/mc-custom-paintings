package me.roundaround.custompaintings.server.registry;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.HolderSet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.crafting.Recipe;

/**
 * A recipe registry view that lists extra, code-made recipes alongside the data-pack ones. 26.3's
 * {@code RecipeManager} builds its {@code RecipeMap} from this lookup, so wrapping it is how the
 * stonecutter painting recipes reach {@code byType}/{@code byKey}.
 */
public record SyntheticRecipeLookup(HolderLookup<Recipe<?>> delegate, List<Holder.Reference<Recipe<?>>> extra)
    implements HolderLookup<Recipe<?>> {
  @Override
  public Optional<Holder.Reference<Recipe<?>>> get(ResourceKey<Recipe<?>> key) {
    return this.delegate.get(key).or(() -> this.extra.stream().filter((r) -> r.key().equals(key)).findFirst());
  }

  @Override
  public Optional<HolderSet.Named<Recipe<?>>> get(TagKey<Recipe<?>> tag) {
    return this.delegate.get(tag);
  }

  @Override
  public Stream<Holder.Reference<Recipe<?>>> listElements() {
    return Stream.concat(this.delegate.listElements(), this.extra.stream());
  }

  @Override
  public Stream<HolderSet.Named<Recipe<?>>> listTags() {
    return this.delegate.listTags();
  }

  // Holder.Reference binds its key/value only through package-private setters; the protected
  // constructor is the one way to mint a bound stand-alone reference from outside net.minecraft.core.
  public static final class SyntheticRecipe extends Holder.Reference<Recipe<?>> {
    public SyntheticRecipe(HolderOwner<Recipe<?>> owner, ResourceKey<Recipe<?>> key, Recipe<?> value) {
      super(Type.STAND_ALONE, owner, key, value);
    }
  }
}
