const $ = (s) => document.querySelector(s),
  main = $("main"),
  nav = $("nav"),
  modal = $("dialog");
const esc = (s) =>
  String(s)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
const money = (n) =>
  new Intl.NumberFormat("en-IN", { style: "currency", currency: "INR" }).format(
    n / 100,
  );
const today = () => new Date(Date.now() + 19800000).toISOString().slice(0, 10);
const shopId = new URLSearchParams(location.search).get("temple");
let account,
  base,
  items = [],
  tab = "Orders",
  page = 1,
  filters = {},
  day = today(),
  cart = {};
async function api(url, body, method = body ? "POST" : "GET") {
  const res = await fetch(url, {
    method,
    headers: { "Content-Type": "application/json", "X-Prasadam": "1" },
    body: body ? JSON.stringify(body) : undefined,
  });
  const data = await res.text();
  const value = data ? JSON.parse(data) : {};
  if (!res.ok) throw Error(value.error || "Request failed");
  return value;
}
function message(error) {
  const el = modal.open ? $("dialog [role=alert]") : $("aside");
  el.textContent = error.message;
  el.hidden = false;
  clearTimeout(el.timer);
  el.timer = setTimeout(() => (el.hidden = true), 5000);
}
function popup(title, html) {
  modal.innerHTML = `<div class="row"><h2>${title}</h2><button class="plain" data-do="close" aria-label="Close">✕</button></div><p role="alert" hidden></p>${html}`;
  if (!modal.open) modal.showModal();
}
function field(label, name, type = "text", attrs = "") {
  return `<label>${label}<input name="${name}" type="${type}" ${attrs}></label>`;
}
function landing() {
  nav.innerHTML =
    '<button class="plain" data-do="login">Sign in</button><button class="primary" data-do="join">Get started</button>';
  const features = [
    [
      "M4 3h16v18H4zM7 8h10M7 12h10M7 16h6",
      "Online pre-orders",
      "Share a dedicated ordering page with devotees.",
    ],
    [
      "M2 10h20q-2 10-10 10T2 10ZM7 7Q4 5 7 2M12 7Q9 5 12 2M17 7Q14 5 17 2",
      "Daily preparation",
      "Set quantity limits for every offering and pickup date.",
    ],
    [
      "M3 3v18h18M8 17v-6M13 17V4M18 17V8",
      "Daily collections",
      "Reconcile sales down to the paisa, with cancellations excluded.",
    ],
  ];
  main.innerHTML = `<section class="hero"><div><span class="eyebrow">✦ &nbsp; For temple boards</span>
 <h1>Prasadam orders,<br><em>made simple.</em></h1>
 <p>Take pre-orders, plan daily offerings and manage counter collections in one place.</p>
 <div class="actions"><button class="primary" data-do="join">Register your temple &nbsp; →</button><a class="btn" href="/?temple=demo">Preview ordering</a></div></div>
 <img src="/temple.svg" alt="Kerala temple by a pond at sunset"></section>
 <div class="grid">${features.map(([path, title, text]) => `<section class="panel feature"><svg viewBox="0 0 24 24"><path d="${path}"/></svg><h3>${title}</h3><p>${text}</p></section>`).join("")}</div>`;
}
function auth(join) {
  popup(
    join ? "Register temple" : "Welcome back",
    `<form id="auth">${join ? field("Temple name", "name", "text", 'required maxlength="100"') : ""}
 ${field("Staff email", "email", "email", "required")}${field("Password · 10+ characters", "password", "password", 'required minlength="10" maxlength="128"')}
 <button class="primary wide">${join ? "Create workspace" : "Sign in"}</button></form>
 <button class="plain wide" data-do="${join ? "login" : "join"}">${join ? "Already registered? Sign in" : "Register a new temple"}</button>`,
  );
}
async function start() {
  if (shopId) {
    const demo = shopId === "demo";
    account = demo
      ? { name: "Sree Dharma Temple" }
      : await api("/public/" + encodeURIComponent(shopId));
    base = "/temples/" + account.id;
    items = demo
      ? ["Aravana", "Appam", "Payasam"].map((name, i) => ({
          name,
          id: i + 1,
          price_paise: [10000, 5000, 8000][i],
          active: true,
        }))
      : await api(base + "/items");
    nav.innerHTML = demo
      ? '<button data-do="join">Register your temple</button>'
      : "<small>Devotee pre-order</small>";
    return shop(demo);
  }
  account = await api("/session");
  if (!account.id) return landing();
  base = "/temples/" + account.id;
  nav.innerHTML =
    '<button data-do="share">Share order link</button><button data-do="logout" class="plain">Sign out</button>';
  await dashboard();
}
function title(sub) {
  return `<div class="top"><span class="eyebrow">${sub}</span><h1>${esc(account.name)}</h1></div>`;
}
async function dashboard() {
  main.innerHTML =
    title("Temple workspace") +
    `<nav class="tabs">${["Orders", "Offerings", "Collections"].map((x) => `<button data-do="tab" data-id="${x}" class="plain ${tab === x ? "selected" : ""}">${x}</button>`).join("")}</nav><section id="content">Loading…</section>`;
  const content = $("#content");
  if (tab === "Offerings") {
    items = await api(base + "/items");
    content.innerHTML = `<div class="row"><h2>Offerings</h2><button class="primary" data-do="edit">+ Add offering</button></div><div class="grid">${items.map((i) => `<div class="panel"><span class="tag ${i.active ? "" : "muted"}">${i.active ? "Active" : "Inactive"}</span><h3>${esc(i.name)}</h3><p>${money(i.price_paise)} · ${i.daily_limit ?? "Unlimited"} per day</p><button data-do="edit" data-id="${i.id}">Edit</button></div>`).join("") || "<p>Add your first offering to open pre-orders.</p>"}</div>`;
  } else if (tab === "Collections") {
    const r = await api(base + "/collection?date=" + day);
    items = await api(base + "/items");
    content.innerHTML = `<div class="row"><h2>Daily collections</h2><label>Placement date (IST)<input id="day" type="date" value="${day}"></label></div><div class="panel summary"><small>Confirmed sales</small><div class="amount">${money(r.total_paise)}</div></div><div class="panel">${r.items.map((l) => `<div class="row line"><b>${esc(items.find((i) => i.id === l.item_id)?.name)}</b><span>${l.quantity} units</span>${money(l.total_paise)}</div>`).join("") || "No confirmed sales on this date."}</div>`;
  } else {
    const rows = await api(
      base + "/orders?" + new URLSearchParams({ ...filters, page, size: 10 }),
    );
    content.innerHTML = `<div class="row"><h2>Counter orders</h2><a class="btn primary" href="/?temple=${account.id}">+ New order</a></div>
   <form id="filters" class="actions filters"><input aria-label="Phone" name="phone" placeholder="10-digit phone" pattern="[0-9]{10}" value="${filters.phone || ""}"><input aria-label="Collection date" name="collectionDate" type="date" value="${filters.collectionDate || ""}"><select aria-label="Status" name="status"><option value="">All statuses</option><option>CONFIRMED</option><option>CANCELLED</option></select><button>Search</button><button type="button" class="plain" data-do="reset">Clear</button></form>
   <div class="panel">${rows.map((o) => `<div class="row line"><div><b>${esc(o.name)}</b><br><small>${o.phone}</small></div><div>${esc(o.counter)}<br><small>Pickup · ${o.collection_date}</small></div><span class="tag ${o.status === "CANCELLED" ? "muted" : ""}">${o.status}</span><b>${money(o.total_paise)}</b><button data-do="view" data-id="${o.id}">View</button></div>`).join("") || '<div class="empty">No matching orders. <button data-do="tab" data-id="Offerings">Manage offerings</button></div>'}</div>
   <div class="row top"><button data-do="prev" ${page === 1 ? "disabled" : ""}>Previous</button> Page ${page}<button data-do="next" ${rows.length < 10 ? "disabled" : ""}>Next</button></div>`;
    content.querySelector("select").value = filters.status || "";
  }
}
function shop(demo) {
  main.innerHTML =
    title(demo ? "Ordering preview · Sample temple" : "Reserve prasadam") +
    `<div class="shop"><section class="panel"><h2>Choose offerings</h2>${
      items
        .filter((i) => i.active)
        .map(
          (i) =>
            `<div class="row line"><div><h3>${esc(i.name)}</h3>${money(i.price_paise)}</div><div class="actions step"><button data-do="less" data-id="${i.id}" aria-label="Remove one">−</button><b id="qty${i.id}">0</b><button data-do="more" data-id="${i.id}" aria-label="Add one">+</button></div></div>`,
        )
        .join("") || "<p>No offerings available.</p>"
    }</section>
 <form class="panel" id="order"><h2>Collection details</h2>
 ${field("Devotee name", "name", "text", 'maxlength="100" required')}
 ${field("Phone number", "phone", "tel", 'pattern="[0-9]{10}" placeholder="10 digits" required')}
 ${field("Collection date", "collectionDate", "date", `required min="${today()}" value="${today()}"`)}
 ${field("Counter", "counter", "text", 'required maxlength="100" placeholder="e.g. Pamba"')}
 <div class="row line"><b>Total</b><b id="total">${money(0)}</b></div>
 <small>${demo ? "Preview only. Use sample details." : "Payment is arranged separately with the temple."}</small>
 <button class="primary wide">${demo ? "Preview confirmation" : "Place order"}</button></form></div>`;
}
function edit(id) {
  const i = items.find((x) => x.id == id);
  popup(
    i ? "Edit offering" : "Add offering",
    `<form id="item" data-id="${id || ""}">
 ${field("Offering name", "name", "text", `required maxlength="100" value="${esc(i?.name || "")}"`)}
 ${field("Price (₹)", "price", "number", `required step="0.01" min="0.01" max="1000000" value="${i ? i.price_paise / 100 : ""}"`)}
 ${field("Daily limit", "limit", "number", `placeholder="Unlimited" min="0" value="${i?.daily_limit ?? ""}"`)}
 <input style="width:auto" id="active" name="active" type="checkbox" ${!i || i.active ? "checked" : ""}> Active
 <button class="wide primary">Save offering</button></form>`,
  );
}
async function action(op, id) {
  switch (op) {
    case "close":
      return modal.close();
    case "join":
    case "login":
      return auth(op === "join");
    case "logout":
      await api("/session", null, "DELETE");
      return location.assign("/");
    case "share": {
      const link = location.origin + "/?temple=" + account.id;
      popup(
        "Share order link",
        `<p>Send this public link to devotees.</p><input readonly value="${link}"><a class="btn primary wide" href="${link}">Open ordering page</a>`,
      );
      return $("dialog input").select();
    }
    case "more":
    case "less":
      cart[id] = Math.max(
        0,
        Math.min(10000, (cart[id] || 0) + (op === "more" ? 1 : -1)),
      );
      $("#qty" + id).textContent = cart[id];
      $("#total").textContent = money(
        items.reduce((sum, i) => sum + i.price_paise * (cart[i.id] || 0), 0),
      );
      return;
    case "edit":
      return edit(id);
    case "view": {
      const o = await api(base + "/orders/" + id);
      items = await api(base + "/items");
      return popup(
        "Order details",
        `<small>${id}</small><p>${esc(o.name)} · ${o.phone}<br>${esc(o.counter)} · ${o.collection_date}</p>${o.lines.map((l) => `<div class="row line">${esc(items.find((i) => i.id === l.item_id)?.name)} × ${l.quantity}<b>${money(l.price_paise * l.quantity)}</b></div>`).join("")}<b>Total ${money(o.total_paise)}</b>${o.status === "CONFIRMED" ? `<button class="wide warn" data-do="cancel" data-id="${id}">Cancel order</button>` : " · Cancelled"}`,
      );
    }
    case "cancel":
      if (!confirm("Cancel this order and release its stock?")) return;
      await api(base + "/orders/" + id + "/cancel", {});
      modal.close();
      break;
    case "tab":
      tab = id;
      break;
    case "reset":
      filters = {};
      page = 1;
      break;
    case "next":
      page++;
      break;
    case "prev":
      page--;
      break;
  }
  await dashboard();
}
async function submit(form) {
  const data = Object.fromEntries(new FormData(form));
  if (form.id === "auth") {
    await api("/session", data);
    location.assign("/");
  } else if (form.id === "item") {
    const id = form.dataset.id;
    await api(
      base + "/items" + (id ? "/" + id : ""),
      {
        name: data.name,
        pricePaise: Math.round(data.price * 100),
        dailyLimit: data.limit === "" ? null : Number(data.limit),
        active: !!data.active,
      },
      id ? "PUT" : "POST",
    );
    modal.close();
    await dashboard();
  } else if (form.id === "filters") {
    filters = Object.fromEntries(Object.entries(data).filter(([, v]) => v));
    page = 1;
    await dashboard();
  } else if (form.id === "order") {
    data.lines = items
      .filter((i) => cart[i.id])
      .map((i) => ({ itemId: i.id, quantity: cart[i.id] }));
    if (!data.lines.length) throw Error("Choose at least one offering");
    const demo = shopId === "demo";
    const order = demo
      ? {
          id: "Sample only",
          total_paise: items.reduce(
            (s, i) => s + i.price_paise * (cart[i.id] || 0),
            0,
          ),
        }
      : await api(base + "/orders", data);
    popup(
      demo ? "Sample confirmation" : "Order confirmed",
      `<p>Save this reference for pickup.</p><b>${order.id}</b><p>${esc(data.counter)} · ${data.collectionDate}</p><h3>${money(order.total_paise)}</h3><button data-do="close" class="primary wide">Done</button>`,
    );
    cart = {};
    shop(demo);
  }
}
document.onclick = (e) => {
  const btn = e.target.closest("[data-do]");
  if (btn) action(btn.dataset.do, btn.dataset.id).catch(message);
};
document.onsubmit = (e) => {
  e.preventDefault();
  const b = e.submitter;
  if (b) b.disabled = true;
  submit(e.target)
    .catch(message)
    .finally(() => {
      if (b) b.disabled = false;
    });
};
document.onchange = (e) => {
  if (e.target.id === "day" && e.target.value) {
    day = e.target.value;
    dashboard().catch(message);
  }
};
start().catch(message);
