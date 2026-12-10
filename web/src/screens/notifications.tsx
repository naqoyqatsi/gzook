import { useState } from "preact/hooks";
import { apps, childDevices, clock, device, loadApps, loadNotifications, member, notifications } from "../state";
import { showAgo } from "../time";
import { Header } from "../ui";
import { appName, useLoad } from "./device";

const STEP = 100;

export function NotificationsPage() {
  const [only, setOnly] = useState("");
  const [limit, setLimit] = useState(STEP);
  useLoad(async () => {
    await loadNotifications();
    await Promise.all(childDevices.value.filter((d) => !apps.value[d.device_id]).map((d) => loadApps(d.device_id)));
  }, "");
  const list = notifications.value?.filter((n) => device(n.device_id) && (!only || n.device_id === only)).sort((a, b) => b.posted_at - a.posted_at);
  return (
    <>
      <Header title="Notifications" />
      <p class="lead">What your children's phones showed in the last 7 days.</p>
      {childDevices.value.length > 1 && (
        <div class="field">
          <label for="only">Phone</label>
          <select id="only" value={only} onChange={(e) => setOnly(e.currentTarget.value)}>
            <option value="">All phones</option>
            {childDevices.value.map((d) => <option key={d.device_id} value={d.device_id}>{member(d.member_id)?.name}, {d.name}</option>)}
          </select>
        </div>
      )}
      {list && !list.length && <p class="empty">No notifications in the last 7 days.</p>}
      <ul class="notifications">
        {list?.slice(0, limit).map((n) => (
          <li key={n.id}>
            <p class="from"><b>{appName(n.device_id, n.package)}</b> on {device(n.device_id)!.name}, {showAgo(n.posted_at, clock.value)}</p>
            {n.title && <p dir="auto">{n.title}</p>}
            {n.text && <p class="text" dir="auto">{n.text}</p>}
          </li>
        ))}
      </ul>
      {list && list.length > limit && <button type="button" class="button" onClick={() => setLimit(limit + STEP)}>Show older</button>}
    </>
  );
}
