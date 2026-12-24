const state = {
  token: localStorage.getItem("tl_token") || "",
  role: localStorage.getItem("tl_role") || "",
  actorId: localStorage.getItem("tl_actorId") || "",
  trackAbort: null,
  browsedRestaurantId: null,
  browsedMenu: [],
  restaurants: [],
  health: "unknown"
};

const output = document.getElementById("output");
const trackLog = document.getElementById("trackLog");
const sessionView = document.getElementById("sessionView");
const activityFeed = document.getElementById("activityFeed");
const toastEl = document.getElementById("toast");
let toastTimer = null;

function setText(id, value) {
  const el = document.getElementById(id);
  if (el) el.textContent = value;
}

function log(data) {
  const text = typeof data === "string" ? data : JSON.stringify(data, null, 2);
  output.textContent = text;
  const short = text.length > 150 ? text.slice(0, 147) + "..." : text;
  addActivity(short, text.startsWith("Error") || text.includes("HTTP ") ? "err" : "ok");
}

function addActivity(message, kind = "ok") {
  if (!activityFeed) return;
  const time = new Date().toLocaleTimeString();
  const row = document.createElement("div");
  row.className = "activity-item";
  row.innerHTML = `<span class="activity-time">${time}</span><span>${message}</span>`;
  activityFeed.prepend(row);
  while (activityFeed.children.length > 12) {
    activityFeed.removeChild(activityFeed.lastChild);
  }
  showToast(message, kind);
}

function showToast(message, kind = "ok") {
  if (!toastEl) return;
  toastEl.textContent = message;
  toastEl.classList.remove("hidden", "ok", "err");
  toastEl.classList.add(kind === "err" ? "err" : "ok");
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    toastEl.classList.add("hidden");
  }, 3000);
}

function appendTrack(line) {
  trackLog.textContent += (trackLog.textContent ? "\n" : "") + line;
}

function saveSession(token, role, actorId) {
  state.token = token || "";
  state.role = role || "";
  state.actorId = actorId || "";
  localStorage.setItem("tl_token", state.token);
  localStorage.setItem("tl_role", state.role);
  localStorage.setItem("tl_actorId", String(state.actorId));
  refreshSessionUi();
}

function clearSession() {
  if (state.trackAbort) state.trackAbort.abort();
  trackLog.textContent = "";
  saveSession("", "", "");
}

function refreshSessionUi() {
  const user = state.token
    ? { role: state.role, actorId: state.actorId, tokenPreview: state.token.slice(0, 24) + "..." }
    : { loggedIn: false };
  sessionView.textContent = JSON.stringify(user, null, 2);
  setText("statusAuth", state.token ? "Logged in" : "Logged out");
  setText("statusRole", state.role || "-");

  const allPanels = ["customerPanel", "restaurantPanel", "riderPanel", "adminPanel"];
  allPanels.forEach((id) => document.getElementById(id).classList.add("hidden"));

  if (state.role === "CUSTOMER") document.getElementById("customerPanel").classList.remove("hidden");
  if (state.role === "RESTAURANT") document.getElementById("restaurantPanel").classList.remove("hidden");
  if (state.role === "RIDER") document.getElementById("riderPanel").classList.remove("hidden");
  if (state.role === "ADMIN") document.getElementById("adminPanel").classList.remove("hidden");
  renderDashboardStats();
  if (state.token) addActivity("Session active for role " + (state.role || "unknown"), "ok");
}

async function api(path, options = {}) {
  const method = options.method || "GET";
  const headers = { ...(options.headers || {}) };
  if (state.token) headers.Authorization = "Bearer " + state.token;

  let body = options.body;
  if (body && typeof body === "object" && !(body instanceof Uint8Array) && !(body instanceof Blob)) {
    headers["Content-Type"] = headers["Content-Type"] || "application/json";
    body = JSON.stringify(body);
  }

  const response = await fetch(path, { method, headers, body });
  const contentType = response.headers.get("content-type") || "";
  const payload = contentType.includes("application/json") ? await response.json() : await response.text();

  if (!response.ok) {
    const message = typeof payload === "string" ? payload : payload.message || JSON.stringify(payload);
    throw new Error("HTTP " + response.status + " - " + message);
  }
  return payload;
}

function parseJsonOrThrow(text, label) {
  try { return JSON.parse(text); } catch (e) { throw new Error(label + " is not valid JSON"); }
}

