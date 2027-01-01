package com.rcsm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Keeps the running folder servers equal to the enabled work-folder files (AD-2). */
public final class FolderOrchestrator {
  private static final Logger LOG = Logger.getLogger(FolderOrchestrator.class.getName());

  private final RuntimeLayout layout;
  private final ConfigLoader configs;
  private final StateStore state;
  private final ProcessController processes;
  private final Map<String, FolderRuntime> running = new ConcurrentHashMap<>();
  /** Set by stopAll, so a late config event cannot start a server after shutdown (INV-7). */
  private boolean stopping;

  public FolderOrchestrator(
      RuntimeLayout layout, ConfigLoader configs, StateStore state, ProcessController processes
  ) {
    this.layout = layout;
    this.configs = configs;
    this.state = state;
    this.processes = processes;
  }

  public synchronized void bootstrap() throws IOException, InterruptedException {
    for (FolderRuntime runtime : state.loadAll().values()) {
      if (FolderRuntime.RUNNING.equals(runtime.status()) && processes.isAlive(runtime.pid())
          && Objects.equals(processes.startInstant(runtime.pid()), runtime.processStart())) {
        running.put(runtime.name(), runtime);
        LOG.info(() -> "Adopted running folder server " + runtime.name() + " pid=" + runtime.pid());
      } else {
        state.remove(runtime.name());
      }
    }
    reconcileAll();
  }

  public synchronized void reconcileAll() throws IOException, InterruptedException {
    Map<String, ConfigLoader.LoadedConfig> desired = configs.loadAll();
    Set<String> known = new HashSet<>(desired.keySet());
    known.addAll(running.keySet());
    for (String name : known) {
      ConfigLoader.LoadedConfig loaded = desired.get(name);
      if (loaded == null) {
        stopServer(name, "config removed");
      } else {
        applyDesired(loaded);
      }
    }
    reapDead();
  }

  public synchronized void onConfigCreatedOrModified(Path file) throws IOException, InterruptedException {
    if (!ConfigLoader.isFolderFile(file)) {
      return;
    }
    ConfigLoader.LoadedConfig loaded;
    try {
      loaded = configs.load(file);
    } catch (IOException | IllegalArgumentException e) {
      LOG.warning(() -> "Skipping " + file.getFileName() + ": " + e.getMessage());
      return;
    }
    applyDesired(loaded);
  }

  public synchronized void onConfigDeleted(Path file) throws IOException, InterruptedException {
    stopServer(ConfigLoader.folderName(file), "config deleted");
  }

  /** Notes servers that exited; S2 adds the restart with back-off. */
  public synchronized void reapDead() throws IOException {
    for (String name : Set.copyOf(running.keySet())) {
      FolderRuntime runtime = running.get(name);
      if (runtime != null && !processes.isAlive(runtime.pid())) {
        running.remove(name);
        state.remove(name);
        state.event(name, "server.exit", "pid=" + runtime.pid());
        LOG.warning(() -> "Folder server " + name + " exited (pid " + runtime.pid() + ")");
      }
    }
  }

  /** Stops every server this service started (INV-7). */
  public synchronized void stopAll() throws IOException, InterruptedException {
    stopping = true;
    for (String name : Set.copyOf(running.keySet())) {
      stopServer(name, "service stop");
    }
    for (FolderRuntime leftover : state.loadAll().values()) {
      if (leftover.pid() > 0 && processes.isAlive(leftover.pid())) {
        processes.stop(leftover.pid());
      }
      state.remove(leftover.name());
    }
  }

  private void applyDesired(ConfigLoader.LoadedConfig loaded) throws IOException, InterruptedException {
    String name = loaded.name();
    FolderConfig config = loaded.config();
    if (!config.enabled()) {
      stopServer(name, "disabled");
      state.remove(name);
      return;
    }

    Settings settings;
    try {
      settings = Settings.load(layout.settingsFile());
    } catch (IOException | IllegalArgumentException e) {
      state.save(FolderRuntime.failed(name, config.path(), loaded.file().toString(), "settings.json: " + e.getMessage()));
      LOG.warning(() -> "Not starting folder server " + name + ": settings.json: " + e.getMessage());
      return;
    }
    FolderRuntime current = running.get(name);
    if (current != null && processes.isAlive(current.pid())) {
      if (Objects.equals(current.path(), config.path()) && sameCommand(current, name, config, settings)) {
        return;
      }
      stopServer(name, "folder file changed");
    } else if (current != null) {
      running.remove(name);
    }
    startServer(loaded, settings);
  }

  private boolean sameCommand(FolderRuntime current, String name, FolderConfig config, Settings settings) {
    try {
      return current.commandLine().equals(String.join(" ", processes.command(name, config, settings)));
    } catch (IllegalStateException e) {
      return false; // the new agent account cannot be used; startServer records why
    }
  }

  private void startServer(ConfigLoader.LoadedConfig loaded, Settings settings) throws IOException {
    String name = loaded.name();
    FolderConfig config = loaded.config();
    if (stopping) {
      return;
    }
    String configFile = loaded.file().toAbsolutePath().toString();
    String refusal = refusal(config);
    if (refusal != null) {
      state.save(FolderRuntime.failed(name, config.path(), configFile, refusal));
      state.event(name, "folder.failed", refusal);
      LOG.warning(() -> "Not starting folder server " + name + ": " + refusal);
      return;
    }

    state.event(name, "folder.start", "");
    ProcessController.StartedProcess started;
    try {
      started = processes.start(name, config, settings);
    } catch (IOException | IllegalStateException e) {
      state.save(FolderRuntime.failed(name, config.path(), configFile, e.getMessage()));
      state.event(name, "folder.failed", e.getMessage());
      LOG.log(Level.WARNING, "Folder server " + name + " failed to start", e);
      return;
    }
    FolderRuntime runtime = FolderRuntime.running(name, config.path(), configFile, started);
    running.put(name, runtime);
    state.save(runtime);
    LOG.info(() -> "Started folder server " + name + " pid=" + started.pid() + " dir=" + config.path());
  }

  /** Why a folder server must not start (E01-REQ-07, INV-10, AD-10), or null. */
  String refusal(FolderConfig config) throws IOException {
    Path folder = Path.of(config.path());
    if (!Files.isDirectory(folder)) {
      return "path does not exist: " + config.path();
    }
    Path realFolder = folder.toRealPath();
    Path realRuntime = layout.root().toRealPath();
    if (realFolder.startsWith(realRuntime) || realRuntime.startsWith(realFolder)) {
      return "path contains or is inside the runtime folder: " + config.path();
    }
    if (!Files.isRegularFile(layout.sessionSettings())) {
      return "session settings file missing: " + layout.sessionSettings();
    }
    return null;
  }

  private void stopServer(String name, String reason) throws IOException, InterruptedException {
    FolderRuntime current = running.remove(name);
    if (current == null) {
      return;
    }
    processes.stop(current.pid());
    state.remove(name);
    state.event(name, "server.stop", reason);
    LOG.info(() -> "Stopped folder server " + name + " (" + reason + ")");
  }
}
