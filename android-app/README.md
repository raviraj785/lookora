# Android app

Native Kotlin and Jetpack Compose application for customers and salon owners.

## Build

Install JDK 17 or later and Android SDK Platform 37 with Build Tools 36.0.0. Set `ANDROID_HOME` to the SDK path, or open this directory in Android Studio and let Studio create `local.properties`.

```sh
sh ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

On Windows use `gradlew.bat`. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

## Connect to the backend

Start the Lookora backend on port 8080. The default debug URL is `http://10.0.2.2:8080/` for the Android emulator. To test over USB, run `adb reverse tcp:8080 tcp:8080` and build with `-PlookoraDebugApiUrl=http://127.0.0.1:8080/`.

An authorized Wireless debugging connection can use the same build and reverse port. After pairing, connect to the debugging address shown on the main Wireless debugging screen. Confirm that `adb devices` lists the phone as `device` before running reverse. The reverse mapping may need to be restored after reconnecting.

Release builds require an HTTPS endpoint ending in a slash via `-PlookoraApiUrl=https://your-api.example/` and your Android signing configuration.

The Android client stores encrypted sessions in Preferences DataStore using an Android Keystore key. The customer client requests approximate location only when the user selects **Near me**.
