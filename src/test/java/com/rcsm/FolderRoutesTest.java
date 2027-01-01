package com.rcsm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.rcsm.admin.AdminHttpServer;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The console's folder routes, through the real login (E02-REQ-07, 08, 10). */
class FolderRoutesTest {
  @TempDir Path temp;
  private final HttpClient client = HttpClient.newHttpClient();

  @Test
  void listsFoldersWithSessionsAndStopsAndStartsThem() throws Exception {
    RuntimeLayout layout = new RuntimeLayout(temp.resolve("runtime"));
    Files.createDirectories(layout.foldersDir());
    Files.createDirectories(layout.sessionSettings().getParent());
    Files.writeString(layout.sessionSettings(), "{}");
    Path work = Files.createDirectories(temp.resolve("work"));
    Files.writeString(layout.foldersDir().resolve("demo.json"),
        "{\"path\":\"" + work.toString().replace("\\", "\\\\") + "\",\"enabled\":true}");
    FolderOrchestratorTest.FakeProcesses processes = new FolderOrchestratorTest.FakeProcesses(layout);
    ConfigLoader configs = new ConfigLoader(layout.foldersDir());
    StateStore state = new StateStore(layout);
    FolderOrchestrator orch = new FolderOrchestrator(layout, configs, state, processes);
    orch.bootstrap();
    Files.writeString(layout.serverLog("demo"), "Serving x · Environment ID: env_abc\nConnected · https://claude.ai/code/session_1\n");
    orch.tick();

    try (AdminHttpServer server = AdminHttpServer.start("127.0.0.1", 0, temp.resolve("admin"),
        new FolderRoutes(layout, configs, state, orch))) {
      String token = fullToken(server);
      JsonNode folder = Json.MAPPER.readTree(send(server, "GET", "/api/folders", token).body()).path("folders").get(0);
      assertEquals("demo", folder.path("name").asText());
      assertEquals("running", folder.path("status").asText());
      assertEquals("https://claude.ai/code?environment=env_abc", folder.path("new_session_url").asText());
      assertEquals("online", folder.path("sessions").get(0).path("state").asText());
      assertEquals("https://claude.ai/code/session_1", folder.path("sessions").get(0).path("url").asText());

      assertEquals(200, send(server, "POST", "/api/folders/demo/stop", token).statusCode());
      assertTrue(processes.alive.isEmpty());
      folder = Json.MAPPER.readTree(send(server, "GET", "/api/folders", token).body()).path("folders").get(0);
      assertEquals("stopped", folder.path("status").asText());
      assertEquals("offline", folder.path("sessions").get(0).path("state").asText());

      assertEquals(200, send(server, "POST", "/api/folders/demo/start", token).statusCode());
      assertEquals(1, processes.alive.size());
      assertEquals(404, send(server, "POST", "/api/folders/other/start", token).statusCode());
      assertEquals(401, send(server, "POST", "/api/folders/demo/stop", null).statusCode());
      assertEquals(1, processes.alive.size());
    }
  }

  @Test
  void consoleReachesTheKeeperOverItsSocket() throws Exception {
    RuntimeLayout layout = new RuntimeLayout(temp.resolve("runtime"));
    Files.createDirectories(layout.foldersDir());
    Files.createDirectories(layout.sessionSettings().getParent());
    Files.writeString(layout.sessionSettings(), "{}");
    Path work = Files.createDirectories(temp.resolve("work"));
    Files.writeString(layout.foldersDir().resolve("demo.json"),
        "{\"path\":\"" + work.toString().replace("\\", "\\\\") + "\",\"enabled\":true}");
    FolderOrchestratorTest.FakeProcesses processes = new FolderOrchestratorTest.FakeProcesses(layout);
    ConfigLoader configs = new ConfigLoader(layout.foldersDir());
    StateStore state = new StateStore(layout);
    FolderOrchestrator orch = new FolderOrchestrator(layout, configs, state, processes);
    orch.bootstrap();
    Path socket = temp.resolve("k.sock");

    try (AdminHttpServer server = AdminHttpServer.start("127.0.0.1", 0, temp.resolve("admin"),
        KeeperSocket.client(socket))) {
      String token = fullToken(server);
      assertEquals(503, send(server, "GET", "/api/folders", token).statusCode()); // keeper not running yet
      try (var keeper = KeeperSocket.serve(socket, new FolderRoutes(layout, configs, state, orch))) {
        HttpResponse<String> list = send(server, "GET", "/api/folders", token);
        assertEquals(200, list.statusCode());
        assertEquals("running", Json.MAPPER.readTree(list.body()).path("folders").get(0).path("status").asText());
        assertEquals(200, send(server, "POST", "/api/folders/demo/stop", token).statusCode());
        assertTrue(processes.alive.isEmpty());
        assertEquals(404, send(server, "POST", "/api/folders/nope/start", token).statusCode());
        assertEquals(400, post(server, "/api/folders/demo/worktrees/x/delete", "{bad", token).statusCode());
        assertEquals(404, send(server, "GET", "/api/folders/demo/elsewhere", token).statusCode());
        assertEquals(200, send(server, "POST", "/api/folders/demo/start", token).statusCode());
        assertEquals(1, processes.alive.size());
      }
    }
  }

