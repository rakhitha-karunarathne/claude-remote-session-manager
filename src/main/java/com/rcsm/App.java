package com.rcsm;

import com.rcsm.admin.AdminHttpServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.ConsoleHandler;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

public final class App {
  private static final Logger LOG = Logger.getLogger(App.class.getName());

  public static void main(String[] args) throws Exception {
    configureLogging();
    Args parsed = Args.parse(args);
    if (parsed.help()) {
      printUsage();
      return;
    }

    RuntimeLayout layout = new RuntimeLayout(parsed.runtimeDir());
    Path socket = parsed.keeperSocket() != null ? parsed.keeperSocket() : layout.stateDir().resolve("keeper.sock");
    LOG.info(() -> "runtimeDir=" + layout.root() + " role=" + parsed.role());
    if ("console".equals(parsed.role())) { // the console's half of AD-11: login and screens, folders through the keeper
      try (AdminHttpServer console = AdminHttpServer.start(parsed.consoleBind(), parsed.consolePort(),
          layout.root().resolve("admin"), KeeperSocket.client(socket))) {
        new java.util.concurrent.CountDownLatch(1).await(); // until the service manager stops the process
      }
      return;
    }
    Files.createDirectories(layout.foldersDir());
    LOG.info(() -> "claudeCommand=" + parsed.claudeCommand());

    ProcessController processes = new ProcessController(parsed.claudeCommand(), layout);
    ConfigLoader configs = new ConfigLoader(layout.foldersDir());
    StateStore state = new StateStore(layout);
    FolderOrchestrator orchestrator = new FolderOrchestrator(layout, configs, state, processes);
    AtomicBoolean stopped = new AtomicBoolean(false);
    Runtime.getRuntime().addShutdownHook(new Thread(() -> stopOnce(orchestrator, stopped, "shutdown hook")));

    orchestrator.bootstrap();
    FolderRoutes routes = new FolderRoutes(layout, configs, state, orchestrator);
    boolean keeper = "keeper".equals(parsed.role());
    try (java.nio.channels.ServerSocketChannel keeperSocket = keeper ? KeeperSocket.serve(socket, routes) : null;
        AdminHttpServer console = keeper || parsed.consolePort() < 0 ? null
            : AdminHttpServer.start(parsed.consoleBind(), parsed.consolePort(), layout.root().resolve("admin"), routes);
        ConfigWatcher watcher = new ConfigWatcher(layout.foldersDir(), orchestrator, processes.logRotator())) {
      if (parsed.interactive()) {
        runInteractive(watcher, orchestrator, stopped, parsed.healthCheckSeconds());
      } else {
        LOG.info("Watching for work-folder changes");
        watcher.run(parsed.healthCheckSeconds());
      }
    }
  }

  private static void runInteractive(
      ConfigWatcher watcher, FolderOrchestrator orchestrator, AtomicBoolean stopped, long healthCheckSeconds
  ) throws Exception {
    Thread watchThread = new Thread(() -> {
      try {
        LOG.info("Watching for work-folder changes");
        watcher.run(healthCheckSeconds);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } catch (Exception e) {
        LOG.log(Level.SEVERE, "Config watcher failed", e);
      }
    }, "config-watcher");
    watchThread.setDaemon(true);
    watchThread.start();

    System.out.println("Interactive mode. Type 'exit' and press Enter to stop all folder servers and quit.");
    BufferedReader in = new BufferedReader(new InputStreamReader(System.in, Charset.defaultCharset()));
    String line;
    while ((line = in.readLine()) != null) {
      if (line.trim().equalsIgnoreCase("exit")) {
        break;
      }
      if (!line.isBlank()) {
        System.out.println("Unknown command. Type 'exit' to quit.");
      }
    }
    stopOnce(orchestrator, stopped, "exit command");
    watchThread.interrupt();
    watchThread.join(5_000);
  }

  private static void stopOnce(FolderOrchestrator orchestrator, AtomicBoolean stopped, String reason) {
    if (!stopped.compareAndSet(false, true)) {
      return;
    }
    try {
      LOG.info(() -> "Stopping all folder servers (" + reason + ")");
      orchestrator.stopAll();
    } catch (Exception e) {
      LOG.log(Level.SEVERE, "Failed stopping folder servers (" + reason + ")", e);
    }
  }

