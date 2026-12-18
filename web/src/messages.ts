// What other people's changes look like in the app and in pushes.
import type { Push, Request } from "./contract";

type Part = Extract<Push, { event: "rules.changed" }>["parts"][number];
type Change = Extract<Push, { event: "family.changed" }>["change"];

const partNames: Record<Part, string> = { schedule: "the schedule", app_modes: "the apps", override: "the bonus or break time", developer: "developer options", default_apps: "the default apps" };

export function rulesText(by: string, device: string, parts: Part[]): string {
  return `${by} changed ${parts.map((p) => partNames[p]).join(" and ")} on ${device}`;
}

export function familyText(change: Change, by: string, member: string, device: string): string {
  switch (change) {
    case "device_added": return `${device} was added for ${member || by}`;
    case "device_renamed": return `${by} renamed a device to ${device}`;
    case "device_removed": return `${by} removed ${device || "a device"}`;
    case "member_added": return `${by} added ${member} to the family`;
    case "member_updated": return `${by} changed the name or role of ${member}`;
    case "member_removed": return `${by} removed ${member || "someone"} from the family`;
    case "recovery_used": return `${by} used a recovery code to add ${device}`;
    case "family_renamed": return `${by} renamed the family`;
    case "family_deleted": return `${by} deleted the family and all its data`;
    case "family_exported": return `${by} exported the family's data`;
  }
}

export const listenText = (by: string, device: string) => `${by} is listening to ${device}`;

type Asked = Pick<Request, "kind" | "minutes" | "text"> & { app: string };

/** What a child asks, such as "asks for 30 min bonus time". */
export function asksText(r: Asked): string {
  switch (r.kind) {
    case "time": return `asks for ${r.minutes} min bonus time`;
    case "app": return `asks to use ${r.app}`;
    case "other": return `asks: “${r.text}”`;
  }
}

export const askText = (child: string, r: Asked) => `${child} ${asksText(r)}`;

/** The title, text and page of a push. */
export function pushContent(p: Push): { title: string; body: string; page: string; tag?: string } {
  switch (p.event) {
    case "rules.changed":
      return { title: p.device_name, body: rulesText(p.by_name, p.device_name, p.parts), page: `#/device/${p.device_id}` };
    case "family.changed":
      return { title: "Family", body: familyText(p.change, p.by_name, p.member_name ?? "", p.device_name ?? ""), page: "#/family" };
    case "listen.started":
      return { title: p.device_name, body: listenText(p.by_name, p.device_name), page: `#/device/${p.device_id}` };
    case "command.finished":
      return { title: p.device_name, body: "An app couldn't be uninstalled", page: `#/device/${p.device_id}/apps` };
    case "request.added": {
      const asked = askText(p.member_name, { kind: p.kind, minutes: p.minutes ?? null, text: p.text ?? null, app: p.title ?? "an app" });
      return { title: p.device_name, body: p.note ? `${asked}\n“${p.note}”` : asked, page: "#/", tag: `request-${p.request_id}` };
    }
    case "notifications.added": {
      const text = [p.title, p.text].filter(Boolean).join(": ") || p.package;
      return {
        title: p.device_name, page: "#/notifications", tag: `notifications-${p.device_id}`,
        body: p.count > 1 ? `${text}\nand ${p.count - 1} more` : text,
      };
    }
  }
}
