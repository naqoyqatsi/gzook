import { useState } from "preact/hooks";
import type { Family, Session } from "../contract";
import * as db from "../db";
import * as live from "../live";
import { isInstalled, isIos } from "../install";
import { pushAvailable, pushSettings, setPush } from "../push";
import { call, forget, RpcError } from "../rpc";
import { phoneSetup, type Release } from "../setup";
import { attempt, clock, device, family, identity, isAdmin, loadFamily, member, recoveryCode, toast } from "../state";
import { showAgo } from "../time";
import { useLoad } from "./device";
import { Qr } from "./start";
import { Button, Choice, Confirm, Field, Form, Header, Icon, Sheet, Toggle } from "../ui";

type Member = Family["members"][number];
type Device = Family["devices"][number];
type Role = Member["role"];

const roleNames: Record<Role, string> = { admin: "Parent, manages the family", parent: "Parent", child: "Child" };

type Open =
  | { sheet: "add" | "code" | "delete" | "logout" | "rename" }
  | { sheet: "member"; member: Member } | { sheet: "connect"; member: Member } | { sheet: "device"; device: Device };

export function FamilyPage() {
  const [open, setOpen] = useState<Open>();
  const close = () => setOpen(undefined);
  const f = family.value!;
  const admin = isAdmin.value;
  useLoad(loadFamily, "");
  return (
    <>
      <Header title="Family" />
      <div class="columns">
        <div>
          {f.members.map((m) => (
            <section class="block member" key={m.member_id}>
              <div class="member-head">
                <h2>{m.name}{m.member_id === identity.value?.member_id ? " (you)" : ""}<small>{roleNames[m.role]}</small></h2>
                {admin && <Button kind="plain" action={() => setOpen({ sheet: "member", member: m })}>Change</Button>}
              </div>
              <ul class="items">
                {f.devices.filter((d) => d.member_id === m.member_id).map((d) => {
                  const text = <><Icon name={m.role === "child" ? "phone" : "screen"} /><span>{d.name}<small>{d.device_id === identity.value?.device_id ? "This device" : d.last_seen_at ? `Seen ${showAgo(d.last_seen_at, clock.value)}` : "Just added"}</small></span></>;
                  return (
                    <li key={d.device_id}>
                      {admin ? <button type="button" class="item" aria-label={`Change ${d.name}`} onClick={() => setOpen({ sheet: "device", device: d })}>{text}<Icon name="next" /></button>
                        : <div class="item">{text}</div>}
                    </li>
                  );
                })}
                {admin && (
                  <li>
                    <button type="button" class="item add" onClick={() => setOpen({ sheet: "connect", member: m })}>
                      <Icon name="plus" /><span>{m.role === "child" ? "Connect a phone" : "Connect a device"}</span>
                    </button>
                  </li>
                )}
              </ul>
            </section>
          ))}
          {admin && <Button kind="main" action={() => setOpen({ sheet: "add" })}>Add someone</Button>}
        </div>
        <div>
          <PushSection />
          {admin && (
            <section class="block">
              <h2>Your family's data</h2>
              <div class="items">
                <Button kind="item" action={() => setOpen({ sheet: "rename" })}>Rename the family</Button>
                <Button kind="item" action={() => setOpen({ sheet: "code" })}>Get a new recovery code</Button>
                <Button kind="item" action={exportData}>Download all data</Button>
                <Button kind="item bad" action={() => setOpen({ sheet: "delete" })}>Delete the family</Button>
              </div>
            </section>
          )}
          <section class="block"><div class="items"><Button kind="item bad" action={() => setOpen({ sheet: "logout" })}>Log out on this device</Button></div></section>
        </div>
      </div>
      {open?.sheet === "add" && <AddMember close={close} done={(m) => setOpen({ sheet: "connect", member: m })} />}
      {open?.sheet === "connect" && <Connect member={open.member} close={close} />}
      {open?.sheet === "member" && <ChangeMember member={open.member} close={close} />}
      {open?.sheet === "device" && <ChangeDevice device={open.device} close={close} />}
      {open?.sheet === "rename" && <RenameFamily close={close} />}
      {open?.sheet === "delete" && <DeleteFamily close={close} />}
      {open?.sheet === "code" && (
        <Confirm title="Get a new recovery code?" text="Your old code will stop working." label="Get a new code" close={close}
          action={async () => {
            const { recovery_code } = await call("recovery.renew", {});
            await db.save("recovery_code", recovery_code);
            recoveryCode.value = recovery_code;
          }} />
      )}
      {open?.sheet === "logout" && (
        <Confirm title="Log out on this device?" label="Log out" close={close}
          text={admin ? "To come back, you'll need your recovery code or a code from another parent who manages the family." : "To come back, you'll need a code from a parent who manages the family."}
          action={async () => {
            // Otherwise the app would log in again when the server closes the WebSocket.
            live.stop();
            try {
              await call("auth.logout", {});
            } catch (e) {
              live.start();
              throw e;
            }
            await leave();
          }} />
      )}
    </>
  );
}

