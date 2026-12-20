import { signal } from "@preact/signals";
import type { ComponentChildren } from "preact";
import { useEffect, useId, useRef, useState } from "preact/hooks";
import { errorText, toast } from "./state";
import { showClock, Timeline } from "./time";

// Pages are addressed by the part of the URL after #, such as #/device/<id>.
const readPage = () => location.hash.replace(/^#\/?/, "").split("/").map(decodeURIComponent);
export const page = signal(readPage());

/** Deeper pages slide in from the right and back out to it. Tabs cross-fade. */
function direction(from: string[], to: string[]): "forward" | "back" | "tab" {
  const depth = (p: string[]) => p.filter(Boolean).length;
  // A phone's pages belong to the Phones tab, whose address is empty.
  const tab = (p: string[]) => (p[0] === "device" ? "" : p[0]);
  if (tab(from) !== tab(to)) return "tab";
  return depth(to) >= depth(from) ? "forward" : "back";
}

addEventListener("hashchange", () => {
  const next = readPage();
  const show = async () => {
    page.value = next;
    scrollTo(0, 0);
    // Preact renders after a microtask, and the new page must be in place before the transition takes its picture.
    await new Promise((r) => setTimeout(r));
  };
  const reduced = matchMedia("(prefers-reduced-motion: reduce)").matches;
  if (!document.startViewTransition || reduced) return void show();
  document.documentElement.dataset.nav = direction(page.value, next);
  document.startViewTransition(show);
});

// The top bar gets a shadow once the page scrolls under it.
addEventListener("scroll", () => document.documentElement.classList.toggle("scrolled", scrollY > 4), { passive: true });
export const go = (hash: string) => (location.hash = hash);

const icons = {
  back: "M15 5l-7 7 7 7",
  next: "M9 5l7 7-7 7",
  plus: "M12 5v14M5 12h14",
  tasks: "M4 7l2 2 4-4M4 16l2 2 4-4M13 7h7M13 16h7",
  close: "M6 6l12 12M18 6L6 18",
  phone: "M7 3h10v18H7zM11 18h2",
  screen: "M3 5h18v11H3zM8 20h8M12 16v4",
  bell: "M6 17V11a6 6 0 0112 0v6l1.500 1h-15zM10 21h4",
  people: "M8.500 11a3.500 3.500 0 100-7 3.500 3.500 0 000 7zM2.500 20c0-4 2.500-6 6-6s6 2 6 6M15.500 4.500a3.200 3.200 0 010 6M17.500 14.500c2.500.600 4 2.500 4 5.500",
} as const;

export const Icon = ({ name }: { name: keyof typeof icons }) => (
  <svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><path d={icons[name]} /></svg>
);

export function Header({ title, back }: { title: string; back?: string }) {
  useEffect(() => { document.title = `${title} - gzook`; }, [title]);
  return (
    <header class={`header ${back ? "" : "top"}`}>
      {back && <a class="icon-button" href={back} aria-label="Back"><Icon name="back" /></a>}
      <h1>{title}</h1>
    </header>
  );
}

/** A button that can't be pressed again until its action is done. */
export function Button({ action, kind = "", disabled, children }: {
  action: () => unknown; kind?: "" | "main" | "danger" | "plain" | "item" | "item bad"; disabled?: boolean; children: ComponentChildren;
}) {
  const [busy, setBusy] = useState(false);
  const press = async () => {
    setBusy(true);
    try {
      await action();
    } catch (e) {
      toast(errorText(e), true);
    } finally {
      setBusy(false);
    }
  };
  return <button type="button" class={`button ${kind}`} disabled={disabled || busy} aria-busy={busy} onClick={press}>{children}{kind === "item" && <Icon name="next" />}</button>;
}

/** A dialog that slides up from the bottom of a phone's screen. */
export function Sheet({ title, close, children }: { title: string; close: () => void; children: ComponentChildren }) {
  const ref = useRef<HTMLDialogElement>(null);
  const id = useId();
  useEffect(() => ref.current!.showModal(), []);
  return (
    <dialog ref={ref} class="sheet" aria-labelledby={id} onClose={close} onClick={(e) => { if (e.target === ref.current) close(); }}>
      <div class="sheet-body">
        <span class="sheet-handle" aria-hidden="true" />
        <div class="sheet-head">
          <h2 id={id}>{title}</h2>
          <button type="button" class="icon-button" aria-label="Close" onClick={close}><Icon name="close" /></button>
        </div>
        {children}
      </div>
    </dialog>
  );
}

/** Asks before something that can't be undone. */
export function Confirm({ title, text, label, action, close }: {
  title: string; text: string; label: string; action: () => Promise<unknown>; close: () => void;
}) {
  return (
    <Sheet title={title} close={close}>
      <p>{text}</p>
      <Button kind="danger" action={async () => { await action(); close(); }}>{label}</Button>
    </Sheet>
  );
}

export function Field({ label, hint, value, set, ...rest }: {
  label: string; hint?: string; value: string; set: (v: string) => void;
  autocomplete?: string; autocapitalize?: "off" | "characters"; required?: boolean; maxLength?: number;
}) {
  const id = useId();
  return (
    <div class="field">
      <label for={id}>{label}</label>
      <input id={id} value={value} onInput={(e) => set(e.currentTarget.value)} aria-describedby={hint ? `${id}-hint` : undefined} {...rest} />
      {hint && <p class="hint" id={`${id}-hint`}>{hint}</p>}
    </div>
  );
}

export function Form({ submit, label, disabled, children }: {
  submit: () => Promise<unknown>; label: string; disabled?: boolean; children: ComponentChildren;
}) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  return (
    <form onSubmit={async (e) => {
      e.preventDefault();
      setBusy(true);
      setError("");
      try {
        await submit();
      } catch (x) {
        setError(errorText(x));
      } finally {
        setBusy(false);
      }
    }}>
      {children}
      {error && <p class="error" role="alert">{error}</p>}
      <button class="button main" disabled={disabled || busy} aria-busy={busy}>{label}</button>
    </form>
  );
}

