package me.roundaround.custompaintings.client.gui.screen.editor.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import org.junit.jupiter.api.Test;

public class StateUndoTest extends BaseMinecraftTest {
  private static State state() {
    // No images, so no textures: the State needs no running client.
    PackData pack = PackData.create("mypack", "My Pack")
        .withPaintings(List.of(new PackData.Painting("a", "A", "", 1, 1, null)));
    return new State(pack, null);
  }

  private static PackData.Painting painting(String id) {
    return new PackData.Painting(id, id.toUpperCase(), "", 1, 1, null);
  }

  @Test
  void savingMarksEveryPaintingSavedUnderItsIdWithoutAnUndoStep() {
    State state = state();
    state.addPaintings(List.of(painting("b")));
    state.markSaved(state.getPack(), null);
    assertTrue(state.paintings.get().stream().allMatch((p) -> p.id().equals(p.savedId())));
    assertFalse(state.dirty.get(), "nothing to save");
    state.undo();
    assertEquals(1, state.paintings.get().size(), "the next undo is still the import");
  }

  @Test
  void aBatchIsOneStep() {
    State state = state();
    state.batch(() -> {
      state.addPaintings(List.of(painting("b")));
      state.migrations.set(List.of(new me.roundaround.custompaintings.resource.file.Migration("m", "", List.of())));
    });
    state.undo();
    assertEquals(1, state.paintings.get().size());
    assertTrue(state.migrations.get().isEmpty(), "one undo takes both back");
    assertFalse(state.canUndo.get());
  }

  @Test
  void typingInOneFieldIsOneStep() {
    State state = state();
    state.name.set("M");
    state.name.set("My");
    state.name.set("My New Name");

    state.undo();
    assertEquals("My Pack", state.name.get());
    assertFalse(state.canUndo.get());

    state.redo();
    assertEquals("My New Name", state.name.get());
  }

  @Test
  void differentEditsAreSeparateSteps() {
    State state = state();
    state.name.set("Renamed");
    state.addPaintings(List.of(painting("b")));
    state.name.set("Renamed Again");

    state.undo();
    assertEquals("Renamed", state.name.get());
    assertEquals(2, state.paintings.get().size());
    state.undo();
    assertEquals(1, state.paintings.get().size());
    state.undo();
    assertEquals("My Pack", state.name.get());
  }

  @Test
  void eachPaintingChangeIsItsOwnStep() {
    State state = state();
    state.addPaintings(List.of(painting("b")));
    state.addPaintings(List.of(painting("c")));

    state.undo();
    assertEquals(List.of("a", "b"), state.paintings.get().stream().map(PackData.Painting::id).toList());
  }

  @Test
  void aNewEditClearsRedo() {
    State state = state();
    state.targetScale.set(2);
    state.undo();
    assertTrue(state.canRedo.get());

    state.description.set("New");
    assertFalse(state.canRedo.get());
  }

  @Test
  void undoingBackToTheSaveIsClean() {
    State state = state();
    state.removePainting(0);
    assertTrue(state.dirty.get());

    state.undo();
    assertFalse(state.dirty.get());
  }

  @Test
  void selectionSurvivesUndoAndRedo() {
    State state = state();
    state.addPaintings(List.of(painting("b")));
    state.select(state.paintings.get());
    state.movePaintingDown(0);

    state.undo();
    assertEquals(List.of("a", "b"), state.selection.get());
    state.redo();
    assertEquals(List.of("a", "b"), state.selection.get());
    assertEquals("b", state.selectedPaintings().getFirst().id());
  }

  @Test
  void renamingASelectedPaintingKeepsItSelected() {
    State state = state();
    state.addPaintings(List.of(painting("b")));
    state.select(state.paintings.get());
    state.setPainting(0, new PackData.Painting("z", "A", "", 1, 1, null));

    assertEquals(List.of("z", "b"), state.selection.get());
  }

  @Test
  void removingAPaintingDropsItFromTheSelection() {
    State state = state();
    state.addPaintings(List.of(painting("b")));
    state.select(state.paintings.get());
    state.removePainting(0);
    assertEquals(List.of("b"), state.selection.get());
  }

  @Test
  void historyIsCapped() {
    State state = state();
    for (int i = 0; i < State.UNDO_DEPTH + 10; i++) {
      state.addPaintings(List.of(painting("p" + i)));
    }
    int undone = 0;
    while (state.canUndo.get()) {
      state.undo();
      undone++;
    }
    assertEquals(State.UNDO_DEPTH, undone);
  }
}
