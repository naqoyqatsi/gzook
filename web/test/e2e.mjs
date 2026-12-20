// Runs the real server with two parents and a simulated child phone in Chrome.
// Set GZOOK_SHOTS to a directory to keep screenshots.
import assert from "node:assert/strict";
import { execFileSync, spawn } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { after, before, test } from "node:test";
import { chromium } from "playwright-core";

const port = 18543;
const url = `http://localhost:${port}`;
const work = mkdtempSync(join(tmpdir(), "gzook-e2e-"));
const binary = join(work, "gzook-server");
const data = join(work, "data");
let server, browser;

before(async () => {
  execFileSync("go", ["build", "-o", binary, "./cmd/gzook-server"], { cwd: "../server", stdio: "inherit" });
  server = spawn(binary, ["serve", "-data", data, "-listen", `127.0.0.1:${port}`, "-public-url", url], { stdio: ["ignore", "ignore", "pipe"] });
  let log = "";
  server.stderr.on("data", (d) => (log += d));
  for (let i = 0; !log.includes("listening address"); i++) {
    assert(i < 100, log);
    await new Promise((r) => setTimeout(r, 50));
  }
  browser = await chromium.launch({
    channel: "chrome",
    args: ["--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream", "--autoplay-policy=user-gesture-required"],
  });
});

after(async () => {
  await browser?.close();
  server?.kill();
  rmSync(work, { recursive: true, force: true });
});

const problems = [];

async function newParent(options = {}) {
  const context = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, timezoneId: "Europe/Paris", locale: "en-GB", ...options });
  const page = await context.newPage();
  page.setDefaultTimeout(8000);
  page.on("pageerror", (e) => problems.push(String(e)));
  page.on("console", (m) => {
    const expected = /status of (400|401|409)/.test(m.text()) || m.location().url.endsWith("/rpc/release.latest");
    if (m.type() === "error" && !expected) problems.push(m.text());
  });
  await page.addInitScript(() => {
    const Original = RTCPeerConnection;
    window.RTCPeerConnection = function (...args) { return (window.lastPeer = new Original(...args)); };
  });
  return page;
}

/** Makes the page believe that it runs as the installed app. */
async function installed(page) {
  await page.addInitScript(() => {
    const original = window.matchMedia.bind(window);
    window.matchMedia = (query) => original(query.includes("display-mode: standalone") ? "all" : query);
  });
}

let shot = 0;
async function screenshot(page, name, options) {
  if (!process.env.GZOOK_SHOTS) return;
  await page.waitForTimeout(350);
  await page.screenshot({ path: join(process.env.GZOOK_SHOTS, `${String(++shot).padStart(2, "0")}-${name}.png`), ...options });
}

/** A child phone: the part of the Android app that talks to the server. */
async function newChild(token, name) {
  const context = await browser.newContext({ permissions: ["microphone"] });
  const page = await context.newPage();
  await page.goto(url);
  await page.evaluate(async ({ token, name }) => {
    const b64 = (d) => btoa(String.fromCharCode(...new Uint8Array(d)));
    let auth;
    window.rpc = async (method, params) => {
      const r = await fetch(`/rpc/${method}`, { method: "POST", headers: auth ? { Authorization: `Bearer ${auth}` } : {}, body: JSON.stringify(params) });
      const body = await r.json();
      if (!r.ok) throw new Error(`${method}: ${body.error.code} ${body.error.message}`);
      return body;
    };
    const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
    const joined = await rpc("enrollment.use", { token, device_name: name, public_key: b64(await crypto.subtle.exportKey("spki", pair.publicKey)) });
    window.id = joined.device_id;
    const { challenge } = await rpc("auth.challenge", { device_id: id });
    const text = new TextEncoder().encode(`gzook-login-v1\n${location.origin}\n${id}\n${challenge}`);
    auth = (await rpc("auth.login", { device_id: id, challenge, signature: b64(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, pair.privateKey, text)) })).token;

    window.events = [];
    const ws = new WebSocket(`${location.origin.replace("http", "ws")}/ws`);
    ws.onopen = () => ws.send(JSON.stringify({ token: auth }));
    let pc, listenId;
    const early = [];
    const take = async (data) => {
      if (data.description) {
        await pc.setRemoteDescription(data.description);
        for (const c of early.splice(0)) await pc.addIceCandidate(c);
      } else if (pc.remoteDescription) await pc.addIceCandidate(data.candidate);
      else early.push(data.candidate);
    };
    ws.onmessage = async (m) => {
      const e = JSON.parse(m.data);
      events.push(e);
      if (e.event === "listen.requested") {
        listenId = e.listen_id;
        const signal = (data) => rpc("listen.signal", { listen_id: listenId, data });
        pc = new RTCPeerConnection({ iceServers: e.ice_servers });
        const mic = await navigator.mediaDevices.getUserMedia({ audio: true });
        pc.addTrack(mic.getAudioTracks()[0], mic);
        pc.onicecandidate = (c) => c.candidate && signal({ candidate: c.candidate.toJSON() });
        await pc.setLocalDescription();
        await signal({ description: pc.localDescription.toJSON() });
      } else if (e.event === "listen.signal") await take(e.data);
      else if (e.event === "listen.ended") pc?.close();
    };
    await new Promise((r) => { const t = setInterval(() => { if (events.length) { clearInterval(t); r(); } }, 10); });
  }, { token, name });
  return {
    id: await page.evaluate(() => id),
    rpc: (method, params) => page.evaluate(([m, p]) => rpc(m, p), [method, params]),
    rules: () => page.evaluate(() => rpc("rules.get", { device_id: id })),
    event: (name) => page.waitForFunction((n) => events.some((e) => e.event === n), name, { timeout: 8000 }),
    close: () => context.close(),
  };
}