function riderIdOrSession(value) {
  if (value) return Number(value);
  if (!state.actorId) throw new Error("No rider id provided and no rider actorId in session");
  return Number(state.actorId);
}

function randomEventId(prefix) {
  return prefix + "-" + Date.now() + "-" + Math.floor(Math.random() * 100000);
}

function safeIdempotencyKey(raw) {
  const trimmed = String(raw || "").trim();
  if (trimmed) return trimmed;
  if (crypto.randomUUID) return crypto.randomUUID();
  return randomEventId("idem");
}

function updateCartPreview() {
  const countEl = document.getElementById("cartItemsCount");
  const totalEl = document.getElementById("cartEstimatedTotal");
  if (!countEl || !totalEl) return;

  let totalItems = 0;
  let totalAmount = 0;
  for (const menuItem of state.browsedMenu) {
    const qtyInput = document.querySelector(`[data-qty-item-id=\"${menuItem.id}\"]`);
    if (!qtyInput) continue;
    const qty = Number(qtyInput.value || 0);
    if (!Number.isFinite(qty) || qty <= 0) continue;
    totalItems += qty;
    totalAmount += qty * Number(menuItem.price || 0);
  }

  countEl.textContent = String(totalItems);
  totalEl.textContent = totalAmount.toFixed(2);
}

function renderMenuBrowser() {
  const root = document.getElementById("menuBrowser");
  if (!state.browsedRestaurantId) {
    root.innerHTML = "<p>No restaurant loaded yet.</p>";
    updateCartPreview();
    return;
  }
  if (!state.browsedMenu.length) {
    root.innerHTML = "<p>No active menu items found for this restaurant.</p>";
    updateCartPreview();
    return;
  }
  root.innerHTML = state.browsedMenu.map((item) => {
    return `
      <div class="menu-item-row" data-item-id="${item.id}">
        <div>
          <div class="menu-item-name">${item.name}</div>
          <small>Menu Item ID: ${item.id}</small>
        </div>
        <label>Price
          <input type="text" value="${item.price}" disabled />
        </label>
        <label>Qty
          <input type="number" min="0" value="0" data-qty-item-id="${item.id}" />
        </label>
        <button type="button" data-order-one-item-id="${item.id}">Order 1</button>
      </div>
    `;
  }).join("");
  updateCartPreview();
}

function renderDashboardStats() {
  const root = document.getElementById("dashboardStats");
  if (!root) return;
  const stats = [
    { label: "API Health", value: state.health },
    { label: "Restaurants Loaded", value: String(state.restaurants.length) },
    { label: "Menu Items Loaded", value: String(state.browsedMenu.length) },
    { label: "Session Role", value: state.role || "guest" }
  ];
  root.innerHTML = stats.map((s) => `<div class="stat-box"><span>${s.label}</span><strong>${s.value}</strong></div>`).join("");
}

function renderRestaurantsCatalog() {
  const root = document.getElementById("restaurantsCatalog");
  if (!root) return;
  if (!state.restaurants.length) {
    root.innerHTML = "<p>No restaurants loaded yet. Click <b>Load Restaurants</b>.</p>";
    renderDashboardStats();
    return;
  }
  root.innerHTML = state.restaurants.map((r) => {
    return `
      <article class="restaurant-card">
        <h4>${r.name || "Restaurant"}</h4>
        <div class="restaurant-meta">ID: ${r.id} | Lat: ${Number(r.lat || 0).toFixed(4)} | Lng: ${Number(r.lng || 0).toFixed(4)}</div>
        <button type="button" data-pick-restaurant-id="${r.id}">Use For Order Builder</button>
      </article>
    `;
  }).join("");
  renderDashboardStats();
}

async function checkHealth() {
  try {
    const res = await fetch("/actuator/health", { method: "GET" });
    if (!res.ok) throw new Error("HTTP " + res.status);
    const data = await res.json();
    state.health = String(data.status || "UP");
    setText("statusHealth", state.health);
    renderDashboardStats();
    addActivity("API health is " + state.health, "ok");
    return data;
  } catch (err) {
    state.health = "DOWN";
    setText("statusHealth", "DOWN");
    renderDashboardStats();
    addActivity("API health check failed", "err");
    throw err;
  }
}

async function loadRestaurantsCatalog() {
  const list = await api("/api/restaurants?page=0&size=12");
  state.restaurants = Array.isArray(list) ? list : [];
  renderRestaurantsCatalog();
  addActivity("Loaded " + state.restaurants.length + " restaurant(s)", "ok");
  return state.restaurants;
}

