# gzook server: API

Follows `requirements.md` and `db.md`. `../contract/api.json` defines the exact
messages.

## 1. Conventions

- Every call is `POST /rpc/<method>` with a JSON body, over HTTPS. The body is
  `{}` when a method takes no parameters.
- Calls need a session token (`Authorization: Bearer <token>`), except for the
  methods marked **public**.
- The server takes the family and the caller's role from the session, never from
  the body. An ID that belongs to another family gives `not_found`.
- Times are Unix seconds in UTC.
- A body can have at most 1 MiB.
- Each client address can make 30 public calls at once and one more every 2
  seconds. Opening a WebSocket counts as a public call.

Success is HTTP 200, and the body is the result. A failed call returns:

```json
{ "error": { "code": "not_found", "message": "Device not found" } }
```

| HTTP status | Codes |
|---|---|
| 400 | `invalid_params`, `invalid_token`, `key_in_use`, `last_admin` |
| 401 | `unauthenticated`, `device_removed` |
| 403 | `forbidden` |
| 404 | `not_found`, `unknown_method` |
| 409 | `version_conflict`, `device_offline`, `already_answered` |
| 429 | `rate_limited` |
| 500 | `internal` |

Three things use GET because the client requires it: opening the WebSocket,
loading the PWA's files, and downloading an APK.

## 2. Methods

"Who" is the lowest role that may call the method. **parent** includes admins.
**child** means a child device, and only for itself.

### Login

| Method | Who | Parameters | Result |
|---|---|---|---|
| `auth.challenge` | public | `device_id` | `challenge` |
| `auth.login` | public | `device_id`, `challenge`, `signature` | `token`, `expires_at` |
| `auth.logout` | any | | |

- `public_key` in the joining methods is a P-256 key in SPKI format, in base64.
- The device signs this text with ECDSA and SHA-256, with line breaks and no
  final line break. `<server URL>` is the server's public URL without a trailing
  slash:

  ```
  gzook-login-v1
  <server URL>
  <device_id>
  <challenge>
  ```

- `signature` is the 64-byte `r || s` form in base64, which WebCrypto produces.
  Android produces the DER form, so the child app has to convert it.
- A challenge works once and expires after a minute. A session lasts 24 hours.
- `auth.logout` ends all sessions of the device.
- `auth.login` fails with `device_removed` if the device was removed from its
  family, also when its member or the whole family was deleted. Only a correct
  signature gets this answer. A child device then lifts all rules but stays
  Device Owner, and waits until a parent's setup code is scanned in gzook. Every
  other error leaves its rules in place.

### Joining

| Method | Who | Parameters | Result |
|---|---|---|---|
| `family.create` | public | `invite_code` or `proof_of_work`, `family_name`, `member_name`, `device_name`, `public_key` | `family_id`, `member_id`, `device_id`, `recovery_code` |
| `enrollment.create` | admin | `member_id` | `token`, `expires_at` |
| `enrollment.use` | public | `token`, `device_name`, `public_key` | `family_id`, `member_id`, `device_id` |
| `recovery.use` | public | `recovery_code`, `device_name`, `public_key` | `family_id`, `member_id`, `device_id`, `recovery_code` |
| `recovery.renew` | admin | | `recovery_code` |

`recovery_code` in a result is a new code and is shown only once. An enrollment
token works once and expires after an hour. An invite code works once and expires
after 7 days.

### Family

| Method | Who | Parameters | Result |
|---|---|---|---|
| `family.get` | parent, child | | family, members, devices with their `last_status` |
| `family.rename` | admin | `name` | |
| `family.export` | admin | | all of the family's data |
| `family.delete` | admin | `family_name`, as confirmation | |
| `member.add` | admin | `name`, `role` | `member_id` |
| `member.update` | admin | `member_id`, `name`, `role` | |
| `member.remove` | admin | `member_id` | |
| `device.rename` | admin | `device_id`, `name` | |
| `device.remove` | admin | `device_id` | |

A child device gets the family too, so the child knows everyone's name and
devices, but `last_seen_at` and `last_status` are null for it.

Removing a member also removes their devices. The last admin can't be removed or
given another role (`last_admin`). A child can't become a parent, or the reverse.
Names have 1 to 100 characters.

### Rules

| Method | Who | Parameters | Result |
|---|---|---|---|
| `rules.get` | parent, child | `device_id` | rules |
| `rules.setSchedule` | parent | `device_id`, `rules_version`, `schedule` | `rules_version` |
| `rules.setAppMode` | parent | `device_id`, `rules_version`, `package`, `mode` | `rules_version` |
| `rules.setOverride` | parent | `device_id`, `rules_version`, `mode`, `until` | `rules_version` |
| `rules.clearOverride` | parent | `device_id`, `rules_version` | `rules_version` |
| `rules.setDefaultApp` | parent | `device_id`, `rules_version`, `role`, `package` | `rules_version` |
| `rules.copy` | parent | `from_device_id`, `parts`, `targets` | `targets` |

