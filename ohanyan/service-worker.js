/*
 * The service worker of both apps, loaded by each app's own sw.js after its
 * version.js and config.js. It keeps the app's files for offline use. Calls to
 * the school portal go straight to the network: the page caches their
 * responses itself, encrypted.
 *
 * Every file of the app is listed in FILES, relative to the app's folder
 * (where its sw.js runs): the folder's own files, then the shared code. A new
 * version (version.js) makes the browser install the worker again, which
 * fetches them all afresh.
 *
 * The two apps share an origin, so the cache is named after the app, and
 * activation only clears that app's older caches.
 */

const PREFIX = `${self.APP.kind}-`;
const CACHE = `${PREFIX}${self.APP_VERSION}`;

const FILES = [
  './',
  'index.html',
  'version.js',
  'config.js',
  'manifest.webmanifest',
  'icons/icon.svg',
  'icons/icon-192.png',
  'icons/icon-512.png',
  'icons/maskable-512.png',
  'icons/apple-touch-icon.png',
  '../css/app.css',
  '../js/app.js',
  '../js/context.js',
  '../js/dates.js',
  '../js/models.js',
  '../js/repository.js',
  '../js/storage.js',
  '../js/strings.js',
  '../js/subjects.js',
  '../js/ui.js',
  '../js/viewmodels.js',
  '../js/screens/about.js',
  '../js/screens/add.js',
  '../js/screens/child.js',
  '../js/screens/children.js',
  '../js/screens/notifications.js',
  '../js/screens/settings.js',
  '../js/screens/signin.js',
];

self.addEventListener('install', (event) => {
  event.waitUntil(
    caches.open(CACHE)
      .then((cache) => cache.addAll(FILES.map((f) => new Request(f, { cache: 'reload' }))))
      .then(() => self.skipWaiting()),
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    caches.keys()
      .then((keys) => Promise.all(keys.filter((k) => k.startsWith(PREFIX) && k !== CACHE).map((k) => caches.delete(k))))
      .then(() => self.clients.claim()),
  );
});

self.addEventListener('fetch', (event) => {
  const { request } = event;
  const url = new URL(request.url);
  if (request.method !== 'GET' || url.origin !== self.location.origin) return;
  // The manifest comes from the network when it can, so Chrome installs and updates the app with
  // its current name and icons.
  if (request.destination === 'manifest' || url.pathname.endsWith('.webmanifest')) {
    event.respondWith(
      fetch(request).then((response) => {
        if (response.ok) {
          const copy = response.clone();
          caches.open(CACHE).then((cache) => cache.put('manifest.webmanifest', copy));
        }
        return response;
      }).catch(() => caches.open(CACHE).then((cache) => cache.match('manifest.webmanifest'))),
    );
    return;
  }
  // The page itself, whatever its hash or query, is the cached index.
  const key = request.mode === 'navigate' ? './' : request;
  event.respondWith(
    caches.open(CACHE)
      .then((cache) => cache.match(key, { ignoreSearch: request.mode === 'navigate' }))
      .then((hit) => hit ?? fetch(request)),
  );
});
