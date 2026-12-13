// The public page that lists the apps this server offers, for the child and for parents.
import { useEffect, useState } from "preact/hooks";
import type { Methods } from "../contract";
import { callPublic } from "../rpc";
import "./landing.css";

type App = Methods["app.list"]["result"]["apps"][number];

const megabytes = (size: number) => `${(size / 1_000_000).toFixed(1)} MB`;

function AppRow({ app }: { app: App }) {
  const android = app.kind === "android";
  return (
    <li>
      <div>
        <h3>{app.name}</h3>
        <p>{app.description}</p>
        <p class="l-download-meta">
          {app.install === "mandatory" ? "Always on the child's phone" : app.install === "optional" ? "The child adds it on the phone if they want" : ""}
          {app.install && " · "}
          {android
            ? <>Android · version {app.version_name} · {megabytes(app.size ?? 0)} · SHA-256 <code>{app.sha256?.slice(0, 16)}…</code></>
            : <>Web app · {new URL(app.url).host}</>}
        </p>
      </div>
      {android
        ? <a class="button main" href={app.url} download>Download</a>
        : <a class="button main" href={app.url} target="_blank" rel="noopener">Open</a>}
    </li>
  );
}

function Group({ title, lead, apps }: { title: string; lead: string; apps: App[] }) {
  if (!apps.length) return null;
  return (
    <>
      <h2 class="l-apps-group">{title}</h2>
      <p class="l-lead">{lead}</p>
      <ul class="l-downloads">{apps.map((a) => <AppRow key={a.app} app={a} />)}</ul>
    </>
  );
}

export function Downloads() {
  const [apps, setApps] = useState<App[]>();
  const [error, setError] = useState<string>();
  useEffect(() => {
    callPublic("app.list", { channel: "stable" }).then((r) => setApps(r.apps), (e: Error) => setError(e.message));
  }, []);
  return (
    <main class="landing">
      <section class="l-section">
        <h1>gzook apps</h1>
        {error && <p class="l-lead" role="alert">{error}</p>}
        {apps && !apps.length && <p class="l-lead" role="status">This server offers no apps yet.</p>}
        {apps && (
          <>
            <Group
              title="For the child"
              lead="A child's phone gets the apps it must have by itself when it is set up with the QR code from the parent app, and the child adds the others in gzook. You only need the downloads here to check them or to set up a test phone."
              apps={apps.filter((a) => a.for !== "parent")}
            />
            <Group
              title="For parents"
              lead="Open the web apps in the phone's browser and install them from there. Download an Android app on the phone and open the file to install it."
              apps={apps.filter((a) => a.for !== "child")}
            />
          </>
        )}
        <div class="l-actions"><a class="button plain" href="#/">Back to gzook</a></div>
      </section>
    </main>
  );
}
