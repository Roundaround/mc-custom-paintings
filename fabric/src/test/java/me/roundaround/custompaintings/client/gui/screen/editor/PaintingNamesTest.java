package me.roundaround.custompaintings.client.gui.screen.editor;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;

import org.junit.jupiter.api.Test;

public class PaintingNamesTest {
  @Test
  void idsFollowTheFileName() {
    assertEquals("water_lilies", PaintingNames.idFromFileName("Water Lilies.png", Set.of()));
    assertEquals("water_lilies", PaintingNames.idFromFileName("water-lilies.PNG", Set.of()));
    assertEquals("cafe_terrace", PaintingNames.idFromFileName("Café Terrace!.png", Set.of()));
    assertEquals("v1.2_final", PaintingNames.idFromFileName("v1.2 final.png", Set.of()));
    assertEquals("painting", PaintingNames.idFromFileName("???.png", Set.of()));
  }

  @Test
  void clashingIdsGetASuffix() {
    assertEquals("sunset_2", PaintingNames.idFromFileName("sunset.png", Set.of("sunset")));
    assertEquals("sunset_3", PaintingNames.idFromFileName("sunset.png", Set.of("sunset", "sunset_2")));
  }

  @Test
  void idsAreCutToFitWithTheirSuffix() {
    String longName = "a".repeat(40);
    String first = PaintingNames.idFromFileName(longName + ".png", Set.of());
    assertEquals(PackValidator.MAX_ID_LENGTH, first.length());

    String second = PaintingNames.idFromFileName(longName + ".png", Set.of(first));
    assertEquals(PackValidator.MAX_ID_LENGTH, second.length());
    assertEquals("a".repeat(PackValidator.MAX_ID_LENGTH - 2) + "_2", second);
  }

  @Test
  void namesCapitaliseEachWord() {
    assertEquals("Water Lilies 2", PaintingNames.nameFromFileName("water-lilies_2.png"));
    assertEquals("The Starry Night", PaintingNames.nameFromFileName("the starry night.jpg"));
    assertEquals("Sunset", PaintingNames.nameFromFileName("sunset"));
  }

  @Test
  void blockSizeMatchesTheAspectRatioThenTheResolution() {
    assertArrayEquals(new int[]{1, 1}, PaintingNames.suggestBlocks(16, 16, 1));
    assertArrayEquals(new int[]{2, 1}, PaintingNames.suggestBlocks(32, 16, 1));
    assertArrayEquals(new int[]{2, 2}, PaintingNames.suggestBlocks(64, 64, 2));
    assertArrayEquals(new int[]{4, 4}, PaintingNames.suggestBlocks(512, 512, 1));
    assertArrayEquals(new int[]{2, 3}, PaintingNames.suggestBlocks(1600, 2400, 1));
    assertArrayEquals(new int[]{4, 1}, PaintingNames.suggestBlocks(1000, 100, 1), "wider than 4:1 stays at 4:1");
  }
}