  private static void configureLogging() {
    Logger root = Logger.getLogger("");
    root.setLevel(Level.INFO);
    if (root.getHandlers().length == 0) {
      ConsoleHandler handler = new ConsoleHandler();
      handler.setFormatter(new SimpleFormatter());
      root.addHandler(handler);
    }
  }

  private static void printUsage() {
    System.out.println("""
        remote-session-manager — keep one `claude remote-control` server per work folder

        Usage:
          java -jar remote-session-manager.jar --runtime-dir <dir> [options]

        Options:
          --runtime-dir <dir>      Runtime folder (config/, agent/, state/ inside; required)
          --claude-command <cmd>   Claude Code CLI (default: claude)
          --health-check-seconds   Log maintenance interval (default: 10)
          --role <role>            all (default): one process; keeper: folder servers, run as rcsm-agent;
                                   console: login and screens, reaching the keeper over its socket
          --keeper-socket <path>   Socket between console and keeper (default: <runtime>/state/keeper.sock)
          --console-bind <host>    Console address (default: 127.0.0.1)
          --console-port <port>    Console port (default: 7400)
          --no-console             Do not serve the web console
          --interactive            Read stdin; type 'exit' to stop all folder servers and quit
          --help                   Show this help

        Work folder, <runtime>/config/folders/<name>.json (name: a-z, 0-9 and '-'):
          { "path": "C:\\\\repos\\\\myrepo", "enabled": true,
            "worktree": true, "permission_mode": "default", "capacity": 32 }

        Global settings, <runtime>/config/settings.json (all optional):
          { "session_name_prefix": "rcsm", "default_permission_mode": "default",
            "default_capacity": 32 }

        A folder server starts only when <runtime>/agent/session-settings.json exists.
        """);
  }

  record Args(Path runtimeDir, String claudeCommand, long healthCheckSeconds, boolean interactive, boolean help,
      String consoleBind, int consolePort, String role, Path keeperSocket) {
    static Args parse(String[] args) {
      Path runtimeDir = null;
      String claudeCommand = "claude";
      long healthCheckSeconds = 10;
      boolean interactive = false;
      boolean help = false;
      String consoleBind = "127.0.0.1";
      int consolePort = 7400;
      String role = "all";
      Path keeperSocket = null;
      for (int i = 0; i < args.length; i++) {
        switch (args[i]) {
          case "--help", "-h" -> help = true;
          case "--interactive" -> interactive = true;
          case "--console-bind" -> consoleBind = requireValue(args, ++i, "--console-bind");
          case "--console-port" -> consolePort = Integer.parseInt(requireValue(args, ++i, "--console-port"));
          case "--no-console" -> consolePort = -1;
          case "--role" -> role = requireValue(args, ++i, "--role");
          case "--keeper-socket" -> keeperSocket = Path.of(requireValue(args, ++i, "--keeper-socket"));
          case "--runtime-dir" -> runtimeDir = Path.of(requireValue(args, ++i, "--runtime-dir"));
          case "--claude-command" -> claudeCommand = requireValue(args, ++i, "--claude-command");
          case "--health-check-seconds" ->
              healthCheckSeconds = Long.parseLong(requireValue(args, ++i, "--health-check-seconds"));
          default -> throw new IllegalArgumentException("Unknown argument: " + args[i]);
        }
      }
      if (!help && runtimeDir == null) {
        throw new IllegalArgumentException("--runtime-dir is required");
      }
      if (!java.util.Set.of("all", "keeper", "console").contains(role)) {
        throw new IllegalArgumentException("--role must be all, keeper or console: " + role);
      }
      if ("console".equals(role) && (interactive || consolePort < 0)) {
        throw new IllegalArgumentException("--interactive and --no-console do not apply to --role console");
      }
      return new Args(runtimeDir, claudeCommand, healthCheckSeconds, interactive, help, consoleBind, consolePort,
          role, keeperSocket);
    }

    private static String requireValue(String[] args, int index, String flag) {
      if (index >= args.length) {
        throw new IllegalArgumentException(flag + " requires a value");
      }
      return args[index];
    }
  }
}
