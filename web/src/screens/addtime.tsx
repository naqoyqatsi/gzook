import { useState } from "preact/hooks";
import type { Family, Override, Rules } from "../contract";
import { clock, rules, setOverride } from "../state";
import { addTime, localMoment, type Mode, Timeline, toClock, untilClock } from "../time";
import { Button, Choice, Hours, Ribbon, Sheet } from "../ui";
import { sentence } from "./home";

const amounts: [string, string][] = [["15", "15 min"], ["30", "30 min"], ["60", "1 h"], ["120", "2 h"], ["until", "Until"]];

export function AddTime({ device, mode, close }: { device: Family["devices"][number]; mode: Mode; close: () => void }) {
  const [amount, setAmount] = useState("30");
  const zone = device.last_status?.time_zone;
  const [end, setEnd] = useState(() => toClock(Math.ceil(localMoment(zone, Date.now()) / 60) * 60 + 60));
  const current = rules.value[device.device_id]!;
  const make = (r: Rules, ms: number): Override | null => {
    const now = localMoment(zone, ms);
    return amount === "until" ? (end ? untilClock(mode, end, now, ms) : null) : addTime(r, mode, Number(amount), now, ms);
  };
  const ms = clock.value;
  const now = localMoment(zone, ms);
  const override = make(current, ms);
  const result = new Timeline({ schedule: current.schedule, override: override ?? current.override }, now, ms);
  const day = Math.floor(now / 1440) * 1440;
  const nothing = !override && amount !== "until";
  const name = mode === "unlocked" ? "Bonus time" : "Break time";
  return (
    <Sheet title={name} close={close}>
      {nothing ? (
        <p>{device.name} is already {mode === "unlocked" ? "open" : "locked"} all the time, so there is nothing to add. You can still choose an end time with "Until".</p>
      ) : null}
      <Choice label="How long" options={amounts} value={amount} set={setAmount} />
      {amount === "until" && <input type="time" class="time" aria-label="End time on the phone's clock" value={end} onInput={(e) => setEnd(e.currentTarget.value)} />}
      <div class={`preview ${result.mode()}`} aria-live="polite">
        <p>{sentence(result)}</p>
        <Ribbon timeline={result} day={day} now={now} label="Today" />
        <Hours />
      </div>
      <Button kind="main" disabled={!override} action={async () => {
        await setOverride(device.device_id, (r) => make(r, Date.now()));
        close();
      }}>{mode === "unlocked" ? "Give bonus time" : "Start break time"}</Button>
    </Sheet>
  );
}
