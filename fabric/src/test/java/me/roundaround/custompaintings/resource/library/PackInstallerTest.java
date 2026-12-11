package me.roundaround.custompaintings.resource.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import me.roundaround.custompaintings.resource.file.PackReader;
import me.roundaround.custompaintings.resource.file.PackWriter;
import me.roundaround.custompaintings.testing.BaseMinecraftTest;
import me.roundaround.custompaintings.testing.TestPacks;

public class PackInstallerTest extends BaseMinecraftTest {
  private static String json(String id, String... paintings) {
    StringBuilder list = new StringBuilder();
    for (String painting : paintings) {
      if (!list.isEmpty()) {
        list.append(", ");
      }
      list.append("{ \"id\": \"").append(painting).append("\", \"height\": 1, \"width\": 1 }");
    }
    return "{ \"format\": 1, \"id\": \"" + id + "\", \"name\": \"" + id + "\", \"paintings\": [ " + list + " ] }";
  }

  private static TestPacks.PackBuilder pack(String id, String... paintings) throws Exception {
    TestPacks.PackBuilder builder = TestPacks.builder().file("custompaintings.json", json(id, paintings));
    for (String painting : paintings) {
      builder.png("images/" + painting + ".png", 2, 2);
    }
    return builder;
  }

  private static List<String> names(Path dir) throws Exception {
    try (Stream<Path> list = Files.list(dir)) {
      return list.map((path) -> path.getFileName().toString()).sorted().toList();
    }
  }

  @Test
  void copiesIntoAnEmptyFolderUnderItsOwnName(@TempDir Path dir) throws Exception {
    Path source = pack("birds", "robin").writeZip(dir.resolve("library").resolve("birds.zip"));
    Path world = dir.resolve("world");

    Path placed = PackInstaller.place(source, world);

    assertEquals(world.resolve("birds.zip"), placed);
    assertEquals(List.of("birds.zip"), names(world), "nothing else is left behind, not even the staged copy");
    assertEquals(PackInstaller.contentHash(source), PackInstaller.contentHash(placed));
  }

  @Test
  void replacesThePackWithTheSameIdEvenUnderAnotherName(@TempDir Path dir) throws Exception {
    Path world = dir.resolve("world");
    pack("birds", "robin").writeZip(world.resolve("old-birds.zip"));
    Path source = pack("birds", "robin", "wren").writeZip(dir.resolve("library").resolve("birds.zip"));

    PackInstaller.place(source, world);

    assertEquals(List.of("birds.zip", "old-birds.zip.bak"), names(world),
        "the old copy is backed up where the packs folder never loads it");
    assertEquals(2, PackReader.readPack(world.resolve("birds.zip")).paintings().size());
  }

  @Test
  void replacingTheSameNameKeepsABackup(@TempDir Path dir) throws Exception {
    Path world = dir.resolve("world");
    pack("birds", "robin").writeDirectory(world.resolve("birds"));
    Path source = pack("birds", "robin", "wren").writeDirectory(dir.resolve("library").resolve("birds"));

    PackInstaller.place(source, world);

    assertEquals(List.of("birds", "birds.bak"), names(world));
    assertTrue(Files.isRegularFile(world.resolve("birds").resolve("images").resolve("wren.png")));
    assertFalse(PackReader.isPackCandidate(world.resolve("birds.bak")));
  }

  @Test
  void aNameTakenByAnotherPackGetsANumber(@TempDir Path dir) throws Exception {
    Path world = dir.resolve("world");
    pack("flowers", "rose").writeZip(world.resolve("birds.zip"));
    Path source = pack("birds", "robin").writeZip(dir.resolve("library").resolve("birds.zip"));

    Path placed = PackInstaller.place(source, world);

    assertEquals(world.resolve("birds_2.zip"), placed);
    assertEquals("flowers", PackIds.read(world.resolve("birds.zip")), "the other pack is untouched");
  }

  @Test
  void aZipAndAFolderWithTheSameFilesMatch(@TempDir Path dir) throws Exception {
    Path zip = pack("birds", "robin").writeZip(dir.resolve("birds.zip"));
    Path folder = pack("birds", "robin").writeDirectory(dir.resolve("birds"));
    Path changed = pack("birds", "robin", "wren").writeZip(dir.resolve("birds2.zip"));

    assertEquals(PackInstaller.contentHash(zip), PackInstaller.contentHash(folder));
    assertNotEquals(PackInstaller.contentHash(zip), PackInstaller.contentHash(changed));
  }

  @Test
  void comparesByContentThenByTime(@TempDir Path dir) throws Exception {
    Path library = dir.resolve("library");
    Path world = dir.resolve("world");
    Path source = pack("birds", "robin", "wren").writeZip(library.resolve("birds.zip"));

    assertEquals(PackInstaller.State.NOT_INSTALLED, PackInstaller.compare(source, "birds", world).state());

    PackInstaller.place(source, world);
    assertEquals(PackInstaller.State.SAME, PackInstaller.compare(source, "birds", world).state());

    Path copy = pack("birds", "robin").writeZip(world.resolve("birds.zip"));
    Files.setLastModifiedTime(copy, FileTime.fromMillis(1_000_000L));
    PackInstaller.Comparison older = PackInstaller.compare(source, "birds", world);
    assertEquals(PackInstaller.State.SOURCE_NEWER, older.state());
    assertEquals(0, older.dropped(), "the library adds wren and drops nothing");

    Files.setLastModifiedTime(copy, FileTime.fromMillis(System.currentTimeMillis() + 60_000L));
    assertEquals(PackInstaller.State.COPY_NEWER, PackInstaller.compare(source, "birds", world).state());
  }

  @Test
  void countsPaintingsAReplacementDrops(@TempDir Path dir) throws Exception {
    Path source = pack("birds", "robin").writeZip(dir.resolve("new.zip"));
    Path old = pack("birds", "robin", "wren", "owl").writeZip(dir.resolve("old.zip"));

    assertEquals(2, PackInstaller.droppedPaintings(source, old));
  }

  @Test
  void countsHowManyFoldersHoldEachId(@TempDir Path dir) throws Exception {
    Path a = dir.resolve("a");
    Path b = dir.resolve("b");
    pack("birds", "robin").writeZip(a.resolve("birds.zip"));
    pack("birds", "robin").writeDirectory(b.resolve("birds"));
    pack("flowers", "rose").writeZip(b.resolve("flowers.zip"));
    Files.writeString(b.resolve("notes.txt"), "not a pack");

    HashMap<String, Integer> counts = PackIds.countFolders(List.of(a, b, dir.resolve("missing")));

    assertEquals(2, counts.get("birds"));
    assertEquals(1, counts.get("flowers"));
    assertNull(PackIds.read(b.resolve("notes.txt")));
  }

  @Test
  void retireBacksUpThenDeletes(@TempDir Path dir) throws Exception {
    Path folder = pack("birds", "robin").writeDirectory(dir.resolve("birds"));

    PackWriter.retire(folder);

    assertEquals(List.of("birds.bak"), names(dir));
  }
}
