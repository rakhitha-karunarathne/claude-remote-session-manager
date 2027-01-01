package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

class AgentAccountTest {

  @Test
  void wrapAsAgentAccountNoOpWhenUnset() {
    List<String> cmd = List.of("claude", "remote-control");
    assertEquals(cmd, OsSupport.wrapAsAgentAccount(cmd, null));
    assertEquals(cmd, OsSupport.wrapAsAgentAccount(cmd, "  "));
  }

  @Test
  @EnabledOnOs(OS.WINDOWS)
  void wrapAsAgentAccountFailsLoudlyOnWindows() {
    List<String> cmd = List.of("claude", "remote-control");
    IllegalStateException ex = assertThrows(
        IllegalStateException.class,
        () -> OsSupport.wrapAsAgentAccount(cmd, "rcsm-agent"));
    assertTrue(ex.getMessage().contains("Windows"));
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void wrapAsAgentAccountPrefixesRunuserOnLinux() {
    List<String> cmd = List.of("claude", "remote-control");
    if (!OsSupport.runuserAvailable()) {
      IllegalStateException ex = assertThrows(
          IllegalStateException.class,
          () -> OsSupport.wrapAsAgentAccount(cmd, "rcsm-agent"));
      assertTrue(ex.getMessage().contains("runuser"));
      return;
    }
    // Skip if current JVM user is already rcsm-agent (would be rejected as same-principal).
    String me = System.getProperty("user.name", "");
    if ("rcsm-agent".equalsIgnoreCase(me)) {
      return;
    }
    List<String> wrapped = OsSupport.wrapAsAgentAccount(cmd, "rcsm-agent");
    assertTrue(wrapped.get(0).endsWith("runuser") || wrapped.get(0).contains("runuser"));
    assertEquals("-u", wrapped.get(1));
    assertEquals("rcsm-agent", wrapped.get(2));
    assertEquals("--", wrapped.get(3));
    assertEquals("claude", wrapped.get(4));
  }

  @Test
  void rejectSamePrincipalAsHelper() {
    String me = System.getProperty("user.name", "user");
    IllegalStateException ex = assertThrows(
        IllegalStateException.class,
        () -> OsSupport.requireDistinctAccount(me));
    assertTrue(ex.getMessage().contains("distinct"));
  }
}
