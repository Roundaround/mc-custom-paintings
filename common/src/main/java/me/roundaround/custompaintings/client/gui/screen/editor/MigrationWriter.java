package me.roundaround.custompaintings.client.gui.screen.editor;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.resource.file.Migration;
import net.minecraft.network.chat.Component;

/**
 * Migrations the editor writes for you: placed paintings follow a renamed pack or painting, a removed
 * painting's placed copies become another, and a split moves paintings to a new pack.
 */
public final class MigrationWriter {
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy_MM_dd");

  /**
   * A pair for each painting worlds may have placed whose full ID has changed since the last save,
   * because the pack's ID changed, the painting's did, or both. Paintings never saved have none.
   */
  public static List<List<String>> renamePairs(@Nullable String savedPackId, String packId,
      List<PackData.Painting> paintings) {
    ArrayList<List<String>> pairs = new ArrayList<>();
    if (savedPackId == null || PackValidator.checkId(savedPackId) != null || PackValidator.checkId(packId) != null) {
      return pairs;
    }
    for (PackData.Painting painting : paintings) {
      if (!painting.wasSaved() || PackValidator.checkId(painting.id()) != null) {
        continue;
      }
      String from = savedPackId + ":" + painting.savedId();
      String to = packId + ":" + painting.id();
      if (!from.equals(to)) {
        pairs.add(List.of(from, to));
      }
    }
    return pairs;
  }

  /** A pair from each removed painting that worlds may have placed to {@code replacement}. */
  public static List<List<String>> replacementPairs(@Nullable String savedPackId, String packId,
      List<PackData.Painting> removed, PackData.Painting replacement) {
    ArrayList<List<String>> pairs = new ArrayList<>();
    if (savedPackId == null) {
      return pairs;
    }
    for (PackData.Painting painting : removed) {
      if (painting.wasSaved()) {
        pairs.add(List.of(savedPackId + ":" + painting.savedId(), packId + ":" + replacement.id()));
      }
    }
    return pairs;
  }

  /** A pair moving each painting worlds may have placed from this pack to {@code newPackId}, for a split. */
  public static List<List<String>> movePairs(@Nullable String savedPackId, String newPackId,
      List<PackData.Painting> paintings) {
    if (savedPackId == null || savedPackId.isEmpty()) {
      return List.of();
    }
    return paintings.stream()
        .filter(PackData.Painting::wasSaved)
        .map((painting) -> List.of(savedPackId + ":" + painting.savedId(), newPackId + ":" + painting.id()))
        .toList();
  }

  /** {@code base} with today's date, made unique among {@code existing}: renamed_2026_12_10, then _2. */
  public static String datedId(String base, List<Migration> existing) {
    return uniqueId(base + "_" + LocalDate.now().format(DATE), existing);
  }

  public static String uniqueId(String id, List<Migration> existing) {
    Set<String> taken = new HashSet<>();
    existing.forEach((migration) -> taken.add(migration.id()));
    if (!taken.contains(id)) {
      return id;
    }
    int suffix = 2;
    while (taken.contains(id + "_" + suffix)) {
      suffix++;
    }
    return id + "_" + suffix;
  }

  /** "botanical_prints:lilly → botanical_prints:lily, and 3 more". */
  public static Component summary(List<List<String>> pairs) {
    if (pairs.isEmpty()) {
      return Component.empty();
    }
    String first = pairs.getFirst().getFirst() + " → " + pairs.getFirst().getLast();
    return pairs.size() == 1 ? Component.literal(first)
        : Component.translatable("custompaintings.editor.migration.andMore", first, pairs.size() - 1);
  }

  private MigrationWriter() {
  }
}
