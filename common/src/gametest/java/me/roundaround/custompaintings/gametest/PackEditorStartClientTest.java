package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorFiles;
import me.roundaround.custompaintings.client.gui.screen.editor.StartScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The start screen's pack list: a row is selected with a click and opened with Edit Selected or a
 * double-click, a missing recent pack is removed with Remove from List, its tooltip shows the full path,
 * and a folder pack opens from its custompaintings.json.
 */
@ClientGameTest
public class PackEditorStartClientTest implements ClientTest {
  private static final int DOUBLE_CLICK_TICKS = 6;

  @Override
  public void runTest(ClientTestContext context) {
    Path dir = createTempDir(context);
    Path pack = writePack(dir.resolve("starttest")).toAbsolutePath().normalize();
    Path gone = dir.resolve("gone.zip").toAbsolutePath().normalize();
    context.onCleanup(() -> {
      EditorFiles.removeRecent(pack);
      EditorFiles.removeRecent(gone);
    });
    EditorFiles.addRecent(gone);
    EditorFiles.addRecent(pack);

    context.waitFor((mc) -> mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen);
    context.setScreen(() -> new StartScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
    context.waitForScreen(StartScreen.class);
    context.waitFor((mc) -> row(mc, pack) != null && row(mc, gone) != null);
    check(!primary(context).active, "Edit Selected waits for a selection");
    check(context.computeOnClient((mc) -> row(mc, pack).getPack().icon() != null), "the pack's icon is read");

    selectRow(context, gone);
    check(primary(context).getMessage().getString().equals("Remove from List") && primary(context).active,
        "a missing pack offers Remove from List: " + primary(context).getMessage().getString());
    context.clickWidget(primary(context));
    context.waitFor((mc) -> row(mc, gone) == null);
    check(!EditorFiles.recentPacks().contains(gone), "Remove from List forgets the pack");
    check(!primary(context).active, "nothing is selected after removing");

    selectRow(context, pack);
    check(primary(context).getMessage().getString().equals("Edit Selected") && primary(context).active,
        "selecting a pack enables Edit Selected");
    context.screenshot("start-screen-selected");
    double[] center = context.computeOnClient((mc) -> {
      StartScreen.PackEntry row = row(mc, pack);
      // Labels count only their text as hovered; this lands on the start of the path line.
      return new double[]{row.getContentLeft() + 48, row.getContentCenterY() + 6};
    });
    context.moveMouse(center[0], center[1]);
    List<String> tooltip = context.tooltip();
    check(String.join("", tooltip).equals(pack.toString()), "the row's tooltip is the full path: " + tooltip);
    check(tooltip.stream().limit(tooltip.size() - 1).allMatch((line) -> line.endsWith(File.separator)),
        "the tooltip breaks the path only after a separator: " + tooltip);

    context.clickWidget(primary(context));
    context.waitForScreen(PackScreen.class);
    check(context.computeOnClient((mc) -> ((PackScreen) mc.gui.screen()).getState().id.get()).equals("starttest"),
        "Edit Selected opens the selected pack");
    context.clickButton("Close");
    context.waitForScreen(StartScreen.class);

    // Double-click opens it too.
    context.waitFor((mc) -> row(mc, pack) != null);
    context.waitTicks(DOUBLE_CLICK_TICKS);
    clickRow(context, pack);
    clickRow(context, pack);
    context.waitForScreen(PackScreen.class);
    context.clickButton("Close");
    context.waitForScreen(StartScreen.class);

    // Browse… opens a folder pack by its custompaintings.json; a drop goes through the same path.
    context.runOnClient((mc) -> mc.gui.screen().onFilesDrop(List.of(pack.resolve("custompaintings.json"))));
    context.waitForScreen(PackScreen.class);
    check(context.computeOnClient((mc) -> ((PackScreen) mc.gui.screen()).getState().location.get().path())
        .equals(pack), "picking custompaintings.json opens its folder");
    check(EditorFiles.recentPacks().getFirst().equals(pack), "Recent holds the folder, not the json");
    context.clickButton("Close");
    context.waitForScreen(StartScreen.class);
    context.returnToTitle();
  }

  private static StartScreen.PackEntry row(Minecraft mc, Path path) {
    return mc.gui.screen() instanceof StartScreen screen ? screen.getList().find(path) : null;
  }

  /** A single click: the game counts any two clicks within 250 ms as a double-click, wherever they land. */
  private static void selectRow(ClientTestContext context, Path path) {
    context.waitTicks(DOUBLE_CLICK_TICKS);
    clickRow(context, path);
  }

  private static void clickRow(ClientTestContext context, Path path) {
    double[] point = context.computeOnClient((mc) -> {
      StartScreen.PackEntry row = row(mc, path);
      if (row == null) {
        throw new GameTestAssertionException("no row for " + path);
      }
      // Library packs in the run folder can push the row out of view.
      StartScreen.PackList list = ((StartScreen) mc.gui.screen()).getList();
      list.setScrollAmount(list.getScrollAmount() + row.getY() - list.getContentTop());
      return new double[]{row.getContentLeft() + 8, row.getContentCenterY()};
    });
    context.clickAt(point[0], point[1]);
  }

  private static Button primary(ClientTestContext context) {
    return context.widgets(Button.class)
        .stream()
        .filter((button) -> List.of("Edit Selected", "Remove from List").contains(button.getMessage().getString()))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no Edit Selected button"));
  }

  private static Path writePack(Path dir) {
    try {
      Files.createDirectories(dir.resolve("images"));
      Files.writeString(dir.resolve("custompaintings.json"), """
          {
            "id": "starttest",
            "name": "Start Test",
            "paintings": [{"id": "sunrise", "name": "Sunrise", "width": 1, "height": 1}]
          }
          """);
      writePng(dir.resolve("images").resolve("sunrise.png"), 16, 16);
      writePng(dir.resolve("pack.png"), 32, 32);
      return dir;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not write the start test pack", e);
    }
  }

  private static void writePng(Path file, int width, int height) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    for (int x = 0; x < width; x++) {
      for (int y = 0; y < height; y++) {
        image.setRGB(x, y, y < height / 2 ? 0xFFE08030 : 0xFF3060C0);
      }
    }
    ImageIO.write(image, "png", file.toFile());
  }

  private static Path createTempDir(ClientTestContext context) {
    try {
      // Short, so no folder in the path is wider than a tooltip line.
      Path dir = Files.createTempDirectory("cpstart");
      context.onCleanup(() -> deleteTree(dir));
      return dir;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not create a temp folder", e);
    }
  }

  private static void deleteTree(Path dir) {
    try (Stream<Path> paths = Files.walk(dir)) {
      paths.sorted(Comparator.reverseOrder()).forEach((path) -> path.toFile().delete());
    } catch (IOException ignored) {
    }
  }

  private static void check(boolean condition, String message) {
    if (!condition) {
      throw new GameTestAssertionException(message);
    }
  }
}
