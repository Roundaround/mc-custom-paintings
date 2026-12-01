package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.ClientWorld;
import me.roundaround.trove.gametest.GameTestAssertionException;
import me.roundaround.trove.util.PathAccessor;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A new world's first save runs before vanilla creates the world's data directory; the server
 * info file must still be written then rather than waiting for the next autosave.
 */
@ClientGameTest
public class ServerInfoSaveClientTest implements ClientTest {
  @Override
  public void runTest(ClientTestContext context) {
    try (ClientWorld world = context.worldBuilder().creative().create()) {
      context.waitTicks(5);

      Path worldDir = PathAccessor.get().getWorldDir();
      if (worldDir == null) {
        throw new GameTestAssertionException("no world directory attached");
      }
      Path serverInfo = worldDir.resolve("data").resolve(Constants.MOD_ID + "_server.dat");
      if (!Files.isRegularFile(serverInfo)) {
        throw new GameTestAssertionException("server info was not saved with the new world: " + serverInfo);
      }
    }
  }
}
