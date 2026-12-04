# BOOX Tab Ultra C manual validation

Use this procedure on an ONYX BOOX Tab Ultra C. Record the firmware version, Android version, reader and reader version, display orientation, refresh mode, and result for each check.

## Prepare the tablet

1. Build the debug APK or use the supplied debug APK.
2. Install the APK on the tablet. For USB installation, enable USB debugging, approve the computer on the tablet, and run:

   ```sh
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

3. Open a local English book with distinct page numbers. Use a page with text under the initial position of **T** and a sentence with a repeated word.
4. Turn off **Auto Freeze** for Read2Translate in BOOX **Settings → Apps & Notifications → Freeze Settings**. This setting lets screen sharing continue when NeoReader comes forward. See [BOOX app settings](https://help.boox.com/fa5fa/af413/79fd5).
5. Use NeoReader and one other reader app. Repeat the main capture and dismissal checks in portrait and landscape. Use at least two available BOOX refresh modes.

## Check the reading workflow

| Check | Action | Expected result |
|---|---|---|
| Overlay permission | Start with overlay permission off. Open the overlay settings and grant permission. Return to Read2Translate. | **Start assistant** becomes available. |
| Capture consent | Select **Start assistant**. Cancel the Android screen sharing prompt. Start again and grant consent. | Cancellation leaves the assistant off. Approval shows one white circular **T** button. |
| Drag and restore | Drag **T** across text to a new position. Stop and start the assistant. | The drag does not start capture. The button returns at its saved position. |
| Button sizes | Start the assistant. Drag **T** to a screen edge. In Read2Translate settings, switch among **S**, **M**, and **L**. Rotate the device with L selected. | S matches the original size. M uses 1.5 times the diameter of S and L uses twice the diameter of S. The button stays within the usable screen at its saved relative position. |
| Theme overrides | Choose **Dark**, then **Light** in Read2Translate settings. Open the reader and translate a selection in each theme. | Settings, **T**, and the translation popup use the selected theme. English and Russian highlights use the same style. |
| System theme | Choose **System**. Toggle Android's dark theme while the assistant is active. Repeat with **Light** or **Dark** selected. | With **System**, the app and overlays follow Android. A fixed theme keeps its selected colors. The assistant session continues. |
| Clean frame | Put **T** over text or a page number. Tap **T** once. Look at that area during selection. | The captured page shows the text below the old button position. The button is absent. The page has no selection instructions. |
| Rectangle | Drag from upper left to lower right. Repeat in the opposite direction. Try a tap and a drag less than 8 dp wide or high. | A border follows the drag. Lifting a finger after a valid drag starts the result flow. A tap or a short drag leaves the selection window open. |
| NLLB download | Select **NLLB-200 distilled 600M** and **Download model**. Leave settings, then return. Repeat for **NLLB-200 1.3B**. | Each download continues or waits for the connection. Settings shows the progress and then **Model ready for offline translation**. |
| Cancel and restart download | Cancel a partial download, then start a new one. Restart Read2Translate while the download is in progress. | Cancel clears the partial files. After restart the app shows the active download or the result. |
| OPUS-MT download | Select **OPUS-MT (fast)** and **Download model**. Leave settings, then return after the download. | Read2Translate shows progress and checks the downloaded files. The app shows **Model ready for offline translation** when the files pass the check. |
| Cancel and restart OPUS-MT download | Start a new download. Cancel while the download is in progress. Start it again and restart Read2Translate. | Cancel clears the partial ZIP. After restart the app shows the active download or the result. |
| Update with an imported OPUS-MT model | Update from version 0.6.0 with its OPUS-MT model installed. Open settings and translate in airplane mode. | OPUS-MT shows **Model ready for offline translation** and translates with the installed model. |
| OPUS-MT alignment | Select **OPUS-MT (fast)** and set **Online translator** to **None**. In airplane mode, translate **railway bridge** in *They walked under the railway bridge.* Then select **it** in *Do you like it?* | The first result highlights the Russian phrase when the model finds a clear match. The second result shows the Russian sentence without a highlight if it omits **it**. Record first and repeat latency. |
| Offline model switch | With all three models ready, select each model in turn. Restart Read2Translate. | The selected model persists. Each model stays ready when you switch back to it. |
| Compare models | Set **Online translator** to **None**. In NeoReader, translate the same sentence twice with each model. Record the time from selection to the Russian sentence and the time until a highlight appears. | The selected model produces a Russian result. The first run after each switch includes model load time. |
| Remove one NLLB model | With both NLLB models ready, remove **NLLB-200 distilled 600M**. Switch to **NLLB-200 1.3B** and translate a sentence. | The 600M model shows **Download model**. The 1.3B model stays ready and translates offline. |
| Online preferred | Select **MyMemory** under **Online translator** and **NLLB-200 1.3B** under **Offline translator**. With internet access, select a short sentence in NeoReader. | The online translation appears. The popup skips **Translating offline…**. |
| Automatic fallback | Keep the same settings. Turn on airplane mode and translate another sentence. Then restore the internet connection, select **Azure Translator** without an API key, and translate again. | Both selections show **Translating offline…** followed by the Russian sentence. |
| Offline translation | With the model ready, turn on airplane mode. Open NeoReader and select an English word. Repeat with a short phrase. | The popup shows the English sentence with the selection highlighted and its Russian translation. Record the time for the first and later sentences. |
| Cancel translation | Close the popup while **Translating…** is visible. Open another page and select text again. | The old result stays closed. The new result uses the new page. |
| Remove model | Stop the assistant. Select **Remove model**, then start the assistant and select text. | **Download model** is available. The popup shows the English text and asks you to download the model. |
| DeepL retry | Optional. Select **DeepL** with a saved key and set **Offline translator** to **None**. Interrupt the connection during an online translation. Restore the connection and tap **Retry translation**. | The popup retains the English text during the error and translates the same selection after retry. |
| English highlight | Select the second occurrence of a repeated word in one sentence. | The English popup highlights the second occurrence. |
| Sentence before highlight | Use either NLLB model and select a word with a Russian match. Check when the sentence appears. Repeat and close the popup before the highlight appears. | The sentence appears first. The highlight is added to the same popup when it is ready. A closed popup stays closed. |
| Russian highlight | Select a word with an identifiable Russian match in another grammatical form, such as **bridge** with **мосту**. Then select a word that the translation omits. | The first result highlights the matching Russian text. The second result shows the Russian sentence with no highlight. |
| Try again | Select a blank area. Then select words that cross two sentences. Use **Select again** after each message and select a valid word. | The popup asks for a new selection. The same captured page is available for the next drag. |
| Cancel recognition | Capture a dense page. Select a word and press Android Back immediately. Open another page and capture again. | The old result does not appear. The next selection uses the new page. |
| Outside dismissal | Open the popup. Tap outside it on the reader's page-turn area. Check the page number. Tap that area again. | The first tap closes the popup and returns **T**. The first tap leaves the page number the same. The next tap turns the page. |
| Close button | Open the popup again. Tap **Close**. Try a reader swipe after the popup closes. | **T** returns. The page stays in place during dismissal. The next swipe works in the reader. |
| Back and repeat | Press Android Back while selecting. Repeat capture, selection, and dismissal five times. | Back cancels the operation. Each new tap on **T** starts a new capture with the same screen sharing consent. |
| Rotation | Rotate the tablet during selection or while the popup is open. Capture and select again. | The assistant cancels the open operation and moves **T** into the available area. The new capture aligns with the rotated page. |
| Stop and lock | Stop from Read2Translate. Repeat from the notification. Start again and lock the screen while the popup is open. | The button and interaction window close. The next start requests new screen sharing consent. |
| Revoke permission | With the assistant running, turn off overlay permission in Android settings. Return to Read2Translate. | The service stops and removes the overlays. |
| E Ink refresh | Observe the former button position, rectangle border, and popup edges in each refresh mode. | Record any visible trails and the time before they clear. Use the BOOX full refresh to check if a mark is display ghosting. |

On Android 14 or later, repeat consent, rotation, and multiple captures in one session. Also stop screen sharing with the system capture control if the device supplies one. On Android 13 or later, deny notification permission and verify that **Stop assistant** still works in Read2Translate.


## Check Anki export

| Check | Action | Expected result |
|---|---|---|
| Set up | Open AnkiDroid and create a test deck. In Read2Translate, deny access once, then grant it and choose the test deck. | Settings can request access, then lists regular AnkiDroid decks. The deck selection persists after a restart. |
| Save in airplane mode | Select an installed offline translator. Open NeoReader, translate a selection, and tap **Add to Anki** twice in quick succession. | The button shows **Added to Anki** and becomes inactive. The close button counts down from three seconds, then the popup closes and **T** returns. One card appears in the selected deck. |
| Keep the popup open | Save a card, then tap **Closing 3s** or the current countdown value. Wait four seconds. | The close button shows **Close ×** again. The popup stays open and the Anki button still shows **Added to Anki**. |
| Match the highlights | Select a word with an identifiable Russian translation. Check the popup, then review the saved card. | Both selections in the popup use bold black text on light gray. The card front emphasizes the English selection and its back emphasizes the match in Russian. |
| Card template update | Update from 0.7.0 with a Read2Translate card that shows literal \n\n. Open Read2Translate settings, then reopen the same card in AnkiDroid. | The answer has one divider between the English and Russian sentences. The literal markers are gone from the existing card. |
| Save without a match | Translate a sentence that omits the selected word in Russian. Add the card. | Both sentences are present. The Russian sentence has no emphasized text. |
| Deck removed | Remove the test deck in AnkiDroid. Return to the reader and try to save a new card. | Read2Translate shows a deck error and the popup stays open. The card does not appear in a different deck. |
| Dismiss during save or countdown | Tap **Add to Anki**, then dismiss the popup by tapping outside or pressing Back. Translate another selection. | The first save can finish in AnkiDroid. Its status and timer do not affect the new popup. |

## Limits

- OPUS-MT requires a one-time download of about 70 MB. Its alignment can miss a translation or identify an incorrect match. Use the English selection to check the context.
- The NLLB models require a 64-bit ARM device. The 600M model uses about 630 MB and the 1.3B model uses about 1.4 GB. Both run on the CPU. Measure peak memory and first and repeat translation times on the BOOX.
- Both NLLB models translate the selected sentence into Russian. DeepL can also translate the selected word or phrase in a separate row. DeepL requires an API key, network access, and available API quota.
- This stage uses Latin-script OCR and English sentence rules. Text near page edges can produce a sentence fragment. Small fonts, columns, unusual punctuation, and OCR block splits can require a new selection.
- An explicit soft hyphen can join a word across a line break. A printed hyphen stays in the recognized text.
- Protected reader content can appear blank in the capture. Use an unprotected book for the capture checks. Some apps and system screens can hide overlays.
- The assistant uses the default display. It requests full-display sharing on Android 14 and later. Device firmware can change the consent choices.
- The service keeps screen sharing active between button presses. The output surface is disconnected during that time. Measure idle battery use on the BOOX before drawing a conclusion about power consumption.
- Android system bars and system gestures remain available. The interaction window consumes touches within its own area.
- BOOX display modes, ghosting, battery use, reader compatibility, and physical-device latency require device tests. Record the results after you run these checks on the BOOX.
