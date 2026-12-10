// The WebSocket that tells the app what changed.
import { signal } from "@preact/signals";
import type { ServerEvent } from "./contract";
import { RpcError, session } from "./rpc";

const LOGGED_OUT = 4401;

export type Link = "off" | "connecting" | "on" | "lost" | "removed";
export const link = signal<Link>("off");

const listeners = new Set<(e: ServerEvent) => void>();
export function onEvent(listener: (e: ServerEvent) => void): () => void {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

let socket: WebSocket | undefined;
let wanted = false;
let failures = 0;
let timer: ReturnType<typeof setTimeout> | undefined;
let attempt = 0;

/** Set while the WebSocket must stay open in a hidden app. */
let keep = false;

async function connect(fresh = false): Promise<void> {
  clearTimeout(timer);
  const mine = ++attempt;
  if (link.value !== "lost") link.value = "connecting";
  let token: string;
  try {
    token = await session(fresh);
  } catch (e) {
    if (mine !== attempt) return;
    if (e instanceof RpcError && (e.code === "device_removed" || e.code === "unauthenticated")) link.value = "removed";
    else retry();
    return;
  }
  if (mine !== attempt) return;
  const ws = socket = new WebSocket(`${location.origin.replace(/^http/, "ws")}/ws`);
  ws.onopen = () => ws.send(JSON.stringify({ token }));
  ws.onmessage = (m) => {
    const event = JSON.parse(m.data) as ServerEvent;
    if (event.event === "ready") {
      failures = 0;
      link.value = "on";
    }
    for (const l of listeners) l(event);
  };
  ws.onclose = (e) => {
    if (socket !== ws) return;
    socket = undefined;
    // The first time, the token may only be too old.
    if (e.code === LOGGED_OUT && !fresh) void connect(true);
    else retry();
  };
}

function retry(): void {
  link.value = "lost";
  timer = setTimeout(connect, Math.min(30_000, 1000 * 2 ** failures++) * (0.75 + Math.random() / 2));
}

function disconnect(): void {
  clearTimeout(timer);
  attempt++;
  const ws = socket;
  socket = undefined;
  ws?.close();
  link.value = "off";
}

/** Connects while the app is visible. Hidden apps get pushes instead. */
function update(): void {
  const open = wanted && (keep || document.visibilityState === "visible");
  if (open && !socket) void connect();
  if (!open) disconnect();
}

export function start(): void {
  if (wanted) return;
  wanted = true;
  document.addEventListener("visibilitychange", update);
  addEventListener("online", update);
  update();
}

export function stop(): void {
  wanted = false;
  document.removeEventListener("visibilitychange", update);
  removeEventListener("online", update);
  disconnect();
}

export function keepOpen(on: boolean): void {
  keep = on;
  if (wanted) update();
}

/** Waits until the WebSocket is open. */
export function connected(ms = 10_000): Promise<void> {
  return new Promise((resolve, reject) => {
    let done = () => {};
    const limit = setTimeout(() => { done(); reject(new RpcError("offline", "The server can't be reached. Check the connection and try again.")); }, ms);
    done = link.subscribe((v) => {
      if (v !== "on") return;
      clearTimeout(limit);
      queueMicrotask(() => done());
      resolve();
    });
  });
}
