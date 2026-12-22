const $ = (id) => document.getElementById(id);
const params = new URLSearchParams(location.search),
  stall = params.get("stall"),
  parcel = params.get("parcel");
const esc = (s) =>
  String(s ?? "")
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll('"', "&quot;");
const rupees = (v) => "₹" + (v / 100).toFixed(2);
const tabs = [
  "Vendors",
  "Field checks",
  "Stores",
  "Forecast",
  "Queues",
  "Postal",
  "Team",
];
let tab = parcel ? "Postal" : tabs[0],
  data,
  user,
  root,
  db;
function note(s) {
  $("notice").textContent = s;
}
async function request(path, body) {
  const r = await fetch(
    path,
    body
      ? {
          method: "POST",
          headers: { "Content-Type": "application/json", "X-Prasadam": "1" },
          body: JSON.stringify(body),
        }
      : {},
  );
  const result = await r.json();
  if (!r.ok) throw Error(result.error || "Request failed");
  return result;
}
function field(name, label, type = "text", value = "") {
  const input = Array.isArray(type)
    ? `<select required name="${name}"><option value="">Select…</option>${type
        .map((x) => {
          const [v, l] = Array.isArray(x) ? x : [x, x];
          return `<option value="${esc(v)}">${esc(l)}</option>`;
        })
        .join("")}</select>`
    : `<input name="${name}" type="${type}" value="${esc(value)}" ${type === "file" ? 'accept="image/*"' : type === "number" ? 'min="0" step="1"' : 'maxlength="120"'} ${["tracking", "receipt"].includes(name) ? "" : "required"}>`;
  return `<label>${input.includes("checkbox") ? input + label : label + input}</label>`;
}
const num = (k, l) => field(k, l, "number");
const proof = field("photo", "Photo evidence", "file"),
  officer = field("officer", "Signed by");
function form(kind, title, inputs, button = "Save") {
  return `<details ${["REPORT", "QUEUE", "POST"].includes(kind) ? "open" : ""}><summary>${title}</summary><form data-kind="${kind}">${inputs}<button class="primary wide">${button}</button></form></details>`;
}
const entry = (title, body) =>
  `<div class="entry"><b>${esc(title)}</b><div>${body}</div></div>`;
const qr = (id, isParcel = false) =>
  `<details><summary>Show QR code</summary><a href="/ops.html?${isParcel ? "parcel" : "stall"}=${id}">Open link</a><img loading="lazy" width="210" height="210" alt="QR code" src="/code?id=${id}&parcel=${isParcel}"></details>`;
const price = (r) => entry(r.sku, `${rupees(r.paise)} · ${r.grams} g`);
const amounts =
  num("paise", "Amount paid in paise (₹1 = 100)") +
  num("grams", "Weight received (g)");
