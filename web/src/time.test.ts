import { describe, expect, test } from "vitest";
import { addTime, DAY, localDay, localMoment, Timeline, toClock, untilClock } from "./time";

const nights = [{ weekdays: [1, 2, 3, 4, 5, 6, 7], from: "21:00", to: "07:00" }];
const at = (day: number, hour: number, minute = 0) => (day - 1) * DAY + hour * 60 + minute;
const ms = 1_800_000_000_000;
const timeline = (rules: Partial<ConstructorParameters<typeof Timeline>[0]>, now: number) =>
  new Timeline({ schedule: [], override: null, ...rules }, now, ms);
const inMinutes = (n: number) => ms / 1000 + n * 60;

test("the clock of another time zone", () => {
  const t = Date.UTC(2026, 11, 13, 22, 30); // Sunday
  expect(localMoment("UTC", t)).toBe(at(7, 22, 30));
  expect(localMoment("Asia/Yerevan", t)).toBe(at(1, 2, 30));
  expect(localMoment("UTC", Date.UTC(2026, 11, 14))).toBe(0);
  expect(localMoment("Not/AZone", t)).toBe(localMoment(undefined, t));
  expect(localDay("Asia/Yerevan", t)).toBe("2026-12-14");
  expect(localDay("UTC", Date.UTC(2027, 0, 1), 1)).toBe("2026-12-31");
});

describe("schedule", () => {
  test("a window that passes midnight and the end of the week", () => {
    expect(timeline({ schedule: nights }, at(7, 22)).mode()).toBe("locked");
    expect(timeline({ schedule: nights }, at(1, 6, 59)).mode()).toBe("locked");
    expect(timeline({ schedule: nights }, at(1, 7)).mode()).toBe("unlocked");
    expect(timeline({ schedule: nights }, at(7, 22)).nextChange()).toBe(at(8, 7));
  });
  test("equal times mean 24 hours", () => {
    const t = timeline({ schedule: [{ weekdays: [2], from: "00:00", to: "00:00" }] }, at(1, 12));
    expect(t.segments(0, 3 * DAY)).toEqual([
      { from: 0, to: DAY, mode: "unlocked" }, { from: DAY, to: 2 * DAY, mode: "locked" }, { from: 2 * DAY, to: 3 * DAY, mode: "unlocked" }]);
  });
  test("always the same mode", () => {
    expect(timeline({}, at(1, 12)).nextChange()).toBeNull();
    expect(timeline({ schedule: [{ weekdays: [1, 2, 3, 4, 5, 6, 7], from: "00:00", to: "00:00" }] }, 100).nextChange()).toBeNull();
  });
  test("overlapping windows are one stretch", () => {
    const schedule = [{ weekdays: [1], from: "08:00", to: "12:00" }, { weekdays: [1], from: "11:00", to: "15:00" }];
    expect(timeline({ schedule }, at(1, 9)).nextChange()).toBe(at(1, 15));
    expect(timeline({ schedule }, 0).segments(0, DAY).map((s) => s.mode)).toEqual(["unlocked", "locked", "unlocked"]);
  });
});

describe("override", () => {
  test("it wins until it ends", () => {
    const t = timeline({ schedule: nights, override: { mode: "unlocked", until: inMinutes(30) } }, at(1, 22));
    expect(t.mode()).toBe("unlocked");
    expect(t.nextChange()).toBe(at(1, 22, 30));
    expect(t.segments(0, DAY).map((s) => [toClock(s.from), s.mode])).toEqual([
      ["00:00", "locked"], ["07:00", "unlocked"], ["21:00", "locked"], ["22:00", "unlocked"], ["22:30", "locked"]]);
  });
  test("the next change is when the mode really changes", () => {
    expect(timeline({ schedule: nights, override: { mode: "unlocked", until: inMinutes(30) } }, at(1, 12)).nextChange()).toBe(at(1, 21));
  });
  test("an old one is ignored", () => {
    expect(timeline({ override: { mode: "locked", until: inMinutes(-1) } }, 0).active).toBeNull();
  });
});

describe("bonus and break time", () => {
  const rules = { schedule: nights, override: null };
  test("bonus starts now on a locked phone", () => {
    expect(addTime(rules, "unlocked", 30, at(1, 22), ms)).toEqual({ mode: "unlocked", until: inMinutes(30) });
  });
  test("bonus on an open phone moves the next lock", () => {
    expect(addTime(rules, "unlocked", 30, at(1, 20), ms)).toEqual({ mode: "unlocked", until: inMinutes(90) });
  });
  test("the same kind extends", () => {
    const running = { ...rules, override: { mode: "unlocked" as const, until: inMinutes(10) } };
    expect(addTime(running, "unlocked", 30, at(1, 22), ms)?.until).toBe(inMinutes(40));
  });
  test("the opposite kind starts now", () => {
    const running = { ...rules, override: { mode: "unlocked" as const, until: inMinutes(10) } };
    expect(addTime(running, "locked", 30, at(1, 12), ms)).toEqual({ mode: "locked", until: inMinutes(30) });
  });
  test("nothing to add if the mode never ends", () => {
    expect(addTime({ schedule: [], override: null }, "unlocked", 30, 0, ms)).toBeNull();
  });
  test("until a time of day", () => {
    expect(untilClock("unlocked", "01:00", at(1, 23), ms).until).toBe(inMinutes(120));
  });
});
