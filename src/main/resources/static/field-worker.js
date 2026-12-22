// Cache the public shell only. No account, journal, rate or proof responses.
const shell = ["/ops.html", "/ops.js", "/ops.css", "/style.css"];
const version = "field-shell-v1";
self.addEventListener("install", (event) =>
  event.waitUntil(
    caches
      .open(version)
      .then((cache) => cache.addAll(shell))
      .then(() => self.skipWaiting()),
  ),
);
self.addEventListener("activate", (event) =>
  event.waitUntil(self.clients.claim()),
);
self.addEventListener("fetch", (event) => {
  const url = new URL(event.request.url);
  if (
    url.origin !== location.origin ||
    event.request.method !== "GET" ||
    !shell.includes(url.pathname)
  )
    return;
  event.respondWith(
    fetch(event.request).catch(() =>
      caches.open(version).then((cache) => cache.match(url.pathname)),
    ),
  );
});
