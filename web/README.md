# gzook parent app

A PWA for parents, written with Preact. The gzook server serves it.

```
npm install
npm run build   # puts the app in ../server/internal/web/dist
npm test        # type check and unit tests
npm run e2e     # runs the real server and the app in Chrome
```

`npm run e2e` needs Go and Google Chrome. Set `GZOOK_SHOTS` to a directory to
keep its screenshots.

To work on the app, start a server and the development server:

```
cd ../server && go run ./cmd/gzook-server serve -public-url http://localhost:5173
npm run dev
```

- `src/contract.ts` is generated from `../contract/api.json`.
- `src/time.ts` works out when a phone is open or locked.
- `src/state.ts` holds the family's data and the changes a parent can make.
- `src/live.ts` keeps the WebSocket open while the app is visible.
- `src/screens/landing.tsx` is the page for visitors without a family.
- `src/sw.ts` is the service worker. It shows pushes and keeps a copy of the app.
- After changing `public/icon.svg`, run `node scripts/icons.mjs`.