async function loadRestaurantMenu(restaurantId) {
  if (!Number.isFinite(restaurantId) || restaurantId < 1) throw new Error("Enter a valid Restaurant ID");
  const menu = await api("/api/restaurants/" + restaurantId + "/menu");
  state.browsedRestaurantId = restaurantId;
  state.browsedMenu = Array.isArray(menu) ? menu : [];
  renderMenuBrowser();
  renderDashboardStats();
  addActivity("Loaded menu for restaurant " + restaurantId + " (" + state.browsedMenu.length + " items)", "ok");
  log({ restaurantId, menuCount: state.browsedMenu.length, menu: state.browsedMenu });
}

function collectSelectedItems() {
  const items = [];
  for (const menuItem of state.browsedMenu) {
    const input = document.querySelector(`[data-qty-item-id=\"${menuItem.id}\"]`);
    if (!input) continue;
    const qty = Number(input.value || 0);
    if (Number.isFinite(qty) && qty > 0) {
      items.push({ menuItemId: menuItem.id, quantity: qty });
    }
  }
  return items;
}

async function submitOrder(restaurantId, items, customKey) {
  const key = safeIdempotencyKey(customKey);
  const res = await api("/api/orders", {
    method: "POST",
    headers: { "Idempotency-Key": key },
    body: { restaurantId, items }
  });
  addActivity("Order request submitted (key: " + key + ")", "ok");
  log({ idempotencyKey: key, order: res });
}

async function hmacSha256Hex(secret, message) {
  const enc = new TextEncoder();
  const key = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(message));
  return [...new Uint8Array(sig)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function parseSseChunk(buffer, onEvent) {
  let idx;
  while ((idx = buffer.indexOf("\n\n")) >= 0) {
    const block = buffer.slice(0, idx);
    buffer = buffer.slice(idx + 2);
    const lines = block.split("\n");
    let eventName = "message";
    const dataParts = [];
    for (const rawLine of lines) {
      const line = rawLine.replace(/\r$/, "");
      if (line.startsWith("event:")) eventName = line.slice(6).trim();
      if (line.startsWith("data:")) dataParts.push(line.slice(5).trim());
    }
    const dataRaw = dataParts.join("\n");
    let data = dataRaw;
    try { data = JSON.parse(dataRaw); } catch (e) { }
    onEvent(eventName, data);
  }
  return buffer;
}

async function startTracking(orderId) {
  if (!state.token) throw new Error("Login required");
  if (state.trackAbort) state.trackAbort.abort();

  trackLog.textContent = "";
  const controller = new AbortController();
  state.trackAbort = controller;

  const response = await fetch("/api/orders/" + orderId + "/track", {
    method: "GET",
    headers: {
      Authorization: "Bearer " + state.token,
      Accept: "text/event-stream"
    },
    signal: controller.signal
  });

  if (!response.ok || !response.body) {
    const txt = await response.text();
    throw new Error("Tracking failed HTTP " + response.status + " - " + txt);
  }

  appendTrack("Connected to order " + orderId + " stream");
  const reader = response.body.getReader();
  const decoder = new TextDecoder("utf-8");
  let buffer = "";

  while (true) {
    const result = await reader.read();
    if (result.done) break;
    buffer += decoder.decode(result.value, { stream: true });
    buffer = parseSseChunk(buffer, (name, data) => appendTrack("[" + name + "] " + JSON.stringify(data)));
  }

  appendTrack("Stream ended");
}

// Auth
document.getElementById("registerForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const f = new FormData(e.target);
    const body = {
      email: String(f.get("email")).trim(),
      password: String(f.get("password")),
      role: String(f.get("role")),
      name: f.get("name") ? String(f.get("name")).trim() : null,
      lat: f.get("lat") ? Number(f.get("lat")) : null,
      lng: f.get("lng") ? Number(f.get("lng")) : null
    };
    const res = await api("/api/auth/register", { method: "POST", body });
    saveSession(res.token, res.role, res.actorId);
    addActivity("Registered and logged in as " + res.role, "ok");
    log(res);
  } catch (err) { log(String(err)); }
});

document.getElementById("loginForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const f = new FormData(e.target);
    const res = await api("/api/auth/login", {
      method: "POST",
      body: { email: String(f.get("email")).trim(), password: String(f.get("password")) }
    });
    saveSession(res.token, res.role, res.actorId);
    addActivity("Logged in as " + res.role, "ok");
    log(res);
  } catch (err) { log(String(err)); }
});

