# gzook for Android

| Module | What |
|---|---|
| `child` | gzook on the child's phone. It is Device Owner, follows the rules and is the child's home screen: the clock and the mode above a torn edge, up to 8 home apps below it, and all apps with the pinned ones first. Touching and holding an app adds it to the home screen, pins it or uninstalls it. A raised hand next to the mode opens Ask, with a dot while a request waits. Touching and holding the home screen opens the gzook hub: Ask, Appearance (colors, text size, font, clock and icons), the home apps, the phone's settings, the family, the gzook apps and About. The bundled fonts are listed in [`child/FONTS.md`](child/FONTS.md). |
| `design` | The look of gzook's screens: plain colors that follow the system's dark mode. |

The child app reads the server's catalog (`app.list`) and installs every mandatory
Android app for a child, itself included, but only an app signed with its own key.
Its gzook apps screen lists the optional Android apps, which the child adds or
removes, and the web apps, marked PWA, with an Open button that opens them in Chrome,
where the child can install them. The home screen lists an installed web app with the
apps: a WebAPK is an app, and a shortcut Chrome pins instead is accepted and shown
with them. It checks every hour, and the gzook apps
screen has a "Check for updates" button. After an install, a notification tells the
child what was updated. Its home screen is the phone's home
screen for good: Settings can't change it.

The launcher used to be a separate app, `org.gzook.launcher`. The child app uninstalls
it, and the home screen's settings start over.

A parent can listen to the phone's microphone over WebRTC. The child sees "Alex is
listening" for as long as it lasts, and a notification afterwards. The end-to-end test
plays the parent in headless Chrome and checks that sound arrives through the
server's relay. The build steps are in `../plan/child-steps.md`.

It needs JDK 17 and the Android SDK; `local.properties` names the SDK's directory
(`sdk.dir=...`).

```sh
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
./gradlew :child:testDebugUnitTest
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
```

In the parent app, add a child and choose to connect their phone. "Copy the link
instead" gives the link if the server offers no release of the child app. Only debug
builds accept it over adb.

## Release

`../live deploy childapp` builds, signs and publishes the child app. After that, the
parent app shows the QR code that sets up a new phone.

`../live deploy ohanyanapp` builds the student's Ohanyan Android app from the school
repository (`GZOOK_SCHOOL`, by default `../../school`), signs it with the same key and
publishes it. Children can add it under More apps, as "Ohanyan - Student (APK)". It
isn't a gzook app, so the parents' rules allow or block it like any other app. Its
version comes from that repository; raise it there first. The first time, run
`../live setup` again so that the server accepts its releases.

Every release must be signed with the same key. Without it, phones can't be updated
and have to be reset. Create it once and keep a backup away from the server:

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

The home screen bundles DM Sans, Manrope and Space Grotesk from
[Google Fonts](https://fonts.google.com), under the SIL Open Font License 1.1
(`child/src/main/res/font`).

## License

[GPL-3.0-or-later](LICENSE)
