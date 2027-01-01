package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FolderConfigTest {
  @TempDir Path temp;

  @Test
  void defaultsWorktreeOnAndIgnoresUnknownKeys() throws Exception {
    FolderConfig c = Json.MAPPER.readValue(
        "{\"path\":\"/w\",\"enabled\":true,\"surprise\":1}", FolderConfig.class);
    assertTrue(c.worktree());
    assertNull(c.permissionMode());
    assertNull(c.capacity());
    assertFalse(Json.MAPPER.readValue("{\"path\":\"/w\",\"worktree\":false}", FolderConfig.class).worktree());
  }

  @Test
  void pathIsRequired() {
    assertThrows(Exception.class, () -> Json.MAPPER.readValue("{\"enabled\":true}", FolderConfig.class));
  }

  @Test
  void settingsDefaultWhenFileMissingAndFillBlanks() throws Exception {
    assertEquals(Settings.DEFAULTS, Settings.load(temp.resolve("missing.json")));
    Path file = temp.resolve("settings.json");
    Files.writeString(file, "{\"session_name_prefix\":\"home-pc\",\"agent_account\":\" \"}");
    Settings s = Settings.load(file);
    assertEquals("home-pc", s.sessionNamePrefix());
    assertEquals("default", s.defaultPermissionMode());
    assertEquals(32, s.defaultCapacity());
    assertNull(s.agentAccount());
  }

  @Test
  void rejectsValuesThatCmdExeWouldReadAsCommands() throws Exception {
    assertThrows(Exception.class, () -> Json.MAPPER.readValue(
        "{\"path\":\"/w\",\"permission_mode\":\"default&calc\"}", FolderConfig.class));
    Path file = temp.resolve("settings.json");
    Files.writeString(file, "{\"session_name_prefix\":\"pc&calc\"}");
    assertThrows(Exception.class, () -> Settings.load(file));
    Files.writeString(file, "{\"default_permission_mode\":\"plan|calc\"}");
    assertThrows(Exception.class, () -> Settings.load(file));
    assertEquals("acceptEdits", Json.MAPPER.readValue(
        "{\"path\":\"/w\",\"permission_mode\":\"acceptEdits\"}", FolderConfig.class).permissionMode());
  }

  @Test
  void loaderSkipsBadNamesAndBadJson() throws Exception {
    Path dir = Files.createDirectories(temp.resolve("folders"));
    Files.writeString(dir.resolve("my-repo.json"), "{\"path\":\"/w\",\"enabled\":true}");
    Files.writeString(dir.resolve("My_Repo.json"), "{\"path\":\"/w\",\"enabled\":true}");
    Files.writeString(dir.resolve("my.repo.json"), "{\"path\":\"/w\",\"enabled\":true}");
    Files.writeString(dir.resolve("broken.json"), "{");
    assertEquals(java.util.Set.of("my-repo"), new ConfigLoader(dir).loadAll().keySet());
  }
}
