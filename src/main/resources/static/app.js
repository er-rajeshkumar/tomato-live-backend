const STORAGE = {
  token: "tl_token",
  role: "tl_role",
  actorId: "tl_actorId"
};

const state = {
  token: sessionStorage.getItem(STORAGE.token) || "",
  role: sessionStorage.getItem(STORAGE.role) || "",
  actorId: sessionStorage.getItem(STORAGE.actorId) || "",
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

function safeNumber(value, label) {
  const parsed = Number(value);
  if (!Number.isFinite(parsed)) throw new Error("Invalid " + label);
  return parsed;
}

function roleRequired(roles) {
  const expected = Array.isArray(roles) ? roles : [roles];
  if (!state.token) throw new Error("Please login first");
  if (!expected.includes(state.role)) throw new Error("This action requires role " + expected.join(" or "));
}

function parseJsonOrThrow(text, label) {
  try {
    return JSON.parse(text);
  } catch (err) {
    throw new Error(label + " is not valid JSON");
  }
}

function riderIdOrSession(value) {
  if (value) return safeNumber(value, "rider id");
  if (!state.actorId) throw new Error("No rider id provided and no rider actorId in session");
  return safeNumber(state.actorId, "session rider id");
}

function randomId(prefix) {
  return prefix + "-" + Date.now() + "-" + Math.floor(Math.random() * 100000);
}

function safeIdempotencyKey(raw) {
  const trimmed = String(raw || "").trim();
  if (trimmed) return trimmed;
  if (crypto.randomUUID) return crypto.randomUUID();
  return randomId("idem");
}

function setBusy(element, busy) {
  if (!element) return;
  if (busy) {
    element.dataset.busy = "1";
    if ("disabled" in element) element.disabled = true;
  } else {
    delete element.dataset.busy;
    if ("disabled" in element) element.disabled = false;
  }
}

async function guardBusy(element, fn) {
  if (!element) return;
  if (element.dataset.busy === "1") return;
  setBusy(element, true);
  try {
    await fn();
  } finally {
    setBusy(element, false);
  }
}

function log(data) {
  const text = typeof data === "string" ? data : JSON.stringify(data, null, 2);
  output.textContent = text;
  const short = text.length > 160 ? text.slice(0, 157) + "..." : text;
  addActivity(short, text.startsWith("Error") || text.includes("HTTP ") ? "err" : "ok");
}

function addActivity(message, kind = "ok") {
  if (!activityFeed) return;
  const row = document.createElement("div");
  row.className = "activity-item";
  const time = document.createElement("span");
  time.className = "activity-time";
  time.textContent = new Date().toLocaleTimeString();
  const text = document.createElement("span");
  text.textContent = String(message);
  row.append(time, text);
  activityFeed.prepend(row);
  while (activityFeed.children.length > 12) activityFeed.removeChild(activityFeed.lastChild);
  showToast(message, kind);
}

function showToast(message, kind = "ok") {
  if (!toastEl) return;
  toastEl.textContent = message;
  toastEl.classList.remove("hidden", "ok", "err");
  toastEl.classList.add(kind === "err" ? "err" : "ok");
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = setTimeout(() => toastEl.classList.add("hidden"), 3000);
}

function appendTrack(line) {
  trackLog.textContent += (trackLog.textContent ? "\n" : "") + line;
}

function renderParagraph(text) {
  const p = document.createElement("p");
  p.textContent = text;
  return p;
}

function renderResultItem(text) {
  const div = document.createElement("div");
  div.className = "result-item";
  div.textContent = text;
  return div;
}

function saveSession(token, role, actorId) {
  state.token = token || "";
  state.role = role || "";
  state.actorId = actorId == null ? "" : String(actorId);
  sessionStorage.setItem(STORAGE.token, state.token);
  sessionStorage.setItem(STORAGE.role, state.role);
  sessionStorage.setItem(STORAGE.actorId, state.actorId);
  refreshSessionUi();
}

function clearSession() {
  if (state.trackAbort) {
    state.trackAbort.abort();
    state.trackAbort = null;
  }
  trackLog.textContent = "";
  sessionStorage.removeItem(STORAGE.token);
  sessionStorage.removeItem(STORAGE.role);
  sessionStorage.removeItem(STORAGE.actorId);
  state.token = "";
  state.role = "";
  state.actorId = "";
  refreshSessionUi();
}

function refreshSessionUi() {
  const user = state.token
    ? { loggedIn: true, role: state.role, actorId: state.actorId, tokenPreview: state.token.slice(0, 24) + "..." }
    : { loggedIn: false };
  sessionView.textContent = JSON.stringify(user, null, 2);
  setText("statusAuth", state.token ? "Logged in" : "Logged out");
  setText("statusRole", state.role || "-");

  const authCard = document.getElementById("auth");
  authCard.classList.toggle("hidden", !!state.token);

  const allPanels = ["customerPanel", "restaurantPanel", "riderPanel", "adminPanel"];
  allPanels.forEach((id) => document.getElementById(id).classList.add("hidden"));
  if (state.role === "CUSTOMER") document.getElementById("customerPanel").classList.remove("hidden");
  if (state.role === "RESTAURANT") document.getElementById("restaurantPanel").classList.remove("hidden");
  if (state.role === "RIDER") document.getElementById("riderPanel").classList.remove("hidden");
  if (state.role === "ADMIN") document.getElementById("adminPanel").classList.remove("hidden");
  renderDashboardStats();
}

function parseErrorMessage(payload) {
  if (typeof payload === "string") return payload;
  if (payload && typeof payload === "object") {
    if (payload.message) return String(payload.message);
    if (payload.error && payload.error.message) return String(payload.error.message);
  }
  return JSON.stringify(payload);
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
    const message = parseErrorMessage(payload);
    if ((response.status === 401 || response.status === 403) && state.token) {
      clearSession();
      addActivity("Session expired or unauthorized. Please login again.", "err");
    }
    throw new Error("HTTP " + response.status + " - " + message);
  }
  return payload;
}

