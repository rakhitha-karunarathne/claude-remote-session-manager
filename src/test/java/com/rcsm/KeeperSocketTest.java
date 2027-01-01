package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.OutputStream;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The console side of the keeper socket against keepers that misbehave. */
class KeeperSocketTest {
  @TempDir Path temp;

  @Test
  void aKeeperThatNeverAnswersTimesOut() throws Exception {
    Path socket = temp.resolve("k.sock");
    long saved = KeeperSocket.TIMEOUT_SECONDS;
    KeeperSocket.TIMEOUT_SECONDS = 1;
    try (ServerSocketChannel silent = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
      silent.bind(UnixDomainSocketAddress.of(socket));
      Thread.ofVirtual().start(() -> {
        try {
          SocketChannel held = silent.accept(); // accepted, never answered
          Thread.sleep(10_000);
          held.close();
        } catch (Exception ignored) {
          // test over
        }
      });
      assertEquals(504, KeeperSocket.call(socket, "GET", "/api/folders", new byte[0]).status());
    } finally {
      KeeperSocket.TIMEOUT_SECONDS = saved;
    }
  }

  @Test
  void anOutOfRangeStatusIsABadReply() throws Exception {
    Path socket = temp.resolve("k.sock");
    try (ServerSocketChannel fake = ServerSocketChannel.open(StandardProtocolFamily.UNIX)) {
      fake.bind(UnixDomainSocketAddress.of(socket));
      Thread.ofVirtual().start(() -> {
        try (SocketChannel c = fake.accept(); OutputStream out = Channels.newOutputStream(c)) {
          out.write("{\"status\":101,\"body\":{}}\n".getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
          // test over
        }
      });
      assertEquals(502, KeeperSocket.call(socket, "GET", "/api/folders", new byte[0]).status());
    }
  }
}