document.getElementById("btnLogout").addEventListener("click", () => {
  clearSession();
  addActivity("Logged out", "ok");
  log("Logged out");
});

document.getElementById("btnCheckHealth").addEventListener("click", async () => {
  try { log(await checkHealth()); } catch (err) { log(String(err)); }
});

document.getElementById("btnLoadRestaurants").addEventListener("click", async () => {
  try { log(await loadRestaurantsCatalog()); } catch (err) { log(String(err)); }
});

document.getElementById("btnRefreshDashboard").addEventListener("click", async () => {
  try {
    await checkHealth();
    await loadRestaurantsCatalog();
    log("Dashboard refreshed");
  } catch (err) { log(String(err)); }
});

document.getElementById("restaurantsCatalog").addEventListener("click", async (e) => {
  try {
    const target = e.target;
    if (!(target instanceof HTMLElement)) return;
    const picked = target.getAttribute("data-pick-restaurant-id");
    if (!picked) return;
    const id = Number(picked);
    document.getElementById("browseRestaurantId").value = String(id);
    if (state.role === "CUSTOMER") await loadRestaurantMenu(id);
    else log({ selectedRestaurantId: id, message: "Login as CUSTOMER to load menu instantly." });
  } catch (err) { log(String(err)); }
});

// Customer
document.getElementById("createOrderForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const f = new FormData(e.target);
    const restaurantId = Number(f.get("restaurantId"));
    const key = safeIdempotencyKey(f.get("idempotencyKey"));
    const items = parseJsonOrThrow(String(f.get("items")), "Items");
    await submitOrder(restaurantId, items, key);
  } catch (err) { log(String(err)); }
});

document.getElementById("btnLoadRestaurantMenu").addEventListener("click", async () => {
  try {
    const restaurantId = Number(document.getElementById("browseRestaurantId").value);
    await loadRestaurantMenu(restaurantId);
  } catch (err) { log(String(err)); }
});

document.getElementById("btnQuickOrderSelected").addEventListener("click", async () => {
  try {
    if (!state.browsedRestaurantId) throw new Error("Load a restaurant menu first");
    const items = collectSelectedItems();
    if (!items.length) throw new Error("Select quantity > 0 for at least one menu item");
    const key = document.getElementById("quickOrderIdempotencyKey").value;
    await submitOrder(state.browsedRestaurantId, items, key);
  } catch (err) { log(String(err)); }
});

document.getElementById("menuBrowser").addEventListener("click", async (e) => {
  try {
    const target = e.target;
    if (!(target instanceof HTMLElement)) return;
    const oneClickId = target.getAttribute("data-order-one-item-id");
    if (!oneClickId) return;
    if (!state.browsedRestaurantId) throw new Error("Load a restaurant menu first");
    const itemId = Number(oneClickId);
    if (!Number.isFinite(itemId)) throw new Error("Invalid menu item id");
    await submitOrder(state.browsedRestaurantId, [{ menuItemId: itemId, quantity: 1 }], "");
  } catch (err) { log(String(err)); }
});

document.getElementById("menuBrowser").addEventListener("input", (e) => {
  const target = e.target;
  if (!(target instanceof HTMLElement)) return;
  if (target.hasAttribute("data-qty-item-id")) updateCartPreview();
});

document.getElementById("btnMyOrders").addEventListener("click", async () => {
  try { log(await api("/api/orders")); } catch (err) { log(String(err)); }
});

document.getElementById("btnOrderDetails").addEventListener("click", async () => {
  try {
    const id = Number(document.getElementById("customerOrderId").value);
    log(await api("/api/orders/" + id));
  } catch (err) { log(String(err)); }
});

document.getElementById("btnCancelOrder").addEventListener("click", async () => {
  try {
    const id = Number(document.getElementById("customerOrderId").value);
    log(await api("/api/orders/" + id + "/status", { method: "POST", body: { status: "CANCELLED" } }));
  } catch (err) { log(String(err)); }
});

document.getElementById("supportForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const f = new FormData(e.target);
    const orderIdRaw = String(f.get("orderId") || "").trim();
    const body = { question: String(f.get("question")) };
    if (orderIdRaw) body.orderId = Number(orderIdRaw);
    log(await api("/api/support/ask", { method: "POST", body }));
  } catch (err) { log(String(err)); }
});

document.getElementById("btnStartTrack").addEventListener("click", async () => {
  try {
    const id = Number(document.getElementById("trackOrderId").value);
    await startTracking(id);
  } catch (err) { appendTrack(String(err)); }
});

