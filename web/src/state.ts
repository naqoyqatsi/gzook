// The family's data and the changes a parent can make.
import { computed, signal } from "@preact/signals";
import type { AppList, Command, DefaultRole, Family, Notification, Override, Request, Rules, Schedule, ServerEvent, Task, TaskDay } from "./contract";
import { onEvent } from "./live";
import { askText, familyText, listenText, rulesText } from "./messages";
import { call, type Identity, RpcError } from "./rpc";
import { addTime, localDay, localMoment } from "./time";

export const identity = signal<Identity | undefined>(undefined);
export const family = signal<Family | undefined>(undefined);
export const rules = signal<Record<string, Rules>>({});
export const apps = signal<Record<string, AppList>>({});
export const commands = signal<Record<string, Command[]>>({});
export const notifications = signal<Notification[] | undefined>(undefined);
/** The family's requests of the last 7 days, oldest first. */
export const requests = signal<Request[] | undefined>(undefined);
/** Each child's tasks, and the tasks they did in the last 7 days, by member ID. */
export const tasks = signal<Record<string, { tasks: Task[]; done: TaskDay[] }>>({});
/** A recovery code that the admin hasn't confirmed saving. */
export const recoveryCode = signal<string | undefined>(undefined);

/** The current time in milliseconds. It moves forward while the app is visible. */
export const clock = signal(Date.now());
setInterval(() => { if (document.visibilityState === "visible") clock.value = Date.now(); }, 10_000);
document.addEventListener("visibilitychange", () => (clock.value = Date.now()));

export const me = computed(() => family.value?.members.find((m) => m.member_id === identity.value?.member_id));
export const isAdmin = computed(() => me.value?.role === "admin");
export const member = (id: string) => family.value?.members.find((m) => m.member_id === id);
export const device = (id: string) => family.value?.devices.find((d) => d.device_id === id);
export const childDevices = computed(() =>
  (family.value?.devices ?? []).filter((d) => member(d.member_id)?.role === "child"));

export interface Toast { id: number; text: string; bad: boolean }
export const toasts = signal<Toast[]>([]);
let toastId = 0;
export function toast(text: string, bad = false): void {
  const t = { id: ++toastId, text, bad };
  toasts.value = [...toasts.value.slice(-2), t];
  setTimeout(() => dismiss(t.id), bad ? 8000 : 5000);
}
export const dismiss = (id: number) => (toasts.value = toasts.value.filter((t) => t.id !== id));
export const errorText = (e: unknown) => (e instanceof Error ? e.message : String(e));

/** Runs an action and shows its error. Reports whether it worked. */
export async function attempt(action: () => Promise<unknown>): Promise<boolean> {
  try {
    await action();
    return true;
  } catch (e) {
    toast(errorText(e), true);
    return false;
  }
}

function setRules(...list: Rules[]): void {
  const next = { ...rules.value };
  for (const r of list) {
    if ((next[r.device_id]?.rules_version ?? 0) <= r.rules_version) next[r.device_id] = r;
  }
  rules.value = next;
}

export async function loadRules(id: string): Promise<Rules> {
  const r = await call("rules.get", { device_id: id });
  setRules(r);
  return r;
}

export const loadApps = async (id: string) => { const list = await call("apps.get", { device_id: id }); apps.value = { ...apps.value, [id]: list }; };
export const loadCommands = async (id: string) => { const r = await call("command.list", { device_id: id }); commands.value = { ...commands.value, [id]: r.commands }; };

export async function loadFamily(): Promise<void> {
  family.value = await call("family.get", {});
  await Promise.all(childDevices.value.map((d) => loadRules(d.device_id)));
}

let loadingNotifications: Promise<void> | undefined;
/** Adds the notifications that the app doesn't have yet. */
export function loadNotifications(): Promise<void> {
  loadingNotifications ??= (async () => {
    for (;;) {
      const have = notifications.value ?? [];
      const { notifications: more } = await call("notifications.list", { after_id: have.at(-1)?.id ?? 0, limit: 500 });
      // The server keeps 7 days, and an app that stays open drops what is older too.
      const since = Date.now() / 1000 - 7 * 86400;
      notifications.value = [...have, ...more].filter((n) => n.posted_at >= since);
      if (more.length < 500) return;
    }
  })().finally(() => (loadingNotifications = undefined));
  return loadingNotifications;
}

/** Makes a change again if another parent was faster. */
async function change(id: string, send: (r: Rules) => Promise<Partial<Rules> & { rules_version: number }>): Promise<void> {
  let current = rules.value[id] ?? (await loadRules(id));
  for (let tries = 0; ; tries++) {
    try {
      setRules({ ...current, ...(await send(current)) });
      return;
    } catch (e) {
      if (!(e instanceof RpcError) || e.code !== "version_conflict" || !e.rules[0] || tries === 3) throw e;
      current = e.rules[0];
      setRules(current);
    }
  }
}

export const setOverride = (id: string, make: (r: Rules) => Override | null) => change(id, async (r) => {
  const override = make(r);
  if (!override) return r;
  return { override, ...(await call("rules.setOverride", { device_id: id, rules_version: r.rules_version, ...override })) };
});

