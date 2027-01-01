package com.rcsm;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/** The only class, with ServerLogReader later, that knows the {@code claude remote-control} flags. */
public class ProcessController {
  private static final Logger LOG = Logger.getLogger(ProcessController.class.getName());

  /** Remote Control refuses these logins, and they must not reach sessions (INV-4). */
  static final List<String> STRIPPED_ENV =
      List.of("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN", "CLAUDE_CODE_OAUTH_TOKEN");

  private final String claudeCommand;
  private final RuntimeLayout layout;
  private final LogRotator logRotator;

  public ProcessController(String claudeCommand, RuntimeLayout layout) {
    this.claudeCommand = claudeCommand;
    this.layout = layout;
    this.logRotator = new LogRotator(layout.stateDir());
  }

  public LogRotator logRotator() {
    return logRotator;
  }

  public StartedProcess start(String name, FolderConfig folder, Settings settings) throws IOException {
    Path serverLog = layout.serverLog(name);
    Files.createDirectories(serverLog.getParent());
    logRotator.rotateIfNeeded(serverLog);

    List<String> command = command(name, folder, settings);
    ProcessBuilder pb = new ProcessBuilder(command);
    pb.directory(Path.of(folder.path()).toFile());
    pb.redirectErrorStream(true);
    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(serverLog.toFile()));
    prepareEnvironment(pb.environment());

    if (settings.agentAccount() != null) {
      LOG.info(() -> "Starting folder server " + name + " as OS user " + settings.agentAccount());
    }
    Process process = pb.start();
    process.getOutputStream().close(); // empty standard input (AD-3)
    return new StartedProcess(process.pid(), String.join(" ", command), startInstant(process.pid()));
  }

  /** The full command, with the agent-account prefix when one is set. */
  List<String> command(String name, FolderConfig folder, Settings settings) {
    return OsSupport.wrapAsAgentAccount(buildCommand(name, folder, settings), settings.agentAccount());
  }

  /** When the process started, so a reused PID is not taken for our server; null if unknown. */
  public Instant startInstant(long pid) {
    return ProcessHandle.of(pid).flatMap(h -> h.info().startInstant()).orElse(null);
  }

  static void prepareEnvironment(Map<String, String> env) {
    STRIPPED_ENV.forEach(env::remove);
    OsSupport.ensureGitOnPath(env);
  }

  public boolean isAlive(long pid) {
    return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
  }

  /** Kills the process tree: the CLI has no clean stop without a terminal (AD-4). */
  public void stop(long pid) throws IOException, InterruptedException {
    if (!isAlive(pid)) {
      return;
    }
    if (OsSupport.isWindows()) {
      new ProcessBuilder("taskkill", "/PID", Long.toString(pid), "/T", "/F")
          .redirectErrorStream(true)
          .start()
          .waitFor(15, TimeUnit.SECONDS);
    } else {
      ProcessHandle.of(pid).ifPresent(handle -> {
        handle.descendants().forEach(ProcessHandle::destroy);
        handle.destroy();
      });
      Thread.sleep(500);
      if (isAlive(pid)) {
        ProcessHandle.of(pid).ifPresent(handle -> {
          handle.descendants().forEach(ProcessHandle::destroyForcibly);
          handle.destroyForcibly();
        });
      }
    }
    logRotator.maintain();
  }

  /** AD-3's fixed command line; no {@code --name}, which worktree mode ignores. */
  List<String> buildCommand(String name, FolderConfig folder, Settings settings) {
    List<String> command = new ArrayList<>();
    if (OsSupport.isWindows() && !claudeCommand.toLowerCase(Locale.ROOT).endsWith(".exe")) {
      command.add("cmd.exe");
      command.add("/c");
    }
    command.add(claudeCommand);
    command.add("remote-control");
    command.add("--spawn");
    command.add(folder.worktree() ? "worktree" : "same-dir");
    command.add("--capacity");
    command.add(Integer.toString(folder.capacity() != null ? folder.capacity() : settings.defaultCapacity()));
    command.add("--permission-mode");
    command.add(folder.permissionMode() != null ? folder.permissionMode() : settings.defaultPermissionMode());
    command.add("--settings");
    command.add(layout.sessionSettings().toString());
    command.add("--remote-control-session-name-prefix");
    command.add(settings.sessionNamePrefix() + "-" + name);
    return command;
  }

  public record StartedProcess(long pid, String commandLine, Instant processStart) {}
}
