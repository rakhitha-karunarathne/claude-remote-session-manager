package com.rcsm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
  static final Duration FIRST_DELAY = Duration.ofSeconds(5);
  static final Duration MAX_DELAY = Duration.ofMinutes(5);
  static final Duration STABLE_RUN = Duration.ofMinutes(10);
  static final String NOT_TRUSTED_TEXT = "Workspace not trusted";

  private final Clock clock;
  private final Map<String, FolderRuntime> running = new ConcurrentHashMap<>();
  /** server.log size when each server started, so only its own output is searched. */
  private final Map<String, Long> logOffsets = new ConcurrentHashMap<>();
  private final Map<String, Duration> lastDelay = new ConcurrentHashMap<>();
  private final Map<String, PendingRestart> pending = new ConcurrentHashMap<>();
  /** Set by stopAll, so a late config event cannot start a server after shutdown (INV-7). */
  private boolean stopping;

  public FolderOrchestrator(
      RuntimeLayout layout, ConfigLoader configs, StateStore state, ProcessController processes
  ) {
    this(layout, configs, state, processes, Clock.systemUTC());
  }

  FolderOrchestrator(
      RuntimeLayout layout, ConfigLoader configs, StateStore state, ProcessController processes, Clock clock
  ) {
    this.clock = clock;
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
        logOffsets.put(runtime.name(), size(layout.serverLog(runtime.name())));
        LOG.info(() -> "Adopted running folder server " + runtime.name() + " pid=" + runtime.pid());
      } else if (!FolderRuntime.NOT_TRUSTED.equals(runtime.status())) {
        state.remove(runtime.name());
      }
    }
    reconcileAll();
  }

  public synchronized void reconcileAll() throws IOException, InterruptedException {
    Map<String, ConfigLoader.LoadedConfig> desired = configs.loadAll();
    Set<String> known = new HashSet<>(desired.keySet());
    known.addAll(running.keySet());
    known.addAll(state.loadAll().keySet()); // clears state of folders whose file is gone
    for (String name : known) {
      ConfigLoader.LoadedConfig loaded = desired.get(name);
      if (loaded == null) {
        stopServer(name, "config removed");
        state.remove(name);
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
    String name = ConfigLoader.folderName(file);
    stopServer(name, "config deleted");
    state.remove(name);
  }

  /** Runs every second: notes exited servers and starts the restarts that are due (AD-4). */
  public synchronized void tick() throws IOException, InterruptedException {
    reapDead();
    Instant now = clock.instant();
    for (PendingRestart restart : Set.copyOf(pending.values())) {
      if (now.isBefore(restart.due())) {
        continue;
      }
      pending.remove(restart.name());
      if (!Files.exists(restart.configFile())) {
        state.remove(restart.name());
        continue;
      }
      try {
        applyDesired(configs.load(restart.configFile()));
      } catch (IOException | IllegalArgumentException e) {
        LOG.warning(() -> "Not restarting " + restart.name() + ": " + e.getMessage());
      }
    }
  }

  /** A server that exited without a stop request is marked not trusted, or restarted with back-off. */
  public synchronized void reapDead() throws IOException {
    for (String name : Set.copyOf(running.keySet())) {
      FolderRuntime runtime = running.get(name);
      if (runtime == null || processes.isAlive(runtime.pid())) {
        continue;
      }
      running.remove(name);
      state.event(name, "server.exit", "pid=" + runtime.pid());
      Path configFile = Path.of(runtime.configFile());
      if (outputSinceStart(name).contains(NOT_TRUSTED_TEXT)) {
        state.save(runtime.stopped(FolderRuntime.NOT_TRUSTED,
            "run `claude` once in " + runtime.path() + " as the agent account to trust it",
            modified(configFile)));
        state.event(name, "folder.not_trusted", "");
        LOG.warning(() -> "Folder " + name + " is not trusted by Claude Code; not restarting");
        continue;
      }
      Duration ran = Duration.between(runtime.startedAt(), clock.instant());
      Duration previous = lastDelay.get(name);
      Duration delay = previous == null || ran.compareTo(STABLE_RUN) >= 0
          ? FIRST_DELAY
          : min(previous.multipliedBy(2), MAX_DELAY);
      lastDelay.put(name, delay);
      Instant due = clock.instant().plus(delay);
      pending.put(name, new PendingRestart(name, configFile, due));
      state.save(runtime.stopped(FolderRuntime.RESTARTING, "exited; restart at " + due, null));
      state.event(name, "server.restart_scheduled", "delay=" + delay.toSeconds() + "s");
      LOG.warning(() -> "Folder server " + name + " exited (pid " + runtime.pid() + "); restart in "
          + delay.toSeconds() + " s");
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
      if (!FolderRuntime.NOT_TRUSTED.equals(leftover.status())) { // kept until the file changes (AD-9)
        state.remove(leftover.name());
      }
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
    // A not-trusted folder waits for its file to change (AD-9).
    var last = state.load(name);
    if (last.isPresent() && FolderRuntime.NOT_TRUSTED.equals(last.get().status())
        && Objects.equals(last.get().configModified(), modified(loaded.file()))) {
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

    pending.remove(name);
    state.event(name, "folder.start", "");
    long offset = size(layout.serverLog(name));
    ProcessController.StartedProcess started;
    try {
      started = processes.start(name, config, settings);
    } catch (IOException | IllegalStateException e) {
      state.save(FolderRuntime.failed(name, config.path(), configFile, e.getMessage()));
      state.event(name, "folder.failed", e.getMessage());
      LOG.log(Level.WARNING, "Folder server " + name + " failed to start", e);
      return;
    }
    FolderRuntime runtime = FolderRuntime.running(name, config.path(), configFile, started, clock.instant());
    running.put(name, runtime);
    logOffsets.put(name, offset);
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
    pending.remove(name);
    lastDelay.remove(name);
    FolderRuntime current = running.remove(name);
    if (current == null) {
      return;
    }
    processes.stop(current.pid());
    state.remove(name);
    state.event(name, "server.stop", reason);
    LOG.info(() -> "Stopped folder server " + name + " (" + reason + ")");
  }

  private String outputSinceStart(String name) throws IOException {
    Path log = layout.serverLog(name);
    if (!Files.exists(log)) {
      return "";
    }
    byte[] all = Files.readAllBytes(log);
    long offset = logOffsets.getOrDefault(name, 0L);
    int from = offset > all.length ? 0 : (int) offset; // a shorter log was rotated: read it all
    return new String(all, from, all.length - from, java.nio.charset.StandardCharsets.UTF_8);
  }

  private static long size(Path file) throws IOException {
    return Files.exists(file) ? Files.size(file) : 0;
  }

  private static Instant modified(Path file) throws IOException {
    return Files.exists(file) ? Files.getLastModifiedTime(file).toInstant() : null;
  }

  private static Duration min(Duration a, Duration b) {
    return a.compareTo(b) <= 0 ? a : b;
  }

  private record PendingRestart(String name, Path configFile, Instant due) {}
}