const button = (page, name) => page.getByRole("button", { name, exact: true });

/** Presses the button that shows a QR code and returns the code's token. */
async function showCode(page) {
  const [response] = await Promise.all([page.waitForResponse(/enrollment.create/), button(page, "Show the code").click()]);
  await page.getByRole("img", { name: "QR code" }).waitFor();
  return (await response.json()).token;
}

async function eventually(check) {
  for (let i = 0; ; i++) {
    try {
      return await check();
    } catch (e) {
      if (i === 80) throw e;
      await new Promise((r) => setTimeout(r, 100));
    }
  }
}

test("a family from setup to removal", { timeout: 180_000 }, async () => {
  const invite = execFileSync(binary, ["invite", "create", "-data", data], { encoding: "utf8" }).match(/([A-Z2-7]{4}-){2}[A-Z2-7]{4}/)[0];

  // Set up the family.
  const alex = await newParent();
  await alex.goto(url);
  // The landing page's demo follows the visitor.
  const time = alex.getByRole("slider", { name: "Time of day" });
  await time.fill("1200");
  await alex.getByText("20:00. Open until 21:00.").waitFor();
  await button(alex, "30 min bonus").click();
  await alex.getByText("20:00. Open until 21:30.").waitFor();
  await time.fill("1290");
  await alex.getByText("21:30. Opens at 7:00.").waitFor();
  await screenshot(alex, "landing");
  // A family is set up only from the installed app.
  await alex.getByRole("link", { name: "Set up a new family" }).click();
  await alex.getByRole("heading", { name: "Install gzook on your phone first" }).waitFor();
  await alex.getByRole("img", { name: "QR code" }).waitFor();
  await screenshot(alex, "install-first");
  await installed(alex);
  await alex.reload();
  await alex.getByLabel("Invite code").fill("AAAA-AAAA-AAAA");
  await alex.getByLabel("Your name").fill("Alex");
  await alex.getByLabel("Family name").fill("Smith");
  await button(alex, "Set up family").click();
  await alex.getByRole("alert").waitFor();
  await screenshot(alex, "create-error");
  await alex.getByLabel("Invite code").fill(invite.toLowerCase());
  await button(alex, "Set up family").click();
  const code = await alex.locator(".code").textContent();
  // The code survives a reload until the parent has saved it.
  await alex.reload();
  assert.equal(await alex.locator(".code").textContent(), code);
  await screenshot(alex, "recovery-code");
  await button(alex, "I've saved it").click();
  await alex.getByText("No phones yet").waitFor();
  await screenshot(alex, "empty");

  // Add the child and their phone.
  await alex.getByRole("link", { name: "Go to Family" }).click();
  await button(alex, "Add someone").click();
  await alex.getByLabel("Name").fill("Sam");
  await button(alex, "Add").click();
  await button(alex, "Show the code").click();
  await alex.getByText("doesn't offer the app").waitFor();
  await alex.keyboard.press("Escape");
  writeFileSync(join(work, "app.apk"), "an APK");
  writeFileSync(join(work, "output-metadata.json"), JSON.stringify({ applicationId: "org.gzook.child", elements: [{ versionCode: 1, versionName: "1.0.0", outputFile: "app.apk" }] }));
  execFileSync(binary, ["release", "add", "-data", data, work]);
  await button(alex, "Connect a phone").click();
  let token = await showCode(alex);
  await screenshot(alex, "connect");
  const sam = await newChild(token, "Sam's tablet");
  await alex.getByText("Sam's tablet is connected").waitFor();
  await button(alex, "Done").click();

  const now = Math.floor(Date.now() / 1000);
  const apps = [["com.android.dialer", "Phone", true], ["com.android.settings", "Settings", true], ["org.telegram.messenger", "Telegram", false], ["com.mojang.minecraft", "Minecraft", false], ["com.duolingo", "Duolingo", false], ["com.video", "Видео", false]]
    .map(([pkg, label, system]) => ({ package: pkg, label, version: "1.0", system }));
  apps[0].roles = apps[0].default_for = ["phone"];
  apps.push({ package: "com.google.android.apps.messaging", label: "Messages", version: "1.0", system: true, roles: ["messages"], default_for: ["messages"] },
    { package: "com.textra", label: "Textra", version: "1.0", system: false, roles: ["messages"] });
  await sam.rpc("report.status", { status: { battery: 82, charging: false, network: "wifi", app_version: "1.0.0", time_zone: "Asia/Yerevan" } });
  await sam.rpc("report.apps", { apps });
  const day = (ago) => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Yerevan" }).format(Date.now() - ago * 86400_000);
  for (const [ago, play, learn] of [[0, 2700, 900], [1, 5400, 600], [2, 1200, 1800], [4, 9000, 0], [5, 4200, 1500]]) {
    await sam.rpc("report.usage", { day: day(ago), seconds: { "com.mojang.minecraft": play, "com.duolingo": learn, "org.telegram.messenger": 1300 } });
  }

  // A second parent joins with the link.
  await button(alex, "Add someone").click();
  await alex.getByLabel("Name").fill("Kim");
  await alex.getByRole("radio", { name: "Parent" }).check();
  await button(alex, "Add").click();
  token = await showCode(alex);
  const kim = await newParent({ viewport: { width: 1200, height: 800 }, colorScheme: "dark" });
  await kim.goto(`${url}/#/join/${token}`);
  await button(kim, "Join family").click();
  await kim.getByRole("heading", { name: "Open all the time" }).waitFor();
  await button(alex, "Done").click();
  assert.equal(await kim.getByText("there", { exact: false }).count() > 0, true, "the phone's own time is missing");
  await screenshot(alex, "family", { fullPage: true });

  // Schedule: at night, and around the current time so the phone is locked now.
  await alex.getByRole("link", { name: "Phones" }).click();
  await alex.getByRole("link", { name: "Sam, Sam's tablet" }).click();
  await alex.getByRole("link", { name: /^Schedule/ }).click();
  await button(alex, "Add a locked time").click();
  for (const d of ["Saturday", "Sunday"]) await alex.getByLabel(d, { exact: true }).check();
  const hour = Number(new Intl.DateTimeFormat("en-GB", { timeZone: "Asia/Yerevan", hour: "2-digit", hourCycle: "h23" }).format());
  const clock = (h) => `${String((h + 24) % 24).padStart(2, "0")}:00`;
  await alex.getByLabel("Locked from").fill(clock(hour - 1));
  await alex.getByLabel("Locked to").fill(clock(hour + 5));
  await screenshot(alex, "schedule", { fullPage: true });
  await button(alex, "Save schedule").click();
  await alex.getByText("Schedule saved").waitFor();
  assert.deepEqual((await sam.rules()).schedule, [{ weekdays: [1, 2, 3, 4, 5, 6, 7], from: clock(hour - 1), to: clock(hour + 5) }]);
  await kim.getByRole("heading", { name: `Opens at ${(hour + 5) % 24}:00` }).waitFor();
  await kim.getByText("Alex changed the schedule on Sam's tablet").waitFor();
  await screenshot(kim, "home-dark-wide");

  // Bonus time, shown to the other parent, then extended by them.
  await alex.getByRole("link", { name: "Back" }).click();
  await screenshot(alex, "device-locked", { fullPage: true });
  await button(alex, "Bonus time").click();
  await alex.getByRole("radio", { name: "1 h" }).check();
  await screenshot(alex, "bonus");
  await button(alex, "Give bonus time").click();
  await alex.getByRole("heading", { name: /^Open until/ }).waitFor();
  const first = (await sam.rules()).override;
  assert.equal(first.mode, "unlocked");
  assert(Math.abs(first.until - Date.now() / 1000 - 3600) < 10);
  await kim.getByRole("heading", { name: /^Open until/ }).waitFor();
  await button(kim, "Bonus time").click();
  await screenshot(kim, "bonus-dark-wide");
  await button(kim, "Give bonus time").click();
  await eventually(async () => assert((await sam.rules()).override.until - first.until >= 1790));
  await screenshot(alex, "device-open", { fullPage: true });
  await button(alex, "Break time").click();
  await button(alex, "Start break time").click();
  await eventually(async () => assert.equal((await sam.rules()).override.mode, "locked"));
  await button(alex, "Back to schedule").click();
  await eventually(async () => assert.equal((await sam.rules()).override, null));

  // Developer options: allowed after a warning, and taken away without one.
  await alex.getByRole("switch", { name: /^Developer options/ }).click();
  await screenshot(alex, "developer");
  await button(alex, "Allow").click();
  await eventually(async () => assert.equal((await sam.rules()).developer, true));
  await kim.getByText("Alex changed developer options on Sam's tablet").waitFor();
  await alex.getByRole("switch", { name: /^Developer options/ }).click();
  await eventually(async () => assert.equal((await sam.rules()).developer, false));

  // Default apps: the phone's own until a parent chooses one, which then always works.
  await alex.getByRole("link", { name: /^Default apps/ }).click();
  const messages = alex.getByLabel("Messages", { exact: true });
  await eventually(async () => assert.equal(await messages.locator("option:checked").textContent(), "The phone's own: Messages"));
  await messages.selectOption({ label: "Textra" });
  await eventually(async () => assert.deepEqual((await sam.rules()).default_apps, { messages: "com.textra" }));
  await kim.getByText("Alex changed the default apps on Sam's tablet").waitFor();
  await screenshot(alex, "default-apps");
  await alex.goto(`${url}/#/device/${sam.id}/apps`);
  await alex.getByText("Always works: the messages app").waitFor();
  await alex.goto(`${url}/#/device/${sam.id}/defaults`);
  await messages.selectOption({ label: "The phone's own: Messages" });
  await eventually(async () => assert.deepEqual((await sam.rules()).default_apps, {}));
  await alex.getByRole("link", { name: "Back" }).click();

  // To-do list: a parent adds a task, the child does it, and both parents see it.
  await alex.getByRole("link", { name: /^To-do list/ }).click();
  await button(alex, "Add a task").click();
  await alex.getByLabel("What to do").fill("Homework");
  for (const d of ["Saturday", "Sunday"]) await alex.getByLabel(d, { exact: true }).check();
  await alex.getByLabel("Done by").fill("17:00");
  await screenshot(alex, "task-new");
  await alex.getByLabel("What to do").press("Enter");
  await alex.getByText("To do today").waitFor();
  const today = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Yerevan" }).format(Date.now());
  const list = await sam.rpc("task.list", { from_day: today, to_day: today });
  assert.equal(list.tasks.length, 1);
  assert.deepEqual([list.tasks[0].title, list.tasks[0].weekdays, list.tasks[0].due], ["Homework", [1, 2, 3, 4, 5, 6, 7], "17:00"]);
  await kim.goto(`${url}/#/tasks/${list.tasks[0].member_id}`);
  await kim.getByText("To do today").waitFor();
  await sam.rpc("task.done", { task_id: list.tasks[0].task_id, day: today, done: true });
  await alex.getByText('Sam did "Homework"').waitFor();
  await kim.getByText("Done today").waitFor();
  await kim.locator(".task-week[aria-label='Done on 1 of 1 days in the last 7 days']").waitFor();
  await screenshot(alex, "tasks");
  await kim.goto(`${url}/#/`);
  await kim.getByRole("link", { name: "To-do list: 1 of 1 done today" }).waitFor();
  await screenshot(kim, "home-tasks");
  await alex.getByRole("button", { name: "Change Homework" }).click();
  await button(alex, "Delete this task").click();
  await button(alex, "Delete").click();
  await alex.getByText("Sam has no tasks yet", { exact: false }).waitFor();
  await kim.getByRole("link", { name: "To-do list", exact: true }).waitFor();
  await kim.getByText("Alex changed Sam's to-do list").last().waitFor();
  await alex.goBack();

  // Two parents edit the same schedule.
  await alex.getByRole("link", { name: /^Schedule/ }).click();
  await alex.getByLabel("Locked to").fill("12:34");
  await kim.goto(`${url}/#/device/${sam.id}/schedule`);
  await button(kim, "Remove this time").click();
  await button(kim, "Save schedule").click();
  await alex.getByText("Another parent changed the rules").waitFor();
  await screenshot(alex, "conflict", { fullPage: true });
  assert.equal(await button(alex, "Save schedule").count(), 0);
  await button(alex, "Keep editing mine").click();
  await button(alex, "Save schedule").click();
  await eventually(async () => assert.equal((await sam.rules()).schedule[0]?.to, "12:34"));

  // Apps: modes, and an uninstall that fails on the phone.
  await alex.getByRole("link", { name: "Back" }).click();
  await alex.getByRole("link", { name: /^Apps/ }).click();
  await alex.getByRole("group", { name: "When Minecraft works" }).getByRole("radio", { name: "Blocked" }).check();
  await eventually(async () => assert.deepEqual((await sam.rules()).app_modes, { "com.mojang.minecraft": "blocked" }));
  await button(alex, "Uninstall Telegram").click();
  await screenshot(alex, "uninstall");
  await button(alex, "Uninstall").click();
  await alex.getByText("Uninstalling…").waitFor();
  const [command] = (await sam.rpc("command.pending", {})).commands;
  await sam.rpc("command.finish", { command_id: command.command_id, status: "failed", error: "The app is protected" });
  await alex.getByText("Couldn't be uninstalled: The app is protected").waitFor();
  await screenshot(alex, "apps", { fullPage: true });

  // Requests: Sam asks, both parents see it, and one answers.
  await alex.goto(`${url}/#/`);
  await kim.goto(`${url}/#/`);
  await sam.rpc("request.create", { request_id: "ask-time-00000001", kind: "time", minutes: 30, note: "I'm finishing a level" });
  await alex.getByRole("heading", { name: "Asks for 30 min bonus time" }).waitFor();
  await kim.getByText("Sam asks for 30 min bonus time").first().waitFor();
  await alex.getByRole("link", { name: /^Phones.*1 open request$/ }).waitFor();
  await screenshot(alex, "request", { fullPage: true });
  await alex.locator(".request").getByRole("button", { name: "Yes", exact: true }).click();
  await alex.getByLabel("Reply (optional)").fill("Have fun!");
  await screenshot(alex, "request-yes");
  await button(alex, "Say yes").click();
  await sam.event("request.changed");
  const [asked] = (await sam.rpc("request.list", {})).requests;
  assert.equal(asked.status, "approved");
  assert.equal(asked.reply, "Have fun!");
  assert.equal((await sam.rules()).override?.until ?? null, asked.until);
  await kim.getByText("Alex said yes to Sam").waitFor();
  assert.equal(await alex.locator(".request").count(), 0);

  await sam.rpc("request.create", { request_id: "ask-app-000000001", kind: "app", package: "com.mojang.minecraft" });
  await kim.getByRole("heading", { name: "Asks to use Minecraft" }).waitFor();
  await kim.locator(".request").getByRole("button", { name: "Yes", exact: true }).click();
  await kim.getByRole("radio", { name: "Always" }).check();
  await screenshot(kim, "request-app-dark-wide");
  await button(kim, "Say yes").click();
  await eventually(async () => assert.deepEqual((await sam.rules()).app_modes, { "com.mojang.minecraft": "allowed" }));
  await alex.getByText("Kim said yes to Sam").waitFor();

  await sam.rpc("request.create", { request_id: "ask-other-0000001", kind: "other", text: "Can Max sleep over on Friday?" });
  await alex.locator(".request").getByRole("button", { name: "No", exact: true }).click();
  await alex.getByLabel("Reply (optional)").fill("Next week");
  await button(alex, "Say no").click();
  await alex.getByText("Earlier requests").click();
  await alex.getByText("Alex said no: “Next week”").waitFor();
  await screenshot(alex, "requests-earlier", { fullPage: true });

  // Reports.
  await alex.goto(`${url}/#/device/${sam.id}/usage`);
  await alex.getByRole("heading", { name: "Today, 1 h 22 min" }).waitFor();
  await alex.locator(".bars button").nth(5).click();
  await alex.getByRole("heading", { name: /^Yesterday/ }).waitFor();
  await screenshot(alex, "usage", { fullPage: true });
  await alex.getByRole("link", { name: "Notifications" }).click();
  await alex.getByText("No notifications in the last 7 days.").waitFor();
  await sam.rpc("report.notifications", { notifications: [
    { client_id: "n-000000000000001", package: "org.telegram.messenger", title: "Max", text: "See you at 5?\nBring the ball", posted_at: now - 4000 },
    { client_id: "n-000000000000002", package: "com.video", title: "<b>Новое</b>", text: "Серия 4 уже доступна", posted_at: now - 60 }] });
  await alex.getByText("<b>Новое</b>").waitFor();
  await screenshot(alex, "notifications", { fullPage: true });

  // Listening sends real sound.
  await alex.goto(`${url}/#/device/${sam.id}`);
  await button(alex, "Start listening").click();
  await alex.getByText("You're listening now").waitFor();
  await kim.getByText("Alex is listening to Sam's tablet").waitFor();
  await eventually(async () => {
    const energy = await alex.evaluate(async () => [...(await lastPeer.getStats()).values()].find((s) => s.type === "inbound-rtp")?.totalAudioEnergy);
    assert(energy > 0, `audio energy ${energy}`);
  });
  await screenshot(alex, "listening", { fullPage: true });
  await alex.getByRole("link", { name: "Family" }).click();
  await alex.getByText("Listening to Sam's tablet").waitFor();
  await screenshot(alex, "listening-bar");
  await button(alex, "Stop").click();
  await sam.event("listen.ended");

  // Without a phone, listening says why it can't start.
  await sam.close();
  await alex.goto(`${url}/#/device/${sam.id}`);
  await eventually(async () => {
    await button(alex, "Start listening").click();
    await alex.getByText("The phone isn't connected.").waitFor({ timeout: 500 });
  });

  // The service worker shows a push.
  await alex.context().grantPermissions(["notifications"]);
  await alex.evaluate(() => navigator.serviceWorker.ready);
  const devtools = await alex.context().newCDPSession(alex);
  let registrationId;
  devtools.on("ServiceWorker.workerRegistrationUpdated", (e) => (registrationId = e.registrations[0]?.registrationId ?? registrationId));
  await devtools.send("ServiceWorker.enable");
  await eventually(async () => assert(registrationId));
  const push = { event: "rules.changed", by_name: "Kim", device_name: "Sam's tablet", device_id: sam.id, parts: ["schedule"] };
  await devtools.send("ServiceWorker.deliverPushMessage", { origin: url, registrationId, data: JSON.stringify(push) });
  await eventually(async () => assert.deepEqual(
    await alex.evaluate(async () => (await (await navigator.serviceWorker.ready).getNotifications()).map((n) => [n.title, n.body])),
    [["Sam's tablet", "Kim changed the schedule on Sam's tablet"]]));

  // The app opens without a network and says so.
  await alex.reload();
  await alex.getByRole("heading", { name: /^Opens at|^Open until/ }).waitFor();
  await alex.context().setOffline(true);
  await alex.reload();
  await alex.getByText("No connection to the server").waitFor();
  await alex.context().setOffline(false);
  await alex.getByRole("heading", { name: /^Opens at|^Open until/ }).waitFor({ timeout: 40_000 });

  // A removed parent loses access.
  await alex.getByRole("link", { name: "Family" }).click();
  await alex.locator("section", { hasText: "Kim" }).first().getByRole("button", { name: "Change", exact: true }).click();
  await button(alex, "Remove from the family").click();
  await button(alex, "Remove Kim").click();
  await kim.getByText("This device can't log in").waitFor();

  // The recovery code brings an admin back on a new device.
  const again = await newParent();
  await again.goto(`${url}/#/recover`);
  await again.getByLabel("Recovery code").fill(code);
  await button(again, "Get back in").click();
  await eventually(async () => assert.notEqual(await again.locator(".code").textContent(), code));

  assert.deepEqual(problems.filter((p) => !/ERR_INTERNET_DISCONNECTED/.test(p)), []);
});
