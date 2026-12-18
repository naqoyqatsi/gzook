// The page that visitors see before they have a family. Its diagrams use the
// same schedule code as the app.
import type { ComponentChildren } from "preact";
import { useEffect, useMemo, useRef, useState } from "preact/hooks";
import type { Schedule } from "../contract";
import { rulesText } from "../messages";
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
  const state = mode === "locked" ? `Opens at ${showClock(end)}` : `Open until ${showClock(end)}`;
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
          <p class="l-note">gzook is <a href={SOURCE}>open source</a>, with an app for the parent's phone and one for the child's.</p>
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

// The change demo happens at 18:00 on the example day, while the phone is open.
const evening = day + 18 * 60;
type Step = "bonus" | "break" | "schedule";
const steps: [Step, string][] = [["bonus", "Bonus time"], ["break", "Break time"], ["schedule", "Back to schedule"]];

function eveningAfter(step: Step): Timeline {
  const rules = { schedule, override: null };
  const override = step === "schedule" ? null : addTime(rules, step === "bonus" ? "unlocked" : "locked", 30, evening, base);
  return new Timeline({ schedule, override }, evening, base);
}

const stateOf = (t: Timeline) => t.mode() === "locked" ? `Opens at ${showClock(t.nextChange()!)}` : `Open until ${showClock(t.nextChange()!)}`;

/** A small picture of the parent app's home page. */
function ParentPhone({ who, timeline, children }: { who: string; timeline: Timeline; children?: ComponentChildren }) {
  return (
    <div class="l-mini">
      <p class="l-mini-top"><b>{who}</b><span>{showClock(18 * 60)}</span></p>
      <div class={`l-mini-panel ${timeline.mode()}`}>
        <span>Sam, Sam's phone</span>
        <b>{stateOf(timeline)}</b>
        <Ribbon timeline={timeline} day={day} now={evening} label="Today" />
      </div>
      {children}
    </div>
  );
}

