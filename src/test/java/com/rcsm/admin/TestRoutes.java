package com.rcsm.admin;

import java.util.Map;

/** A stand-in for the folder routes: GET /api/folders answers 200 once the gates are cleared. */
final class TestRoutes {
  static final AdminApi.Routes PING = (exchange, path, method) -> {
    if ("/api/folders".equals(path)) {
      HttpIo.writeJson(exchange, 200, Map.of("folders", java.util.List.of()));
      return true;
    }
    return false;
  };

  private TestRoutes() {}
}
