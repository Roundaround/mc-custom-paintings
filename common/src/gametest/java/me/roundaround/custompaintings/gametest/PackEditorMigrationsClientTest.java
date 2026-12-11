package me.roundaround.custompaintings.gametest;

import static me.roundaround.custompaintings.gametest.PackFixtures.check;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import me.roundaround.allay.api.gametest.ClientGameTest;
import me.roundaround.custompaintings.client.gui.screen.editor.EditorFiles;
import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.client.gui.screen.editor.PackLoader;
import me.roundaround.custompaintings.client.gui.screen.editor.SaveAsScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.StartScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.MigrationScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.PackScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.SplitScreen;
import me.roundaround.custompaintings.client.gui.screen.editor.pack.State;
import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.trove.client.gui.scaffold.ScreenParent;
import me.roundaround.trove.client.gui.widget.IconButtonWidget;
import me.roundaround.trove.gametest.ClientTest;
import me.roundaround.trove.gametest.ClientTestContext;
import me.roundaround.trove.gametest.GameTestAssertionException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.tabs.Tab;
import net.minecraft.client.gui.components.tabs.TabNavigationBar;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Phase 5: the Migrations tab writes a migration in the editor, which won't take an invalid one; Edit
 * changes it; removing one asks first and can be undone. Then, on a saved pack, removing a painting can
 * replace its placed copies through a migration in the same undo step, and Save offers a migration for a
 * renamed painting: Esc goes back without saving, Add migration writes one, Skip saves without.
 */
@ClientGameTest
public class PackEditorMigrationsClientTest implements ClientTest {
  @Override
  public void runTest(ClientTestContext context) {
    context.waitFor((mc) -> mc.getOverlay() == null && mc.screen instanceof TitleScreen);
    context.setScreen(() -> new StartScreen(new ScreenParent(new TitleScreen()), context.minecraft()));
    context.waitForScreen(StartScreen.class);
    context.clickButton("Create New");
    context.waitForScreen(PackScreen.class);
    context.runOnClient((mc) -> state(mc).id.set("prints"));
    selectTab(context, "Migrations");

    context.clickWidget(widget(context, "New migration"));
    context.waitForScreen(MigrationScreen.class);
    List<EditBox> fields = context.widgets(EditBox.class);
    check(fields.size() == 4, "ID, description, and one empty pair: " + fields.size());
    check(!doneButton(context).active, "an empty pair can't be kept");
    context.runOnClient((mc) -> {
      fields.get(0).setValue("renames");
      fields.get(2).setValue("prints:lilly");
      fields.get(3).setValue("prints:lily");
    });
    check(doneButton(context).active, "a filled-in pair can be kept");
    context.clickButton("Done");
    context.waitForScreen(PackScreen.class);
    check(migrations(context).equals(List.of(new Migration("renames", "",
            List.of(List.of("prints:lilly", "prints:lily"))))),
        "Done adds the migration: " + migrations(context));

    context.clickWidget(widget(context, "Edit"));
    context.waitForScreen(MigrationScreen.class);
    List<EditBox> editFields = context.widgets(EditBox.class);
    context.runOnClient((mc) -> editFields.get(0).setValue("has space"));
    check(!doneButton(context).active, "an invalid ID can't be kept");
    context.runOnClient((mc) -> {
      editFields.get(0).setValue("renames_2");
      editFields.get(1).setValue("Fixed a typo");
    });
    context.clickButton("Done");
    context.waitForScreen(PackScreen.class);
    check(migrations(context).size() == 1 && migrations(context).getFirst().id().equals("renames_2")
            && migrations(context).getFirst().description().equals("Fixed a typo"),
        "Edit replaces it in place: " + migrations(context));

    context.clickWidget(widget(context, "Remove migration"));
    context.clickButton("Remove");
    context.waitForScreen(PackScreen.class);
    check(migrations(context).isEmpty(), "Remove takes it out");
    context.pressKeys("key.keyboard.left.control", "key.keyboard.z");
    check(migrations(context).size() == 1, "and Ctrl+Z brings it back");

    context.clickButton("Close");
    context.clickButton("Don't save");
    context.waitForScreen(StartScreen.class);

    this.writtenForYou(context);
    context.returnToTitle();
  }

