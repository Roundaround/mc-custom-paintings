package me.roundaround.custompaintings.gametest;

import static me.roundaround.custompaintings.gametest.PackFixtures.check;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.PacksScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.InstallScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.LibraryScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.PackIconWidget;
import me.roundaround.custompaintings.client.gui.screen.editor.SaveAsScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.StartScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.ValidationScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.generated.Constants;
import me.roundaround.custompaintings.resource.library.PackLibrary;
import me.roundaround.custompaintings.server.registry.ServerPaintingRegistry;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.FlowListWidget;
import me.roundaround.trove.client.gui.widget.drawable.LabelWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.ClientWorld;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Phase 7: a pack in {@code paintingpacks/} installs into the open world from the Pack Library and loads
 * straight away; Manage Painting Packs offers Update once the library's copy changes, and installs a
 * library pack the world doesn't have yet. Saving a library pack in the editor offers to install it into worlds
 * with an older copy; library packs that share an ID are marked, and Save As warns before making one. The editor's
 * start screen lists the library.
 */
@ClientGameTest
public class PackLibraryClientTest implements ClientTest {
  private static final String FIRST = "cptest_library";
  private static final String SECOND = "cptest_library_two";
  private static final String TWIN = "cptest_library_twin";

  @Override
  public void runTest(ClientTestContext context) {
    context.waitFor((mc) -> mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen);
    Path library = PackLibrary.dir();
    Path first = library.resolve(FIRST);
    Path second = library.resolve(SECOND);
    Path twin = library.resolve(TWIN);
    deleteTree(first);
    deleteTree(second);
    deleteTree(twin);
    context.onCleanup(() -> {
      deleteTree(first);
      deleteTree(second);
      deleteTree(twin);
      deleteTree(library.resolve(FIRST + ".bak"));
    });
    PackFixtures.writePackAt(first, FIRST, "Library Test", new PackFixtures.Painting("dawn", "Dawn", "Tester", 1, 1));

    try (ClientWorld world = context.worldBuilder().creative().create()) {
      Path worldPacks = context.computeOnClient((mc) -> mc.getSingleplayerServer()
          .getWorldPath(LevelResource.ROOT)
          .resolve(Constants.MOD_ID)
          .toAbsolutePath()
          .normalize());

      context.setScreen(() -> new LibraryScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
      context.waitForScreen(LibraryScreen.class);
      StartScreen.PackEntry entry = waitForEntry(context, first);
      context.runOnClient((mc) -> ((LibraryScreen) mc.gui.screen()).getList().setSelected(entry));
      waitForLabel(context, FIRST + " · 1 painting · not in any world");

      context.clickButton("Install to World…");
      context.waitForScreen(InstallScreen.class);
      waitForActive(context, "Install (1)");
      check(labelContaining(context, "This world") != null, "the open world is listed and marked");
      context.clickWidget(widget(context, "Install (1)"));
      context.waitForScreen(LibraryScreen.class);
      check(Files.isDirectory(worldPacks.resolve(FIRST)), "Install copies the pack into the world's folder");
      context.waitFor((mc) -> ServerPaintingRegistry.getInstance().getPacks().containsKey(FIRST), 20 * 30);
      waitForLabel(context, FIRST + " · 1 painting · in 1 world");

      PackFixtures.writePackAt(first, FIRST, "Library Test",
          new PackFixtures.Painting("dawn", "Dawn", "Tester", 1, 1),
          new PackFixtures.Painting("dusk", "Dusk", "Tester", 2, 1));
      PackFixtures.writePackAt(second, SECOND, "Second Library Test",
          new PackFixtures.Painting("noon", "Noon", "Tester", 1, 1));

      context.setScreen(() -> new PacksScreen(null, true));
      context.waitForScreen(PacksScreen.class);
      waitForLabel(context, "Your library has a newer copy");
      context.clickWidget(widget(context, "Update from your library"));
      context.waitFor((mc) -> {
        var pack = ServerPaintingRegistry.getInstance().getPacks().get(FIRST);
        return pack != null && pack.paintings().size() == 2;
      }, 20 * 30);

      waitForLabel(context, "Not installed · 1 painting");
      check(labelContaining(context, "Second Library Test") != null, "the second library pack is listed");
      // The lists are rebuilt as the update's images arrive, which can swallow a click.
      boolean installed = false;
      for (int attempt = 0; attempt < 3 && !installed; attempt++) {
        double[] arrow = rowIcon(context, "Second Library Test");
        context.moveMouse(arrow[0], arrow[1]);
        context.waitTicks(2);
        context.clickAt(arrow[0], arrow[1]);
        installed = waitUntil(context, () -> ServerPaintingRegistry.getInstance().getPacks().containsKey(SECOND));
      }
      check(installed && Files.isDirectory(worldPacks.resolve(SECOND)), "the library row's arrow installs the pack");

      context.setScreen(() -> new LibraryScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
      context.waitForScreen(LibraryScreen.class);
      StartScreen.PackEntry edited = waitForEntry(context, first);
      context.runOnClient((mc) -> ((LibraryScreen) mc.gui.screen()).getList().setSelected(edited));
      context.clickButton("Edit");
      context.waitForScreen(PackScreen.class);
      context.runOnClient((mc) -> ((PackScreen) mc.gui.screen()).getState().name.set("Library Test Edited"));
      context.clickButton("Save");
      context.waitFor((mc) -> mc.gui.screen() instanceof PackScreen || mc.gui.screen() instanceof ValidationScreen);
      if (context.computeOnClient((mc) -> mc.gui.screen() instanceof ValidationScreen)) {
        context.clickButton("Continue anyway");
      }
      context.waitForScreen(PackScreen.class);
      waitForActive(context, "Install to worlds…");
      context.clickWidget(widget(context, "Install to worlds…"));
      context.waitForScreen(InstallScreen.class);
      waitForActive(context, "Install (1)");
      context.clickWidget(widget(context, "Install (1)"));
      context.waitForScreen(PackScreen.class);
      context.waitFor((mc) -> {
        var pack = ServerPaintingRegistry.getInstance().getPacks().get(FIRST);
        return pack != null && pack.name().equals("Library Test Edited");
      }, 20 * 30);
      check(findWidget(context, "Install to worlds…") == null, "the offer goes once it's used");

      context.clickButton("Save As…");
      context.waitForScreen(SaveAsScreen.class);
      context.runOnClient((mc) -> mc.gui.screen()
          .children()
          .stream()
          .filter((child) -> child instanceof EditBox)
          .map(EditBox.class::cast)
          .findFirst()
          .orElseThrow()
          .setValue(FIRST + "_copy"));
      waitForLabel(context, FIRST + " in your library");
      context.clickButton("Cancel");
      context.waitForScreen(PackScreen.class);
      context.clickButton("Close");
      context.waitForScreen(LibraryScreen.class);

      PackFixtures.writePackAt(twin, SECOND, "Second Library Twin", new PackFixtures.Painting("noon", "Noon", "Tester", 1, 1));
      context.setScreen(() -> new LibraryScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
      context.waitForScreen(LibraryScreen.class);
      waitForLabel(context, "same ID as " + TWIN);
      waitForLabel(context, "same ID as " + SECOND);

      context.setScreen(() -> new StartScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
      context.waitForScreen(StartScreen.class);
      waitForEntry(context, second);
    }
  }

  private static StartScreen.PackEntry waitForEntry(ClientTestContext context, Path path) {
    for (int ticks = 0; ticks < 20 * 30; ticks++) {
      StartScreen.PackEntry entry = context.computeOnClient((mc) -> {
        StartScreen.PackList list = mc.gui.screen() instanceof LibraryScreen screen
            ? screen.getList()
            : mc.gui.screen() instanceof StartScreen screen ? screen.getList() : null;
        return list == null ? null : list.find(path.toAbsolutePath().normalize());
      });
      if (entry != null) {
        return entry;
      }
      context.waitTick();
    }
    throw new GameTestAssertionException("no list entry for " + path);
  }

  /**
   * Scrolls the row naming {@code name} into view, as other library packs can push it out, and gives its icon's
   * centre once it's drawn there. The list is rebuilt as packs reload, so this keeps at it until the row stays.
   */
  private static double[] rowIcon(ClientTestContext context, String name) {
    for (int ticks = 0; ticks < 20 * 30; ticks++) {
      double[] point = context.computeOnClient((mc) -> {
        for (GuiEventListener child : mc.gui.screen().children()) {
          if (!(child instanceof FlowListWidget<?> list)) {
            continue;
          }
          for (var row : list.children()) {
            if (!names(row.drawables(), name)) {
              continue;
            }
            if (row.getY() < list.getContentTop() || row.getBottom() > list.getContentBottom()) {
              list.setScrollAmount(list.getScrollAmount() + row.getY() - list.getContentTop());
              return null;
            }
            return row.drawables()
                .stream()
                .filter((drawable) -> drawable instanceof PackIconWidget)
                .map((drawable) -> (PackIconWidget) drawable)
                .filter((icon) -> icon.getY() >= row.getY() && icon.getBottom() <= row.getBottom())
                .findFirst()
                .map((icon) -> new double[]{icon.getX() + icon.getWidth() / 2.0, icon.getY() + icon.getHeight() / 2.0})
                .orElse(null);
          }
        }
        return null;
      });
      if (point != null) {
        return point;
      }
      context.waitTick();
    }
    throw new GameTestAssertionException("the row naming " + name + " never showed its icon");
  }

  private static boolean names(List<Renderable> drawables, String name) {
    return drawables.stream()
        .anyMatch((drawable) -> drawable instanceof LabelWidget label
            && label.getLines().stream().anyMatch((line) -> line.getString().contains(name)));
  }

  private static boolean waitUntil(ClientTestContext context, BooleanSupplier condition) {
    for (int ticks = 0; ticks < 20 * 10; ticks++) {
      if (context.computeOnClient((mc) -> condition.getAsBoolean())) {
        return true;
      }
      context.waitTick();
    }
    return false;
  }

  private static void waitForActive(ClientTestContext context, String message) {
    for (int ticks = 0; ticks < 20 * 30; ticks++) {
      AbstractWidget widget = findWidget(context, message);
      if (widget != null && widget.active) {
        return;
      }
      context.waitTick();
    }
    throw new GameTestAssertionException(message + " never became active");
  }

  private static void waitForLabel(ClientTestContext context, String text) {
    for (int ticks = 0; ticks < 20 * 30; ticks++) {
      if (labelContaining(context, text) != null) {
        return;
      }
      context.waitTick();
    }
    throw new GameTestAssertionException("nothing ever said \"" + text + "\"; labels: " + all(context,
        LabelWidget.class).stream().flatMap((label) -> label.getLines().stream()).map(Component::getString).toList());
  }

  /** The screen's widgets and those drawn in its lists' rows, which its own widget tree doesn't reach. */
  private static <T extends AbstractWidget> List<T> all(ClientTestContext context, Class<T> type) {
    ArrayList<T> found = new ArrayList<>(context.widgets(type));
    List<Renderable> rows = context.computeOnClient((mc) -> mc.gui.screen()
        .children()
        .stream()
        .filter((child) -> child instanceof FlowListWidget<?>)
        .flatMap((list) -> ((FlowListWidget<?>) list).children().stream())
        .flatMap((entry) -> entry.drawables().stream())
        .toList());
    rows.stream().filter(type::isInstance).map(type::cast).forEach(found::add);
    return found;
  }

  private static LabelWidget labelContaining(ClientTestContext context, String text) {
    return all(context, LabelWidget.class)
        .stream()
        .filter((label) -> label.isVisible() && label.getLines().stream().anyMatch((line) -> line.getString().contains(text)))
        .findFirst()
        .orElse(null);
  }

  private static AbstractWidget findWidget(ClientTestContext context, String message) {
    return all(context, AbstractWidget.class)
        .stream()
        .filter((widget) -> widget.isVisible() && widget.getMessage().getString().equals(message))
        .findFirst()
        .orElse(null);
  }

  private static AbstractWidget widget(ClientTestContext context, String message) {
    AbstractWidget widget = findWidget(context, message);
    if (widget == null) {
      throw new GameTestAssertionException("no " + message + " among " + context.widgets(AbstractWidget.class)
          .stream()
          .map((w) -> w.getMessage().getString())
          .toList());
    }
    return widget;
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
