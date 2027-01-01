package com.rcsm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code state/<folder>/sessions.json}: the sessions a folder's server has served (AD-6). IDs and times only (INV-5). */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public final class SessionRecord {
  static final Duration KEEP_COMPLETED = Duration.ofDays(7);

  public String environmentId;
  public String newSessionUrl;
  public Map<String, Session> sessions = new LinkedHashMap<>();

  @JsonIgnoreProperties(ignoreUnknown = true)
  @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
  public static final class Session {
    public static final String ONLINE = "online";
    public static final String OFFLINE = "offline";
    public static final String COMPLETED = "completed";

    public String sessionId;
    public String url;
    public String worktree;
    public Instant firstSeen;
    public Instant lastConnected;
    public Instant lastDisconnected;
    public Instant completedAt;
    public boolean worktreeRemoved;
    public String state;
  }

  static SessionRecord load(Path file) throws IOException {
    return Files.exists(file) ? Json.MAPPER.readValue(file.toFile(), SessionRecord.class) : new SessionRecord();
  }

  void save(Path file) throws IOException {
    StateStore.writeJson(file, this);
  }

  void apply(ServerLogReader.Event event) {
    switch (event) {
      case ServerLogReader.Environment e -> {
        environmentId = e.environmentId();
        newSessionUrl = "https://claude.ai/code?environment=" + e.environmentId();
      }
      case ServerLogReader.Connected c -> {
        Session s = session(c.sessionId(), c.at());
        s.lastConnected = c.at();
        s.state = Session.ONLINE;
      }
      case ServerLogReader.Disconnected d -> {
        Session s = session(d.sessionId(), d.at());
        s.lastDisconnected = d.at();
        if (!Session.COMPLETED.equals(s.state)) {
          s.state = Session.OFFLINE;
        }
      }
      case ServerLogReader.Completed c -> {
        Session s = session(c.sessionId(), c.at());
        s.completedAt = c.at();
        s.state = Session.COMPLETED;
      }
      case ServerLogReader.WorktreeRemoved w -> sessions.values().stream()
          .filter(s -> w.path().endsWith(s.worktree))
          .forEach(s -> s.worktreeRemoved = true);
      case ServerLogReader.NotTrusted n -> { }
    }
  }

  /** The server exited: its sessions can no longer be online. */
  void serverExited(Instant now) {
    for (Session s : sessions.values()) {
      if (Session.ONLINE.equals(s.state)) {
        s.state = Session.OFFLINE;
        s.lastDisconnected = now;
      }
    }
  }

  /** Drops completed sessions whose worktree is gone, 7 days after they completed. */
  void prune(Path workFolder, Instant now) {
    sessions.values().removeIf(s -> Session.COMPLETED.equals(s.state)
        && s.completedAt != null && s.completedAt.plus(KEEP_COMPLETED).isBefore(now)
        && (s.worktreeRemoved || !Files.exists(worktreePath(workFolder, s.worktree))));
  }

  static Path worktreePath(Path workFolder, String worktree) {
    return workFolder.resolve(".claude").resolve("worktrees").resolve(worktree);
  }

  /** {@code session_<id>} works in the worktree {@code bridge-cse_<id>}. */
  static String worktreeName(String sessionId) {
    return "bridge-cse_" + sessionId.substring("session_".length());
  }

  private Session session(String sessionId, Instant at) {
    return sessions.computeIfAbsent(sessionId, id -> {
      Session s = new Session();
      s.sessionId = id;
      s.url = "https://claude.ai/code/" + id;
      s.worktree = worktreeName(id);
      s.firstSeen = at;
      return s;
    });
  }
}
