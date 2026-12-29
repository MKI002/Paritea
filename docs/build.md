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

## Where things are

| Path | What |
| --- | --- |
| `app/src/main/java/…/data` | Unraid API, connecting, the encrypted store, the demo server |
| `app/src/main/java/…/AppState.kt` | What is polled when, and every action |
| `app/src/main/java/…/ui` | Screens, menus, theme, animations |
| `mock/` | The pretend server |