  @Test
  void listsAndDeletesLeftoverWorktrees() throws Exception {
    Path repo = Files.createDirectories(temp.resolve("repo")).toRealPath();
    WorktreeServiceTest.git(repo, "init", "-q", "-b", "main");
    WorktreeServiceTest.git(repo, "config", "user.email", "t@example.com");
    WorktreeServiceTest.git(repo, "config", "user.name", "t");
    Files.writeString(repo.resolve("a.txt"), "a");
    WorktreeServiceTest.git(repo, "add", "a.txt");
    WorktreeServiceTest.git(repo, "commit", "-q", "-m", "init");
    for (String id : new String[] {"clean", "dirty"}) {
      WorktreeServiceTest.git(repo, "worktree", "add", "-q", "-b", "worktree-bridge-cse_" + id,
          ".claude/worktrees/bridge-cse_" + id);
    }
    Files.writeString(repo.resolve(".claude/worktrees/bridge-cse_dirty/new.txt"), "x");
    RuntimeLayout layout = new RuntimeLayout(temp.resolve("runtime"));
    Files.createDirectories(layout.foldersDir());
    Files.writeString(layout.foldersDir().resolve("repo.json"),
        "{\"path\":\"" + repo.toString().replace("\\", "\\\\") + "\",\"enabled\":false}");
    ConfigLoader configs = new ConfigLoader(layout.foldersDir());
    StateStore state = new StateStore(layout);
    FolderOrchestrator orch = new FolderOrchestrator(layout, configs, state,
        new FolderOrchestratorTest.FakeProcesses(layout));

    try (AdminHttpServer server = AdminHttpServer.start("127.0.0.1", 0, temp.resolve("admin"),
        new FolderRoutes(layout, configs, state, orch))) {
      String token = fullToken(server);
      JsonNode list = Json.MAPPER.readTree(send(server, "GET", "/api/folders/repo/worktrees", token).body())
          .path("worktrees");
      assertEquals(2, list.size());
      assertEquals(404, send(server, "GET", "/api/folders/nope/worktrees", token).statusCode());

      String base = "/api/folders/repo/worktrees/";
      HttpResponse<String> refused = post(server, base + "bridge-cse_dirty/delete", "{\"anyway\":false}", token);
      assertEquals(409, refused.statusCode());
      assertTrue(Json.MAPPER.readTree(refused.body()).path("unsaved_work").asBoolean());
      assertEquals(400, post(server, base + "bridge-cse_dirty/delete", "{not json", token).statusCode());
      assertTrue(Files.exists(repo.resolve(".claude/worktrees/bridge-cse_dirty/new.txt")));
      assertEquals(200, post(server, base + "bridge-cse_dirty/delete", "{\"anyway\":true}", token).statusCode());
      assertEquals(200, post(server, base + "bridge-cse_clean/delete", "{}", token).statusCode());
      assertEquals(409, post(server, base + "bridge-cse_clean/delete", "{}", token).statusCode()); // gone
      assertEquals(0, Json.MAPPER.readTree(send(server, "GET", "/api/folders/repo/worktrees", token).body())
          .path("worktrees").size());
      assertEquals("a", Files.readString(repo.resolve("a.txt")));
    }
  }

  private String fullToken(AdminHttpServer server) throws Exception {
    String first = Json.MAPPER.readTree(post(server, "/api/auth/login",
        "{\"username\":\"admin\",\"password\":\"admin\"}", null).body()).path("token").asText();
    return Json.MAPPER.readTree(post(server, "/api/auth/password",
        "{\"newPassword\":\"a-new-password-1\",\"confirmPassword\":\"a-new-password-1\"}", first).body())
        .path("token").asText();
  }

  private HttpResponse<String> post(AdminHttpServer server, String path, String json, String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(server.baseUrl().replaceAll("/$", "") + path))
        .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json));
    if (token != null) b.header("Authorization", "Bearer " + token);
    return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> send(AdminHttpServer server, String method, String path, String token) throws Exception {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(server.baseUrl().replaceAll("/$", "") + path))
        .method(method, HttpRequest.BodyPublishers.noBody());
    if (token != null) b.header("Authorization", "Bearer " + token);
    return client.send(b.build(), HttpResponse.BodyHandlers.ofString());
  }
}
