package me.roundaround.custompaintings.resource.library;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import me.roundaround.custompaintings.CustomPaintingsMod;
import me.roundaround.custompaintings.resource.file.Metadata;
import me.roundaround.custompaintings.resource.file.Pack;
import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.trove.util.PathAccessor;

/** The packs in {@code <game folder>/paintingpacks/}, shared by every world through copies. */
public final class PackLibrary {
  public static final String FOLDER = "paintingpacks";

  public record LibraryPack(Path path, Metadata meta) {
    public Pack pack() {
      return this.meta.pack();
    }

    public String id() {
      return Objects.requireNonNullElse(this.pack().id(), "");
    }

    public String name() {
      String name = this.pack().name();
      return name == null || name.isBlank() ? this.id() : name;
    }

    public String fileName() {
      return this.path.getFileName().toString();
    }

    public boolean legacy() {
      return this.meta.isLegacy();
    }
  }

  public static Path dir() {
    return PathAccessor.get().getGameDir().resolve(FOLDER).toAbsolutePath().normalize();
  }

  public static boolean contains(Path path) {
    Path parent = path.toAbsolutePath().normalize().getParent();
    return dir().equals(parent);
  }

  /** Every pack in {@code dir} that can be read, by name. */
  public static List<LibraryPack> scan(Path dir) {
    ArrayList<LibraryPack> packs = new ArrayList<>();
    for (Path path : PackInstaller.candidates(dir)) {
      try {
        packs.add(new LibraryPack(path, PackReader.readForEditing(path)));
      } catch (Exception e) {
        CustomPaintingsMod.LOGGER.warn("Couldn't read library pack {}", path, e);
      }
    }
    packs.sort(Comparator.comparing(LibraryPack::name, String.CASE_INSENSITIVE_ORDER)
        .thenComparing(LibraryPack::fileName));
    return packs;
  }

  private PackLibrary() {
  }
}
