package com.rcsm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rcsm.admin.AdminApi;
import com.sun.net.httpserver.HttpExchange;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The local socket between the console and the keeper (AD-11). One request per connection:
 * the console sends one JSON line {method, path, body (base64)}, the keeper answers one JSON
 * line {status, body} and closes. Who may connect is set by the socket file's permissions (E03).
 */
final class KeeperSocket {
  private static final Logger LOG = Logger.getLogger(KeeperSocket.class.getName());
  static final int MAX_REQUEST = 16 * 1024;
  static final int MAX_REPLY = 16 * 1024 * 1024;
  static long TIMEOUT_SECONDS = 60; // worktree git calls have their own 60 s limit, so this outlasts one
  private static final java.util.concurrent.ScheduledExecutorService TIMEOUTS =
      java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "keeper-socket-timeout");
        t.setDaemon(true);
        return t;
      });
  private static final ObjectMapper LINE = Json.MAPPER.copy().disable(SerializationFeature.INDENT_OUTPUT);

  private KeeperSocket() {}

  /** Keeper side: serves {@code routes} on {@code socket} until the channel is closed. */
  static ServerSocketChannel serve(Path socket, FolderRoutes routes) throws IOException {
    Files.createDirectories(socket.toAbsolutePath().getParent());
    Files.deleteIfExists(socket); // a file left by a keeper that did not exit cleanly
    ServerSocketChannel server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
    server.bind(UnixDomainSocketAddress.of(socket));
    if (socket.getFileSystem().supportedFileAttributeViews().contains("posix")) {
      // The console runs as another account in the keeper's group; it needs write access to connect (E03 sets the group).
      Files.setPosixFilePermissions(socket, java.nio.file.attribute.PosixFilePermissions.fromString("rw-rw----"));
    }
    Thread.ofVirtual().name("keeper-socket").start(() -> {
      while (server.isOpen()) {
        try {
          SocketChannel client = server.accept();
          Thread.ofVirtual().start(() -> answer(client, routes));
        } catch (IOException e) {
          if (server.isOpen()) {
            LOG.log(Level.WARNING, "keeper socket accept failed", e);
          }
        }
      }
    });
    LOG.info(() -> "Keeper socket listening on " + socket);
    return server;
  }

  private static void answer(SocketChannel client, FolderRoutes routes) {
    try (client; InputStream in = new java.io.BufferedInputStream(Channels.newInputStream(client)); OutputStream out = Channels.newOutputStream(client)) {
      FolderRoutes.Reply reply;
      byte[] line = readLine(in, MAX_REQUEST);
      JsonNode req = line == null ? null : LINE.readTree(line);
      if (req == null || !req.path("method").isTextual() || !req.path("path").isTextual()) {
        reply = new FolderRoutes.Reply(400, Map.of("error", "bad keeper request"));
      } else {
        byte[] body = null;
        try {
          body = req.path("body").isTextual() ? Base64.getDecoder().decode(req.path("body").asText()) : new byte[0];
        } catch (IllegalArgumentException e) {
          // bad base64: answered with 400 below
        }
        if (body != null) {
          reply = routes.route(req.path("method").asText(), req.path("path").asText(), body.length > 4096 ? null : body);
          if (reply == null) {
            reply = new FolderRoutes.Reply(404, Map.of("error", "Not found"));
          }
        } else {
          reply = new FolderRoutes.Reply(400, Map.of("error", "bad keeper request body"));
        }
      }
      ObjectNode res = LINE.createObjectNode();
      res.put("status", reply.status());
      res.set("body", LINE.valueToTree(reply.body()));
      out.write(LINE.writeValueAsBytes(res));
      out.write('\n');
    } catch (IOException | RuntimeException e) {
      LOG.log(Level.WARNING, "keeper socket request failed", e);
    }
  }

  /** Console side: forwards folder requests to the keeper. */
  static AdminApi.Routes client(Path socket) {
    return (HttpExchange exchange, String path, String method) -> {
      if (!path.startsWith("/api/folders")) {
        return false;
      }
      byte[] body = FolderRoutes.readBody(exchange);
      if (body == null) {
        FolderRoutes.write(exchange, new FolderRoutes.Reply(400, Map.of("error", "Invalid JSON body.")));
        return true;
      }
      FolderRoutes.write(exchange, call(socket, method, path, body));
      return true;
    };
  }

  static FolderRoutes.Reply call(Path socket, String method, String path, byte[] body) {
    ObjectNode req = LINE.createObjectNode();
    req.put("method", method);
    req.put("path", path);
    req.put("body", Base64.getEncoder().encodeToString(body));
    java.util.concurrent.atomic.AtomicBoolean timedOut = new java.util.concurrent.atomic.AtomicBoolean();
    java.util.concurrent.ScheduledFuture<?> timer = null;
    try (SocketChannel ch = SocketChannel.open(UnixDomainSocketAddress.of(socket));
        InputStream in = new java.io.BufferedInputStream(Channels.newInputStream(ch)); OutputStream out = Channels.newOutputStream(ch)) {
      // A socket channel has no read timeout, so a keeper that never answers is cut off here.
      timer = TIMEOUTS.schedule(() -> {
        timedOut.set(true);
        try {
          ch.close();
        } catch (IOException ignored) {
          // already closed
        }
      }, TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
      out.write(LINE.writeValueAsBytes(req));
      out.write('\n');
      out.flush();
      byte[] line = readLine(in, MAX_REPLY);
      JsonNode res = line == null ? null : LINE.readTree(line);
      int status = res == null ? 0 : res.path("status").asInt(0);
      if (status < 200 || status > 599) {
        return new FolderRoutes.Reply(502, Map.of("error", "The keeper service sent a bad reply."));
      }
      return new FolderRoutes.Reply(status, LINE.writeValueAsBytes(res.get("body")));
    } catch (IOException e) {
      if (timedOut.get()) {
        return new FolderRoutes.Reply(504, Map.of("error", "The keeper service did not answer in time."));
      }
      return new FolderRoutes.Reply(503, Map.of("error", "The keeper service is not running: " + e.getMessage()));
    } finally {
      if (timer != null) {
        timer.cancel(false);
      }
    }
  }

  /** Bytes up to the first newline, or null when the stream ends first or the line is too long. */
  private static byte[] readLine(InputStream in, int max) throws IOException {
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    for (int b; (b = in.read()) != -1; ) {
      if (b == '\n') {
        return buf.toByteArray();
      }
      if (buf.size() >= max) {
        return null;
      }
      buf.write(b);
    }
    return null;
  }

}
