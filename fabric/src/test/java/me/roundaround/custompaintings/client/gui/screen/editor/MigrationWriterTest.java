package me.roundaround.custompaintings.client.gui.screen.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import org.junit.jupiter.api.Test;

public class MigrationWriterTest extends BaseMinecraftTest {
  private static PackData.Painting painting(String id, String savedId) {
    return new PackData.Painting(id, "", "", 1, 1, null).withSavedId(savedId);
  }

  @Test
  void onlySavedPaintingsWhoseFullIdChangedArePaired() {
    List<PackData.Painting> paintings = List.of(
        painting("rose", "rose"),
        painting("lily", "lilly"),
        painting("fern", null));
    assertEquals(List.of(List.of("prints:lilly", "prints:lily")),
        MigrationWriter.renamePairs("prints", "prints", paintings));
    assertEquals(List.of(List.of("prints:rose", "botanical:rose"), List.of("prints:lilly", "botanical:lily")),
        MigrationWriter.renamePairs("prints", "botanical", paintings), "a new pack ID pairs every saved painting");
  }

  @Test
  void aPackNeverSavedOrWithBadIdsGetsNoPairs() {
    List<PackData.Painting> paintings = List.of(painting("lily", "lilly"));
    assertTrue(MigrationWriter.renamePairs(null, "prints", paintings).isEmpty());
    assertTrue(MigrationWriter.renamePairs("prints", "has space", paintings).isEmpty());
    assertTrue(MigrationWriter.renamePairs("prints", "prints", List.of(painting("bad id", "lilly"))).isEmpty());
  }

  @Test
  void removedPaintingsMapToTheirReplacement() {
    List<PackData.Painting> removed = List.of(painting("old", "old"), painting("unsaved", null));
    assertEquals(List.of(List.of("prints:old", "prints:rose")),
        MigrationWriter.replacementPairs("prints", "prints", removed, painting("rose", "rose")));
  }

  @Test
  void aSplitMovesOnlySavedPaintingsFromTheirSavedIds() {
    List<PackData.Painting> moving = List.of(painting("heron", "heron"), painting("owl", "owl_old"),
        painting("duck", null));
    assertEquals(List.of(List.of("prints:heron", "birds:heron"), List.of("prints:owl_old", "birds:owl")),
        MigrationWriter.movePairs("prints", "birds", moving));
    assertTrue(MigrationWriter.movePairs(null, "birds", moving).isEmpty(), "a pack never saved has none");
  }

  @Test
  void idsAreMadeUnique() {
    List<Migration> existing = List.of(new Migration("renamed", "", List.of()),
        new Migration("renamed_2", "", List.of()));
    assertEquals("renamed_3", MigrationWriter.uniqueId("renamed", existing));
    assertEquals("other", MigrationWriter.uniqueId("other", existing));
    assertTrue(MigrationWriter.datedId("renamed", List.of()).matches("renamed_[0-9]{4}_[0-9]{2}_[0-9]{2}"));
  }

  @Test
  void savedIdsDoNotMakeAPaintingDifferent() {
    assertEquals(painting("rose", null), painting("rose", "rose"));
  }
}
