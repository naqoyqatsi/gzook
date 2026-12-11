// Runs the real server and the debug builds of the child app and the launcher on an
// emulator or a test phone without accounts, which becomes managed by gzook. It builds
// version 1 and 2 of both apps itself, to test updates:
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
const launcher = "org.gzook.launcher";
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

/** Builds version [code] of both apps into work/v<code>/child and work/v<code>/launcher. */
function build(code) {
  execFileSync("./gradlew", ["--console=plain", "-q", `-Pgzook.versionCode=${code}`, ":child:assembleDebug", ":launcher:assembleDebug"],
    { cwd: join(root, "android"), stdio: "inherit" });
  for (const part of ["child", "launcher"]) cpSync(join(root, `android/${part}/build/outputs/apk/debug`), join(work, `v${code}/${part}`), { recursive: true });
}
const release = (code, part) => execFileSync(binary, ["release", "add", "-data", data, join(work, `v${code}/${part}`)], { stdio: "inherit" });
const versionCode = (name) => (shell(`dumpsys package ${name}`).match(/versionCode=(\d+)/) ?? [])[1];

before(async () => {
  execFileSync("go", ["build", "-o", binary, "./cmd/gzook-server"], { cwd: join(root, "server"), stdio: "inherit" });
  build(2);
  build(1);
  await startServer();
  adb("reverse", `tcp:${port}`, `tcp:${port}`);
  // The emulator reaches the audio relay over TCP.
  adb("reverse", `tcp:${turnPort}`, `tcp:${turnPort}`);
  // The phone installs the launcher from the server by itself.
  release(1, "launcher");
  // A phone that gzook still manages keeps its apps, so version 1 goes over them.
  for (const name of [launcher, app]) try { adb("uninstall", name); } catch { /* not installed, or kept by gzook */ }
  if (shell("pm list packages").includes(`package:${launcher}`)) adb("install", "-r", "-t", "-d", join(work, "v1/launcher/launcher-debug.apk"));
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

test("installs the launcher and makes it the home screen for good", async () => {
  await until("the launcher", () => shell("pm list packages").includes(`package:${launcher}`), 60);
  const home = () => shell("cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME");
  await until("the launcher as home", () => home().includes(`${launcher}/.HomeActivity`));
  assert.match(shell(`pm uninstall ${launcher} || true`), /Failure/);
  const { apps } = await rpc("apps.get", { device_id: child });
  assert(!apps.some((a) => a.package === launcher), "gzook's own apps aren't reported");
  shell("input keyevent KEYCODE_HOME");
  await until("the launcher on screen", () => shell("dumpsys activity activities").match(/topResumedActivity.*org\.gzook\.launcher/));
});

test("updates the gzook apps and itself, and tells the child", async () => {
  release(2, "launcher");
  release(2, "child");
  shell(`am broadcast -n ${app}/.UpdateReceiver`);
  await until("the new launcher", () => versionCode(launcher) === "2", 90);
  await until("the new gzook", () => versionCode(app) === "2", 90);
  await until("gzook running again", () => shell(`dumpsys activity services ${app}`).includes("ConnectionService"), 30);
  await until("the notices", () => {
    const n = notifications();
    return n.includes("gzook launcher was updated") && n.includes("gzook was updated");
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
    const { ice_servers } = await rpc("listen.start", { listen_id: listenId, device_id: child });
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
  await until("a suspended app", () => state("com.android.deskclock").suspended);
  await rpc("device.remove", { device_id: child });
  await until("open apps", () => !state(game).hidden && !state(game).suspended && !state("com.android.deskclock").suspended);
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
