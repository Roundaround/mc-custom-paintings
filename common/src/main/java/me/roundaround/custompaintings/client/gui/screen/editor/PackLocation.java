package me.roundaround.custompaintings.client.gui.screen.editor;

import java.nio.file.Path;

import me.roundaround.custompaintings.resource.file.PackWriter;

/**
 * Where an open pack was read from, and how it was stored there. Save writes back to it the same way
 * unless it is a legacy pack.
 */
public record PackLocation(Path path, PackWriter.Format format, boolean legacy, boolean keepProject) {
  public PackLocation {
    path = path.toAbsolutePath().normalize();
  }

  public static PackLocation saved(Path path, PackWriter.Format format, boolean keepProject) {
    return new PackLocation(path, format, false, keepProject);
  }

  public String fileName() {
    return this.path.getFileName().toString();
  }

  public boolean canSaveInPlace() {
    return !this.legacy;
  }
}
