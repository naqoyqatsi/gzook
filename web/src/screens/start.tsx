import qrcode from "qrcode-generator";
import type { ComponentChildren } from "preact";
import { useState } from "preact/hooks";
import * as db from "../db";
import { install, installedHere, installPrompt, isAndroid, isInstalled, isIos, isPhone } from "../install";
import * as live from "../live";
import { forget, type Identity, join } from "../rpc";
import { identity, recoveryCode } from "../state";
import { Button, Field, Form, go, Icon } from "../ui";

function deviceGuess(): string {
  const ua = navigator.userAgent;
  const kind = /iPhone/.test(ua) ? "iPhone" : /iPad/.test(ua) ? "iPad" : /Android/.test(ua) ? "Android phone"
    : /Mac/.test(ua) ? "Mac" : /Windows/.test(ua) ? "Windows computer" : /Linux/.test(ua) ? "Linux computer" : "";
  return kind;
}

async function enter(who: Identity): Promise<void> {
  recoveryCode.value = await db.load<string>("recovery_code");
  identity.value = who;
  go("#/");
  live.start();
  // Asks the browser not to delete this device's key when space runs out.
  void navigator.storage?.persist?.();
}

const IosHint = () => isIos && !isInstalled ? (
  <p class="note">On an iPhone or iPad, first add gzook to the Home Screen: tap Share, then "Add to Home Screen". Then open it from there and continue. An app opened in Safari can't send you notifications.</p>
) : null;

/** A page before the family is set up, with a back arrow in its top bar. */
const StartPage = ({ back, centered, children }: { back?: string; centered?: boolean; children: ComponentChildren }) => (
  <div class="start-page">
    {back && <header class="start-bar"><a class="icon-button" href={back} aria-label="Back"><Icon name="back" /></a></header>}
    <main class={`start ${centered ? "centered" : ""}`}>{children}</main>
  </div>
);

/** The first page of the installed app. Browsers show the landing page. */
export function Welcome() {
  return (
    <main class="start">
      <div class="start-mark" aria-hidden="true"><span /><span /><span /></div>
      <h1>A day with time for everything</h1>
      <div class="stack">
        <a class="button main" href="#/create">Set up a new family</a>
        <a class="button" href="#/join">Join my family</a>
        <a class="button plain" href="#/recover">I have a recovery code</a>
      </div>
    </main>
  );
}

/** A family is set up from the installed app, so that it lives on the parent's phone. */
function InstallFirst() {
  const steps = installedHere.value ? null
    : installPrompt.value ? <Button kind="main" action={install}>Install gzook</Button>
    : isIos ? (
      <ol class="steps">
        <li>In Safari, tap <b>Share</b>.</li>
        <li>Tap <b>Add to Home Screen</b>, then <b>Add</b>.</li>
        <li>Open gzook from the Home Screen and set up your family there.</li>
      </ol>
    ) : isAndroid ? (
      <ol class="steps">
        <li>Open the browser's menu.</li>
        <li>Tap <b>Install app</b> or <b>Add to Home screen</b>.</li>
        <li>Open gzook from the home screen and set up your family there.</li>
      </ol>
    ) : null;
  return (
    <StartPage back="#/" centered>
      <h1>Install gzook on your phone first</h1>
      {installedHere.value ? <p class="lead">gzook is installed. Open it from your home screen and set up your family there.</p>
        : isPhone ? <p class="lead">gzook works as an app on your phone. Installed, it keeps you in your family and tells you when something changes. A browser tab can lose both.</p>
        : (
          <>
            <p class="lead">gzook is an app for your phone. Scan this code with your phone's camera to open it there, then install it and set up your family.</p>
            <Qr text={location.origin} />
          </>
        )}
      {steps}
      <a class="button plain" href="#/join">Join a family that already exists</a>
    </StartPage>
  );
}

export function Qr({ text, level = "M" }: { text: string; level?: "L" | "M" }) {
  const qr = qrcode(0, level);
  qr.addData(text);
  qr.make();
  return <div class="qr" role="img" aria-label="QR code" dangerouslySetInnerHTML={{ __html: qr.createSvgTag({ scalable: true, margin: 4 }) }} />;
}

