# gzook for Android

`child` is the app on the child's phone. It is Device Owner and has no screens of
its own. The build steps are in `../plan/child-steps.md`.

It needs JDK 17 and the Android SDK; `local.properties` names the SDK's directory
(`sdk.dir=...`).

```sh
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk
./gradlew :child:testDebugUnitTest
./gradlew :child:assembleDebug && node --test test/e2e.mjs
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

## License

[GPL-3.0-or-later](LICENSE)
