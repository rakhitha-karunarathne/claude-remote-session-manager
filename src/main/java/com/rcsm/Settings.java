package com.rcsm;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Service-wide settings from {@code config/settings.json}; defaults when the file is missing. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Settings(
    String sessionNamePrefix, String defaultPermissionMode, int defaultCapacity, String agentAccount
) {
  private static final Pattern WORD = Pattern.compile("[A-Za-z]+");
  private static final Pattern PREFIX = Pattern.compile("[a-z0-9-]+");
  public static final Settings DEFAULTS = new Settings("rcsm", "default", 32, null);

  public Settings {
    // These reach `cmd.exe /c` on Windows, so only plain characters are allowed.
    requireWord("default_permission_mode", defaultPermissionMode);
    if (!PREFIX.matcher(sessionNamePrefix).matches()) {
      throw new IllegalArgumentException(
          "session_name_prefix must be lower-case letters, digits and '-' only: " + sessionNamePrefix);
    }
    if (defaultCapacity < 1) {
      throw new IllegalArgumentException("default_capacity must be at least 1");
    }
  }

  static void requireWord(String key, String value) {
    if (value != null && !WORD.matcher(value).matches()) {
      throw new IllegalArgumentException(key + " must be letters only, such as acceptEdits: " + value);
    }
  }

  @JsonCreator
  static Settings fromJson(
      @JsonProperty("session_name_prefix") String sessionNamePrefix,
      @JsonProperty("default_permission_mode") String defaultPermissionMode,
      @JsonProperty("default_capacity") Integer defaultCapacity,
      @JsonProperty("agent_account") String agentAccount
  ) {
    return new Settings(
        blank(sessionNamePrefix) ? DEFAULTS.sessionNamePrefix() : sessionNamePrefix.trim(),
        blank(defaultPermissionMode) ? DEFAULTS.defaultPermissionMode() : defaultPermissionMode.trim(),
        defaultCapacity == null ? DEFAULTS.defaultCapacity() : defaultCapacity,
        blank(agentAccount) ? null : agentAccount.trim());
  }

  public static Settings load(Path file) throws IOException {
    return Files.isRegularFile(file) ? Json.MAPPER.readValue(file.toFile(), Settings.class) : DEFAULTS;
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }
}
