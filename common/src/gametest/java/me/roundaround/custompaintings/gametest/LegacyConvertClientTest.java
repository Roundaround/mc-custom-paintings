package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.LegacyConvertScreen;
import me.roundaround.custompaintings.client.gui.widget.LoadingButtonWidget;
import me.roundaround.custompaintings.resource.legacy.LegacyPackConverter;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.gui.screens.TitleScreen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Converts a legacy pack with one imageless painting from the legacy conversion screen and checks
 * that the pack's row reports the skipped painting.
 */
@ClientGameTest
public class LegacyConvertClientTest implements ClientTest {
  private static final String FOLDER = "cptest_legacy";
  private static final String NOT_CONVERTED = "Not converted";
  private static final String SKIPPED = "Converted; 1 painting skipped (no image)";

  @Override
  public void runTest(ClientTestContext context) {
    context.waitFor((mc) -> mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen);
    writeLegacyPack(context);

    context.setScreen(() -> new LegacyConvertScreen(context.minecraft(), new TitleScreen()));
    context.waitForScreen(LegacyConvertScreen.class);
    waitForStatus(context, NOT_CONVERTED, "the legacy pack never appeared as not converted");

    context.clickWidget(context.widget(LoadingButtonWidget.class));
    waitForStatus(context, SKIPPED, "the pack's row never reported the skipped painting");

    context.returnToTitle();
  }

  private static void waitForStatus(ClientTestContext context, String status, String failure) {
    for (int ticks = 0; ticks < 20 * 30; ticks++) {
      boolean shown = context.widgets(LabelWidget.class)
          .stream()
          .anyMatch((label) -> label.getText().getString().equals(status));
      if (shown) {
        return;
      }
      context.waitTick();
    }
    throw new GameTestAssertionException(failure);
  }

  private static void writeLegacyPack(ClientTestContext context) {
    Path dir = context.minecraft().getResourcePackDirectory().resolve(FOLDER);
    Path output = LegacyPackConverter.getInstance().getGlobalOutDir().resolve(FOLDER + ".zip");
    context.onCleanup(() -> {
      deleteTree(dir);
      deleteTree(output);
      deleteTree(output.resolveSibling(FOLDER + ".zip_old"));
    });

    try {
      Path textures = dir.resolve("assets").resolve("cptest").resolve("textures").resolve("painting");
      Files.createDirectories(textures);
      Files.writeString(dir.resolve("pack.mcmeta"), """
          { "pack": { "pack_format": 6, "description": "Legacy conversion test" } }
          """);
      Files.writeString(dir.resolve("custompaintings.json"), """
          {
            "id": "cptest",
            "name": "Legacy Test",
            "paintings": [
              { "id": "present", "width": 1, "height": 1 },
              { "id": "missing", "width": 1, "height": 1 }
            ]
          }
          """);
      BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
      ImageIO.write(image, "png", textures.resolve("present.png").toFile());
    } catch (IOException e) {
      throw new GameTestAssertionException("failed to write the legacy test pack: " + e);
    }
  }

  private static void deleteTree(Path path) {
    if (!Files.exists(path)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(path)) {
      walk.sorted(Comparator.reverseOrder()).forEach((p) -> {
        try {
          Files.deleteIfExists(p);
        } catch (IOException ignored) {
        }
      });
    } catch (IOException ignored) {
    }
  }
}