function updateCartPreview() {
  const countEl = document.getElementById("cartItemsCount");
  const totalEl = document.getElementById("cartEstimatedTotal");
  if (!countEl || !totalEl) return;
  let totalItems = 0;
  let totalAmount = 0;
  for (const menuItem of state.browsedMenu) {
    const qtyInput = document.querySelector(`[data-qty-item-id="${menuItem.id}"]`);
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
  if (!root) return;
  if (!state.browsedRestaurantId) {
    root.replaceChildren(renderParagraph("No restaurant loaded yet."));
    updateCartPreview();
    return;
  }
  if (!state.browsedMenu.length) {
    root.replaceChildren(renderParagraph("No active menu items found for this restaurant."));
    updateCartPreview();
    return;
  }
  const rows = state.browsedMenu.map((item) => {
    const row = document.createElement("div");
    row.className = "menu-item-row";
    row.dataset.itemId = String(item.id);

    const info = document.createElement("div");
    const name = document.createElement("div");
    name.className = "menu-item-name";
    name.textContent = String(item.name ?? "");
    const small = document.createElement("small");
    small.textContent = "Menu Item ID: " + item.id;
    info.append(name, small);

    const priceLabel = document.createElement("label");
    priceLabel.textContent = "Price";
    const priceInput = document.createElement("input");
    priceInput.type = "text";
    priceInput.value = String(item.price ?? "");
    priceInput.disabled = true;
    priceLabel.append(priceInput);

    const qtyLabel = document.createElement("label");
    qtyLabel.textContent = "Qty";
    const qtyInput = document.createElement("input");
    qtyInput.type = "number";
    qtyInput.min = "0";
    qtyInput.value = "0";
    qtyInput.setAttribute("data-qty-item-id", String(item.id));
    qtyLabel.append(qtyInput);

    const button = document.createElement("button");
    button.type = "button";
    button.textContent = "Order 1";
    button.setAttribute("data-order-one-item-id", String(item.id));

    row.append(info, priceLabel, qtyLabel, button);
    return row;
  });
  root.replaceChildren(...rows);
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
  const boxes = stats.map((s) => {
    const box = document.createElement("div");
    box.className = "stat-box";
    const label = document.createElement("span");
    label.textContent = s.label;
    const value = document.createElement("strong");
    value.textContent = s.value;
    box.append(label, value);
    return box;
  });
  root.replaceChildren(...boxes);
}

function renderRestaurantsCatalog() {
  const root = document.getElementById("restaurantsCatalog");
  if (!root) return;
  if (!state.restaurants.length) {
    root.replaceChildren(renderParagraph("No restaurants loaded yet. Click Load Restaurants."));
    renderDashboardStats();
    return;
  }
  const cards = state.restaurants.map((r) => {
    const article = document.createElement("article");
    article.className = "restaurant-card";

    const title = document.createElement("h4");
    title.textContent = String(r.name || "Restaurant");

    const meta = document.createElement("div");
    meta.className = "restaurant-meta";
    meta.textContent = "ID: " + r.id + " | Lat: " + Number(r.lat || 0).toFixed(4) + " | Lng: " + Number(r.lng || 0).toFixed(4);

    const button = document.createElement("button");
    button.type = "button";
    button.textContent = "Use For Order Builder";
    button.setAttribute("data-pick-restaurant-id", String(r.id));

    article.append(title, meta, button);
    return article;
  });
  root.replaceChildren(...cards);
  renderDashboardStats();
}

function renderList(containerId, rows, emptyText) {
  const root = document.getElementById(containerId);
  if (!root) return;
  if (!rows || !rows.length) {
    root.replaceChildren(renderResultItem(emptyText));
    return;
  }
  root.replaceChildren(...rows.map((row) => renderResultItem(String(row))));
}

function renderCustomerOrders(orders) {
  const rows = (orders || []).map((o) => `#${o.id} | ${o.status} | total ${o.total}`);
  renderList("customerOrdersList", rows, "No orders yet.");
}

function renderRestaurantOrders(orders) {
  const rows = (orders || []).map((o) => `#${o.id} | ${o.status} | rider ${o.riderId ?? "-"}`);
  renderList("restaurantOrdersList", rows, "No incoming orders.");
}

function renderRiderOffers(offersPayload) {
  const offers = offersPayload?.offers || [];
  const rows = offers.map((o) => `offer ${o.offer_id} for order ${o.order_id}`);
  renderList("riderOffersList", rows, "No active offers.");
}

function renderAssignedOrder(order) {
  if (!order) {
    renderList("riderAssignedOrder", [], "No order selected yet.");
    return;
  }
  renderList("riderAssignedOrder", [`#${order.id} | ${order.status} | total ${order.total}`], "");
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
    const input = document.querySelector(`[data-qty-item-id="${menuItem.id}"]`);
    if (!input) continue;
    const qty = Number(input.value || 0);
    if (Number.isFinite(qty) && qty > 0) items.push({ menuItemId: menuItem.id, quantity: qty });
  }
  return items;
}

