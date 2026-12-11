package me.roundaround.custompaintings.client.gui.screen.editor.painting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import me.roundaround.custompaintings.client.gui.screen.editor.PackData;
import me.roundaround.custompaintings.resource.file.EditOperation.Crop;
import me.roundaround.custompaintings.resource.file.EditOperation.Flip;
import me.roundaround.custompaintings.resource.file.EditOperation.Invert;
import me.roundaround.custompaintings.resource.file.EditOperation.Rotate;
import me.roundaround.custompaintings.resource.file.Frame;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import org.junit.jupiter.api.Test;

public class PaintingStateTest extends BaseMinecraftTest {
  private static Image image(int width, int height) {
    int[] pixels = new int[width * height];
    for (int i = 0; i < pixels.length; i++) {
      pixels[i] = 0xFF000000 | i * 7919;
    }
    return Image.fromPixels(pixels, width, height);
  }

  private static State state(PackData.Painting painting) {
    return new State(painting, Set.of(), 1);
  }

  @Test
  void editsApplyInOrderAndUndoRedoStepThroughThem() {
    Image original = image(4, 2);
    try (State state = state(new PackData.Painting("p", "", "", 2, 1, original))) {
      assertFalse(state.canUndo.get());
      state.addOperation(new Rotate(1));
      state.addOperation(new Crop(0, 0, 2, 2));
      assertEquals(original.apply(new Rotate(1), new Crop(0, 0, 2, 2)), state.image.get());
      assertTrue(state.canUndo.get());

      state.undo();
      assertEquals(List.of(new Rotate(1)), state.operations.get());
      assertEquals(original.apply(new Rotate(1)), state.image.get());
      assertTrue(state.canRedo.get());

      state.redo();
      assertEquals(2, state.operations.get().size());
      assertFalse(state.canRedo.get());

      state.undo();
      state.addOperation(new Invert());
      assertFalse(state.canRedo.get(), "a new edit clears redo");
    }
  }

  @Test
  void editingAnEarlierEditReappliesTheLaterOnes() {
    Image original = image(4, 2);
    try (State state = state(new PackData.Painting("p", "", "", 2, 1, original))) {
      state.addOperation(new Flip(true));
      state.addOperation(new Rotate(1));
      Image afterFlip = state.imageAfter(1);
      assertSame(afterFlip, state.imageAfter(1), "prefixes are cached");

      state.replaceOperation(0, new Flip(false));
      assertEquals(original.apply(new Flip(false), new Rotate(1)), state.image.get());
      assertEquals(original, state.imageAfter(0));

      state.removeOperation(0);
      assertEquals(original.apply(new Rotate(1)), state.image.get());
    }
  }

  @Test
  void replacingTheImageClearsEditsAndUndoBringsThemBack() {
    Image original = image(4, 2);
    Image replacement = image(3, 3);
    try (State state = state(new PackData.Painting("p", "", "", 2, 1, original))) {
      state.addOperation(new Invert());
      state.replaceImage(replacement, null);
      assertEquals(List.of(), state.operations.get());
      assertEquals(replacement, state.image.get());

      state.undo();
      assertEquals(original, state.original.get());
      assertEquals(original.apply(new Invert()), state.image.get());
    }
  }

  @Test
  void editsStayEditableAfterDone() {
    Image original = image(4, 2);
    byte[] png = {1, 2, 3};
    PackData.Painting painting;
    try (State state = state(new PackData.Painting("p", "", "", 2, 1, original, png))) {
      assertSame(png, state.getPainting().png(), "an unedited image keeps its bytes");
      assertNull(state.getPainting().edits());
      state.addOperation(new Rotate(2));
      painting = state.getPainting();
    }
    assertNull(painting.png());
    assertNotNull(painting.edits());
    assertEquals(original, painting.edits().original());
    assertSame(png, painting.edits().originalPng());

    try (State reopened = state(painting)) {
      assertEquals(List.of(new Rotate(2)), reopened.operations.get());
      assertEquals(original, reopened.original.get());
      assertEquals(painting.image(), reopened.image.get());
      reopened.removeOperation(0);
      assertSame(png, reopened.getPainting().png(), "removing every edit gets the original's bytes back");
    }
  }

