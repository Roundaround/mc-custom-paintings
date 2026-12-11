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
import me.roundaround.custompaintings.client.gui.screen.editor.LegacyPacksScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.PackLocation;
import me.roundaround.custompaintings.client.gui.screen.editor.PanelList;
import me.roundaround.custompaintings.client.gui.screen.editor.SaveAsScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.ValidationScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.resource.file.Metadata;
import me.roundaround.custompaintings.resource.file.Pack;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.legacy.LegacyPackConverter;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Phase 6: a legacy pack with one imageless painting is listed with a warning, and Save to starts at the library
 * outside a world. Open in editor keeps that painting, shows the import banner, and Save As starts in the Save to
 * folder under the legacy file's name; Quick convert leaves it out, Re-convert keeps a backup, and Open converted
 * opens the result.
 */
@ClientGameTest
public class LegacyPacksClientTest implements ClientTest {
  private static final String FOLDER = "cptest_legacy";

  @Override
  public void runTest(ClientTestContext context) {
    context.waitFor((mc) -> mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen);
    Path source = writeLegacyPack(context);
    Path output = LegacyPackConverter.convertedPacksDir().resolve(FOLDER + ".zip");
    Path backup = output.resolveSibling(FOLDER + ".zip.bak");
    deleteTree(output);
    deleteTree(backup);
    context.onCleanup(() -> {
      deleteTree(source);
      deleteTree(output);
      deleteTree(backup);
    });

    context.setScreen(() -> new LegacyPacksScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
    context.waitForScreen(LegacyPacksScreen.class);
    waitForRow(context, "1 painting has no image");
    context.clickWidget(widget(context, "Save to: Library"));
    widget(context, "Save to: Converted packs folder");

    context.clickWidget(rowButton(context, "Open in editor"));
    context.waitForScreen(PackScreen.class);
    check(context.computeOnClient((mc) -> {
      PackScreen screen = (PackScreen) mc.gui.screen();
      PackLocation location = screen.getState().location.get();
      return location != null && location.legacy() && screen.getState().paintings.get().size() == 2;
    }), "Open in editor keeps the imageless painting");
    check(labelContaining(context, "Imported from legacy pack " + FOLDER) != null, "the import banner shows");

    // An imageless painting is an error the Save check won't pass, so take it out first.
    context.runOnClient((mc) -> {
      PackScreen screen = (PackScreen) mc.gui.screen();
      screen.getState().paintings.set(screen.getState().paintings.get()
          .stream()
          .filter((painting) -> painting.image() != null)
          .toList());
    });
    check(labelContaining(context, "Imported from legacy pack " + FOLDER) != null, "the banner stays until a save");

    context.clickButton("Save As…");
    context.waitFor((mc) -> mc.gui.screen() instanceof SaveAsScreen || mc.gui.screen() instanceof ValidationScreen);
    if (context.computeOnClient((mc) -> mc.gui.screen() instanceof ValidationScreen)) {
      context.clickButton("Continue anyway");
    }
    context.waitForScreen(SaveAsScreen.class);
    EditBox nameField = context.widget(EditBox.class);
    String fileName = context.computeOnClient((mc) -> nameField.getValue());
    check(fileName.equals(FOLDER), "Save As starts with the legacy file's name: " + fileName);
    widget(context, "Save to: A folder");
    context.clickButton("Cancel");
    context.waitForScreen(PackScreen.class);

    context.clickWidget(widget(context, "Dismiss"));
    check(labelContaining(context, "Imported from legacy pack") == null, "Dismiss hides the banner");
    context.pressKeys("key.keyboard.left.control", "key.keyboard.z");
    check(context.computeOnClient((mc) -> ((PackScreen) mc.gui.screen()).getState().paintings.get().size() == 2),
        "Ctrl+Z puts the imageless painting back");
    check(labelContaining(context, "Imported from legacy pack") == null, "and the dismissed banner stays hidden");
    context.clickButton("Close");
    context.waitForScreen(LegacyPacksScreen.class);

    waitForRow(context, "1 painting has no image");
    context.clickWidget(rowButton(context, "Quick convert"));
    waitForRow(context, "to " + FOLDER + ".zip");
    Metadata converted = PackReader.readMetadata(output);
    check(converted != null && !converted.isLegacy(), "Quick convert writes a current-format pack");
    Pack pack = converted.pack();
    check(pack.paintings().size() == 1 && pack.paintings().getFirst().id().equals("present"),
        "and leaves out the painting with no image: " + pack.paintings());
    check(pack.migrations().size() == 1, "the legacy migration carries over");
    check(PackReader.readMetadata(source).fileUid().stringValue().equals(pack.sourceLegacyPack()),
        "and it points back at the legacy pack");

    context.clickWidget(rowButton(context, "Re-convert"));
    context.waitFor((mc) -> Files.exists(backup));
    waitForRow(context, "to " + FOLDER + ".zip");

    context.clickWidget(rowButton(context, "Open converted"));
    context.waitForScreen(PackScreen.class);
    check(context.computeOnClient((mc) -> {
      PackLocation location = ((PackScreen) mc.gui.screen()).getState().location.get();
      return location != null && !location.legacy() && location.path().equals(output);
    }), "Open converted opens the converted pack");
    check(labelContaining(context, "Imported from legacy pack") == null, "with no import banner");
    context.clickButton("Close");
    context.waitForScreen(LegacyPacksScreen.class);

    context.returnToTitle();
  }

  /** Waits until the test pack's row says {@code text}. */
  private static void waitForRow(ClientTestContext context, String text) {
    for (int ticks = 0; ticks < 20 * 30; ticks++) {
      LabelWidget label = labelContaining(context, FOLDER + " ·");
      if (label != null && label.getText().getString().contains(text)) {
        return;
      }
      context.waitTick();
    }
    throw new GameTestAssertionException("the legacy pack's row never said \"" + text + "\"");
  }

  private static LabelWidget labelContaining(ClientTestContext context, String text) {
    return context.widgets(LabelWidget.class)
        .stream()
        .filter((label) -> label.isVisible() && label.getText().getString().contains(text))
        .findFirst()
        .orElse(null);
  }

  /** A button in the test pack's row: other legacy packs in resourcepacks/ have rows too. */
  private static AbstractWidget rowButton(ClientTestContext context, String message) {
    PanelList panel = context.widget(PanelList.class);
    return context.computeOnClient((mc) -> {
      for (PanelList.Row row : panel.children()) {
        List<? extends GuiEventListener> children = row.children();
        boolean ours = children.stream()
            .anyMatch((child) -> child instanceof LabelWidget label && label.getText().getString().contains(FOLDER + " ·"));
        if (!ours) {
          continue;
        }
        return children.stream()
            .filter((child) -> child instanceof AbstractWidget widget && widget.getMessage().getString().equals(message))
            .map(AbstractWidget.class::cast)
            .findFirst()
            .orElseThrow(() -> new GameTestAssertionException("the legacy pack's row has no " + message));
      }
      throw new GameTestAssertionException("no row for the legacy pack");
    });
  }

  private static AbstractWidget widget(ClientTestContext context, String message) {
    return context.widgets(AbstractWidget.class)
        .stream()
        .filter((widget) -> widget.isVisible() && widget.getMessage().getString().equals(message))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no " + message + " among " + context.widgets(
            AbstractWidget.class).stream().map((w) -> w.getMessage().getString()).toList()));
  }

  private static Path writeLegacyPack(ClientTestContext context) {
    Path dir = context.minecraft().getResourcePackDirectory().resolve(FOLDER);
    deleteTree(dir);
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
            ],
            "migrations": [ { "id": "old", "description": "Renamed", "pairs": [["cptest:before", "cptest:present"]] } ]
          }
          """);
      BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
      ImageIO.write(image, "png", textures.resolve("present.png").toFile());
    } catch (IOException e) {
      throw new GameTestAssertionException("failed to write the legacy test pack: " + e);
    }
    return dir;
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
