# Child app: build steps

1. **Core (done):** joining with a setup code, login, rules with and without a
   connection, app list, status, notifications about changed rules.
2. **Setup (done, except on a real phone):** setup by QR code, the APK download,
   and giving the phone back when it is removed or can't join.
3. **First release (done):** `./live deploy childapp`.
4. **Screens and launcher (done, except on a real phone):** the child app is the
   home screen, and makes itself the home screen for good. Touching and holding the
   home screen opens the gzook hub: Ask, Appearance, the home apps, the phone's
   settings, the family, the gzook apps and About. The launcher was a
   separate APK before; the child app uninstalls it. To check on a real phone: that
   Settings can't switch the home app (on Xiaomi too).
5. **Reports and commands:** app usage, relayed notifications, uninstalling apps.
6. **Listening (done, except on a real phone):** WebRTC (`stream-webrtc-android`)
   in a microphone foreground service, with the notification "Alex is listening"
   for as long as it lasts and a notification afterwards. gzook grants itself the
   microphone as Device Owner. To check on the Xiaomi (Android 14): that the
   service may start while gzook isn't on screen (C13).
7. **Updates (done, except on a real phone):** the child app checks `app.list`
   every hour and on "Check for updates", and installs new versions of the
   mandatory gzook apps and the optional ones the child added silently as Device
   Owner, itself last. It removes an optional app the child took off. The child gets a
   notification.
8. **Requests (in progress):** the child asks for bonus time, an app or anything
   else from gzook's Ask page, which the home screen opens with the raised hand. The
   child gets a notification with each answer, and sees it on the Ask page.
9. **Tasks (done, except on a real phone):** the to-do list in the hub and from
   the snail on the home screen, check-offs that also work offline, and one
   reminder 30 minutes before a task's deadline.
10. **Battery test (postponed):** S14 in `requirements.md`, on a Xiaomi and one other
   phone. It decides the keepalive interval, which is 5 minutes until then.

## Open points

- **Apps that always work.** The default apps, the current phone app, the
  emergency apps, Settings, the home screen and the keyboards ignore the rules.
  The parent app marks the default apps a parent chose, but still offers modes
  for the others. The app list could mark them. gzook's own
  apps aren't reported at all.
- **Usage access and notification access.** To check: whether a Device Owner can
  turn these on by itself. Otherwise, setup needs a screen that asks for them.
