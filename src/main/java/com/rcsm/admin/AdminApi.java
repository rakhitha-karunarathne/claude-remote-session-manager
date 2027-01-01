package com.rcsm.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Authenticated admin HTTP API routes under {@code /api/}. */
public final class AdminApi {
  private final AdminAuthStore auth;
  private static final String CODES = " codes"; // a limiter key no address can equal
  private final LoginLimiter limiter = new LoginLimiter();
  /** Folder, session and worktree routes; null serves the login routes only. */
  private final Routes folders;

  /** Routes that need a full session with the password and device gates cleared. */
  public interface Routes {
    boolean handle(HttpExchange exchange, String path, String method) throws IOException;
  }

  AdminApi(AdminAuthStore auth, Routes folders) {
    this.auth = auth;
    this.folders = folders;
  }

  boolean handle(HttpExchange exchange) throws IOException {
    String path = exchange.getRequestURI().getPath();
    if (path == null || !path.startsWith("/api/")) {
      return false;
    }
    String method = exchange.getRequestMethod();
    if ("OPTIONS".equalsIgnoreCase(method)) {
      exchange.getResponseHeaders().add("Allow", "GET, POST, PATCH, DELETE, HEAD, OPTIONS");
      HttpIo.writeText(exchange, 204, "text/plain; charset=utf-8", "");
      return true;
    }

    if ("/api/auth/login".equals(path) && "POST".equalsIgnoreCase(method)) {
      login(exchange);
      return true;
    }
    if ("/api/auth/totp/verify".equals(path) && "POST".equalsIgnoreCase(method)) {
      totpVerify(exchange);
      return true;
    }

    Optional<AdminJwt.Claims> claims = requireJwt(exchange);
    if (claims.isEmpty()) {
      unauthorized(exchange);
      return true;
    }
    AdminJwt.Claims c = claims.get();

    if ("/api/auth/session".equals(path) && ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method))) {
      writeSession(exchange, c);
      return true;
    }

    if ("/api/auth/password".equals(path) && "POST".equalsIgnoreCase(method)) {
      if (!c.isFull()) {
        forbidden(exchange, "Full session required.");
        return true;
      }
      if (Access.of(exchange).remote() && auth.totpDeviceCount() == 0) {
        forbidden(exchange, "Change the password on this machine first.");
        return true;
      }
      changePassword(exchange);
      return true;
    }

    if ("/api/auth/totp/enroll/start".equals(path) && "POST".equalsIgnoreCase(method)) {
      if (!c.isFull()) {
        forbidden(exchange, "Full session required.");
        return true;
      }
      if (auth.mustChangePassword()) {
        forbidden(exchange, "Change password before enrolling an authenticator.");
        return true;
      }
      enrollStart(exchange);
      return true;
    }

    if ("/api/auth/totp/enroll/confirm".equals(path) && "POST".equalsIgnoreCase(method)) {
      if (!c.isFull()) {
        forbidden(exchange, "Full session required.");
        return true;
      }
      enrollConfirm(exchange);
      return true;
    }

    // Outside the machine only the enrollment steps work until a device exists (INV-11).
    if (Access.of(exchange).remote() && auth.totpDeviceCount() == 0) {
      forbidden(exchange, "Set up an authenticator on this machine before using the console from outside.");
      return true;
    }

    // Folder and account device APIs require full purpose + password gate cleared (TOTP enroll optional).
    if (!c.isFull() || auth.mustChangePassword()) {
      forbidden(exchange, "Change the default password before continuing.");
      return true;
    }

    if ("/api/auth/totp/devices".equals(path)
        && ("GET".equalsIgnoreCase(method) || "HEAD".equalsIgnoreCase(method))) {
      listDevices(exchange);
      return true;
    }

    if (path.startsWith("/api/auth/totp/devices/") && path.length() > "/api/auth/totp/devices/".length()) {
      String rest = path.substring("/api/auth/totp/devices/".length());
      // DELETE /api/auth/totp/devices/{id} or POST /api/auth/totp/devices/{id}/remove
      String deviceId = null;
      if ("DELETE".equalsIgnoreCase(method) && !rest.contains("/")) {
        deviceId = rest;
      } else if ("POST".equalsIgnoreCase(method) && rest.endsWith("/remove")) {
        deviceId = rest.substring(0, rest.length() - "/remove".length());
        if (deviceId.endsWith("/")) {
          deviceId = deviceId.substring(0, deviceId.length() - 1);
        }
        if (deviceId.isEmpty() || deviceId.contains("/")) {
          deviceId = null;
        }
      }
      if (deviceId != null) {
        removeDevice(exchange, deviceId);
        return true;
      }
    }

    if (folders != null && folders.handle(exchange, path, method)) {
      return true;
    }

    HttpIo.writeJson(exchange, 404, Map.of("error", "Not Found"));
    return true;
  }

  private void login(HttpExchange exchange) throws IOException {
    JsonNode node = readJson(exchange);
    if (node == null) {
      return;
    }
    String username = text(node, "username");
    String password = text(node, "password");
    if (username == null || password == null) {
      HttpIo.writeJson(exchange, 400, Map.of("error", "username and password required"));
      return;
    }
    if (blocked(exchange, false)) {
      return;
    }
    char[] chars = password.toCharArray();
    try {
      if (!auth.verifyPassword(username, chars)) {
        failed(exchange, false);
        HttpIo.writeJson(exchange, 401, Map.of("error", "Invalid username or password."));
        return;
      }
    } finally {
      java.util.Arrays.fill(chars, '\0');
    }

    if (auth.totpDeviceCount() > 0) {
      String mid = auth.jwt().issueMid(auth.username());
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("requiresTotp", true);
      body.put("midToken", mid);
      body.put("expiresIn", AdminJwt.MID_TTL_SECONDS);
      HttpIo.writeJson(exchange, 200, body);
      return;
    }

    writeFullToken(exchange);
  }

  private void totpVerify(HttpExchange exchange) throws IOException {
    JsonNode node = readJson(exchange);
    if (node == null) {
      return;
    }
    String midToken = text(node, "midToken");
    String code = text(node, "code");
    if (midToken == null || code == null) {
      HttpIo.writeJson(exchange, 400, Map.of("error", "midToken and code required"));
      return;
    }
    Optional<AdminJwt.Claims> mid = auth.jwt().verify(midToken);
    if (mid.isEmpty() || !mid.get().isMid()) {
      HttpIo.writeJson(exchange, 401, Map.of("error", "Session expired. Sign in again."));
      return;
    }
    if (blocked(exchange, true)) {
      return;
    }
    if (!auth.verifyAnyTotp(code)) {
      failed(exchange, true);
      HttpIo.writeJson(exchange, 401, Map.of("error", "That code didn’t work. Try again."));
      return;
    }
    writeFullToken(exchange);
  }

  private void changePassword(HttpExchange exchange) throws IOException {
    JsonNode node = readJson(exchange);
    if (node == null) {
      return;
    }
    String next = text(node, "newPassword");
    String confirm = text(node, "confirmPassword");
    if (next == null || confirm == null) {
      HttpIo.writeJson(exchange, 400, Map.of("error", "newPassword and confirmPassword required"));
      return;
    }
    if (!next.equals(confirm)) {
      HttpIo.writeJson(exchange, 400, Map.of("error", "Passwords don’t match."));
      return;
    }

    // Anytime (Account) change requires current password; forced first-login gate does not.
    if (!auth.mustChangePassword()) {
      String current = text(node, "currentPassword");
      if (current == null) {
        HttpIo.writeJson(exchange, 400, Map.of("error", "currentPassword required"));
        return;
      }
      if (blocked(exchange, false)) {
        return;
      }
      char[] currentChars = current.toCharArray();
      try {
        if (!auth.verifyPassword(auth.username(), currentChars)) {
          failed(exchange, false);
          HttpIo.writeJson(exchange, 401, Map.of("error", "Current password is incorrect."));
          return;
        }
      } finally {
        java.util.Arrays.fill(currentChars, '\0');
      }
    }

    char[] chars = next.toCharArray();
    try {
      auth.changePassword(chars);
    } catch (IllegalArgumentException e) {
      HttpIo.writeJson(exchange, 400, Map.of("error", e.getMessage()));
      return;
    } finally {
      java.util.Arrays.fill(chars, '\0');
    }
    writeFullToken(exchange);
  }

  private void enrollStart(HttpExchange exchange) throws IOException {
    JsonNode node = readJson(exchange);
    String label = node == null ? null : text(node, "label");

    // Adding another device (count ≥ 1) requires current password + any enrolled TOTP before QR.
    if (auth.totpDeviceCount() >= 1) {
      String password = node == null ? null : text(node, "password");
      String code = node == null ? null : text(node, "code");
      if (password == null || code == null) {
        HttpIo.writeJson(exchange, 400, Map.of("error", "password and code required to add another device"));
        return;
      }
      if (blocked(exchange, true)) {
        return;
      }
      char[] chars = password.toCharArray();
      try {
        if (!auth.verifyPassword(auth.username(), chars)) {
          failed(exchange, false);
          HttpIo.writeJson(exchange, 401, Map.of("error", "Current password is incorrect."));
          return;
        }
      } finally {
        java.util.Arrays.fill(chars, '\0');
      }
      if (!auth.verifyAnyTotp(code)) {
        failed(exchange, true);
        HttpIo.writeJson(exchange, 401, Map.of("error", "That code didn’t work. Try again."));
        return;
      }
    }

    try {
      AdminAuthStore.PendingEnroll pending = auth.beginEnroll(label);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("label", pending.label());
      body.put("secret", pending.secret());
      body.put("otpauthUrl", auth.otpauthUri(pending));
      HttpIo.writeJson(exchange, 200, body);
    } catch (IllegalStateException e) {
      HttpIo.writeJson(exchange, 400, Map.of("error", e.getMessage()));
    }
  }

  private void enrollConfirm(HttpExchange exchange) throws IOException {
    JsonNode node = readJson(exchange);
    if (node == null) {
      return;
    }
    String code = text(node, "code");
    if (code == null) {
      HttpIo.writeJson(exchange, 400, Map.of("error", "code required"));
      return;
    }
    try {
      AdminAuthStore.TotpDevice device = auth.confirmEnroll(code);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("id", device.id);
      body.put("label", device.label);
      body.put("createdAt", device.createdAt);
      // Re-issue token with gates cleared (or remaining). Never return secret.
      String token = auth.jwt().issueFull(
          auth.username(),
          auth.mustChangePassword(),
          auth.mustEnrollTotp(),
          AdminJwt.DEFAULT_TTL_SECONDS
      );
      body.put("token", token);
      body.put("tokenType", "Bearer");
      body.put("expiresIn", AdminJwt.DEFAULT_TTL_SECONDS);
      body.put("mustChangePassword", auth.mustChangePassword());
      body.put("mustEnrollTotp", auth.mustEnrollTotp());
      HttpIo.writeJson(exchange, 200, body);
    } catch (IllegalArgumentException e) {
      HttpIo.writeJson(exchange, 401, Map.of("error", e.getMessage()));
    } catch (IllegalStateException e) {
      HttpIo.writeJson(exchange, 400, Map.of("error", e.getMessage()));
    }
  }

  private void listDevices(HttpExchange exchange) throws IOException {
    List<Map<String, Object>> devices = new ArrayList<>();
    for (AdminAuthStore.TotpDeviceView view : auth.listDevices()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", view.id());
      row.put("label", view.label());
      row.put("createdAt", view.createdAt());
      devices.add(row);
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("devices", devices);
    body.put("maxDevices", AdminAuthStore.MAX_TOTP_DEVICES);
    HttpIo.writeJson(exchange, 200, body);
  }

  private void removeDevice(HttpExchange exchange, String deviceId) throws IOException {
    JsonNode node = readJson(exchange);
    if (node == null) {
      return;
    }
    String password = text(node, "password");
    String code = text(node, "code");
    if (password == null || code == null) {
      HttpIo.writeJson(exchange, 400, Map.of("error", "password and code required"));
      return;
    }
    if (blocked(exchange, true)) {
      return;
    }
    char[] chars = password.toCharArray();
    try {
      if (!auth.verifyPassword(auth.username(), chars)) {
        failed(exchange, false);
        HttpIo.writeJson(exchange, 401, Map.of("error", "Current password is incorrect."));
        return;
      }
    } finally {
      java.util.Arrays.fill(chars, '\0');
    }
    if (!auth.verifyAnyTotp(code)) {
      failed(exchange, true);
      HttpIo.writeJson(exchange, 401, Map.of("error", "That code didn’t work. Try again."));
      return;
    }
    try {
      auth.removeDevice(deviceId);
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("removed", true);
      body.put("id", deviceId);
      HttpIo.writeJson(exchange, 200, body);
    } catch (IllegalStateException e) {
      HttpIo.writeJson(exchange, 400, Map.of("error", e.getMessage()));
    } catch (IllegalArgumentException e) {
      HttpIo.writeJson(exchange, 404, Map.of("error", e.getMessage()));
    }
  }

  private void writeFullToken(HttpExchange exchange) throws IOException {
    boolean mustChange = auth.mustChangePassword();
    boolean mustEnroll = auth.mustEnrollTotp();
    String token = auth.jwt().issueFull(auth.username(), mustChange, mustEnroll, AdminJwt.DEFAULT_TTL_SECONDS);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("token", token);
    body.put("tokenType", "Bearer");
    body.put("expiresIn", AdminJwt.DEFAULT_TTL_SECONDS);
    body.put("mustChangePassword", mustChange);
    body.put("mustEnrollTotp", mustEnroll);
    body.put("requiresTotp", false);
    HttpIo.writeJson(exchange, 200, body);
  }

  private void writeSession(HttpExchange exchange, AdminJwt.Claims c) throws IOException {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("username", c.subject());
    body.put("purpose", c.purpose());
    body.put("mustChangePassword", c.mustChangePassword() || auth.mustChangePassword());
    body.put("mustEnrollTotp", false);
    body.put("gatesCleared", c.isFull() && !auth.mustChangePassword());
    HttpIo.writeJson(exchange, 200, body);
  }

  private JsonNode readJson(HttpExchange exchange) throws IOException {
    String raw;
    try {
      raw = HttpIo.readBody(exchange, 8_192);
    } catch (IOException e) {
      HttpIo.writeJson(exchange, 400, Map.of("error", "Invalid request"));
      return null;
    }
    if (raw == null || raw.isBlank()) {
      return HttpIo.MAPPER.createObjectNode();
    }
    try {
      return HttpIo.MAPPER.readTree(raw);
    } catch (Exception e) {
      HttpIo.writeJson(exchange, 400, Map.of("error", "Invalid JSON"));
      return null;
    }
  }

  private Optional<AdminJwt.Claims> requireJwt(HttpExchange exchange) {
    return HttpIo.bearerToken(exchange).flatMap(auth.jwt()::verify);
  }

  /** Answers 429 when this address, or for a code check the account's codes, is blocked (INV-13). */
  private boolean blocked(HttpExchange exchange, boolean codeCheck) throws IOException {
    if (limiter.blocked(Access.of(exchange).client()) || codeCheck && limiter.blocked(CODES)) {
      tooMany(exchange);
      return true;
    }
    return false;
  }

  private void failed(HttpExchange exchange, boolean codeCheck) {
    limiter.failed(Access.of(exchange).client());
    if (codeCheck) {
      limiter.failed(CODES); // code guesses spread over many addresses still count
    }
  }

  private static void tooMany(HttpExchange exchange) throws IOException {
    exchange.getResponseHeaders().set("Retry-After", Long.toString(LoginLimiter.WINDOW.toSeconds()));
    HttpIo.writeJson(exchange, 429, Map.of("error", "Too many failed sign-ins. Try again in 15 minutes."));
  }

  private static void unauthorized(HttpExchange exchange) throws IOException {
    HttpIo.writeJson(exchange, 401, Map.of("error", "Unauthorized"));
  }

  private static void forbidden(HttpExchange exchange, String message) throws IOException {
    HttpIo.writeJson(exchange, 403, Map.of("error", message));
  }

  private static String text(JsonNode node, String field) {
    if (node == null) {
      return null;
    }
    JsonNode value = node.get(field);
    if (value == null || value.isNull()) {
      return null;
    }
    String text = value.asText();
    return text == null || text.isBlank() ? null : text;
  }
}
