package me.roundaround.custompaintings.gametest;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.editor.ImportReviewScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.StartScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.State;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.PaintingScreen;
import me.roundaround.custompaintings.client.gui.widget.SelectBox;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.TitleScreen;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Phase 2 of the editor end to end: Import review (whose + and - step a block size) turns a PNG and a
 * JPEG into paintings, images unchanged, and refuses a WebP; the imports arrive selected, Select all
 * clears and restores the selection, Remove waits for one, filters narrow the list (including typing a
 * width), and the Details tab labels the image's size, resolution, target and shape.
 */
@ClientGameTest
public class PackEditorImportClientTest implements ClientTest {
  @Override
  public void runTest(ClientTestContext context) {
    Path dir = createTempDir(context);
    Path png = writeImage(dir.resolve("Sunrise.png"), "png", 32, 16);
    Path jpeg = writeImage(dir.resolve("harbour photo.jpg"), "jpeg", 50, 30);
    Path webp = writeBytes(dir.resolve("modern.webp"));

    context.waitFor((mc) -> mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen);
    context.setScreen(() -> new StartScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
    context.waitForScreen(StartScreen.class);
    context.clickButton("Create New");
    context.waitForScreen(PackScreen.class);

    context.runOnClient((mc) -> ((PackScreen) mc.gui.screen()).addImages(List.of(png, jpeg, webp)));
    context.waitForScreen(ImportReviewScreen.class);
    // Each block size has + and - stacked beside it; the JPEG comes first, by file name, suggested 3 wide.
    EditBox jpegWidth = labelled(context, EditBox.class, "Width");
    context.clickWidget(labelled(context, IconButtonWidget.class, "More blocks"));
    check(jpegWidth.getValue().equals("4"), "+ widens it: " + jpegWidth.getValue());
    context.clickWidget(labelled(context, IconButtonWidget.class, "Fewer blocks"));
    check(jpegWidth.getValue().equals("3"), "- narrows it back: " + jpegWidth.getValue());
    context.clickButton("Import (2)");
    context.waitForScreen(PackScreen.class);
    context.waitFor((mc) -> state(mc).paintings.get().size() == 2);

    List<PackData.Painting> paintings = context.computeOnClient((mc) -> state(mc).paintings.get());
    check(paintings.get(0).id().equals("harbour_photo") && paintings.get(1).id().equals("sunrise"),
        "imports are named after their files, in file-name order: " + paintings);
    check(paintings.get(0).png() == null, "the JPEG is converted, so it has no PNG bytes of its own yet");
    check(paintings.get(1).png() != null, "the PNG keeps its bytes");
    check(paintings.get(0).image().width() == 50 && paintings.get(0).image().height() == 30,
        "images come in exactly as they are: " + paintings.get(0).image().width() + " × " + paintings.get(0).image().height());
    check(context.computeOnClient((mc) -> state(mc).selection.get().size()) == 2, "imports arrive selected");

    // Select all works like a table's header checkbox: ticked while everything shown is selected.
    SelectBox selectAll = labelled(context, SelectBox.class, "Select all");
    check(selectAll.isSelected(), "Select all is ticked while every painting is selected");
    context.clickWidget(selectAll);
    context.waitTicks(1);
    check(selectionSize(context) == 0 && !selectAll.isSelected(), "Select all clears a full selection");
    check(!removeSelected(context).active, "Remove waits for a selection");
    context.clickWidget(selectAll);
    context.waitTicks(1);
    check(selectionSize(context) == 2 && removeSelected(context).active, "Select all selects every painting shown");
    context.runOnClient((mc) -> state(mc).clearSelection());

    // A filter that matches nothing here empties the list; clearing it brings both back.
    context.clickWidget(labelled(context, Checkbox.class, "Missing an image"));
    context.waitTicks(1);
    check(rowCount(context) == 0, "no painting is missing its image");
    context.clickWidget(labelled(context, Button.class, "Clear filters"));
    context.waitTicks(1);
    check(rowCount(context) == 2, "clearing the filters shows every painting");

    // Width's number box is off on Any; on = it takes typing and keeps Ctrl+A to itself.
    Button add = labelled(context, Button.class, "Add images…");
    context.scroll(add.getX() + 5, context.computeOnClient((mc) -> mc.gui.screen().height) / 2.0, -20);
    context.waitTicks(1);
    EditBox widthBox = labelled(context, EditBox.class, "Width");
    check(!widthBox.isActive(), "the Width box is off while the filter is Any");
    CycleButton<?> widthCompare = context.widgets(CycleButton.class)
        .stream()
        .filter((button) -> button.isVisible())
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no Width compare button"));
    context.clickAt(widthCompare.getX() + 5, widthCompare.getY() + 5);
    context.waitTicks(1);
    check(widthBox.isActive(), "choosing = turns the Width box on");
    context.clickAt(widthBox.getX() + widthBox.getWidth() - 3, widthBox.getY() + 5);
    context.pressKeys("key.keyboard.backspace");
    context.typeText("2");
    context.waitTicks(1);
    check(widthBox.isFocused() && widthBox.getValue().equals("2"), "the Width box takes typing: " + widthBox.getValue());
    check(rowCount(context) == 1, "width = 2 leaves only Sunrise");
    context.pressKeys("key.keyboard.left.control", "key.keyboard.a");
    check(selectionSize(context) == 0, "Ctrl+A in the Width box doesn't select paintings");
    context.clickWidget(labelled(context, Button.class, "Clear filters"));
    context.waitTicks(1);
    check(rowCount(context) == 2, "clearing the filters shows every painting again");

    // The JPEG (50 × 30) was suggested 3 × 2 blocks; Details gives its size, resolution and shape a line each.
    context.clickWidget(context.widgets(IconButtonWidget.class)
        .stream()
        .filter((button) -> button.getMessage().getString().equals("Edit"))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no Edit button")));
    context.waitForScreen(PaintingScreen.class);
    context.waitTicks(2);
    List<String> details = context.widgets(LabelWidget.class)
        .stream()
        .map((label) -> label.getText().getString())
        .toList();
    check(details.containsAll(List.of("Image", "Resolution", "Target", "Shape", "Problems", "50 × 30 px")),
        "Details labels the image's size, resolution, target and shape: " + details);
    context.clickButton("Done");
    context.waitForScreen(PackScreen.class);
    PackData.Painting edited = context.computeOnClient((mc) -> state(mc).paintings.get().getFirst());
    check(edited.blockWidth() == 3 && edited.blockHeight() == 2, "suggested 3 × 2 blocks: " + edited);

    // A new pack with imports has unsaved changes, so Close asks first.
    context.clickButton("Close");
    context.clickButton("Don't save");
    context.waitForScreen(StartScreen.class);
    context.returnToTitle();
  }

  private static State state(Minecraft mc) {
    return ((PackScreen) mc.gui.screen()).getState();
  }

  private static int selectionSize(ClientTestContext context) {
    return context.computeOnClient((mc) -> state(mc).selection.get().size());
  }

  /** The side panel's Remove, not a row's Remove icon. */
  private static Button removeSelected(ClientTestContext context) {
    return context.widgets(Button.class)
        .stream()
        .filter((button) -> !(button instanceof IconButtonWidget) && button.getMessage().getString().equals("Remove"))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no Remove button in the side panel"));
  }

  private static int rowCount(ClientTestContext context) {
    return (int) context.widgets(IconButtonWidget.class)
        .stream()
        .filter((button) -> button.getMessage().getString().equals("Edit"))
        .count();
  }

  private static <T extends AbstractWidget> T labelled(ClientTestContext context, Class<T> type, String label) {
    return context.widgets(type)
        .stream()
        .filter((widget) -> widget.isVisible() && widget.getMessage().getString().equals(label))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no " + type.getSimpleName() + " labelled " + label));
  }

  private static Path createTempDir(ClientTestContext context) {
    try {
      Path dir = Files.createTempDirectory("custompaintings-import-test");
      context.onCleanup(() -> deleteTree(dir));
      return dir;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not create a temp folder", e);
    }
  }

  private static Path writeImage(Path file, String format, int width, int height) {
    try {
      BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
      for (int x = 0; x < width; x++) {
        for (int y = 0; y < height; y++) {
          image.setRGB(x, y, x < width / 2 ? 0xE08030 : 0x3060C0);
        }
      }
      ImageIO.write(image, format, file.toFile());
      return file;
    } catch (IOException e) {
      throw new GameTestAssertionException("could not write " + file, e);
    }
  }

  private static Path writeBytes(Path file) {
    try {
      return Files.writeString(file, "RIFF....WEBP");
    } catch (IOException e) {
      throw new GameTestAssertionException("could not write " + file, e);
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
