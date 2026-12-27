/* Keeps the whole site on the device so that it opens without a connection. build.ts fills in FILES. */

const FILES = [];
const CACHE = "splitwiser-BUILD";

self.addEventListener("install", (event) => {
  event.waitUntil(caches.open(CACHE).then((cache) => cache.addAll(FILES.map((file) => new Request(file, { cache: "reload" })))));
});

self.addEventListener("activate", (event) => {
  event.waitUntil((async () => {
    for (const name of await caches.keys()) {
      if (name.startsWith("splitwiser-") && name !== CACHE) await caches.delete(name);
    }
    await self.clients.claim();
  })());
});

self.addEventListener("message", (event) => {
  if (event.data === "activate") self.skipWaiting();
});

self.addEventListener("fetch", (event) => {
  const url = new URL(event.request.url);
  // Firebase's own pages, which take care of signing in, live under /__/.
  if (event.request.method !== "GET" || url.origin !== location.origin || url.pathname.startsWith("/__/")) return;
  // Every address opens the app, except for the few pages that stand on their own, such as /privacy.html.
  const wanted = event.request.mode === "navigate" && !FILES.includes(url.pathname) ? "/" : event.request;
  event.respondWith(caches.match(wanted, { cacheName: CACHE }).then((kept) => kept ?? fetch(event.request)));
});
