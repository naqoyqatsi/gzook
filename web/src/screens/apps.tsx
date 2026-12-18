import { useState } from "preact/hooks";
import type { App } from "../contract";
import { type AppMode, apps, attempt, childDevices, clock, commands, device, loadApps, loadCommands, rules, setAppMode, toast, uninstall } from "../state";
import { showAgo } from "../time";
import { Button, Choice, Confirm, Field, Header, Toggle } from "../ui";
import { Missing, useLoad } from "./device";
import { roles } from "./defaults";
import { Copy } from "./schedule";

const modes: [AppMode, string][] = [["allowed", "Allowed"], ["follow", "Schedule"], ["blocked", "Blocked"]];

export function AppsPage({ id }: { id: string }) {
  const [search, setSearch] = useState("");
  const [system, setSystem] = useState(false);
  const [removing, setRemoving] = useState<App>();
  const [copying, setCopying] = useState(false);
  useLoad(() => Promise.all([loadApps(id), loadCommands(id)]), id);
  const d = device(id);
  const r = rules.value[id];
  if (!d || !r) return <Missing />;
  const list = apps.value[id];
  const known = new Set(list?.apps.map((a) => a.package));
  const all: (App & { missing?: boolean })[] = [
    ...(list?.apps ?? []),
    ...Object.keys(r.app_modes).filter((p) => !known.has(p)).map((p) => ({ package: p, label: p, version: "", system: false, missing: true })),
  ];
  /** The jobs a parent chose the app for, which make it always work. */
  const jobs = (pkg: string) => roles.filter(([role]) => r.default_apps[role] === pkg).map(([, name]) => name.toLowerCase());
  const words = search.trim().toLowerCase();
  const shown = all
    .filter((a) => (system || words || !a.system || r.app_modes[a.package]) && `${a.label} ${a.package}`.toLowerCase().includes(words))
    .sort((a, b) => a.label.localeCompare(b.label));
  return (
    <>
      <Header title="Apps" back={`#/device/${id}`} />
      {list && !list.reported_at && <p class="empty">No list of apps from the phone yet.</p>}
      {!!all.length && (
        <div class="tools">
          <Field label="Find an app" value={search} set={setSearch} autocomplete="off" />
          <Toggle label="Show system apps" on={system} set={setSystem} />
        </div>
      )}
      <ul class="apps">
        {shown.map((a) => {
          const last = commands.value[id]?.filter((c) => c.package === a.package).sort((x, y) => y.created_at - x.created_at)[0];
          return (
            <li key={a.package}>
              <div class="app-name">
                <b>{a.label || a.package}</b>
                {a.missing ? <small>Not installed</small>
                  : last?.status === "pending" ? <small>Uninstalling…</small>
                  : last?.status === "failed" ? <small class="bad">Couldn't be uninstalled{last.error ? `: ${last.error}` : ""}</small> : null}
              </div>
              {jobs(a.package).length ? <p class="hint always">Always works: the {jobs(a.package).join(" and ")} app</p>
                : <Choice label={`When ${a.label} works`} options={modes} value={r.app_modes[a.package] ?? "follow"}
                  set={(m) => void attempt(() => setAppMode(id, a.package, m))} />}
              {!a.system && !a.missing && last?.status !== "pending" && (
                <button type="button" class="button plain small" onClick={() => setRemoving(a)} aria-label={`Uninstall ${a.label}`}>Uninstall</button>
              )}
            </li>
          );
        })}
      </ul>
      {!!all.length && !shown.length && <p class="empty">No app matches "{search}".</p>}
      {list?.reported_at && <p class="hint">Updated {showAgo(list.reported_at, clock.value)}</p>}
      {childDevices.value.length > 1 && <Button kind="plain" action={() => setCopying(true)}>Copy to other phones</Button>}
      {copying && <Copy from={id} part="app_modes" close={() => setCopying(false)} />}
      {removing && (
        <Confirm title={`Uninstall ${removing.label}?`} label="Uninstall" close={() => setRemoving(undefined)}
          text={`${removing.label} and its data will be removed from ${d.name}. Set it to Blocked to keep it from working if it comes back.`}
          action={async () => { await uninstall(id, removing.package); toast(`${d.name} will uninstall ${removing.label}`); }} />
      )}
    </>
  );
}
