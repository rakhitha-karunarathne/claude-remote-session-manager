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

  @BeforeEach
  void setUp() throws Exception {
    layout = new RuntimeLayout(temp.resolve("runtime"));
    Files.createDirectories(layout.foldersDir());
    Files.createDirectories(layout.sessionSettings().getParent());
    Files.writeString(layout.sessionSettings(), "{}");
    processes = new FakeProcesses(layout);
    state = new StateStore(layout);
    orch = new FolderOrchestrator(layout, new ConfigLoader(layout.foldersDir()), state, processes);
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
        "x", "claude", java.time.Instant.EPOCH));
    ProcessController real = new ProcessController("claude", layout);
    FolderOrchestrator o = new FolderOrchestrator(layout, new ConfigLoader(layout.foldersDir()), state, real);
    o.bootstrap();
    assertTrue(state.load("old").isEmpty());
    o.stopAll(); // must not kill this JVM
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
