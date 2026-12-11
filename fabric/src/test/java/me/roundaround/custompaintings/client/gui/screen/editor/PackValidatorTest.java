package me.roundaround.custompaintings.client.gui.screen.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator.Issue;
import me.roundaround.custompaintings.client.gui.screen.editor.PackValidator.Result;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

public class PackValidatorTest extends BaseMinecraftTest {
  private static Image image(int width, int height) {
    return Image.fromPixels(new int[width * height], width, height);
  }

  private static PackData.Painting painting(String id, int blockWidth, int blockHeight, Image image) {
    return new PackData.Painting(id, id, "", blockWidth, blockHeight, image);
  }

  private static List<String> keys(List<Issue> issues) {
    return issues.stream().map((issue) -> ((TranslatableContents) issue.message().getContents()).getKey()).toList();
  }

  @Test
  void idRules() {
    assertNull(PackValidator.checkId("water_lilies"));
    assertNull(PackValidator.checkId("v1.2-final"));
    assertNull(PackValidator.checkId("a".repeat(32)));
    for (String bad : List.of("", "a".repeat(33), "has space", "a:b", "it's", "say\"hi", "a/b", "a\\b", "a*", "a?",
        "a<b", "a>b", "a|b", "..", "tab\there")) {
      assertNotNull(PackValidator.checkId(bad), bad);
    }
  }

  @Test
  void eachIssueNamesTheFieldItIsAbout() {
    Result result = PackValidator.validate("mypack", List.of(
        painting("", 1, 1, image(16, 16)),
        painting("big", 40, 1, image(16, 16)),
        painting("blank", 1, 1, null),
        painting("tiny", 1, 1, image(8, 8))), 1);
    assertEquals(PackValidator.Field.ID, result.forPainting(0).getFirst().field());
    assertEquals(PackValidator.Field.BLOCKS, result.forPainting(1).getFirst().field());
    assertEquals(PackValidator.Field.IMAGE, result.forPainting(2).getFirst().field());
    assertEquals(PackValidator.Severity.WARNING, IssueMarks.worst(result.forPainting(3), PackValidator.Field.IMAGE));
    assertNull(IssueMarks.worst(result.forPainting(3), PackValidator.Field.ID));
  }

  @Test
  void problemsPutErrorsFirstAndLeaveOutNotices() {
    // 8 × 8 on a 1 × 1 painting: lower resolution than vanilla (warning) and off target (notice).
    List<Issue> issues = PackValidator.fit(0, 8, 8, 1, 1, 1);
    assertTrue(issues.stream().anyMatch((issue) -> issue.severity() == PackValidator.Severity.NOTICE));
    List<Issue> problems = IssueMarks.problems(issues);
    assertTrue(problems.stream().noneMatch((issue) -> issue.severity() == PackValidator.Severity.NOTICE));
    assertEquals(PackValidator.Severity.WARNING, IssueMarks.worst(issues));

    List<Issue> mixed = IssueMarks.problems(PackValidator.fit(0, 20, 16, 40, 1, 1));
    assertEquals(PackValidator.Severity.ERROR, mixed.getFirst().severity());
  }

  @Test
  void cleanPackHasNoIssues() {
    Result result = PackValidator.validate("mypack", List.of(painting("a", 1, 1, image(16, 16))), 1);
    assertEquals(List.of(), result.issues());
    assertFalse(result.hasErrors());
  }

  @Test
  void invalidPackIdIsAPackError() {
    Result result = PackValidator.validate("my pack", List.of(), 1);
    assertTrue(result.hasErrors());
    assertEquals(-1, result.errors().getFirst().paintingIndex());
  }

  @Test
  void everyProblemHasALongerExplanation() throws IOException {
    JsonObject lang;
    try (InputStream in = PackValidatorTest.class.getResourceAsStream("/assets/custompaintings/lang/en_us.json")) {
      assertNotNull(in, "en_us.json is on the test classpath");
      lang = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
    }
    Result result = PackValidator.validate("mypack", List.of(
        painting("dup", 1, 1, image(16, 16)),
        painting("dup", 1, 1, image(16, 16)),
        new PackData.Painting("blank", "", "", 1, 1, image(16, 16)),
        painting("blank", 1, 1, image(16, 16)),
        painting("", 1, 1, image(16, 16)),
        painting("x".repeat(PackValidator.MAX_ID_LENGTH + 1), 1, 1, image(16, 16)),
        painting("has space", 1, 1, image(16, 16)),
        painting("noimage", 1, 1, null),
        painting("huge", 1, 1, image(PackValidator.MAX_IMAGE_SIZE + 1, 1)),
        painting("zero", 0, 1, image(16, 16)),
        painting("wide", 5, 1, image(80, 16)),
        painting("stretched", 2, 1, image(16, 16)),
        painting("lowres", 2, 2, image(16, 16)),
        painting("plenty", 1, 1, image(1100, 1100))), 1);

    TreeSet<String> keys = new TreeSet<>(keys(IssueMarks.problems(result.issues())));
    assertEquals(Set.of(
        "custompaintings.editor.issue.id.duplicate",
        "custompaintings.editor.issue.id.duplicate.unnamed",
        "custompaintings.editor.issue.id.missing",
        "custompaintings.editor.issue.id.long",
        "custompaintings.editor.issue.id.invalid",
        "custompaintings.editor.issue.image.missing",
        "custompaintings.editor.issue.image.tooLarge",
        "custompaintings.editor.issue.blocks.range",
        "custompaintings.editor.issue.blocks.large",
        "custompaintings.editor.issue.fit.aspect",
        "custompaintings.editor.issue.fit.lowRes",
        "custompaintings.editor.issue.fit.plenty",
        "custompaintings.editor.issue.fit.large"), keys, "the paintings above trip every check");
    for (Issue issue : IssueMarks.problems(result.issues())) {
      String detailKey = ((TranslatableContents) issue.detail().getContents()).getKey();
      assertTrue(lang.has(detailKey), "no explanation for " + detailKey);
    }
  }