  @Test
  void aQuarterTurnTurnsThePaintingWithIt() {
    try (State state = state(new PackData.Painting("p", "", "", 2, 1, image(4, 2)))) {
      state.addOperation(new Rotate(1));
      assertEquals(List.of(1, 2), List.of(state.blockWidth.get(), state.blockHeight.get()), "rotated to 1 × 2");
      state.addOperation(new Rotate(2));
      assertEquals(1, state.blockWidth.get(), "a half turn leaves the shape alone");
      state.undo();
      state.undo();
      assertEquals(List.of(2, 1), List.of(state.blockWidth.get(), state.blockHeight.get()), "undo turns it back");
      state.redo();
      state.blockWidth.set(3);
      state.removeOperation(0);
      assertEquals(List.of(2, 3), List.of(state.blockWidth.get(), state.blockHeight.get()),
          "removing the turn swaps back, keeping the width typed in between");
    }
  }

  @Test
  void replacingTheImageLeavesTheShapeAlone() {
    try (State state = state(new PackData.Painting("p", "", "", 2, 1, image(4, 2)))) {
      state.addOperation(new Rotate(1));
      state.replaceImage(image(4, 2), null);
      assertEquals(List.of(1, 2), List.of(state.blockWidth.get(), state.blockHeight.get()));
      state.undo();
      assertEquals(List.of(1, 2), List.of(state.blockWidth.get(), state.blockHeight.get()));
    }
  }

  @Test
  void aFrameGoesOnAfterTheEditsAndFollowsTheBlockSize() {
    Image original = image(32, 16);
    try (State state = state(new PackData.Painting("p", "", "", 2, 1, original))) {
      state.setFrame(Frame.defaults().withGrain(0));
      Image framed = state.image.get();
      assertEquals(0xFF4D2C0E, framed.getARGB(5, 0), "an oak ring along the top");
      assertEquals(original.getARGB(5, 1), framed.getARGB(5, 1), "the art inside it");

      state.addOperation(new Invert());
      assertEquals(0xFF4D2C0E, state.image.get().getARGB(5, 0), "edits go under the frame");

      state.blockWidth.set(1);
      state.blockHeight.set(1);
      assertEquals(0xFF4D2C0E, state.image.get().getARGB(1, 8),
          "at 32 px per block across, the side bands are two pixels thick");
    }
  }

  @Test
  void frameChangesInARowAreOneUndoStep() {
    try (State state = state(new PackData.Painting("p", "", "", 1, 1, image(16, 16)))) {
      state.setFrame(Frame.defaults());
      state.setFrame(Frame.defaults().withScheme(Frame.Scheme.WALNUT));
      state.setFrame(Frame.defaults().withScheme(Frame.Scheme.WALNUT).withGrain(10));
      state.undo();
      assertNull(state.frame.get(), "one Undo takes the whole run of frame changes back");

      state.setFrame(Frame.defaults());
      state.addOperation(new Invert());
      state.setFrame(Frame.defaults().withScheme(Frame.Scheme.FIRE));
      state.undo();
      assertEquals(Frame.defaults(), state.frame.get(), "an edit in between starts a new step");
    }
  }

  @Test
  void aFrameAloneIsKeptWithThePainting() {
    Image original = image(16, 16);
    try (State state = state(new PackData.Painting("p", "", "", 1, 1, original))) {
      state.setFrame(Frame.defaults());
      PackData.Painting painting = state.getPainting();
      assertNotNull(painting.edits());
      assertEquals(Frame.defaults(), painting.edits().frame());
      assertEquals(original, painting.edits().original());
      try (State reopened = state(painting)) {
        assertEquals(Frame.defaults(), reopened.frame.get());
        assertEquals(painting.image(), reopened.image.get());
      }
    }
  }

  @Test
  void aCopiedVanillaRingComesFromTheTextureLookup() {
    Image vanilla = image(16, 16);
    Frame copy = Frame.defaults().withSource(Frame.Source.VANILLA).withVanilla("minecraft:alban");
    try (State state = new State(new PackData.Painting("p", "", "", 1, 1, image(16, 16)), Set.of(), 1,
        (id) -> id.equals("minecraft:alban") ? vanilla : null)) {
      state.setFrame(copy);
      assertEquals(vanilla.getARGB(7, 0), state.image.get().getARGB(7, 0));
    }
  }

  @Test
  void aPaintingWithoutAnImageStaysWithoutOne() {
    try (State state = state(new PackData.Painting("p", "", "", 1, 1, null))) {
      assertFalse(state.hasImage());
      state.addOperation(new Invert());
      assertNull(state.image.get());
      assertNull(state.getPainting().edits());
    }
  }
}
