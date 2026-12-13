# gzook for Android

| Module | What |
|---|---|
| `child` | gzook on the child's phone. It is Device Owner, follows the rules, and shows the phone's mode, gzook's messages, preferences, the gzook apps and About. |
| `launcher` | gzook launcher, the child's home screen: the clock and the mode above a torn edge, up to 8 home apps below it, and all apps with the pinned ones first. Touching and holding an app adds it to the home screen, pins it or uninstalls it. The child chooses the theme, font, text size and whether icons show. The bundled fonts are listed in [`launcher/FONTS.md`](launcher/FONTS.md). |
| `design` | The look both apps share: plain colors that follow the system's dark mode. |

The child app reads the server's catalog (`app.list`) and installs every mandatory
Android app for a child, itself included, but only an app signed with its own key.
Its gzook apps screen lists the optional Android apps, which the child adds or
removes, and the web apps, marked PWA, with an Open button that opens them in Chrome,
where the child can install them. The launcher lists an installed web app with the
apps: a WebAPK is an app, and a shortcut Chrome pins instead is accepted and shown
with them. It checks every hour, and the gzook apps
screen has a "Check for updates" button. After an install, a notification and the
Messages screen tell the child what was updated. It makes the launcher the home
screen, so that it can't be changed in Settings, and blocks uninstalling it. The
launcher reads the mode from the child app's `StateProvider`, which only apps signed
with gzook's key may read.

A parent can listen to the phone's microphone over WebRTC. The child sees "Alex is
listening" for as long as it lasts, and a message afterwards. The end-to-end test
plays the parent in headless Chrome and checks that sound arrives through the
server's relay. The build steps are in `../plan/child-steps.md`.

It needs JDK 17 and the Android SDK; `local.properties` names the SDK's directory
(`sdk.dir=...`).

```sh
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
./gradlew :child:testDebugUnitTest :launcher:testDebugUnitTest
node --test test/e2e.mjs
```

The second test needs Go, Node and an emulator or a test phone without accounts.
It makes gzook the Device Owner of that phone and restarts it. `ADB_SERIAL` chooses
the phone.

## Try it

```sh
adb install -t child/build/outputs/apk/debug/child-debug.apk
adb shell dpm set-device-owner org.gzook.child/.AdminReceiver
adb shell "am broadcast -n org.gzook.child/.JoinReceiver -e link '<link from the parent app>'"
adb install -t launcher/build/outputs/apk/debug/launcher-debug.apk
```

On a real setup, the child app installs the launcher from the server by itself.

In the parent app, add a child and choose to connect their phone. "Copy the link
instead" gives the link if the server offers no release of the child app. Only debug
builds accept it over adb.

## Release

`../live deploy childapp` builds, signs and publishes the child app. After that, the
parent app shows the QR code that sets up a new phone. `../live deploy launcherapp`
publishes the launcher, and phones install it the next time they connect.

Every release of both apps must be signed with the same key. Without it, phones can't
be updated and have to be reset, and the child app refuses to install the launcher. Create it once and keep a backup away from the server:

```sh
keytool -genkeypair -keystore ../gzook-release.jks -alias gzook -keyalg RSA -keysize 4096 -validity 10000
```

Git ignores the file, but `git clean -x` deletes it. `GZOOK_KEYSTORE` names another
file.

`./live deploy` reads the key's password from `~/.config/gzook/keystore-password`
(`GZOOK_KEYSTORE_PASSWORD_FILE`) if it exists, so a deploy doesn't ask for it.
Only you should be able to read that file:

```sh
mkdir -p ~/.config/gzook && bash -c 'umask 077 && read -rsp "Password: " p && printf %s "$p" > ~/.config/gzook/keystore-password'; echo
```

## Fonts

The launcher bundles DM Sans, Manrope and Space Grotesk from
[Google Fonts](https://fonts.google.com), under the SIL Open Font License 1.1
(`launcher/src/main/res/font`).

## License

[GPL-3.0-or-later](LICENSE)