async function leave(): Promise<void> {
  live.stop();
  await forget();
  location.hash = "#/";
  location.reload();
}

function PushSection() {
  const s = pushSettings.value;
  const needsInstall = isIos && !isInstalled;
  return (
    <section class="block">
      <h2>Notifications on this device</h2>
      {pushAvailable ? (
        <>
          <Toggle label="When something changes" hint="Rules, family members, listening and failed uninstalls" on={s.on}
            set={(on) => void attempt(() => setPush({ ...s, on }))} />
          <Toggle label="Notifications from children's phones" hint="Can be many" on={s.on && s.relayed} disabled={!s.on}
            set={(relayed) => void attempt(() => setPush({ ...s, relayed }))} />
        </>
      ) : <p>{needsInstall ? "To get notifications, add gzook to the Home Screen: tap Share, then \"Add to Home Screen\". You'll need to connect it again as a new device." : "This browser can't show notifications from gzook."}</p>}
    </section>
  );
}

async function exportData(): Promise<void> {
  const data = await call("family.export", {});
  const a = document.createElement("a");
  a.href = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], { type: "application/json" }));
  a.download = "gzook-export.json";
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 60_000);
}

function AddMember({ close, done }: { close: () => void; done: (m: Member) => void }) {
  const [name, setName] = useState("");
  const [role, setRole] = useState<Role>("child");
  return (
    <Sheet title="Add someone" close={close}>
      <Form label="Add" submit={async () => {
        const { member_id } = await call("member.add", { name, role });
        await loadFamily();
        done({ member_id, name, role });
      }}>
        <Field label="Name" value={name} set={setName} required maxLength={100} autocomplete="off" />
        <Choice label="Role" options={[["child", "Child"], ["parent", "Parent"], ["admin", "Manager"]]} value={role} set={setRole} />
        <p class="hint">{roleHint(role)}</p>
      </Form>
    </Sheet>
  );
}

const roleHint = (role: Role) => ({
  child: "Their phones follow the rules you set.",
  parent: "Can change rules, see reports and listen.",
  admin: "A parent who can also add and remove people and devices.",
})[role];

function Connect({ member: m, close }: { member: Member; close: () => void }) {
  const [code, setCode] = useState<Session>();
  const [release, setRelease] = useState<Release | null>(null);
  const [before] = useState(() => new Set(family.value!.devices.map((d) => d.device_id)));
  const added = family.value!.devices.find((d) => d.member_id === m.member_id && !before.has(d.device_id));
  if (added) {
    return <Sheet title={`${device(added.device_id)!.name} is connected`} close={close}><Button kind="main" action={close}>Done</Button></Sheet>;
  }
  const child = m.role === "child";
  const title = child ? `Connect ${m.name}'s phone` : `Connect a device for ${m.name}`;
  const show = async () => {
    if (child) setRelease(await latestRelease());
    setCode(await call("enrollment.create", { member_id: m.member_id }));
  };
  if (!code) {
    return (
      <Sheet title={title} close={close}>
        {child && <p>The phone must be new or reset to factory settings. A reset deletes everything on it, so save photos and other files first. It needs Android 9 or later. A phone that was in a family before doesn't need a reset: open gzook on it and tap “Scan the parent's code”.</p>}
        <p>You'll get a code to scan with the {child ? "phone during its setup" : "device's camera"}. It works once, for one hour. Don't share it with anyone else: whoever uses it gets {m.name}'s access.</p>
        <Button kind="main" action={show}>Show the code</Button>
      </Sheet>
    );
  }
  const url = `${location.origin}/#/join/${code.token}`;
  const copy = <Button action={async () => { await navigator.clipboard.writeText(url); toast("Link copied"); }}>Copy the link instead</Button>;
  if (child && !release) {
    return <Sheet title={title} close={close}><p>This server doesn't offer the app for the child's phone yet.</p>{copy}</Sheet>;
  }
  const minutes = Math.min(60, Math.ceil((code.expires_at - clock.value / 1000) / 60));
  return (
    <Sheet title={title} close={close}>
      {child && (
        <ol>
          <li>Turn on the phone and stay on the first welcome screen.</li>
          <li>Tap an empty spot on that screen 6 times, until the phone offers to scan a code.</li>
          <li>Scan this code and follow the steps on the phone. Android says that the phone belongs to your organization. That means your family.</li>
        </ol>
      )}
      {child && (
        <p class="hint">Was the phone in your family before? Then open gzook on it, tap “Scan the parent's code” and scan this code instead.</p>
      )}
      {/* Setup codes are long, so they get the level with the largest squares. */}
      <Qr text={release ? phoneSetup(release, url) : url} level={release ? "L" : "M"} />
      <p class="hint">{minutes > 0 ? `Works for another ${minutes} min. This window changes when the device is connected.` : "The code has expired. Close this window and get a new one."}</p>
      {!child && copy}
    </Sheet>
  );
}

