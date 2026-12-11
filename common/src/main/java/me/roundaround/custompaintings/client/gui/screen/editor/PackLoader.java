package me.roundaround.custompaintings.client.gui.screen.editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.custompaintings.resource.file.Frame;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.Metadata;
import me.roundaround.custompaintings.resource.file.Pack;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.resource.file.Painting;
import me.roundaround.custompaintings.resource.file.json.CustomPaintingsJson;

/** Reads a pack from disk into the editor's model. Blocking: call it off the render thread. */
public final class PackLoader {
  public record Loaded(PackData pack, PackLocation location) {
  }

  public static boolean canOpen(Path path) {
    return Files.isDirectory(path)
        || (Files.isRegularFile(path) && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip"));
  }

  /** The pack a chosen file stands for: a folder pack is picked by its custompaintings.json. */
  public static Path packRoot(Path path) {
    Path name = path.getFileName();
    Path parent = path.getParent();
    if (name != null && parent != null && name.toString().equalsIgnoreCase(PackWriter.CUSTOMPAINTINGS_JSON)) {
      return parent;
    }
    return path;
  }

  public static Loaded load(Path path) throws IOException {
    if (!canOpen(path)) {
      throw new IOException("Not a .zip file, a pack folder or a pack's " + PackWriter.CUSTOMPAINTINGS_JSON);
    }

    Metadata meta = PackReader.readForEditing(path);
    PackReader.ImageFiles files = PackReader.readImageFiles(meta);
    Pack pack = meta.pack();

    List<PackData.Painting> paintings = new ArrayList<>();
    for (Painting painting : pack.paintings()) {
      byte[] png = files.paintings().get(painting.id());
      paintings.add(new PackData.Painting(
          painting.id(),
          nullToEmpty(painting.name()),
          nullToEmpty(painting.artist()),
          painting.width() == null ? 1 : painting.width(),
          painting.height() == null ? 1 : painting.height(),
          decode(png, path, painting.id()),
          png,
          edits(pack.edits(), files.originals().get(painting.id()), path, painting.id()),
          painting.id()));
    }

    byte[] iconPng = files.icon();
    Image icon = iconPng == null ? null : decode(iconPng, path, "icon");

    // A legacy pack opened for editing is saved as a new current-format pack that points back at it,
    // so the legacy scan treats it as converted.
    String sourceLegacyPack = meta.isLegacy() ? meta.fileUid().stringValue() : pack.sourceLegacyPack();

    PackData data = new PackData(
        UUID.randomUUID(),
        nullToEmpty(pack.id()),
        nullToEmpty(pack.name()),
        nullToEmpty(pack.description()),
        sourceLegacyPack,
        icon,
        icon == null ? null : iconPng,
        paintings,
        pack.migrations(),
        pack.targetScale() == null ? CustomPaintingsJson.DEFAULT_TARGET_SCALE : pack.targetScale());
    return new Loaded(data, new PackLocation(path, PackWriter.Format.of(path), meta.isLegacy(), pack.project()));
  }

  /**
   * A painting's edits from project information, or null when it has none, its original is missing,
   * or any of its edits can't be read; it then opens as its saved image alone.
   */
  private static PackData.@Nullable Edits edits(@Nullable JsonObject allEdits, byte @Nullable [] originalPng,
      Path pack, String paintingId) {
    if (allEdits == null || originalPng == null || !(allEdits.get(paintingId) instanceof JsonObject entry)) {
      return null;
    }
    JsonArray array = entry.get("operations") instanceof JsonArray operationsJson ? operationsJson : new JsonArray();
    Frame frame = entry.has("frame") ? Frame.fromJson(entry.get("frame")) : null;
    if ((entry.has("frame") && frame == null) || (array.isEmpty() && frame == null)) {
      return null;
    }
    Image original = decode(originalPng, pack, paintingId + " (original)");
    if (original == null) {
      return null;
    }
    ArrayList<EditOperation> operations = new ArrayList<>();
    for (JsonElement element : array) {
      EditOperation operation = EditOperation.fromJson(element);
      if (operation == null) {
        CustomPaintingsMod.LOGGER.warn("Couldn't read an edit of \"{}\" in pack {}; opening its image unedited",
            paintingId, pack);
        return null;
      }
      operations.add(operation);
    }
    return new PackData.Edits(original, originalPng, operations, frame);
  }

  private static @Nullable Image decode(byte @Nullable [] png, Path pack, String what) {
    if (png == null) {
      return null;
    }
    try {
      return Image.read(png);
    } catch (IOException | RuntimeException e) {
      CustomPaintingsMod.LOGGER.warn("Couldn't decode image \"{}\" in pack {}", what, pack, e);
      return null;
    }
  }

  private static String nullToEmpty(@Nullable String value) {
    return value == null ? "" : value;
  }

  private PackLoader() {
  }
}
