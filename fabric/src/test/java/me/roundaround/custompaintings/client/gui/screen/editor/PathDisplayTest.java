package me.roundaround.custompaintings.client.gui.screen.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

public class PathDisplayTest {
  private static final Path ROOT = Path.of(File.separator).toAbsolutePath();
  private static final Path HOME = ROOT.resolve("home").resolve("ada");
  private static final Path GAME = HOME.resolve("minecraft");

  private static String sep(String path) {
    return path.replace("/", File.separator);
  }

  @Test
  void insideTheGameFolderIsRelativeToIt() {
    Path pack = GAME.resolve("saves").resolve("World").resolve("custompaintings").resolve("pack.zip");
    assertEquals(sep("saves/World/custompaintings/pack.zip"), PathDisplay.relative(pack, GAME, HOME));
  }

  @Test
  void elsewhereInHomeStartsWithATilde() {
    Path pack = HOME.resolve("Downloads").resolve("pack.zip");
    assertEquals(sep("~/Downloads/pack.zip"), PathDisplay.relative(pack, GAME, HOME));
  }

  @Test
  void outsideBothIsTheFullPath() {
    Path pack = ROOT.resolve("packs").resolve("pack.zip");
    assertEquals(pack.toString(), PathDisplay.relative(pack, GAME, HOME));
  }

  @Test
  void aPathThatFitsIsUnchanged() {
    assertEquals("saves/World/pack.zip", PathDisplay.fit("saves/World/pack.zip", 100, String::length));
  }

  @Test
  void middleFoldersGoFirst() {
    String path = "saves\\My Creative World\\custompaintings\\pack.zip";
    assertEquals("saves\\…\\custompaintings\\pack.zip", PathDisplay.fit(path, 32, String::length));
    assertEquals("saves\\…\\pack.zip", PathDisplay.fit(path, 20, String::length));
  }

  @Test
  void wrappingBreaksOnlyAfterSeparators() {
    String path = "C:\\Users\\ada\\src\\minecraft\\custom-paintings\\pack.zip";
    List<String> lines = PathDisplay.wrap(path, 20, String::length);
    assertEquals(List.of("C:\\Users\\ada\\src\\", "minecraft\\", "custom-paintings\\", "pack.zip"), lines);
    assertEquals(path, String.join("", lines));
    assertEquals(List.of("/srv/packs/pack.zip"), PathDisplay.wrap("/srv/packs/pack.zip", 40, String::length));
  }

  @Test
  void aLongFileNameIsCutFromTheMiddle() {
    String fitted = PathDisplay.fit("saves/a_very_long_pack_file_name.zip", 16, String::length);
    assertEquals(16, fitted.length());
    assertEquals(true, fitted.endsWith("name.zip"));
    assertEquals(true, fitted.contains(PathDisplay.ELLIPSIS));
  }
}