async function card() {
  const c = await request("/stalls/" + stall);
  $("title").textContent = c.name;
  $("scope").textContent = c.zone + " · Licence " + c.licence;
  $("work").innerHTML =
    `<section class="panel"><span class="tag ${esc(c.rating)}">Hygiene · ${esc(c.rating)}</span><h2>Rate card</h2><small>Local entries · Not verified by TDB</small>${c.rates.map(price).join("") || "<p>No rates listed.</p>"}</section>
 <section class="panel">${form(
   "REPORT",
   "Report overcharge or short weight",
   field(
     "sku",
     "Item",
     c.rates.map((r) => r.sku),
   ) +
     amounts +
     field("receipt", "Receipt or stall photo (optional)", "file") +
     field("locate", "Include GPS if available", "checkbox").replace(
       "required",
       "",
     ),
   "Send to zone desk",
 )}</section>`;
}
function render() {
  const available = user.duty
    ? [user.duty === "INSPECTOR" ? "Field checks" : "Queues"]
    : tabs;
  if (!available.includes(tab)) tab = available[0];
  $("tabs").innerHTML = available
    .map(
      (t) =>
        `<button class="plain ${tab === t ? "selected" : ""}" data-tab="${t}">${t}</button>`,
    )
    .join("");
  $("title").textContent = tab;
  const vendor = field(
    "vendor",
    "Stall",
    data.vendors.map((v) => [v.id, v.name + " · " + v.zone]),
  );
  const zone = field("zone", "Zone"),
    material = field("material", "Material");
  let forms = "",
    list = "",
    kinds = [];
  if (tab === "Vendors") {
    forms =
      form(
        "VENDOR",
        "Register stall",
        field("name", "Stall name") + field("licence", "Licence ID") + zone,
      ) +
      form(
        "RATE",
        "Set zone rate",
        zone +
          field("sku", "Item") +
          num("paise", "Price (paise)") +
          num("grams", "Serving weight (g)"),
      ) +
      form(
        "BILL",
        "Record counter bill",
        vendor + field("sku", "Item") + amounts,
      );
    list =
      "<h3>Licensed stalls</h3>" +
      data.vendors
        .map((v) => entry(v.name, esc(v.zone + " · " + v.licence) + qr(v.id)))
        .join("") +
      "<h3>Zone rates</h3>" +
      data.rates
        .map((r) => price({ ...r, sku: r.zone + " · " + r.sku }))
        .join("");
    kinds = ["GRIEVANCE", "BILL", "RATE", "VENDOR"];
  } else if (tab === "Field checks") {
    forms =
      form(
        "OPEN",
        "Opening checklist",
        vendor +
          ["prep", "storage", "clothing", "waste"]
            .map((k, i) =>
              field(
                k,
                [
                  "Clean preparation area",
                  "Safe storage",
                  "Gloves and head covers",
                  "Waste cleared",
                ][i],
                "checkbox",
              ),
            )
            .join("") +
          officer +
          proof,
        "Confirm with GPS",
      ) +
      form(
        "INSPECTION",
        "Log inspection",
        vendor +
          field("grade", "Rating", ["Green", "Amber", "Red"]) +
          field("note", "Findings / notice") +
          num("fine", "Proposed fine (paise)") +
          officer +
          proof,
      ) +
      form(
        "MAINTENANCE",
        "Sign off maintenance",
        field("task", "Task and site") +
          num("days", "Repeat after days") +
          officer +
          proof,
      );
    list =
      "<h3>Field notebook</h3><p>Inspection entries and queue updates can be saved offline after opening this page. Keep this device signed in to sync. Fines are proposals only.</p>";
    const cases = data.casework?.cases || [];
    if (!user.duty) {
      list +=
        "<h3>Open cases</h3>" +
        cases
          .map((c) =>
            entry(
              c.state +
                " · " +
                (data.vendors.find((v) => v.id === c.subject)?.name ||
                  c.subject),
              esc(c.details) + "<br>" + esc(c.note) + "<br>" + c.ticket,
            ),
          )
          .join("");
      if (cases.length)
        forms += form(
          "FOLLOWUP",
          "Update case",
          field(
            "reference",
            "Case",
            cases.map((c) => c.ticket),
          ) +
            field("state", "Status", [
              "ASSIGNED",
              "NOTICE DRAFTED",
              "UNDER REVIEW",
              "CLOSED",
            ]) +
            field("note", "Assignee or action taken"),
        );
      list +=
        "<h3>Maintenance due</h3>" +
        (data.casework?.upkeep || [])
          .map((u) => entry(u.task, esc(u.due)))
          .join("");
    }
    kinds = ["OPEN", "INSPECTION", "MAINTENANCE", "GRIEVANCE", "FOLLOWUP"];
  } else if (tab === "Stores") {
    forms =
      form(
        "LOT",
        "Receive lot",
        material +
          field("supplier", "Supplier") +
          field("warehouse", "Warehouse", ["FOOD", "CHEMICAL"]) +
          field("expiry", "Expiry", "date") +
          num("grams", "Weight (g)"),
      ) +
      form(
        "LAB",
        "Lab decision",
        field(
          "lot",
          "Pending lot",
          data.lots
            .filter((l) => l.quality === "PENDING")
            .map((l) => [l.id, l.material + " · " + l.id]),
        ) + field("quality", "Result", ["APPROVED", "FAILED"]),
      ) +
      form(
        "ISSUE",
        "Issue by earliest expiry",
        field("batch", "Production batch ID") +
          field("product", "Product") +
          material +
          num("grams", "Required grams"),
      );
    list =
      "<h3>Stock ledger</h3>" +
      data.lots
        .map((l) =>
          entry(
            l.material + " · " + l.remaining + " / " + l.received + " g",
            esc(
              [l.warehouse, l.quality, l.supplier, l.expiry, l.id].join(" · "),
            ),
          ),
        )
        .join("") +
      "<h3>Batch trace</h3>" +
      data.issues
        .map((i) =>
          entry(i.product + " · " + i.batch, esc(i.grams + " g from " + i.lot)),
        )
        .join("");
    kinds = ["LOT", "LAB", "ISSUE"];
  } else if (tab === "Forecast") {
    forms = form(
      "DEMAND",
      "Enter daily totals",
      material +
        field("date", "Day (IST)", "date") +
        num("visitors", "Visitors / Virtual-Q count") +
        num("used", "Grams consumed (0 for future days)"),
    );
    list =
      "<h3>Next two days</h3><p>Previous seven days of reported grams per visitor, averaged with a 10% buffer. Enter both days for a cumulative estimate.</p>";
    const sums = new Map();
    for (const r of data.forecast) {
      const total = (sums.get(r.material) || 0) + Number(r.needed);
      sums.set(r.material, total);
      list += entry(
        r.material + " · " + r.for_day,
        r.needed == null
          ? "Add history"
          : `<span class="tag ${total > r.available ? "urgent" : ""}">${total > r.available ? "Shortage risk" : "Covered"}</span> ${r.needed} g needed · ${r.available} g eligible`,
      );
    }
    kinds = ["DEMAND"];
  } else if (tab === "Team") {
    forms = form(
      "TEAM",
      "Assign or revoke duty",
      field("member", "Staff account ID") +
        field("duty", "Duty", ["INSPECTOR", "VOLUNTEER", "REVOKE"]),
    );
    list =
      `<a class="btn primary" href="/?addTemple=1">+ Add staff &amp; temple</a><h3>${esc(user.staffName || "Primary staff")} · ${esc(user.name)}</h3><h3>Your account ID: ` +
      user.id +
      "</h3><p>Staff register separately and provide their account ID. Verify it with them before granting access.</p>" +
      (data.team || [])
        .map((x) =>
          entry(
            (x.staff_name || "Staff") + " · " + x.member,
            esc([x.name, x.locality, x.duty].filter(Boolean).join(" · ")),
          ),
        )
        .join("") +
      "<h3>Your field assignments</h3>" +
      (user.assignments || [])
        .map((a) =>
          entry(
            a.name,
            `<a href="/ops.html?team=${a.temple}">${esc(a.duty)} · Open field desk</a>`,
          ),
        )
        .join("");
    kinds = ["TEAM"];
  } else if (tab === "Queues") {
    forms = form(
      "QUEUE",
      "Update checkpoint",
      field("zone", "Checkpoint ID") +
        field("alert", "Condition", [
          "Water low",
          "Snack stock low",
          "Crowd surge",
          "Runner sent",
          "Resolved",
        ]) +
        officer,
    );
    list =
      '<h3>Control room · refreshes every 15s</h3><div class="grid">' +
      data.zones
        .map(
          (z) =>
            `<div class="panel ${z.details.startsWith("Resolved") ? "Green" : z.details.startsWith("Runner") ? "watch" : "urgent"}"><b>${esc(z.subject)}</b><br>${esc(z.details)}</div>`,
        )
        .join("") +
      "</div>";
    kinds = ["QUEUE"];
  } else {
    const current = data.parcels.find((p) => p.order_id === parcel);
    const stages = ["BOOKED", "PACKED", "DISPATCHED", "DELIVERED"];
    const next = current ? stages[stages.indexOf(current.stage) + 1] : "BOOKED";
    forms = form(
      "POST",
      "Update postal booking",
      field("order", "Confirmed order ID", "text", parcel || "") +
        field("stage", "Next stage", stages).replace(
          'value="' + next + '"',
          'selected value="' + next + '"',
        ) +
        field("tracking", "India Post ID (required at dispatch)"),
      "Confirm stage",
    );
    list =
      "<h3>Postal register</h3>" +
      data.parcels
        .map((p) =>
          entry(
            p.stage,
            esc(p.order_id + " · " + (p.tracking || "")) + qr(p.order_id, true),
          ),
        )
        .join("");
    kinds = ["POST"];
  }
  $("work").innerHTML =
    `<section class="panel">${forms}</section><section class="panel" id="list">${list}</section>`;
  if (user.duty === "INSPECTOR")
    for (const f of document.querySelectorAll(
      "form:not([data-kind=INSPECTION])",
    ))
      f.parentNode.remove();
  $("records").innerHTML =
    "<h2>Recent activity</h2>" +
    data.log
      .filter((x) => kinds.includes(x.kind))
      .map((x) => {
        const v = data.vendors.find((v) => v.id === x.subject);
        return entry(
          x.kind + " · " + (v ? v.name : x.subject),
          `${esc(x.details)}<br><small>${esc(x.logged)} · ${x.actor || "Public"} · ${x.ticket}</small> ${x.proof ? `<a href="${root}/proof/${x.ticket}" target="_blank">Photo</a>` : ""}`,
        );
      })
      .join("");
}
function pending(mode, action) {
  return new Promise((resolve, reject) => {
    const tx = db.transaction("outbox", mode);
    const req = action(tx.objectStore("outbox"));
    tx.oncomplete = () => resolve(req.result);
    tx.onabort = () => reject(tx.error);
  });
}
async function refresh() {
  data = await request(root + "/ops");
  sessionStorage.setItem(
    "field",
    JSON.stringify({
      ...user,
      vendors: data.vendors.map(({ name, id, zone }) => ({ name, id, zone })),
    }),
  );
  render();
}
let syncing = false;
async function sync() {
  if (syncing) return;
  syncing = true;
  try {
    const rows = await pending("readonly", (s) => s.getAll());
    for (const row of rows
      .filter((r) => r.owner === user.id && r.root === root)
      .sort((a, b) => a.body.observed.localeCompare(b.body.observed))) {
      await request(root + "/ops/" + row.kind, row.body);
      await pending("readwrite", (s) => s.delete(row.body.ticket));
    }
    note("Updates synced");
    await refresh();
  } finally {
    syncing = false;
  }
}
async function jpeg(file) {
  const bitmap = await createImageBitmap(file);
  const scale = Math.min(1, 1024 / Math.max(bitmap.width, bitmap.height));
  const canvas = document.createElement("canvas");
  canvas.width = bitmap.width * scale;
  canvas.height = bitmap.height * scale;
  canvas.getContext("2d").drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close();
  return canvas.toDataURL("image/jpeg", 0.76).split(",")[1];
}
async function submit(form) {
  const kind = form.dataset.kind;
  const body = Object.fromEntries(new FormData(form));
  const file = body.photo || body.receipt;
  delete body.receipt;
  delete body.photo;
  if (file?.size) body.photo = await jpeg(file);
  body.observed = new Date().toISOString();
  if (kind === "OPEN" || body.locate) {
    const coords = await new Promise(
      (resolve) =>
        navigator.geolocation?.getCurrentPosition(
          (p) => resolve(p.coords),
          () => resolve(null),
          { timeout: 8000 },
        ) ?? (navigator.geolocation ? null : resolve(null)),
    );
    if (coords) body.gps = coords.latitude + "," + coords.longitude;
    else if (kind === "OPEN") throw Error("Location permission required");
  }
  if (kind === "REPORT") {
    const r = await request("/stalls/" + stall, body);
    note("Ticket recorded · " + r.ticket);
    form.reset();
    return;
  }
  body.ticket = crypto.randomUUID();
  if (kind === "INSPECTION" || kind === "QUEUE") {
    await pending("readwrite", (s) =>
      s.put({ body, kind, owner: user.id, root }),
    );
    form.reset();
    note("Saved on this device. Waiting to sync.");
    if (navigator.onLine) await sync();
    return;
  }
  const r = await request(root + "/ops/" + kind, body);
  note("Recorded · " + r.details);
  await refresh();
}
function failure(e) {
  note(e.message);
}
document.onsubmit = (e) => {
  e.preventDefault();
  const b = e.target.querySelector("button");
  b.disabled = true;
  submit(e.target)
    .catch(failure)
    .finally(() => (b.disabled = false));
};
$("tabs").onclick = (e) => {
  if (e.target.dataset.tab) {
    tab = e.target.dataset.tab;
    render();
  }
};
async function start() {
  if (stall) return card();
  if ("serviceWorker" in navigator)
    navigator.serviceWorker.register("/field-worker.js").catch(failure);
  const offline = !navigator.onLine && sessionStorage.getItem("field");
  user = offline ? JSON.parse(offline) : await request("/session");
  if (!user.id) {
    $("title").textContent = "Sign in from the home page";
    return;
  }
  if (!offline) user.assignments = await request("/duties");
  const team = params.get("team");
  const assigned = user.assignments?.find((a) => String(a.temple) === team);
  if (team && !assigned) throw Error("No active field assignment");
  user.duty = assigned?.duty;
  root = assigned ? "/field/" + team : "/temples/" + user.id;
  $("scope").textContent = (assigned?.name || user.name) + " · Operations";
  if (offline) {
    data = {
      vendors: user.vendors,
      log: [],
      zones: [],
      lots: [],
      issues: [],
      parcels: [],
      forecast: [],
      rates: [],
    };
    tab = "Field checks";
    render();
    note("Offline. Only queue updates and inspections can be saved.");
  } else {
    await refresh();
    sessionStorage.setItem(
      "field",
      JSON.stringify({
        ...user,
        vendors: data.vendors.map(({ name, id, zone }) => ({ name, id, zone })),
      }),
    );
  }
  db = await new Promise((resolve, reject) => {
    const open = indexedDB.open("prasadam-field", 1);
    open.onupgradeneeded = () =>
      open.result.createObjectStore("outbox", { keyPath: "body.ticket" });
    open.onsuccess = () => resolve(open.result);
    open.onerror = () => reject(open.error);
  });
  $("sync").hidden = false;
  $("sync").onclick = () => sync().catch(failure);
  window.addEventListener("online", () => sync().catch(failure));
  setInterval(async () => {
    if (tab !== "Queues" || document.hidden || !navigator.onLine) return;
    try {
      const latest = await request(root + "/ops");
      if (tab !== "Queues") return;
      const form = $("work").firstElementChild;
      data = latest;
      render();
      $("work").firstElementChild.replaceWith(form);
    } catch (e) {
      failure(e);
    }
  }, 15000);
  if (!offline) await sync();
}
start().catch(failure);
