# Read2Translate

Read2Translate is an Android reading assistant. It recognizes English text in a selected area and translates the sentence into Russian. The popup highlights the selection in English and its matching words in Russian when it can identify them. Both NLLB models and MyMemory show the Russian sentence first and add the highlight when the optional word lookup completes. OPUS-MT uses alignment from the same translation pass to highlight matching Russian words. If the alignment does not identify a clear match, the popup shows the Russian sentence without a highlight.

- Application ID and namespace `com.smith.read2translate`
- 64-bit ARM devices with Android 11 (API 30) or later
- Compile and target SDK 36
- Kotlin 2.3.21, Android Gradle Plugin 8.13.2, Gradle 8.13, and JDK 17
- Apache License 2.0. See [LICENSE](LICENSE).

## Build and test

1. Install Git, JDK 17, Android SDK Platform 36, Android SDK Build Tools 35.0.0, NDK 27.3.13750724, and CMake 3.31.6.
2. Set `ANDROID_HOME` to the SDK location, or open the project in Android Studio to set the SDK location.
3. Run the tests, build the debug APK, and run Android lint.

   ```sh
   ./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
   ```

The first native build downloads pinned source revisions of CTranslate2 and SentencePiece. The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. On Windows, use `gradlew.bat`.

## Choose translation providers

In settings, choose an **Online translator** and an **Offline translator**. With internet access, Read2Translate tries the selected online service first. With no internet access or if the online service fails, it uses the installed offline model. The popup shows **Translating offline…** when it starts the offline translation. Select **None** under **Online translator** to use offline translation every time.

## Set up offline translation

### OPUS-MT (fast)

1. Select **OPUS-MT (fast)** under **Offline translator**.
2. Select **Download model**. The download uses about 70 MB. Keep at least 170 MB free while the app checks and unpacks the files.
3. Wait for **Model ready for offline translation**. You can now translate English into Russian on the device. Select **Remove model** to free space.

