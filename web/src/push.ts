// Push notifications on this device.
import { signal } from "@preact/signals";
import * as db from "./db";
import { call } from "./rpc";

export interface PushSettings {
  on: boolean;
  relayed: boolean;
}

export const pushSettings = signal<PushSettings>({ on: false, relayed: false });

export const isIos = /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
export const isInstalled = matchMedia("(display-mode: standalone)").matches;
export const pushAvailable = "serviceWorker" in navigator && "PushManager" in window;

function decode(text: string): Uint8Array<ArrayBuffer> {
  return Uint8Array.from(atob(text.replace(/-/g, "+").replace(/_/g, "/")), (c) => c.charCodeAt(0));
}

async function subscribe(relayed: boolean): Promise<void> {
  const { pushManager } = await navigator.serviceWorker.ready;
  const key = decode((await call("push.getKey", {})).public_key);
  let current = await pushManager.getSubscription();
  // A subscription belongs to one server key.
  if (current && new Uint8Array(current.options.applicationServerKey ?? []).join() !== key.join()) {
    await current.unsubscribe();
    current = null;
  }
  current ??= await pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: key });
  const { endpoint, keys } = current.toJSON();
  await call("push.subscribe", { endpoint: endpoint!, p256dh: keys!.p256dh!, auth: keys!.auth!, relayed_notifications: relayed });
}

export async function setPush(next: PushSettings): Promise<void> {
  if (next.on) {
    if ((await Notification.requestPermission()) !== "granted") {
      throw new Error("Notifications are blocked for this site. Allow them in the browser's settings, then try again.");
    }
    await subscribe(next.relayed);
  } else {
    await call("push.unsubscribe", {});
    await (await (await navigator.serviceWorker.ready).pushManager.getSubscription())?.unsubscribe();
  }
  pushSettings.value = next;
  await db.save("push", next);
}

/** Browsers may replace a subscription, so it is sent again at every start. */
export async function restorePush(): Promise<void> {
  if (!pushAvailable) return;
  const saved = await db.load<PushSettings>("push");
  if (!saved?.on) return;
  if (Notification.permission !== "granted") return;
  pushSettings.value = saved;
  await subscribe(saved.relayed);
}
