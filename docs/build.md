# Build it yourself

You need JDK 17 or newer and the Android SDK (Android Studio brings both).

```bash
git clone https://github.com/MKI002/Paritea.git && cd Paritea
./gradlew assembleDebug
```

The APK is then in `app/build/outputs/apk/debug/`. It is signed with your own debug key, so remove the
released app before installing it.

## Tests

The tests talk to a pretend server that checks every question the app asks against Unraid's real API
description, including its limits. It downloads that description on the first start.

```bash
cd mock && npm install
node server.mjs 4100 &      # 4100 is the current API, 4101 an older one
cd .. && ./gradlew testDebugUnitTest
```

## Releases

1. Raise `appVersion` in `app/build.gradle.kts` and add a section for it to `CHANGELOG.md`.
2. Merge that to `main`. GitHub builds, tests, signs and publishes the APK.

The signing key lives in two repository secrets and never in the code: `ANDROID_KEYSTORE` (the key file,
base64-encoded) and `ANDROID_KEYSTORE_PASSWORD`. Pull requests never get to see them. A key other than the
one behind 0.1.0 is refused, because phones would refuse the update too.

To check the secrets, open **Actions → build → Run workflow**. If the version is already released, the
run only signs a test copy and publishes nothing.

## Where things are

| Path | What |
| --- | --- |
| `app/src/main/java/…/data` | Unraid API, connecting, the encrypted store, the demo server |
| `app/src/main/java/…/AppState.kt` | What is polled when, and every action |
| `app/src/main/java/…/ui` | Screens, menus, theme, animations |
| `mock/` | The pretend server |
