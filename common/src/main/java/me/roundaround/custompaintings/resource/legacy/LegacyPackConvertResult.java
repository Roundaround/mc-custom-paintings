package me.roundaround.custompaintings.resource.legacy;

import java.nio.file.Path;
import java.util.List;

/** Where a legacy pack was converted to, and the paintings left out because they have no image. */
public record LegacyPackConvertResult(Path target, List<String> skippedPaintings) {
}
