package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ServerLogReaderTest {
  @TempDir Path temp;

  @Test
  void replaysTheHandsOnStepSixLogIntoSessions() throws Exception {
    Path log = Path.of("src/test/resources/cli-logs/step6-worktree.log");
    ServerLogReader reader = new ServerLogReader();
    SessionRecord record = new SessionRecord();
    reader.read("repo", log).forEach(record::apply);

    assertEquals("env_01EQTq4tWbSjQnHQDNCmjoK6", record.environmentId);
    assertEquals("https://claude.ai/code?environment=env_01EQTq4tWbSjQnHQDNCmjoK6", record.newSessionUrl);
    assertEquals(4, record.sessions.size());
    SessionRecord.Session done = record.sessions.get("session_01WvPCLGQrqvpBExvetcrdup");
    assertEquals("completed", done.state);
    assertEquals(Instant.parse("2026-12-31T11:53:41.975Z"), done.lastConnected);
    assertEquals(Instant.parse("2026-12-31T11:55:15.402Z"), done.completedAt);
    assertTrue(done.worktreeRemoved);
    assertEquals("completed", record.sessions.get("session_01WvPCLKGsE8knePv8FrDc5Q").state);
    assertFalse(record.sessions.get("session_01WvPCLKGsE8knePv8FrDc5Q").worktreeRemoved);
    SessionRecord.Session live = record.sessions.get("session_01WvPCLJuJvgrzimxTWsQeLS");
    assertEquals("online", live.state);
    assertEquals("bridge-cse_01WvPCLJuJvgrzimxTWsQeLS", live.worktree);
    assertEquals("https://claude.ai/code/session_01WvPCLJuJvgrzimxTWsQeLS", live.url);
  }

  @Test
  void parsesLinesWithoutStampsAndTheTrustError() {
    Instant now = Instant.parse("2027-01-01T00:00:00Z");
    var connected = (ServerLogReader.Connected) ServerLogReader.parse(
        "Connected · https://claude.ai/code/session_01Abc?from=cli", now);
    assertEquals("session_01Abc", connected.sessionId());
    assertEquals(now, connected.at());
    assertInstanceOf(ServerLogReader.NotTrusted.class, ServerLogReader.parse(
        "Error: Workspace not trusted. Please run `claude` in C:\\x first", now));
    assertNull(ServerLogReader.parse("Connected · https://evil.example/code/session_1", now));
    assertNull(ServerLogReader.parse("something else", now));
  }

  @Test
  void readsOnlyNewCompleteLinesAndRestartsAfterRotation() throws Exception {
    Path log = temp.resolve("server.log");
    Files.writeString(log, "Session disconnected · session_old\n");
    ServerLogReader reader = new ServerLogReader();
    reader.startAt("a", Files.size(log));
    Files.writeString(log, "Connected · https://claude.ai/code/session_1\nConnected · https://claude.ai/co",
        StandardOpenOption.APPEND);
    assertEquals(List.of("session_1"), ids(reader.read("a", log)));
    Files.writeString(log, "de/session_2\n", StandardOpenOption.APPEND);
    assertEquals(List.of("session_2"), ids(reader.read("a", log)));
    assertTrue(reader.read("a", log).isEmpty());

    byte[] line = "Connected · https://claude.ai/code/session_x\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    int split = "Connected ".length() + 1; // inside the two bytes of '·'
    Files.write(log, java.util.Arrays.copyOf(line, split), StandardOpenOption.APPEND);
    assertTrue(reader.read("a", log).isEmpty());
    Files.write(log, java.util.Arrays.copyOfRange(line, split, line.length), StandardOpenOption.APPEND);
    assertEquals(List.of("session_x"), ids(reader.read("a", log)));

    Files.writeString(log, "Connected · https://claude.ai/code/session_3\n"); // rotated: shorter file
    assertEquals(List.of("session_3"), ids(reader.read("a", log)));
  }

  @Test
  void prunesCompletedSessionsAfterSevenDaysOnceTheWorktreeIsGone() throws Exception {
    Path work = Files.createDirectories(temp.resolve("work"));
    Instant t = Instant.parse("2027-01-01T00:00:00Z");
    SessionRecord record = new SessionRecord();
    record.apply(new ServerLogReader.Connected("session_gone", t));
    record.apply(new ServerLogReader.Completed("session_gone", t));
    record.apply(new ServerLogReader.Connected("session_kept", t));
    record.apply(new ServerLogReader.Completed("session_kept", t));
    Files.createDirectories(SessionRecord.worktreePath(work, "bridge-cse_kept"));
    record.apply(new ServerLogReader.Connected("session_live", t));

    record.prune(work, t.plus(java.time.Duration.ofDays(6)));
    assertEquals(3, record.sessions.size());
    record.prune(work, t.plus(java.time.Duration.ofDays(8)));
    assertEquals(java.util.Set.of("session_kept", "session_live"), record.sessions.keySet());
  }

  private static List<String> ids(List<ServerLogReader.Event> events) {
    return events.stream().map(e -> ((ServerLogReader.Connected) e).sessionId()).toList();
  }
}
