import { useState } from "preact/hooks";
import type { Task } from "../contract";
import { childDay, deleteTask, loadTasks, member, saveTask, taskOn, tasks } from "../state";
import { clockMinutes, dayName, showClock } from "../time";
import { Button, Choice, Confirm, Field, Header, Sheet } from "../ui";
import { useLoad } from "./device";

const durations: [number | null, string][] = [
  [null, "Not set"], [15, "15 min"], [30, "30 min"], [45, "45 min"], [60, "1 h"], [90, "1 h 30 min"], [120, "2 h"], [180, "3 h"], [240, "4 h"],
];

/** The days of a task, such as "Weekdays" or "Mon, Wed". */
function showDays(t: Task): string {
  if (t.day) return new Date(`${t.day}T00:00:00Z`).toLocaleDateString([], { weekday: "short", day: "numeric", month: "short", timeZone: "UTC" });
  const days = [...(t.weekdays ?? [])].sort().join();
  if (days === "1,2,3,4,5,6,7") return "Every day";
  if (days === "1,2,3,4,5") return "Weekdays";
  if (days === "6,7") return "Weekends";
  return (t.weekdays ?? []).map((d) => dayName(d, "short")).join(", ");
}

/** When a task is, such as "Weekdays, 4:00 PM to 5:00 PM". */
export function showWhen(t: Task): string {
  if (!t.start) return showDays(t);
  const start = clockMinutes(t.start);
  const time = t.minutes ? `${showClock(start)} to ${showClock(start + t.minutes)}` : showClock(start);
  return `${showDays(t)}, ${time}`;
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
  const done = (t: Task) => !!list?.done.some((d) => d.task_id === t.task_id);
  return (
    <>
      <Header title={`${child.name}'s to-do list`} back="#/" />
      {list && (
        <p class="lead">
          {!list.tasks.length ? `${child.name} has no tasks yet. ${child.name} sees them on the phone, with a small reminder on the home screen.`
            : !todays.length ? "Nothing for today."
            : `Today: ${todays.filter(done).length} of ${todays.length} done.`}
        </p>
      )}
      <ul class="tasks">
        {list?.tasks.map((t) => (
          <li key={t.task_id}>
            <button type="button" class="task" onClick={() => setEditing(t)} aria-label={`Change ${t.title}`}>
              <b>{t.title}</b>
              <small>{showWhen(t)}</small>
            </button>
            {taskOn(t, today) && <span class={`task-state ${done(t) ? "done" : ""}`}>{done(t) ? "Done today" : "To do today"}</span>}
          </li>
        ))}
      </ul>
      {list && list.tasks.length < 100 && <Button kind="main" action={() => setEditing("new")}>Add a task</Button>}
      {editing && <TaskSheet memberId={memberId} task={editing === "new" ? undefined : editing} close={() => setEditing(undefined)} />}
    </>
  );
}

function TaskSheet({ memberId, task, close }: { memberId: string; task?: Task; close: () => void }) {
  const [title, setTitle] = useState(task?.title ?? "");
  const [repeats, setRepeats] = useState<"repeats" | "once">(task?.day ? "once" : "repeats");
  const [weekdays, setWeekdays] = useState(task?.weekdays ?? [1, 2, 3, 4, 5]);
  const [day, setDay] = useState(task?.day ?? childDay(memberId));
  const [start, setStart] = useState(task?.start ?? "");
  const [minutes, setMinutes] = useState(task?.minutes ?? null);
  const [deleting, setDeleting] = useState(false);
  const valid = title.trim() && (repeats === "once" ? !!day : weekdays.length > 0);
  const save = async () => {
    await saveTask({
      task_id: task?.task_id ?? crypto.randomUUID(), member_id: memberId, title: title.trim(),
      weekdays: repeats === "repeats" ? [...weekdays].sort() : null, day: repeats === "once" ? day : null,
      start: start || null, minutes: start ? minutes : null,
    });
    close();
  };
  if (deleting && task) {
    return <Confirm title={`Delete "${task.title}"?`} label="Delete" close={close} action={() => deleteTask(task)}
      text={`It disappears from ${member(memberId)?.name}'s phone.`} />;
  }
  return (
    <Sheet title={task ? "Change the task" : "New task"} close={close}>
      <form class="task-form" onSubmit={(e) => { e.preventDefault(); }}>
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
            <input id="task-day" type="date" value={day} onInput={(e) => setDay(e.currentTarget.value)} />
          </div>
        )}
        <div class="task-times">
          <div class="field">
            <label for="task-start">Starts at</label>
            <input id="task-start" type="time" class="time" value={start} onInput={(e) => setStart(e.currentTarget.value)} />
          </div>
          <div class="field">
            <label for="task-minutes">Takes</label>
            <select id="task-minutes" disabled={!start} value={String(minutes ?? "")}
              onChange={(e) => setMinutes(e.currentTarget.value ? Number(e.currentTarget.value) : null)}>
              {durations.map(([m, text]) => <option key={text} value={m ?? ""}>{text}</option>)}
            </select>
          </div>
        </div>
        <p class="hint">{start ? `${member(memberId)?.name} gets a reminder when it starts.` : "Without a start, it can be done any time that day."}</p>
      </form>
      <Button kind="main" disabled={!valid} action={save}>{task ? "Save" : "Add"}</Button>
      {task && <Button kind="plain" action={() => setDeleting(true)}>Delete this task</Button>}
    </Sheet>
  );
}
