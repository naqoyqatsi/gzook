# gzook rewrite: open questions

Status: open. We discuss each question, then move the decision into the final
requirements.

## Given

These come from the rewrite brief and are not open:

- Gzook Child stays the Device Owner (DO) app. It has its own screens: the
  phone's mode, gzook's messages, preferences, the gzook apps and About.
- The launcher is part of the DO app, which makes it the home screen for good.
  (It was a separate APK at first; see C10.)
- Family data lives in a central database on the server.
- The server is open source. Anyone can run it on their own hardware and point
  Gzook Child and Gzook Parent at it.
- Listening uses streaming, not a phone call.
- Gzook Child updates itself from releases published on the gzook server.
- Communication between family members stays as opaque to the server as
  possible: the server stores and relays encrypted blobs. (Replaced by S5 in
  `requirements.md`: family data is stored in plain text.)

## Context: the current version

The child app is both the DO app and the launcher. ntfy relays messages. The
family shares one key, and each device signs what it sends with its own key.
Listening places a phone call (`PlaceCall` / `CallService`). The child APK is
published on Codeberg.

---

## 1. Server: a generic E2E product or a custom gzook server?

### 1.1 Product split

- **S1. One product or two?** Decided: one gzook server that does
  everything. See `requirements.md`.
- **S2. Build on ntfy or replace it?** Decided. See
  `requirements.md`.
- **S3. Stack and deployment.** Decided. See `requirements.md`.
- **S4. License and repositories.** Decided. See
  `requirements.md`.

### 1.2 What the server can see

- **S5. Plain-text fields.** Decided: the server stores family data in plain
  text. See `requirements.md`.
- **S6. Metadata.** Decided. See
  `requirements.md`.
- **S7. Privacy and compliance.** Decided, apart from the legal review. See
  `requirements.md`.

### 1.3 Tenancy and operations

- **S8. Many families per server.** Decided, with no quotas for now. See
  `requirements.md`.
- **S9. A public default server.** Decided: yes. See `requirements.md`.
- **S10. Scale and reliability targets.** Decided. See
  `requirements.md`.

### 1.4 Protocol, crypto and state

- **S11. Crypto model.** Decided: devices trust their server. See
  `requirements.md`.
- **S12. Two writers at once.** Decided: one version number per device's
  rules. See `requirements.md`.
- **S13. History.** Decided: notifications and finished commands are kept for 7
  days, app usage for 90 days.
- **S14. Push to phones.** Decided: Web Push for the parent app, a WebSocket for
  the child's phone. See `requirements.md`.
- **S15. Spec and test vectors.** Decided. See
  `requirements.md`.

### 1.5 Streaming

- **S16. Transport for listening.** Decided: WebRTC with a built-in TURN relay.
  See `requirements.md`.

### 1.6 Releases

- **S17. Release hosting.** Decided. See `requirements.md`.

---

## 2. Child app (Device Owner) and launcher

### 2.1 Scope

- **C1. Features to keep.** Today the child app handles policy and time
  rules, the installed-app list, uninstalling apps, app usage, status pings,
  notification relay and calls. Which of these must be in v1? Is there
  anything new, such as location, web filtering, an SOS button, or the child
  asking for more time?
- **C2. Supported devices.** What's the minimum Android version (today it's
  9)? Which manufacturers matter most? Xiaomi already needs special handling.
- **C3. Migration.** Decided: start fresh. See `requirements.md`.

### 2.2 DO app without a UI

- **C4. What "no UI" means.** Android requires a visible notification for a
  foreground service, and the child still sees things like the screen shown
  when an app is blocked or time is up. Which child-facing screens stay in the
  DO app, which move to the launcher, and which go away?
  Decided: the child gets a notification about every rule change (see
  `requirements.md`).
- **C5. Pairing with no input.** Decided: the setup QR code carries the token. See
  `requirements.md`.
