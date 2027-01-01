package com.rcsm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Loads work-folder JSON files from {@code config/folders/}. */
public final class ConfigLoader {
  private static final Logger LOG = Logger.getLogger(ConfigLoader.class.getName());
  private static final Pattern NAME = Pattern.compile("[a-z0-9-]+");

  private final Path foldersDir;

  public ConfigLoader(Path foldersDir) {
    this.foldersDir = foldersDir;
  }

  /** Every valid folder file; a file with a bad name or bad JSON is skipped with a warning. */
  public Map<String, LoadedConfig> loadAll() throws IOException {
    Files.createDirectories(foldersDir);
    Map<String, LoadedConfig> out = new LinkedHashMap<>();
    try (Stream<Path> files = Files.list(foldersDir)) {
      for (Path file : files.filter(ConfigLoader::isFolderFile).sorted().toList()) {
        try {
          LoadedConfig loaded = load(file);
          out.put(loaded.name(), loaded);
        } catch (IOException | IllegalArgumentException e) {
          LOG.log(Level.WARNING, "Skipping " + file.getFileName() + ": " + e.getMessage());
        }
      }
    }
    return out;
  }

  public LoadedConfig load(Path file) throws IOException {
    String name = folderName(file);
    if (!NAME.matcher(name).matches()) {
      throw new IllegalArgumentException(
          "folder name must be lower-case letters, digits and '-' only: " + name);
    }
    return new LoadedConfig(name, file, Json.MAPPER.readValue(file.toFile(), FolderConfig.class));
  }

  public static boolean isFolderFile(Path path) {
    String name = path.getFileName().toString();
    return Files.isRegularFile(path) && name.endsWith(".json") && !name.startsWith(".");
  }

  public static String folderName(Path file) {
    String fileName = file.getFileName().toString();
    return fileName.substring(0, fileName.length() - ".json".length());
  }

  public record LoadedConfig(String name, Path file, FolderConfig config) {}
}
