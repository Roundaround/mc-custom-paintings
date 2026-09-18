package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ServerGameTest;
import me.roundaround.custompaintings.entity.decoration.painting.PaintingData;
import me.roundaround.custompaintings.server.ServerPaintingManager;
import me.roundaround.custompaintings.util.CustomId;
import me.roundaround.trove.gametest.GameTestAssertionException;
import me.roundaround.trove.gametest.ServerTest;
import me.roundaround.trove.gametest.ServerTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.decoration.painting.PaintingVariant;
import net.minecraft.world.entity.decoration.painting.PaintingVariants;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static me.roundaround.custompaintings.gametest.PackFixtures.check;
import static me.roundaround.custompaintings.gametest.PackFixtures.reloadClean;
import static me.roundaround.custompaintings.gametest.PackFixtures.reloadUntil;
import static me.roundaround.custompaintings.gametest.PackFixtures.writePack;

/**
 * The server-side painting model: assigning pack data to a placed painting resizes its hitbox to
 * the pack's dimensions, the data is re-attached to a painting reloaded from disk (and imported
 * from pre-saved-data entity NBT), a painting whose pack is gone is reported as unknown, and {@code fixUnknownPaintings} re-points it at a known painting.
 * No mock player is spawned so the data broadcasts have no one to reach.
 */
@ServerGameTest
public class PaintingDataServerTest implements ServerTest {
  private static final BlockPos WALL = new BlockPos(8, 200, 8);

  @Override
  public void runTest(ServerTestContext context) {
    context.forceLoadChunk(WALL);
    writePack(context, "test-data", "testdata", "Data Pack",
        new PackFixtures.Painting("wide", "Wide", "W. Painter", 3, 2));
    context.onCleanup(() -> reloadClean(context));
    reloadUntil(context, (registry) -> registry.getPacks().containsKey("testdata"));
    PaintingData wide = context.computeOnServer((server) ->
        me.roundaround.custompaintings.server.registry.ServerPaintingRegistry.getInstance()
            .get(new CustomId("testdata", "wide")));

    Painting painting = context.computeOnServer((server) -> {
      ServerLevel level = server.overworld();
      for (int x = -2; x <= 2; x++) {
        for (int y = -1; y <= 2; y++) {
          level.setBlockAndUpdate(WALL.offset(x, y, -1), Blocks.STONE.defaultBlockState());
        }
      }
      Holder<PaintingVariant> kebab = level.registryAccess()
          .lookupOrThrow(Registries.PAINTING_VARIANT)
          .getOrThrow(PaintingVariants.KEBAB);
      Painting entity = new Painting(level, WALL, Direction.SOUTH, kebab);
      if (!level.addFreshEntity(entity)) {
        throw new GameTestAssertionException("could not add the test painting");
      }
      return entity;
    });
    context.onCleanup(() -> context.runOnServer((server) -> {
      painting.discard();
      ServerLevel level = server.overworld();
      for (int x = -2; x <= 2; x++) {
        for (int y = -1; y <= 2; y++) {
          level.setBlockAndUpdate(WALL.offset(x, y, -1), Blocks.AIR.defaultBlockState());
        }
      }
    }));

    context.runOnServer((server) -> {
      ServerLevel level = server.overworld();
      ServerPaintingManager manager = level.custompaintings$getPaintingManager();
      double before = painting.getBoundingBox().getXsize();
      manager.setPaintingData(painting, wide);
      double after = painting.getBoundingBox().getXsize();
      check(painting.custompaintings$getData().equals(wide), "the painting did not take the pack data");
      check(before < 1.5 && after > 2.5, "hitbox did not grow to the 3-wide painting: " + before + " -> " + after);

      // The data lives in the level's saved data keyed by entity UUID (the entity's own NBT
      // deliberately carries none), so a painting coming back from disk is re-attached on load.
      TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
      painting.saveWithoutId(output);
      CompoundTag saved = output.buildResult();
      Painting reloaded = new Painting(EntityTypes.PAINTING, level);
      reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
      check(reloaded.custompaintings$getData().isEmpty(), "entity NBT unexpectedly carried pack data");
      manager.onEntityLoad(reloaded);
      check(reloaded.custompaintings$getData().equals(wide), "pack data was not re-attached to the reloaded painting");

      // Worlds from before the saved-data store still have it on the entity; that path imports it.
      CompoundTag legacy = saved.copy();
      legacy.put("PaintingData", PaintingData.CODEC.encodeStart(NbtOps.INSTANCE, wide).getOrThrow());
      Painting fromLegacy = new Painting(EntityTypes.PAINTING, level);
      fromLegacy.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), legacy));
      fromLegacy.setUUID(UUID.randomUUID());
      manager.onEntityLoad(fromLegacy);
      check(fromLegacy.custompaintings$getData().equals(wide), "legacy on-entity pack data was not imported");
      for (Painting extra : List.of(reloaded, fromLegacy)) {
        extra.discard();
        manager.onEntityUnload(extra);
      }

      CustomId ghostId = new CustomId("testghost", "vanished");
      PaintingData ghost = new PaintingData(ghostId, 2, 2, "Vanished", "G. Painter");
      manager.setPaintingData(painting, ghost);
      Map<CustomId, Integer> unknown = manager.getUnknownPaintingCounts();
      check(Integer.valueOf(1).equals(unknown.get(ghostId)), "a painting from a missing pack was not reported unknown: " + unknown);

      int fixed = manager.fixUnknownPaintings(level, ghostId, wide.id());
      check(fixed == 1, "fixUnknownPaintings fixed " + fixed + " paintings");
      check(painting.custompaintings$getData().equals(wide), "the unknown painting was not re-pointed at the known one");
      check(manager.getUnknownPaintingCounts().get(ghostId) == null, "the fixed painting is still reported unknown");
    });
  }
}