- **C6. Phones that can't be Device Owner.** Decided: not supported. See
  `requirements.md`.
- **C7. Tamper resistance.** How do we handle safe mode, factory reset, clock
  changes and turning off Wi-Fi or mobile data? What is the parent told?
- **C8. Offline.** The phone enforces its rules with no network. For how long,
  and what happens when it reconnects?
- **C9. Server configuration.** How does the phone learn the server URL: from
  the provisioning or pairing QR code? Do we pin the server's identity? Can a
  family move to another server later?

### 2.3 Launcher APK

- **C10. How the launcher talks to the DO app.** Decided: they are one app. The
  launcher was a separate APK that read the mode through a content provider; it
  was merged into the DO app, which uninstalls the old one. Third-party launchers
  aren't allowed.
- **C11. Is the launcher optional?** Decided: no. The DO app sets its own home
  screen as the persistent home app, so Settings can't change it.
- **C12. Launcher settings.** Decided: the child chooses favorites and the clock
  format on the phone. There are no themes.

### 2.4 Listening (child side)

- **C13. Android limits on the mic.** Starting the microphone from the
  background is restricted on newer Android versions, and since Android 12 the
  phone shows a mic indicator that we can't hide. We need to check which
  exemptions a DO app gets.
- **C14. Scope.** Decided: audio only, one way. See `requirements.md`.

### 2.5 Self-update

- **C15. Who builds and signs APKs.** Decided: the project. See
  `requirements.md`.
- **C16. How updates roll out.** Decided: automatically, a few phones first. See
  `requirements.md`.
- **C17. Android developer verification.** Checked on 2026-12-10. Applies to
  certified devices with Android 8 or later.
  - Since 2026-09-30: enforced in Brazil, Indonesia, Singapore and Thailand, for
    selected participating stores. Global rollout starts in January 2027 and
    expands gradually to all installation sources. Google gives no date for apps
    installed directly from a developer's own server.
    ([distributor guide](https://developer.android.com/developer-verification/guides/distributor-resources))
  - A full account costs $25 and needs an identity check. An organization also
    needs a D-U-N-S number. Package names and signing keys are registered.
    ([FAQ](https://developer.android.com/developer-verification/guides/faq))
  - A free limited account covers up to 50 authorized devices.
    ([guide](https://developer.android.com/developer-verification/guides/limited-distribution))
  - Without registration, a user needs ADB or the "advanced flow", which has a
    24-hour wait. Updates to unregistered apps fail if neither is used.
  - Google's pages don't say whether Device Owner setup by QR code or silent
    updates by a Device Owner app are checked. The exemption for managed devices
    mentions only an organization's store.
  - Postponed. To decide before the public launch: does the project register with
    a full account, and as a person or an organization?

---

## 3. Parent app

- **P1. Platforms.** Decided: the parent app is a PWA. See
  `requirements.md`. The crypto and protocol must work in browsers.
- **P2. Family model.** Keep "one admin and several parents, and children with
  several devices"? Add more roles, like a grandparent or babysitter with
  limited rights?
- **P3. Lost phones.** Decided: another admin's device or a recovery code. See
  `requirements.md`.
- **P4. Setting up a child phone.** Decided: yes. See `api.md`.
- **P5. Listening: legal and ethical position.** Decided: always visible to the
  child, no recording, no log. See `requirements.md`. The legal review (S7) covers
  it too.
- **P6. Approving updates.** If updates need parent approval (C16), what does
  the parent see and decide?
- **P7. Distribution.** Play Store, F-Droid, from the gzook server, or several
  of these? Developer verification (C17) applies here too.
- **P8. Background connection.** The parent app keeps listening in the
  background today. Should it keep doing that, or rely on push (S14)?

---

## Suggested order

S1–S6 → S11–S12 → C15–C17 → C4–C6 → S16, C13–C14, P5, then the rest. The relay,
the crypto model and how APKs are signed shape most of the other answers.
