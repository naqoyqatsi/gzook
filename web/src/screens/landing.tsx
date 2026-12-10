// The page that visitors see before they have a family. Its diagrams use the
// same schedule code as the app.
import { useEffect, useMemo, useRef, useState } from "preact/hooks";
import type { Schedule } from "../contract";
import { addTime, DAY, dayName, type Mode, showClock, Timeline } from "../time";
import { Hours, Ribbon } from "../ui";
import "./landing.css";

const SOURCE = "https://github.com/naqoyqatsi/gzook";

const everyDay = [1, 2, 3, 4, 5, 6, 7];
const nights = { weekdays: everyDay, from: "21:00", to: "07:00" };
const schedule: Schedule = [nights, { weekdays: [1, 2, 3, 4, 5], from: "09:00", to: "13:00" }];
// What the child does on the example day, with the hours.
const parts: [string, number, number][] = [["Sleep", 0, 7], ["School", 9, 13], ["Free time", 13, 21], ["Sleep", 21, 24]];
// The demo shows a Wednesday.
const day = 2 * DAY;
const base = 1_800_000_000_000;
const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;

/** Reports once that an element has been scrolled into view. */
function useSeen<T extends Element>() {
  const ref = useRef<T>(null);
  const [seen, setSeen] = useState(false);
  useEffect(() => {
    const observer = new IntersectionObserver(([e]) => {
      if (!e!.isIntersecting) return;
      setSeen(true);
      observer.disconnect();
    }, { threshold: 0.5 });
    observer.observe(ref.current!);
    return () => observer.disconnect();
  }, []);
  return { ref, seen };
}

const tiles = {
  Phone: "M8 4l3 4-2 2c1 2 3 4 5 5l2-2 4 3c0 2-1 4-3 4C10 20 4 13 4 7c0-2 2-3 4-3z",
  Maps: "M12 21c4-5 6-8 6-11a6 6 0 10-12 0c0 3 2 6 6 11zM12 8v4",
  Chat: "M4 5h16v11H11l-5 4v-4H4z",
  Games: "M7 8h10a4 4 0 014 5l-1 4-4-2H8l-4 2-1-4a4 4 0 014-5zM8 10v3M6.500 11.500h3M16 11.500h.500",
  Video: "M4 5h16v14H4zM10 9l5 3-5 3z",
  Music: "M9 18V6l10-2v12M9 18a2.500 2.500 0 11-5 0 2.500 2.500 0 015 0zM19 16a2.500 2.500 0 11-5 0 2.500 2.500 0 015 0z",
} as const;
type Tile = keyof typeof tiles;
const alwaysThere: Tile[] = ["Phone", "Maps"];

const AppIcon = ({ name }: { name: Tile }) => (
  <svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><path d={tiles[name]} /></svg>
);

function ChildPhone({ mode, time, text }: { mode: Mode; time: number; text: string }) {
  return (
    <div class="l-phone" aria-hidden="true">
      <p class="l-phone-time">{showClock(time)}</p>
      <p class="l-phone-text">{text}</p>
      <ul>
        {(Object.keys(tiles) as Tile[]).map((name) => (
          <li key={name} class={mode === "locked" && !alwaysThere.includes(name) ? "away" : ""}><AppIcon name={name} />{name}</li>
        ))}
      </ul>
    </div>
  );
}

interface Added { start: number; end: number; mode: Mode }

/** The demo day, with bonus or break time that a visitor added. */
function timelineAt(moment: number, added?: Added): Timeline {
  const running = added && moment >= added.start && moment < added.end;
  return new Timeline({ schedule, override: running ? { mode: added.mode, until: base / 1000 + (added.end - moment) * 60 } : null }, moment, base);
}

