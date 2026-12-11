package me.roundaround.custompaintings.client.gui.screen.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import org.junit.jupiter.api.Test;

public class MigrationCheckTest extends BaseMinecraftTest {
  private static MigrationCheck.Result check(String id, List<List<String>> pairs) {
    return MigrationCheck.check(id, pairs, Set.of("taken"), "prints", Set.of("rose", "lily"));
  }

  @Test
  void aGoodMigrationHasNoProblems() {
    MigrationCheck.Result result = check("renames", List.of(List.of("prints:lilly", "prints:lily")));
    assertNull(result.id());
    assertEquals(java.util.Arrays.asList((MigrationCheck.Problem) null), result.from());
    assertEquals(java.util.Arrays.asList((MigrationCheck.Problem) null), result.to());
    assertFalse(result.hasErrors());
  }

  @Test
  void badIdsAreErrors() {
    assertTrue(check("", List.of()).hasErrors());
    assertTrue(check("has space", List.of()).hasErrors());
    assertTrue(check("taken", List.of()).hasErrors(), "another migration has it");
    assertTrue(check("ok", List.of(List.of("prints:old fern", "prints:rose"))).hasErrors());
    assertTrue(check("ok", List.of(List.of("prints:old", ""))).hasErrors());
    assertTrue(check("ok", List.of(List.of("prints:rose", "prints:rose"))).hasErrors(), "to itself");
  }

  @Test
  void theSameOldIdTwiceIsAnError() {
    MigrationCheck.Result result = check("ok",
        List.of(List.of("prints:old", "prints:rose"), List.of("prints:old", "prints:lily")));
    assertNull(result.from().get(0));
    assertNotNull(result.from().get(1));
    assertTrue(result.hasErrors());
  }

  @Test
  void aNewIdOutsideThisPackIsOnlyAWarning() {
    MigrationCheck.Result result = check("ok",
        List.of(List.of("prints:old", "field_guide:fern"), List.of("prints:older", "prints:missing")));
    assertFalse(result.hasErrors());
    assertEquals(PackValidator.Severity.WARNING, result.to().get(0).severity());
    assertEquals(PackValidator.Severity.WARNING, result.to().get(1).severity());
  }
}
