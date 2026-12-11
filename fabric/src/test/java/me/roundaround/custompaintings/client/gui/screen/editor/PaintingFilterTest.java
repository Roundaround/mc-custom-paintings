package me.roundaround.custompaintings.client.gui.screen.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import me.roundaround.custompaintings.client.gui.screen.editor.PaintingFilter.Compare;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

public class PaintingFilterTest extends BaseMinecraftTest {
  private static final Image IMAGE = Image.fromPixels(new int[16 * 16], 16, 16);
  private static final PackData.Painting SUNSET = new PackData.Painting("sunset", "Red Sunset", "Ann", 2, 1, IMAGE);
  private static final PackData.Painting NO_IMAGE = new PackData.Painting("blank", "Blank", "", 1, 1, null);
  private static final PackData.Painting NO_ID = new PackData.Painting("", "Untitled", "", 4, 4, IMAGE);
  private static final List<PackData.Painting> ALL = List.of(SUNSET, NO_IMAGE, NO_ID);
  private static final PackValidator.Issue WARNING =
      new PackValidator.Issue(PackValidator.Severity.WARNING, 0, PackValidator.Field.IMAGE, Component.empty());
  private static final PackValidator.Issue NOTICE =
      new PackValidator.Issue(PackValidator.Severity.NOTICE, 0, PackValidator.Field.IMAGE, Component.empty());

  private static List<String> shown(PaintingFilter filter) {
    return ALL.stream().filter((painting) -> filter.matches(painting, List.of())).map(PackData.Painting::name).toList();
  }

  @Test
  void searchLooksAtIdNameAndArtistIgnoringCaseAndSpaces() {
    assertEquals(List.of("Red Sunset"), shown(PaintingFilter.NONE.withSearch("redsun")));
    assertEquals(List.of("Red Sunset"), shown(PaintingFilter.NONE.withSearch("ANN")));
    assertEquals(3, shown(PaintingFilter.NONE).size());
  }

  @Test
  void missingImageAndMissingId() {
    assertEquals(List.of("Blank"), shown(PaintingFilter.NONE.withMissingImage(true)));
    assertEquals(List.of("Untitled"), shown(PaintingFilter.NONE.withMissingId(true)));
  }

  @Test
  void sizeComparisons() {
    assertEquals(List.of("Red Sunset"), shown(PaintingFilter.NONE.withWidth(Compare.EQUAL, 2)));
    assertEquals(List.of("Red Sunset", "Blank"), shown(PaintingFilter.NONE.withWidth(Compare.LESS, 4)));
    assertEquals(List.of("Untitled"), shown(PaintingFilter.NONE.withHeight(Compare.GREATER, 1)));
  }

  @Test
  void problemsMeanErrorsOrWarningsNotNotices() {
    PaintingFilter filter = PaintingFilter.NONE.withHasProblems(true);
    assertTrue(filter.matches(SUNSET, List.of(WARNING)));
    assertFalse(filter.matches(SUNSET, List.of(NOTICE)));
    assertFalse(filter.matches(SUNSET, List.of()));
  }

  @Test
  void clearingKeepsTheSearch() {
    PaintingFilter filter = PaintingFilter.NONE.withSearch("sun").withMissingImage(true).withWidth(Compare.EQUAL, 2);
    assertTrue(filter.isFiltering());
    PaintingFilter cleared = filter.cleared();
    assertFalse(cleared.isFiltering());
    assertEquals("sun", cleared.search());
  }
}
