package com.rcsm;

import com.rcsm.admin.AdminApi;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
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

  private final RuntimeLayout layout;
  private final ConfigLoader configs;
  private final StateStore state;
  private final FolderOrchestrator orchestrator;

  FolderRoutes(RuntimeLayout layout, ConfigLoader configs, StateStore state, FolderOrchestrator orchestrator) {
    this.layout = layout;
    this.configs = configs;
    this.state = state;
    this.orchestrator = orchestrator;
  }

  @Override
  public boolean handle(HttpExchange exchange, String path, String method) throws IOException {
    if ("/api/folders".equals(path) && "GET".equalsIgnoreCase(method)) {
      write(exchange, 200, Map.of("folders", list()));
      return true;
    }
    Matcher m = ACTION.matcher(path);
    if (!m.matches() || !"POST".equalsIgnoreCase(method)) {
      return false;
    }
    try {
      switch (m.group(2)) {
        case "start" -> orchestrator.start(m.group(1));
        case "stop" -> orchestrator.stop(m.group(1));
        default -> orchestrator.restart(m.group(1));
      }
    } catch (NoSuchElementException e) {
      write(exchange, 404, Map.of("error", e.getMessage()));
      return true;
    } catch (IllegalStateException e) {
      write(exchange, 409, Map.of("error", e.getMessage()));
      return true;
    } catch (IllegalArgumentException e) {
      write(exchange, 400, Map.of("error", e.getMessage()));
      return true;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException(e);
    }
    write(exchange, 200, Map.of("ok", true));
    return true;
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

  private static void write(HttpExchange exchange, int status, Object body) throws IOException {
    byte[] bytes = Json.MAPPER.writeValueAsBytes(body);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }
}
