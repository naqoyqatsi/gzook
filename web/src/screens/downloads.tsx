// The public page that lists the Android apps this server offers.
import { useEffect, useState } from "preact/hooks";
import type { Methods } from "../contract";
import { callPublic } from "../rpc";
import "./landing.css";

type App = Methods["release.list"]["result"]["apps"][number];

const about: Record<App["app"], [string, string]> = {
  child: ["gzook", "Goes on the child's phone. It follows the family's rules and installs the other apps by itself."],
  launcher: ["gzook launcher", "The child's home screen: the time, their favorite apps and when the phone is locked."],
};

const megabytes = (size: number) => `${(size / 1_000_000).toFixed(1)} MB`;

export function Downloads() {
  const [apps, setApps] = useState<App[]>();
  const [error, setError] = useState<string>();
  useEffect(() => {
    callPublic("release.list", { channel: "stable" }).then((r) => setApps(r.apps), (e: Error) => setError(e.message));
  }, []);
  return (
    <main class="landing">
      <section class="l-section">
        <h1>gzook apps</h1>
        <p class="l-lead">A child's phone gets these apps by itself when it is set up with the QR code from the parent app. You only need them here to check them or to set up a test phone.</p>
        {error && <p class="l-lead" role="alert">{error}</p>}
        {apps && !apps.length && <p class="l-lead" role="status">This server offers no apps yet.</p>}
        {apps && (
          <ul class="l-downloads">
            {apps.map((a) => (
              <li key={a.app}>
                <div>
                  <h3>{about[a.app][0]}</h3>
                  <p>{about[a.app][1]}</p>
                  <p class="l-download-meta">Version {a.version_name} · {megabytes(a.size)} · SHA-256 <code>{a.sha256.slice(0, 16)}…</code></p>
                </div>
                <a class="button main" href={a.url} download>Download</a>
              </li>
            ))}
          </ul>
        )}
        <div class="l-actions"><a class="button plain" href="#/">Back to gzook</a></div>
      </section>
    </main>
  );
}
