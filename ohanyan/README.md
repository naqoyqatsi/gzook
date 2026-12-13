# Ohanyan web apps: Parent and Student

Two installable web apps (PWAs) for Ohanyan Educational Complex, built from one
codebase:

| Folder | App | For |
|---|---|---|
| [`parent/`](parent/) | **Ohanyan - Parent** | parents: several children, the same screens and data as the Android app in the [school apps repository](https://github.com/naqoyqatsi/ohanyans-educational-complex) |
| [`student/`](student/) | **Ohanyan - Student** | a student signed in with their own portal account |

They run on any phone with a modern browser, iPhones included. Plain HTML, CSS
and JavaScript modules: no dependencies, no build step. Each app folder holds
only what an install needs of its own (page, manifest, icons, version,
`config.js`); the code in `js/` and `css/` is shared, and `config.js` tells it
which app it is running as.

These are independent, unofficial apps, not SchoolM or school products.
Licensed under GPL-3.0-or-later (see [`LICENSE`](LICENSE)).

They are online at <https://ohanyan-parent.gzook.am> and
<https://ohanyan-student.gzook.am>.

## Features

### Parent

The same as the Android app (see its README for details):

- **Children** — the start screen: the parent's children, then every child's
  notifications merged into one list. Only as many notifications as fit on the
  first screen are shown; "Show all" opens the full list.
- **Add / edit student** — portal username and password, checked
  against the portal before saving. The student's name comes from the portal:
  only the absences response carries it, so saving asks for the current
  semester's absences, and every later absences response keeps it current.
  Without it, the username stands in.
- **Child** — four tabs: **Schedule** (one weekday, the lesson in progress
  highlighted, bell times from 09:00 with 40-minute lessons and 5-minute breaks),
  **Homework** (one date, with a week strip and the browser's date picker),
  **Journal** (marks for one month) and **Absences** (missed lessons per subject
  for one semester). Schedule and homework can be shared as plain text.
- **Offline** — every successful response is kept on the device; a screen shows
  the cached copy at once, refreshes it, and keeps it with an
  "Offline · updated …" banner when the network or server fails. Pull down to refresh.
- **Settings** — main screen (children list or one child), theme (System,
  Light, Dark, Solarized). The app is in Armenian only.
- **About** — version, server, whether the browser keeps the app's data
  persistently, and a link to the source.

### Student

- **Sign in** — the start screen until signed in: the student's portal username
  and password, checked against the portal before saving.
- **Home** — the same four tabs as the parent app's child screen, under the
  school's name. A bell in the top bar shows the number of unread notifications
  and opens the list.
- **Menu** — Settings (theme only), About, and **Sign out**, which deletes the
  credentials, the cached data and the read marks from the device.
- Offline use, pull to refresh and sharing as in the parent app.

On a phone with no share sheet in the browser, Share copies the text to the
clipboard instead.

## Installing

Open the app's address (<https://ohanyan-parent.gzook.am> or
<https://ohanyan-student.gzook.am>) in the phone's browser, then:

- **Android (Chrome)** — menu ⋮ → *Install* (some versions show *Add to Home
  screen*, then *Install*). Choose *Install*, not *Create shortcut*: a shortcut
  opens the site in a browser tab, with the address bar.
- **iPhone (Safari)** — Share → *Add to Home Screen*.

Installed, it opens full screen like a native app. On iPhone, install it to the
home screen: Safari may clear the data of sites that are only visited in the
browser after a few weeks without use, which would remove the added children
or the student's sign-in.

The two apps are separate installs with their own names and icons, and can sit
side by side on one phone.

## Running locally

Any static file server works. Service workers need `localhost` or HTTPS:

```bash
cd ohanyan
python3 -m http.server 8000      # http://localhost:8000/parent/ and /student/
npm test                         # parser, date and string tests (Node 20+)
```

**`parent/test/mock.html`** and **`student/test/mock.html`** run the app
against canned portal data (`test/mock-api.js`) instead of the real server: any
username and password sign in, and the console's `mockApi.offline = true`
simulates losing the network. A mock page shares its storage with its app's
real page, so an account added there must not be used on that app's
`index.html`, which would sign in to the real portal with it.

Run this way, both apps share one origin. Each keeps its own IndexedDB database
and prefixes its localStorage keys (`config.js`), and names its service worker
cache after itself, so neither sees nor clears the other's data. Online, each app
has its own origin.

The service worker serves the app's files from its cache first. While editing,
tick *Update on reload* (DevTools → Application → Service workers), or the
browser keeps showing the cached files.

## Releasing

1. Bump `APP_VERSION` in the `version.js` of each app the change reaches. A
   change in `js/`, `css/` or `service-worker.js` reaches both. Browsers check
   the service worker on each launch; a changed version makes them fetch every file again.
2. When adding a file, list it in `FILES` in `service-worker.js`, or it will not
   work offline. The list is shared; paths are relative to the app folders.
3. Run `../live deploy ohanyan`. It tests, then puts each app online at the root of
   its own host: the app's folder, without `test/`, next to the shared `js/`,
   `css/` and `service-worker.js`. The `../` paths then resolve to the shared
   files, because a URL never goes above the root. nginx serves the files
   (`../deploy/nginx.conf`) and sends `sw.js`, `version.js` and
   `service-worker.js` with `Cache-Control: no-cache`.

The page must be served over HTTPS. The school portal allows calls from any
origin (`Access-Control-Allow-Origin: *`), so no proxy is needed. If the portal
ever restricts that, the web app stops working while the Android app is unaffected.

## Security

- Credentials and cached responses are kept in IndexedDB, encrypted with
  AES-GCM under a non-extractable Web Crypto key (`js/storage.js`), one per app. Scripts on
  the page can use the key but cannot read it out, so a copy of the browser's
  files alone does not reveal the passwords. This is weaker than the Android
  Keystore: anything that runs script on the app's origin can decrypt.
- Homework and notification texts are HTML written by teachers. `richText` in
  `js/ui.js` rebuilds them from an allow-list of formatting tags, dropping every
  attribute except web, mail and phone link targets.
- `index.html` sets a Content Security Policy: scripts and styles only from the
  app's own origin, network calls only to the portal.
- Calls go straight from the phone to the portal. gzook.am only serves the
  app's files.

## Structure

```
parent/, student/       one folder per installed app:
  index.html            page shell, CSP, manifest and icon links
  manifest.webmanifest  install metadata
  config.js             which app this is: kind, IndexedDB name, localStorage prefix
  version.js            APP_VERSION, read by the page and the service worker
  sw.js                 loads version.js, config.js and ../service-worker.js
  icons/                SVG sources and rendered PNGs (rsvg-convert)
  test/mock.html        the app against canned portal data
service-worker.js       offline cache of the app's files, shared by both apps
css/app.css             the three color schemes and all styles
js/
  app.js                hash router (a route table per app), rendering, theme, service worker registration
  context.js            what screens share: copy, navigation, refresh
  storage.js            IndexedDB + Web Crypto: accounts, response cache; preferences
  repository.js         portal API: per-account tokens, re-login on 401, caching
  models.js             response parsers (schedule, tasks, journal, absences, notifications)
  viewmodels.js         notification list and per-account loaders, cached-then-fresh
  strings.js            Armenian copy (shared, then each app's own), date names
  subjects.js           subject title cleanup
  dates.js              "yyyy-MM-dd" date helpers
  ui.js                 element builder, icons, panels, sanitizer, menus, pull-to-refresh
  screens/              child (four tabs), notifications, settings, about: both apps;
                        children, add/edit: parent; signin: student
test/
  models.test.js        node --test
  mock-api.js           canned portal responses for the mock pages
```

The student app stores its one account the way the parent app stores a child,
so the portal code and the four tabs serve both.

Screens are functions that rebuild their DOM on every state change; the shell
batches changes to one render per frame and keeps scroll positions. The
add/edit and sign-in forms render once and update themselves, so typing never
loses focus.

The API calls, response shapes and token handling are the Android app's; see
"API contract" in `android-parent/README.md` of the
[school apps repository](https://github.com/naqoyqatsi/ohanyans-educational-complex).
