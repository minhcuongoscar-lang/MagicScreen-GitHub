![Magic Screen: a phone screen with a grid of dots, lit red under a dragging finger](docs/hero.png)

# Magic Screen

**Your Android phone is now a trackpad for your Mac.**

Magic Screen fills the phone with one black surface and a quiet grid of dots. Touch it and the dots light
up under your fingers. Swipe between Spaces and a wave crosses the glass. Hold the round button and
everything turns red while you drag.

It connects over Bluetooth like an ordinary mouse and keyboard, so it works without installing anything
on the other side. On a Mac, a small optional helper adds real pinch zoom and two-finger back/forward. An
[Android tablet](#android) sees a real touchpad, and there is a mode for [Windows](#windows). There are no
ads, no accounts and no internet permission.

## Every gesture has a light

![Scrolling, switching Spaces, showing the desktop and locking a drag](docs/gestures.png)

Tap, scroll with momentum, drag, zoom, go back, open Mission Control: the pad shows what it understood,
in dots. All of them are in the [gesture table](#gestures).

## Made for OLED

![The pad when ready, after 6 seconds and after 2 minutes](docs/oled.png)

On an OLED screen a black pixel is switched off. At rest, 96% of the pad is pure black. It dims after
6 seconds, and after 2 minutes only the round button is left, so you know the app is still there. At rest
nothing is animated, and the picture shifts a little every minute against burn-in.

The percentages are counted from the app's own screens at the default dot brightness. Battery life has
not been measured.

## Quick keys

![The sidebar, the key chooser and all twelve quick keys](docs/quick-keys.png)

Copy, paste, undo, screenshots, Spotlight and more, one tap away at the edge of the pad. Show the ones you
use, or hide the bar.

## Switch between devices

![The list of paired devices](docs/switch.png)

Tap the name at the top left and pick another paired device, like the device keys on a Bluetooth keyboard.
One is connected at a time. The app keeps the system, speeds, scroll direction and quick keys of each one,
so a tablet can scroll faster than your Mac.

## Simple to set up

![The connection screen and the settings panel](docs/screens.png)

## Requirements

- Android 12 or later, on a phone whose Bluetooth supports the HID device profile
- A Mac, a PC with Windows 10 or 11, or an Android tablet, with Bluetooth. The optional Mac helper needs Apple silicon and
  macOS 13 or later

Developed and tested with one phone, a Samsung Galaxy A34 5G (Android 16), on a MacBook Pro M1 Pro and a
Galaxy Tab S11 (Android 17). Other phones and tablets may behave differently. Windows mode has not been
tried on a real PC yet: reports are welcome.

## Install

1. Copy [`download/MagicScreen.apk`](download/MagicScreen.apk) to the phone and open it.
2. Open the app, allow **Nearby devices**, tap **Pair a new device** and choose its system.
3. On the Mac, open System Settings › Bluetooth and choose the phone. On Windows, open Settings ›
   Bluetooth & devices › Add device. On a tablet, open Settings › Connections › Bluetooth.

Pair once. After that, open the app and tap the device. If something does not work, see
[If something is wrong](#if-something-is-wrong) before you pair again.

### Mac helper (optional)

Needed only for real pinch zoom and two-finger back/forward. Without it, turn off **Use the Mac app** in
the phone's settings.

1. Unzip [`download/MagicScreen-Mac.zip`](download/MagicScreen-Mac.zip) and move the app to Applications.
2. Open it. It is not notarized by Apple, so macOS blocks it the first time: go to System Settings ›
   Privacy & Security and choose **Open Anyway**. Or build it yourself with `mac/build.sh`.
3. Allow it under Privacy & Security › Accessibility. It lives in the menu bar.

It turns marked scroll events from the phone into macOS trackpad gestures. This uses undocumented event
fields, so a macOS update may break it.

## Gestures

| On the phone | On the Mac | Sent as |
|---|---|---|
| Hold the round button, move another finger | Drag, select | left button held |
| Hold the button, then slide up | Lock the hold; tap to let go | left button held |
| Tap with 1 / 2 fingers | Click / right click | mouse |
| Swipe with 2 fingers | Scroll | wheel + pan |
| Pinch with 2 fingers | Zoom (Mac app) | ⌃⌥⇧⌘ + wheel |
| Swipe sideways with 2 fingers | Back / forward (Mac app) | ⌃⌥⌘ + pan |
| Pinch, with **Use the Mac app** off | Page size | ⌘− / ⌘= |
| Swipe up / down with 3–4 fingers | Mission Control / App Exposé | ⌃↑ / ⌃↓ |
| Swipe sideways with 3–4 fingers | Switch Space | ⌃← / ⌃→ |
| Pinch / spread 4–5 fingers | Apps / show desktop | Launchpad key / F11 |
| Tap with 3 fingers | Look up | ⌃⌘D |

macOS accepts raw multi-touch only from Apple trackpads, so the phone recognises the gestures and sends
the default shortcuts. If you changed a shortcut on the Mac, its gesture stops working. Gestures with 3
or more fingers trigger once; they do not follow the fingers.

While connected, the phone keeps its screen on and sends an empty movement every 4 seconds. Otherwise
Android puts Bluetooth to sleep after 5 seconds and the next touch lags. This costs some battery.

## Windows

Set **System** to **Windows** in the app's settings. No helper app is needed.

| On the phone | On Windows | Sent as |
|---|---|---|
| Swipe with 2 fingers | Scroll, one notch at a time | wheel |
| Swipe sideways with 2 fingers | Back / forward | Alt+← / Alt+→ |
| Pinch with 2 fingers | Zoom | Ctrl + wheel |
| Swipe up / down with 3–4 fingers | Task View / show desktop | Win+Tab / Win+D |
| Swipe sideways with 3–4 fingers | Switch desktop | Ctrl+Win+← / → |
| Pinch / spread 4–5 fingers | Start / show desktop | Win / Win+D |
| Tap with 3 fingers | Search | Win+S |

Turn off **Swipe between pages** to scroll sideways instead of going back and forward. Quick keys change
too: Copy is Ctrl+C, Redo is Ctrl+Y, Shot area is Win+Shift+S, Shot window is Alt+PrtScn, Full shot is
Win+PrtScn, Search is Win+S and Switch app is Alt+Tab.

## Android

Choose **Pair a new device › Android**. The tablet then sees a real touchpad next to the mouse and
keyboard, and scrolls and zooms by itself, as smoothly as with a finger on its screen. No helper app is
needed.

| On the phone | On the tablet |
|---|---|
| Swipe with 2 fingers | Swipe, like a finger on the screen |
| Pinch with 2 fingers | Zoom |
| Swipe up with 3–4 fingers | Recent apps |
| Swipe down with 3–4 fingers | Home |
| Swipe sideways with 3 fingers | Switch app |
| Pinch or spread 4–5 fingers | Home |
| Tap with 3 fingers | Back |

These are the gestures of Samsung's own keyboard covers. Swipes with 3 and 4 fingers go to the tablet as
they are, so it decides what they do, except 3 fingers sideways. There is also a Back key in the sidebar.
Copy, Paste, Cut, Undo and Select all use Ctrl. Full shot is the Print Screen key. Shot area and
Shot + copy are hidden, because Android has no common shortcut for them.

## If something is wrong

| What you see | What to do |
|---|---|
| The pointer is not smooth after switching to a Mac | Tap the name at the top left, then **Reconnect** |
| The pointer jumps in steps on any device | Restart the phone. Its Bluetooth can get stuck in a slow rhythm |
| On a tablet, two fingers scroll in jerks | The tablet still takes the phone for a mouse. Pair it again, see below |
| The device connects and hangs up at once | Pair it again, see below |
| A device is gone from the list | Pair it again. Forget the phone on the other device first if it still lists it |

**Pairing again.** The other device remembers what the phone was when it was paired, so the order matters:

1. On the phone, tap **Pair a new device**, choose the system and allow it. For a tablet you can also open
   Settings and tap **Pair … again**.
2. On the other device, forget the phone.
3. Choose the phone there again and confirm the code on both.

## Build

Needs JDK 17 and the Android SDK (platform 34).

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
mac/build.sh   # the Mac helper; needs the Xcode command line tools
```

The release build is signed with your own debug key. An APK signed with another key cannot update an
installed one: uninstall that first.

| File | What it does |
|---|---|
| `gesture/GestureEngine.kt` | Gesture recognition in millimetres, plain Kotlin |
| `hid/Descriptor.kt` | HID descriptor. **Changing it means pairing again.** Android silently drops one longer than about 385 bytes, a test checks that |
| `hid/HidLink.kt`, `hid/ReportQueue.kt` | Connection and send queue |
| `PairingService.kt` | Keeps the trackpad registered while you pair from the Bluetooth settings |
| `hid/MacOutput.kt`, `WindowsOutput.kt`, `AndroidOutput.kt` | What each gesture sends |
| `ui/PadView.kt`, `ui/DotField.kt` | The trackpad and its dots |
| `mac/main.swift` | The Mac helper |
| `DemoTest.kt` | Draws the pictures above into `app/build/demo` |

After rebuilding the helper, run `tccutil reset Accessibility com.magicscreen.mac` and allow it again.

## Thank you

Magic Screen began with **[Bluetooth HID](https://github.com/nosari20/Bluetooth-HID)** by **Florent Nosari**,
an open-source app that turns a phone into a Bluetooth keyboard, mouse and presentation remote. It showed
how to make a phone and a computer talk reliably, and the connection and send queue here are adapted from
its code. Thank you, Florent, for building it and for sharing it. If you need a keyboard, a QR code
scanner that types or a slide remote, go and try it.

Thanks also to the authors of the [Doto](https://fonts.google.com/specimen/Doto) and
[Space Grotesk](https://fonts.google.com/specimen/Space+Grotesk) fonts.

## License

Apache License 2.0, see [LICENSE](LICENSE). Parts are adapted from Bluetooth HID, © 2026 Florent Nosari,
Apache License 2.0. The fonts are under the SIL Open Font License. See [NOTICE](NOTICE).

Not affiliated with Apple, Samsung, Nothing or the author of Bluetooth HID.