/** A change travels from one parent to the child and the other parent. */
function Change() {
  const { ref, seen } = useSeen<HTMLDivElement>();
  // What Alex chose, and whether it has reached the other phones yet.
  const [chosen, setChosen] = useState<Step>("schedule");
  const [arrived, setArrived] = useState<Step>("schedule");
  const [trip, setTrip] = useState(0);
  const choose = (step: Step) => {
    setChosen(step);
    setTrip((n) => n + 1);
  };
  // Shows the first change by itself once the section is in view.
  useEffect(() => { if (seen) choose("bonus"); }, [seen]);
  useEffect(() => {
    if (!trip) return;
    const t = setTimeout(() => setArrived(chosen), calm ? 0 : 900);
    return () => clearTimeout(t);
  }, [trip]);
  const sent = eveningAfter(chosen);
  const there = eveningAfter(arrived);
  const travelling = chosen !== arrived;
  return (
    <section class="l-section">
      <h2>Plans change, and everyone knows</h2>
      <p class="l-lead">Homework done early? Give bonus time. Dinner's ready? Start a break. Sam's phone follows within moments, and the other parents see the change, so nobody is surprised and nobody has to ask.</p>
      <div ref={ref} class={`l-change ${travelling ? "travelling" : ""}`}>
        <figure class="l-who alex">
          <ParentPhone who="Alex" timeline={sent}>
            <div class="l-mini-actions" role="group" aria-label="Try it: change Sam's evening">
              {steps.map(([step, label]) => (
                <button type="button" key={step} aria-pressed={chosen === step} onClick={() => choose(step)}>{label}</button>
              ))}
            </div>
          </ParentPhone>
          <figcaption>Alex changes the plan</figcaption>
        </figure>
        <div class="l-wire" aria-hidden="true">{travelling && <i key={trip} />}</div>
        <figure class="l-who sam">
          <ChildPhone mode={there.mode()} time={18 * 60} text={stateOf(there)} />
          <figcaption>Sam's phone follows</figcaption>
        </figure>
        <figure class="l-who kim">
          <ParentPhone who="Kim" timeline={there}>
            {trip > 0 && !travelling && (
              <p key={trip} class="l-mini-toast" role="status">{rulesText("Alex", "Sam's phone", ["override"])}</p>
            )}
          </ParentPhone>
          <figcaption>Kim sees it too</figcaption>
        </figure>
      </div>
      <ul class="l-facts">
        <li>
          <h3>Bonus and break time</h3>
          <p>Add 15 minutes, up to 2 hours, or time until a clock time you choose. It ends by itself and the schedule carries on, or you go back to the schedule early.</p>
        </li>
        <li>
          <h3>Even without internet</h3>
          <p>Sam's phone keeps following the plan it has, on its own clock, and picks up changes as soon as it's back online.</p>
        </li>
        <li>
          <h3>Two parents, one plan</h3>
          <p>Every parent sees who changed what. If two of you edit the same schedule at once, gzook shows you the other one's version before you save yours.</p>
        </li>
      </ul>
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

const todo: [string, string][] = [["Feed the cat", "16:00 · 15 min"], ["Homework", "17:00 · 1 h"], ["Read a chapter", ""]];

/** The snail from the child's home screen, with a parcel for each task left. */
function Snail({ left }: { left: number }) {
  return (
    <svg class={`l-snail ${left ? "" : "done"}`} viewBox="0 0 96 72" aria-hidden="true">
      <path class="body" d="M6 66 Q4 56 14 54 L16 40 Q18 30 28 30 Q38 30 38 42 L38 54 H82 Q92 56 90 66 Z" />
      <circle class="shell" cx="62" cy="44" r="19" />
      <path class="swirl" d="M62 44 m0 -9 a9 9 0 1 1 -8 5 a5 5 0 1 1 8 -1" />
      {left ? <>
        <path class="eye" d="M22 32 L18 16 M32 32 L36 16" />
        <circle cx="18" cy="15" r="3.5" /><circle cx="36" cy="15" r="3.5" />
      </> : <path class="eye" d="M19 40 h5 M29 40 h5" />}
      <path class="eye" d="M22 47 q5 4 10 0" />
      {[0, 1, 2].map((i) => <rect key={i} class={i < left ? "" : "off"} x={54 + (i % 2) * 3} y={14 - i * 9} width="16" height="9" rx="2" />)}
      {!left && <text x="38" y="24">z</text>}
    </svg>
  );
}

function Tasks() {
  const [done, setDone] = useState<boolean[]>([false, false, false]);
  const left = done.filter((d) => !d).length;
  return (
    <section class="l-section l-split l-tasks">
      <div>
        <h2>A to-do list without nagging</h2>
        <p class="l-lead">You plan, the phone reminds once, and a snail carries what's left.</p>
      </div>
      <div class="l-todo">
        <figure class="l-planner">
          <p class="l-planner-top"><b>Alex plans</b><span>for Sam</span></p>
          {todo.map(([title, time]) => <p key={title} class="l-plan"><b>{title}</b><span>{time || "any time"}</span></p>)}
        </figure>
        <div class="l-arrow" aria-hidden="true" />
        <figure class="l-sam" aria-label="Sam's phone: tap a task to check it off">
          <Snail left={left} />
          <ul>
            {todo.map(([title], i) => (
              <li key={title}>
                <label><input type="checkbox" checked={done[i]} onChange={() => setDone(done.map((d, j) => j === i ? !d : d))} />{title}</label>
              </li>
            ))}
          </ul>
          <p class="l-hint">{left ? "Tap a task" : "All done. The snail naps."}</p>
        </figure>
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

const forGzook: [string, string][] = [
  ["No Google account for your child", "The phone doesn't sign in to Google, and your family's data stays on a gzook server, not with Google."],
  ["Any phone with Android 9 or later", "gzook doesn't need Google's services, so it also works on phones that come without them."],
  ["It can't be switched off on the phone", "gzook runs the phone from its first setup screen. The phone can't remove it, reset itself or change its clock to get around the plan. Only a parent lets it go, by removing the phone in gzook."],
  ["Open source", "Anyone can read what gzook does. You can run your own server and trust no one else with your family's data."],
];

const forFamilyLink: [string, string][] = [
  ["Keep the phone as it is", "gzook needs a new phone or one reset to factory settings. Family Link supervises the phone your child already uses."],
  ["Location, web filters and app approval", "gzook doesn't show where the phone is, filter websites or ask you before an app is installed."],
  ["Daily time limits", "gzook works with a plan for when the phone is open, not with a number of hours per day."],
  ["Proven at scale", "Family Link is made by Google and used by millions of families. gzook is new."],
];

/** An honest comparison with the tool most parents already know. */
function Compare() {
  return (
    <section class="l-section">
      <h2>Why gzook instead of Family Link?</h2>
      <p class="l-lead">Google Family Link is free, polished and works well for many families. If it does what you need, keep it. gzook is for families who want something different.</p>
      <div class="l-compare">
        <div class="l-side ours">
          <h3>Choose gzook for</h3>
          <ul>{forGzook.map(([title, text]) => <li key={title}><b>{title}</b><span>{text}</span></li>)}</ul>
        </div>
        <div class="l-side theirs">
          <h3>Family Link may suit you better for</h3>
          <ul>{forFamilyLink.map(([title, text]) => <li key={title}><b>{title}</b><span>{text}</span></li>)}</ul>
        </div>
      </div>
    </section>
  );
}

const code: [string, string, string][] = [
  ["The parent app", "What you see and tap", "/tree/main/web"],
  ["The server", "What keeps your family's data, and how to run your own", "/tree/main/server"],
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
      <Tasks />
      <Listening />
      <Reports />
      <Data />
      <Compare />
      <OpenSource />
      <section class="l-end">
        <h2>Find a rhythm that fits your family</h2>
        <p class="l-lead">New families need an invite code from the person who runs this server.</p>
        <div class="l-actions">
          <a class="button main" href="#/create">I have an invite code</a>
          <a class="button plain" href="#/apps">gzook apps</a>
        </div>
      </section>
    </main>
  );
}