  private void writtenForYou(ClientTestContext context) {
    Path dir = createTempDir(context);
    Path pack = PackFixtures.writePackAt(dir.resolve("prints"), "prints", "Prints",
        new PackFixtures.Painting("rose", "Rose", "", 1, 1),
        new PackFixtures.Painting("lilly", "Lily", "", 1, 1),
        new PackFixtures.Painting("fern", "Fern", "", 1, 1));
    context.onCleanup(() -> EditorFiles.removeRecent(pack));
    context.runOnClient((mc) -> mc.screen.onFilesDrop(List.of(pack)));
    context.waitForScreen(PackScreen.class);

    context.clickWidget(context.widgets(IconButtonWidget.class)
        .stream()
        .filter((button) -> button.getMessage().getString().equals("Remove"))
        .toList()
        .getLast());
    context.waitForScreen(ConfirmScreen.class);
    context.clickWidget(widget(context, "Don't replace placed copies"));
    check(widget(context, "Replace placed copies with Rose") != null, "the first other painting is offered");
    context.clickButton("Remove");
    context.waitForScreen(PackScreen.class);
    check(paintings(context).size() == 2, "Fern is removed");
    check(migrations(context).size() == 1 && migrations(context).getFirst().pairs()
            .equals(List.of(List.of("prints:fern", "prints:rose"))),
        "and its placed copies become Rose: " + migrations(context));
    context.pressKeys("key.keyboard.left.control", "key.keyboard.z");
    check(paintings(context).size() == 3 && migrations(context).isEmpty(), "one undo takes both back");

    context.runOnClient((mc) -> {
      PackData.Painting lilly = state(mc).paintings.get().get(1);
      state(mc).setPainting(1, new PackData.Painting("lily", lilly.name(), lilly.artist(), lilly.blockWidth(),
          lilly.blockHeight(), lilly.image(), lilly.png(), lilly.edits(), lilly.savedId()));
    });
    context.runOnClient((mc) -> ((PackScreen) mc.screen).save());
    context.waitForScreen(ConfirmScreen.class);
    String title = context.computeOnClient((mc) -> mc.screen.getTitle().getString());
    check(title.equals("Add a migration?"), "Save offers a migration for the rename: " + title);
    context.pressKeys("key.keyboard.escape");
    context.waitForScreen(PackScreen.class);
    check(context.computeOnClient((mc) -> state(mc).dirty.get()), "Esc goes back without saving");

    context.runOnClient((mc) -> ((PackScreen) mc.screen).save());
    context.waitForScreen(ConfirmScreen.class);
    context.clickButton("Add migration");
    context.waitForScreen(PackScreen.class);
    context.waitFor((mc) -> !state(mc).dirty.get());
    List<Migration> saved = load(pack).migrations();
    check(saved.size() == 1 && saved.getFirst().id().startsWith("renames_")
            && saved.getFirst().pairs().equals(List.of(List.of("prints:lilly", "prints:lily"))),
        "the migration is saved with the pack: " + saved);

    context.runOnClient((mc) -> {
      PackData.Painting rose = state(mc).paintings.get().getFirst();
      state(mc).setPainting(0, new PackData.Painting("rose2", rose.name(), rose.artist(), rose.blockWidth(),
          rose.blockHeight(), rose.image(), rose.png(), rose.edits(), rose.savedId()));
    });
    context.runOnClient((mc) -> ((PackScreen) mc.screen).save());
    context.waitForScreen(ConfirmScreen.class);
    context.clickButton("Skip");
    context.waitForScreen(PackScreen.class);
    context.waitFor((mc) -> !state(mc).dirty.get());
    check(load(pack).migrations().size() == 1 && load(pack).paintings().getFirst().id().equals("rose2"),
        "Skip saves without one");
    check(paintings(context).stream().allMatch((painting) -> painting.id().equals(painting.savedId())),
        "after a save, every painting counts as saved under its ID");

    this.split(context, dir);
  }

  private void split(ClientTestContext context, Path dir) {
    Path split = dir.resolve("flowers.zip");
    context.onCleanup(() -> EditorFiles.removeRecent(split));
    context.runOnClient((mc) -> state(mc).select(state(mc).paintings.get().subList(1, 3)));
    context.clickWidget(widget(context, "Split into new pack…"));
    context.waitForScreen(SplitScreen.class);
    check(!button(context, "Split…").active, "a new pack needs an ID");
    List<EditBox> fields = context.widgets(EditBox.class);
    context.runOnClient((mc) -> {
      fields.get(0).setValue("prints");
      fields.get(1).setValue("Flowers");
    });
    check(!button(context, "Split…").active, "nor can it share this pack's");
    context.runOnClient((mc) -> fields.get(0).setValue("flowers"));
    context.clickButton("Split…");
    context.waitForScreen(SaveAsScreen.class);
    context.clickButton("Save");
    context.waitForScreen(PackScreen.class);
    context.waitFor((mc) -> Files.exists(split) && state(mc).paintings.get().size() == 1);

    PackData flowers = load(split);
    check(flowers.id().equals("flowers") && flowers.name().equals("Flowers")
            && flowers.paintings().stream().map(PackData.Painting::id).toList().equals(List.of("lily", "fern")),
        "the new pack has the two paintings: " + flowers.paintings());
    check(flowers.migrations().size() == 1 && flowers.migrations().getFirst().pairs()
            .equals(List.of(List.of("prints:lily", "flowers:lily"), List.of("prints:fern", "flowers:fern"))),
        "with a migration from this pack: " + flowers.migrations());
    check(context.computeOnClient((mc) -> state(mc).dirty.get()), "this pack now needs saving");
    context.pressKeys("key.keyboard.left.control", "key.keyboard.z");
    check(paintings(context).size() == 3 && !context.computeOnClient((mc) -> state(mc).dirty.get()),
        "and one undo puts them back as saved");

    context.clickButton("Close");
    context.waitForScreen(StartScreen.class);
  }

  private static Button button(ClientTestContext context, String message) {
    return context.widgets(Button.class)
        .stream()
        .filter((button) -> button.getMessage().getString().equals(message))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no " + message + " button"));
  }

  private static List<PackData.Painting> paintings(ClientTestContext context) {
    return context.computeOnClient((mc) -> state(mc).paintings.get());
  }

  private static PackData load(Path path) {
    try {
      return PackLoader.load(path).pack();
    } catch (IOException e) {
      throw new GameTestAssertionException("could not read " + path, e);
    }
  }

  private static Path createTempDir(ClientTestContext context) {
    try {
      Path dir = Files.createTempDirectory("custompaintings-migrations-test");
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

  private static State state(Minecraft mc) {
    return ((PackScreen) mc.screen).getState();
  }

  private static List<Migration> migrations(ClientTestContext context) {
    return context.computeOnClient((mc) -> state(mc).migrations.get());
  }

  private static Button doneButton(ClientTestContext context) {
    return context.widgets(Button.class)
        .stream()
        .filter((button) -> button.getMessage().getString().equals("Done"))
        .findFirst()
        .orElseThrow(() -> new GameTestAssertionException("no Done button"));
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
}
