package com.rcsm;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/** One work folder, read from {@code config/folders/<name>.json}. Null means "use the global setting". */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FolderConfig(String path, boolean enabled, boolean worktree, String permissionMode, Integer capacity) {
  public FolderConfig {
    if (path == null || path.isBlank()) {
      throw new IllegalArgumentException("path is required");
    }
    path = path.trim();
    if (permissionMode != null && permissionMode.isBlank()) {
      permissionMode = null;
    }
    Settings.requireWord("permission_mode", permissionMode);
    if (capacity != null && capacity < 1) {
      throw new IllegalArgumentException("capacity must be at least 1");
    }
  }

  @JsonCreator
  static FolderConfig fromJson(
      @JsonProperty("path") String path,
      @JsonProperty("enabled") boolean enabled,
      @JsonProperty("worktree") Boolean worktree,
      @JsonProperty("permission_mode") String permissionMode,
      @JsonProperty("capacity") Integer capacity
  ) {
    return new FolderConfig(path, enabled, worktree == null || worktree, permissionMode, capacity);
  }
}