async function submitOrder(restaurantId, items, customKey) {
  roleRequired("CUSTOMER");
  const key = safeIdempotencyKey(customKey);
  const res = await api("/api/orders", {
    method: "POST",
    headers: { "Idempotency-Key": key },
    body: { restaurantId, items }
  });
  addActivity("Order submitted with idempotency key " + key, "ok");
  log({ idempotencyKey: key, order: res });
  await loadMyOrders();
  return res;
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
    try { data = JSON.parse(dataRaw); } catch (err) { }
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
    headers: { Authorization: "Bearer " + state.token, Accept: "text/event-stream" },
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

async function loadMyOrders() {
  roleRequired("CUSTOMER");
  const orders = await api("/api/orders");
  renderCustomerOrders(orders);
  return orders;
}

async function loadIncomingOrders() {
  roleRequired("RESTAURANT");
  const orders = await api("/api/restaurants/orders");
  renderRestaurantOrders(orders);
  return orders;
}

async function loadRiderOffers(riderId) {
  roleRequired("RIDER");
  const offers = await api("/api/riders/" + riderId + "/offers");
  renderRiderOffers(offers);
  return offers;
}

// Auth
document.getElementById("registerForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  await guardBusy(e.target.querySelector("button[type='submit']"), async () => {
    try {
      const f = new FormData(e.target);
      const password = String(f.get("password") || "");
      if (password.length < 4) throw new Error("Password must be at least 4 characters");
      const role = String(f.get("role"));
      const body = {
        email: String(f.get("email") || "").trim(),
        password,
        role,
        name: f.get("name") ? String(f.get("name")).trim() : null,
        lat: f.get("lat") ? Number(f.get("lat")) : null,
        lng: f.get("lng") ? Number(f.get("lng")) : null
      };
      if (role === "RESTAURANT") {
        if (!body.name || !Number.isFinite(body.lat) || !Number.isFinite(body.lng)) {
          throw new Error("Restaurant role requires name, lat and lng");
        }
      }
      const res = await api("/api/auth/register", { method: "POST", body });
      saveSession(res.token, res.role, res.actorId);
      addActivity("Registered and logged in as " + res.role, "ok");
      log(res);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("loginForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  await guardBusy(e.target.querySelector("button[type='submit']"), async () => {
    try {
      const f = new FormData(e.target);
      const email = String(f.get("email") || "").trim();
      const password = String(f.get("password") || "");
      if (!email || !password) throw new Error("Email and password are required");
      const res = await api("/api/auth/login", { method: "POST", body: { email, password } });
      saveSession(res.token, res.role, res.actorId);
      addActivity("Logged in as " + res.role + " (actorId " + res.actorId + ")", "ok");
      log(res);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnLogout").addEventListener("click", () => {
  clearSession();
  addActivity("Logged out", "ok");
  log("Logged out");
});

// Quick actions
document.getElementById("btnCheckHealth").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try { log(await checkHealth()); } catch (err) { log(String(err)); }
  });
});