export function CreateFamily() {
  if (!isInstalled) return <InstallFirst />;
  return <CreateForm />;
}

function CreateForm() {
  const [invite, setInvite] = useState("");
  const [name, setName] = useState("");
  const [familyName, setFamilyName] = useState("");
  const [deviceName, setDeviceName] = useState(deviceGuess());
  return (
    <StartPage back="#/">
      <h1>Set up a new family</h1>
      <Form label="Set up family" submit={async () => enter(await join("family.create",
        { invite_code: invite.trim().toUpperCase(), family_name: familyName, member_name: name, device_name: deviceName }))}>
        <Field label="Invite code" hint="You get it from the person who runs this server." value={invite} set={setInvite} required autocomplete="off" autocapitalize="characters" />
        <Field label="Your name" hint="Your family sees this name when you change something." value={name} set={setName} required maxLength={100} autocomplete="given-name" />
        <Field label="Family name" value={familyName} set={setFamilyName} required maxLength={100} autocomplete="family-name" />
        <Field label="Name of this device" value={deviceName} set={setDeviceName} required maxLength={100} autocomplete="off" />
      </Form>
    </StartPage>
  );
}

/** Accepts a join link or only its code. */
export const joinToken = (text: string) => text.trim().split("/").pop() ?? "";

export function JoinFamily({ token }: { token?: string }) {
  const [code, setCode] = useState(token ?? "");
  const [deviceName, setDeviceName] = useState(deviceGuess());
  return (
    <StartPage back="#/">
      <h1>Join your family</h1>
      <IosHint />
      <Form label="Join family" submit={async () => enter(await join("enrollment.use", { token: joinToken(code), device_name: deviceName }))}>
        <Field label="Link or code" hint="A parent who manages the family finds it under Family, next to your name. It works once, for one hour." value={code} set={setCode} required autocomplete="off" autocapitalize="off" />
        <Field label="Name of this device" value={deviceName} set={setDeviceName} required maxLength={100} autocomplete="off" />
      </Form>
    </StartPage>
  );
}

export function Recover() {
  const [code, setCode] = useState("");
  const [deviceName, setDeviceName] = useState(deviceGuess());
  return (
    <StartPage back="#/">
      <h1>Use your recovery code</h1>
      <IosHint />
      <Form label="Get back in" submit={async () => enter(await join("recovery.use", { recovery_code: code.trim().toUpperCase(), device_name: deviceName }))}>
        <Field label="Recovery code" hint="It works once. You get a new one right after." value={code} set={setCode} required autocomplete="off" autocapitalize="characters" />
        <Field label="Name of this device" value={deviceName} set={setDeviceName} required maxLength={100} autocomplete="off" />
      </Form>
    </StartPage>
  );
}

export function SaveRecoveryCode({ code }: { code: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <main class="start">
      <h1>Save your recovery code</h1>
      <p>If you lose this device, the code lets you back into your family. Write it down or keep it in a password manager. gzook can't show it again.</p>
      <p class="code">{code}</p>
      <div class="stack">
        <Button action={async () => { await navigator.clipboard.writeText(code); setCopied(true); }}>{copied ? "Copied" : "Copy code"}</Button>
        <Button kind="main" action={async () => { await db.save("recovery_code", undefined); recoveryCode.value = undefined; }}>I've saved it</Button>
      </div>
    </main>
  );
}

export function Removed() {
  return (
    <main class="start">
      <h1>This device can't log in</h1>
      <p>A parent may have removed it from the family, or the family was deleted. If the server was just moved or repaired, try again later.</p>
      <div class="stack">
        <Button kind="main" action={() => { live.stop(); live.start(); }}>Try again</Button>
        <Button action={async () => { live.stop(); await forget(); location.hash = "#/"; location.reload(); }}>Set up this device again</Button>
      </div>
    </main>
  );
}
