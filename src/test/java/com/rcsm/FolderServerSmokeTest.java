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
      assertTrue(waitFor(() -> read(layout.serverLog("demo")).contains("Environment ID: env_mock")));

      Files.writeString(config, "{\"path\":\"%s\",\"enabled\":false}".formatted(work));
      orch.onConfigCreatedOrModified(config);
      assertTrue(waitFor(() -> !processes.isAlive(pid)), "mock claude should stop when disabled");
      assertFalse(Files.exists(layout.serverJson("demo")));
    } finally {
      orch.stopAll();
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
    long deadline = System.currentTimeMillis() + 10_000;
    while (System.currentTimeMillis() < deadline) {
      if (check.getAsBoolean()) {
        return true;
      }
      Thread.sleep(100);
    }
    return check.getAsBoolean();
  }
}