function Hero() {
  const [time, setTime] = useState(calm ? 20 * 60 : 6 * 60);
  const [added, setAdded] = useState<Added>();
  const sweep = useRef(0);
  const stop = () => cancelAnimationFrame(sweep.current);

  // Plays the day once, up to the evening.
  useEffect(() => {
    if (calm) return;
    const [from, to, length] = [6 * 60, 20 * 60, 6000];
    let first: number | undefined;
    const step = (t: number) => {
      first ??= t + 600;
      const part = Math.min(1, Math.max(0, (t - first) / length));
      setTime(Math.round(from + (to - from) * part));
      if (part < 1) sweep.current = requestAnimationFrame(step);
    };
    sweep.current = requestAnimationFrame(step);
    return stop;
  }, []);

  const moment = day + time;
  const now = timelineAt(moment, added);
  const mode = now.mode();
  const end = now.nextChange()!;
  const state = `${mode === "locked" ? "Locked" : "Open"} until ${showClock(end)}`;
  const whole = useMemo(() => timelineAt(added?.start ?? day, added), [added]);
  const add = (m: Mode) => {
    stop();
    const o = addTime({ schedule, override: now.active }, m, 30, moment, base)!;
    setAdded({ start: moment, end: moment + (o.until - base / 1000) / 60, mode: m });
  };

  return (
    <section class={`l-hero ${mode}`}>
      <header class="l-top">
        <span class="l-name">gzook</span>
        <div class="l-links"><a href={SOURCE}>GitHub</a><a href="#/join">Join my family</a></div>
      </header>
      <div class="l-hero-main">
        <div>
          <h1>A day with time for everything</h1>
          <p class="l-lead">gzook helps your child stay organized. Plan together when the phone is for play and when it rests for school and sleep. Their Android phone follows the plan.</p>
          <div class="l-actions">
            <a class="button" href="#/create">Set up a new family</a>
            <a class="button plain" href="#/recover">I have a recovery code</a>
          </div>
          <p class="l-note">gzook is <a href={SOURCE}>open source</a>. The parent app is ready, and the app for the child's phone is still being built.</p>
        </div>
        <ChildPhone mode={mode} time={time} text={state} />
      </div>
      <div class="l-day">
        <p class="l-day-state" aria-live="off">{showClock(time)}. {state}.</p>
        <div class="l-parts" aria-hidden="true">
          {parts.map(([name, from, to]) => <span key={from} style={{ left: `${(from / 24) * 100}%`, width: `${((to - from) / 24) * 100}%` }}>{name}</span>)}
        </div>
        <div class="l-track">
          <Ribbon timeline={whole} day={day} now={moment} label="An example day" />
          <input type="range" min={0} max={DAY - 1} step={5} value={time} aria-label="Time of day" aria-valuetext={`${showClock(time)}, ${state}`}
            onPointerDown={stop} onInput={(e) => { stop(); setTime(Number(e.currentTarget.value)); }} />
        </div>
        <Hours />
        <div class="l-actions">
          <button type="button" class="button" onClick={() => add("unlocked")}>30 min bonus</button>
          <button type="button" class="button" onClick={() => add("locked")}>30 min break</button>
          {added ? <button type="button" class="button plain" onClick={() => { stop(); setAdded(undefined); }}>Back to schedule</button>
            : <span class="l-hint">Drag the line through the day</span>}
        </div>
      </div>
    </section>
  );
}

const kinds: [string, string, Schedule][] = [
  ["Allowed", "Works even when the phone is locked, like calls and maps.", []],
  ["Schedule", "Works while the phone is open. This is how every app starts.", schedule],
  ["Blocked", "Never works, whatever the time.", [{ weekdays: everyDay, from: "00:00", to: "00:00" }]],
];

function Apps() {
  return (
    <section class="l-section">
      <h2>The right apps at the right time</h2>
      <div class="l-kinds">
        {kinds.map(([name, text, windows]) => (
          <div key={name}>
            <h3>{name}</h3>
            <Ribbon timeline={new Timeline({ schedule: windows, override: null }, day, base)} day={day} label={name} />
            <p>{text}</p>
          </div>
        ))}
      </div>
    </section>
  );
}

/** A change travels from one parent to the child and the other parent. */
function Change() {
  const { ref, seen } = useSeen<HTMLDivElement>();
  const [open, setOpen] = useState(false);
  const [trip, setTrip] = useState(0);
  const [arrived, setArrived] = useState(false);
  const send = () => {
    setArrived(false);
    setTrip((n) => n + 1);
  };
  useEffect(() => { if (seen) send(); }, [seen]);
  useEffect(() => {
    if (!trip) return;
    const t = setTimeout(() => {
      setOpen((o) => !o);
      setArrived(true);
    }, calm ? 0 : 1100);
    return () => clearTimeout(t);
  }, [trip]);
  const what = open ? "bonus time" : "break time";
  return (
    <section class="l-section">
      <h2>Plans change, and everyone knows</h2>
      <p class="l-lead">Sam finished homework early? Alex gives bonus time, Sam's phone opens within moments, and Kim gets a message about it.</p>
      <div class="l-net" ref={ref}>
        <svg viewBox="0 0 100 100" preserveAspectRatio="none" aria-hidden="true"><path d="M15 50L85 22M15 50L85 78" /></svg>
        {trip > 0 && !calm && <div key={trip} aria-hidden="true"><i class="l-dot to-child" /><i class="l-dot to-parent" /></div>}
        <div class="l-node" style={{ left: "15%", top: "50%" }}><b>Alex</b><span>parent</span></div>
        <div class="l-node" style={{ left: "85%", top: "78%" }}><b>Kim</b><span>parent</span></div>
        <div class={`l-node child ${open ? "unlocked" : "locked"}`} style={{ left: "85%", top: "22%" }}><b>Sam</b><span>{open ? "open" : "locked"}</span></div>
        <p class={`l-told ${arrived ? "shown" : ""}`} role="status">{arrived ? `Alex gave Sam ${what}` : ""}</p>
      </div>
      <button type="button" class="button" disabled={trip > 0 && !arrived} onClick={send}>{open ? "Start break time" : "Give bonus time"}</button>
    </section>
  );
}

