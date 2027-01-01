package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class ProcessControllerTest {
  @TempDir Path temp;

  @Test
  @EnabledOnOs({OS.LINUX, OS.MAC})
  void buildsTheFixedCommandLineFromFolderAndSettings() {
    RuntimeLayout layout = new RuntimeLayout(temp);
    ProcessController pc = new ProcessController("claude", layout);
    List<String> cmd = pc.buildCommand("myrepo",
        new FolderConfig("/w", true, true, null, null),
        new Settings("home-pc", "acceptEdits", 32, null));
    assertEquals(List.of("claude", "remote-control", "--spawn", "worktree", "--capacity", "32",
        "--permission-mode", "acceptEdits", "--settings", temp.resolve("agent/session-settings.json").toString(),
        "--remote-control-session-name-prefix", "home-pc-myrepo"), cmd);

    List<String> own = pc.buildCommand("myrepo",
        new FolderConfig("/w", true, false, "plan", 4), Settings.DEFAULTS);
    assertEquals("same-dir", own.get(own.indexOf("--spawn") + 1));
    assertEquals("4", own.get(own.indexOf("--capacity") + 1));
    assertEquals("plan", own.get(own.indexOf("--permission-mode") + 1));
    assertFalse(own.contains("--name"));
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void windowsWrapsNonExeWithCmd() {
    List<String> cmd = new ProcessController("claude", new RuntimeLayout(temp))
        .buildCommand("a", new FolderConfig("C:\\w", true, true, null, null), Settings.DEFAULTS);
    assertEquals(List.of("cmd.exe", "/c", "claude"), cmd.subList(0, 3));
  }

  @Test
  void stripsClaudeTokensFromServerEnvironment() {
    Map<String, String> env = new HashMap<>(Map.of(
        "ANTHROPIC_API_KEY", "k", "ANTHROPIC_AUTH_TOKEN", "t", "CLAUDE_CODE_OAUTH_TOKEN", "o", "KEEP", "1"));
    ProcessController.prepareEnvironment(env);
    assertFalse(env.containsKey("ANTHROPIC_API_KEY"));
    assertFalse(env.containsKey("ANTHROPIC_AUTH_TOKEN"));
    assertFalse(env.containsKey("CLAUDE_CODE_OAUTH_TOKEN"));
    assertTrue(env.containsKey("KEEP"));
  }
}
