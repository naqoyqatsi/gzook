import { useState } from "preact/hooks";
import type { Task } from "../contract";
import { childDay, childZone, deleteTask, loadTasks, member, saveTask, taskOn, tasks } from "../state";
import { clockMinutes, dayName, localDay, showClock } from "../time";
import { Button, Choice, Confirm, Field, Form, Header, Sheet } from "../ui";
import { useLoad } from "./device";

/** The days of a task, such as "Weekdays" or "Mon, Wed". */
function showDays(t: Task): string {
  if (t.day) return new Date(`${t.day}T00:00:00Z`).toLocaleDateString([], { weekday: "short", day: "numeric", month: "short", timeZone: "UTC" });
  const days = [...(t.weekdays ?? [])].sort().join();
  if (days === "1,2,3,4,5,6,7") return "Every day";
  if (days === "1,2,3,4,5") return "Weekdays";
  if (days === "6,7") return "Weekends";
  return (t.weekdays ?? []).map((d) => dayName(d, "short")).join(", ");
}

/** When a task is, such as "Weekdays, by 5:00 PM". */
export function showWhen(t: Task): string {
  return t.due ? `${showDays(t)}, by ${showClock(clockMinutes(t.due))}` : showDays(t);
}

/** A child's tasks, which their parents plan and the child checks off on the phone. */
export function TasksPage({ memberId }: { memberId: string }) {
  const [editing, setEditing] = useState<Task | "new">();
  useLoad(() => loadTasks(memberId), memberId);
  const child = member(memberId);
  if (!child || child.role !== "child") {
    return <><Header title="To-do list" back="#/" /><p class="empty">{"This child isn't in the family anymore."}</p></>;
  }
  const list = tasks.value[memberId];
  const today = childDay(memberId);
  const todays = list?.tasks.filter((t) => taskOn(t, today)) ?? [];
  const doneOn = (t: Task, day: string) => !!list?.done.some((d) => d.task_id === t.task_id && d.day === day);
  const done = (t: Task) => doneOn(t, today);
  const week = [6, 5, 4, 3, 2, 1, 0].map((ago) => childDay(memberId, ago));
  const past = (t: Task) => !!t.day && t.day < today;
  const current = list?.tasks.filter((t) => !past(t)) ?? [];
  const earlier = list?.tasks.filter(past).sort((a, b) => b.day!.localeCompare(a.day!)) ?? [];
  const row = (t: Task) => (
    <li key={t.task_id}>
      <button type="button" class="task" onClick={() => setEditing(t)} aria-label={`Change ${t.title}`} aria-describedby={`week-${t.task_id}`}>
        <b>{t.title}</b>
        <small>{showWhen(t)}</small>
        {t.weekdays && <TaskWeek task={t} memberId={memberId} days={week} doneOn={doneOn} />}
      </button>
      {taskOn(t, today) && <span class={`task-state ${done(t) ? "done" : ""}`}>{done(t) ? "Done today" : "To do today"}</span>}
    </li>
  );
  return (
    <>
      <Header title={`${child.name}'s to-do list`} back="#/" />
      {list && (
        <p class="lead">
          {!current.length ? `${child.name} has no tasks yet. ${child.name} sees them on the phone, with a small reminder on the home screen.`
            : !todays.length ? "Nothing for today."
            : `Today: ${todays.filter(done).length} of ${todays.length} done.`}
        </p>
      )}
      <ul class="tasks">{current.map(row)}</ul>
      {list && current.length < 100 && <Button kind="main" action={() => setEditing("new")}>Add a task</Button>}
      {!!earlier.length && (
        // One-day tasks whose day is over. The server deletes them 90 days after their day.
        <details class="block earlier">
          <summary><h2>Earlier</h2></summary>
          <ul class="tasks">{earlier.map(row)}</ul>
        </details>
      )}
      {editing && <TaskSheet memberId={memberId} task={editing === "new" ? undefined : editing} close={() => setEditing(undefined)} />}
    </>
  );
}