export const clearOverride = (id: string) => change(id, async (r) =>
  ({ override: null, ...(await call("rules.clearOverride", { device_id: id, rules_version: r.rules_version })) }));

export const setDeveloper = (id: string, allowed: boolean) => change(id, async (r) =>
  ({ developer: allowed, ...(await call("rules.setDeveloper", { device_id: id, rules_version: r.rules_version, allowed })) }));

/** Chooses the app for a job, or with null gives the job back to the phone's own default. */
export const setDefaultApp = (id: string, role: DefaultRole, pkg: string | null) => change(id, async (r) => {
  const { [role]: _, ...others } = r.default_apps;
  const default_apps = pkg ? { ...others, [role]: pkg } : others;
  return { default_apps, ...(await call("rules.setDefaultApp", { device_id: id, rules_version: r.rules_version, role, package: pkg })) };
});

export type AppMode = "allowed" | "follow" | "blocked";
export const setAppMode = (id: string, pkg: string, mode: AppMode) => change(id, async (r) => {
  const { [pkg]: _, ...others } = r.app_modes;
  const app_modes = mode === "follow" ? others : { ...others, [pkg]: mode };
  return { app_modes, ...(await call("rules.setAppMode", { device_id: id, rules_version: r.rules_version, package: pkg, mode })) };
});

/** Fails with version_conflict if the schedule isn't based on this version. */
export async function setSchedule(id: string, version: number, schedule: Schedule): Promise<void> {
  try {
    const done = await call("rules.setSchedule", { device_id: id, rules_version: version, schedule });
    setRules({ ...rules.value[id]!, schedule, ...done });
  } catch (e) {
    if (e instanceof RpcError) setRules(...e.rules);
    throw e;
  }
}

export async function copyRules(from: string, part: "schedule" | "app_modes", targets: string[]): Promise<void> {
  try {
    const done = await call("rules.copy", {
      from_device_id: from, parts: [part],
      targets: targets.map((t) => ({ device_id: t, rules_version: rules.value[t]!.rules_version })),
    });
    const source = rules.value[from]!;
    setRules(...done.targets.map((t) => ({ ...rules.value[t.device_id]!, [part]: source[part], rules_version: t.rules_version })));
  } catch (e) {
    if (!(e instanceof RpcError) || e.code !== "version_conflict") throw e;
    setRules(...e.rules);
    throw new Error("Another parent just changed one of these phones, so nothing was copied. Try again to replace their changes.");
  }
}

/** Open requests from phones that are still in the family, newest first. */
export const openRequests = computed(() =>
  (requests.value ?? []).filter((r) => r.status === "open" && device(r.device_id)).reverse());

export const loadRequests = async () => { requests.value = (await call("request.list", {})).requests; };

/** What a request asks for, with the app's name. */
export const asked = (r: Request) => ({ ...r, app: r.label ?? r.package ?? "an app" });

export interface Approval { minutes?: number; appMode?: "allowed" | "follow" }

/**
 * Answers a request. Approving time adds bonus time on the phone's clock, the
 * same way as "Add time"; approving an app sets its mode. Both are sent with the
 * answer, so another parent's change in between makes it try again.
 */
export async function answerRequest(r: Request, approved: boolean, reply: string, approval: Approval = {}): Promise<void> {
  const base = { request_id: r.request_id, answer: approved ? "approved" : "declined", ...(reply.trim() && { reply: reply.trim() }) } as const;
  try {
    if (approved && r.kind === "time") {
      const zone = device(r.device_id)?.last_status?.time_zone;
      await change(r.device_id, async (current) => {
        const ms = Date.now();
        const override = addTime(current, "unlocked", approval.minutes ?? r.minutes ?? 30, localMoment(zone, ms), ms);
        if (!override) {
          await call("request.answer", base);
          return current;
        }
        const done = await call("request.answer", { ...base, rules_version: current.rules_version, until: override.until });
        return { override, rules_version: done.rules_version! };
      });
    } else if (approved && r.kind === "app" && r.package) {
      const mode = approval.appMode ?? "follow";
      const pkg = r.package;
      await change(r.device_id, async (current) => {
        const { [pkg]: _, ...others } = current.app_modes;
        const app_modes = mode === "follow" ? others : { ...others, [pkg]: mode };
        const done = await call("request.answer", { ...base, rules_version: current.rules_version, app_mode: mode });
        return { app_modes, rules_version: done.rules_version! };
      });
    } else {
      await call("request.answer", base);
    }
  } catch (e) {
    if (!(e instanceof RpcError) || e.code !== "already_answered" || !e.request) throw e;
    await loadRequests();
    throw new Error(answeredText(e.request));
  } finally {
    await loadRequests().catch(() => {});
  }
}

/** Why a request can't be answered anymore. */
function answeredText(r: Request): string {
  const by = member(r.answered_by ?? "")?.name ?? "Another parent";
  switch (r.status) {
    case "approved": return `${by} already said yes`;
    case "declined": return `${by} already said no`;
    case "cancelled": return "The request was withdrawn";
    default: return "The request has expired";
  }
}

