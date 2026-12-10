import { useState } from "preact/hooks";
import type { Schedule } from "../contract";
import { RpcError } from "../rpc";
import { childDevices, copyRules, device, member, rules, setSchedule, toast } from "../state";
import { dayName, Timeline } from "../time";
import { Button, Header, Icon, Sheet } from "../ui";
import { Missing, Week } from "./device";

export function SchedulePage({ id }: { id: string }) {
  const r = rules.value[id];
  const d = device(id);
  const [draft, setDraft] = useState<Schedule>();
  // The version that the draft is based on.
  const [version, setVersion] = useState(0);
  const [copying, setCopying] = useState(false);
  if (!r || !d) return <Missing />;
  const windows = draft ?? r.schedule;
  const valid = windows.every((w) => w.weekdays.length && w.from && w.to);
  const edit = (next: Schedule) => {
    if (!draft) setVersion(r.rules_version);
    setDraft(next);
  };
  const patch = (i: number, w: Partial<Schedule[number]>) => edit(windows.map((x, j) => (i === j ? { ...x, ...w } : x)));
  const changedByOther = draft && r.rules_version !== version;
  const save = async () => {
    try {
      await setSchedule(id, version, windows);
    } catch (e) {
      // The page now shows the other parent's schedule next to the draft.
      if (e instanceof RpcError && e.code === "version_conflict") return;
      throw e;
    }
    setDraft(undefined);
    toast("Schedule saved");
  };
  return (
    <>
      <Header title="Schedule" back={`#/device/${id}`} />
      <p class="lead">{d.name} is locked during these times, on its own clock. Outside them it's open.</p>
      <div class="columns">
        <div class="block"><Week timeline={new Timeline({ schedule: valid ? windows : [], override: null }, 0, 0)} /></div>
        <div>
          {windows.map((w, i) => (
            <fieldset class="block window" key={i}>
              <legend class="hidden">Locked time {i + 1}</legend>
              <div class="times">
                <input type="time" class="time" aria-label="Locked from" value={w.from} onInput={(e) => patch(i, { from: e.currentTarget.value })} />
                <span>to</span>
                <input type="time" class="time" aria-label="Locked to" value={w.to} onInput={(e) => patch(i, { to: e.currentTarget.value })} />
                <button type="button" class="icon-button" aria-label="Remove this time" onClick={() => edit(windows.filter((_, j) => j !== i))}><Icon name="close" /></button>
              </div>
              <div class="days">
                {[1, 2, 3, 4, 5, 6, 7].map((day) => (
                  <label key={day}>
                    <input type="checkbox" aria-label={dayName(day)} checked={w.weekdays.includes(day)}
                      onChange={(e) => patch(i, { weekdays: e.currentTarget.checked ? [...w.weekdays, day].sort() : w.weekdays.filter((x) => x !== day) })} />
                    <span aria-hidden="true">{dayName(day, "short")}</span>
                  </label>
                ))}
              </div>
              {w.from && w.from === w.to ? <p class="hint">Locked for 24 hours.</p>
                : w.from > w.to && w.to > "00:00" ? <p class="hint">Ends the next day. Choose the days on which it starts.</p> : null}
              {!w.weekdays.length && <p class="error">Choose at least one day.</p>}
            </fieldset>
          ))}
          {windows.length < 50 && <Button action={() => edit([...windows, { weekdays: [1, 2, 3, 4, 5], from: "21:00", to: "07:00" }])}>Add a locked time</Button>}
          {changedByOther && (
            <div class="note" role="alert">
              <p>Another parent changed the rules of this phone while you were editing.{JSON.stringify(r.schedule) === JSON.stringify(windows) ? "" : " This is the saved schedule now:"}</p>
              <Week timeline={new Timeline({ schedule: r.schedule, override: null }, 0, 0)} />
              <div class="row">
                <Button action={() => setVersion(r.rules_version)}>Keep editing mine</Button>
                <Button action={() => setDraft(undefined)}>Use the saved one</Button>
              </div>
            </div>
          )}
          {changedByOther ? null : draft ? (
            <div class="savebar">
              <Button kind="main" disabled={!valid} action={save}>Save schedule</Button>
              <Button kind="plain" action={() => setDraft(undefined)}>Discard changes</Button>
            </div>
          ) : childDevices.value.length > 1 ? <Button kind="plain" action={() => setCopying(true)}>Copy to other phones</Button> : null}
        </div>
      </div>
      {copying && <Copy from={id} part="schedule" close={() => setCopying(false)} />}
    </>
  );
}

export function Copy({ from, part, close }: { from: string; part: "schedule" | "app_modes"; close: () => void }) {
  const [chosen, setChosen] = useState<string[]>([]);
  const what = part === "schedule" ? "schedule" : "app settings";
  return (
    <Sheet title={`Copy the ${what}`} close={close}>
      <p>The {what} of {device(from)?.name} will replace the {what} of the phones you choose.</p>
      {childDevices.value.filter((d) => d.device_id !== from).map((d) => (
        <label class="check" key={d.device_id}>
          <input type="checkbox" checked={chosen.includes(d.device_id)}
            onChange={(e) => setChosen(e.currentTarget.checked ? [...chosen, d.device_id] : chosen.filter((x) => x !== d.device_id))} />
          <span>{member(d.member_id)?.name}, {d.name}</span>
        </label>
      ))}
      <Button kind="main" disabled={!chosen.length} action={async () => {
        await copyRules(from, part, chosen);
        toast(chosen.length === 1 ? "Copied to 1 phone" : `Copied to ${chosen.length} phones`);
        close();
      }}>Copy</Button>
    </Sheet>
  );
}
