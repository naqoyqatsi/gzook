// Runs the real server and the debug build of the child app on an emulator or a test
// phone without accounts, which becomes managed by gzook. It builds version 1 and 2 of
// the app itself, to test updates:
//   node --test test/e2e.mjs
// ADB_SERIAL chooses the device.
import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { cpSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { after, before, test } from "node:test";
import { fileURLToPath } from "node:url";
import { chromium } from "../../web/node_modules/playwright-core/index.mjs";

const root = join(dirname(fileURLToPath(import.meta.url)), "../..");
const port = 18544;
const turnPort = 18546;
const url = `http://localhost:${port}`;
const work = mkdtempSync(join(tmpdir(), "gzook-android-"));
const binary = join(work, "gzook-server");
const data = join(work, "data");
const app = "org.gzook.child";
const oldLauncher = "org.gzook.launcher";
const game = "com.android.calendar";
let server, token, child, sam;

const adb = (...args) => execFileSync("adb", [...(process.env.ADB_SERIAL ? ["-s", process.env.ADB_SERIAL] : []), ...args], { encoding: "utf8" });
const shell = (command) => adb("shell", command);
const b64 = (d) => Buffer.from(d).toString("base64");

async function rpc(method, params = {}) {
  const r = await fetch(`${url}/rpc/${method}`, { method: "POST", headers: token ? { Authorization: `Bearer ${token}` } : {}, body: JSON.stringify(params) });
  const body = await r.json();
  if (!r.ok) throw new Error(`${method}: ${body.error.code} ${body.error.message}`);
  return body;
}

async function until(what, check, seconds = 15) {
  const start = Date.now();
  for (;;) {
    const value = await check();
    if (value) return value;
    assert(Date.now() - start < seconds * 1000, `waited ${seconds} s for: ${what}`);
    await new Promise((r) => setTimeout(r, 200));
  }
}

/** The user's state of a package, such as { suspended: true, hidden: false }. */
function state(name) {
  const line = shell(`dumpsys package ${name}`).split("\n").find((l) => l.includes("User 0:"));
  return Object.fromEntries(["suspended", "hidden"].map((k) => [k, line.includes(`${k}=true`)]));
}

const is = (name, suspended, hidden) => () => { const s = state(name); return s.suspended === suspended && s.hidden === hidden; };
const notifications = () => shell("dumpsys notification --noredact");

const managed = () => shell("dpm list-owners").includes(app);

function manage() {
  if (!managed()) shell(`dpm set-device-owner ${app}/.AdminReceiver`);
}

async function change(method, params) {
  const { rules_version } = await rpc("rules.get", { device_id: child });
  return rpc(method, { device_id: child, rules_version, ...params });
}

const inSeconds = (n) => Math.floor(Date.now() / 1000) + n;
const always = [{ weekdays: [1, 2, 3, 4, 5, 6, 7], from: "00:00", to: "00:00" }];

async function startServer() {
  server = spawn(binary, ["serve", "-data", data, "-listen", `127.0.0.1:${port}`, "-public-url", url,
    "-turn-listen", `127.0.0.1:${turnPort}`, "-turn-ip", "127.0.0.1", "-turn-ports", "49160-49260"], { stdio: ["ignore", "ignore", "pipe"] });
  let log = "";
  server.stderr.on("data", (d) => (log += d));
  await until("the server", () => log.includes("listening address"));
}

/** Builds version [code] of the app into work/v<code>/child. */
function build(code) {
  execFileSync("./gradlew", ["--console=plain", "-q", `-Pgzook.versionCode=${code}`, ":child:assembleDebug"],
    { cwd: join(root, "android"), stdio: "inherit" });
  cpSync(join(root, "android/child/build/outputs/apk/debug"), join(work, `v${code}/child`), { recursive: true });
}
const release = (code) => execFileSync(binary, ["release", "add", "-data", data, join(work, `v${code}/child`)], { stdio: "inherit" });
const versionCode = (name) => (shell(`dumpsys package ${name}`).match(/versionCode=(\d+)/) ?? [])[1];

before(async () => {
  execFileSync("go", ["build", "-o", binary, "./cmd/gzook-server"], { cwd: join(root, "server"), stdio: "inherit" });
  build(2);
  build(1);
  await startServer();
  adb("reverse", `tcp:${port}`, `tcp:${port}`);
  // The emulator reaches the audio relay over TCP.
  adb("reverse", `tcp:${turnPort}`, `tcp:${turnPort}`);
  // A phone that gzook still manages keeps its apps, so version 1 goes over them. It
  // removes the launcher from before the launcher was part of gzook by itself.
  for (const name of [oldLauncher, app]) try { adb("uninstall", name); } catch { /* not installed, or kept by gzook */ }
  adb("install", "-r", "-t", "-d", join(work, "v1/child/child-debug.apk"));
  manage();

  const invite = execFileSync(binary, ["invite", "create", "-data", data], { encoding: "utf8" }).match(/([A-Z2-7]{4}-){2}[A-Z2-7]{4}/)[0];
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const { device_id } = await rpc("family.create", {
    invite_code: invite, family_name: "Test", member_name: "Alex", device_name: "Test", public_key: b64(await crypto.subtle.exportKey("spki", pair.publicKey)),
  });
  const { challenge } = await rpc("auth.challenge", { device_id });
  const text = Buffer.from(`gzook-login-v1\n${url}\n${device_id}\n${challenge}`);
  token = (await rpc("auth.login", { device_id, challenge, signature: b64(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, pair.privateKey, text)) })).token;
});

