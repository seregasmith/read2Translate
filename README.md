# Read2Translate

Read2Translate is an Android reading assistant. Stage 6 POC-01 tests screen capture and interaction above a reader app. It shows a fixed English-to-Russian sample after a rectangle selection.

- Application ID and namespace `com.smith.read2translate`
- Android 11 (API 30) or later
- Compile and target SDK 36
- Kotlin 2.3.21, Android Gradle Plugin 8.13.2, Gradle 8.13, and JDK 17
- Apache License 2.0. See [LICENSE](LICENSE).

## Build and test

1. Install JDK 17, Android SDK Platform 36, and Android SDK Build Tools 35.0.0.
2. Set `ANDROID_HOME` to the SDK location, or open the project in Android Studio to set the SDK location.
3. Run the tests, build the debug APK, and run Android lint.

   ```sh
   ./gradlew :core:test :app:assembleDebug :app:lintDebug
   ```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. On Windows, use `gradlew.bat`.

## Start the assistant

1. Open Read2Translate. Select **Open overlay settings** and allow Read2Translate to display over other apps. Return to Read2Translate.
2. Select **Start assistant**. Approve screen sharing. If Android gives you a choice, select the entire screen.
3. Open a reader app. Drag the white **T** button to move it. Tap **T** to capture the current page.
4. Drag a rectangle. Lift your finger to show the sample. Press Android Back to cancel the selection.
5. Tap **Close** or tap outside the popup. Use a new touch to interact with the reader.
6. Select **Stop assistant** in Read2Translate or in its notification. On Android 13 and later, **Allow stop notification** makes the notification available if you grant permission.

## Modules

- `:app` contains the Compose settings screen, the foreground service, the capture code, and the Android View overlays.
- `:core` contains the rectangle and popup position rules, the sample result, and JVM tests.

## Screen capture and data

The assistant uses one MediaProjection session and one virtual display for each start. The service uses a new output surface for each capture. It disconnects the surface after capture or cancellation. The selection window shows the captured frame. The app releases its reference to the frame when the window closes.

The app saves the button position. The app keeps captured images in memory while it uses them. There is no OCR, translation provider, network access, database, translation history, or Anki integration in POC-01. The on-screen sample stays the same for each valid selection.

See [BOOX Tab Ultra C validation](docs/boox-validation.md) for the device test procedure and known limits.

Android references [Media projection](https://developer.android.com/media/grow/media-projection), [Android 14 projection requirements](https://developer.android.com/about/versions/14/behavior-changes-14), and [Android Gradle Plugin 8.13 compatibility](https://developer.android.com/build/releases/agp-8-13-0-release-notes).
