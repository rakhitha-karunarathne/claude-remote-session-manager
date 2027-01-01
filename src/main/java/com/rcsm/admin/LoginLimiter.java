package com.rcsm.admin;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

/** 5 failed password or code checks in 15 minutes block an address for 15 minutes (INV-13). */
final class LoginLimiter {
  static final int MAX_FAILURES = 5;
  static final Duration WINDOW = Duration.ofMinutes(15);

  private final Clock clock;
  private final Map<String, Deque<Instant>> failures = new HashMap<>();
  private final Map<String, Instant> blockedUntil = new HashMap<>();

  LoginLimiter() {
    this(Clock.systemUTC());
  }

  LoginLimiter(Clock clock) {
    this.clock = clock;
  }

  synchronized boolean blocked(String client) {
    Instant until = blockedUntil.get(key(client));
    if (until != null && clock.instant().isBefore(until)) {
      return true;
    }
    blockedUntil.remove(key(client));
    return false;
  }

  /** An IPv6 client counts by its /64, since one user holds the whole prefix. */
  static String key(String client) {
    if (client.indexOf(':') < 0 || !client.matches("[0-9a-fA-F:.]+")) { // literal only: never a DNS lookup
      return client;
    }
    try {
      byte[] b = InetAddress.getByName(client).getAddress();
      return b.length == 16 ? HexFormat.of().formatHex(b, 0, 8) + "::/64" : client;
    } catch (UnknownHostException e) {
      return client;
    }
  }

  synchronized void failed(String client) {
    Instant now = clock.instant();
    Instant cutoff = now.minus(WINDOW);
    failures.values().forEach(d -> { while (!d.isEmpty() && d.peekFirst().isBefore(cutoff)) d.removeFirst(); });
    failures.values().removeIf(Deque::isEmpty);
    blockedUntil.values().removeIf(until -> !now.isBefore(until));
    String key = key(client);
    Deque<Instant> recent = failures.computeIfAbsent(key, c -> new ArrayDeque<>());
    recent.addLast(now);
    if (recent.size() >= MAX_FAILURES) {
      blockedUntil.put(key, now.plus(WINDOW));
      failures.remove(key);
    }
  }
}
