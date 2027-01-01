(() => {
  const TOKEN_KEY = "rcsmJwt";
  const MID_KEY = "rcsmMid";
  const panels = {
    login: document.getElementById("login-panel"),
    totp: document.getElementById("totp-panel"),
    pw: document.getElementById("pw-panel"),
    shell: document.getElementById("shell")
  };

  let removeTargetId = null;
  let maxDevices = 10;
  let foldersTimer = null;
  const worktrees = new Map(); // folder name -> last listing, shown while open

  function token() { return sessionStorage.getItem(TOKEN_KEY); }
  function setToken(v) { v ? sessionStorage.setItem(TOKEN_KEY, v) : sessionStorage.removeItem(TOKEN_KEY); }
  function mid() { return sessionStorage.getItem(MID_KEY); }
  function setMid(v) { v ? sessionStorage.setItem(MID_KEY, v) : sessionStorage.removeItem(MID_KEY); }

  function show(name) {
    Object.entries(panels).forEach(([k, el]) => el.classList.toggle("hidden", k !== name));
  }

  function err(id, msg) {
    const el = document.getElementById(id);
    if (!el) return;
    if (!msg) { el.classList.add("hidden"); el.textContent = ""; return; }
    el.textContent = msg;
    el.classList.remove("hidden");
  }

  function ok(id, msg) {
    const el = document.getElementById(id);
    if (!el) return;
    if (!msg) { el.classList.add("hidden"); el.textContent = ""; return; }
    el.textContent = msg;
    el.classList.remove("hidden");
  }

  function toast(msg) {
    const el = document.getElementById("toast");
    el.textContent = msg;
    el.classList.remove("hidden");
    clearTimeout(toast._t);
    toast._t = setTimeout(() => el.classList.add("hidden"), 2800);
  }

  function logout(message) {
    clearInterval(foldersTimer);
    foldersTimer = null;
    worktrees.clear(); // an armed "Delete anyway" must not survive a sign-out
    setToken(null);
    setMid(null);
    show("login");
    err("login-err", message || "");
  }

  async function api(path, opts = {}) {
    const headers = Object.assign({ "Content-Type": "application/json" }, opts.headers || {});
    if (opts.auth !== false && token()) headers.Authorization = "Bearer " + token();
    const res = await fetch(path, Object.assign({}, opts, { headers }));
    const body = await res.json().catch(() => ({}));
    return { res, body };
  }

  function applySession(body) {
    if (body.token) setToken(body.token);
    if (body.mustChangePassword) { show("pw"); return; }
    showShell("folders");
  }

  function showShell(view) {
    show("shell");
    const isAccount = view === "account";
    document.getElementById("folders-view").hidden = isAccount;
    document.getElementById("account-view").hidden = !isAccount;
    document.getElementById("nav-folders").classList.toggle("active", !isAccount);
    document.getElementById("nav-account").classList.toggle("active", isAccount);
    clearInterval(foldersTimer);
    foldersTimer = null;
    if (isAccount) { loadDevices(); return; }
    loadFolders();
    foldersTimer = setInterval(() => { if (!document.hidden) loadFolders(); }, 5000);
  }

  function el(tag, text, cls) {
    const e = document.createElement(tag);
    if (text != null) e.textContent = text;
    if (cls) e.className = cls;
    return e;
  }

  function link(url, text) {
    const a = el("a", text);
    if (typeof url === "string" && url.startsWith("https://claude.ai/")) a.href = url; // links come from server logs
    a.target = "_blank";
    a.rel = "noopener";
    return a;
  }

  const STATUS = {
    running: ["Running", "on"], restarting: ["Restarting", "warn"], failed: ["Failed", "warn"],
    not_trusted: ["Not trusted", "warn"], stopped: ["Stopped", "off"], disabled: ["Disabled", "off"]
  };

  async function loadFolders() {
    const { res, body } = await api("/api/folders");
    if (res.status === 401) { logout("Session expired. Sign in again."); return; }
    if (!res.ok) { err("folders-err", body.error || "Could not load folders."); return; }
    err("folders-err");
    const folders = body.folders || [];
    document.getElementById("folders-empty").classList.toggle("hidden", folders.length > 0);
    document.getElementById("folders-table").classList.toggle("hidden", folders.length === 0);
    document.getElementById("folders-body").replaceChildren(...folders.flatMap((f) =>
      worktrees.has(f.name) ? [folderRow(f), worktreeRow(f.name)] : [folderRow(f)]));
  }

  function folderRow(f) {
    const tr = document.createElement("tr");
    const name = el("td");
    name.append(el("strong", f.name), el("div", f.path, "path"),
      el("div", (f.worktree ? "worktree" : "same-dir") + " · " + (f.permission_mode || "default permissions")
        + " · capacity " + (f.capacity ?? "default"), "hint"));
    const server = el("td");
    const [label, cls] = STATUS[f.status] || ["Starting", "off"];
    server.append(el("span", label, "badge " + cls));
    if (f.reason) server.append(el("div", f.reason, "hint"));
    const sessions = el("td");
    if (f.status === "running" && f.new_session_url) sessions.append(link(f.new_session_url, "New session"));
    const list = el("ul", null, "sessions");
    for (const s of f.sessions || []) {
      const li = el("li");
      li.append(el("span", s.state + " · ", s.state === "online" ? "ok" : "hint"), link(s.url, s.session_id));
      list.append(li);
    }
    if (list.children.length) sessions.append(list);
    const actions = el("td", null, "actions");
    if (f.enabled) {
      const running = f.status === "running";
      actions.append(action(f.name, running ? "restart" : "start", running ? "Restart" : "Start"));
      if (f.status !== "stopped") actions.append(action(f.name, "stop", "Stop"));
    }
    const wt = el("button", worktrees.has(f.name) ? "Hide worktrees" : "Worktrees");
    wt.type = "button";
    wt.addEventListener("click", async () => {
      if (worktrees.has(f.name)) worktrees.delete(f.name);
      else await loadWorktrees(f.name);
      await loadFolders();
    });
    actions.append(wt);
    tr.append(name, server, sessions, actions);
    return tr;
  }

  async function loadWorktrees(name, message) {
    const { res, body } = await api("/api/folders/" + encodeURIComponent(name) + "/worktrees");
    worktrees.set(name, res.ok ? { list: body.worktrees || [], message }
      : { list: [], message: body.error || "Could not list worktrees." });
  }

  function worktreeRow(name) {
    const { list, message, pending } = worktrees.get(name);
    const td = el("td");
    td.colSpan = 4;
    if (message) td.append(el("p", message, "err"));
    if (!list.length) td.append(el("p", "No leftover worktrees.", "hint"));
    for (const w of list) {
      const line = el("div", null, "worktree");
      const flags = [w.in_use ? "in use" : null, w.unsaved_work ? "unsaved work" : null, w.locked ? "locked" : null]
        .filter(Boolean).join(" · ");
      line.append(el("span", w.name, "mono"), el("span", " " + (w.branch || "detached") + (flags ? " · " + flags : ""), "hint"));
      if (!w.in_use) {
        const anyway = pending === w.name;
        const b = el("button", anyway ? "Delete anyway" : "Delete", anyway ? "danger" : null);
        b.type = "button";
        b.addEventListener("click", () => { b.disabled = true; deleteWorktree(name, w.name, anyway); });
        line.append(b);
      }
      td.append(line);
    }
    const tr = el("tr", null, "worktrees");
    tr.append(td);
    return tr;
  }

  async function deleteWorktree(folder, worktree, anyway) {
    const { res, body } = await api("/api/folders/" + encodeURIComponent(folder) + "/worktrees/"
      + encodeURIComponent(worktree) + "/delete", { method: "POST", body: JSON.stringify({ anyway }) });
    if (res.status === 401) { logout("Session expired. Sign in again."); return; }
    await loadWorktrees(folder, res.ok ? null : body.error);
    // A refusal for unsaved work turns the button into "Delete anyway"; nothing was changed yet.
    if (res.status === 409 && !anyway && body.unsaved_work) worktrees.get(folder).pending = worktree;
    if (res.ok) toast("Deleted " + worktree);
    await loadFolders();
  }

  function action(name, verb, label) {
    const b = el("button", label);
    b.type = "button";
    b.addEventListener("click", async () => {
      b.disabled = true;
      const { res, body } = await api("/api/folders/" + encodeURIComponent(name) + "/" + verb, { method: "POST" });
      if (res.status === 401) { logout("Session expired. Sign in again."); return; }
      await loadFolders();
      if (!res.ok) err("folders-err", body.error || "Could not " + verb + " " + name + ".");
      else toast(label + ": " + name);
    });
    return b;
  }

  async function login() {
    err("login-err");
    const btn = document.getElementById("login-btn");
    btn.disabled = true;
    btn.textContent = "Signing in…";
    try {
      const { res, body } = await api("/api/auth/login", {
        method: "POST",
        auth: false,
        body: JSON.stringify({
          username: document.getElementById("user").value,
          password: document.getElementById("pass").value
        })
      });
      document.getElementById("pass").value = "";
      if (!res.ok) {
        err("login-err", body.error || "Invalid username or password.");
        return;
      }
      if (body.requiresTotp) {
        setMid(body.midToken);
        document.getElementById("totp-code").value = "";
        show("totp");
        return;
      }
      applySession(body);
    } catch (e) {
      err("login-err", "Sign-in failed. Is the helper running?");
    } finally {
      btn.disabled = false;
      btn.textContent = "Continue";
    }
  }

  async function verifyTotp() {
    err("totp-err");
    const { res, body } = await api("/api/auth/totp/verify", {
      method: "POST",
      auth: false,
      body: JSON.stringify({ midToken: mid(), code: document.getElementById("totp-code").value })
    });
    document.getElementById("totp-code").value = "";
    if (!res.ok) {
      err("totp-err", body.error || "That code didn’t work. Try again.");
      return;
    }
    setMid(null);
    applySession(body);
  }

  async function changePassword() {
    err("pw-err");
    const { res, body } = await api("/api/auth/password", {
      method: "POST",
      body: JSON.stringify({
        newPassword: document.getElementById("pw-new").value,
        confirmPassword: document.getElementById("pw-confirm").value
      })
    });
    if (!res.ok) {
      err("pw-err", body.error || "Could not update password.");
      return;
    }
    document.getElementById("pw-new").value = "";
    document.getElementById("pw-confirm").value = "";
    applySession(body);
  }

  async function accountChangePassword() {
    err("acct-pw-err");
    ok("acct-pw-ok");
    const { res, body } = await api("/api/auth/password", {
      method: "POST",
      body: JSON.stringify({
        currentPassword: document.getElementById("acct-current").value,
        newPassword: document.getElementById("acct-new").value,
        confirmPassword: document.getElementById("acct-confirm").value
      })
    });
    if (res.status === 401) { logout("Session expired. Sign in again."); return; }
    if (!res.ok) {
      err("acct-pw-err", body.error || "Could not update password.");
      return;
    }
    if (body.token) setToken(body.token);
    document.getElementById("acct-current").value = "";
    document.getElementById("acct-new").value = "";
    document.getElementById("acct-confirm").value = "";
    toast("Password updated.");
    ok("acct-pw-ok", "Password updated.");
  }

  function formatAdded(iso) {
    if (!iso) return "—";
    const d = iso.slice(0, 10);
    return d || iso;
  }

  async function loadDevices() {
    err("acct-dev-err");
    ok("acct-dev-ok");
    err("acct-dev-banner");
    const { res, body } = await api("/api/auth/totp/devices");
    if (res.status === 401) { logout("Session expired. Sign in again."); return; }
    if (!res.ok) {
      err("acct-dev-err", body.error || "Could not load devices.");
      return;
    }
    maxDevices = body.maxDevices || 10;
    const devices = body.devices || [];
    const tbody = document.getElementById("acct-devices-body");
    tbody.innerHTML = "";
    devices.forEach((d) => {
      const tr = document.createElement("tr");
      tr.innerHTML =
        "<td></td><td class=\"path\"></td><td><button type=\"button\" class=\"danger\">Remove…</button></td>";
      tr.children[0].textContent = d.label || "Device";
      tr.children[1].textContent = formatAdded(d.createdAt);
      const btn = tr.querySelector("button");
      btn.addEventListener("click", () => openRemove(d));
      tbody.appendChild(tr);
    });
    const addBtn = document.getElementById("acct-add-btn");
    addBtn.disabled = devices.length >= maxDevices;
    addBtn.title = devices.length >= maxDevices ? "Device limit reached." : "";
    document.getElementById("acct-dev-banner").classList.add("hidden");
    const needExisting = devices.length >= 1;
    ["add-password", "add-existing-code"].forEach((id) => {
      const el = document.getElementById(id);
      const label = el.previousElementSibling;
      el.classList.toggle("hidden", !needExisting);
      if (label && label.tagName === "LABEL") label.classList.toggle("hidden", !needExisting);
    });
  }

  function resetAddPanel() {
    document.getElementById("add-password").value = "";
    document.getElementById("add-existing-code").value = "";
    document.getElementById("add-confirm-code").value = "";
    document.getElementById("add-uri").textContent = "";
    document.getElementById("add-secret").textContent = "";
    ["add-uri-label", "add-uri", "add-secret-label", "add-secret",
      "add-confirm-label", "add-confirm-code", "add-confirm-row"].forEach((id) => {
      document.getElementById(id).classList.add("hidden");
    });
    err("add-err");
  }

  function showAddPanel(showIt) {
    document.getElementById("acct-add-panel").classList.toggle("hidden", !showIt);
    if (showIt) resetAddPanel();
  }

  async function addDeviceStart() {
    err("add-err");
    const { res, body } = await api("/api/auth/totp/enroll/start", {
      method: "POST",
      body: JSON.stringify({
        label: document.getElementById("add-label").value,
        password: document.getElementById("add-password").value,
        code: document.getElementById("add-existing-code").value
      })
    });
    if (res.status === 401 && /Session expired/i.test(body.error || "")) {
      logout("Session expired. Sign in again.");
      return;
    }
    if (!res.ok) {
      err("add-err", body.error || "Could not start enrollment.");
      return;
    }
    document.getElementById("add-uri").textContent = body.otpauthUrl;
    document.getElementById("add-secret").textContent = body.secret;
    ["add-uri-label", "add-uri", "add-secret-label", "add-secret",
      "add-confirm-label", "add-confirm-code", "add-confirm-row"].forEach((id) => {
      document.getElementById(id).classList.remove("hidden");
    });
  }

  async function addDeviceConfirm() {
    err("add-err");
    const { res, body } = await api("/api/auth/totp/enroll/confirm", {
      method: "POST",
      body: JSON.stringify({ code: document.getElementById("add-confirm-code").value })
    });
    document.getElementById("add-confirm-code").value = "";
    if (!res.ok) {
      err("add-err", body.error || "That code didn’t work. Try again.");
      return;
    }
    if (body.token) setToken(body.token);
    // Clear secrets from DOM after confirm — never re-show.
    resetAddPanel();
    showAddPanel(false);
    toast("Device added.");
    ok("acct-dev-ok", "Device added.");
    await loadDevices();
  }

  function openRemove(device) {
    removeTargetId = device.id;
    document.getElementById("remove-title").textContent = "Remove device?";
    document.getElementById("remove-lead").textContent =
      "Remove “" + (device.label || "device") + "”? Codes from that app will stop working.";
    document.getElementById("remove-password").value = "";
    document.getElementById("remove-code").value = "";
    err("remove-err");
    document.getElementById("remove-modal").classList.remove("hidden");
  }

  function closeRemove() {
    removeTargetId = null;
    document.getElementById("remove-modal").classList.add("hidden");
  }

  async function confirmRemove() {
    err("remove-err");
    if (!removeTargetId) return;
    const { res, body } = await api("/api/auth/totp/devices/" + encodeURIComponent(removeTargetId), {
      method: "DELETE",
      body: JSON.stringify({
        password: document.getElementById("remove-password").value,
        code: document.getElementById("remove-code").value
      })
    });
    if (res.status === 401 && /Session expired/i.test(body.error || "")) {
      logout("Session expired. Sign in again.");
      return;
    }
    if (!res.ok) {
      err("remove-err", body.error || "Could not remove device.");
      return;
    }
    closeRemove();
    toast("Device removed.");
    await loadDevices();
  }

  async function boot() {
    if (!token()) { show("login"); return; }
    const { res, body } = await api("/api/auth/session");
    if (!res.ok) { logout(); return; }
    if (body.mustChangePassword) { show("pw"); return; }
    if (!body.gatesCleared) { show("login"); return; }
    showShell("folders");
  }

  document.getElementById("login-btn").addEventListener("click", login);
  document.getElementById("pass").addEventListener("keydown", (e) => { if (e.key === "Enter") login(); });
  document.getElementById("totp-btn").addEventListener("click", verifyTotp);
  document.getElementById("totp-back").addEventListener("click", () => { clearInterval(foldersTimer); logout(); });
  document.getElementById("pw-btn").addEventListener("click", changePassword);
  document.getElementById("pw-signout").addEventListener("click", (e) => { e.preventDefault(); logout(); });
  document.getElementById("logout-btn").addEventListener("click", () => logout());
  document.getElementById("nav-folders").addEventListener("click", (e) => { e.preventDefault(); showShell("folders"); });
  document.getElementById("nav-account").addEventListener("click", (e) => { e.preventDefault(); showShell("account"); });
  document.getElementById("acct-pw-btn").addEventListener("click", accountChangePassword);
  document.getElementById("acct-add-btn").addEventListener("click", () => showAddPanel(true));
  document.getElementById("add-cancel-btn").addEventListener("click", () => showAddPanel(false));
  document.getElementById("add-start-btn").addEventListener("click", addDeviceStart);
  document.getElementById("add-confirm-btn").addEventListener("click", addDeviceConfirm);
  document.getElementById("remove-confirm-btn").addEventListener("click", confirmRemove);
  document.getElementById("remove-cancel-btn").addEventListener("click", closeRemove);
  boot();
})();
