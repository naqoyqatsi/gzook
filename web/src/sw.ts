// The service worker shows pushes and keeps a copy of the app.
import type { Push } from "./contract";
import { pushContent } from "./messages";

declare const self: ServiceWorkerGlobalScope;
declare const __FILES__: string[];
declare const __VERSION__: string;

const cacheName = `app-${__VERSION__}`;

self.addEventListener("install", (e) => {
  e.waitUntil(caches.open(cacheName).then((c) => c.addAll(__FILES__)).then(() => self.skipWaiting()));
});

self.addEventListener("activate", (e) => {
  e.waitUntil((async () => {
    for (const name of await caches.keys()) if (name !== cacheName) await caches.delete(name);
    await self.clients.claim();
  })());
});

self.addEventListener("fetch", (e) => {
  const url = new URL(e.request.url);
  if (e.request.method !== "GET" || url.origin !== location.origin) return;
  // Pages come from the server if it answers, so updates show up at once. Other
  // files have a new name when they change.
  if (e.request.mode === "navigate") {
    e.respondWith(fetch(e.request, { signal: AbortSignal.timeout(4000) })
      .catch(async () => (await caches.match("/")) ?? Response.error()));
  } else {
    e.respondWith(caches.match(e.request).then((r) => r ?? fetch(e.request)));
  }
});

self.addEventListener("push", (e) => {
  const { title, body, page, tag } = pushContent(e.data!.json() as Push);
  e.waitUntil(self.registration.showNotification(title, { body, tag, icon: "/icon-192.png", badge: "/badge.png", data: page }));
});

self.addEventListener("notificationclick", (e) => {
  e.notification.close();
  const url = `/${e.notification.data}`;
  e.waitUntil((async () => {
    const [open] = await self.clients.matchAll({ type: "window" });
    if (!open) return void (await self.clients.openWindow(url));
    await open.focus();
    open.postMessage({ page: e.notification.data });
  })());
});
