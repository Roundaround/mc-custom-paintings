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
import me.roundaround.custompaintings.client.gui.screen.editor.painting.CropScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.PaintingScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.ScaleScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.painting.State;
import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Phase 3 end to end: the Image tab's one-click edits, Ctrl+Z and Ctrl+Y, removing an edit, the Crop
 * box dragged on the preview, changing an edit in its tool, Scale, and edits that stay
 * editable after Done.
 */
@ClientGameTest
public class PackEditorImageToolsClientTest implements ClientTest {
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

    openPainting(context);
    // A square painting, so the 40 × 20 image doesn't fit its shape.
    context.runOnClient((mc) -> {
      state(mc).blockWidth.set(1);
      state(mc).blockHeight.set(1);
    });
    selectTab(context, "Image");
    check(texts(context).contains("No edits yet"), "a new painting has no edits: " + texts(context));
    check(!originalButton(context).active, "with no edits there's no original to compare with");

    context.clickButton("Rotate 90°");
    check(size(context).equals("20x40"), "Rotate turns it on its side: " + size(context));
    check(texts(context).contains("1 · Rotate 90° clockwise"), "the edit is listed: " + texts(context));
    check(originalButton(context).active, "an edit can be compared with the original");

    context.pressKeys("key.keyboard.left.control", "key.keyboard.z");
    check(operations(context).isEmpty() && size(context).equals("40x20"), "Ctrl+Z undoes it: " + size(context));
    context.pressKeys("key.keyboard.left.control", "key.keyboard.y");
    check(operations(context).size() == 1, "Ctrl+Y redoes it");

    context.clickButton("Flip ↔");
    context.clickWidget(iconButtons(context, "Remove").getFirst());
    context.waitTicks(1);
    check(operations(context).equals(List.of(new EditOperation.Flip(true))),
        "removing the rotation leaves the flip: " + operations(context));

    // Crop starts as the largest square, centred; dragging it far left stops at the image's edge.
    context.clickButton("Crop…");
    context.waitForScreen(CropScreen.class);
    context.waitTicks(2);
    check(fieldValue(context, "Left").equals("10") && fieldValue(context, "Width").equals("20"),
        "the crop starts as the centred square: " + fieldValue(context, "Left") + ", " + fieldValue(context, "Width"));
    // Steppers that couldn't change anything are off: the square already spans the image's height.
    List<Boolean> minus = steppers(context, "Decrease");
    List<Boolean> plus = steppers(context, "Increase");
    check(minus.equals(List.of(true, false, true, true)) && plus.equals(List.of(true, false, false, false)),
        "Left can move both ways, Top neither, and the square can't grow: - " + minus + ", + " + plus);
    AbstractWidget preview = preview(context);
    double centreX = preview.getX() + preview.getWidth() / 2.0;
    double centreY = preview.getY() + (preview.getHeight() - 13) / 2.0;
    context.drag(centreX, centreY, preview.getX() + 2, centreY);
    check(fieldValue(context, "Left").equals("0"), "dragging moves the box to the left edge: " + fieldValue(context,
        "Left"));
    context.clickButton("Apply");
    context.waitForScreen(PaintingScreen.class);
    selectTab(context, "Image");
    check(operations(context).getLast().equals(new EditOperation.Crop(0, 0, 20, 20)),
        "Apply adds the crop: " + operations(context));
    check(size(context).equals("20x20"), "the image is cropped square: " + size(context));

    // Change reopens the crop where it was; Cancel leaves it alone.
    context.clickWidget(iconButtons(context, "Change").getFirst());
    context.waitForScreen(CropScreen.class);
    context.waitTicks(2);
    check(fieldValue(context, "Left").equals("0"), "Change opens the crop as it was");
    context.clickButton("Cancel");
    context.waitForScreen(PaintingScreen.class);
    check(operations(context).size() == 2, "Cancel changes nothing");

    // Scale starts at the painting's size at the pack's target, with Box for a shrink.
    context.clickButton("Scale…");
    context.waitForScreen(ScaleScreen.class);
    context.waitTicks(2);
    // Until one is picked, the filter follows the size: Bilinear to enlarge by 3.2, Box to shrink.
    context.clickWidget(preset(context, "64"));
    check(filterLabel(context).equals("Filter: Bilinear"), "enlarging suggests Bilinear: " + filterLabel(context));
    context.clickWidget(preset(context, "16"));
    check(filterLabel(context).equals("Filter: Box"), "shrinking suggests Box: " + filterLabel(context));
    context.clickButton("Apply");
    context.waitForScreen(PaintingScreen.class);
    check(operations(context).getLast().equals(new EditOperation.Scale(16, 16, EditOperation.Filter.BOX)),
        "Apply scales to 16 × 16 with Box: " + operations(context));