export function Choice<T extends string>({ label, options, value, set }: {
  label: string; options: [T, string][]; value: T; set: (v: T) => void;
}) {
  const name = useId();
  return (
    <fieldset class="choice">
      <legend class="hidden">{label}</legend>
      {options.map(([v, text]) => (
        <label key={v}>
          <input type="radio" name={name} checked={v === value} onChange={() => set(v)} />
          <span>{text}</span>
        </label>
      ))}
    </fieldset>
  );
}

export function Toggle({ label, hint, on, set, disabled }: {
  label: string; hint?: string; on: boolean; set: (on: boolean) => void; disabled?: boolean;
}) {
  return (
    <label class="toggle">
      <span>{label}{hint && <small>{hint}</small>}</span>
      <input type="checkbox" role="switch" checked={on} disabled={disabled}
        onChange={(e) => { e.currentTarget.checked = on; set(!on); }} />
    </label>
  );
}

/** One day as a strip: yellow while the phone is open, indigo while locked. */
export function Ribbon({ timeline, day, now, label }: { timeline: Timeline; day: number; now?: number; label: string }) {
  const segments = timeline.segments(day, day + 1440);
  const text = segments.map((s) => `${s.mode === "locked" ? "locked" : "open"} ${showClock(s.from)} to ${showClock(s.to)}`).join(", ");
  return (
    <div class="ribbon" role="img" aria-label={`${label}: ${text}`}>
      {segments.map((s) => <span key={s.from} class={s.mode} style={{ flexGrow: s.to - s.from }} />)}
      {now !== undefined && <i style={{ left: `${((now - day) / 1440) * 100}%` }} />}
    </div>
  );
}

export const Hours = () => (
  <div class="hours" aria-hidden="true">{[0, 6, 12, 18, 24].map((h) => <span key={h}>{showClock(h * 60)}</span>)}</div>
);
