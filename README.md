# Read2Translate

Read2Translate is an Android reading assistant. Stage 6 POC-02 adds offline text recognition to the reading workflow. It shows the English words in the selection and highlights them in their sentence.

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
4. Drag a rectangle around one word or a phrase in one sentence. Lift your finger to see the recognized text and the highlighted sentence. If the selection is empty or ambiguous, select **Select again** to try on the same captured page. Press Android Back to cancel.
5. Tap **Close** or tap outside the popup. Use a new touch to interact with the reader.
6. Select **Stop assistant** in Read2Translate or in its notification. On Android 13 and later, **Allow stop notification** makes the notification available if you grant permission.

## Modules

- `:app` contains the Compose settings screen, the foreground service, the capture code, the bundled OCR engine, and the Android View overlays.
- `:core` contains the rectangle and popup position rules, word selection and sentence extraction, and JVM tests.

## Screen capture and data

The assistant uses one MediaProjection session and one virtual display for each start. The service uses a new output surface for each capture. It disconnects the surface after capture or cancellation. The selection window shows the captured frame. The app releases its reference to the frame when the window closes.

The app starts recognition when the captured frame is ready. It uses the bundled ML Kit Latin model on the device. It includes a word when the rectangle covers at least half of its OCR box. It accepts consecutive words in one sentence from one OCR block. The popup uses the exact character range of the selected occurrence.

The app keeps the frame and recognized text in memory for the active operation. It saves the button position. POC-02 does not request the Android Internet permission or keep a reading history. Translation and Anki integration are outside this milestone.

ML Kit runs recognition on the device. Its SDK can collect performance and usage metrics. See [ML Kit privacy terms](https://developers.google.com/ml-kit/terms).

See [BOOX Tab Ultra C validation](docs/boox-validation.md) for the device test procedure and known limits.

Android references [Media projection](https://developer.android.com/media/grow/media-projection), [Android 14 projection requirements](https://developer.android.com/about/versions/14/behavior-changes-14), [Android Gradle Plugin 8.13 compatibility](https://developer.android.com/build/releases/agp-8-13-0-release-notes), and [ML Kit bundled text recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android).
