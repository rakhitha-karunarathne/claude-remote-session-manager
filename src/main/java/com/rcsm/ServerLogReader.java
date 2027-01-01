package com.rcsm;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The only class that knows the text of {@code claude remote-control}'s output (AD-5). It reads
 * each folder's server.log from where it last stopped and turns known lines into events.
 */
final class ServerLogReader {
  private static final Pattern STAMP = Pattern.compile("^\\[(\\d{4}-\\d\\d-\\d\\dT[^\\]]+Z)]\\s*");
  private static final Pattern SERVING = Pattern.compile("^Serving .* Environment ID: (env_\\w+)");
  private static final Pattern CONNECTED = Pattern.compile("^Connected · https://claude\\.ai/code/(session_\\w+)");
  private static final Pattern DISCONNECTED = Pattern.compile("^Session disconnected · (session_\\w+)");
  private static final Pattern COMPLETED = Pattern.compile("^Session completed .*\\bcse_(\\w+)");
  private static final Pattern REMOVED = Pattern.compile("^removed worktree (.+)$");
  private static final String NOT_TRUSTED = "Workspace not trusted";

  sealed interface Event permits Environment, Connected, Disconnected, Completed, WorktreeRemoved, NotTrusted {}

  record Environment(String environmentId) implements Event {}

  record Connected(String sessionId, Instant at) implements Event {}

  record Disconnected(String sessionId, Instant at) implements Event {}

  record Completed(String sessionId, Instant at) implements Event {}

  record WorktreeRemoved(String path, Instant at) implements Event {}

  record NotTrusted() implements Event {}

  /** Byte offset just after the last complete line read, so a split line or character is read again whole. */
  private final Map<String, Long> positions = new HashMap<>();

  /** Later reads of this folder's log start at {@code position}, e.g. its size before a server starts. */
  void startAt(String name, long position) {
    positions.put(name, position);
  }

  /** Events from complete lines added since the last read; a log shorter than the position was rotated. */
  List<Event> read(String name, Path log) throws IOException {
    if (!Files.exists(log)) {
      return List.of();
    }
    long position = positions.getOrDefault(name, 0L);
    byte[] added;
    try (RandomAccessFile file = new RandomAccessFile(log.toFile(), "r")) {
      if (file.length() < position) {
        position = 0;
      }
      added = new byte[(int) Math.min(file.length() - position, Integer.MAX_VALUE)];
      file.seek(position);
      file.readFully(added);
    }
    int end = added.length - 1;
    while (end >= 0 && added[end] != '\n') {
      end--;
    }
    positions.put(name, position + end + 1);
    List<Event> events = new ArrayList<>();
    if (end >= 0) {
      for (String line : new String(added, 0, end, StandardCharsets.UTF_8).split("\n")) {
        Event event = parse(line.strip(), Instant.now());
        if (event != null) {
          events.add(event);
        }
      }
    }
    return events;
  }

  /** One line to an event, or null for a line this service does not use. */
  static Event parse(String line, Instant now) {
    Instant at = now;
    Matcher stamp = STAMP.matcher(line);
    if (stamp.find()) {
      try {
        at = Instant.parse(stamp.group(1));
      } catch (DateTimeParseException ignored) {
        // keep now
      }
      line = line.substring(stamp.end());
    }
    Matcher m;
    if ((m = SERVING.matcher(line)).find()) {
      return new Environment(m.group(1));
    }
    if ((m = CONNECTED.matcher(line)).find()) {
      return new Connected(m.group(1), at);
    }
    if ((m = DISCONNECTED.matcher(line)).find()) {
      return new Disconnected(m.group(1), at);
    }
    if ((m = COMPLETED.matcher(line)).find()) {
      return new Completed("session_" + m.group(1), at);
    }
    if ((m = REMOVED.matcher(line)).find()) {
      return new WorktreeRemoved(m.group(1).strip(), at);
    }
    if (line.contains(NOT_TRUSTED)) {
      return new NotTrusted();
    }
    return null;
  }
}
