package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.editor.UnsavedChangesScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorFiles;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorTextures;
import me.roundaround.custompaintings.client.gui.screen.editor.StartScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.State;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.PaintingScreen;
import me.roundaround.custompaintings.client.gui.widget.ImageButtonWidget;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.TitleScreen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Walks the (dev-only) pack editor: drop a pack folder onto the start screen, visit each tab, open the
 * image editor for a painting and for a painting whose PNG is missing from the pack, reorder, and
 * close. Guards three regressions: opening a painting with no image crashed the client; every return
 * from the painting screen left the previous pack screen's subscriptions on the shared state; and
 * every change to the painting list leaked a reference on each thumbnail texture still in use.
 */
@ClientGameTest
public class PackEditorClientTest implements ClientTest {
  private static final String PACK_ID = "editortest";

  @Override
  public void runTest(ClientTestContext context) {
    Path pack = writePack(context);
    context.onCleanup(() -> EditorFiles.removeRecent(pack));

    // The first test can start while the initial resource load is still running; when it finishes,
    // the client replaces whatever screen is open with the title screen.
    context.waitFor((mc) -> mc.getOverlay() == null && mc.screen instanceof TitleScreen);

    context.setScreen(() -> new StartScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
    context.waitForScreen(StartScreen.class);
    context.runOnClient((mc) -> {
      check(mc.screen instanceof StartScreen, "the editor start screen is still open");
      mc.screen.onFilesDrop(List.of(pack));
    });
    context.waitForScreen(PackScreen.class);

    selectTab(context, "Paintings");
    check(imageButtons(context).size() == 3, "the paintings tab lists every painting in the pack");
    checkHeldTextures(context, 2, "one texture per painting with an image");

    int observers = paintingsObserverCount(context);
    for (int trip = 0; trip < 2; trip++) {
      selectTab(context, "Paintings");
      context.clickWidget(imageButtons(context).getFirst());
      context.waitForScreen(PaintingScreen.class);
      if (trip == 0) {
        selectTab(context, "Image");
        context.clickButton("Invert");
        context.waitTicks(2);
      }
      context.clickButton("Cancel");
      context.waitForScreen(PackScreen.class);
      check(paintingsObserverCount(context) == observers,
          "returning from the painting screen leaves no stale subscriptions on the pack state");
    }

    selectTab(context, "Paintings");
    // Row buttons live inside list entries, out of clickButton(String)'s reach.
    context.clickWidget(context.widgets(IconButtonWidget.class)
        .stream()
        .filter((button) -> button.active && button.getMessage().getString().equals("Move down"))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no active Move down button")));
    context.waitTicks(1);
    checkHeldTextures(context, 2, "reordering keeps exactly one reference per thumbnail texture");

    // The missing painting stays last; its image file was never written, so the image tools are off.
    context.clickWidget(imageButtons(context).getLast());
    context.waitForScreen(PaintingScreen.class);
    selectTab(context, "Image");
    check(context.widgets(Button.class)
            .stream()
            .filter((button) -> button.getMessage().getString().equals("Invert"))
            .noneMatch((button) -> button.active),
        "Invert is off for a painting with no image");
    check(context.widgets(Button.class)
            .stream()
            .anyMatch((button) -> button.active && button.getMessage().getString().equals("Replace…")),
        "Replace… stays on, to give it an image");
    context.clickButton("Cancel");
    context.waitForScreen(PackScreen.class);

    // The reorder left unsaved changes, so Close asks first.
    context.clickButton("Close");
    context.waitForScreen(UnsavedChangesScreen.class);
    context.clickButton("Don't save");
    context.waitForScreen(StartScreen.class);
    checkHeldTextures(context, startScreenIcons(context),
        "closing the editor releases every thumbnail texture, leaving only the start screen's pack icons");

    context.returnToTitle();
  }

  private static Path writePack(ClientTestContext context) {
    try {
      Path dir = Files.createTempDirectory("custompaintings-editor-test");
      context.onCleanup(() -> deleteTree(dir));
      Files.createDirectories(dir.resolve("images"));
      Files.writeString(dir.resolve("custompaintings.json"), """
          {
            "id": "%s",
            "name": "Editor Test",
            "description": "A pack for exercising the in-game editor",
            "paintings": [
              {"id": "sunrise", "name": "Sunrise", "artist": "Tester", "width": 2, "height": 1},
              {"id": "portrait", "name": "Portrait", "artist": "Tester", "width": 1, "height": 2},
              {"id": "missing", "name": "Missing Image", "artist": "Nobody", "width": 1, "height": 1}
            ]
          }
          """.formatted(PACK_ID));
      writePng(dir.resolve("images").resolve("sunrise.png"), 32, 16, 0xFFE08030, 0xFF3060C0);
      writePng(dir.resolve("images").resolve("portrait.png"), 16, 32, 0xFF40A040, 0xFFF0E0A0);
      return dir;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not write the editor test pack", e);
    }
  }

  private static void writePng(Path file, int width, int height, int top, int bottom) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    for (int x = 0; x < width; x++) {
      for (int y = 0; y < height; y++) {
        image.setRGB(x, y, y < height / 2 ? top : bottom);
      }
    }
    ImageIO.write(image, "png", file.toFile());
  }

  private static void deleteTree(Path dir) {
    try (Stream<Path> paths = Files.walk(dir)) {
      paths.sorted(Comparator.reverseOrder()).forEach((path) -> path.toFile().delete());
    } catch (IOException ignored) {
    }
  }

  // TabButton isn't an AbstractButton, so ClientTestContext#clickWidget can't press it; go through the bar.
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
      throw new GameTestAssertionException("no \"" + title + "\" tab on " + mc.screen);
    });
    context.waitTicks(1);
  }

  private static List<ImageButtonWidget> imageButtons(ClientTestContext context) {
    return context.widgets(ImageButtonWidget.class);
  }

  private static int paintingsObserverCount(ClientTestContext context) {
    return context.computeOnClient((mc) -> {
      State state = (State) readField(mc.screen, PackScreen.class, "state");
      return ((Map<?, ?>) readField(state.paintings, null, "observers")).size();
    });
  }

  private static int startScreenIcons(ClientTestContext context) {
    return context.computeOnClient((mc) -> (int) ((StartScreen) mc.screen).getList()
        .children()
        .stream()
        .filter((entry) -> entry instanceof StartScreen.PackEntry)
        .map((entry) -> ((StartScreen.PackEntry) entry).getPack().icon())
        .filter((icon) -> icon != null && !icon.isEmpty())
        .map(EditorTextures::textureId)
        .distinct()
        .count());
  }

  private static void checkHeldTextures(ClientTestContext context, int expected, String message) {
    Map<?, ?> refCounts = context.computeOnClient(
        (mc) -> Map.copyOf((Map<?, ?>) readField(null, EditorTextures.class, "refCounts")));
    check(refCounts.size() == expected && refCounts.values().stream().allMatch((count) -> count.equals(1)),
        message + "; ref counts: " + refCounts);
  }

  /** Reads a private field; with {@code owner} null, searches {@code target}'s class hierarchy. */
  private static Object readField(Object target, Class<?> owner, String name) {
    for (Class<?> type = owner != null ? owner : target.getClass(); type != null; type = type.getSuperclass()) {
      try {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
      } catch (NoSuchFieldException e) {
        if (owner != null) {
          break;
        }
      } catch (IllegalAccessException e) {
        throw new GameTestAssertionException("could not read " + name, e);
      }
    }
    throw new GameTestAssertionException("no field " + name + " on " + (owner != null ? owner : target.getClass()));
  }

  private static void check(boolean condition, String message) {
    if (!condition) {
      throw new GameTestAssertionException(message);
    }
  }
}
