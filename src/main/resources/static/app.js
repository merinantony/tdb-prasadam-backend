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
  if (!res.ok) {
    if (value.error?.startsWith("Slot full") && $("#slotHelp"))
      loadSlots().catch(message);
    throw Error(value.error || "Request failed");
  }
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
    '<button class="plain" data-do="login">Sign in</button><button class="primary" data-do="signup">Create account</button>';
  main.innerHTML = `<section class="hero"><div><span class="eyebrow">✦ &nbsp; Temple pre-orders</span>
 <h1>Prasadam for<br><em>your pilgrimage.</em></h1>
 <p>Choose a temple, select your offerings and plan your counter pickup.</p>
 ${picker()}
 <a id="openShop" class="btn primary wide" href="/?temple=demo">Preview offerings &nbsp; →</a>
 <small>Temple staff? <button class="plain" data-do="join">Register your temple</button></small></div>
 <img src="/images/ayyappa-v1-736.webp" srcset="/images/ayyappa-v1-400.webp 400w, /images/ayyappa-v1-736.webp 736w" sizes="(max-width:760px) 88vw, 485px" fetchpriority="high" alt="Lord Ayyappa on the steps of Sabarimala"></section>`;
}
const previews = new Map([
  ["demo", ["Sabarimala", ["Aravana", "Appam"], [10000, 5000]]],
  ["guruvayur", ["Guruvayur", ["Palpayasam", "Appam"], [9000, 4000]]],
  ["ambalappuzha", ["Ambalappuzha", ["Palpayasam"], [8000]]],
]);
let directory = [];
function picker() {
  const options = [...previews].map(([id, [name]]) => ({
    id,
    name: name + " · Preview",
  }));
  options.unshift(
    ...directory
      .slice()
      .sort(
        (a, b) =>
          Number(b.name.toLowerCase() === "sabarimala") -
          Number(a.name.toLowerCase() === "sabarimala"),
      ),
  );
  if (shopId && !options.some((x) => String(x.id) === shopId))
    options.push(account);
  return `<label class="picker">Choose temple<select id="temple">${options.map((o) => `<option value="${o.id}" ${String(o.id) === (shopId || "demo") ? "selected" : ""}>${esc(o.name)}${o.locality ? " · " + esc(o.locality) : ""}</option>`).join("")}</select></label>`;
}
function auth(join, separate = false) {
  popup(
    join ? "Add staff & temple" : "Welcome back",
    `<form id="auth" data-separate="${separate}">
${join ? field("Staff full name", "staffName", "text", 'required maxlength="100"') : ""}
 ${field("Staff email", "email", "email", "required")}${field("Password · 10+ characters", "password", "password", 'required minlength="10" maxlength="128"')}
 ${
   join
     ? `<fieldset><legend>Add temple</legend>
 ${field("Temple name", "name", "text", 'required maxlength="100"')}
 ${field("Locality and district", "locality", "text", 'required maxlength="100" placeholder="Pamba, Pathanamthitta"')}
 <small>One primary staff account per temple. Use a separate email for each account.</small></fieldset>`
     : ""
 }
 ${join ? '<label class="actions"><input type="checkbox" name="listed" style="width:auto"> List this temple in the public dropdown</label>' : ""}
 <button class="primary wide">${join ? "Create staff & temple" : "Sign in"}</button></form>
 <button class="plain wide" data-do="${join ? "login" : "join"}">${join ? "Already registered? Sign in" : "Register a new temple"}</button>`,
  );
}
async function start() {
  viewer = await api("/session");
  if (viewer.role === "SUPER") return management();
  if (!shopId && viewer.role === "DEVOTEE") return pilgrim();
  if (shopId && !previews.has(shopId) && !viewer.role && !viewer.id) {
    directory = await api("/public");
    landing();
    return access();
  }

  if (shopId) {
    directory = await api("/public");
    const demo = previews.has(shopId);
    account = demo
      ? { name: previews.get(shopId)[0] }
      : await api("/public/" + encodeURIComponent(shopId));
    base = "/temples/" + account.id;
    items = demo
      ? previews.get(shopId)[1].map((name, i) => ({
          name,
          id: i + 1,
          price_paise: previews.get(shopId)[2][i],
          active: true,
        }))
      : await api(base + "/items");
    nav.innerHTML = demo
      ? '<button data-do="join">Register your temple</button>'
      : "<small>Devotee pre-order</small>";
    return shop(demo);
  }
  account = viewer;
  if (!account.id) {
    directory = await api("/public");
    landing();
    $("#temple").dispatchEvent(new Event("change", { bubbles: true }));
    return;
  }
  base = "/temples/" + account.id;
  portalNav();
  await dashboard();
  if (new URLSearchParams(location.search).has("addTemple")) auth(true, true);
}
function title(sub) {
  return `<div class="top"><span class="eyebrow">${sub}</span><h1>${esc(account.name)}</h1></div>`;
}
async function dashboard() {
  main.innerHTML =
    (!viewer.role && !account.staffName
      ? '<button data-do="profile">Complete staff details</button>'
      : "") +
    title(
      viewer.role === "STAFF"
        ? "Staff · " + esc(viewer.templeName)
        : "Temple workspace",
    ) +
    `<p>${esc(account.staffName || account.name)} · ${esc(account.locality || account.templeName || "Locality pending")} · ID ${account.id}</p>` +
    `<nav class="tabs">${(viewer.role === "STAFF" ? ["Orders", "Offerings"] : ["Orders", "Offerings", "Collections"]).map((x) => `<button data-do="tab" data-id="${x}" class="plain ${tab === x ? "selected" : ""}">${x}</button>`).join("")}</nav><section id="content">Loading…</section>`;
  const content = $("#content");
  if (tab === "Offerings") {
    items = await api(base + "/items");
    content.innerHTML = `<div class="row"><h2>Offerings</h2><button class="primary" data-do="edit">+ Add offering</button></div><div class="grid">${items.map((i) => `<div class="panel"><span class="tag ${i.active ? "" : "muted"}">${i.active ? "Active" : "Inactive"}</span><h3>${esc(i.name)}</h3><p>${money(i.price_paise)} · ${i.daily_limit ?? "Unlimited"} per day</p><button data-do="edit" data-id="${i.id}">Edit</button> <button class="warn" data-do="delete" data-id="${i.id}">Delete</button></div>`).join("") || "<p>Add your first offering to open pre-orders.</p>"}</div>`;
  } else if (tab === "Collections") {
    const r = await api(base + "/collection?date=" + day);
    content.innerHTML = `<div class="row"><h2>Daily collections</h2><label>Placement date (IST)<input id="day" type="date" value="${day}"></label></div><div class="panel summary"><small>Confirmed order value · includes unpaid bookings</small><div class="amount">${money(r.total_paise)}</div></div><div class="panel">${r.items.map((l) => `<div class="row line"><b>${esc(l.item_name)}</b><span>${l.quantity} units</span>${money(l.total_paise)}</div>`).join("") || "No confirmed sales on this date."}</div>`;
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
    picker() +
    title(demo ? "Preview · Sample prices only" : "Reserve prasadam") +
    `<div class="shop"><section class="panel">${shopId === "demo" ? '<img class="food" src="/images/prasadam-v1-736.webp" srcset="/images/prasadam-v1-400.webp 400w, /images/prasadam-v1-736.webp 736w" sizes="(max-width:760px) 85vw, 550px" alt="Aravana and Appam served on a banana leaf">' : ""}<h2>Choose offerings</h2>${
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
 ${demo ? "" : '<label>Pickup slot<select name="pickup" required></select></label><small id="slotHelp"></small><label>Payment<select name="payment" required></select></label>'}
 <div class="row line"><b>Total</b><b id="total">${money(0)}</b></div>
 <small>${demo ? "Preview only. Use sample details." : "One booking admits one person."}</small>
 <button class="primary wide">${demo ? "Preview confirmation" : "Place order"}</button></form></div>`;
  if (!demo) {
    if (viewer.role === "DEVOTEE") {
      for (const key of ["name", "phone"]) {
        const input = $("#order [name=" + key + "]");
        input.value = viewer[key];
        input.readOnly = true;
      }
      nav.innerHTML = '<a class="btn" href="/">My bookings</a>' + logout;
    }
    loadSlots().catch(message);
  }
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
    case "profile":
      return popup(
        "Complete staff details",
        `<form id="profile"><p>${esc(account.name)}</p>${field("Staff full name", "staffName", "text", "required maxlength=100")}${field("Locality and district", "locality", "text", "required maxlength=100")}<button class="primary wide">Save</button></form>`,
      );
    case "join":
      return auth(true);
    case "login":
      return access();
    case "signup":
      return access(true);
    case "staff":
      return access(false, true);
    case "manage":
      return management();
    case "upi":
      return popup(
        "Temple UPI",
        '<form id="upi">' +
          field("Verified payee UPI ID", "upi", "text", "required") +
          '<button class="primary wide">Save</button></form>',
      );
    case "inspect":
      return verify(id);
    case "verify":
      return checkToken();
    case "pay":
    case "collect": {
      const [token, order] = id.split("/");
      if (
        !confirm(
          op === "pay"
            ? "Have you verified receipt of the full amount?"
            : "Hand over this order now?",
        )
      )
        return;
      await api(base + "/tokens/" + token + "/" + op + "?order=" + order, {});
      return verify(token);
    }
    case "back":
    case "forward":
      ledgerPage += op === "back" ? -1 : 1;
      return ledger();
    case "listing": {
      const [t, v] = id.split("/");
      await api("/management/listing/" + t + "?listed=" + v, {});
      return management();
    }
    case "ticket":
      return ticket(tickets.find((x) => x.id === id));
    case "delete":
      if (confirm("Remove this offering from the catalog?")) {
        await api(base + "/items/" + id, null, "DELETE");
        await dashboard();
      }
      return;
    case "logout":
      sessionStorage.removeItem("field");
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
        `<small>${id}</small><p>${esc(o.name)} · ${o.phone}</p>${dates(o)}<button class="wide" data-do="inspect" data-id="${o.token}">Token #${o.token} · ${o.payment}</button>${o.lines.map((l) => `<div class="row line">${esc(l.item_name)} × ${l.quantity}<b>${money(l.price_paise * l.quantity)}</b></div>`).join("")}<b>Total ${money(o.total_paise)}</b>${o.collected ? " · Collected" : o.status === "CONFIRMED" ? `<button class="wide warn" data-do="cancel" data-id="${id}">Cancel order</button>` : " · Cancelled"}`,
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
  if (form.id === "choose") return location.assign("/?temple=" + data.templeId);
  if (form.id === "verify") return verify(data.code);
  if (form.id === "reference") {
    await api("/bookings/" + form.dataset.id + "/reference", data);
    return location.assign("/");
  }
  if (form.id === "upi" || form.id === "newStaff") {
    await api(base + (form.id === "upi" ? "/payee" : "/staff"), data);
    modal.close();
    ledgerName = "Staff";
    ledgerPage = 1;
    return management();
  }
  if (["signin", "signup"].includes(form.id)) {
    if (data.role === "ADMIN")
      await api("/session", { email: data.email, password: data.password });
    else await api(form.id === "signup" ? "/devotees" : "/access", data);
    return location.reload();
  }
  if (form.id === "profile") {
    await api("/profile", data);
    location.assign("/");
    return;
  }
  if (form.id === "auth") {
    data.listed = !!data.listed;
    if (form.dataset.separate === "true") {
      const created = await api("/registrations", data);
      popup(
        "Temple added",
        `<p>${esc(created.name)} · ${esc(created.locality)}</p><p>Staff: ${esc(data.staffName)}<br>Account ID: ${created.id}</p><p>Your current session is unchanged. The new staff member can sign in with their own email.</p><button class="primary wide" data-do="close">Done</button>`,
      );
      history.replaceState(null, "", "/");
      return;
    }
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
    const demo = previews.has(shopId);
    const order = demo
      ? {
          id: "Sample only",
          total_paise: items.reduce(
            (s, i) => s + i.price_paise * (cart[i.id] || 0),
            0,
          ),
        }
      : await api(base + "/orders", data);
    if (!demo && viewer.role === "DEVOTEE") {
      cart = {};
      shop(false);
      return ticket(order);
    }
    popup(
      demo ? "Sample confirmation" : "Order confirmed",
      `<p>Token #${order.token || "Preview"} · ${order.pickup || ""}</p><b>${order.id}</b><p>${esc(data.counter)} · ${data.collectionDate}</p><h3>${money(order.total_paise)}</h3><button data-do="close" class="primary wide">Done</button>`,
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
  if (e.target.id === "ledger") {
    ledgerName = e.target.value;
    ledgerPage = 1;
    return ledger().catch(message);
  }
  if (e.target.id === "scope") {
    filterTemple = e.target.value;
    ledgerPage = 1;
    return management().catch(message);
  }
  if (e.target.name === "collectionDate" && $("[name=pickup]"))
    return loadSlots().catch(message);
  if (e.target.id === "temple") {
    const id = e.target.value;
    const link = "/?temple=" + encodeURIComponent(id);
    if (shopId) return location.assign(link);
    $("#openShop").href = link;
    $("#openShop").textContent = previews.has(id)
      ? "Preview offerings →"
      : "View offerings →";
    return;
  }
  if (e.target.id === "day" && e.target.value) {
    day = e.target.value;
    dashboard().catch(message);
  }
};
start().catch(message);