/** The app for a child's phone, or null if the server has none. */
async function latestRelease(): Promise<Release | null> {
  try {
    return await call("release.latest", { app: "child", channel: "stable" });
  } catch (e) {
    if (e instanceof RpcError && e.code === "not_found") return null;
    throw e;
  }
}

function ChangeMember({ member: m, close }: { member: Member; close: () => void }) {
  const [name, setName] = useState(m.name);
  const [role, setRole] = useState(m.role);
  const [removing, setRemoving] = useState(false);
  const self = m.member_id === identity.value?.member_id;
  if (removing) {
    return <Confirm title={`Remove ${m.name}?`} label={`Remove ${m.name}`} close={close}
      text={m.role === "child" ? "Their phones will no longer follow any rules, and their reports will be deleted. gzook stays on the phones, so you can connect one again without a reset: open gzook on it and scan a new code." : "All their devices will lose access to the family."}
      action={async () => { await call("member.remove", { member_id: m.member_id }); await loadFamily(); }} />;
  }
  return (
    <Sheet title={m.name} close={close}>
      <Form label="Save" submit={async () => { await call("member.update", { member_id: m.member_id, name, role }); await loadFamily(); close(); }}>
        <Field label="Name" value={name} set={setName} required maxLength={100} autocomplete="off" />
        {m.role !== "child" && (
          <>
            <Choice label="Role" options={[["parent", "Parent"], ["admin", "Manager"]]} value={role} set={setRole} />
            <p class="hint">{roleHint(role)}</p>
          </>
        )}
      </Form>
      {!self && <Button kind="plain" action={() => setRemoving(true)}>Remove from the family</Button>}
    </Sheet>
  );
}

function ChangeDevice({ device: d, close }: { device: Device; close: () => void }) {
  const [name, setName] = useState(d.name);
  const [removing, setRemoving] = useState(false);
  if (removing) {
    return <Confirm title={`Remove ${d.name}?`} label={`Remove ${d.name}`} close={close}
      text={member(d.member_id)?.role === "child" ? "The phone will no longer follow any rules, and its reports will be deleted. gzook stays on the phone, so you can connect it again without a reset: open gzook on it and scan a new code."
        : "It will lose access to the family."}
      action={async () => { await call("device.remove", { device_id: d.device_id }); await loadFamily(); }} />;
  }
  return (
    <Sheet title={d.name} close={close}>
      <Form label="Save" submit={async () => { await call("device.rename", { device_id: d.device_id, name }); await loadFamily(); close(); }}>
        <Field label="Name" value={name} set={setName} required maxLength={100} autocomplete="off" />
      </Form>
      {d.device_id !== identity.value?.device_id && <Button kind="plain" action={() => setRemoving(true)}>Remove this device</Button>}
    </Sheet>
  );
}

function RenameFamily({ close }: { close: () => void }) {
  const [name, setName] = useState(family.value!.name);
  return (
    <Sheet title="Rename the family" close={close}>
      <Form label="Save" submit={async () => { await call("family.rename", { name }); await loadFamily(); close(); }}>
        <Field label="Family name" value={name} set={setName} required maxLength={100} autocomplete="off" />
      </Form>
    </Sheet>
  );
}

function DeleteFamily({ close }: { close: () => void }) {
  const [name, setName] = useState("");
  const f = family.value!;
  return (
    <Sheet title="Delete the family?" close={close}>
      <p>All members, devices, rules and reports will be deleted, and every device loses access. This can't be undone.</p>
      <Form label="Delete everything" disabled={name !== f.name} submit={async () => { await call("family.delete", { family_name: name }); await leave(); }}>
        <Field label={`Type "${f.name}" to confirm`} value={name} set={setName} required autocomplete="off" />
      </Form>
    </Sheet>
  );
}