document.getElementById("btnStopTrack").addEventListener("click", () => {
  if (state.trackAbort) {
    state.trackAbort.abort();
    state.trackAbort = null;
    appendTrack("Tracking stopped");
    addActivity("Tracking stopped", "ok");
  }
});

// Restaurant
document.getElementById("addMenuForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const f = new FormData(e.target);
    log(await api("/api/restaurants/menu", {
      method: "POST",
      body: { name: String(f.get("name")), price: Number(f.get("price")) }
    }));
  } catch (err) { log(String(err)); }
});

document.getElementById("btnIncomingOrders").addEventListener("click", async () => {
  try { log(await api("/api/restaurants/orders")); } catch (err) { log(String(err)); }
});

document.getElementById("btnMarkReady").addEventListener("click", async () => {
  try {
    const id = Number(document.getElementById("restaurantOrderId").value);
    log(await api("/api/orders/" + id + "/status", { method: "POST", body: { status: "READY" } }));
  } catch (err) { log(String(err)); }
});

// Rider
document.getElementById("locationForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const f = new FormData(e.target);
    const riderId = riderIdOrSession(String(f.get("riderId") || "").trim());
    await api("/api/riders/" + riderId + "/location", {
      method: "POST",
      body: { lat: Number(f.get("lat")), lng: Number(f.get("lng")) }
    });
    log({ status: "location_updated", riderId });
  } catch (err) { log(String(err)); }
});

document.getElementById("btnGetOffers").addEventListener("click", async () => {
  try {
    const riderId = riderIdOrSession(document.getElementById("offersRiderId").value.trim());
    log(await api("/api/riders/" + riderId + "/offers"));
  } catch (err) { log(String(err)); }
});

document.getElementById("btnAcceptOffer").addEventListener("click", async () => {
  try {
    const riderId = riderIdOrSession(document.getElementById("offersRiderId").value.trim());
    const offerId = Number(document.getElementById("acceptOfferId").value);
    log(await api("/api/riders/" + riderId + "/offers/" + offerId + "/accept", { method: "POST" }));
  } catch (err) { log(String(err)); }
});

document.getElementById("btnPickedUp").addEventListener("click", async () => {
  try {
    const id = Number(document.getElementById("riderOrderId").value);
    log(await api("/api/orders/" + id + "/status", { method: "POST", body: { status: "PICKED_UP" } }));
  } catch (err) { log(String(err)); }
});

document.getElementById("btnDelivered").addEventListener("click", async () => {
  try {
    const id = Number(document.getElementById("riderOrderId").value);
    log(await api("/api/orders/" + id + "/status", { method: "POST", body: { status: "DELIVERED" } }));
  } catch (err) { log(String(err)); }
});

// Admin
document.getElementById("btnListUsers").addEventListener("click", async () => {
  try { log(await api("/api/admin/users")); } catch (err) { log(String(err)); }
});

// Dev tools
document.getElementById("webhookForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const f = new FormData(e.target);
    const secret = String(f.get("secret"));
    const orderId = Number(f.get("orderId"));
    const eventId = String(f.get("eventId") || randomEventId("evt"));
    const status = String(f.get("status"));
    const bodyText = JSON.stringify({ event_id: eventId, order_id: orderId, status });
    const ts = Math.floor(Date.now() / 1000);
    const sig = await hmacSha256Hex(secret, ts + "." + bodyText);
    const res = await api("/api/payments/webhook", {
      method: "POST",
      headers: { "X-Signature": "t=" + ts + ",v1=" + sig, "Content-Type": "application/json" },
      body: bodyText
    });
    log({ request: bodyText, response: res });
  } catch (err) { log(String(err)); }
});

document.getElementById("evalForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const f = new FormData(e.target);
    const token = String(f.get("token") || "").trim();
    const payload = parseJsonOrThrow(String(f.get("payload")), "Eval payload");
    log(await api("/api/eval/actors", {
      method: "POST",
      headers: token ? { "X-Eval-Token": token } : {},
      body: payload
    }));
  } catch (err) { log(String(err)); }
});

refreshSessionUi();
renderMenuBrowser();
renderRestaurantsCatalog();
checkHealth().catch((err) => log("Health check failed: " + err));
loadRestaurantsCatalog().catch((err) => log("Restaurant load failed: " + err));
addActivity("Frontend loaded. Use Quick Start to verify services.", "ok");
log("Frontend ready. Register or login to start.");