document.getElementById("btnLoadRestaurants").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try { log(await loadRestaurantsCatalog()); } catch (err) { log(String(err)); }
  });
});

document.getElementById("btnRefreshDashboard").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      await checkHealth();
      await loadRestaurantsCatalog();
      log("Dashboard refreshed");
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("restaurantsCatalog").addEventListener("click", async (e) => {
  try {
    const target = e.target;
    if (!(target instanceof HTMLElement)) return;
    const picked = target.getAttribute("data-pick-restaurant-id");
    if (!picked) return;
    const id = safeNumber(picked, "restaurant id");
    document.getElementById("browseRestaurantId").value = String(id);
    document.querySelector("#createOrderForm [name='restaurantId']").value = String(id);
    if (state.role === "CUSTOMER") await loadRestaurantMenu(id);
    else log({ selectedRestaurantId: id, message: "Login as CUSTOMER to load menu instantly." });
  } catch (err) {
    log(String(err));
  }
});

// Customer
document.getElementById("createOrderForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  await guardBusy(e.target.querySelector("button[type='submit']"), async () => {
    try {
      const f = new FormData(e.target);
      const restaurantId = safeNumber(f.get("restaurantId"), "restaurant id");
      const items = parseJsonOrThrow(String(f.get("items")), "Items");
      await submitOrder(restaurantId, items, f.get("idempotencyKey"));
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnLoadRestaurantMenu").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      const restaurantId = safeNumber(document.getElementById("browseRestaurantId").value, "restaurant id");
      await loadRestaurantMenu(restaurantId);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnQuickOrderSelected").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("CUSTOMER");
      if (!state.browsedRestaurantId) throw new Error("Load a restaurant menu first");
      const items = collectSelectedItems();
      if (!items.length) throw new Error("Select quantity > 0 for at least one menu item");
      const key = document.getElementById("quickOrderIdempotencyKey").value;
      await submitOrder(state.browsedRestaurantId, items, key);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("menuBrowser").addEventListener("click", async (e) => {
  try {
    const target = e.target;
    if (!(target instanceof HTMLElement)) return;
    const oneClickId = target.getAttribute("data-order-one-item-id");
    if (!oneClickId) return;
    if (!state.browsedRestaurantId) throw new Error("Load a restaurant menu first");
    const itemId = safeNumber(oneClickId, "menu item id");
    await submitOrder(state.browsedRestaurantId, [{ menuItemId: itemId, quantity: 1 }], "");
  } catch (err) {
    log(String(err));
  }
});

document.getElementById("menuBrowser").addEventListener("input", (e) => {
  const target = e.target;
  if (!(target instanceof HTMLElement)) return;
  if (target.hasAttribute("data-qty-item-id")) updateCartPreview();
});

document.getElementById("btnMyOrders").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try { log(await loadMyOrders()); } catch (err) { log(String(err)); }
  });
});

document.getElementById("btnOrderDetails").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("CUSTOMER");
      const id = safeNumber(document.getElementById("customerOrderId").value, "order id");
      const order = await api("/api/orders/" + id);
      renderAssignedOrder(order);
      log(order);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnCancelOrder").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("CUSTOMER");
      const id = safeNumber(document.getElementById("customerOrderId").value, "order id");
      if (!confirm("Cancel order #" + id + "?")) return;
      const result = await api("/api/orders/" + id + "/status", { method: "POST", body: { status: "CANCELLED" } });
      await loadMyOrders();
      log(result);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("demoPaymentForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  await guardBusy(e.target.querySelector("button[type='submit']"), async () => {
    try {
      roleRequired(["CUSTOMER", "ADMIN"]);
      const f = new FormData(e.target);
      const body = {
        order_id: safeNumber(f.get("orderId"), "order id"),
        status: String(f.get("status") || "SUCCESS")
      };
      const result = await api("/api/payments/demo", { method: "POST", body });
      await loadMyOrders().catch(() => undefined);
      log(result);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("supportForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  await guardBusy(e.target.querySelector("button[type='submit']"), async () => {
    try {
      roleRequired("CUSTOMER");
      const f = new FormData(e.target);
      const orderIdRaw = String(f.get("orderId") || "").trim();
      const body = { question: String(f.get("question") || "").trim() };
      if (!body.question) throw new Error("Question is required");
      if (orderIdRaw) body.orderId = safeNumber(orderIdRaw, "order id");
      log(await api("/api/support/ask", { method: "POST", body }));
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnStartTrack").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      const id = safeNumber(document.getElementById("trackOrderId").value, "track order id");
      await startTracking(id);
    } catch (err) {
      appendTrack(String(err));
    }
  });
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
  await guardBusy(e.target.querySelector("button[type='submit']"), async () => {
    try {
      roleRequired("RESTAURANT");
      const f = new FormData(e.target);
      const created = await api("/api/restaurants/menu", {
        method: "POST",
        body: { name: String(f.get("name") || "").trim(), price: Number(f.get("price")) }
      });
      log(created);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnIncomingOrders").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try { log(await loadIncomingOrders()); } catch (err) { log(String(err)); }
  });
});