/** The last 7 days of a task that repeats, today last: done, not done, or not a day of the task. */
function TaskWeek({ task, memberId, days, doneOn }: {
  task: Task; memberId: string; days: string[]; doneOn: (t: Task, day: string) => boolean;
}) {
  // Days before the task was made don't count.
  const made = localDay(childZone(memberId), task.created_at * 1000);
  const counted = days.filter((d) => taskOn(task, d) && d >= made);
  if (!counted.length) return null;
  const count = counted.filter((d) => doneOn(task, d)).length;
  return (
    <span id={`week-${task.task_id}`} class="task-week" role="img" aria-label={`Done on ${count} of ${counted.length} days in the last 7 days`}>
      {days.map((d) => {
        const state = !counted.includes(d) ? "off" : doneOn(task, d) ? "done" : "open";
        return <i key={d} class={state} title={`${showDay(d)}: ${state === "done" ? "done" : state === "open" ? "not done" : "no task"}`} />;
      })}
    </span>
  );
}

const showDay = (day: string) => new Date(`${day}T00:00:00Z`).toLocaleDateString([], { weekday: "long", timeZone: "UTC" });

function TaskSheet({ memberId, task, close }: { memberId: string; task?: Task; close: () => void }) {
  const [title, setTitle] = useState(task?.title ?? "");
  const [repeats, setRepeats] = useState<"repeats" | "once">(task?.day ? "once" : "repeats");
  const [weekdays, setWeekdays] = useState(task?.weekdays ?? [1, 2, 3, 4, 5]);
  const [day, setDay] = useState(task?.day ?? childDay(memberId));
  const [due, setDue] = useState(task?.due ?? "");
  const [deleting, setDeleting] = useState(false);
  const today = childDay(memberId);
  // A task that is already in the past may keep its day, but can't be moved to another past day.
  const valid = title.trim() && (repeats === "once" ? !!day && (day >= today || day === task?.day) : weekdays.length > 0);
  const save = async () => {
    await saveTask({
      task_id: task?.task_id ?? crypto.randomUUID(), member_id: memberId, title: title.trim(),
      weekdays: repeats === "repeats" ? [...weekdays].sort() : null, day: repeats === "once" ? day : null,
      due: due || null,
    });
    close();
  };
  if (deleting && task) {
    return <Confirm title={`Delete "${task.title}"?`} label="Delete" close={close} action={() => deleteTask(task)}
      text={`It disappears from ${member(memberId)?.name}'s phone.`} />;
  }
  return (
    <Sheet title={task ? "Change the task" : "New task"} close={close}>
      <Form label={task ? "Save" : "Add"} disabled={!valid} submit={save}>
        <div class="task-form">
          <Field label="What to do" value={title} set={setTitle} maxLength={100} required />
          <Choice label="How often" options={[["repeats", "Every week"], ["once", "One day"]]} value={repeats} set={setRepeats} />
          {repeats === "repeats" ? (
            <div class="days">
              {[1, 2, 3, 4, 5, 6, 7].map((d) => (
                <label key={d}>
                  <input type="checkbox" aria-label={dayName(d)} checked={weekdays.includes(d)}
                    onChange={(e) => setWeekdays(e.currentTarget.checked ? [...weekdays, d] : weekdays.filter((x) => x !== d))} />
                  <span aria-hidden="true">{dayName(d, "short")}</span>
                </label>
              ))}
            </div>
          ) : (
            <div class="field">
              <label for="task-day">Day</label>
              <input id="task-day" type="date" value={day} min={task?.day && task.day < today ? task.day : today}
                onInput={(e) => setDay(e.currentTarget.value)} />
            </div>
          )}
          <div class="field">
            <label for="task-due">Done by</label>
            <input id="task-due" type="time" class="time" value={due} onInput={(e) => setDue(e.currentTarget.value)} />
          </div>
          <p class="hint">{due ? `${member(memberId)?.name} gets a reminder 30 minutes before.` : "Without a time, it can be done any time that day."}</p>
        </div>
      </Form>
      {task && <Button kind="plain" action={() => setDeleting(true)}>Delete this task</Button>}
    </Sheet>
  );
}
