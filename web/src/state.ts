// The family's data and the changes a parent can make.
import { computed, signal } from "@preact/signals";
import type { AppList, Command, Family, Notification, Override, Rules, Schedule, ServerEvent } from "./contract";
import { onEvent } from "./live";
import { familyText, listenText, rulesText } from "./messages";
import { call, type Identity, RpcError } from "./rpc";

export const identity = signal<Identity | undefined>(undefined);
export const family = signal<Family | undefined>(undefined);
export const rules = signal<Record<string, Rules>>({});
export const apps = signal<Record<string, AppList>>({});
export const commands = signal<Record<string, Command[]>>({});
export const notifications = signal<Notification[] | undefined>(undefined);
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
      notifications.value = [...have, ...more];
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
      for (const id of Object.keys(apps.value)) await Promise.all([loadApps(id), loadCommands(id)]);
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
  }
}

onEvent((e) => {
  handle(e).catch((error) => { if (!(error instanceof RpcError && error.code === "offline")) toast(errorText(error), true); });
});
