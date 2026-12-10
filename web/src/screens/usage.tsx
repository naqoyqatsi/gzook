import { useState } from "preact/hooks";
import type { UsageDay } from "../contract";
import { call } from "../rpc";
import { apps, clock, device, loadApps } from "../state";
import { dayName, localDay, showDuration } from "../time";
import { Header } from "../ui";
import { appName, Missing, useLoad } from "./device";

const total = (d?: UsageDay) => Object.values(d?.seconds ?? {}).reduce((a, b) => a + b, 0);
const weekday = (day: string) => new Date(day).getUTCDay() || 7;

export function UsagePage({ id }: { id: string }) {
  const [days, setDays] = useState<UsageDay[]>();
  const [chosen, setChosen] = useState(0);
  const d = device(id);
  const zone = d?.last_status?.time_zone;
  const week = [6, 5, 4, 3, 2, 1, 0].map((ago) => localDay(zone, clock.value, ago));
  useLoad(async () => {
    if (!apps.value[id]) await loadApps(id);
    setDays((await call("usage.get", { device_id: id, from_day: week[0]!, to_day: week[6]! })).days);
  }, id + week[6]);
  if (!d) return <Missing />;
  const byDay = new Map(days?.map((x) => [x.day, x]));
  const most = Math.max(3600, ...week.map((w) => total(byDay.get(w))));
  const day = week[6 - chosen]!;
  const list = Object.entries(byDay.get(day)?.seconds ?? {}).filter(([, s]) => s > 0).sort((a, b) => b[1] - a[1]);
  const title = chosen === 0 ? "Today" : chosen === 1 ? "Yesterday" : dayName(weekday(day));
  return (
    <>
      <Header title="Screen time" back={`#/device/${id}`} />
      <div class="columns">
        <div class="block bars" role="group" aria-label="Screen time per day">
          {week.map((w, i) => {
            const seconds = total(byDay.get(w));
            return (
              <button type="button" key={w} aria-pressed={6 - i === chosen} title={showDuration(seconds)}
                aria-label={`${dayName(weekday(w))}, ${seconds ? showDuration(seconds) : "not used"}`} onClick={() => setChosen(6 - i)}>
                <span class="bar"><i style={{ height: `${(seconds / most) * 100}%` }} /></span>
                <span>{dayName(weekday(w), "short")}</span>
              </button>
            );
          })}
        </div>
        <section class="block">
          <h2>{title}{list.length ? `, ${showDuration(total(byDay.get(day)))}` : ""}</h2>
          {days && !list.length && <p>No apps were used, or the phone hasn't reported yet.</p>}
          <ul class="usage">
            {list.map(([pkg, s]) => (
              <li key={pkg}>
                <span>{appName(id, pkg)}</span><span>{showDuration(s)}</span>
                <i style={{ width: `${(s / list[0]![1]) * 100}%` }} />
              </li>
            ))}
          </ul>
        </section>
      </div>
    </>
  );
}
