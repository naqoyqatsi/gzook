import { useEffect, useState } from "preact/hooks";
import { listening, startListening, stopListening } from "../listen";
import { apps, attempt, device, member, rules, setDeveloper } from "../state";
import { Button, Confirm, Header, Hours, Icon, Ribbon, Toggle } from "../ui";
import { dayName, Timeline } from "../time";
import { Panel } from "./home";

export const Missing = () => (
  <>
    <Header title="Not found" back="#/" />
    <p class="empty">This phone isn't in the family anymore.</p>
  </>
);

function Listen({ id }: { id: string }) {
  const l = listening.value?.device === id ? listening.value : undefined;
  const busy = l && l.state !== "ended";
  const child = member(device(id)!.member_id)?.name;
  const text = !l ? `Hear the phone's microphone. ${child} sees that you're listening.`
    : l.state === "ended" ? l.text
    : l.state === "connecting" ? "Connecting…"
    : l.state === "lost" ? "Interrupted. Reconnecting…"
    : `You're listening now. ${child} sees it.`;
  return (
    <section class={`block listen ${busy ? "on" : ""}`}>
      <h2>Listen</h2>
      <p role="status">{text}</p>
      {busy ? <Button kind="danger" action={stopListening}>Stop listening</Button>
        : <Button action={() => startListening(id)}>Start listening</Button>}
    </section>
  );
}

/** Lets the child turn on Android's developer options, after a warning. */
function Developer({ id, on }: { id: string; on: boolean }) {
  const [asking, setAsking] = useState(false);
  return (
    <section class="block">
      <Toggle label="Developer options" hint={on ? "On. Turn off when you're done." : "For fixing the phone over USB"} on={on}
        set={(allow) => (allow ? setAsking(true) : void attempt(() => setDeveloper(id, false)))} />
      {asking && (
        <Confirm title="Allow developer options?" label="Allow" close={() => setAsking(false)} action={() => setDeveloper(id, true)}
          text="The phone's developer options and USB debugging can then be turned on. With them, someone can get around the rules from a computer." />
      )}
    </section>
  );
}

export function DevicePage({ id }: { id: string }) {
  const d = device(id);
  const r = rules.value[id];
  if (!d || !r) return <Missing />;
  const week = new Timeline({ schedule: r.schedule, override: null }, 0, 0);
  const modes = Object.values(r.app_modes);
  const count = (m: string) => modes.filter((x) => x === m).length;
  return (
    <>
      <Header title={d.name} back="#/" />
      <Panel device={d} />
      <div class="columns">
        <a class="block link" href={`#/device/${id}/schedule`}>
          <h2>Schedule <Icon name="next" /></h2>
          {r.schedule.length ? <Week timeline={week} /> : <p>Always open</p>}
        </a>
        <div>
          <a class="block link" href={`#/tasks/${d.member_id}`}>
            <h2>To-do list <Icon name="next" /></h2>
            <p>{member(d.member_id)?.name}'s tasks</p>
          </a>
          <a class="block link" href={`#/device/${id}/apps`}>
            <h2>Apps <Icon name="next" /></h2>
            <p>{modes.length ? [count("allowed") && `${count("allowed")} allowed`, count("blocked") && `${count("blocked")} blocked`].filter(Boolean).join(", ") : "All follow the schedule"}</p>
          </a>
          <a class="block link" href={`#/device/${id}/defaults`}>
            <h2>Default apps <Icon name="next" /></h2>
            <p>Phone, messages, camera, clock and contacts always work</p>
          </a>
          <a class="block link" href={`#/device/${id}/usage`}>
            <h2>Screen time <Icon name="next" /></h2>
            <p>Last 7 days</p>
          </a>
          <Listen id={id} />
          <Developer id={id} on={r.developer} />
        </div>
      </div>
    </>
  );
}

export const Week = ({ timeline }: { timeline: Timeline }) => (
  <div class="week">
    {[1, 2, 3, 4, 5, 6, 7].map((d) => (
      <div key={d}><span aria-hidden="true">{dayName(d, "short")}</span><Ribbon timeline={timeline} day={(d - 1) * 1440} label={dayName(d)} /></div>
    ))}
    <div><span /><Hours /></div>
  </div>
);

/** Loads something when the page opens. */
export function useLoad(load: () => Promise<unknown>, key: string): void {
  useEffect(() => void load().catch(() => {}), [key]);
}

export const appName = (id: string, pkg: string) => apps.value[id]?.apps.find((a) => a.package === pkg)?.label || pkg;