const wave = [5, 9, 14, 8, 18, 24, 13, 20, 28, 16, 10, 22, 15, 26, 12, 19, 8, 13, 6, 10];

function Listening() {
  return (
    <section class="l-band">
      <div class="l-section l-split">
        <div>
          <h2>Check in when you're worried, never in secret</h2>
          <p class="l-lead">You can hear what's around your child's phone. Your child sees your name for as long as you listen, and the other parents are told when you start.</p>
          <p class="l-lead">gzook has no record button and stores no sound.</p>
        </div>
        <div class="l-listen" role="img" aria-label="A notification on the child's phone: Alex is listening">
          <div class="l-wave">{wave.map((h, i) => <i key={i} style={{ height: `${h * 3}%`, animationDelay: `${(i * 137) % 900}ms` }} />)}</div>
          <div class="l-notice"><b>Alex is listening</b><span>You'll see this until it ends.</span></div>
        </div>
      </div>
    </section>
  );
}

const week = [95, 70, 120, 60, 135, 190, 160];
const used: [string, number][] = [["Games", 70], ["Video", 40], ["Chat", 25]];

function Reports() {
  const { ref, seen } = useSeen<HTMLDivElement>();
  return (
    <section class="l-section l-split">
      <div>
        <h2>Look back at the week together</h2>
        <p class="l-lead">See the screen time for each app and day, and talk about what should change. You can also see the notifications your child gets, and uninstall an app from your own phone.</p>
      </div>
      <div ref={ref} class={`l-usage ${seen ? "seen" : ""}`} role="img" aria-label="Example: screen time on each day of a week, most on Saturday">
        <div class="l-bars">{week.map((m, i) => <span key={i}><i style={{ height: `${m / 2}%`, transitionDelay: `${i * 60}ms` }} />{dayName(i + 1, "short")}</span>)}</div>
        <ul>{used.map(([name, m]) => <li key={name}><span>{name}</span><i style={{ width: `${(m / 70) * 60}%` }} /><span>{m} min</span></li>)}</ul>
      </div>
    </section>
  );
}

// Width of each bar in percent.
const kept: [string, string, number][] = [
  ["Sound from listening", "never stored", 0],
  ["Notifications", "7 days", 7],
  ["App usage", "90 days", 62],
  ["Rules and names", "until you delete them", 100],
];

function Data() {
  return (
    <section class="l-section">
      <h2>Old reports delete themselves</h2>
      <ul class="l-kept">
        {kept.map(([what, time, width]) => (
          <li key={what}><b>{what}</b><span>{time}</span>{width ? <i style={{ width: `${width}%` }} /> : <i class="none" />}</li>
        ))}
      </ul>
      <p class="l-lead">You can download or delete everything at any time. A gzook server can read the data it keeps, so if you'd rather not trust ours, you can run your own.</p>
    </section>
  );
}

const code: [string, string, string][] = [
  ["The parent app", "What you see and tap", "/tree/main/web"],
  ["The server", "What keeps your family's data, and how to run your own", "/tree/main/server"],
  ["The plan", "What we decided, and why", "/tree/main/plan"],
  ["Issues", "Report a problem or suggest something", "/issues"],
];

function OpenSource() {
  return (
    <section class="l-open">
      <div class="l-section l-split">
        <div>
          <h2>Open source, so you don't have to take our word for it</h2>
          <p class="l-lead">An app this close to your child should have nothing to hide. Anyone can read gzook's code, check what it does, and improve it.</p>
          <div class="l-actions"><a class="button main" href={SOURCE}>See the code on GitHub</a></div>
        </div>
        <ul class="l-code">
          {code.map(([name, text, path]) => <li key={path}><a href={SOURCE + path}><b>{name}</b><span>{text}</span></a></li>)}
        </ul>
      </div>
    </section>
  );
}

export function Landing() {
  return (
    <main class="landing">
      <Hero />
      <Apps />
      <Change />
      <Listening />
      <Reports />
      <Data />
      <OpenSource />
      <section class="l-end">
        <h2>Find a rhythm that fits your family</h2>
        <p class="l-lead">New families need an invite code from the person who runs this server.</p>
        <div class="l-actions">
          <a class="button main" href="#/create">I have an invite code</a>
        </div>
      </section>
    </main>
  );
}
