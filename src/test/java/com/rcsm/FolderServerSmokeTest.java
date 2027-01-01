package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Real processes against src/test/resources/mock-claude.sh. */
@EnabledOnOs({OS.LINUX, OS.MAC})
class FolderServerSmokeTest {
  @TempDir Path temp;

  @Test
  void enabledFolderStartsOneMockServerWithTheFixedCommandLine() throws Exception {
    RuntimeLayout layout = new RuntimeLayout(temp.resolve("runtime"));
    Files.createDirectories(layout.foldersDir());
    Files.createDirectories(layout.sessionSettings().getParent());
    Files.writeString(layout.sessionSettings(), "{}");
    Files.writeString(layout.settingsFile(), "{\"session_name_prefix\":\"home-pc\"}");
    Path work = Files.createDirectories(temp.resolve("myrepo")).toRealPath();
    Path record = temp.resolve("mock-claude-record.txt");

    String mock = Path.of("src/test/resources/mock-claude.sh").toAbsolutePath().toString();
    ProcessController processes = new ProcessController(mock, layout);
    FolderOrchestrator orch = new FolderOrchestrator(
        layout, new ConfigLoader(layout.foldersDir()), new StateStore(layout), processes);

    Path config = layout.foldersDir().resolve("demo.json");
    Files.writeString(config, "{\"path\":\"%s\",\"enabled\":true}".formatted(work));
    try {
      orch.bootstrap();
      assertTrue(waitFor(() -> Files.exists(record)), "mock claude did not start");
      long pid = new StateStore(layout).load("demo").orElseThrow().pid();
      assertTrue(processes.isAlive(pid));
      List<String> lines = Files.readAllLines(record);
      assertEquals("cwd=" + work, lines.get(0));
      assertEquals(List.of("remote-control", "--spawn", "worktree", "--capacity", "32",
          "--permission-mode", "default", "--settings", layout.sessionSettings().toString(),
          "--remote-control-session-name-prefix", "home-pc-demo"),
          lines.subList(1, 12).stream().map(l -> l.substring("arg=".length())).toList());
      assertTrue(waitFor(() -> read(layout.serverLog("demo")).contains("Connected · ")));
      orch.tick();
      SessionRecord sessions = SessionRecord.load(layout.sessionsJson("demo"));
      assertEquals("env_mock", sessions.environmentId);
      assertEquals("online", sessions.sessions.get("session_mock").state);
      assertTrue(read(layout.serviceLog("demo")).contains(" server.connected"));

      Files.writeString(config, "{\"path\":\"%s\",\"enabled\":false}".formatted(work));
      orch.onConfigCreatedOrModified(config);
      assertTrue(waitFor(() -> !processes.isAlive(pid)), "mock claude should stop when disabled");
      assertFalse(Files.exists(layout.serverJson("demo")));
    } finally {
      orch.stopAll();
    }
  }

  @Test
  void killedServerComesBackAndUntrustedFolderStops() throws Exception {
    RuntimeLayout layout = new RuntimeLayout(temp.resolve("runtime"));
    Files.createDirectories(layout.foldersDir());
    Files.createDirectories(layout.sessionSettings().getParent());
    Files.writeString(layout.sessionSettings(), "{}");
    Path work = Files.createDirectories(temp.resolve("myrepo")).toRealPath();
    String mock = Path.of("src/test/resources/mock-claude.sh").toAbsolutePath().toString();
    ProcessController processes = new ProcessController(mock, layout);
    StateStore state = new StateStore(layout);
    FolderOrchestrator orch = new FolderOrchestrator(layout, new ConfigLoader(layout.foldersDir()), state, processes);
    Path config = layout.foldersDir().resolve("demo.json");
    Files.writeString(config, "{\"path\":\"%s\",\"enabled\":true}".formatted(work));
    try {
      orch.bootstrap();
      assertTrue(waitFor(() -> read(layout.serverLog("demo")).contains("Connected")));
      long first = state.load("demo").orElseThrow().pid();
      new ProcessBuilder("kill", "-9", Long.toString(first)).start().waitFor();
      assertTrue(waitFor(() -> tickAndCheck(orch, () -> {
        var r = read(state, "demo");
        return r != null && "running".equals(r.status()) && r.pid() != first;
      }), 12_000), "killed server should come back within about 6 s");

      // Let the restarted mock get past its trust check before making the folder untrusted.
      assertTrue(waitFor(() -> read(layout.serverLog("demo")).split("Serving", -1).length == 3), read(layout.serverLog("demo")));
      Files.writeString(temp.resolve("mock-claude-untrusted"), "");
      // The second crash soon after a restart waits 10 s (back-off), then the mock refuses.
      long second = state.load("demo").orElseThrow().pid();
      new ProcessBuilder("kill", "-9", Long.toString(second)).start().waitFor();
      assertTrue(waitFor(() -> tickAndCheck(orch, () -> {
        var r = read(state, "demo");
        return r != null && "not_trusted".equals(r.status());
      }), 20_000), "untrusted folder should stop in not_trusted");
    } finally {
      orch.stopAll();
    }
  }

  private static boolean tickAndCheck(FolderOrchestrator orch, BooleanSupplier check) {
    try {
      orch.tick();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
    return check.getAsBoolean();
  }

  private static FolderRuntime read(StateStore state, String name) {
    try {
      return state.load(name).orElse(null);
    } catch (java.io.IOException e) {
      return null;
    }
  }

  private static String read(Path p) {
    try {
      return Files.exists(p) ? Files.readString(p) : "";
    } catch (java.io.IOException e) {
      return "";
    }
  }

  private static boolean waitFor(BooleanSupplier check) throws InterruptedException {
    return waitFor(check, 10_000);
  }

  private static boolean waitFor(BooleanSupplier check, long timeoutMs) throws InterruptedException {
    long deadline = System.currentTimeMillis() + timeoutMs;
    while (System.currentTimeMillis() < deadline) {
      if (check.getAsBoolean()) {
        return true;
      }
      Thread.sleep(100);
    }
    return check.getAsBoolean();
  }
}
