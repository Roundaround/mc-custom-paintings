package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.server.registry.ServerPaintingRegistry;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.ClientWorld;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;

/**
 * A world that already has a pack in its folder loads it as the world opens, with no reload. On
 * NeoForge and Forge the world folder used to be unknown until the server started, after the packs
 * had been read, so they loaded only after Reload Packs.
 */
@ClientGameTest
public class WorldPacksOnOpenClientTest implements ClientTest {
  private static final String PACK_ID = "testonopen";

  @Override
  public void runTest(ClientTestContext context) {
    Path worldDir;
    try (ClientWorld world = context.worldBuilder().creative().create()) {
      worldDir = context.computeOnClient(
          (mc) -> mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize());
    }
    PackFixtures.writePackAt(worldDir.resolve(Constants.MOD_ID).resolve(PACK_ID), PACK_ID, "Test On Open",
        new PackFixtures.Painting("sunrise", "Sunrise", "Tester", 2, 1));

    String levelId = worldDir.getFileName().toString();
    context.runOnClient((mc) -> mc.createWorldOpenFlows()
        .openWorld(levelId, () -> mc.setScreenAndShow(new TitleScreen())));
    context.waitFor((mc) -> inWorld(mc) || mc.gui.screen() instanceof BackupConfirmScreen, 20 * 60);
    if (context.computeOnClient((mc) -> mc.gui.screen() instanceof BackupConfirmScreen)) {
      context.clickButtonByKey("selectWorld.backupJoinSkipButton");
    }
    context.waitFor(WorldPacksOnOpenClientTest::inWorld, 20 * 60);

    if (!ServerPaintingRegistry.getInstance().getPacks().containsKey(PACK_ID)) {
      throw new GameTestAssertionException("the world's pack didn't load when it opened; packs: "
          + ServerPaintingRegistry.getInstance().getPacks().keySet());
    }
    context.returnToTitle();
  }

  private static boolean inWorld(Minecraft mc) {
    return mc.level != null && mc.player != null && mc.getSingleplayerServer() != null
        && mc.getSingleplayerServer().isReady();
  }
}
