package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ServerGameTest;
import me.roundaround.custompaintings.server.ServerInfo;
import me.roundaround.custompaintings.server.registry.ServerPaintingRegistry;
import me.roundaround.custompaintings.util.CustomId;
import me.roundaround.trove.gametest.ServerTest;
import me.roundaround.trove.gametest.ServerTestContext;

import static me.roundaround.custompaintings.gametest.PackFixtures.check;
import static me.roundaround.custompaintings.gametest.PackFixtures.reloadClean;
import static me.roundaround.custompaintings.gametest.PackFixtures.reloadUntil;
import static me.roundaround.custompaintings.gametest.PackFixtures.writePack;

/**
 * {@code /custompaintings disable} keeps the pack listed but pulls its paintings out of the
 * registry and remembers the choice in the server info; {@code enable} reverses it. The reload
 * each command triggers is asynchronous, so both are waited on through the registry.
 */
@ServerGameTest
public class PackEnableDisableServerTest implements ServerTest {
  @Override
  public void runTest(ServerTestContext context) {
    writePack(context, "test-toggle", "testtoggle", "Toggle Pack",
        new PackFixtures.Painting("dot", "Dot", "D. Painter", 1, 1));
    context.onCleanup(() -> reloadClean(context));
    reloadUntil(context, (registry) -> registry.getPacks().containsKey("testtoggle"));
    CustomId dot = new CustomId("testtoggle", "dot");
    String fileUid = ServerPaintingRegistry.getInstance().getPacks().get("testtoggle").packFileUid();
    context.onCleanup(() -> ServerInfo.getInstance().markPackEnabled(fileUid));

    context.runCommand("custompaintings disable testtoggle");
    context.waitFor((server) -> {
      var pack = ServerPaintingRegistry.getInstance().getPacks().get("testtoggle");
      return pack != null && pack.disabled();
    }, 200);
    ServerPaintingRegistry registry = ServerPaintingRegistry.getInstance();
    check(!registry.contains(dot), "a disabled pack's painting is still in the registry");
    check(registry.getInactivePacks().stream().anyMatch((p) -> p.id().equals("testtoggle")), "disabled pack not listed as inactive");
    check(ServerInfo.getInstance().getDisabledPacks().contains(fileUid), "the disabled pack was not remembered");

    context.runCommand("custompaintings enable testtoggle");
    context.waitFor((server) -> {
      var pack = ServerPaintingRegistry.getInstance().getPacks().get("testtoggle");
      return pack != null && !pack.disabled();
    }, 200);
    check(registry.contains(dot), "an enabled pack's painting is missing from the registry");
    check(registry.getActivePacks().stream().anyMatch((p) -> p.id().equals("testtoggle")), "enabled pack not listed as active");
    check(!ServerInfo.getInstance().getDisabledPacks().contains(fileUid), "the enabled pack is still remembered as disabled");
  }
}
