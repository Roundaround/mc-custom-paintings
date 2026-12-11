package me.roundaround.custompaintings.client.gui.screen.editor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.jetbrains.annotations.NotNull;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.Nullable;

import me.roundaround.custompaintings.resource.file.EditOperation;
import me.roundaround.custompaintings.resource.file.Frame;
import me.roundaround.custompaintings.resource.file.Image;
import me.roundaround.custompaintings.resource.file.Migration;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.resource.file.json.CustomPaintingsJson;

/**
 * An immutable snapshot of a pack being edited. Images keep the PNG bytes they were read from, if
 * any, so saving an unchanged image copies it rather than re-encoding it; those bytes don't count
 * towards equality.
 */
public record PackData(
    UUID uuid,
    String id,
    String name,
    String description,
    @Nullable String sourceLegacyPack,
    @Nullable Image icon,
    byte @Nullable [] iconPng,
    @NotNull List<Painting> paintings,
    @NotNull List<Migration> migrations,
    int targetScale) {
  public static final int FORMAT = 1;

  public PackData {
    paintings = List.copyOf(paintings);
    migrations = List.copyOf(migrations);
    targetScale = PackValidator.clampTargetScale(targetScale);
  }

  public static PackData create(String id, String name) {
    return new PackData(UUID.randomUUID(), id, name, "", null, null, null, List.of(), List.of(),
        CustomPaintingsJson.DEFAULT_TARGET_SCALE);
  }

  public PackData withMetadata(String id, String name, String description) {
    return new PackData(this.uuid, id, name, description, this.sourceLegacyPack, this.icon, this.iconPng,
        this.paintings, this.migrations, this.targetScale);
  }

  public PackData withIcon(@Nullable Image icon, byte @Nullable [] iconPng) {
    return new PackData(this.uuid, this.id, this.name, this.description, this.sourceLegacyPack, icon, iconPng,
        this.paintings, this.migrations, this.targetScale);
  }

  public PackData withPaintings(List<Painting> paintings) {
    return new PackData(this.uuid, this.id, this.name, this.description, this.sourceLegacyPack, this.icon,
        this.iconPng, paintings, this.migrations, this.targetScale);
  }

  public PackData withMigrations(List<Migration> migrations) {
    return new PackData(this.uuid, this.id, this.name, this.description, this.sourceLegacyPack, this.icon,
        this.iconPng, this.paintings, migrations, this.targetScale);
  }

  public PackData withTargetScale(int targetScale) {
    return new PackData(this.uuid, this.id, this.name, this.description, this.sourceLegacyPack, this.icon,
        this.iconPng, this.paintings, this.migrations, targetScale);
  }

  public CustomPaintingsJson toJson() {
    return this.toJson(false);
  }

  /** With {@code keepProject}, the JSON also carries each edited painting's edits. */
  public CustomPaintingsJson toJson(boolean keepProject) {
    JsonObject edits = null;
    if (keepProject) {
      edits = new JsonObject();
      for (Painting painting : this.paintings) {
        if (painting.edits() != null) {
          JsonArray operations = new JsonArray();
          painting.edits().operations().forEach((operation) -> operations.add(operation.toJson()));
          JsonObject entry = new JsonObject();
          entry.add("operations", operations);
          if (painting.edits().frame() != null) {
            entry.add("frame", painting.edits().frame().toJson());
          }
          edits.add(painting.id(), entry);
        }
      }
    }
    return new CustomPaintingsJson(
        FORMAT,
        this.id,
        this.name,
        this.description,
        this.sourceLegacyPack,
        this.paintings.stream().map(Painting::toFile).toList(),
        this.migrations,
        this.targetScale,
        keepProject,
        edits);
  }

  /** The image each edited painting's edits start from, for project information. */
  public Map<String, PackWriter.ImageFile> originalFiles() {
    HashMap<String, PackWriter.ImageFile> files = new HashMap<>();
    for (Painting painting : this.paintings) {
      if (painting.edits() != null) {
        files.put(painting.id(), new PackWriter.ImageFile(painting.edits().original(), painting.edits().originalPng()));
      }
    }
    return files;
  }

  public @Nullable PackWriter.ImageFile iconFile() {
    return this.icon == null ? null : new PackWriter.ImageFile(this.icon, this.iconPng);
  }

  public Map<String, PackWriter.ImageFile> imageFiles() {
    HashMap<String, PackWriter.ImageFile> files = new HashMap<>();
    for (Painting painting : this.paintings) {
      if (painting.image() != null) {
        files.put(painting.id(), new PackWriter.ImageFile(painting.image(), painting.png()));
      }
    }
    return files;
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    return other instanceof PackData that
        && Objects.equals(this.id, that.id)
        && Objects.equals(this.name, that.name)
        && Objects.equals(this.description, that.description)
        && Objects.equals(this.sourceLegacyPack, that.sourceLegacyPack)
        && Objects.equals(this.icon, that.icon)
        && this.paintings.equals(that.paintings)
        && this.migrations.equals(that.migrations)
        && this.targetScale == that.targetScale;
  }

  @Override
  public int hashCode() {
    return Objects.hash(this.id, this.name, this.description, this.sourceLegacyPack, this.icon, this.paintings,
        this.migrations, this.targetScale);
  }

  public record Painting(
      String id,
      String name,
      String artist,
      int blockWidth,
      int blockHeight,
      @Nullable Image image,
      byte @Nullable [] png,
      @Nullable Edits edits,
      @Nullable String savedId) {
    public Painting(String id, String name, String artist, int blockWidth, int blockHeight, @Nullable Image image) {
      this(id, name, artist, blockWidth, blockHeight, image, null, null, null);
    }

    public Painting(
        String id,
        String name,
        String artist,
        int blockWidth,
        int blockHeight,
        @Nullable Image image,
        byte @Nullable [] png,
        @Nullable Edits edits) {
      this(id, name, artist, blockWidth, blockHeight, image, png, edits, null);
    }

    public Painting(
        String id,
        String name,
        String artist,
        int blockWidth,
        int blockHeight,
        @Nullable Image image,
        byte @Nullable [] png) {
      this(id, name, artist, blockWidth, blockHeight, image, png, null, null);
    }

    public Painting withArtist(String artist) {
      return new Painting(this.id, this.name, artist, this.blockWidth, this.blockHeight, this.image, this.png,
          this.edits, this.savedId);
    }

    public Painting withBlocks(int blockWidth, int blockHeight) {
      return new Painting(this.id, this.name, this.artist, blockWidth, blockHeight, this.image, this.png,
          this.edits, this.savedId);
    }

    /** A new image from outside the editor's edit list, which it replaces. */
    public Painting withImage(@Nullable Image image) {
      byte[] png = Objects.equals(image, this.image) ? this.png : null;
      return new Painting(this.id, this.name, this.artist, this.blockWidth, this.blockHeight, image, png, null,
          this.savedId);
    }

    /**
     * Marked as saved under its ID, or with null as never saved. The ID a painting was last saved with
     * is how a rename or a removal is told apart from a new painting; it doesn't count towards equality.
     */
    public Painting withSavedId(@Nullable String savedId) {
      return new Painting(this.id, this.name, this.artist, this.blockWidth, this.blockHeight, this.image, this.png,
          this.edits, savedId);
    }

    /** Whether worlds may already have it placed under {@link #savedId}. */
    public boolean wasSaved() {
      return this.savedId != null && !this.savedId.isEmpty();
    }

    public me.roundaround.custompaintings.resource.file.Painting toFile() {
      return new me.roundaround.custompaintings.resource.file.Painting(
          this.id,
          this.name,
          this.artist,
          this.blockHeight,
          this.blockWidth);
    }

    @Override
    public boolean equals(Object other) {
      if (this == other) {
        return true;
      }
      return other instanceof Painting that
          && Objects.equals(this.id, that.id)
          && Objects.equals(this.name, that.name)
          && Objects.equals(this.artist, that.artist)
          && this.blockWidth == that.blockWidth
          && this.blockHeight == that.blockHeight
          && Objects.equals(this.image, that.image)
          && Objects.equals(this.edits, that.edits);
    }

    @Override
    public int hashCode() {
      return Objects.hash(this.id, this.name, this.artist, this.blockWidth, this.blockHeight, this.image, this.edits);
    }

    @Override
    public String toString() {
      return "Painting[" + this.id + ", " + this.blockWidth + "x" + this.blockHeight + "]";
    }
  }

  /**
   * The image a painting's edits start from and the edits themselves, so they stay editable. The
   * painting's own image is their result. The original's bytes don't count towards equality.
   */
  public record Edits(Image original, byte @Nullable [] originalPng, List<EditOperation> operations,
      @Nullable Frame frame) {
    public Edits {
      operations = List.copyOf(operations);
    }

    public Edits(Image original, byte @Nullable [] originalPng, List<EditOperation> operations) {
      this(original, originalPng, operations, null);
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof Edits that
          && this.original.equals(that.original)
          && this.operations.equals(that.operations)
          && Objects.equals(this.frame, that.frame);
    }

    @Override
    public int hashCode() {
      return Objects.hash(this.original, this.operations, this.frame);
    }
  }
}
