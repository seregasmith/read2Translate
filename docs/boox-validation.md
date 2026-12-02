# BOOX Tab Ultra C manual validation

Use this procedure on an ONYX BOOX Tab Ultra C. Record the firmware version, Android version, reader and reader version, display orientation, refresh mode, and result for each check.

## Prepare the tablet

1. Build the debug APK or use the supplied debug APK.
2. Install the APK on the tablet. For USB installation, enable USB debugging, approve the computer on the tablet, and run:

   ```sh
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

3. Open a local English book with distinct page numbers. Use a page with text under the initial position of **T** and a sentence with a repeated word.
4. Use NeoReader and one other reader app. Repeat the main capture and dismissal checks in portrait and landscape. Use at least two available BOOX refresh modes.

## Check the reading workflow

| Check | Action | Expected result |
|---|---|---|
| Overlay permission | Start with overlay permission off. Open the overlay settings and grant permission. Return to Read2Translate. | **Start assistant** becomes available. |
| Capture consent | Select **Start assistant**. Cancel the Android screen sharing prompt. Start again and grant consent. | Cancellation leaves the assistant off. Approval shows one white circular **T** button. |
| Drag and restore | Drag **T** across text to a new position. Stop and start the assistant. | The drag does not start capture. The button returns at its saved position. |
| Clean frame | Put **T** over text or a page number. Tap **T** once. Look at that area during selection. | The captured page shows the text below the old button position. The button is absent. The page has no selection instructions. |
| Rectangle | Drag from upper left to lower right. Repeat in the opposite direction. Try a tap and a drag less than 8 dp wide or high. | A border follows the drag. Lifting a finger after a valid drag starts the result flow. A tap or a short drag leaves the selection window open. |
| Offline recognition | Turn on airplane mode before the first capture. Select an English word, then a short phrase. | The popup shows the selected words and their sentence. It uses the available space above or below the selection. The body scrolls when necessary. |
| Highlight | Select the second occurrence of a repeated word in one sentence. | The popup highlights the second occurrence. |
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

## Limits

- This stage uses Latin-script OCR and English sentence rules. Text near page edges can produce a sentence fragment. Small fonts, columns, unusual punctuation, and OCR block splits can require a new selection.
- An explicit soft hyphen can join a word across a line break. A printed hyphen stays in the recognized text.
- Protected reader content can appear blank in the capture. Use an unprotected book for the capture checks. Some apps and system screens can hide overlays.
- The assistant uses the default display. It requests full-display sharing on Android 14 and later. Device firmware can change the consent choices.
- The service keeps screen sharing active between button presses. The output surface is disconnected during that time. Measure idle battery use on the BOOX before drawing a conclusion about power consumption.
- Android system bars and system gestures remain available. The interaction window consumes touches within its own area.
- BOOX display modes, ghosting, battery use, reader compatibility, and physical-device latency require device tests. This procedure is a test plan. It does not record a physical-device pass.