after(() => {
  server?.kill();
  rmSync(work, { recursive: true, force: true });
});

test("joins and reports", async () => {
  const { member_id } = await rpc("member.add", { name: "Sam", role: "child" });
  sam = member_id;
  const code = await rpc("enrollment.create", { member_id });
  shell(`am broadcast -n ${app}/.JoinReceiver -e link '${url}/#/join/${code.token}'`);
  const device = async () => (await rpc("family.get")).devices.find((d) => d.member_id === member_id);
  child = (await until("the phone to join", device)).device_id;
  const status = await until("a status", async () => (await device()).last_status);
  assert.equal(status.app_version, "1.0.0");
  const apps = await until("the apps", async () => { const { apps } = await rpc("apps.get", { device_id: child }); return apps.length && apps; });
  assert(apps.some((a) => a.package === game), JSON.stringify(apps));
  assert(!apps.some((a) => a.package === app));
});

test("makes its home screen the home screen for good, and opens the hub from it", async () => {
  const home = () => shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME");
  await until("gzook as home", () => home().includes(`${app}/.launcher.HomeActivity`));
  await until("no old launcher", () => !shell("pm list packages").includes(`package:${oldLauncher}`), 60);
  assert.match(shell(`pm uninstall ${app} || true`), /Failure/);
  shell("input keyevent KEYCODE_HOME");
  const top = () => shell("dumpsys activity activities").match(/topResumedActivity.*/)?.[0] ?? "";
  await until("the home screen", () => top().includes(".launcher.HomeActivity"));
  const [w, h] = shell("wm size").match(/(\d+)x(\d+)/).slice(1).map(Number);
  // Touching and holding the home screen; again if it was still settling.
  await until("the hub", () => {
    if (top().includes(".MainActivity")) return true;
    shell(`input swipe ${w / 2} ${h * 0.75} ${w / 2} ${h * 0.75} 1000`);
    return false;
  });
  shell("input keyevent KEYCODE_HOME");
  await until("home again", () => top().includes(".launcher.HomeActivity"));
});

test("updates the gzook apps and itself, and tells the child", async () => {
  release(2);
  shell(`am broadcast -n ${app}/.UpdateReceiver`);
  await until("the new gzook", () => versionCode(app) === "2", 90);
  await until("gzook running again", () => shell(`dumpsys activity services ${app}`).includes("ConnectionService"), 30);
  await until("the notices", () => {
    const n = notifications();
    return n.includes("gzook was updated");
  }, 30);
});

