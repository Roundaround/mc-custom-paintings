package me.roundaround.custompaintings.gametest;

import static me.roundaround.custompaintings.gametest.PackFixtures.check;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.editor.ImportReviewScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.StartScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.PaintingScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.State;
import me.roundaround.custompaintings.resource.file.Frame;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Phase 4 end to end: the Frame tab turns a frame on, picks a scheme and a style, Undo takes the run
 * of frame changes back, turning it on again remembers them, a vanilla painting's ring is copied, and
 * the frame stays with the painting after Done.
 */
@ClientGameTest
public class PackEditorFrameClientTest implements ClientTest {
  @Override
  public void runTest(ClientTestContext context) {
    Path dir = createTempDir(context);
    Path png = writeImage(dir.resolve("Banner.png"), 40, 20);

    context.waitFor((mc) -> mc.getOverlay() == null && mc.screen instanceof TitleScreen);
    context.setScreen(() -> new StartScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
    context.waitForScreen(StartScreen.class);
    context.clickButton("Create New");
    context.waitForScreen(PackScreen.class);
    context.runOnClient((mc) -> ((PackScreen) mc.screen).addImages(List.of(png)));
    context.waitForScreen(ImportReviewScreen.class);
    context.clickButton("Import (1)");
    context.waitForScreen(PackScreen.class);

    context.clickWidget(context.widgets(IconButtonWidget.class)
        .stream()
        .filter((button) -> button.getMessage().getString().equals("Edit"))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no Edit button")));
    context.waitForScreen(PaintingScreen.class);
    context.runOnClient((mc) -> {
      state(mc).blockWidth.set(2);
      state(mc).blockHeight.set(1);
    });
    selectTab(context, "Frame");
    int corner = context.computeOnClient((mc) -> state(mc).image.get().getARGB(0, 0));

    context.clickWidget(widget(context, "Frame: OFF"));
    context.waitTicks(1);
    check(frame(context) != null, "Frame: ON adds a frame");
    check(context.computeOnClient((mc) -> state(mc).image.get().getARGB(0, 0)) != corner, "the ring is drawn");

    context.clickWidget(widget(context, "Walnut"));
    context.clickWidget(widget(context, "Style: Thin"));
    context.waitTicks(1);
    check(frame(context).scheme() == Frame.Scheme.WALNUT && frame(context).style() == Frame.Style.THICK,
        "Walnut and Thick are chosen: " + frame(context));

    context.pressKeys("key.keyboard.left.control", "key.keyboard.z");
    check(frame(context) == null, "one Ctrl+Z takes the run of frame changes back");
    context.clickWidget(widget(context, "Frame: OFF"));
    context.waitTicks(1);
    check(frame(context) != null && frame(context).scheme() == Frame.Scheme.WALNUT,
        "turning it on again brings the last settings back: " + frame(context));

    // 2 × 1 vanilla paintings exist, so a copied ring starts on the first of them.
    context.clickWidget(widget(context, "Colors: Palette"));
    context.clickWidget(widget(context, "Colors: Sampled"));
    context.waitTicks(1);
    check(frame(context).source() == Frame.Source.VANILLA && frame(context).vanilla() != null,
        "a vanilla painting's ring is copied: " + frame(context));

    context.clickButton("Done");
    context.waitForScreen(PackScreen.class);
    PackData.Painting painting = context.computeOnClient((mc) -> ((PackScreen) mc.screen).getState()
        .paintings.get().getFirst());
    check(painting.edits() != null && painting.edits().frame() != null,
        "Done keeps the frame with the painting: " + painting.edits());

    context.clickButton("Close");
    context.clickButton("Don't save");
    context.waitForScreen(StartScreen.class);
    context.returnToTitle();
  }

  private static State state(Minecraft mc) {
    return ((PaintingScreen) mc.screen).getState();
  }

  private static Frame frame(ClientTestContext context) {
    return context.computeOnClient((mc) -> state(mc).frame.get());
  }

  private static AbstractWidget widget(ClientTestContext context, String message) {
    return context.widgets(AbstractWidget.class)
        .stream()
        .filter((widget) -> widget.visible && widget.getMessage().getString().equals(message))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no " + message + " among " + context.widgets(
            AbstractWidget.class).stream().map((w) -> w.getMessage().getString()).toList()));
  }

  private static void selectTab(ClientTestContext context, String title) {
    // 26.1's TabNavigationBar isn't an AbstractWidget, so ClientTestContext#widget can't find it.
    TabNavigationBar bar = context.computeOnClient((mc) -> mc.screen.children().stream()
        .filter(TabNavigationBar.class::isInstance)
        .map(TabNavigationBar.class::cast)
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no tab bar on " + mc.screen)));
    context.runOnClient((mc) -> {
      List<Tab> tabs = bar.getTabs();
      for (int i = 0; i < tabs.size(); i++) {
        if (tabs.get(i).getTabTitle().getString().equals(title)) {
          bar.selectTab(i, false);
          return;
        }
      }
      throw new GameTestAssertionException("no tab titled " + title);
    });
    context.waitTicks(2);
  }

  private static Path createTempDir(ClientTestContext context) {
    try {
      Path dir = Files.createTempDirectory("custompaintings-frame-test");
      context.onCleanup(() -> {
        try (Stream<Path> walk = Files.walk(dir)) {
          walk.sorted(Comparator.reverseOrder()).forEach((path) -> path.toFile().delete());
        } catch (IOException ignored) {
        }
      });
      return dir;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not create a temp folder", e);
    }
  }

  private static Path writeImage(Path file, int width, int height) {
    try {
      BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
      for (int x = 0; x < width; x++) {
        for (int y = 0; y < height; y++) {
          image.setRGB(x, y, x < width / 2 ? 0xFFE08030 : 0xFF3060C0);
        }
      }
      ImageIO.write(image, "png", file.toFile());
      return file;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not write " + file, e);
    }
  }
}
