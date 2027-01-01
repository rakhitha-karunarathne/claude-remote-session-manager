package com.rcsm.admin;

import com.sun.net.httpserver.HttpExchange;
import java.net.InetAddress;

/**
 * Where a console request comes from (AD-12). Forwarding headers are trusted only from a
 * loopback peer, which is where Cloudflare Tunnel's connector runs.
 */
record Access(boolean remote, boolean https, String client) {
  static Access of(HttpExchange exchange) {
    InetAddress peer = exchange.getRemoteAddress().getAddress();
    boolean loopback = peer != null && peer.isLoopbackAddress();
    String peerText = peer == null ? "unknown" : peer.getHostAddress();
    if (!loopback) {
      return new Access(true, false, peerText); // the console itself never serves TLS
    }
    String forwardedFor = exchange.getRequestHeaders().getFirst("Cf-Connecting-IP");
    if (forwardedFor == null || forwardedFor.isBlank()) {
      return new Access(false, false, peerText);
    }
    String proto = exchange.getRequestHeaders().getFirst("X-Forwarded-Proto");
    return new Access(true, "https".equalsIgnoreCase(proto == null ? "" : proto.trim()), forwardedFor.trim());
  }
}
