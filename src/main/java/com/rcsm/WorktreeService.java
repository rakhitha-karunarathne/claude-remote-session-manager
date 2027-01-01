package com.rcsm;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Lists and deletes the worktrees a folder server made for its sessions (AD-7). */
public final class WorktreeService {
  private static final String PREFIX = "bridge-cse_";

  private final RuntimeLayout layout;

  public WorktreeService(RuntimeLayout layout) {
    this.layout = layout;
  }

  public record Worktree(
      String name,
      String path,
      String branch,
      @JsonProperty("session_id") String sessionId,
      boolean locked,
      @JsonProperty("in_use") boolean inUse,
      @JsonProperty("unsaved_work") boolean unsavedWork
  ) {}

  /** Thrown when a delete is refused; nothing was changed. */
  public static final class Refused extends Exception {
    /** True when only unsaved work stopped the delete, so "delete anyway" would go ahead. */
    public final boolean unsavedWork;

    Refused(String message) {
      this(message, false);
    }

    Refused(String message, boolean unsavedWork) {
      super(message);
      this.unsavedWork = unsavedWork;
    }
  }

  public List<Worktree> list(String folderName, Path workFolder) throws IOException {
    SessionRecord sessions = SessionRecord.load(layout.sessionsJson(folderName));
    // Git prints real paths, so compare against the real folder.
    Path root = SessionRecord.worktreePath(workFolder.toRealPath(), "");
    List<Worktree> out = new ArrayList<>();
    String path = null;
    String branch = null;
    boolean locked = false;
    // -1 keeps the trailing blank line that ends the last entry.
    Git listed = git(workFolder, "worktree", "list", "--porcelain");
    if (listed.exit() != 0) {
      throw new IOException("git worktree list failed in " + workFolder + ": " + listed.out().strip());
    }
    for (String line : (listed.out() + "\n").split("\n", -1)) {
      if (line.startsWith("worktree ")) {
        path = line.substring("worktree ".length());
        branch = null;
        locked = false;
      } else if (line.startsWith("branch refs/heads/")) {
        branch = line.substring("branch refs/heads/".length());
      } else if (line.equals("locked") || line.startsWith("locked ")) {
        locked = true;
      } else if (line.isEmpty() && path != null) {
        Path p = Path.of(path).toAbsolutePath().normalize();
        String name = p.getFileName().toString();
        if (p.getParent() != null && p.getParent().equals(root) && name.startsWith(PREFIX)) {
          String sessionId = "session_" + name.substring(PREFIX.length());
          SessionRecord.Session s = sessions.sessions.get(sessionId);
          boolean inUse = s != null && SessionRecord.Session.ONLINE.equals(s.state);
          out.add(new Worktree(name, p.toString(), branch, sessionId, locked, inUse, unsavedWork(p, name)));
        }
        path = null;
      }
    }
    return out;
  }

  /** Deletes one listed worktree and its branch; {@code anyway} also drops unsaved work. */
  public void delete(String folderName, Path workFolder, String name, boolean anyway)
      throws IOException, Refused {
    Worktree w = list(folderName, workFolder).stream()
        .filter(t -> t.name().equals(name))
        .findFirst()
        .orElseThrow(() -> new Refused("no such worktree: " + name));
    if (w.inUse()) {
      throw new Refused("worktree is in use by an online session: " + name);
    }
    if (w.unsavedWork() && !anyway) {
      throw new Refused("worktree has unsaved work; choose delete anyway to drop it: " + name, true);
    }
    git(workFolder, "worktree", "unlock", w.path()); // fails harmlessly when not locked
    Git removed = anyway
        ? git(workFolder, "worktree", "remove", "--force", w.path())
        : git(workFolder, "worktree", "remove", w.path());
    if (removed.exit() != 0) {
      throw new IOException("git worktree remove failed: " + removed.out());
    }
    // Only the branch the CLI made for this session; one the session switched to is kept.
    git(workFolder, "branch", "-D", sessionBranch(name)); // fails harmlessly when it is already gone
  }

  static String sessionBranch(String worktreeName) {
    return "worktree-" + worktreeName;
  }

  /**
   * Uncommitted changes, or commits that only its HEAD (also a detached one) or its session branch
   * holds: delete would drop both the worktree and the session branch.
   */
  private static boolean unsavedWork(Path worktree, String name) throws IOException {
    Git status = git(worktree, "status", "--porcelain");
    if (status.exit() != 0 || !status.out().isBlank()) {
      return true; // a worktree Git cannot read is treated as unsaved
    }
    String branch = sessionBranch(name);
    if (uniqueCommits(worktree, "HEAD", branch)) {
      return true;
    }
    Git exists = git(worktree, "rev-parse", "--verify", "--quiet", "refs/heads/" + branch);
    return exists.exit() == 0 && uniqueCommits(worktree, "refs/heads/" + branch, branch);
  }

  private static boolean uniqueCommits(Path worktree, String rev, String sessionBranch) throws IOException {
    Git unique = git(worktree, "rev-list", "--count", rev, "--not",
        "--exclude=" + sessionBranch, "--branches", "--remotes"); // --branches patterns omit refs/heads/
    return unique.exit() != 0 || !unique.out().strip().equals("0");
  }

  private record Git(int exit, String out) {}

  private static Git git(Path dir, String... args) throws IOException {
    List<String> command = new ArrayList<>(List.of(OsSupport.gitCommand(), "-C", dir.toString()));
    command.addAll(List.of(args));
    // Output goes to a file, so the timeout holds even when git hangs without closing its output.
    Path out = Files.createTempFile("rcsm-git", ".out");
    try {
      ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true)
          .redirectOutput(out.toFile()).redirectInput(ProcessBuilder.Redirect.from(nullFile()));
      Process p = pb.start();
      try {
        if (!p.waitFor(60, TimeUnit.SECONDS)) {
          p.destroyForcibly();
          throw new IOException("git timed out: " + String.join(" ", args));
        }
      } catch (InterruptedException e) {
        p.destroyForcibly();
        Thread.currentThread().interrupt();
        throw new IOException("git interrupted", e);
      }
      return new Git(p.exitValue(), Files.readString(out, StandardCharsets.UTF_8));
    } finally {
      Files.deleteIfExists(out);
    }
  }

  private static java.io.File nullFile() {
    return new java.io.File(OsSupport.isWindows() ? "NUL" : "/dev/null");
  }
}
