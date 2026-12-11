package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.util.CustomId;
import net.minecraft.network.chat.Component;

/**
 * What's wrong with a migration as typed: its ID, and each pair's old and new painting IDs. Errors
 * stop it being kept; a new ID outside this pack is only a warning, since paintings can move between
 * packs.
 */
public final class MigrationCheck {
  private static final String KEY = "custompaintings.editor.migration.problem.";

  public record Problem(PackValidator.Severity severity, Component message) {
    public boolean isError() {
      return this.severity == PackValidator.Severity.ERROR;
    }
  }

  /** {@code from} and {@code to} have one entry per pair, null where that ID is fine. */
  public record Result(@Nullable Problem id, List<Problem> from, List<Problem> to) {
    public boolean hasErrors() {
      return isError(this.id) || this.from.stream().anyMatch(MigrationCheck::isError)
          || this.to.stream().anyMatch(MigrationCheck::isError);
    }
  }

  /**
   * {@code otherIds}: the pack's other migrations' IDs. {@code paintingIds}: this pack's paintings, for
   * the warning on a new ID that isn't one of them.
   */
  public static Result check(String id, List<List<String>> pairs, Set<String> otherIds, String packId,
      Set<String> paintingIds) {
    Problem idProblem = null;
    if (id.isEmpty()) {
      idProblem = error("idEmpty");
    } else if (!CustomId.isPartValid(id)) {
      idProblem = error("idInvalid");
    } else if (otherIds.contains(id)) {
      idProblem = error("idTaken");
    }

    ArrayList<Problem> from = new ArrayList<>();
    ArrayList<Problem> to = new ArrayList<>();
    HashSet<String> seen = new HashSet<>();
    for (List<String> pair : pairs) {
      String old = pair.getFirst();
      String now = pair.getLast();

      Problem fromProblem = null;
      if (old.isEmpty()) {
        fromProblem = error("fromEmpty");
      } else if (!CustomId.isValid(old)) {
        fromProblem = error("invalid");
      } else if (!seen.add(old)) {
        fromProblem = error("duplicate");
      }
      from.add(fromProblem);

      Problem toProblem = null;
      if (now.isEmpty()) {
        toProblem = error("toEmpty");
      } else if (!CustomId.isValid(now)) {
        toProblem = error("invalid");
      } else if (now.equals(old)) {
        toProblem = error("self");
      } else {
        CustomId parsed = CustomId.parse(now);
        if (parsed == null || !parsed.pack().equals(packId) || !paintingIds.contains(parsed.resource())) {
          toProblem = new Problem(PackValidator.Severity.WARNING, Component.translatable(KEY + "notInPack"));
        }
      }
      to.add(toProblem);
    }
    return new Result(idProblem, from, to);
  }

  private static boolean isError(@Nullable Problem problem) {
    return problem != null && problem.isError();
  }

  private static Problem error(String key) {
    return new Problem(PackValidator.Severity.ERROR, Component.translatable(KEY + key));
  }

  private MigrationCheck() {
  }
}