/** Today on the child's phone, or in the parent's browser before the phone has reported its time zone. */
export function childDay(memberId: string, daysAgo = 0): string {
  return localDay(childZone(memberId), clock.value, daysAgo);
}

/** The time zone of the child's phone, if one has reported it. */
export const childZone = (memberId: string) =>
  family.value?.devices.find((d) => d.member_id === memberId && d.last_status?.time_zone)?.last_status?.time_zone;

export async function loadTasks(memberId: string): Promise<void> {
  const r = await call("task.list", { member_id: memberId, from_day: childDay(memberId, 6), to_day: childDay(memberId) });
  tasks.value = { ...tasks.value, [memberId]: { tasks: r.tasks, done: r.days } };
}

export async function saveTask(t: Omit<Task, "created_by" | "created_at">): Promise<void> {
  await call("task.save", t);
  await loadTasks(t.member_id);
}

export async function deleteTask(t: Task): Promise<void> {
  await call("task.delete", { task_id: t.task_id });
  await loadTasks(t.member_id);
}

/** Whether a task is on a day such as 2026-12-14. */
export function taskOn(t: Task, day: string): boolean {
  if (t.day) return t.day === day;
  const weekday = new Date(`${day}T00:00:00Z`).getUTCDay() || 7;
  return !!t.weekdays?.includes(weekday);
}

export async function uninstall(id: string, pkg: string): Promise<void> {
  await call("command.send", { command_id: crypto.randomUUID(), device_id: id, type: "uninstall_app", package: pkg });
  await loadCommands(id);
}

async function handle(e: ServerEvent): Promise<void> {
  const name = (id: string) => member(id)?.name ?? "Someone";
  const label = (id: string) => device(id)?.name ?? "a phone";
  switch (e.event) {
    case "ready":
      await loadFamily();
      if (notifications.value) await loadNotifications();
      await loadRequests();
      await Promise.all([
        ...Object.keys(tasks.value).map(loadTasks),
        ...Object.keys(apps.value).flatMap((id) => [loadApps(id), loadCommands(id)]),
      ]);
      return;
    case "rules.changed":
      if ((rules.value[e.device_id]?.rules_version ?? 0) >= e.rules_version) return;
      await loadRules(e.device_id);
      if (e.by_member_id !== identity.value?.member_id) toast(rulesText(name(e.by_member_id), label(e.device_id), e.parts));
      return;
    case "family.changed": {
      const before = [member(e.member_id ?? "")?.name, device(e.device_id ?? "")?.name];
      if (e.change !== "family_deleted") await loadFamily();
      if (e.by_member_id === identity.value?.member_id && e.change !== "device_added") return;
      const added = device(e.device_id ?? "");
      toast(familyText(e.change, name(e.by_member_id), member(e.member_id ?? added?.member_id ?? "")?.name ?? before[0] ?? "", added?.name ?? before[1] ?? ""));
      return;
    }
    case "status.changed":
      family.value = await call("family.get", {});
      return;
    case "apps.changed":
      if (apps.value[e.device_id]) await loadApps(e.device_id);
      return;
    case "notifications.added":
      if (notifications.value) await loadNotifications();
      return;
    case "command.finished":
      if (commands.value[e.device_id]) await loadCommands(e.device_id);
      if (e.status === "failed") toast(`An app couldn't be uninstalled on ${label(e.device_id)}`, true);
      return;
    case "listen.started":
      toast(listenText(name(e.by_member_id), label(e.device_id)));
      return;
    case "request.added": {
      await loadRequests();
      const r = requests.value?.find((x) => x.request_id === e.request_id);
      if (r?.status === "open") toast(askText(name(r.member_id), asked(r)));
      return;
    }
    case "tasks.changed": {
      const before = tasks.value[e.member_id];
      if (!before) return;
      await loadTasks(e.member_id);
      if (e.by_member_id === identity.value?.member_id) return;
      if (e.by_member_id !== e.member_id) {
        toast(`${name(e.by_member_id)} changed ${name(e.member_id)}'s to-do list`);
        return;
      }
      const after = tasks.value[e.member_id]!;
      for (const d of after.done) {
        if (before.done.some((x) => x.task_id === d.task_id && x.day === d.day)) continue;
        const t = after.tasks.find((x) => x.task_id === d.task_id);
        if (t) toast(`${name(e.member_id)} did "${t.title}"`);
      }
      return;
    }
    case "request.changed": {
      await loadRequests();
      if (e.status === "cancelled" || e.by_member_id === identity.value?.member_id) return;
      const r = requests.value?.find((x) => x.request_id === e.request_id);
      if (r) toast(`${name(e.by_member_id)} said ${e.status === "approved" ? "yes" : "no"} to ${name(r.member_id)}`);
      return;
    }
  }
}

onEvent((e) => {
  handle(e).catch((error) => { if (!(error instanceof RpcError && error.code === "offline")) toast(errorText(error), true); });
});
