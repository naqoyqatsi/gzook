// Listening to a child's phone over WebRTC. The phone sends the offer.
import { signal } from "@preact/signals";
import type { IceServers, ServerEvent } from "./contract";
import { connected, keepOpen, link, onEvent } from "./live";
import { call, RpcError } from "./rpc";

/** How long the sound may be gone before listening ends. */
const GRACE = 30_000;

type Reason = Extract<ServerEvent, { event: "listen.ended" }>["reason"];
type Signal = { description?: RTCSessionDescriptionInit; candidate?: RTCIceCandidateInit };

export type Listening =
  | { state: "connecting" | "live" | "lost"; device: string }
  | { state: "ended"; device: string; text: string };

export const listening = signal<Listening | undefined>(undefined);

const endings: Record<Reason, string> = {
  stopped: "Listening ended.",
  mic_unavailable: "The phone can't use its microphone right now, for example because of a call.",
  connection_lost: "The connection to the phone was lost.",
  replaced: "Listening ended because you started it somewhere else.",
  device_removed: "The phone was removed from the family.",
  server_stopping: "The server is restarting. Try again in a minute.",
};

interface Session { id: string; device: string; audio: HTMLAudioElement; pc?: RTCPeerConnection; lost?: ReturnType<typeof setTimeout>; early: Signal[]; off: (() => void)[] }
let current: Session | undefined;

export async function startListening(device: string): Promise<void> {
  if (current) await stopListening();
  // The element is made during the tap, so the browser lets it play later.
  const audio = new Audio();
  audio.autoplay = true;
  const s: Session = { id: crypto.randomUUID(), device, audio, early: [], off: [] };
  current = s;
  listening.value = { state: "connecting", device };
  keepOpen(true);
  s.off.push(onEvent((e) => handle(s, e)), link.subscribe((v) => { if (v === "lost") lost(s); }));
  lost(s);
  try {
    await connected();
    const { ice_servers } = await call("listen.start", { listen_id: s.id, device_id: device });
    if (current !== s) return void call("listen.stop", { listen_id: s.id, reason: "stopped" }).catch(() => {});
    open(s, ice_servers);
  } catch (e) {
    const offline = e instanceof RpcError && e.code === "device_offline";
    end(s, offline ? "The phone isn't connected. Try again when it's online." : e instanceof Error ? e.message : String(e));
  }
}

export async function stopListening(): Promise<void> {
  const s = current;
  if (!s) return;
  end(s, endings.stopped);
  await call("listen.stop", { listen_id: s.id, reason: "stopped" }).catch(() => {});
}

function open(s: Session, iceServers: IceServers): void {
  const pc = s.pc = new RTCPeerConnection({ iceServers });
  pc.onicecandidate = (e) => { if (e.candidate) send(s, { candidate: e.candidate.toJSON() }); };
  pc.ontrack = (e) => {
    s.audio.srcObject = new MediaStream([e.track]);
    s.audio.play().catch(() => {});
  };
  pc.onconnectionstatechange = () => {
    if (pc.connectionState === "connected") {
      clearTimeout(s.lost);
      s.lost = undefined;
      listening.value = { state: "live", device: s.device };
    } else if (pc.connectionState === "disconnected" || pc.connectionState === "failed") {
      listening.value = { state: "lost", device: s.device };
      lost(s);
    }
  };
  for (const data of s.early.splice(0)) void receive(s, data);
}

/** Ends the session unless the connection comes back in time. */
function lost(s: Session): void {
  s.lost ??= setTimeout(() => {
    if (current !== s) return;
    void call("listen.stop", { listen_id: s.id, reason: "connection_lost" }).catch(() => {});
    end(s, endings.connection_lost);
  }, GRACE);
}

function send(s: Session, data: Signal): void {
  call("listen.signal", { listen_id: s.id, data }).catch(() => {});
}

// Signals are handled one after another, because a candidate needs the
// description that came before it.
let queue = Promise.resolve();

function receive(s: Session, data: Signal): Promise<void> {
  queue = queue.then(async () => {
    const { pc } = s;
    if (current !== s || !pc) return;
    if (data.candidate) await pc.addIceCandidate(data.candidate);
    if (data.description) {
      await pc.setRemoteDescription(data.description);
      await pc.setLocalDescription();
      send(s, { description: pc.localDescription!.toJSON() });
    }
  }).catch((e) => console.warn("listening:", e));
  return queue;
}

function handle(s: Session, e: ServerEvent): void {
  if (e.event === "listen.signal" && e.listen_id === s.id) {
    if (s.pc) void receive(s, e.data as Signal);
    else s.early.push(e.data as Signal);
  } else if (e.event === "listen.ended" && e.listen_id === s.id) {
    end(s, endings[e.reason]);
  } else if (e.event === "ready" && s.pc) {
    call("listen.check", { listen_id: s.id }).then(() => {
      if (s.pc?.connectionState !== "connected") return;
      clearTimeout(s.lost);
      s.lost = undefined;
    }, (error) => {
      if (error instanceof RpcError && error.code === "not_found") end(s, endings.connection_lost);
    });
  }
}

function end(s: Session, text: string): void {
  if (current !== s) return;
  current = undefined;
  clearTimeout(s.lost);
  for (const off of s.off) off();
  s.pc?.close();
  s.audio.srcObject = null;
  keepOpen(false);
  listening.value = { state: "ended", device: s.device, text };
}
