# Child app: build steps

1. **Core (done):** joining with a setup code, login, rules with and without a
   connection, app list, status, notifications about changed rules.
2. **Setup (done, except on a real phone):** setup by QR code, the APK download,
   and giving the phone back when it is removed or can't join.
3. **First release:** `./live deploy childapp` is ready. It needs the signing key.
4. **Reports and commands:** app usage, relayed notifications, uninstalling apps.
5. **Listening:** WebRTC, with the notification that shows who is listening.
6. **Updates:** installing new releases while the phone is idle and charging.
7. **Launcher:** a separate, optional APK.
8. **Battery test (postponed):** S14 in `requirements.md`, on a Xiaomi and one other
   phone. It decides the keepalive interval, which is 5 minutes until then.

## Open points

- **Apps that always work.** The phone app, Settings, the home screen and the
  keyboards ignore the rules, but the parent app still offers modes for them. The
  app list could mark them.
- **Usage access and notification access.** To check: whether a Device Owner can
  turn these on by itself. Otherwise, setup needs a screen that asks for them.
