# SZ Cast - Open Source Miracast

SZ Cast mirrors your Android phone to a Miracast projector or TV, with sound, and can crop the picture so the black bars around a video disappear on the big screen.

## What it does

- **Connect** to a Miracast receiver using the phone's own wireless display support. Picture and sound go to the projector.
- **Remove black bars.** The projector shows only the part of the screen you keep, enlarged to fill it without ever stretching the image.
  - **Presets:** whole screen, 16:9 video, wide film.
  - **Sliders** for left, top, right and bottom.
  - **Auto-detect once:** looks at your video once, crops to it and saves the result as a card (with the frame it was taken from), so you can reuse it later.
  - **Live auto-crop:** keeps checking the picture every second and follows the video as it changes.
- Auto-detect once and Live auto-crop are also buttons in the notification, so you never have to leave the video.

Only real black counts as a bar: dark scenes are never cut, and subtitles shown inside a letterbox bar stay visible.

## What you need

- An Android 10 or later phone that can cast to Miracast receivers itself (often called Cast, Wireless display or Screen mirroring in the phone's settings). Many Xiaomi, Samsung and other phones can; Google Pixel phones cannot.
- A projector or TV with a Miracast receiver. Open its screen mirroring screen before connecting.

Tested with a Xiaomi phone on Android 16 and an XGIMI projector.

## Using it

1. Open the projector's screen mirroring screen.
2. In SZ Cast, tap **Connect to projector** and pick the projector.
3. To remove black bars, tap **Start cropping** and choose **Share entire screen** when Android asks.
4. Play your video, then use **Auto-detect once** or turn on **Live auto-crop**.

Apps that block screen recording (some streaming apps) show black while cropping is on. Plain mirroring is not affected.

## Building

No Gradle needed. With the Android SDK in `~/Library/Android/sdk` (build-tools 36, platform 36) and JDK 17:

```bash
./build.sh            # builds build/sz-cast.apk
./build.sh install    # also installs it on the phone connected over adb
```

## License

MIT, see [LICENSE](LICENSE).
