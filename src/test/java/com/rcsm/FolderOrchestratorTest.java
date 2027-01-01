package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FolderOrchestratorTest {
  @TempDir Path temp;
  RuntimeLayout layout;
  FakeProcesses processes;
  FolderOrchestrator orch;
  StateStore state;
  MutableClock clock;

  @BeforeEach
  void setUp() throws Exception {
    layout = new RuntimeLayout(temp.resolve("runtime"));
    Files.createDirectories(layout.foldersDir());
    Files.createDirectories(layout.sessionSettings().getParent());
    Files.writeString(layout.sessionSettings(), "{}");
    processes = new FakeProcesses(layout);
    state = new StateStore(layout);
    clock = new MutableClock();
    orch = new FolderOrchestrator(layout, new ConfigLoader(layout.foldersDir()), state, processes, clock);
  }

  @Test
  void startsRestartsOnChangeAndStopsOnDisableAndDelete() throws Exception {
    Path workA = Files.createDirectories(temp.resolve("work-a"));
    Path workB = Files.createDirectories(temp.resolve("work-b"));
    Path config = writeFolder("alpha", workA, true, "");

    orch.bootstrap();
    assertEquals(1, processes.starts.size());
    assertEquals("running", state.load("alpha").orElseThrow().status());
    assertTrue(Files.readString(layout.serviceLog("alpha")).contains(" folder.start"));

    orch.onConfigCreatedOrModified(config); // unchanged: no restart
    assertEquals(1, processes.starts.size());

    writeFolder("alpha", workA, true, ",\"permission_mode\":\"plan\"");
    orch.onConfigCreatedOrModified(config);
    assertEquals(1, processes.stops.size());
    assertEquals(2, processes.starts.size());

    writeFolder("alpha", workB, true, "");
    orch.onConfigCreatedOrModified(config);
    assertEquals(workB.toString(), processes.starts.get(2).config().path());

    writeFolder("alpha", workB, false, "");
    orch.onConfigCreatedOrModified(config);
    assertEquals(3, processes.stops.size());
    assertTrue(state.load("alpha").isEmpty());

    writeFolder("alpha", workB, true, "");
    orch.onConfigCreatedOrModified(config);
    Files.delete(config);
    orch.onConfigDeleted(config);
    assertEquals(4, processes.stops.size());
    assertTrue(processes.alive.isEmpty());
  }

  @Test
  void refusesMissingPathRuntimeOverlapAndMissingSessionSettings() throws Exception {
    writeFolder("gone", temp.resolve("nope"), true, "");
    writeFolder("inside", Files.createDirectories(layout.root().resolve("state")), true, "");
    writeFolder("parent", temp, true, "");
    orch.bootstrap();
    assertTrue(processes.starts.isEmpty());
    assertEquals("failed", state.load("gone").orElseThrow().status());
    assertTrue(state.load("inside").orElseThrow().reason().contains("runtime folder"));
    assertTrue(state.load("parent").orElseThrow().reason().contains("runtime folder"));

    Files.delete(layout.sessionSettings());
    Path ok = writeFolder("ok", Files.createDirectories(temp.resolve("work")), true, "");
    orch.onConfigCreatedOrModified(ok);
    assertTrue(processes.starts.isEmpty());
    assertTrue(state.load("ok").orElseThrow().reason().contains("session settings"));
  }

  @Test
  void stopAllStopsEveryServerAndExitIsLogged() throws Exception {
    writeFolder("a", Files.createDirectories(temp.resolve("wa")), true, "");
    writeFolder("b", Files.createDirectories(temp.resolve("wb")), true, "");
    orch.bootstrap();
    assertEquals(2, processes.alive.size());

    processes.alive.remove(processes.starts.get(0).pid());
    orch.reapDead();
    assertTrue(Files.readString(layout.serviceLog("a")).contains(" server.exit"));

    orch.stopAll();
    assertTrue(processes.alive.isEmpty());
    assertFalse(Files.exists(layout.serverJson("b")));
  }

  @Test
  void noServerStartsAfterStopAll() throws Exception {
    orch.stopAll();
    Path config = writeFolder("late", Files.createDirectories(temp.resolve("wl")), true, "");
    orch.onConfigCreatedOrModified(config);
    assertTrue(processes.starts.isEmpty());
  }

  @Test
  void doesNotAdoptAReusedPid() throws Exception {
    long pid = ProcessHandle.current().pid(); // alive, but not the server that was recorded
    state.save(new FolderRuntime("old", temp.toString(), pid, java.time.Instant.now(), "running", null,
        "x", "claude", java.time.Instant.EPOCH, null));
    ProcessController real = new ProcessController("claude", layout);
    FolderOrchestrator o = new FolderOrchestrator(layout, new ConfigLoader(layout.foldersDir()), state, real);
    o.bootstrap();
    assertTrue(state.load("old").isEmpty());
    o.stopAll(); // must not kill this JVM
  }

  @Test
  void restartsAnExitedServerWithDoublingDelayCappedAndReset() throws Exception {
    writeFolder("a", Files.createDirectories(temp.resolve("wa")), true, "");
    orch.bootstrap();
    // Each crash right after start: 5, 10, 20, ... s, capped at 300 s.
    long[] expected = {5, 10, 20, 40, 80, 160, 300, 300};
    for (long seconds : expected) {
      crashLatest();
      orch.tick();
      int before = processes.starts.size();
      clock.advance(seconds - 1);
      orch.tick();
      assertEquals(before, processes.starts.size(), "too early for the " + seconds + " s restart");
      assertEquals("restarting", state.load("a").orElseThrow().status());
      clock.advance(1);
      orch.tick();
      assertEquals(before + 1, processes.starts.size(), "restart due after " + seconds + " s");
    }
    // After 10 min of running, the next crash waits 5 s again.
    clock.advance(600);
    crashLatest();
    orch.tick();
    int before = processes.starts.size();
    clock.advance(5);
    orch.tick();
    assertEquals(before + 1, processes.starts.size());
    assertTrue(Files.readString(layout.serviceLog("a")).contains("server.restart_scheduled delay=5s"));
  }

  @Test
  void noRestartOnceTheFolderIsDisabled() throws Exception {
    Path work = Files.createDirectories(temp.resolve("wa"));
    Path config = writeFolder("a", work, true, "");
    orch.bootstrap();
    crashLatest();
    orch.tick();
    writeFolder("a", work, false, "");
    orch.onConfigCreatedOrModified(config);
    clock.advance(60);
    orch.tick();
    assertEquals(1, processes.starts.size());
    assertTrue(state.load("a").isEmpty());
  }

  @Test
  void notTrustedStaysStoppedAcrossServiceRestartUntilTheFileChanges() throws Exception {
    Path work = Files.createDirectories(temp.resolve("wa"));
    Path config = writeFolder("a", work, true, "");
    Files.createDirectories(layout.home("a"));
    Files.writeString(layout.serverLog("a"), "Error: Workspace not trusted. (from an older run)\n");
    orch.bootstrap();
    crashLatest(); // old output must not count
    orch.tick();
    assertEquals("restarting", state.load("a").orElseThrow().status());
    clock.advance(5);
    orch.tick();
    assertEquals(2, processes.starts.size());

    Files.writeString(layout.serverLog("a"), "Error: Workspace not trusted. Please run `claude` in "
        + work + " first\n", java.nio.file.StandardOpenOption.APPEND);
    crashLatest();
    orch.tick();
    clock.advance(600);
    orch.tick();
    assertEquals(2, processes.starts.size());
    assertEquals("not_trusted", state.load("a").orElseThrow().status());

    orch.stopAll(); // a clean service stop keeps not_trusted too
    FolderOrchestrator again = new FolderOrchestrator(
        layout, new ConfigLoader(layout.foldersDir()), state, processes, clock);
    again.bootstrap();
    assertEquals(2, processes.starts.size());
    assertEquals("not_trusted", state.load("a").orElseThrow().status());

    again.start("a"); // Start clears not_trusted (INV-16)
    assertEquals(3, processes.starts.size());
    assertEquals("running", state.load("a").orElseThrow().status());
  }

  @Test
  void consoleStopHoldsAcrossServiceRestartUntilStart() throws Exception {
    Path config = writeFolder("a", Files.createDirectories(temp.resolve("wa")), true, "");
    orch.bootstrap();
    orch.stop("a");
    assertTrue(processes.alive.isEmpty());
    assertEquals("stopped", state.load("a").orElseThrow().status());
    orch.onConfigCreatedOrModified(config); // same file: stays stopped
    orch.stopAll();
    FolderOrchestrator again = new FolderOrchestrator(
        layout, new ConfigLoader(layout.foldersDir()), state, processes, clock);
    again.bootstrap();
    assertEquals(1, processes.starts.size());
    assertEquals("stopped", state.load("a").orElseThrow().status());

    again.start("a");
    assertEquals(2, processes.starts.size());
    assertEquals("running", state.load("a").orElseThrow().status());
    again.restart("a");
    assertEquals(3, processes.starts.size());
    assertEquals(1, processes.alive.size());

    again.stop("a");
    writeFolder("a", temp.resolve("wa"), true, ",\"capacity\":4");
    Files.setLastModifiedTime(config, java.nio.file.attribute.FileTime.from(java.time.Instant.now().plusSeconds(5)));
    again.onConfigCreatedOrModified(config); // a changed file ends the hold
    assertEquals(4, processes.starts.size());
  }

  @Test
  void consoleActionsNeedAnEnabledFolderFile() throws Exception {
    writeFolder("off", Files.createDirectories(temp.resolve("wo")), false, "");
    orch.bootstrap();
    org.junit.jupiter.api.Assertions.assertThrows(java.util.NoSuchElementException.class, () -> orch.start("nope"));
    org.junit.jupiter.api.Assertions.assertThrows(java.util.NoSuchElementException.class, () -> orch.stop("../runtime/x"));
    org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> orch.start("off"));
    org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> orch.stop("off"));
    assertTrue(processes.starts.isEmpty());
  }

  @Test
  void stateOfARemovedFolderIsClearedOnReconcile() throws Exception {
    Path config = writeFolder("a", Files.createDirectories(temp.resolve("wa")), true, "");
    orch.bootstrap();
    crashLatest();
    orch.tick();
    assertEquals("restarting", state.load("a").orElseThrow().status());
    Files.delete(config);
    orch.reconcileAll();
    assertTrue(state.load("a").isEmpty());
  }

  @Test
  void sessionsGoOfflineWhenTheServerExitsAndSurviveAServiceRestart() throws Exception {
    writeFolder("a", Files.createDirectories(temp.resolve("wa")), true, "");
    orch.bootstrap();
    Files.writeString(layout.serverLog("a"),
        "Connected · https://claude.ai/code/session_1\n");
    orch.tick();
    assertEquals("online", SessionRecord.load(layout.sessionsJson("a")).sessions.get("session_1").state);
    assertTrue(Files.readString(layout.serviceLog("a")).contains(" server.connected"));

    crashLatest();
    orch.tick();
    assertEquals("offline", SessionRecord.load(layout.sessionsJson("a")).sessions.get("session_1").state);

    orch.stopAll();
    FolderOrchestrator again =
        new FolderOrchestrator(layout, new ConfigLoader(layout.foldersDir()), state, processes, clock);
    again.bootstrap();
    assertEquals(1, SessionRecord.load(layout.sessionsJson("a")).sessions.size());

    // A deliberate stop also takes the sessions offline.
    Files.writeString(layout.serverLog("a"),
        "Connected · https://claude.ai/code/session_1\n", java.nio.file.StandardOpenOption.APPEND);
    again.tick();
    assertEquals("online", SessionRecord.load(layout.sessionsJson("a")).sessions.get("session_1").state);
    again.stopAll();
    assertEquals("offline", SessionRecord.load(layout.sessionsJson("a")).sessions.get("session_1").state);
  }

  private void crashLatest() {
    processes.alive.remove(processes.starts.get(processes.starts.size() - 1).pid());
  }

  static final class MutableClock extends java.time.Clock {
    private java.time.Instant now = java.time.Instant.parse("2027-01-01T00:00:00Z");

    void advance(long seconds) {
      now = now.plusSeconds(seconds);
    }

    @Override
    public java.time.Instant instant() {
      return now;
    }

    @Override
    public java.time.ZoneId getZone() {
      return java.time.ZoneOffset.UTC;
    }

    @Override
    public java.time.Clock withZone(java.time.ZoneId zone) {
      return this;
    }
  }

  private Path writeFolder(String name, Path path, boolean enabled, String extra) throws Exception {
    Path file = layout.foldersDir().resolve(name + ".json");
    Files.writeString(file, "{\"path\":\"%s\",\"enabled\":%s%s}"
        .formatted(path.toString().replace("\\", "\\\\"), enabled, extra));
    return file;
  }

  /** Records start and stop without launching the CLI. */
  static final class FakeProcesses extends ProcessController {
    private final AtomicLong nextPid = new AtomicLong(1000);
    final List<Start> starts = new ArrayList<>();
    final List<Long> stops = new ArrayList<>();
    final Set<Long> alive = new HashSet<>();

    FakeProcesses(RuntimeLayout layout) {
      super("claude", layout);
    }

    @Override
    public StartedProcess start(String name, FolderConfig config, Settings settings) {
      long pid = nextPid.getAndIncrement();
      alive.add(pid);
      starts.add(new Start(name, config, pid));
      return new StartedProcess(pid, String.join(" ", command(name, config, settings)), null);
    }

    @Override
    public boolean isAlive(long pid) {
      return alive.contains(pid);
    }

    @Override
    public java.time.Instant startInstant(long pid) {
      return null;
    }

    @Override
    public void stop(long pid) {
      alive.remove(pid);
      stops.add(pid);
    }

    record Start(String name, FolderConfig config, long pid) {}
  }
}
