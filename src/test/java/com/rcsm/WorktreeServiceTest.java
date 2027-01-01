package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Runs against a real git repository laid out like a worktree-mode folder server leaves it. */
class WorktreeServiceTest {
  @TempDir Path temp;
  Path repo;
  RuntimeLayout layout;
  WorktreeService service;

  @BeforeEach
  void setUp() throws Exception {
    repo = Files.createDirectories(temp.resolve("repo")).toRealPath();
    git(repo, "init", "-q", "-b", "main");
    git(repo, "config", "user.email", "t@example.com");
    git(repo, "config", "user.name", "t");
    Files.writeString(repo.resolve("a.txt"), "a");
    git(repo, "add", "a.txt");
    git(repo, "commit", "-q", "-m", "init");
    for (String id : new String[] {"clean", "dirty", "ahead", "online"}) {
      git(repo, "worktree", "add", "-q", "-b", "worktree-bridge-cse_" + id,
          ".claude/worktrees/bridge-cse_" + id);
    }
    git(repo, "worktree", "lock", ".claude/worktrees/bridge-cse_clean"); // stale lock after a crash
    Files.writeString(repo.resolve(".claude/worktrees/bridge-cse_dirty/new.txt"), "x");
    Path ahead = repo.resolve(".claude/worktrees/bridge-cse_ahead");
    Files.writeString(ahead.resolve("b.txt"), "b");
    git(ahead, "add", "b.txt");
    git(ahead, "commit", "-q", "-m", "work");
    git(repo, "worktree", "add", "-q", "-b", "other", temp.resolve("elsewhere").toString()); // not a session

    layout = new RuntimeLayout(temp.resolve("runtime"));
    SessionRecord sessions = new SessionRecord();
    sessions.apply(new ServerLogReader.Connected("session_online", Instant.now()));
    sessions.apply(new ServerLogReader.Connected("session_clean", Instant.now()));
    sessions.serverExited(Instant.now());
    sessions.apply(new ServerLogReader.Connected("session_online", Instant.now()));
    sessions.save(layout.sessionsJson("repo"));
    service = new WorktreeService(layout);
  }

  @Test
  void listsSessionWorktreesWithInUseAndUnsavedWork() throws Exception {
    Map<String, WorktreeService.Worktree> byName = service.list("repo", repo).stream()
        .collect(Collectors.toMap(WorktreeService.Worktree::name, w -> w));
    assertEquals(java.util.Set.of("bridge-cse_clean", "bridge-cse_dirty", "bridge-cse_ahead", "bridge-cse_online"),
        byName.keySet());
    var clean = byName.get("bridge-cse_clean");
    assertTrue(clean.locked());
    assertFalse(clean.inUse()); // locked, but its session is offline
    assertFalse(clean.unsavedWork());
    assertEquals("worktree-bridge-cse_clean", clean.branch());
    assertEquals("session_clean", clean.sessionId());
    assertTrue(byName.get("bridge-cse_dirty").unsavedWork());
    assertTrue(byName.get("bridge-cse_ahead").unsavedWork());
    assertTrue(byName.get("bridge-cse_online").inUse());
  }

  @Test
  void deletesACleanLockedWorktreeAndItsBranchOnly() throws Exception {
    service.delete("repo", repo, "bridge-cse_clean", false);
    assertFalse(Files.exists(repo.resolve(".claude/worktrees/bridge-cse_clean")));
    assertFalse(git(repo, "branch", "--list", "worktree-bridge-cse_clean").contains("clean"));
    assertEquals("a", Files.readString(repo.resolve("a.txt")));
    assertEquals(3, service.list("repo", repo).size());
  }

  @Test
  void keepsUnsavedWorkUnlessDeleteAnyway() throws Exception {
    assertThrows(WorktreeService.Refused.class, () -> service.delete("repo", repo, "bridge-cse_dirty", false));
    assertThrows(WorktreeService.Refused.class, () -> service.delete("repo", repo, "bridge-cse_ahead", false));
    assertTrue(Files.exists(repo.resolve(".claude/worktrees/bridge-cse_dirty/new.txt")));

    service.delete("repo", repo, "bridge-cse_dirty", true);
    service.delete("repo", repo, "bridge-cse_ahead", true);
    assertFalse(Files.exists(repo.resolve(".claude/worktrees/bridge-cse_dirty")));
    assertFalse(git(repo, "branch", "--list").contains("ahead"));
  }

  @Test
  void refusesInUseAndUnknownNames() throws Exception {
    assertThrows(WorktreeService.Refused.class, () -> service.delete("repo", repo, "bridge-cse_online", true));
    assertThrows(WorktreeService.Refused.class, () -> service.delete("repo", repo, "../../elsewhere", true));
    assertThrows(WorktreeService.Refused.class, () -> service.delete("repo", repo, "elsewhere", true));
    assertTrue(Files.exists(repo.resolve(".claude/worktrees/bridge-cse_online")));
    assertTrue(Files.exists(temp.resolve("elsewhere")));
  }

  @Test
  void countsCommitsOnADetachedHeadAndDeletesOnlyTheSessionBranch() throws Exception {
    Path clean = repo.resolve(".claude/worktrees/bridge-cse_clean");
    git(clean, "checkout", "-q", "--detach");
    Files.writeString(clean.resolve("c.txt"), "c");
    git(clean, "add", "c.txt");
    git(clean, "commit", "-q", "-m", "detached work");
    assertTrue(find("bridge-cse_clean").unsavedWork());

    Path online = repo.resolve(".claude/worktrees/bridge-cse_dirty");
    git(online, "stash", "-u", "-q");
    git(online, "switch", "-q", "-c", "feature");
    assertFalse(find("bridge-cse_dirty").unsavedWork());
    service.delete("repo", repo, "bridge-cse_dirty", false);
    String branches = git(repo, "branch", "--list");
    assertTrue(branches.contains("feature"), branches);
    assertFalse(branches.contains("worktree-bridge-cse_dirty"), branches);
  }

  @Test
  void listFailsLoudlyOutsideARepository() {
    assertThrows(java.io.IOException.class,
        () -> service.list("repo", Files.createDirectories(temp.resolve("not-a-repo"))));
  }

  private WorktreeService.Worktree find(String name) throws Exception {
    return service.list("repo", repo).stream().filter(w -> w.name().equals(name)).findFirst().orElseThrow();
  }

  private static String git(Path dir, String... args) throws Exception {
    java.util.List<String> cmd = new java.util.ArrayList<>(java.util.List.of("git", "-C", dir.toString()));
    cmd.addAll(java.util.List.of(args));
    Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
    String out = new String(p.getInputStream().readAllBytes());
    if (!p.waitFor(30, TimeUnit.SECONDS) || p.exitValue() != 0) {
      throw new IllegalStateException(String.join(" ", cmd) + "\n" + out);
    }
    return out;
  }
}
