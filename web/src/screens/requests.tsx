import { useState } from "preact/hooks";
import type { Request } from "../contract";
import { askText, asksText } from "../messages";
import { type Approval, answerRequest, asked, clock, device, member, openRequests, requests, rules } from "../state";
import { addTime, localMoment, showAgo, Timeline } from "../time";
import { Button, Choice, Field, Hours, Ribbon, Sheet } from "../ui";
import { sentence } from "./home";

const amounts: [string, string][] = [["15", "15 min"], ["30", "30 min"], ["60", "1 h"], ["120", "2 h"]];
const appModes: [NonNullable<Approval["appMode"]>, string][] = [["follow", "When the phone is open"], ["allowed", "Always"]];

const childName = (r: Request) => member(r.member_id)?.name ?? "Your child";
const capital = (text: string) => text[0]!.toUpperCase() + text.slice(1);

/** The open requests, above the phones. */
export function Requests() {
  const list = openRequests.value;
  if (!list.length) return null;
  return (
    <section class="requests" aria-label="Requests">
      {list.map((r) => <Open key={r.request_id} request={r} />)}
    </section>
  );
}

function Open({ request: r }: { request: Request }) {
  const [answer, setAnswer] = useState<boolean>();
  return (
    <article class="block request">
      <p class="request-from">{childName(r)}, {device(r.device_id)?.name}, {showAgo(r.created_at, clock.value)}</p>
      <h2>{capital(asksText(asked(r)))}</h2>
      {r.note && <p class="request-note" dir="auto">“{r.note}”</p>}
      <div class="row">
        <Button kind="main" action={() => setAnswer(true)}>Yes</Button>
        <Button action={() => setAnswer(false)}>No</Button>
      </div>
      {answer !== undefined && <Answer request={r} approved={answer} close={() => setAnswer(undefined)} />}
    </article>
  );
}

function Answer({ request: r, approved, close }: { request: Request; approved: boolean; close: () => void }) {
  const [minutes, setMinutes] = useState(String(r.minutes ?? 30));
  const [appMode, setAppMode] = useState<NonNullable<Approval["appMode"]>>("follow");
  const [reply, setReply] = useState("");
  const child = childName(r);
  return (
    <Sheet title={approved ? `Say yes to ${child}` : `Say no to ${child}`} close={close}>
      {approved && r.kind === "time" && <>
        <Choice label="How long" options={amounts} value={minutes} set={setMinutes} />
        <Preview request={r} minutes={Number(minutes)} />
      </>}
      {approved && r.kind === "app" && <>
        <Choice label={`When ${asked(r).app} works`} options={appModes} value={appMode} set={setAppMode} />
        <p class="hint">{appMode === "follow" ? `${asked(r).app} works while the phone is open, like most apps.` : `${asked(r).app} works all the time, also while the phone is locked.`} You can change this later in the phone's apps.</p>
      </>}
      {approved && r.kind === "other" && <p>Saying yes changes nothing on the phone. If it needs more time or another schedule, change that afterwards.</p>}
      <Field label="Reply (optional)" hint={`${child} sees it with your answer.`} value={reply} set={setReply} maxLength={200} />
      <Button kind="main" action={async () => {
        await answerRequest(r, approved, reply, { minutes: Number(minutes), appMode });
        close();
      }}>{approved ? "Say yes" : "Say no"}</Button>
    </Sheet>
  );
}

/** What the phone's day looks like with the bonus time. */
function Preview({ request: r, minutes }: { request: Request; minutes: number }) {
  const current = rules.value[r.device_id];
  if (!current) return null;
  const zone = device(r.device_id)?.last_status?.time_zone;
  const ms = clock.value;
  const now = localMoment(zone, ms);
  const override = addTime(current, "unlocked", minutes, now, ms);
  const result = new Timeline({ schedule: current.schedule, override: override ?? current.override }, now, ms);
  return (
    <div class={`preview ${result.mode()}`} aria-live="polite">
      <p>{override ? sentence(result) : "The phone is already open all the time, so saying yes adds nothing."}</p>
      <Ribbon timeline={result} day={Math.floor(now / 1440) * 1440} now={now} label="Today" />
      <Hours />
    </div>
  );
}

/** How a request ended, such as "Kim said yes". */
function outcome(r: Request): string {
  const by = member(r.answered_by ?? "")?.name ?? "A parent";
  switch (r.status) {
    case "approved": return `${by} said yes`;
    case "declined": return `${by} said no`;
    case "cancelled": return "Withdrawn";
    default: return "Expired without an answer";
  }
}

/** The requests of the last 7 days that are no longer open. */
export function Answered() {
  const list = (requests.value ?? []).filter((r) => r.status !== "open" && device(r.device_id)).reverse();
  if (!list.length) return null;
  return (
    <details class="block answered">
      <summary><h2>Earlier requests</h2></summary>
      <ul class="items">
        {list.map((r) => (
          <li key={r.request_id}>
            <p>{askText(childName(r), asked(r))}, {showAgo(r.created_at, clock.value)}</p>
            <p class="hint" dir="auto">{outcome(r)}{r.reply && `: “${r.reply}”`}</p>
          </li>
        ))}
      </ul>
    </details>
  );
}
