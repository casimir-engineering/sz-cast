# SZ Cast - Open Source Miracast

SZ Cast mirrors your Android phone to a Miracast wireless display (TV, projector, monitor), with sound, and can crop the picture so the black bars around a video disappear on the big screen.

<a href="https://github.com/casimir-engineering/sz-cast/releases/latest/download/SZCast.apk"><img src="https://img.shields.io/badge/Download%20for-Android-2ea44f?style=for-the-badge&logo=android&logoColor=white" alt="Download for Android" height="46"></a>

Android 10 or later

<p>
  <img src="docs/screenshots/main.png" alt="The main screen: connect to a wireless display, find the black bars, crop the picture" width="280">
  <img src="docs/screenshots/crop.png" alt="Cropping: resolution and video shapes from Classic TV to Cinemascope" width="280">
</p>

## What it does

- **Connect** to a wireless display using the phone's own Miracast support. Picture and sound go to the display.
- **Find the black bars for you.**
  - **Auto-detect once:** looks at your video 5 seconds after you tap it, crops to it and saves the result as a card (with the frame it was taken from), so you can reuse it later.
  - **Live auto-crop:** keeps checking the picture every second and follows the video as it changes.
  - Both start cropping if it's off, and are also buttons in the notification, so you never have to leave the video.
- **Crop the picture.** The display shows only the part of the screen you keep, enlarged to fill it without ever stretching the image.
  - **Adjust on the picture:** SZ Cast keeps the last picture of your video from before you opened it. Drag the crop box's corners or edges on it, or move it, then apply it or save it as a card.
  - **Video shapes:** whole screen, 4:3, 16:9, 1.85:1, 2:1, 2.20:1, 21:9, 2.39:1 Cinemascope, 2.76:1 Ultra Panavision. Pick one to crop to the middle of the screen, or in the editor to keep that shape while you resize.
  - **Resolution:** Full (the phone's own), 1080p or 720p for the cropped picture. Full keeps the most detail; lower settings ask less of the phone. The resolution Miracast itself streams at is chosen by the phone and the display.
- Cropping works before a display is connected, so you can prepare the crop first.
- The cropped picture is drawn straight by the system compositor, adding as little delay as possible on top of plain mirroring.

Only real black counts as a bar: dark scenes are never cut, and subtitles shown inside a letterbox bar stay visible.

## What you need

- An Android 10 or later phone that can cast to Miracast receivers itself (often called Cast, Wireless display or Screen mirroring in the phone's settings). Many Xiaomi, Samsung and other phones can; Google Pixel phones cannot.
- A TV, projector or monitor with a Miracast receiver. Turn on its screen mirroring before connecting.

Tested with a Xiaomi phone on Android 16 and an XGIMI projector.

## Install

Open this page on your phone, tap the button above and open `SZCast.apk`. The first time, Android asks you to
allow installs from your browser. After that the app keeps itself up to date (see [Updates](#updates)).

## Using it

1. Turn on screen mirroring on the wireless display.
2. In SZ Cast, tap **Connect** and pick the display.
3. Play your video, then use **Auto-detect once** or turn on **Live auto-crop**, or pick a video shape. Choose **Share entire screen** when Android asks.
4. To fine-tune, go back to SZ Cast and tap **Adjust on the picture**.

Apps that block screen recording (some streaming apps) show black while cropping is on. Plain mirroring is not affected.

## Building

No Gradle needed. With the Android SDK in `~/Library/Android/sdk` (build-tools 36, platform 36) and JDK 17:

```bash
./build.sh            # builds build/sz-cast.apk
./build.sh install    # also installs it on the phone connected over adb
```

## License

MIT, see [LICENSE](LICENSE).

## Updates

The app checks this repository's GitHub releases once a day and shows a notification when there is a newer version,
with the release's highlights, **Update** and **Skip this version**. **Check for updates** at the bottom of the main
screen opens the same window. Each download is checked against the release's `SHA256SUMS.txt` and against the
installed app's signature before Android's installer asks to confirm.

To release: write `release-notes/<version>.md` (a few `- ` highlight bullets, a line with only `---`, then the
details), run `./release.sh <version>` to build and check, then `./release.sh <version> --publish`.