Rules look like this:

```json
{
  "device_id": "d2",
  "rules_version": 7,
  "schedule": [{ "weekdays": [1, 2, 3, 4, 5], "from": "21:00", "to": "07:00" }],
  "app_modes": { "com.example.game": "blocked" },
  "override": { "mode": "unlocked", "until": 1796929200 }
}
```

- `override` is `null` when there is none.
- `rules.setAppMode` with the mode `follow` removes the app from `app_modes`.
- `rules.setDefaultApp` chooses the app for a job: `phone`, `messages`,
  `camera`, `clock` or `contacts`. A null `package` removes the job from
  `default_apps`, so the phone's own default applies again.
- `rules.setOverride` takes an end time, so repeating the call adds no extra
  time. The end time can be at most a year away.
- A schedule has at most 50 windows.
- If `rules_version` is out of date, the call fails with `version_conflict`. The
  error includes the current rules:

```json
{
  "error": {
    "code": "version_conflict",
    "message": "The rules have changed",
    "rules": [{ "device_id": "d2", "rules_version": 8, "schedule": [], "app_modes": {}, "override": null }]
  }
}
```

After a conflict, the parent app repeats app mode and override changes by itself
with the new version. For a schedule, it shows the current one to the parent
first.

`rules.copy` copies `schedule`, `app_modes` or both. Either every target is
updated or none is:

```json
{
  "from_device_id": "d2",
  "parts": ["schedule", "app_modes"],
  "targets": [
    { "device_id": "d3", "rules_version": 4 },
    { "device_id": "d5", "rules_version": 11 }
  ]
}
```

### Reports

| Method | Who | Parameters | Result |
|---|---|---|---|
| `report.status` | child | `status` | |
| `report.apps` | child | `apps` | |
| `report.usage` | child | `day`, `seconds` per package | |
| `report.notifications` | child | `notifications` | |
| `apps.get` | parent | `device_id` | `apps`, `reported_at` |
| `usage.get` | parent | `device_id`, `from_day`, `to_day` | `days` |
| `notifications.list` | parent | `after_id`, `limit` | `notifications` |

- `status` includes the device's time zone, because the schedule is in its local
  time and a parent may be somewhere else.
- Each reported app can have `roles`, the jobs it can do, and `default_for`, the
  jobs it is the phone's default for. The parent app offers the apps with a job
  as choices for that job.
- `report.usage` replaces the totals for that day.
- Each reported notification has a `client_id` chosen by the child device, so
  sending one twice stores it once. One call takes at most 100 notifications.
- The server cuts titles after 500 characters and texts after 5,000. It ignores
  notifications that are more than 7 days old.
- `notifications.list` returns the oldest first, at most 500 at a time. The app
  passes the last ID it has as `after_id`.

### Commands

| Method | Who | Parameters | Result |
|---|---|---|---|
| `command.send` | parent | `command_id`, `device_id`, `type`, `package` | |
| `command.list` | parent | `device_id` | commands with their status |
| `command.pending` | child | | pending commands |
| `command.finish` | child | `command_id`, `status`, `error` | |

The parent app chooses `command_id`, so sending a command twice creates it once.
If `command.finish` is called twice, the first result stays.

### Requests

| Method | Who | Parameters | Result |
|---|---|---|---|
| `request.create` | child | `request_id`, `kind`, `minutes`, `package`, `text`, `note` | the request |
| `request.cancel` | child | `request_id` | |
| `request.list` | parent, child | | `requests` |
| `request.answer` | parent | `request_id`, `answer`, `reply`, `rules_version`, `until`, `app_mode` | `request`, `rules_version` |

A child asks from their phone, and a parent answers. `../plan/child-features.md`
explains why.

- `kind` is `time` with `minutes` (15, 30 or 60), `app` with `package`, or
  `other` with `text`. `note`, `text` and `reply` have 1 to 200 characters.
- The child device chooses `request_id`, so sending a request twice creates it once.
- A device has at most 3 open requests. After a decline, the same request (the
  same kind, and for `app` the same package) can't be sent again for 15 minutes.
  Both fail with `rate_limited`.
- A request for time expires after an hour, the others after 24 hours. An open
  request past `expires_at` has the status `expired`. The server doesn't tell
  anyone; the apps see it in the list.
- `request.list` gives a parent the family's requests and a child device those of
  its member, from the last 7 days, oldest first. `label` is the app's name from
  the device's app list, and `answered_by_name` the parent's name, because a child
  device can't read the family.
