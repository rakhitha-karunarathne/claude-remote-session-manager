package com.rcsm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/** {@code state/<name>/server.json}: what the service last did with a folder's server. No secrets (INV-5). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FolderRuntime(
    String name,
    String path,
    long pid,
    @JsonProperty("started_at") Instant startedAt,
    String status,
    String reason,
    @JsonProperty("config_file") String configFile,
    @JsonProperty("command_line") String commandLine,
    @JsonProperty("process_start") Instant processStart
) {
  public static final String RUNNING = "running";
  public static final String FAILED = "failed";

  static FolderRuntime running(
      String name, String path, String configFile, ProcessController.StartedProcess started
  ) {
    return new FolderRuntime(name, path, started.pid(), Instant.now(), RUNNING, null, configFile,
        started.commandLine(), started.processStart());
  }

  static FolderRuntime failed(String name, String path, String configFile, String reason) {
    return new FolderRuntime(name, path, 0, Instant.now(), FAILED, reason, configFile, null, null);
  }
}