    context.clickButton("Done");
    context.waitForScreen(PackScreen.class);
    PackData.Painting painting = context.computeOnClient((mc) -> ((PackScreen) mc.screen).getState()
        .paintings.get().getFirst());
    check(painting.edits() != null && painting.edits().operations().size() == 3,
        "Done keeps the edits with the painting: " + painting.edits());
    check(painting.edits().original().width() == 40, "and the image they start from");

    openPainting(context);
    selectTab(context, "Image");
    check(operations(context).size() == 3 && texts(context).contains("3 · Scale to 16 × 16, Box"),
        "reopening the painting lists its edits again: " + texts(context));
    context.clickButton("Cancel");
    context.waitForScreen(PackScreen.class);

    context.clickButton("Close");
    context.clickButton("Don't save");
    context.waitForScreen(StartScreen.class);
    context.returnToTitle();
  }

  private static void openPainting(ClientTestContext context) {
    context.clickWidget(iconButtons(context, "Edit").getFirst());
    context.waitForScreen(PaintingScreen.class);
    context.waitTicks(2);
  }

  private static State state(Minecraft mc) {
    return ((PaintingScreen) mc.screen).getState();
  }

  private static List<EditOperation> operations(ClientTestContext context) {
    return context.computeOnClient((mc) -> state(mc).operations.get());
  }

  private static String size(ClientTestContext context) {
    return context.computeOnClient((mc) -> {
      Image image = state(mc).image.get();
      return image.width() + "x" + image.height();
    });
  }

  private static List<String> texts(ClientTestContext context) {
    return context.widgets(LabelWidget.class).stream().map((label) -> label.getText().getString()).toList();
  }

  private static List<IconButtonWidget> iconButtons(ClientTestContext context, String message) {
    List<IconButtonWidget> buttons = context.widgets(IconButtonWidget.class)
        .stream()
        .filter((button) -> button.active && button.getMessage().getString().equals(message))
        .toList();
    if (buttons.isEmpty()) {
      throw new GameTestAssertionException("no active " + message + " button among " + context.widgets(
          IconButtonWidget.class).stream().map((b) -> b.getMessage().getString() + (b.active ? "" : " (off)")).toList()
          + " on " + context.currentScreen());
    }
    return buttons;
  }

  private static AbstractWidget originalButton(ClientTestContext context) {
    return context.widgets(AbstractWidget.class)
        .stream()
        .filter((widget) -> widget.getMessage().getString().equals("Original"))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no Original button"));
  }

  private static EditBox field(ClientTestContext context, String label) {
    return context.widgets(EditBox.class)
        .stream()
        .filter((box) -> box.getMessage().getString().equals(label))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no " + label + " field"));
  }

  private static String fieldValue(ClientTestContext context, String label) {
    EditBox box = field(context, label);
    return context.computeOnClient((mc) -> box.getValue());
  }

  private static AbstractWidget preset(ClientTestContext context, String pixels) {
    return context.widgets(AbstractWidget.class)
        .stream()
        .filter((widget) -> widget.getMessage().getString().equals(pixels))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no " + pixels + " preset"));
  }

  private static String filterLabel(ClientTestContext context) {
    return context.widgets(AbstractWidget.class)
        .stream()
        .map((widget) -> widget.getMessage().getString())
        .filter((message) -> message.startsWith("Filter: "))
        .findFirst()
        .orElse("none");
  }

  /** Whether each field's - or + is on, top to bottom. */
  private static List<Boolean> steppers(ClientTestContext context, String message) {
    return context.widgets(IconButtonWidget.class)
        .stream()
        .filter((button) -> button.getMessage().getString().equals(message))
        .map((button) -> button.active)
        .toList();
  }

  private static AbstractWidget preview(ClientTestContext context) {
    return context.widgets(AbstractWidget.class)
        .stream()
        .filter((widget) -> widget.getClass().getSimpleName().equals("Preview"))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no tool preview"));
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
      Path dir = Files.createTempDirectory("custompaintings-image-tools-test");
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