- `request.answer` with `approved`:
  - for `time`, takes `rules_version` and `until`, and gives the device bonus time
    until then. The parent app computes `until` the same way as for "Add time",
    because the server doesn't compute the schedule. Without `until`, nothing
    changes, for a phone that is open all the time.
  - for `app`, takes `rules_version` and `app_mode` (`follow` or `allowed`), and
    sets the app's mode.

  The answer and the change to the rules are saved together. An out-of-date
  `rules_version` gives `version_conflict` and saves nothing. A change to the rules
  is also announced with `rules.changed`. The result has the new `rules_version`
  only when the rules changed.
- An answer to a request that is no longer open fails with `already_answered`. The
  error includes the request in `request`, so the parent app can show who
  answered first.

### Tasks

| Method | Who | Parameters | Result |
|---|---|---|---|
| `task.list` | parent, child | `member_id`, `from_day`, `to_day` | `tasks`, `days` |
| `task.save` | parent | `task_id`, `member_id`, `title`, `weekdays`, `day`, `due` | the task |
| `task.delete` | parent | `task_id` | |
| `task.done` | child | `task_id`, `day`, `done` | |

A task is something a child should do. Parents plan a child's tasks, and the child
checks them off on their phone. `../plan/child-features.md` explains why.

- A task belongs to a child member, so it shows on all of the child's devices.
- A task is on one `day`, or on the same `weekdays` every week (ISO numbers),
  never both. `due` is an optional local time such as `17:00` by which it should
  be done. `title` has 1 to 100 characters.
- A task also has `start` and `minutes`, which are always null: child app 1.0.17
  can read a task only with them.
- The parent app chooses `task_id`. `task.save` with the ID of an existing task
  changes it, but not its child. A child has at most 100 tasks. A one-day task
  stops counting two days after its day, when that day is over in every time
  zone.
- `task.list` gives the tasks, those with a deadline first, and the `days` from
  `from_day` to `to_day` (at most 62 days) on which a task was done. A child device
  gets its member's; a parent names the child with `member_id`.
- `task.done` marks a task as done on a day, the child device's local date, or not
  done. The day must be one of the task's days, and at most 2 days from the
  server's date. Marking it twice changes nothing.
- Deleting a task takes it off the lists. Its done days are kept until they are
  deleted as old.

### Listening

| Method | Who | Parameters | Result |
|---|---|---|---|
| `listen.start` | parent | `listen_id`, `device_id` | `ice_servers` |
| `listen.signal` | parent, child | `listen_id`, `data` | |
| `listen.check` | parent, child | `listen_id` | |
| `listen.stop` | parent, child | `listen_id`, `reason` | |

1. The parent app chooses a `listen_id` and calls `listen.start`. If the child
   device isn't connected, the call fails with `device_offline`.
2. The child device gets `listen.requested`, shows its notification, and only
   then turns on the microphone.
3. Both sides exchange WebRTC connection data with `listen.signal`. The server
   passes `data` to the other side without storing it. Once its microphone is on,
   the child device sends the offer, and the parent device answers. `data` is
   `{ "description": { "type", "sdp" } }` or `{ "candidate": { ... } }`, with the
   fields of `RTCSessionDescription` and `RTCIceCandidate`.
4. Either side ends the session with `listen.stop`. The child device uses it with
   the reason `mic_unavailable` if it can't use the microphone.

- Only the parent device that started a session and its child device can use its
  `listen_id`. The parent device must have an open WebSocket.
- A parent device listens to one child device at a time. A new session replaces
  the old one.
- Sessions exist only in the server's memory. The server ends one when either
  side has had no WebSocket for 30 seconds, when a device is removed, and when the
  server stops.
- After reconnecting, each side calls `listen.check`. If it fails with
  `not_found`, the session is over.
- The audio doesn't pass through the WebSocket, so both apps must also stop by
  themselves: on `listen.ended`, and when the audio connection or the WebSocket
  has been lost for 30 seconds.
- `ice_servers` includes TURN credentials that are valid for 24 hours. The list
  is empty if the operator hasn't turned on the relay.

### Push and releases

| Method | Who | Parameters | Result |
|---|---|---|---|
| `push.getKey` | parent | | `public_key` for `PushManager.subscribe` |
| `push.subscribe` | parent | `endpoint`, `p256dh`, `auth`, `relayed_notifications` | |
| `push.unsubscribe` | parent | | |
| `release.latest` | public | `app`, `channel` | `version_code`, `version_name`, `sha256`, `size`, `url` |
| `release.list` | public | `channel` | `apps`: the latest release of each app, as in `release.latest`, with `app` |
| `app.list` | public | `channel` | `apps`: every app gzook offers, with `app`, `name`, `description`, `for`, `install`, `kind`, `url`, and the release fields for an Android app |

- `release.latest` fails with `not_found` if the server has no release. `channel` is
  `stable`, `sha256` is in hex, and `url` is `/releases/<app>/<version_code>.apk`
  on the server.
