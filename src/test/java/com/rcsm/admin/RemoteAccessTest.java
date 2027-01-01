package com.rcsm.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** INV-11, INV-12 and INV-13: a request through the tunnel carries Cf-Connecting-IP from a loopback peer. */
class RemoteAccessTest {
  private final HttpClient client = HttpClient.newHttpClient();
  private final ObjectMapper mapper = new ObjectMapper();

  @TempDir Path adminDir;

  @Test
  void plainHttpFromOutsideIsRefused() throws Exception {
    try (AdminHttpServer server = AdminHttpServer.start("127.0.0.1", 0, adminDir, TestRoutes.PING)) {
      HttpResponse<String> res = send(server, "/api/auth/login", LOGIN, null, "203.0.113.5", null);
      assertEquals(403, res.statusCode());
      assertTrue(res.body().contains("HTTPS required"));
    }
  }

  @Test
  void outsideWithoutAuthenticatorGetsOnlyEnrollmentSteps() throws Exception {
    try (AdminHttpServer server = AdminHttpServer.start("127.0.0.1", 0, adminDir, TestRoutes.PING)) {
      HttpResponse<String> login = send(server, "/api/auth/login", LOGIN, null, "203.0.113.5", "https");
      assertEquals(200, login.statusCode());
      String token = mapper.readTree(login.body()).path("token").asText();

      HttpResponse<String> pw = send(server, "/api/auth/password",
          "{\"newPassword\":\"a-new-password-1\"}", token, "203.0.113.5", "https");
      assertEquals(403, pw.statusCode());
      assertTrue(pw.body().contains("on this machine"));

      HttpResponse<String> folders = send(server, "/api/folders", null, token, "203.0.113.5", "https");
      assertEquals(403, folders.statusCode());

      HttpResponse<String> local = send(server, "/api/auth/session", null, token, null, null);
      assertEquals(200, local.statusCode());
    }
  }

  @Test
  void sixthBadLoginIsRateLimited() throws Exception {
    try (AdminHttpServer server = AdminHttpServer.start("127.0.0.1", 0, adminDir, TestRoutes.PING)) {
      String bad = "{\"username\":\"admin\",\"password\":\"wrong\"}";
      for (int i = 0; i < 5; i++) {
        assertEquals(401, send(server, "/api/auth/login", bad, null, "203.0.113.5", "https").statusCode());
      }
      HttpResponse<String> sixth = send(server, "/api/auth/login", LOGIN, null, "203.0.113.5", "https");
      assertEquals(429, sixth.statusCode());
      assertEquals("900", sixth.headers().firstValue("Retry-After").orElse(""));
      // Another address is not blocked.
      assertEquals(200, send(server, "/api/auth/login", LOGIN, null, "198.51.100.7", "https").statusCode());
    }
  }

  @Test
  void badCodesFromManyAddressesStillCount() throws Exception {
    AdminAuthStore store = new AdminAuthStore(adminDir);
    store.changePassword("password123".toCharArray());
    AdminAuthStore.PendingEnroll a = store.beginEnroll("Primary");
    store.confirmEnroll(Totp.generateCode(a.secret(), Instant.now().getEpochSecond() / 30));
    try (AdminHttpServer server = AdminHttpServer.start("127.0.0.1", 0, adminDir, TestRoutes.PING)) {
      String login = "{\"username\":\"admin\",\"password\":\"password123\"}";
      String mid = mapper.readTree(send(server, "/api/auth/login", login, null, "203.0.113.1", "https").body())
          .path("midToken").asText();
      String bad = "{\"midToken\":\"" + mid + "\",\"code\":\"000000\"}";
      for (int i = 0; i < 5; i++) {
        assertEquals(401, send(server, "/api/auth/totp/verify", bad, null, "203.0.113." + (10 + i), "https").statusCode());
      }
      String good = "{\"midToken\":\"" + mid + "\",\"code\":\""
          + Totp.generateCode(a.secret(), Instant.now().getEpochSecond() / 30) + "\"}";
      assertEquals(429, send(server, "/api/auth/totp/verify", good, null, "203.0.113.99", "https").statusCode());
    }
  }

  @Test
  void ipv6ClientsCountByPrefix() {
    assertEquals(LoginLimiter.key("2001:db8:1:2::1"), LoginLimiter.key("2001:db8:1:2:ffff::9"));
    assertFalse(LoginLimiter.key("2001:db8:1:2::1").equals(LoginLimiter.key("2001:db8:1:3::1")));
    assertEquals("203.0.113.5", LoginLimiter.key("203.0.113.5"));
    assertEquals("not:an:addr!", LoginLimiter.key("not:an:addr!"));
  }

  @Test
  void limiterUnblocksAfterWindow() {
    Instant[] now = {Instant.parse("2027-01-01T00:00:00Z")};
    Clock clock = new Clock() {
      public ZoneOffset getZone() { return ZoneOffset.UTC; }
      public Clock withZone(java.time.ZoneId z) { return this; }
      public Instant instant() { return now[0]; }
    };
    LoginLimiter limiter = new LoginLimiter(clock);
    for (int i = 0; i < 4; i++) limiter.failed("a");
    assertFalse(limiter.blocked("a"));
    limiter.failed("a");
    assertTrue(limiter.blocked("a"));
    now[0] = now[0].plus(LoginLimiter.WINDOW).plusSeconds(1);
    assertFalse(limiter.blocked("a"));
  }

  private static final String LOGIN = "{\"username\":\"admin\",\"password\":\"admin\"}";

  private HttpResponse<String> send(AdminHttpServer server, String path, String json, String token,
      String forwardedFor, String proto) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(server.baseUrl().replaceAll("/$", "") + path))
        .timeout(Duration.ofSeconds(2));
    if (json != null) b.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
    if (token != null) b.header("Authorization", "Bearer " + token);
    if (forwardedFor != null) b.header("Cf-Connecting-IP", forwardedFor);
    if (proto != null) b.header("X-Forwarded-Proto", proto);
    return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
  }
}
