// Times of a child device. A moment is a number of minutes since Monday 00:00 of
// the current week on the device's clock. It may be negative or run into later
// weeks. Daylight saving changes between two moments are ignored.
import type { Override, Rules, Schedule } from "./contract";

export type Mode = Override["mode"];
export const DAY = 1440;
export const WEEK = 7 * DAY;

const weekdays = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const pad = (n: number) => String(n).padStart(2, "0");

/** The device's current moment, or the parent's if the time zone is unknown. */
export function localMoment(zone: string | null | undefined, ms: number): number {
  const options: Intl.DateTimeFormatOptions = { weekday: "short", hour: "numeric", minute: "numeric", second: "numeric", hourCycle: "h23" };
  let format: Intl.DateTimeFormat;
  try {
    format = new Intl.DateTimeFormat("en-US", { ...options, timeZone: zone ?? undefined });
  } catch {
    format = new Intl.DateTimeFormat("en-US", options);
  }
  const part = Object.fromEntries(format.formatToParts(ms).map((p) => [p.type, p.value]));
  return weekdays.indexOf(part.weekday!) * DAY + Number(part.hour) * 60 + Number(part.minute) + Number(part.second) / 60;
}

export function clockMinutes(clock: string): number {
  return Number(clock.slice(0, 2)) * 60 + Number(clock.slice(3));
}

export function toClock(minutes: number): string {
  const m = ((Math.round(minutes) % DAY) + DAY) % DAY;
  return `${pad(Math.floor(m / 60))}:${pad(m % 60)}`;
}

/** A time of day the way the parent's browser writes it. */
export function showClock(minutes: number): string {
  const m = ((Math.round(minutes) % DAY) + DAY) % DAY;
  return new Date(Date.UTC(2024, 0, 1, 0, m)).toLocaleTimeString([], { hour: "numeric", minute: "2-digit", timeZone: "UTC" });
}

export function dayName(weekday: number, style: "short" | "long" = "long"): string {
  return new Date(Date.UTC(2024, 0, weekday)).toLocaleDateString([], { weekday: style, timeZone: "UTC" });
}

/** When something happens, seen from the moment now. */
export function showMoment(moment: number, now: number): string {
  if (moment - now < DAY) return showClock(moment);
  const weekday = (((Math.floor(moment / DAY) % 7) + 7) % 7) + 1;
  return `${dayName(weekday)} ${showClock(moment)}`;
}

function windowLength(from: string, to: string): number {
  const length = clockMinutes(to) - clockMinutes(from);
  return length > 0 ? length : length + DAY;
}

const mod = (a: number, b: number) => ((a % b) + b) % b;

function scheduleLocked(schedule: Schedule, moment: number): boolean {
  return schedule.some((w) => w.weekdays.some((day) =>
    mod(moment - (day - 1) * DAY - clockMinutes(w.from), WEEK) < windowLength(w.from, w.to)));
}

/** The rules of a device seen from one moment. */
export class Timeline {
  readonly overrideEnd: number;
  private readonly schedule: Schedule;
  private readonly override: Override | null;

  constructor(rules: Pick<Rules, "schedule" | "override">, readonly now: number, ms: number) {
    this.schedule = rules.schedule;
    this.override = rules.override && rules.override.until * 1000 > ms ? rules.override : null;
    this.overrideEnd = this.override ? now + (this.override.until * 1000 - ms) / 60000 : now;
  }

  get active(): Override | null {
    return this.override;
  }

  mode(moment = this.now): Mode {
    if (this.override && moment >= this.now && moment < this.overrideEnd) return this.override.mode;
    return scheduleLocked(this.schedule, moment) ? "locked" : "unlocked";
  }

  /** Moments after from and before to at which the mode may change, in order. */
  private edges(from: number, to: number): number[] {
    const list = this.override ? [this.now, this.overrideEnd] : [];
    for (const w of this.schedule) {
      for (const day of w.weekdays) {
        const start = (day - 1) * DAY + clockMinutes(w.from);
        for (const edge of [start, start + windowLength(w.from, w.to)]) {
          for (let e = from + mod(edge - from, WEEK); e < to; e += WEEK) list.push(e);
        }
      }
    }
    return [...new Set(list)].filter((e) => e > from && e < to).sort((a, b) => a - b);
  }

  /** When the current mode ends, or null if it never does. */
  nextChange(): number | null {
    const mode = this.mode();
    const last = Math.max(this.overrideEnd, this.now) + WEEK + 1;
    return this.edges(this.now, last).find((e) => this.mode(e) !== mode) ?? null;
  }

  segments(from: number, to: number): { from: number; to: number; mode: Mode }[] {
    const list: { from: number; to: number; mode: Mode }[] = [];
    for (const start of [from, ...this.edges(from, to)]) {
      const mode = this.mode(start);
      const last = list.at(-1);
      if (last) last.to = start;
      if (last?.mode !== mode) list.push({ from: start, to, mode });
    }
    const last = list.at(-1);
    if (last) last.to = to;
    return list;
  }
}

/**
 * Bonus or break time. If the device is already in that mode, the time is added
 * after the moment the mode would end; otherwise it starts now. Returns null if
 * the mode never ends.
 */
export function addTime(rules: Pick<Rules, "schedule" | "override">, mode: Mode, minutes: number, now: number, ms: number): Override | null {
  const t = new Timeline(rules, now, ms);
  let start = now;
  if (t.mode() === mode) {
    const end = t.nextChange();
    if (end === null) return null;
    start = end;
  }
  return { mode, until: Math.round(ms / 1000 + (start - now + minutes) * 60) };
}

/** The next time the device's clock shows the given time. */
export function untilClock(mode: Mode, clock: string, now: number, ms: number): Override {
  const wait = mod(clockMinutes(clock) - now, DAY) || DAY;
  return { mode, until: Math.round(ms / 1000 + wait * 60) };
}

export function showDuration(seconds: number): string {
  const minutes = Math.round(seconds / 60);
  if (minutes < 1) return "under 1 min";
  if (minutes < 60) return `${minutes} min`;
  const rest = minutes % 60;
  return rest ? `${Math.floor(minutes / 60)} h ${rest} min` : `${Math.floor(minutes / 60)} h`;
}

export function showAgo(seconds: number, ms: number): string {
  const minutes = Math.floor((ms / 1000 - seconds) / 60);
  if (minutes < 1) return "just now";
  if (minutes < 60) return `${minutes} min ago`;
  if (minutes < DAY) return `${Math.floor(minutes / 60)} h ago`;
  return new Date(seconds * 1000).toLocaleDateString([], { day: "numeric", month: "long" });
}

/** The date on the device, such as 2026-12-10, some days before today. */
export function localDay(zone: string | null | undefined, ms: number, daysAgo = 0): string {
  const options: Intl.DateTimeFormatOptions = { year: "numeric", month: "2-digit", day: "2-digit" };
  let today: string;
  try {
    today = new Intl.DateTimeFormat("en-CA", { ...options, timeZone: zone ?? undefined }).format(ms);
  } catch {
    today = new Intl.DateTimeFormat("en-CA", options).format(ms);
  }
  return new Date(Date.parse(today) - daysAgo * DAY * 60000).toISOString().slice(0, 10);
}
