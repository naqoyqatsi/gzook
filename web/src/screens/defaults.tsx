import type { DefaultRole } from "../contract";
import { apps, attempt, device, loadApps, rules, setDefaultApp } from "../state";
import { Header } from "../ui";
import { Missing, useLoad } from "./device";

export const roles: [DefaultRole, string][] = [
  ["phone", "Phone"], ["messages", "Messages"], ["camera", "Camera"], ["clock", "Clock"], ["contacts", "Contacts"],
];

/** The app for each job on the phone. The chosen apps always work, and the child can't choose others. */
export function DefaultsPage({ id }: { id: string }) {
  useLoad(() => loadApps(id), id);
  const r = rules.value[id];
  if (!device(id) || !r) return <Missing />;
  const list = apps.value[id]?.apps ?? [];
  return (
    <>
      <Header title="Default apps" back={`#/device/${id}`} />
      <p class="lead">These apps always work, whatever the schedule. The phone opens them for calls, messages, photos, alarms and contacts.</p>
      {apps.value[id] && !apps.value[id]!.reported_at && <p class="empty">No list of apps from the phone yet.</p>}
      <div class="defaults">
        {roles.map(([role, name]) => {
          const chosen = r.default_apps[role];
          const able = list.filter((a) => a.roles?.includes(role)).sort((a, b) => a.label.localeCompare(b.label));
          const own = list.find((a) => a.default_for?.includes(role));
          const field = `default-${role}`;
          return (
            <div class="field" key={role}>
              <label for={field}>{name}</label>
              <select id={field} value={chosen ?? ""} disabled={!able.length && !chosen}
                onChange={(e) => void attempt(() => setDefaultApp(id, role, e.currentTarget.value || null))}>
                <option value="">{own ? `The phone's own: ${own.label}` : "The phone's own"}</option>
                {able.map((a) => <option key={a.package} value={a.package}>{a.label}</option>)}
                {chosen && !able.some((a) => a.package === chosen) && <option value={chosen}>{chosen} (not on the phone)</option>}
              </select>
            </div>
          );
        })}
      </div>
    </>
  );
}
