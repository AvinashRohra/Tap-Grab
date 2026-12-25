# Tap & Grab

Android app that copies text from anything on screen: app buttons and labels, web pages, pictures and paused or playing video.

## Get the APK
Push this folder to the `main` branch of a GitHub repo. The **Build APK** action runs the tests, builds the app and puts `TapGrab.apk` under **Releases**. Or open the folder in Android Studio and press Run.

Needs Android 11 or later.

## Set up
1. Install the APK and open Tap & Grab.
2. Tap **Open settings** and switch Tap & Grab on under Accessibility. If Android says *Restricted setting*, open App info, then the menu, then **Allow restricted settings**, and try again.
3. On Xiaomi: App info, turn on **Autostart** and set Battery saver to **No restrictions**.

## Use
| Do this | Result |
|---|---|
| Switch on, in the app or in Quick Settings | A copy button floats over your apps. From Quick Settings, the current screen also opens for copying |
| Switch off | The button goes away and nothing is read |
| Tap the floating button | Freezes the screen so you can pick text |
| Hold the floating button | Copies everything on screen |
| Tap a suggestion | Copies a code, phone number, link, UPI ID, email, order number, address or amount found on screen |
| Tap a word | Selects it, or the whole phone number, link or code it belongs to |
| Double tap / hold a word | Selects the paragraph / the line |
| Drag across words | Selects the range |
| Drag the round handles | Adjusts where the selection starts and ends |
| Add to last | Joins this text to your last copy and drops lines both screens show. Scroll, grab, repeat |
| Full text | Copies the complete text when the app cut it off with "…" |
| Format | Smart (rejoins wrapped lines, keeps lists, pastes tables as columns), Line by line, or One line |
| Drag from an empty spot | Selects everything in the box |
| Two fingers | Zoom and move |
| Pick elements | Takes whole buttons and labels, including text cut off with "…" |
| Share a picture to Tap & Grab | Copies text from that picture |

## Limits
- Protected (DRM) video and screens that block screenshots come out black. App text may still be readable there; text inside the video is not.
- Picture text is read in Latin-script languages, Hindi and Marathi. Other scripts work only where the app exposes its text.
- Password fields are skipped.

## Rename it
Change `app_name` in `app/src/main/res/values/strings.xml`. Change `tile_label` there too. The text in `MainActivity.kt` also says "Tap & Grab".

## Signing
`app/personal.keystore` is a throwaway key so updates install over each other. Replace it with a private one before giving the app to other people.
