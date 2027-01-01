package com.rcsm;

import com.rcsm.admin.AdminApi;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The console's folder routes: read-only listing plus Start, Stop and Restart (E02-REQ-07, 08, 10). */
final class FolderRoutes implements AdminApi.Routes {
  private static final Pattern ACTION = Pattern.compile("/api/folders/([^/]+)/(start|stop|restart)");
  private static final Pattern WORKTREES = Pattern.compile("/api/folders/([^/]+)/worktrees");
  private static final Pattern DELETE = Pattern.compile("/api/folders/([^/]+)/worktrees/([^/]+)/delete");

  private final RuntimeLayout layout;
  private final ConfigLoader configs;
  private final StateStore state;
  private final FolderOrchestrator orchestrator;
  private final WorktreeService worktrees;

  FolderRoutes(RuntimeLayout layout, ConfigLoader configs, StateStore state, FolderOrchestrator orchestrator) {
    this.worktrees = new WorktreeService(layout);
    this.layout = layout;
    this.configs = configs;
    this.state = state;
    this.orchestrator = orchestrator;
  }

  /** A reply to a folder request: an HTTP status and a JSON body. */
  record Reply(int status, Object body) {}

  /** Reads at most 4096 bytes of a request body; null when it is longer. */
  static byte[] readBody(HttpExchange exchange) throws IOException {
    byte[] raw = exchange.getRequestBody().readNBytes(4097);
    return raw.length > 4096 ? null : raw;
  }

  @Override
  public boolean handle(HttpExchange exchange, String path, String method) throws IOException {
    Reply reply = route(method, path, readBody(exchange));
    if (reply == null) {
      return false;
    }
    write(exchange, reply);
    return true;
  }

  /** The folder routes without HTTP, so the keeper can serve them over its socket too; null when no route matches. */
  Reply route(String method, String path, byte[] raw) throws IOException {
    if ("/api/folders".equals(path) && "GET".equalsIgnoreCase(method)) {
      return new Reply(200, Map.of("folders", list()));
    }
    Matcher w = WORKTREES.matcher(path);
    Matcher d = DELETE.matcher(path);
    if (w.matches() && "GET".equalsIgnoreCase(method)) {
      return worktreeCall(w.group(1), null, false);
    }
    if (d.matches() && "POST".equalsIgnoreCase(method)) {
      JsonNode body;
      try {
        body = raw == null || raw.length == 0 ? null : Json.MAPPER.readTree(raw);
      } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
        body = null;
      }
      if (raw == null || (raw.length > 0 && body == null)) {
        return new Reply(400, Map.of("error", "Invalid JSON body."));
      }
      return worktreeCall(d.group(1), d.group(2), body != null && body.path("anyway").asBoolean(false));
    }
    Matcher m = ACTION.matcher(path);
    if (!m.matches() || !"POST".equalsIgnoreCase(method)) {
      return null;
    }
    try {
      switch (m.group(2)) {
        case "start" -> orchestrator.start(m.group(1));
        case "stop" -> orchestrator.stop(m.group(1));
        default -> orchestrator.restart(m.group(1));
      }
    } catch (NoSuchElementException e) {
      return new Reply(404, Map.of("error", e.getMessage()));
    } catch (IllegalStateException e) {
      return new Reply(409, Map.of("error", e.getMessage()));
    } catch (IllegalArgumentException e) {
      return new Reply(400, Map.of("error", e.getMessage()));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException(e);
    }
    return new Reply(200, Map.of("ok", true));
  }

  /** Lists a folder's leftover worktrees, or deletes one when {@code worktree} is given (E02-REQ-09). */
  private Reply worktreeCall(String folder, String worktree, boolean anyway) throws IOException {
    Path workFolder;
    try {
      workFolder = Path.of(orchestrator.folder(folder).config().path());
    } catch (NoSuchElementException | IllegalArgumentException e) {
      return new Reply(404, Map.of("error", e.getMessage()));
    }
    try {
      if (worktree == null) {
        return new Reply(200, Map.of("worktrees", worktrees.list(folder, workFolder)));
      }
      // shortcut: the in-use check reads sessions.json without the orchestrator lock; a session reconnecting that instant is not seen, but git still refuses a dirty worktree unless anyway.
      worktrees.delete(folder, workFolder, worktree, anyway);
      return new Reply(200, Map.of("ok", true));
    } catch (WorktreeService.Refused e) {
      return new Reply(409, Map.of("error", e.getMessage(), "unsaved_work", e.unsavedWork));
    } catch (IOException e) {
      return new Reply(500, Map.of("error", e.getMessage()));
    }
  }

  List<Map<String, Object>> list() throws IOException {
    List<Map<String, Object>> out = new ArrayList<>();
    for (ConfigLoader.LoadedConfig loaded : configs.loadAll().values()) {
      FolderConfig config = loaded.config();
      Map<String, Object> f = new LinkedHashMap<>();
      f.put("name", loaded.name());
      f.put("path", config.path());
      f.put("enabled", config.enabled());
      f.put("worktree", config.worktree());
      f.put("permission_mode", config.permissionMode());
      f.put("capacity", config.capacity());
      FolderRuntime runtime = state.load(loaded.name()).orElse(null);
      f.put("status", runtime == null ? (config.enabled() ? null : "disabled") : runtime.status());
      f.put("reason", runtime == null ? null : runtime.reason());
      f.put("started_at", runtime == null ? null : runtime.startedAt());
      SessionRecord sessions = SessionRecord.load(layout.sessionsJson(loaded.name()));
      f.put("environment_id", sessions.environmentId);
      f.put("new_session_url", sessions.newSessionUrl);
      f.put("sessions", sessions.sessions.values().stream()
          .sorted(Comparator.comparing((SessionRecord.Session s) -> s.firstSeen,
              Comparator.nullsLast(Comparator.reverseOrder())))
          .toList());
      out.add(f);
    }
    return out;
  }

  static void write(HttpExchange exchange, Reply reply) throws IOException {
    int status = reply.status();
    byte[] bytes = reply.body() instanceof byte[] raw ? raw : Json.MAPPER.writeValueAsBytes(reply.body());
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }
}
