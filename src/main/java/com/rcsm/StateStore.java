package com.rcsm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * One {@code state/<name>/server.json} per folder, an overview {@code state/index.json},
 * and the {@code service.log} event lines used for OKR-1 telemetry.
 */
public final class StateStore {
  private final RuntimeLayout layout;

  public StateStore(RuntimeLayout layout) {
    this.layout = layout;
  }

  public Map<String, FolderRuntime> loadAll() throws IOException {
    Files.createDirectories(layout.stateDir());
    Map<String, FolderRuntime> out = new LinkedHashMap<>();
    try (Stream<Path> entries = Files.list(layout.stateDir())) {
      for (Path dir : entries.filter(Files::isDirectory).sorted().toList()) {
        Path file = dir.resolve("server.json");
        if (Files.isRegularFile(file)) {
          FolderRuntime runtime = Json.MAPPER.readValue(file.toFile(), FolderRuntime.class);
          if (runtime.name() != null && !runtime.name().isBlank()) {
            out.putIfAbsent(runtime.name(), runtime);
          }
        }
      }
    }
    return out;
  }

  public Optional<FolderRuntime> load(String name) throws IOException {
    Path file = layout.serverJson(name);
    return Files.exists(file)
        ? Optional.of(Json.MAPPER.readValue(file.toFile(), FolderRuntime.class))
        : Optional.empty();
  }

  public void save(FolderRuntime runtime) throws IOException {
    writeJson(layout.serverJson(runtime.name()), runtime);
    writeIndex();
  }

  public void remove(String name) throws IOException {
    Files.deleteIfExists(layout.serverJson(name));
    writeIndex();
  }

  /** Appends {@code <UTC time> <event> <detail>} to the folder's service.log. */
  public void event(String name, String event, String detail) throws IOException {
    Path log = layout.serviceLog(name);
    Files.createDirectories(log.getParent());
    Files.writeString(log, Instant.now() + " " + event + (detail.isEmpty() ? "" : " " + detail) + "\n",
        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
  }

  private void writeIndex() throws IOException {
    List<Map<String, Object>> rows = loadAll().values().stream().map(r -> {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("name", r.name());
      row.put("status", r.status());
      row.put("pid", r.pid());
      row.put("path", r.path());
      return row;
    }).toList();
    Map<String, Object> index = new LinkedHashMap<>();
    index.put("updated_at", Instant.now().toString());
    index.put("folder_count", rows.size());
    index.put("folders", rows);
    writeJson(layout.stateDir().resolve("index.json"), index);
  }

  /** Whole-file replace: write a temp file, then rename over the target. */
  private static void writeJson(Path file, Object value) throws IOException {
    Files.createDirectories(file.getParent());
    Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
    Json.MAPPER.writeValue(tmp.toFile(), value);
    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }
}
