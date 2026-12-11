package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorFiles;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackLoader;
import me.roundaround.custompaintings.client.gui.screen.editor.ReplacePackScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.SaveAsScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.StartScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.ValidationScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.ProblemsScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.State;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.PaintingScreen;
import me.roundaround.custompaintings.client.gui.widget.TextButton;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Saves a pack through the editor: the validation gate stops a pack with an imageless painting, whose
 * problem line opens a page explaining its problems; the painting is removed and another edited on the
 * Details tab; Save writes the folder in place (copying the untouched image byte for byte); and Save As,
 * after the Save check, writes a .zip beside the folder (warning that the old copy may still be there),
 * replaces that .zip with a backup after asking, then saves a folder that removes the .zip it came from.
 */
@ClientGameTest
public class PackEditorSaveClientTest implements ClientTest {
  @Override
  public void runTest(ClientTestContext context) {
    Path dir = createTempDir(context);
    Path pack = writePack(dir.resolve("savetest"));
    Path copy = dir.resolve("copy.zip");
    context.onCleanup(() -> {
      EditorFiles.removeRecent(pack);
      EditorFiles.removeRecent(copy);
    });
    byte[] sunriseBytes = readBytes(pack.resolve("images").resolve("sunrise.png"));

    context.waitFor((mc) -> mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen);
    context.setScreen(() -> new StartScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
    context.waitForScreen(StartScreen.class);
    context.runOnClient((mc) -> mc.gui.screen().onFilesDrop(List.of(pack)));
    context.waitForScreen(PackScreen.class);

    // The imageless painting is an error, so Save stops at the gate with no way to save anyway.
    context.runOnClient((mc) -> ((PackScreen) mc.gui.screen()).save());
    context.waitForScreen(ValidationScreen.class);
    check(labelled(context, AbstractWidget.class, "Save anyway").isEmpty(), "errors leave no Save anyway");
    List<String> gateTexts = context.widgets(LabelWidget.class).stream().map((label) -> label.getText().getString()).toList();
    check(gateTexts.contains("Errors") && gateTexts.contains("#2 • Missing image") && gateTexts.contains("Missing Image"),
        "an Errors section, headed by the painting's number and its one problem, with its name under it: " + gateTexts);
    context.clickButton("Back");
    context.waitForScreen(PackScreen.class);

    // Its problem line opens a page with the painting at the top and each problem explained in full.
    context.clickWidget(labelled(context, TextButton.class, "Missing image").getFirst());
    context.waitForScreen(ProblemsScreen.class);
    String title = context.computeOnClient((mc) -> mc.gui.screen().getTitle().getString());
    check(title.equals("Problems with #2"), "the problems page numbers its painting: " + title);
    List<String> texts = context.widgets(LabelWidget.class).stream().map((label) -> label.getText().getString()).toList();
    check(texts.contains("missing") && texts.contains("Missing Image"), "the page shows the painting's ID and name: " + texts);
    check(texts.stream().anyMatch((text) -> text.startsWith("There's no image for this painting")),
        "the problem is explained in full: " + texts);
    check(labelled(context, AbstractWidget.class, "Go to").isEmpty(), "the problems page has no Go to");
    context.clickButton("Back");
    context.waitForScreen(PackScreen.class);

    // Remove it with its row's Remove button; the imageless painting is the last row.
    context.clickWidget(labelled(context, IconButtonWidget.class, "Remove").getLast());
    context.waitForScreen(ConfirmScreen.class);
    context.clickButton("Remove");
    context.waitForScreen(PackScreen.class);
    check(state(context).paintings.get().size() == 1, "the painting is removed");

    // Rename the remaining painting and widen it on the Details tab.
    context.clickWidget(labelled(context, IconButtonWidget.class, "Edit").getFirst());
    context.waitForScreen(PaintingScreen.class);
    List<EditBox> fields = context.widgets(EditBox.class);
    context.runOnClient((mc) -> fields.get(1).setValue("Renamed Sunrise"));
    context.clickWidget(labelled(context, IconButtonWidget.class, "More blocks").getFirst());
    context.waitTicks(1);
    List<String> details = context.widgets(LabelWidget.class).stream().map((label) -> label.getText().getString()).toList();
    check(details.stream().anyMatch((text) -> text.startsWith("Will be stretched in game")),
        "Details lists the stretching as a problem: " + details);
    context.clickButton("Done");
    context.waitForScreen(PackScreen.class);
    PackData.Painting edited = state(context).paintings.get().getFirst();
    check(edited.name().equals("Renamed Sunrise") && edited.blockWidth() == 3, "Details edits reach the pack: " + edited);

    // Three blocks wide stretches the 32 × 16 image, so Save asks once about the warnings first.
    context.runOnClient((mc) -> ((PackScreen) mc.gui.screen()).save());
    context.waitForScreen(ValidationScreen.class);
    context.clickButton("Save anyway");
    context.waitForScreen(PackScreen.class);
    context.waitFor((mc) -> !state(mc).dirty.get());
    PackData saved = load(pack);
    check(saved.paintings().size() == 1, "the saved pack has one painting");
    check(saved.paintings().getFirst().name().equals("Renamed Sunrise"), "the rename is saved");
    check(saved.paintings().getFirst().blockWidth() == 3, "the new width is saved");
    check(!Files.exists(pack.resolve("images").resolve("missing.png")), "nothing is written for the removed painting");
    check(Arrays.equals(sunriseBytes, readBytes(pack.resolve("images").resolve("sunrise.png"))),
        "an untouched image is copied byte for byte");

    // Save As runs the Save check first. Past the warnings, saving the folder pack as a .zip beside it warns
    // that the old folder may still be there; left unticked, the folder stays and the .zip becomes the open file.
    openSaveAs(context);
    EditBox name = context.widget(EditBox.class);
    context.runOnClient((mc) -> name.setValue("copy"));
    switchFormat(context, ".zip");
    List<String> saveAsTexts = context.widgets(LabelWidget.class).stream().map((label) -> label.getText().getString()).toList();
    check(saveAsTexts.stream().anyMatch((text) -> text.contains("savetest") && text.contains("only one of them would load")),
        "changing the format warns that the old copy may still be there: " + saveAsTexts);
    check(!labelled(context, Checkbox.class, "Remove savetest when saving").isEmpty(), "with a box to remove it");
    context.clickButton("Save");
    context.waitForScreen(PackScreen.class);
    context.waitFor((mc) -> Files.isRegularFile(copy) && copy.equals(state(mc).location.get().path()));
    check(load(copy).equals(state(context).getPack()), "the .zip holds the open pack");
    check(Files.isDirectory(pack), "unticked, the old folder is left alone");
    check(EditorFiles.recentPacks().getFirst().equals(copy.toAbsolutePath().normalize()), "Save As adds to Recent");

    // Save As over the same .zip asks before replacing it; Replace, with a backup, keeps the old one as .zip.bak.
    openSaveAs(context);
    context.clickButton("Save");
    context.waitForScreen(ReplacePackScreen.class);
    context.clickWidget(labelled(context, Checkbox.class, "Create a backup").getFirst());
    context.clickButton("Replace");
    context.waitForScreen(PackScreen.class);
    context.waitFor((mc) -> Files.isRegularFile(copy.resolveSibling("copy.zip.bak")));
    check(load(copy).equals(state(context).getPack()), "the replaced .zip holds the open pack");

    // Back to a folder, this time ticking the box: the .zip it came from goes as part of the save.
    openSaveAs(context);
    switchFormat(context, "Folder");
    context.clickWidget(labelled(context, Checkbox.class, "Remove copy.zip when saving").getFirst());
    context.clickButton("Save");
    context.waitForScreen(PackScreen.class);
    Path copyFolder = dir.resolve("copy");
    context.waitFor((mc) -> copyFolder.equals(state(mc).location.get().path()));
    check(Files.isDirectory(copyFolder) && !Files.exists(copy), "the folder replaces the .zip it was saved from");

    // Nothing changed since, so Close goes straight back.
    context.clickButton("Close");
    context.waitForScreen(StartScreen.class);
    context.returnToTitle();
  }

  private static void openSaveAs(ClientTestContext context) {
    context.runOnClient((mc) -> ((PackScreen) mc.gui.screen()).saveAs());
    context.waitForScreen(ValidationScreen.class);
    context.clickButton("Continue anyway");
    context.waitForScreen(SaveAsScreen.class);
  }

  private static void switchFormat(ClientTestContext context, String to) {
    CycleButton<?> format = context.widgets(CycleButton.class)
        .stream()
        .filter((button) -> button.getMessage().getString().startsWith("Format"))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no Format button on the Save As screen"));
    context.clickWidget(format);
    check(format.getMessage().getString().contains(to), "Format switched to " + to + ": " + format.getMessage().getString());
  }

  private static State state(ClientTestContext context) {
    return context.computeOnClient(PackEditorSaveClientTest::state);
  }

  // For predicates, which already run on the render thread.
  private static State state(Minecraft mc) {
    return ((PackScreen) mc.gui.screen()).getState();
  }

  private static <T extends AbstractWidget> List<T> labelled(ClientTestContext context, Class<T> type, String label) {
    return context.widgets(type)
        .stream()
        .filter((widget) -> widget.active && widget.isVisible() && widget.getMessage().getString().equals(label))
        .toList();
  }

  private static PackData load(Path path) {
    try {
      return PackLoader.load(path).pack();
    } catch (IOException e) {
      throw new GameTestAssertionException("could not read " + path, e);
    }
  }

  private static byte[] readBytes(Path path) {
    try {
      return Files.readAllBytes(path);
    } catch (IOException e) {
      throw new GameTestAssertionException("could not read " + path, e);
    }
  }

  private static Path createTempDir(ClientTestContext context) {
    try {
      Path dir = Files.createTempDirectory("custompaintings-save-test");
      context.onCleanup(() -> deleteTree(dir));
      return dir;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not create a temp folder", e);
    }
  }

  private static Path writePack(Path dir) {
    try {
      Files.createDirectories(dir.resolve("images"));
      Files.writeString(dir.resolve("custompaintings.json"), """
          {
            "format": 1,
            "id": "savetest",
            "name": "Save Test",
            "paintings": [
              {"id": "sunrise", "name": "Sunrise", "artist": "Tester", "width": 2, "height": 1},
              {"id": "missing", "name": "Missing Image", "artist": "Nobody", "width": 1, "height": 1}
            ]
          }
          """);
      BufferedImage image = new BufferedImage(32, 16, BufferedImage.TYPE_INT_ARGB);
      for (int x = 0; x < 32; x++) {
        for (int y = 0; y < 16; y++) {
          image.setRGB(x, y, y < 8 ? 0xFFE08030 : 0xFF3060C0);
        }
      }
      ImageIO.write(image, "png", dir.resolve("images").resolve("sunrise.png").toFile());
      return dir;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not write the save test pack", e);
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
