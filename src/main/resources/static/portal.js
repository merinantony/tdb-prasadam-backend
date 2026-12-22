let viewer,
  ledgerName = "Bookings",
  ledgerPage = 1,
  filterTemple = "",
  tickets = [];
const logout = '<button data-do="logout">Sign out</button>';
const ist = (value) =>
  new Date(value).toLocaleString("en-IN", {
    timeZone: "Asia/Kolkata",
    dateStyle: "medium",
    timeStyle: "short",
  });
const roleOptions =
  '<label>Account type<select name="role"><option value="DEVOTEE">Devotee</option><option value="STAFF">Temple staff</option><option value="ADMIN">Temple admin</option><option value="SUPER">Super admin</option></select></label>';
function access(signup = false, staff = false) {
  const personal = signup || staff;
  popup(
    staff ? "Add temple staff" : signup ? "Create devotee account" : "Sign in",
    `<form id="${staff ? "newStaff" : signup ? "signup" : "signin"}">
 ${personal ? field("Full name", "name", "text", "required maxlength=100") + field("Phone number", "phone", "tel", 'required pattern="[0-9]{10}"') : roleOptions}
 ${field("Email", "email", "email", "required") + field("Password · 10+ characters", "password", "password", "required minlength=10 maxlength=128")}
 <button class="primary wide">${personal ? "Create account" : "Sign in"}</button></form>
 ${staff ? "" : `<button class="plain wide" data-do="${signup ? "login" : "signup"}">${signup ? "Already registered? Sign in" : "Create devotee account"}</button>`}`,
  );
}
function portalNav() {
  const isStaff = viewer.role === "STAFF";
  nav.innerHTML =
    (isStaff
      ? ""
      : '<button data-do="manage">Analytics & ledgers</button><a class="btn" href="/ops.html">Operations</a>') +
    '<button data-do="verify">Verify token</button><button data-do="share">Share order link</button>' +
    logout;
}
async function pilgrim() {
  nav.innerHTML = logout;
  directory = await api("/public");
  tickets = await api("/bookings");
  main.innerHTML = `<div class="top"><span class="eyebrow">Devotee account</span><h1>Welcome, ${esc(viewer.name)}</h1></div>
 <div class="panel summary"><h2>Book an offering</h2>
 ${directory.length ? `<form id="choose"><div class="row"><select aria-label="Temple" name="templeId" required>${directory.map((t) => `<option value="${t.id}">${esc(t.name)} · ${esc(t.locality)}</option>`).join("")}</select><button>View offerings →</button></div></form>` : "No public temples yet. Open a temple’s shared ordering link to book."}
 </div><h2>My bookings</h2><div class="grid">${tickets.map((o) => `<article class="panel"><small>${esc(o.temple_name)} · ${o.status}</small><h3>Token #${o.token}</h3>${dates(o)}<p>${money(o.total_paise)} · ${o.payment}</p><button data-do="ticket" data-id="${o.id}">View ticket</button></article>`).join("") || "<p>Your bookings will appear here.</p>"}</div>`;
}
function dates(o) {
  return `<div>Booked · ${ist(o.placed_at)} IST</div><div>Pickup · ${o.collection_date} at ${o.pickup || "—"} IST</div><div>${esc(o.counter)} · ${o.collected ? "Collected" : o.status}</div>`;
}
function ticket(o) {
  let payment = "";
  if (o.payment === "PREPAY" && o.status === "CONFIRMED") {
    const params = new URLSearchParams({
      pa: o.payee,
      pn: o.temple_name || account.name,
      am: (o.total_paise / 100).toFixed(2),
      cu: "INR",
      tn: o.id,
    });
    payment = `<p>Check the temple payee before sending money. UPI ID: ${esc(o.payee)}</p><a class="btn wide" href="upi://pay?${params}">Open UPI app</a>
 <form id="reference" data-id="${o.id}">${field("Payment reference", "reference", "text", 'required pattern="[a-zA-Z0-9\\-]{6,60}"')}<button class="primary wide">Submit for verification</button></form>`;
  }
  popup(
    "Token #" + o.token,
    `<div class="pass"><img width="176" height="176" alt="Scan for pickup verification" src="/ticket/${o.id}"><small>Order ID · ${o.id}</small></div>
 ${dates(o)}<h3>${money(o.total_paise)} · ${o.payment}</h3>${esc(o.payment_ref)}${payment}<a class="btn wide" href="/">My bookings</a>`,
  );
}
let availabilityRequest = 0;
async function loadSlots() {
  const seq = ++availabilityRequest,
    date = $("[name=collectionDate]").value,
    select = $("[name=pickup]");
  select.innerHTML = '<option value="">Loading…</option>';
  if (!date) return;
  const r = await api(base + "/slots?date=" + date);
  if (seq !== availabilityRequest) return;
  const available = Object.entries(r.slots);
  const any = available.some(([, n]) => n > 0);
  select.innerHTML =
    `<option value="">${any ? "Select a time" : "No slots left. Choose another date."}</option>` +
    available
      .map(
        ([time, n]) =>
          `<option value="${time}" ${n ? "" : "disabled"}>${time} · ${n ? n + " spots left" : "Full"}</option>`,
      )
      .join("");
  $("#slotHelp").textContent = any
    ? "30 minutes · 10 people per slot · IST"
    : "All slots are full or have passed. Choose another date.";
  $("[name=payment]").innerHTML =
    '<option value="COUNTER">Pay at counter</option>' +
    (r.prepay && viewer.role === "DEVOTEE"
      ? '<option value="PREPAY">Prepay by UPI after booking</option>'
      : "");
}
function checkToken() {
  popup(
    "Verify pickup",
    `<form id="verify">${field("Token number or scanned QR text", "code", "text", "required")}<button class="primary wide">Look up booking</button></form>`,
  );
}
async function verify(code) {
  const parts = code.trim().split("/"),
    token = parts.at(-1);
  if (!/^\d+$/.test(token)) throw Error("Invalid token");
  const o = await api(base + "/tokens/" + token);
  if (parts.length > 2 || (parts.length > 1 && parts[0] !== o.id))
    throw Error("QR does not match this order");
  const paid = o.payment === "PAID";
  popup(
    "Token #" + token,
    `<b>${esc(o.name)}</b><p>${o.id}</p>${dates(o)}${o.lines.map((l) => `<div class="row line">${esc(l.item_name)} × ${l.quantity}</div>`).join("")}
 <h3>${money(o.total_paise)} · ${o.payment}</h3><p>${esc(o.payment_ref)}</p>
 ${o.status === "CONFIRMED" && !o.collected && o.payment !== "PREPAY" ? `<button class="primary wide" data-do="${paid ? "collect" : "pay"}" data-id="${token}/${o.id}">${paid ? "Confirm handover" : "Confirm funds received"}</button>` : ""}`,
  );
}
const palette = [
  "#186151",
  "#d27b32",
  "#e4b74e",
  "#6986ae",
  "#a95546",
  "#8971aa",
];
function ring(title, entries, pie = false) {
  const total = entries.reduce((a, [, v]) => a + v, 0);
  let sum = 0;
  const stops = entries.map(
    ([, v], i) =>
      `${palette[i % 6]} ${(sum / total) * 100}% ${((sum += v) / total) * 100}%`,
  );
  return `<section class="panel"><h3>${title}</h3><div class="chart ${pie ? "pie" : ""}" style="background:${total ? "conic-gradient(" + stops.join(",") + ")" : "#eee"}"><b>${total}</b></div>
 ${entries.map(([name, n], i) => `<div class="row"><span><i style="background:${palette[i % 6]}"></i>${esc(name)}</span><b>${n}</b></div>`).join("") || "No records yet"}</section>`;
}
async function management() {
  const global = viewer.role === "SUPER";
  nav.innerHTML =
    (global ? "" : '<a class="btn" href="/">Temple desk</a>') + logout;
  const r = await api(
    "/management" + (filterTemple ? "?temple=" + filterTemple : ""),
  );
  const confirmed = r.totals.filter((t) => t.status === "CONFIRMED"),
    sum = (rows, k) => rows.reduce((a, r) => a + r[k], 0);
  const count = sum(confirmed, "bookings"),
    done = sum(confirmed, "collected");
  const t =
    r.temples.find((t) => String(t.id) === filterTemple) ||
    (!global ? r.temples[0] : null);
  main.innerHTML = `<div class="row top"><div><span class="eyebrow">${global ? "Super admin" : "Temple admin"} · All dates</span><h1>${esc(t?.name || "All temples")}</h1></div>
 ${global ? `<select id="scope" aria-label="Temple scope"><option value="">All temples</option>${r.temples.map((x) => `<option value="${x.id}" ${x.id == filterTemple ? "selected" : ""}>${esc(x.name)} · ${esc(x.locality)} · ${x.id}</option>`).join("")}</select>` : '<button data-do="staff">Add staff login</button><button data-do="upi">Set UPI ID</button>'}
 ${t ? `<button data-do="listing" data-id="${t.id}/${!t.listed}">${t.listed ? "Unlist temple" : "List temple publicly"}</button>` : ""}</div>
 <div class="grid">${[
   ["Confirmed orders", count],
   [
     "Verified payments",
     money(
       sum(
         confirmed.filter((x) => x.payment === "PAID"),
         "amount",
       ),
     ),
   ],
   ["Awaiting pickup", count - done],
 ]
   .map(
     ([k, v]) =>
       `<div class="panel summary"><small>${k}</small><h2>${v}</h2></div>`,
   )
   .join("")}</div>
 <div class="grid top">${ring("Pickup status", [
   ["Collected", done],
   ["Pending", count - done],
   ["Cancelled", sum(r.totals, "bookings") - count],
 ])}${ring(
   "Payment status",
   confirmed.map((x) => [x.payment, x.bookings]),
   true,
 )}${ring(
   "Units ordered",
   r.foods.map((x) => [x.name, x.units]),
 )}</div>
 <div class="row"><h2>Ledgers</h2><select id="ledger" aria-label="Ledger">${r.ledgers.map((n) => `<option ${ledgerName === n ? "selected" : ""}>${n}</option>`).join("")}</select></div><div id="records"></div>`;
  await ledger();
}
async function ledger() {
  const rows = await api(
    "/management/" +
      ledgerName +
      "?page=" +
      ledgerPage +
      (filterTemple ? "&temple=" + filterTemple : ""),
  );
  const keys = Object.keys(rows[0] || {});
  $("#records").innerHTML =
    `<div class="scroll"><table><thead><tr>${keys.map((k) => `<th>${esc(k.replaceAll("_", " "))}</th>`).join("")}</tr></thead><tbody>${rows.map((row) => `<tr>${keys.map((k) => `<td>${esc(row[k] ?? "—")}</td>`).join("")}</tr>`).join("")}</tbody></table>${rows.length ? "" : "No entries"}</div>
 <div class="row"><button data-do="back" ${ledgerPage === 1 ? "disabled" : ""}>Previous</button>Page ${ledgerPage}<button data-do="forward" ${rows.length < 25 ? "disabled" : ""}>Next</button></div>`;
}