test("a parent hears the phone, and the child sees it", async () => {
  // The parent: a WebSocket for events, and Chrome for WebRTC, as in the parent app.
  const ws = new WebSocket(`ws://localhost:${port}/ws`);
  const events = [];
  ws.onmessage = (m) => events.push(JSON.parse(m.data));
  await new Promise((r) => (ws.onopen = r));
  ws.send(JSON.stringify({ token }));
  await until("the parent's WebSocket", () => events.some((e) => e.event === "ready"));
  const browser = await chromium.launch({ channel: "chrome" });
  try {
    const page = await browser.newPage();
    const listenId = crypto.randomUUID();
    await page.exposeFunction("signal", (data) => rpc("listen.signal", { listen_id: listenId, data }));
    // gzook may still be connecting again after updating itself.
    const { ice_servers } = await until("the phone online", async () => {
      try {
        return await rpc("listen.start", { listen_id: listenId, device_id: child });
      } catch (e) {
        if (/device_offline/.test(e.message)) return false;
        throw e;
      }
    }, 60);
    await page.evaluate((iceServers) => {
      const pc = (window.pc = new RTCPeerConnection({ iceServers }));
      pc.onicecandidate = (e) => { if (e.candidate) window.signal({ candidate: e.candidate.toJSON() }); };
      window.queue = Promise.resolve();
      window.receive = (data) => (window.queue = window.queue.then(async () => {
        if (data.candidate) await pc.addIceCandidate(data.candidate);
        if (data.description) {
          await pc.setRemoteDescription(data.description);
          await pc.setLocalDescription();
          window.signal({ description: pc.localDescription.toJSON() });
        }
      }));
    }, ice_servers);
    await until("the notification", () => notifications().includes("Alex is listening"));
    let seen = 0;
    const heard = async () => {
      for (const e of events.splice(seen)) if (e.event === "listen.signal" && e.listen_id === listenId) await page.evaluate((d) => window.receive(d), e.data);
      return page.evaluate(async () => {
        if (window.pc.connectionState !== "connected") return false;
        const stats = [...(await window.pc.getStats()).values()];
        return stats.some((s) => s.type === "inbound-rtp" && s.kind === "audio" && s.bytesReceived > 2000);
      });
    };
    await until("sound from the phone", heard, 45);
    await rpc("listen.stop", { listen_id: listenId, reason: "stopped" });
    await until("the notification to go", () => !notifications().includes("Alex is listening"));
    await until("the microphone service to stop", () => !shell(`dumpsys activity services ${app}`).includes("ListenService"));
    await until("the notice that Alex listened", () => notifications().includes("Alex listened"));
  } finally {
    await browser.close();
    ws.close();
  }
});

test("locks and opens on the schedule within 2 seconds", async () => {
  await until("an open app", is(game, false, false));
  await change("rules.setSchedule", { schedule: always });
  await until("a suspended app", is(game, true, false), 3);
  assert(notifications().includes("There is a new schedule."));
  assert(!state("com.android.settings").suspended);
  await change("rules.setSchedule", { schedule: [] });
  await until("an open app", is(game, false, false), 3);
});

test("allowed apps stay open and blocked apps are hidden", async () => {
  await change("rules.setSchedule", { schedule: always });
  await until("a suspended app", is(game, true, false));
  await change("rules.setAppMode", { package: game, mode: "allowed" });
  await until("an open app", is(game, false, false));
  await change("rules.setAppMode", { package: game, mode: "blocked" });
  await until("a hidden app", () => state(game).hidden);
  const { apps } = await rpc("apps.get", { device_id: child });
  assert(apps.some((a) => a.package === game), "a hidden app is still reported");
  await change("rules.setAppMode", { package: game, mode: "follow" });
  await until("a suspended app", is(game, true, false));
});

test("the default apps a parent chooses always work", async () => {
  const { apps } = await until("the jobs of the apps", async () => {
    const list = await rpc("apps.get", { device_id: child });
    return list.apps.some((a) => a.default_for?.includes("clock")) && list;
  });
  const clock = apps.find((a) => a.default_for?.includes("clock"));
  assert(clock.roles.includes("clock"), JSON.stringify(clock));
  // The schedule locks the phone now; the app chosen for a job works anyway.
  await until("a suspended app", is(game, true, false));
  await change("rules.setDefaultApp", { role: "camera", package: game });
  await until("the chosen app open", is(game, false, false));
  assert(!state(clock.package).suspended, "the phone's own clock is locked");
  await change("rules.setDefaultApp", { role: "camera", package: null });
  await until("a suspended app", is(game, true, false));
});