document.getElementById("btnMarkReady").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("RESTAURANT");
      const id = safeNumber(document.getElementById("restaurantOrderId").value, "order id");
      const result = await api("/api/orders/" + id + "/status", { method: "POST", body: { status: "READY" } });
      await loadIncomingOrders();
      log(result);
    } catch (err) {
      log(String(err));
    }
  });
});

// Rider
document.getElementById("locationForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  await guardBusy(e.target.querySelector("button[type='submit']"), async () => {
    try {
      roleRequired("RIDER");
      const f = new FormData(e.target);
      const riderId = riderIdOrSession(String(f.get("riderId") || "").trim());
      await api("/api/riders/" + riderId + "/location", {
        method: "POST",
        body: { lat: Number(f.get("lat")), lng: Number(f.get("lng")) }
      });
      addActivity("Location updated for rider " + riderId, "ok");
      log({ status: "location_updated", riderId });
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnGetOffers").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("RIDER");
      const riderId = riderIdOrSession(document.getElementById("offersRiderId").value.trim());
      const offers = await loadRiderOffers(riderId);
      log(offers);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnAcceptOffer").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("RIDER");
      const riderId = riderIdOrSession(document.getElementById("offersRiderId").value.trim());
      const offerId = safeNumber(document.getElementById("acceptOfferId").value, "offer id");
      const result = await api("/api/riders/" + riderId + "/offers/" + offerId + "/accept", { method: "POST" });
      const order = await api("/api/orders/" + result.order_id);
      renderAssignedOrder(order);
      log({ accepted: result, order });
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnPickedUp").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("RIDER");
      const id = safeNumber(document.getElementById("riderOrderId").value, "order id");
      const result = await api("/api/orders/" + id + "/status", { method: "POST", body: { status: "PICKED_UP" } });
      renderAssignedOrder(result);
      log(result);
    } catch (err) {
      log(String(err));
    }
  });
});

document.getElementById("btnDelivered").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("RIDER");
      const id = safeNumber(document.getElementById("riderOrderId").value, "order id");
      const result = await api("/api/orders/" + id + "/status", { method: "POST", body: { status: "DELIVERED" } });
      renderAssignedOrder(result);
      log(result);
    } catch (err) {
      log(String(err));
    }
  });
});

// Admin
document.getElementById("btnListUsers").addEventListener("click", async (e) => {
  await guardBusy(e.target, async () => {
    try {
      roleRequired("ADMIN");
      log(await api("/api/admin/users"));
    } catch (err) {
      log(String(err));
    }
  });
});

// Dev tools
document.getElementById("evalForm").addEventListener("submit", async (e) => {
  e.preventDefault();
  await guardBusy(e.target.querySelector("button[type='submit']"), async () => {
    try {
      const f = new FormData(e.target);
      const payload = parseJsonOrThrow(String(f.get("payload")), "Eval payload");
      log(await api("/api/eval/actors", { method: "POST", body: payload }));
    } catch (err) {
      log(String(err));
    }
  });
});

refreshSessionUi();
renderMenuBrowser();
renderRestaurantsCatalog();
renderAssignedOrder(null);
checkHealth().catch((err) => log("Health check failed: " + err));
loadRestaurantsCatalog().catch((err) => log("Restaurant load failed: " + err));
addActivity("Frontend loaded. Register or login to unlock role dashboards.", "ok");
log("Frontend ready. Login to continue.");
