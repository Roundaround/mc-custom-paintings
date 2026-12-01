package me.roundaround.custompaintings.resource.legacy;

import java.util.List;

public record LegacyPackConvertResult(boolean success, List<String> skippedPaintings) {
  public static LegacyPackConvertResult failed() {
    return new LegacyPackConvertResult(false, List.of());
  }
}
