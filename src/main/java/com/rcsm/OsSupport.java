package com.rcsm;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** OS detection and PATH helpers shared by process launch code. */
final class OsSupport {

  private OsSupport() {}

  static boolean isWindows() {
    return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
  }

  static boolean isLinux() {
    return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
  }

  /** Env key used for PATH on this OS (`Path` on Windows when already present, else `PATH`). */
  static String pathEnvKey(Map<String, String> env) {
    if (env.containsKey("Path")) {
      return "Path";
    }
    return "PATH";
  }

  /**
   * Ensure {@code git} is findable for folder servers. Windows LocalSystem often lacks Git;
   * Linux containers may only need common bin dirs when PATH is empty or stripped.
   */
  static void ensureGitOnPath(Map<String, String> env) {
    String key = pathEnvKey(env);
    String path = env.getOrDefault(key, "");
    String lower = path.toLowerCase(Locale.ROOT);

    if (isWindows()) {
      if (lower.contains("\\git\\cmd") || lower.contains("/git/cmd")) {
        return;
      }
      Path gitCmd = Path.of("C:\\Program Files\\Git\\cmd");
      if (Files.isDirectory(gitCmd)) {
        env.put(key, gitCmd + File.pathSeparator + path);
      }
      return;
    }

    // Unix: never inject Windows paths. Prepend common dirs only if git is not already on PATH.
    if (gitAlreadyOnPath(path)) {
      return;
    }
    StringBuilder prepend = new StringBuilder();
    for (String dir : new String[] {"/usr/bin", "/usr/local/bin"}) {
      if (Files.isExecutable(Path.of(dir, "git"))) {
        if (prepend.length() > 0) {
          prepend.append(File.pathSeparator);
        }
        prepend.append(dir);
      }
    }
    if (prepend.length() > 0) {
      env.put(key, path.isBlank() ? prepend.toString() : prepend + File.pathSeparator + path);
    }
  }

  /**
   * The git program for this service's own git calls. The JDK looks a program up on the service's
   * PATH, which on Windows LocalSystem often lacks Git, so fall back to Git for Windows' usual place.
   */
  static String gitCommand() {
    if (isWindows()) {
      String path = System.getenv().getOrDefault("Path", System.getenv().getOrDefault("PATH", ""));
      for (String dir : path.split(File.pathSeparator)) {
        if (!dir.isBlank() && Files.isRegularFile(Path.of(dir.trim(), "git.exe"))) {
          return "git";
        }
      }
      Path fallback = Path.of("C:\\Program Files\\Git\\cmd\\git.exe");
      return Files.isRegularFile(fallback) ? fallback.toString() : "git";
    }
    return "git";
  }

  private static boolean gitAlreadyOnPath(String path) {
    if (path == null || path.isBlank()) {
      return false;
    }
    for (String dir : path.split(File.pathSeparator)) {
      if (dir.isBlank()) {
        continue;
      }
      if (Files.isExecutable(Path.of(dir, "git"))) {
        return true;
      }
    }
    return false;
  }

  /**
   * When {@code agentAccount} is set, wrap the command so it runs as that OS user (AD-11).
   * Linux: {@code runuser -u <user> -- …}, which sets HOME to the account's own home, so the
   * server uses that account's claude.ai login. Windows: not supported until E03 (throws).
   */
  static List<String> wrapAsAgentAccount(List<String> command, String agentAccount) {
    if (agentAccount == null || agentAccount.isBlank()) {
      return command;
    }
    String user = requireDistinctAccount(agentAccount);
    if (isWindows()) {
      throw new IllegalStateException(
          "agent_account is not supported on Windows yet (E03); remove it from settings.json.");
    }
    String runuser = resolveRunuser();
    if (runuser == null) {
      throw new IllegalStateException(
          "agent_account is set (user=" + user + ") but runuser was not found; install util-linux.");
    }
    List<String> wrapped = new ArrayList<>(command.size() + 4);
    wrapped.add(runuser);
    wrapped.add("-u");
    wrapped.add(user);
    wrapped.add("--");
    wrapped.addAll(command);
    return List.copyOf(wrapped);
  }

  /** Reject blank or same-as-helper users so isolation cannot silently no-op. */
  static String requireDistinctAccount(String account) {
    String user = account.trim();
    if (user.isEmpty()) {
      throw new IllegalStateException("agent_account must be non-blank when isolation is enabled.");
    }
    String current = System.getProperty("user.name", "");
    if (!current.isBlank() && current.equalsIgnoreCase(user)) {
      throw new IllegalStateException(
          "agent_account (" + user
              + ") matches the service's own user; choose a distinct account (e.g. rcsm-agent).");
    }
    return user;
  }

  static String resolveRunuser() {
    String path = System.getenv().getOrDefault("PATH", "");
    for (String dir : path.split(File.pathSeparator)) {
      if (dir.isBlank()) {
        continue;
      }
      Path candidate = Path.of(dir, "runuser");
      if (Files.isExecutable(candidate)) {
        return candidate.toString();
      }
    }
    for (String absolute : new String[] {"/usr/sbin/runuser", "/sbin/runuser", "/usr/bin/runuser"}) {
      if (Files.isExecutable(Path.of(absolute))) {
        return absolute;
      }
    }
    return null;
  }

  static boolean runuserAvailable() {
    return resolveRunuser() != null;
  }
}