  @Test
  void duplicateIdNamesTheFirstByNumber() {
    Result result = PackValidator.validate("mypack", List.of(
        painting("a", 1, 1, image(16, 16)),
        new PackData.Painting("named", "Original", "", 1, 1, image(16, 16)),
        painting("named", 1, 1, image(16, 16)),
        new PackData.Painting("blank", " ", "", 1, 1, image(16, 16)),
        painting("blank", 1, 1, image(16, 16))), 1);

    TranslatableContents named = (TranslatableContents) result.forPainting(2).getFirst().message().getContents();
    assertEquals("custompaintings.editor.issue.id.duplicate", named.getKey());
    assertEquals(List.of(2, "Original"), List.of(named.getArgs()));

    TranslatableContents unnamed = (TranslatableContents) result.forPainting(4).getFirst().message().getContents();
    assertEquals("custompaintings.editor.issue.id.duplicate.unnamed", unnamed.getKey());
    assertEquals(List.of(4), List.of(unnamed.getArgs()));
  }

  @Test
  void paintingErrors() {
    Result result = PackValidator.validate("mypack", List.of(
        painting("dup", 1, 1, image(16, 16)),
        painting("dup", 1, 1, image(16, 16)),
        painting("", 1, 1, image(16, 16)),
        painting("noimage", 1, 1, null),
        painting("huge", 1, 1, image(4097, 1)),
        painting("zero", 0, 1, image(16, 16))), 1);

    assertEquals(List.of(), result.forPainting(0), "the first painting with an ID keeps it");
    assertEquals(List.of("custompaintings.editor.issue.id.duplicate"), keys(result.forPainting(1)));
    assertEquals(List.of("custompaintings.editor.issue.id.missing"), keys(result.forPainting(2)));
    assertEquals(List.of("custompaintings.editor.issue.image.missing"), keys(result.forPainting(3)));
    assertEquals(List.of("custompaintings.editor.issue.image.tooLarge"), keys(result.forPainting(4)));
    assertEquals(List.of("custompaintings.editor.issue.blocks.range"), keys(result.forPainting(5)));
    assertTrue(result.issues().stream().allMatch(Issue::isError));
  }

  @Test
  void largeBlockSizesOnlyWarn() {
    Result result = PackValidator.validate("mypack", List.of(
        painting("big", 5, 1, image(80, 16)),
        painting("max", 32, 32, image(512, 512)),
        painting("over", 33, 1, image(16, 16))), 1);

    assertEquals(List.of("custompaintings.editor.issue.blocks.large"), keys(result.forPainting(0)));
    assertFalse(result.forPainting(0).getFirst().isError());
    assertEquals(List.of("custompaintings.editor.issue.blocks.large"), keys(result.forPainting(1)));
    assertTrue(result.forPainting(2).getFirst().isError());
  }

  @Test
  void resolutionFit() {
    assertEquals(List.of(), PackValidator.fit(0, image(32, 16), 2, 1, 1));
    assertTrue(PackValidator.isExactFit(image(32, 16), 2, 1, 1));
    assertTrue(PackValidator.isExactFit(image(64, 32), 2, 1, 2));

    assertEquals(List.of("custompaintings.editor.issue.fit.aspect"), keys(PackValidator.fit(0, image(64, 16), 2, 1, 1)));
    assertEquals(List.of("custompaintings.editor.issue.fit.lowRes", "custompaintings.editor.issue.fit.offTarget"),
        keys(PackValidator.fit(0, image(8, 8), 1, 1, 1)));
    assertEquals(List.of("custompaintings.editor.issue.fit.plenty", "custompaintings.editor.issue.fit.offTarget"),
        keys(PackValidator.fit(0, image(200, 200), 1, 1, 1)));
    assertEquals(List.of(
            "custompaintings.editor.issue.fit.plenty",
            "custompaintings.editor.issue.fit.large",
            "custompaintings.editor.issue.fit.offTarget"),
        keys(PackValidator.fit(0, image(2048, 2048), 4, 4, 1)));
    assertEquals(List.of("custompaintings.editor.issue.fit.offTarget", "custompaintings.editor.issue.fit.uneven"),
        keys(PackValidator.fit(0, image(50, 50), 3, 3, 1)));
  }

  @Test
  void noticesNeitherBlockNorCount() {
    Result result = PackValidator.validate("mypack", List.of(painting("a", 1, 1, image(48, 48))), 2);
    assertEquals(PackValidator.Severity.NOTICE, result.issues().getFirst().severity());
    assertFalse(result.hasProblems());
    assertEquals(List.of(), result.warnings());
    assertEquals(PackValidator.Severity.NOTICE, result.worstFor(0));
  }

  @Test
  void ratios() {
    assertEquals("4:3", PackValidator.ratio(1600, 1200));
    assertEquals("2:1", PackValidator.ratio(2, 1));
    assertEquals("1.33:1", PackValidator.ratio(1601, 1200));
  }
}
