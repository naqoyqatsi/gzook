import "@fontsource-variable/wix-madefor-display";
import { render } from "preact";
import { useEffect, useRef } from "preact/hooks";
import * as db from "./db";
import { listening, stopListening } from "./listen";
import * as live from "./live";
import { isInstalled } from "./install";
import { restorePush } from "./push";
import { loadIdentity } from "./rpc";
import { AppsPage } from "./screens/apps";
import { DefaultsPage } from "./screens/defaults";
import { TasksPage } from "./screens/tasks";
import { DevicePage } from "./screens/device";
import { AppDetails, Downloads } from "./screens/downloads";
import { FamilyPage } from "./screens/family";
import { Home } from "./screens/home";
import { Landing } from "./screens/landing";
import { NotificationsPage } from "./screens/notifications";
import { SchedulePage } from "./screens/schedule";
import { CreateFamily, JoinFamily, Recover, Removed, SaveRecoveryCode, Welcome } from "./screens/start";
import { UsagePage } from "./screens/usage";
import { device, dismiss, family, identity, openRequests, recoveryCode, toasts } from "./state";
import "./style.css";
import { Button, go, Icon, page } from "./ui";

const tabs = [["", "Phones", "phone"], ["notifications", "Notifications", "bell"], ["family", "Family", "people"]] as const;

function Screen() {
  const [first, id = "", part] = page.value;
  switch (first) {
    case "notifications": return <NotificationsPage />;
    case "family": return <FamilyPage />;
    case "tasks": return <TasksPage key={id} memberId={id} />;
    case "device":
      switch (part) {
        case "schedule": return <SchedulePage key={id} id={id} />;
        case "apps": return <AppsPage key={id} id={id} />;
        case "defaults": return <DefaultsPage key={id} id={id} />;
        case "usage": return <UsagePage key={id} id={id} />;
        default: return <DevicePage key={id} id={id} />;
      }
    default: return <Home />;
  }
}

/** The number of open requests, on the Phones tab. */
function Badge({ count }: { count: number }) {
  if (!count) return null;
  return <span class="badge"><span aria-hidden="true">{count}</span><span class="hidden">, {count} {count === 1 ? "open request" : "open requests"}</span></span>;
}

/** Shows on every page that a microphone is on. */
function ListeningBar() {
  const l = listening.value;
  if (!l || l.state === "ended" || page.value[1] === l.device && !page.value[2]) return null;
  return <div class="listening-bar"><a href={`#/device/${l.device}`}>Listening to {device(l.device)?.name}</a><Button kind="danger" action={stopListening}>Stop</Button></div>;
}

function App() {
  const [first, token] = page.value;
  if (first === "apps") return token ? <AppDetails key={token} id={token} /> : <Downloads />;
  if (!identity.value) {
    return first === "create" ? <CreateFamily /> : first === "join" ? <JoinFamily key={token} token={token} /> : first === "recover" ? <Recover /> : isInstalled ? <Welcome /> : <Landing />;
  }
  if (live.link.value === "removed") return <Removed />;
  if (recoveryCode.value) return <SaveRecoveryCode code={recoveryCode.value} />;
  const current = first === "device" ? "" : first;
  return (
    <div class="frame">
      <nav aria-label="Main">
        {tabs.map(([path, name, icon]) => (
          <a key={path} href={`#/${path}`} aria-current={(current || "") === path ? "page" : undefined}>
            <Icon name={icon} />{name}
            {path === "" && <Badge count={openRequests.value.length} />}
          </a>
        ))}
      </nav>
      <main>
        {live.link.value === "lost" && <p class="offline" role="status">No connection to the server. Trying again. What you see may be out of date.</p>}
        {family.value ? <Screen /> : live.link.value !== "lost" && <p class="empty" role="status">Loading</p>}
      </main>
      <ListeningBar />
    </div>
  );
}

function Toasts() {
  const ref = useRef<HTMLDivElement>(null);
  // Showing the popover again puts it above a dialog that was opened later.
  useEffect(() => {
    ref.current!.hidePopover();
    if (toasts.value.length) ref.current!.showPopover();
  }, [toasts.value]);
  return (
    <div ref={ref} class="toasts" role="status" popover="manual">
      {toasts.value.map((t) => <button type="button" key={t.id} class={t.bad ? "bad" : ""} onClick={() => dismiss(t.id)}>{t.text}</button>)}
    </div>
  );
}

identity.value = await loadIdentity();
recoveryCode.value = await db.load<string>("recovery_code");
render(<><App /><Toasts /></>, document.getElementById("app")!);
if (identity.value) live.start();

if ("serviceWorker" in navigator && import.meta.env.PROD) {
  void navigator.serviceWorker.register("/sw.js");
  navigator.serviceWorker.addEventListener("message", (e) => { if (e.data.page) go(e.data.page); });
}
if (identity.value) restorePush().catch((e) => console.warn("push:", e));
