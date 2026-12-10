import type { Methods } from "./contract";

export type Release = Methods["release.latest"]["result"];

const base64url = (hex: string) =>
  btoa(String.fromCharCode(...hex.match(/../g)!.map((b) => parseInt(b, 16)))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

/**
 * The content of Android's setup QR code. A reset phone downloads the child app,
 * makes it the manager of the phone and passes the link on to it.
 */
export function phoneSetup(release: Release, link: string): string {
  const extra = "android.app.extra.PROVISIONING_";
  return JSON.stringify({
    [`${extra}DEVICE_ADMIN_COMPONENT_NAME`]: "org.gzook.child/org.gzook.child.AdminReceiver",
    [`${extra}DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION`]: release.url,
    [`${extra}DEVICE_ADMIN_PACKAGE_CHECKSUM`]: base64url(release.sha256),
    [`${extra}LEAVE_ALL_SYSTEM_APPS_ENABLED`]: true,
    [`${extra}ADMIN_EXTRAS_BUNDLE`]: { join: link },
  });
}
