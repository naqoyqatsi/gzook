// Tries a live server with a temporary family and a simulated child phone:
// node test/live.mjs <url> <invite code>. Sound may only go through the relay.
import { chromium } from "playwright-core";

const [url, invite] = process.argv.slice(2);
const browser = await chromium.launch({ channel: "chrome", args: ["--use-fake-device-for-media-stream", "--use-fake-ui-for-media-stream"] });
const page = await browser.newPage();
const problems = [];
page.on("console", (m) => { if (m.type() === "error" && !m.location().url.endsWith("/rpc/release.latest")) problems.push(m.text()); });
page.on("pageerror", (e) => problems.push(String(e)));
await page.addInitScript(() => {
  const Original = RTCPeerConnection;
  window.RTCPeerConnection = function (config) { return (window.peer = new Original({ ...config, iceTransportPolicy: "relay" })); };
  // A family is set up only from the installed app.
  const matchMedia = window.matchMedia.bind(window);
  window.matchMedia = (query) => matchMedia(query.includes("display-mode: standalone") ? "all" : query);
});
const button = (name) => page.getByRole("button", { name, exact: true });

async function connectChild(token) {
  const child = await (await browser.newContext({ permissions: ["microphone"] })).newPage();
  await child.goto(url);
  await child.evaluate(async (token) => {
    const b64 = (d) => btoa(String.fromCharCode(...new Uint8Array(d)));
    let auth;
    const rpc = async (method, params) => {
      const r = await fetch(`/rpc/${method}`, { method: "POST", headers: auth ? { Authorization: `Bearer ${auth}` } : {}, body: JSON.stringify(params) });
      if (!r.ok) throw new Error(`${method}: ${await r.text()}`);
      return r.json();
    };
    const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
    const { device_id } = await rpc("enrollment.use", { token, device_name: "Test phone", public_key: b64(await crypto.subtle.exportKey("spki", pair.publicKey)) });
    const { challenge } = await rpc("auth.challenge", { device_id });
    const text = new TextEncoder().encode(`gzook-login-v1\n${location.origin}\n${device_id}\n${challenge}`);
    auth = (await rpc("auth.login", { device_id, challenge, signature: b64(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, pair.privateKey, text)) })).token;
    const ws = new WebSocket(`${location.origin.replace("http", "ws")}/ws`);
    ws.onopen = () => ws.send(JSON.stringify({ token: auth }));
    let pc;
    const early = [];
    ws.onmessage = async (m) => {
      const e = JSON.parse(m.data);
      if (e.event === "ready") window.ready = true;
      if (e.event === "rules.changed") window.changedAt = Date.now();
      if (e.event === "listen.requested") {
        const signal = (data) => rpc("listen.signal", { listen_id: e.listen_id, data });
        pc = new RTCPeerConnection({ iceServers: e.ice_servers, iceTransportPolicy: "relay" });
        const mic = await navigator.mediaDevices.getUserMedia({ audio: true });
        pc.addTrack(mic.getAudioTracks()[0], mic);
        pc.onicecandidate = (c) => c.candidate && signal({ candidate: c.candidate.toJSON() });
        await pc.setLocalDescription();
        await signal({ description: pc.localDescription.toJSON() });
      }
      if (e.event === "listen.signal") {
        if (e.data.description) {
          await pc.setRemoteDescription(e.data.description);
          for (const c of early.splice(0)) await pc.addIceCandidate(c);
        } else if (pc.remoteDescription) await pc.addIceCandidate(e.data.candidate);
        else early.push(e.data.candidate);
      }
    };
  }, token);
  await child.waitForFunction(() => window.ready);
  return child;
}

try {
  await page.goto(`${url}/#/create`);
  // Without a WebSocket the app can't be used, so this comes before the family.
  const code = await page.evaluate(() => new Promise((resolve) => {
    const ws = new WebSocket(`${location.origin.replace("http", "ws")}/ws`);
    ws.onopen = () => ws.send('{"token":"none"}');
    ws.onclose = (e) => resolve(e.code);
  }));
  if (code !== 4401) throw new Error(`The WebSocket closed with ${code} instead of 4401`);

  await page.getByLabel("Invite code").fill(invite);
  await page.getByLabel("Your name").fill("Test");
  await page.getByLabel("Family name").fill("Temporary");
  await button("Set up family").click();
  await button("I've saved it").click();
  console.log("Family created");
  try {
    await page.getByRole("link", { name: "Go to Family" }).click();
    await button("Add someone").click();
    await page.getByLabel("Name").fill("Kid");
    await button("Add").click();
    const [response] = await Promise.all([page.waitForResponse(/enrollment.create/), button("Show the code").click()]);
    const child = await connectChild((await response.json()).token);
    await page.getByText("Test phone is connected").waitFor();
    await button("Done").click();
    console.log("Child phone connected");

    await page.getByRole("link", { name: "Phones" }).click();
    await page.getByRole("link", { name: "Kid, Test phone" }).click();
    await button("Break time").click();
    const start = Date.now();
    await button("Start break time").click();
    await child.waitForFunction(() => window.changedAt);
    console.log(`A rule change reached the phone in ${(await child.evaluate(() => window.changedAt)) - start} ms`);

    await button("Start listening").click();
    await page.getByText("You're listening now").waitFor({ timeout: 25_000 });
    await page.waitForFunction(async () => [...(await window.peer.getStats()).values()].some((s) => s.type === "inbound-rtp" && s.totalAudioEnergy > 0));
    console.log("Sound arrived through the relay");
    await button("Stop listening").click();
  } finally {
    await page.goto(`${url}/#/family`);
    await button("Delete the family").click();
    await page.getByLabel('Type "Temporary" to confirm').fill("Temporary");
    await button("Delete everything").click();
    await page.getByRole("link", { name: "Set up a new family" }).waitFor();
    console.log("Family deleted");
  }
  if (problems.length) throw new Error(`Errors in the browser:\n${problems.join("\n")}`);
  console.log("Everything works.");
} finally {
  await browser.close();
}
