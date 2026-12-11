// Whether the app runs installed, from the home screen, or in a browser tab.
import { signal } from "@preact/signals";

interface InstallPrompt extends Event {
  prompt(): Promise<void>;
  userChoice: Promise<{ outcome: "accepted" | "dismissed" }>;
}

export const isIos = /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
export const isAndroid = /Android/.test(navigator.userAgent);
export const isPhone = isIos || isAndroid;

// iOS reports the home screen app with navigator.standalone, and an Android app
// that wraps the PWA opens it with an android-app:// referrer.
export const isInstalled = ["standalone", "fullscreen", "minimal-ui"].some((m) => matchMedia(`(display-mode: ${m})`).matches)
  || (navigator as { standalone?: boolean }).standalone === true
  || document.referrer.startsWith("android-app://");

/** The browser's own install dialog. Only Chromium browsers offer it. */
export const installPrompt = signal<InstallPrompt>();
/** Set when the app was installed from this tab. */
export const installedHere = signal(false);

addEventListener("beforeinstallprompt", (e) => {
  e.preventDefault();
  installPrompt.value = e as InstallPrompt;
});
addEventListener("appinstalled", () => {
  installPrompt.value = undefined;
  installedHere.value = true;
});

export async function install(): Promise<void> {
  const p = installPrompt.value;
  if (!p) return;
  await p.prompt();
  if ((await p.userChoice).outcome === "accepted") installPrompt.value = undefined;
}
