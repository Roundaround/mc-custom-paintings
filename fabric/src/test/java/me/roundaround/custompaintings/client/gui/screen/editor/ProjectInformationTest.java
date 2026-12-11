package me.roundaround.custompaintings.client.gui.screen.editor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.custompaintings.resource.file.Frame;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import me.roundaround.custompaintings.testing.TestPacks;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class ProjectInformationTest extends BaseMinecraftTest {
  private static final Frame FRAME = Frame.defaults().withScheme(Frame.Scheme.AMBER).withSeed(9);
  private static final List<EditOperation> EDITS = List.of(new EditOperation.Rotate(1),
      new EditOperation.Crop(0, 0, 2, 2), new EditOperation.Scale(4, 4, EditOperation.Filter.NEAREST));

  private static PackData pack() throws IOException {
    byte[] originalPng = TestPacks.pngBytes(4, 2, 0xFF336699);
    Image original = Image.read(originalPng);
    PackData.Painting edited = new PackData.Painting("edited", "Edited", "", 1, 1, original.apply(EDITS), null,
        new PackData.Edits(original, originalPng, EDITS, FRAME));
    PackData.Painting plain = new PackData.Painting("plain", "Plain", "", 1, 1, Image.read(TestPacks.pngBytes(2, 2,
        0xFF000000)));
    return PackData.create("mypack", "My Pack").withPaintings(List.of(edited, plain));
  }

  private static void write(Path target, PackWriter.Format format, PackData pack, boolean keepProject)
      throws IOException {
    PackWriter.write(target, format, pack.toJson(keepProject), null, pack.imageFiles(),
        keepProject ? pack.originalFiles() : Map.of());
  }

  @Test
  void editsAndOriginalsComeBackInEitherFormat(@TempDir Path dir) throws IOException {
    PackData pack = pack();
    for (PackWriter.Format format : PackWriter.Format.values()) {
      Path target = dir.resolve(format == PackWriter.Format.ZIP ? "mypack.zip" : "mypack");
      write(target, format, pack, true);

      PackLoader.Loaded loaded = PackLoader.load(target);
      assertTrue(loaded.location().keepProject(), format + ": the pack remembers it keeps project information");
      PackData.Painting edited = loaded.pack().paintings().getFirst();
      assertNotNull(edited.edits(), format + ": the edited painting has its edits");
      assertEquals(EDITS, edited.edits().operations(), format.name());
      assertEquals(FRAME, edited.edits().frame(), format + ": and its frame");
      assertEquals(pack.paintings().getFirst().edits().original(), edited.edits().original(), format.name());
      assertArrayEquals(pack.paintings().getFirst().edits().originalPng(), edited.edits().originalPng(),
          format + ": the original keeps its bytes");
      assertEquals(pack.paintings().getFirst().image(), edited.image(), format + ": the image is the edits' result");
      assertNull(loaded.pack().paintings().getLast().edits(), format + ": an unedited painting has none");
    }
  }

  @Test
  void savingWithoutItRemovesWhatAFolderKept(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack");
    write(target, PackWriter.Format.FOLDER, pack(), true);
    assertTrue(Files.exists(target.resolve(PackWriter.originalPath("edited"))));

    write(target, PackWriter.Format.FOLDER, pack(), false);
    assertFalse(Files.exists(target.resolve(PackWriter.EDITOR_DIR)), "the editor folder goes with its originals");
    PackLoader.Loaded loaded = PackLoader.load(target);
    assertFalse(loaded.location().keepProject());
    assertNull(loaded.pack().paintings().getFirst().edits(), "the painting opens as its saved image alone");
  }

  @Test
  void aPackWithoutItSavesNoEditorFiles(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack");
    write(target, PackWriter.Format.FOLDER, pack(), false);
    assertFalse(Files.exists(target.resolve(PackWriter.EDITOR_DIR)));
    assertFalse(Files.readString(target.resolve(PackWriter.CUSTOMPAINTINGS_JSON)).contains("\"editor\""),
        "nor any editor block in its JSON");
  }

  @Test
  void anUnreadableEditOpensThePaintingUnedited(@TempDir Path dir) throws IOException {
    Path target = dir.resolve("mypack");
    write(target, PackWriter.Format.FOLDER, pack(), true);
    Path json = target.resolve(PackWriter.CUSTOMPAINTINGS_JSON);
    Files.writeString(json, Files.readString(json).replace("\"rotate\"", "\"twirl\""));

    PackData.Painting edited = PackLoader.load(target).pack().paintings().getFirst();
    assertNull(edited.edits());
    assertNotNull(edited.image(), "its saved image still opens");
  }
}
