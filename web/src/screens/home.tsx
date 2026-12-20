import type { Family } from "../contract";
import { childDay, childDevices, clearOverride, clock, family, isAdmin, loadTasks, member, rules, taskOn, tasks } from "../state";
import { localMoment, showAgo, showClock, showMoment, Timeline } from "../time";
import { Button, Header, Hours, Icon, Ribbon } from "../ui";
import { useEffect, useState } from "preact/hooks";
import { AddTime } from "./addtime";
import { Answered, Requests } from "./requests";

type Device = Family["devices"][number];

export function sentence(t: Timeline): string {
  const locked = t.mode() === "locked";
  const end = t.nextChange();
  if (end === null) return `${locked ? "Locked" : "Open"} all the time`;
  return locked ? `Opens at ${showMoment(end, t.now)}` : `Open until ${showMoment(end, t.now)}`;
}

export function timelineOf(d: Device): Timeline | undefined {
  const r = rules.value[d.device_id];
  return r && new Timeline(r, localMoment(d.last_status?.time_zone, clock.value), clock.value);
}

function Status({ device: d, now }: { device: Device; now: number }) {
  const s = d.last_status;
  const here = localMoment(null, clock.value);
  const parts = [
    s?.battery != null && `${s.battery}%${s.charging ? " charging" : ""}`,
    d.last_seen_at ? `seen ${showAgo(d.last_seen_at, clock.value)}` : "never connected",
    Math.abs(here - now) > 1 && `${showClock(now)} there`,
  ].filter(Boolean);
  return <p class="panel-status">{parts.join(" · ")}</p>;
}

/** Links to a child's to-do list, with how much of today's list is done. */
function TaskLink({ memberId }: { memberId: string }) {
  useEffect(() => { if (!tasks.value[memberId]) void loadTasks(memberId).catch(() => {}); }, [memberId]);
  const list = tasks.value[memberId];
  const day = childDay(memberId);
  const today = list?.tasks.filter((t) => taskOn(t, day)) ?? [];
  const done = today.filter((t) => list!.done.some((d) => d.task_id === t.task_id && d.day === day)).length;
  return (
    <a class="panel-tasks" href={`#/tasks/${memberId}`}>
      <Icon name="next" />
      <span>To-do list{today.length ? `: ${done} of ${today.length} done today` : ""}</span>
    </a>
  );
}

/** The state of one phone. The panel is yellow when the phone is open. */
export function Panel({ device: d, linked, tasks: withTasks }: { device: Device; linked?: boolean; tasks?: boolean }) {
  const [adding, setAdding] = useState<"unlocked" | "locked">();
  const t = timelineOf(d);
  if (!t) return null;
  const today = Math.floor(t.now / 1440) * 1440;
  const name = member(d.member_id)?.name;
  // The phone's name only tells phones apart, so it shows when the child has more than one.
  const several = childDevices.value.filter((x) => x.member_id === d.member_id).length > 1;
  const who = <>{name}{several && <small>{d.name}</small>}</>;
  return (
    <section class={`panel ${t.mode()}`} aria-label={several ? `${name}, ${d.name}` : name}>
      <div class="panel-head">
        <p class="panel-who">{linked ? <a href={`#/device/${d.device_id}`}>{who}<Icon name="next" /></a> : who}</p>
        <Status device={d} now={t.now} />
      </div>
      <h2>{sentence(t)}</h2>
      {t.active && <p class="status">{t.active.mode === "locked" ? "Break time" : "Bonus time"} until {showMoment(t.overrideEnd, t.now)}</p>}
      <Ribbon timeline={t} day={today} now={t.now} label="Today" />
      <Hours />
      <div class="row">
        <Button action={() => setAdding("unlocked")}>Bonus time</Button>
        <Button action={() => setAdding("locked")}>Break time</Button>
        {t.active && <Button kind="plain" action={() => clearOverride(d.device_id)}>Back to schedule</Button>}
      </div>
      {withTasks && <TaskLink memberId={d.member_id} />}
      {adding && <AddTime device={d} mode={adding} close={() => setAdding(undefined)} />}
    </section>
  );
}

export function Home() {
  return (
    <>
      <Header title={family.value!.name} />
      <Requests />
      <div class="panels">
        {childDevices.value.map((d, i, all) => (
          // A child with more than one phone has the to-do list link on the first one only.
          <Panel key={d.device_id} device={d} linked tasks={all.findIndex((x) => x.member_id === d.member_id) === i} />
        ))}
      </div>
      {!childDevices.value.length && (
        <div class="empty">
          <h2>No phones yet</h2>
          <p>{isAdmin.value ? "Add your child in Family, then connect their phone." : "A parent who manages the family can add one."}</p>
          {isAdmin.value && <a class="button main" href="#/family">Go to Family</a>}
        </div>
      )}
      <Answered />
    </>
  );
}