test("shows the child's tasks, reminds at the start and sends what is done", async () => {
  // A task that starts at the phone's next minute, and one without a start.
  const [today, minute] = shell("date '+%F %H:%M'").trim().split(" ");
  const later = new Date(Date.parse(`${today}T${minute}:00Z`) + 60_000).toISOString();
  const [day, next] = [later.slice(0, 10), later.slice(11, 16)];
  const everyDay = [1, 2, 3, 4, 5, 6, 7];
  const cat = { task_id: crypto.randomUUID(), member_id: sam, title: "Feed the cat", weekdays: everyDay, day: null, start: next, minutes: 15 };
  const read = { task_id: crypto.randomUUID(), member_id: sam, title: "Read a chapter", weekdays: everyDay, day: null, start: null, minutes: null };
  await rpc("task.save", cat);
  await rpc("task.save", read);
  shell("input keyevent KEYCODE_HOME");
  const screen = () => { shell("uiautomator dump /sdcard/ui.xml >/dev/null"); return shell("cat /sdcard/ui.xml"); };
  await until("the snail with two parcels", () => screen().includes("To-do list: 2 things left"), 20);
  if (process.env.GZOOK_SHOTS) execFileSync("sh", ["-c", `adb exec-out screencap -p > ${process.env.GZOOK_SHOTS}/android-home-tasks.png`]);
  await until("the reminder", () => notifications().includes("Time for: Feed the cat"), 150);

  // The child opens the to-do page with the snail and checks the task off.
  const snail = screen().match(/content-desc="To-do list: 2 things left"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/);
  shell(`input tap ${(Number(snail[1]) + Number(snail[3])) / 2} ${(Number(snail[2]) + Number(snail[4])) / 2}`);
  const bounds = await until("the task on the page", () => screen().match(/text="Feed the cat"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/));
  if (process.env.GZOOK_SHOTS) execFileSync("sh", ["-c", `adb exec-out screencap -p > ${process.env.GZOOK_SHOTS}/android-tasks.png`]);
  shell(`input tap ${(Number(bounds[1]) + Number(bounds[3])) / 2} ${(Number(bounds[2]) + Number(bounds[4])) / 2}`);
  await until("the server to hear it", async () => {
    const { days } = await rpc("task.list", { member_id: sam, from_day: day, to_day: day });
    return days.some((d) => d.task_id === cat.task_id);
  });
  shell("input keyevent KEYCODE_HOME");
  await until("one parcel left", () => screen().includes("To-do list: one thing left"));
  await rpc("task.delete", { task_id: cat.task_id });
  await rpc("task.delete", { task_id: read.task_id });
  await until("no snail on a day without tasks", () => !screen().includes("To-do list"));
});

test("bonus time ends by itself without a connection", async () => {
  await change("rules.setOverride", { mode: "unlocked", until: inSeconds(12) });
  await until("an open app", is(game, false, false));
  server.kill();
  await until("a suspended app", is(game, true, false), 20);
});

test("loads what changed while it was offline", async () => {
  await startServer();
  await change("rules.setSchedule", { schedule: [] });
  await until("an open app", is(game, false, false), 60);
});

test("keeps the rules after a restart", async () => {
  await change("rules.setSchedule", { schedule: always });
  await until("a suspended app", is(game, true, false));
  adb("reboot");
  adb("wait-for-device");
  await until("the phone to start", () => { try { return shell("getprop sys.boot_completed").trim() === "1"; } catch { return false; } }, 180);
  // Android saves a suspension with a delay, so this one may be lost until gzook starts.
  await until("a suspended app", is(game, true, false), 60);
  adb("reverse", `tcp:${port}`, `tcp:${port}`);
  await change("rules.setSchedule", { schedule: [] });
  await until("an open app", is(game, false, false), 120);
});

test("a removed phone lifts the rules but stays managed", async () => {
  await change("rules.setSchedule", { schedule: always });
  await change("rules.setAppMode", { package: game, mode: "blocked" });
  await until("a hidden app", () => state(game).hidden);
  await until("a suspended app", () => state("com.android.gallery3d").suspended);
  await rpc("device.remove", { device_id: child });
  await until("open apps", () => !state(game).hidden && !state(game).suspended && !state("com.android.gallery3d").suspended);
  assert(managed(), "gzook stays Device Owner");
  assert(shell("dumpsys user").includes("no_factory_reset"));
  await until("a notification", () => notifications().includes("This phone has left the family"));
  await until("the service to stop", () => !shell(`dumpsys activity services ${app}`).includes("ConnectionService"));
});

test("a removed phone joins again without a reset", async () => {
  const code = await rpc("enrollment.create", { member_id: sam });
  shell(`am broadcast -n ${app}/.JoinReceiver -e link '${url}/#/join/${code.token}'`);
  child = await until("the phone to join again", async () => (await rpc("family.get")).devices.find((d) => d.member_id === sam)?.device_id);
  await change("rules.setSchedule", { schedule: always });
  await until("a suspended app", is(game, true, false));
  await change("rules.setSchedule", { schedule: [] });
  await until("an open app", is(game, false, false));
});

test("a rejected code leaves the phone waiting for another", async () => {
  await rpc("device.remove", { device_id: child });
  await until("the service to stop", () => !shell(`dumpsys activity services ${app}`).includes("ConnectionService"));
  shell(`am broadcast -n ${app}/.JoinReceiver -e link '${url}/#/join/wrong'`);
  await until("a notification", () => notifications().includes("Setup didn't finish"));
  assert(managed(), "gzook stays Device Owner");
});
