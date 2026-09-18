package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ServerGameTest;
import me.roundaround.custompaintings.entity.decoration.painting.PackData;
import me.roundaround.custompaintings.entity.decoration.painting.PaintingData;
import me.roundaround.custompaintings.server.registry.ServerPaintingRegistry;
import me.roundaround.custompaintings.util.CustomId;
import me.roundaround.trove.gametest.ServerTest;
import me.roundaround.trove.gametest.ServerTestContext;

import static me.roundaround.custompaintings.gametest.PackFixtures.check;
import static me.roundaround.custompaintings.gametest.PackFixtures.reloadClean;
import static me.roundaround.custompaintings.gametest.PackFixtures.reloadUntil;
import static me.roundaround.custompaintings.gametest.PackFixtures.writeBrokenPack;
import static me.roundaround.custompaintings.gametest.PackFixtures.writePack;

/**
 * Packs dropped into the world's {@code custompaintings/} folder load on {@code /custompaintings
 * reload}: every painting's metadata and image come through, a pack that fails to parse is skipped
 * without taking the others down, a second pack reusing an id is discarded, and vanilla variants
 * still resolve through the same registry lookup.
 */
@ServerGameTest
public class PackLoadingServerTest implements ServerTest {
  @Override
  public void runTest(ServerTestContext context) {
    writePack(context, "test-gallery", "testgallery", "Test Gallery",
        new PackFixtures.Painting("skyline", "City Skyline", "A. Painter", 3, 2),
        new PackFixtures.Painting("portrait", "Portrait", "B. Painter", 1, 2));
    writePack(context, "test-gallery-copy", "testgallery", "Impostor",
        new PackFixtures.Painting("other", "Other", "C. Painter", 1, 1));
    writeBrokenPack(context, "test-broken");

    context.onCleanup(() -> reloadClean(context));
    reloadUntil(context, (registry) -> registry.getPacks().containsKey("testgallery"));
    ServerPaintingRegistry registry = ServerPaintingRegistry.getInstance();

    PackData pack = registry.getPacks().get("testgallery");
    check(pack.name().equals("Test Gallery"), "expected the first pack with the id to win, but got " + pack.name());
    check(pack.paintings().size() == 2, "expected 2 paintings but the pack has " + pack.paintings().size());
    check(!pack.disabled(), "a freshly loaded pack should be enabled");
    check(registry.getPacks().size() == 1, "expected only the one valid pack but got " + registry.getPacks().keySet());

    PaintingData skyline = registry.get(new CustomId("testgallery", "skyline"));
    check(skyline != null && !skyline.isEmpty(), "testgallery:skyline did not load");
    check(skyline.width() == 3 && skyline.height() == 2, "skyline size was " + skyline.width() + "x" + skyline.height());
    check(skyline.name().equals("City Skyline") && skyline.artist().equals("A. Painter"), "skyline label was lost");
    check(!skyline.vanilla(), "a pack painting was reported as vanilla");
    check(registry.contains(new CustomId("testgallery", "portrait")), "testgallery:portrait did not load");
    check(!registry.contains(new CustomId("testgallery", "other")), "the discarded duplicate pack's painting leaked in");

    PaintingData kebab = registry.get(CustomId.parse("minecraft:kebab"));
    check(kebab != null && kebab.vanilla() && kebab.width() == 1, "vanilla kebab did not resolve through the registry");
  }
}
