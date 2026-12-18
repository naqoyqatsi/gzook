# gzook rewrite: requirements

Decisions moved here from `open-questions.md`.

## Server

- **S1. One product.** A single gzook server handles everything: the relay,
  family data, push to devices, and releases. There is no separate
  generic E2E relay project.

- **S2. No ntfy.** The server has its own API and WebSocket.

- **S4. License and repository.** The server is AGPL and the Android apps are GPL.
  The server, parent PWA, child app and launcher share one repository.

- **S6. Metadata.** Metadata isn't hidden from the server. IP addresses stay in
  logs for 7 days at most.

- **S10. Scale.** One server handles 1,000 families. A rule change reaches a
  connected phone within 2 seconds.

- **S15. API contract.** `api.md` describes the API, and JSON Schema files define
  the messages. The tests of the server and both apps use the same example
  messages.

- **S5. Family data is plain text.** The server stores family data in ordinary
  tables and can read all of it. This replaces the brief's requirement that
  the server only stores and relays encrypted blobs.
  - Connections use TLS.
  - Family data is never written to logs.
  - Each device has its own key and uses it to log in.

- **S8. Signup mode.** The operator chooses how new families are created:
  - `closed` (the default): a new family needs an invite code from the
    operator (`gzook-server invite create`).
  - `open`: anyone can create a family, with rate limits per IP and a small
    proof-of-work. Meant for a public server (S9).

- **S9. Public server.** The project runs a public server that hosts other
  families. Anyone can still run their own server.

- **S7. Data protection.**
  - Relayed notifications and finished commands are kept for 7 days, and app
    usage for 90 days.
  - An admin can export or delete all of the family's data from the parent app.
    Deleted data also disappears from backups after 30 days.
  - Backups are encrypted, and the key is stored elsewhere.
  - A lawyer reviews GDPR and COPPA compliance, the privacy policy and parental
    consent before the public server launches.

- **S11. Trust.** Devices trust their server. Rules and commands aren't signed;
  the server checks that the sender is allowed to make the change. A family that
  doesn't trust the public server can run its own.

- **S12. No blind overwrites.** Each child device has one version number for its
  rules. A change must be based on the current version; otherwise the server
  rejects it and the parent app loads the latest rules.

- **Change notifications.** There is no stored history of changes.
  - All parents in the family are told who did what when:
    - a child device's rules change;
    - a device or family member is added or removed;
    - a member's role changes;
    - a recovery code is used;
    - the family's data is exported or deleted.
  - The child is told about every change to the rules of their device. The
    device compares the new rules with its local copy to say what changed.

- **P3. Lost parent phone.** A parent who loses their phone adds a new one with:
  - a QR code from an admin's device; or
  - the recovery code that each admin saves during setup. It is a long random
    code that works once, and the admin gets a new one after using it. The
    server stores only its hash.

  If neither is available, the operator of a self-hosted server can issue a new
  recovery code. On the public server, the family has to set up again.

- **S14. Push to parents.** When the parent app is closed, parents get a push
  for rule changes, family changes, failed commands and the start of listening. A push for each
  notification relayed from a child's phone is a setting, off by default.

- **S14. Reaching the child's phone.** The child's phone keeps a WebSocket open to
  the server. As a backup, it also checks for changes about every 15 minutes.
  - Battery use is measured early with a small test app: 24 hours on Wi-Fi and
    24 hours on mobile data, on a Xiaomi and one other phone, with keepalives of
    1, 5 and 10 minutes, compared with a run without the app. The target is at
    most 2–3% a day.
  - If it uses more, FCM is added as a wake-up signal for the public server. The
    WebSocket stays in use everywhere else.

- **S8. No quotas for now.** The server tracks the data volume of each family per
  day, with relayed audio counted separately. The operator can see it.

- **S8. Roles.** Each family member has a role: `admin`, `parent` or `child`.
  A device has the rights of its member, and the server enforces them. A child
  device can't add or remove devices or change rules. It knows the names of all
  family members and their devices, but not when they were last seen or their
  status. A family chat will build on this. Only an
  admin can manage members and devices, including adding a child's phone. Any
  parent can change rules and send commands.

- **S3. Stack.**
  - The server is written in Go.
  - Messages on the wire are JSON.
  - The API is RPC-style: every call is `POST /rpc/<method>`. A WebSocket only
    tells devices that something changed. The methods are in `api.md`.
  - All server data is in one SQLite database, except release files, which are
    on disk. The schema is in `db.md`.
  - The server is a single binary that includes the parent PWA. There is also a
    Docker image.
  - The server gets its own HTTPS certificates from Let's Encrypt. It can also
    run behind a reverse proxy.

## Apps

- **Child app:** a native Android app for Android 9 or later.
- **C3. No migration.** Phones with the old child app are reset and set up again.
  The new app has its own signing key.
- **C6. Device Owner only.** The child app works only as Device Owner, so a phone
  in use must be factory reset before setup. There is no weaker mode.
- **P1. Parent app:** a Progressive Web App (PWA), so parents can use any
  platform with a modern browser, including iOS.
- **Parent app stack:** Preact.
- **Setup code.** The QR code for a new device contains
  `<server URL>/#/join/<token>`. A browser opens it as a link, and the child app
  reads the server's address and the token from it. For a child's phone, the link
  is part of Android's setup QR code.
- **Removed phones.** Only admins can remove a child's phone. The phone then lifts
  all rules but stays managed by gzook, with factory reset, safe mode, new users and
  app control still locked. To connect it again, a parent shows a new code, and the
  phone scans it in gzook, without a reset. There is no way to free the phone from
  gzook except a factory reset, or "Give up Device Owner" in debug builds.