Android can continue the download while you use other apps. Return to settings to check the progress or cancel the download. Read2Translate verifies the pinned archive and model files with SHA-256 before installation. It deletes the ZIP after installation. Models installed by version 0.6.0 stay available after an update. [Pinned CTranslate2 INT8 download](https://huggingface.co/ordois/opus-mt-en-ru-ctranslate2-int8/tree/9ae164a637a7e380d3e09768899c886af9925afe) · [Helsinki-NLP source model](https://huggingface.co/Helsinki-NLP/opus-mt-en-ru)

### NLLB-200

1. Under **Offline translator**, select **NLLB-200 distilled 600M** or **NLLB-200 1.3B**.
2. Select **Download model**. The 600M download uses about 630 MB. The 1.3B download uses about 1.4 GB.
3. Wait for **Model ready for offline translation**. Return to this screen to check the progress or cancel the download.
4. Start the assistant and select text in your reader. The first translation after a model switch includes model load time.

Each model uses CTranslate2 INT8 weights. The app verifies the downloaded files and stores each model separately. You can keep all three offline models installed and switch between them in settings. To compare them, set **Online translator** to **None** and select the same text with each model. Check the first and later translations separately. [600M model](https://huggingface.co/facebook/nllb-200-distilled-600M) · [600M INT8 conversion](https://huggingface.co/JustFrederik/nllb-200-distilled-600M-ct2-int8/tree/302d78f00e6fdb50a1064059df7c392b735e9d05) · [1.3B model](https://huggingface.co/facebook/nllb-200-1.3B) · [1.3B INT8 conversion](https://huggingface.co/JustFrederik/nllb-200-1.3B-ct2-int8) · [NLLB model license](https://creativecommons.org/licenses/by-nc/4.0/)

## Set up DeepL

1. Open Read2Translate. Select **DeepL**, then select **Add API key**.
2. Select **API Free** or **API Pro** to match your DeepL API account.
3. Enter the key from your DeepL account and select **Save key**. See [DeepL API authentication](https://developers.deepl.com/docs/getting-started/auth).

Use **Replace API key** to change the key or plan. Select **None** under **Online translator** to use the downloaded offline model every time.

## Set up MyMemory or Azure Translator

- Select **MyMemory** to translate without an account or API key. The anonymous allowance is 5,000 characters per day. Each request accepts up to 500 UTF-8 bytes. To check a match in the Russian sentence, the app can look up the selected word or phrase and compare a version of the sentence with that text removed. [MyMemory API limits](https://mymemory.translated.net/doc/usagelimits.php)
- Create an Azure Translator resource on the **F0** tier for up to 2 million characters per month. In Read2Translate, select **Azure Translator** and **Add API key**. Enter the key from the resource. Leave the region blank for a global Translator resource. For a regional resource, enter its region code, such as `westeurope`. [Azure setup](https://learn.microsoft.com/en-us/azure/ai-services/translator/text-translation/quickstart/rest-api) · [Azure pricing](https://azure.microsoft.com/en-us/pricing/details/translator/)

When you select either service, the app sends the English sentence to that service over HTTPS. The popup shows the Russian sentence and highlights the selected word or phrase in the English sentence.

## Choose the appearance

In **Settings → Appearance**, choose **S**, **M**, or **L** for the floating **T** button. S is the original size. M uses 1.5 times the diameter of S and L uses twice the diameter of S. The button keeps its saved relative position when you change sizes.

Choose **Light**, **Dark**, or **System** for the settings screen, floating button, and translation popup. **System** is the default and follows Android's dark theme.

## Start the assistant

1. Open Read2Translate. Select **Open overlay settings** and allow Read2Translate to display over other apps. Return to Read2Translate.
2. Select **Start assistant**. Approve screen sharing. If Android gives you a choice, select the entire screen.
3. Open a reader app. Drag the white **T** button to move it. Tap **T** to capture the current page.
4. Drag a rectangle around one word or a phrase in one sentence. Lift your finger to translate it. If the selection is empty or ambiguous, select **Select again** to try on the same captured page. If a translation request fails, the popup keeps the English text. Select **Retry translation** when the popup offers it. Press Android Back to cancel.
5. Tap **Close** or tap outside the popup. Use a new touch to interact with the reader.
6. Select **Stop assistant** in Read2Translate or in its notification. On Android 13 and later, **Allow stop notification** makes the notification available if you grant permission.

## Save cards to Anki

1. Install and open AnkiDroid. Create a regular deck or use an existing deck.
2. In Read2Translate settings, find **Anki**. Select **Allow AnkiDroid access**, then **Choose Anki deck**.
3. Translate a selection in your reader and tap **Add to Anki**. After AnkiDroid saves the card, the button shows **Added to Anki** and the popup closes after three seconds. Tap **Closing 3s** or the current countdown value to keep the popup open.

The card front contains the English sentence with the selected text in bold. The back shows the Russian sentence and uses bold for any match shown in the popup. The first save creates a **Read2Translate Sentence** note type. AnkiDroid stores the card locally and can sync it to AnkiWeb. [AnkiDroid API](https://github.com/ankidroid/Anki-Android/wiki/AnkiDroid-API) · [AnkiDroid sync guide](https://docs.ankidroid.org/manual.html#via-cloud-sync)

If an existing Read2Translate card shows literal \n\n markers, open Read2Translate settings once with AnkiDroid access enabled. Then reopen the card in AnkiDroid to use the repaired template.

## Modules

- `:app` contains the Compose settings screen, the foreground service, the capture code, the bundled OCR engine, the local translation engine, the online translation adapters, and the Android View overlays.
- `:core` contains the rectangle and popup position rules, word selection, sentence extraction, the translation provider interface, and JVM tests.

## Screen capture and data

The assistant uses one MediaProjection session and one virtual display for each start. The service uses a new output surface for each capture. It disconnects the surface after capture or cancellation. The selection window shows the captured frame. The app releases its reference to the frame when the window closes.

The app starts recognition when the captured frame is ready. It uses the bundled ML Kit Latin model on the device. It includes a word when the rectangle covers at least half of its OCR box. It accepts consecutive words in one sentence from one OCR block. The popup uses the exact character range of the selected occurrence.

The app keeps frames, recognized text, and translations in memory for the active operation. It saves the button position, online and offline provider settings, the installed models, the selected Anki deck, and API configuration. Android Keystore protects the encryption key used to store the DeepL API key.

All offline models process the recognized text and translation on the device.

When it tries **DeepL** with a saved API key, the app sends the selected English text and its sentence to DeepL over HTTPS. The sentence also supplies context for the target translation. Screenshots stay on the device. DeepL handles the request under its own [privacy policy](https://www.deepl.com/en/privacy).

ML Kit runs recognition on the device. Its SDK can collect performance and usage metrics. See [ML Kit privacy terms](https://developers.google.com/ml-kit/terms).

See [BOOX Tab Ultra C validation](docs/boox-validation.md) for the device test procedure and known limits.

Android references [Media projection](https://developer.android.com/media/grow/media-projection), [Android 14 projection requirements](https://developer.android.com/about/versions/14/behavior-changes-14), [Android Gradle Plugin 8.13 compatibility](https://developer.android.com/build/releases/agp-8-13-0-release-notes), and [ML Kit bundled text recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android).
