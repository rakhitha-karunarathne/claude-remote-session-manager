package com.rcsm;

import java.nio.file.Path;

/**
 * Files under the runtime folder:
 *
 * <pre>
 *   runtime/
 *     config/settings.json
 *     config/folders/&lt;name&gt;.json
 *     agent/session-settings.json
 *     state/index.json
 *     state/&lt;name&gt;/{server.json, sessions.json, server.log, service.log}
 * </pre>
 */
public record RuntimeLayout(Path root) {
  public RuntimeLayout {
    root = root.toAbsolutePath().normalize();
  }

  public Path settingsFile() {
    return root.resolve("config").resolve("settings.json");
  }

  public Path foldersDir() {
    return root.resolve("config").resolve("folders");
  }

  /** Deny-list settings passed to every folder server (AD-10); E03's install writes it. */
  public Path sessionSettings() {
    return root.resolve("agent").resolve("session-settings.json");
  }

  public Path stateDir() {
    return root.resolve("state");
  }

  public Path home(String name) {
    return stateDir().resolve(name);
  }

  public Path serverJson(String name) {
    return home(name).resolve("server.json");
  }

  public Path serverLog(String name) {
    return home(name).resolve("server.log");
  }

  public Path sessionsJson(String name) {
    return home(name).resolve("sessions.json");
  }

  public Path serviceLog(String name) {
    return home(name).resolve("service.log");
  }
}
