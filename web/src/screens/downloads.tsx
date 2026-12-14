// The public pages of the apps this server offers: a table of them at #/apps, and a page for
// each at #/apps/<app> that says how to install it on Android and on an iPhone.
import type { ComponentChildren } from "preact";
import { useEffect, useState } from "preact/hooks";
import type { Methods } from "../contract";
import { isAndroid, isIos, isPhone } from "../install";
import { callPublic } from "../rpc";
import { Qr } from "./start";
import "./landing.css";

type App = Methods["app.list"]["result"]["apps"][number];

const megabytes = (size: number) => `${(size / 1_000_000).toFixed(1)} MB`;

const audience = (app: App) => (app.for === "parent" ? "Parents" : app.for === "child" ? "The child" : "Everyone");

/** Where the app runs: an APK only on Android, a web app on both. */
const platform = (app: App) => (app.kind === "android" ? "Android" : "Android, iPhone");

const version = (app: App) => (app.kind === "android" ? app.version_name ?? "" : "Web app, always current");

/** The catalog, loaded once for both pages. */
let loaded: Promise<App[]> | undefined;
function useApps(): [App[] | undefined, string | undefined] {
  const [apps, setApps] = useState<App[]>();
  const [error, setError] = useState<string>();
  useEffect(() => {
    loaded ??= callPublic("app.list", { channel: "stable" }).then((r) => r.apps);
    loaded.then(setApps, (e: Error) => {
      loaded = undefined;
      setError(e.message);
    });
  }, []);
  return [apps, error];
}

function Shell({ children }: { children: ComponentChildren }) {
  return (
    <main class="landing">
      <section class="l-section">{children}</section>
    </main>
  );
}

/** #/apps: every app in a row that opens its page. */
export function Downloads() {
  const [apps, error] = useApps();
  return (
    <Shell>
      <h1>gzook apps</h1>
      {error && <p class="l-lead" role="alert">{error}</p>}
      {apps && !apps.length && <p class="l-lead" role="status">This server offers no apps yet.</p>}
      {apps && apps.length > 0 && (
        <table class="l-apps">
          <thead>
            <tr><th scope="col">Name</th><th scope="col">Description</th><th scope="col">Platform</th><th scope="col">Version</th></tr>
          </thead>
          <tbody>
            {apps.map((app) => (
              <tr key={app.app} onClick={() => { location.hash = `#/apps/${app.app}`; }}>
                <th scope="row">
                  <a href={`#/apps/${app.app}`}>{app.name}</a>
                  <span class="l-apps-for">For {audience(app).toLowerCase()}</span>
                </th>
                <td data-label="Description">{app.description}</td>
                <td data-label="Platform">{platform(app)}</td>
                <td data-label="Version">{version(app)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <div class="l-actions"><a class="button plain" href="#/">Back to gzook</a></div>
    </Shell>
  );
}

/** #/apps/<app>: what the app is, how to install it, and a QR code that opens this page on a phone. */
export function AppDetails({ id }: { id: string }) {
  const [apps, error] = useApps();
  const app = apps?.find((a) => a.app === id);
  return (
    <Shell>
      <p><a href="#/apps">← All apps</a></p>
      {error && <p class="l-lead" role="alert">{error}</p>}
      {apps && !app && <p class="l-lead" role="status">This server doesn't offer this app.</p>}
      {app && (
        <div class="l-app">
          <div class="l-app-main">
            <h1>{app.name}</h1>
            <p class="l-lead">{app.description}</p>
            <dl class="l-app-facts">
              <dt>For</dt><dd>{audience(app)}</dd>
              <dt>Platform</dt><dd>{platform(app)}</dd>
              <dt>Version</dt><dd>{version(app)}</dd>
              {app.kind === "android" && <><dt>Size</dt><dd>{megabytes(app.size ?? 0)}</dd></>}
              {app.kind === "android" && <><dt>SHA-256</dt><dd><code class="l-hash">{app.sha256}</code></dd></>}
            </dl>
            <Install app={app} />
          </div>
          {!isPhone && (
            <aside class="l-app-qr">
              <Qr text={location.href} />
              <p>Scan with the phone's camera to open this page there.</p>
            </aside>
          )}
        </div>
      )}
    </Shell>
  );
}

/** The install steps, this phone's own first. */
function Install({ app }: { app: App }) {
  const android = <AndroidSteps app={app} />;
  const ios = <IosSteps app={app} />;
  return (
    <div class="l-app-install">
      {isIos ? <>{ios}{android}</> : <>{android}{ios}</>}
    </div>
  );
}

function AndroidSteps({ app }: { app: App }) {
  if (app.kind === "web") {
    return (
      <section>
        <h2>Android</h2>
        <ol>
          <li>Open <a href={app.url} target="_blank" rel="noopener">{new URL(app.url).host}</a> in Chrome on the phone.</li>
          <li>Tap Chrome's menu <b>⋮</b>, then <b>Install app</b> (or <b>Add to home screen</b>, then <b>Install</b>).</li>
          <li>Open it from its icon on the home screen. It updates by itself.</li>
        </ol>
        {isAndroid && <a class="button main" href={app.url} target="_blank" rel="noopener">Open</a>}
      </section>
    );
  }
  const onChildPhone = app.for !== "parent";
  return (
    <section>
      <h2>Android</h2>
      {onChildPhone && (
        <p>
          {app.install === "mandatory"
            ? "A child's phone gets this app by itself when it is set up with the QR code from the gzook parent app. Install it by hand only on a test phone."
            : "On a child's phone, the child adds it in gzook: touch and hold the home screen, open gzook apps, and tap Add. gzook installs and updates it."}
        </p>
      )}
      <ol>
        <li>Tap <b>Download</b> on the phone.</li>
        <li>Open the downloaded file. If Android asks, allow the browser to install unknown apps, then go back.</li>
        <li>Tap <b>Install</b>. Newer versions come from this page the same way{onChildPhone ? ", or from gzook on a child's phone" : ""}.</li>
      </ol>
      <a class="button main" href={app.url} download>Download{app.size ? ` (${megabytes(app.size)})` : ""}</a>
    </section>
  );
}

function IosSteps({ app }: { app: App }) {
  if (app.kind === "android") {
    return (
      <section>
        <h2>iPhone</h2>
        <p>This app is for Android only.</p>
      </section>
    );
  }
  return (
    <section>
      <h2>iPhone</h2>
      <ol>
        <li>Open <a href={app.url} target="_blank" rel="noopener">{new URL(app.url).host}</a> in Safari.</li>
        <li>Tap the Share button, then <b>Add to Home Screen</b>, then <b>Add</b>.</li>
        <li>Open it from its icon on the home screen. It updates by itself.</li>
      </ol>
      {isIos && <a class="button main" href={app.url} target="_blank" rel="noopener">Open</a>}
    </section>
  );
}
