package me.roundaround.custompaintings.resource.file.accessor;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class ZipAccessor extends FileAccessor {
  private final ZipFile zip;
  private final HashMap<String, ZipEntry> entries;

  public ZipAccessor(Path path) throws IOException {
    super(path);
    this.zip = new ZipFile(this.path.toFile());
    this.entries = indexEntries(this.zip);
  }

  @Override
  public boolean hasFile(String path) {
    return this.entries.containsKey(path);
  }

  @Override
  public BufferedReader getBufferedReader(String path) throws IOException {
    return new BufferedReader(new InputStreamReader(this.getInputStream(path)));
  }

  @Override
  public InputStream getInputStream(String path) throws IOException {
    ZipEntry entry = this.entries.get(path);
    if (entry == null) {
      throw new FileNotFoundException(path);
    }
    return this.zip.getInputStream(entry);
  }

  @Override
  public boolean isZip() {
    return true;
  }

  @Override
  public String getPathSeparator() {
    return "/";
  }

  @Override
  public void close() throws IOException {
    this.zip.close();
  }

  // Zips written on Windows by older versions of the legacy converter use '\' in entry names.
  private static HashMap<String, ZipEntry> indexEntries(ZipFile zip) {
    List<ZipEntry> entries = zip.stream().map(ZipEntry.class::cast).toList();
    List<String> names = entries.stream().map((entry) -> entry.getName().replace('\\', '/')).toList();
    String folderPrefix = getFolderPrefix(names);

    HashMap<String, ZipEntry> index = new HashMap<>();
    for (int i = 0; i < entries.size(); i++) {
      index.putIfAbsent(names.get(i).substring(folderPrefix.length()), entries.get(i));
    }
    return index;
  }

  private static String getFolderPrefix(List<String> names) {
    if (names.isEmpty() || !names.getFirst().endsWith("/")) {
      return "";
    }

    String folderPrefix = names.getFirst();
    for (String name : names) {
      if (!name.startsWith(folderPrefix)) {
        return "";
      }
    }

    return folderPrefix;
  }
}