- `app.list` is the catalog of gzook apps. `for` says who uses an app: `child`,
  `parent` or `both`. An app that a child uses has `install`: `mandatory` or
  `optional`. `kind` is `android`, with the fields of `release.latest`, or `web`,
  with the app's address in `url`. An Android app is listed only once it has a release.
- The child's phone installs every mandatory Android app for a child and keeps it
  up to date. The child adds or removes the optional Android apps on the phone. A
  web app is a PWA, which gzook can't install: the phone shows it with an Open
  button that opens its address in Chrome. The gzook.am page `#/apps` lists the apps for the child and for parents.
- Child apps that don't know `app.list` yet install every app in `release.list`.
- The operator offers an APK with `gzook-server release add`, which reads the version
  from Gradle's `output-metadata.json`. The server doesn't check the APK's signature
  yet.

### Setting up a child's phone

The parent app shows Android's setup QR code. It names the APK's `url` and `sha256`
from `release.latest`, and passes the setup code (`<server URL>/#/join/<token>`) to
the child app under the key `join` of the admin extras. If the server rejects the
setup code, the child app stays Device Owner and waits for another code.

A phone that was removed from its family keeps gzook as Device Owner. gzook scans
the same QR code (or a plain setup link) with the camera and joins again, without a
reset.

## 3. WebSocket

A device opens `GET /ws` and sends its token as the first message:

```json
{ "token": "..." }
```

The server answers with `{ "event": "ready" }`. The device then loads the current
state, so it misses nothing that changed before. If the token isn't valid, or the
device is removed or logged out later, the server closes the WebSocket with code
4401.

After that, the server sends events. Apart from the
`listen.*` events, an event only says that something changed; the device loads the
data with a call. After reconnecting, a device loads the current
state, so a lost event does no harm.

| Event | Sent to | Fields |
|---|---|---|
| `rules.changed` | that child device, parents | `device_id`, `rules_version`, `parts`, `by_member_id` |
| `family.changed` | all devices | `change`, `by_member_id`, `member_id`, `device_id` |
| `status.changed` | parents | `device_id` |
| `apps.changed` | parents | `device_id` |
| `notifications.added` | parents | `device_id` |
| `command.added` | that child device | |
| `command.finished` | parents | `command_id`, `device_id`, `status` |
| `request.added` | parents | `request_id`, `device_id` |
| `request.changed` | parents, the device that asked | `request_id`, `device_id`, `status`, `by_member_id` |
| `tasks.changed` | parents, the child's devices | `member_id`, `by_member_id` |
| `listen.requested` | that child device | `listen_id`, `by_member_id`, `by_name`, `ice_servers` |
| `listen.signal` | the other side | `listen_id`, `data` |
| `listen.started` | other parents | `device_id`, `by_member_id` |
| `listen.ended` | both sides, other parents | `listen_id`, `device_id`, `reason` |

```json
{ "event": "rules.changed", "device_id": "d2", "rules_version": 8, "parts": ["schedule"], "by_member_id": "m1" }
```

`status` in `request.changed` is `approved`, `declined` or `cancelled`.

`reason` in `listen.ended` is `stopped`, `mic_unavailable`, `connection_lost`,
`replaced`, `device_removed` or `server_stopping`.

`change` is one of `device_added`, `device_renamed`, `device_removed`,
`member_added`, `member_updated`, `member_removed`, `recovery_used`,
`family_renamed`, `family_deleted` and `family_exported`. `member_id` and
`device_id` are present when the change is about a member or a device.

Removing a device closes its WebSocket and ends its sessions.

## 4. Push to parents

When a parent device has no open WebSocket, the server sends these events as Web
Push. Phones can freeze a page in the background without closing its WebSocket, so
the parent app must close it when the app is hidden, except while listening.

| Event | Push |
|---|---|
| `rules.changed`, `family.changed`, `listen.started`, `request.added` | yes |
| `command.finished` | only if the command failed |
| `notifications.added` | only if `relayed_notifications` is on (default: off) |
| `status.changed`, `apps.changed`, `listen.ended`, `request.changed`, `tasks.changed` | no |

- `relayed_notifications` is set per parent device. Calling `push.subscribe`
  again replaces the device's subscription and setting.
- The device that made a change gets no push about it. A parent's other devices
  aren't told when that parent starts listening.
- One `report.notifications` call causes one push. It shows the last notification
  and how many were added.
- Logging out removes the subscription.
- A push contains the event and the names needed to show it, such as the member
  and the device. Web Push encrypts it for the receiving browser, so the push
  service can't read it.

## 5. Open points

- **Key type:** P-256 keys need a test with Android 9's key store.
- **S14:** the keepalive interval, after the battery test.
- **C13:** whether Gzook Child can turn on the microphone from the background.