- On an iPhone or iPad, the parent app must be added to the Home Screen before it
  is connected. Otherwise it can't get pushes.

## Releases

- **C15. Official APKs.** The project builds and signs one official version of
  each APK, and every server distributes it. The signing key is never stored on
  a gzook server.
- **S17. Release hosting.** Self-hosted servers download new releases from the
  public server automatically. The operator can turn this off and add APKs by
  hand. A server checks that an APK has the official signature before offering
  it. There is no separate signed manifest.
- **C16. Updates on the child's phone.** Updates install automatically, without
  parent approval, when the phone is idle and charging.
  - The public server offers a new release to a few phones first, then to
    everyone.
  - There is no rollback. A bad release is fixed by a newer one.

## Listening

- **C14. Scope.** Audio only, from the child's phone to the parent. No camera and
  no two-way talk in the first version.
- **S16. Transport.** WebRTC, directly between the devices when possible,
  otherwise through a TURN relay built into the gzook server.
- **P5. Visibility.**
  - Any parent can listen. There is no time limit.
  - The child's phone shows a notification with the parent's name the whole time,
    and another when listening ends.
  - The other parents are told when listening starts.
  - There is no record button. The server doesn't store audio or a log of
    listening sessions.
- Listening ends when the parent stops it, or when the connection has been lost
  for 30 seconds.

## Child phone rules

- **Lock mode.** A child device is either `locked` or `unlocked`. There are no
  other modes. The mode is computed on the device:
  - While an override is active (`now < override_until`), the mode is
    `override_mode`.
  - Otherwise the schedule decides.
- **Override.** Each device has at most one override: `override_mode`
  (`locked` or `unlocked`) and `override_until` (a timestamp). It runs on the
  clock, whether or not the device is in use.
  - Bonus time is an `unlocked` override.
  - Break time is a `locked` override. It works exactly like bonus time, with
    the opposite mode. There is no separate "Lock now" action.
  - Adding the same kind extends the current override. Adding the opposite kind
    replaces it: the new override starts now, and the remaining time of the old
    one is dropped.
  - Bonus time on a phone that is already open is added after the next lock
    would start: 30 minutes on a phone that is open until 21:00 keep it open
    until 21:30. Break time on a locked phone works the same way.
  - "Back to schedule" clears the override early.
- **Schedule.** Each device has its own schedule. Its entries have no names or
  types such as bedtime or school time. A parent can copy a schedule to
  selected devices, including devices of different children.
- **App modes.** App modes are set per device. A parent can copy them to
  selected devices, the same way as a schedule. Each app has one of three
  modes:
  - `allowed`: works even when the phone is locked (e.g. the phone app).
  - `blocked`: hidden even when the phone is unlocked.
  - `follow` (the default): works when unlocked. When locked, its icon stays in
    place but is grayed out, and Android refuses to open it.
- **Default apps.** A parent chooses the app for each job on the phone: calls,
  messages, camera, clock and contacts. The chosen apps always work, whatever
  the schedule and the app modes say, and other apps that can do the same job
  follow the rules. The child can't choose other defaults on Android 14 and
  later; on older phones gzook puts the parent's choice back whenever it checks
  the rules. A job without a choice keeps the phone's own default, which counts
  only if it came with the phone. gzook's home screen is always the launcher.
- **Apps that always work.** Besides the default apps, the current phone app,
  the emergency apps, Settings, the home screen and the keyboards ignore the
  schedule and the app modes. The phone app does because calls ring through it.

## Requests

`child-features.md` explains why gzook also has to work for the child.

- **K1. Nothing takes anything away.** A request can only add bonus time, let an
  app work or ask for something in words. It never locks the phone.
- **K3. A parent decides.** Every request goes to all parents, with a push if
  their app is closed. The first answer counts.
- **Kinds.** Bonus time of 15, 30 or 60 minutes; an app; or anything else in the
  child's words. The child can add a note, and the parent a reply.
- **Approving** time gives bonus time, like "Add time", and the parent can change
  the minutes first. Approving an app sets its mode to "follows the schedule" or
  "always allowed", for good.
- **Limits.** A phone has at most 3 open requests. A declined request can't be
  sent again for 15 minutes. The child can withdraw an open request.
- **Expiry.** A request for time expires after an hour, others after 24 hours.
- The child is told about every answer and every expired request.

## Tasks

- **Only parents plan.** Parents add, change and delete a child's tasks. A child
  who wants a change talks to a parent.
- **A task** has a title, one day or the same weekdays every week, and an
  optional time by which it should be done, such as 17:00.
- **The child's to-do list** is in gzook on the phone. The child checks off a task
  there, also without a connection; the server hears of it later. A check can be
  undone.
- **On the home screen**, a small snail sits next to the Ask button while the
  child has tasks today. It carries one parcel for each task left, at most three.
  Every 20 to 30 seconds it blinks, waves its eyes or wiggles, and it never looks
  urgent. When the last task is done it dances once, then naps until the next day
  with tasks. It keeps still when Android's animations are off. Tapping it opens
  the to-do list.
- **One reminder** 30 minutes before a task's deadline, unless it is done. After
  the deadline, the task stays on the list as it was.
- **Nothing is taken away** (K1): a task that wasn't done is simply not done, and
  tasks never lock or open the phone.
- **Parents** see which of today's tasks are done, and are told in the app when
  the child does one or another parent changes the list.
