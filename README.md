<div align="center">

# Vantage

*An offline camera for nature and landscape photos on Android, with a Suggest button that helps you frame the shot.*

### [⬇ Download Vantage 1.1 (APK)](https://github.com/Ayush-5500/vantage/releases/latest/download/Vantage_v1.1.apk)

No account · No internet permission · Android 11 or newer (64-bit ARM)

<table>
<tr>
<td align="center"><img src="screenshots/01-camera.png" width="200" alt="Camera screen"><br><sub>Camera and zoom buttons</sub></td>
<td align="center"><img src="screenshots/03-filters.png" width="200" alt="Filters"><br><sub>12 filters</sub></td>
<td align="center"><img src="screenshots/04-settings.png" width="200" alt="Settings"><br><sub>Settings</sub></td>
<td align="center"><img src="screenshots/05-video.png" width="200" alt="Video"><br><sub>Video</sub></td>
</tr>
</table>

<sub>Screenshots are from the Android emulator, looking at a sample landscape photo (<a href="screenshots/CREDITS.md">credit</a>).</sub>

</div>

---

## What it does

- **Suggest:** looks at the scene and offers two framings. Turn the phone until the box is centred, or let the app zoom and shoot for you. It only suggests; you can always zoom your own way.
- **Zoom:** 0.6×, 1×, 2×, 3× and 6× buttons, a dial (drag sideways on the buttons), pinch, and optionally the volume buttons.
- **12 filters** on photos and video, shown live.
- **Video** with filters and sound, with Suggest framing too.
- **Camera basics:** tap to focus, then slide for brightness; volume-button shutter; 3 and 5 second timer; level line; grid.
- **Glass panels** with a Low / Medium / High blur slider.

## Privacy

Vantage asks for **camera** and **microphone** (only for video sound). It has **no internet permission**, so it cannot send anything anywhere. There is no face detection, no account, no ads and no tracking.

## Install

1. Download the APK above on your Android phone and tap it.
2. If asked, allow installing from this source (your browser or file manager).
3. If Play Protect warns about an unknown app, that is because the app is not from the Play Store. Choose **Install anyway** if you trust it, or build it yourself (below).
4. Open Vantage and allow the camera.

Updating: install the newer APK over the old one. Your photos and settings stay. Your phone only accepts an update signed with the same key, so an app you built yourself and the download here cannot replace each other; uninstall one first.

## How to use it

| To do this | Do this |
|---|---|
| Take a photo | Round button, or a volume button |
| Zoom | Tap a zoom button, pinch, or drag sideways on the buttons for the dial |
| Focus and brightness | Tap the picture, then slide |
| Get a framing | **Suggest**, then pick Option 1 or 2 and follow the guide |
| Choose a filter | **Filters**, or swipe on the picture |
| Timer | **Timer** at the top: off, 3 s, 5 s |
| Record video | **VIDEO**, then the round button to start and stop |
| Close a panel | Back swipe, from either edge |

### The filters

Natural, Crisp, Old Reel, Golden Sun, Summer Print, Slide, Cinema, Instant, Sepia, Silver, Noir, Night Film.

### Settings (gear, top right)

- **Auto photo after Suggest** (off at first): after you pick an option the app zooms, frames, waits for focus and takes the photo.
- **Glass blur:** Low, Medium or High. High is the default.
- **Grid, level line, date on old-style filters, shutter sound, vibration, steady video, volume buttons zoom.**

## Common questions

**Why is there no 50 MP mode?** On the phone it was built for, Android does not offer the sensor's full-resolution mode to third-party cameras. Vantage saves what the phone does offer, about 12 MP.

**Why do 2× and 6× look softer than 1× and 3×?** 0.6×, 1× and 3× match real lenses. The steps in between and beyond are digital zoom, which has less real detail. Suggest marks soft framings.

**Where are my photos?** In your Gallery. A filtered photo keeps the clean original too, so you can change your mind.

**Why did auto mode save two photos?** It saves the framed one and the full view.

**Does Suggest need the internet?** No. The model runs on the phone, and only when you press Suggest.

**Why is the app about 28 MB?** Mostly the library that runs the Suggest model, plus the model itself.

**Can it edit existing videos?** No. That was removed in 1.1 to keep the app focused on the camera.

**Will it work on my phone?** It was built and tested on one Oppo phone. It opens camera "0", the combined back camera. Other phones may number or zoom their cameras differently.

**Is it on the Play Store?** No.

## Troubleshooting

| Problem | What to try |
|---|---|
| A red box with a message | That is the app reporting an error on screen. Read it, tap it to close, and include the words if you [open an issue](https://github.com/Ayush-5500/vantage/issues). |
| "Could not open the camera" | Close other camera apps and reopen. Check the camera permission. If it mentions an unknown device, your phone numbers its cameras differently. |
| Video has no sound | Allow the microphone in Android's app settings. |
| The picture stutters | Set **Glass blur** to Low. |
| The picture froze | The app restarts the picture by itself. If the red box stays, close and reopen the app. |
| "App not installed" | An older copy signed with a different key is installed. Uninstall it first. |

## Build it yourself

You need Windows PowerShell, JDK 17 and the Android SDK (build-tools 34.0.0, platform android-34). No Android Studio or Gradle.

```powershell
cd app
.\build.ps1 -VersionCode 7 -VersionName 1.1
```

This signs with a throwaway test key. To sign with your own:

```powershell
keytool -genkeypair -keystore my.jks -alias vantage -keyalg RSA -keysize 2048 -validity 10000
.\build.ps1 -VersionCode 7 -VersionName 1.1 -KeyStore .\my.jks -KsPass "<your password>"
```

If your JDK or SDK is somewhere else, add `-Jdk "...\bin"` and `-Sdk "..."`.

The build runs the checks in `app/test/Check.java` first. `node tools/test-shader.mjs` checks that the drawing code compiles (needs Node and Microsoft Edge).

## Project layout

| Folder | What is in it |
|---|---|
| `app/src/app/vantage/` | The app, in plain Java |
| `app/web/` | The part of Suggest that picks the two options |
| `app/assets/` | The crop model and scorer, ready to use |
| `app/libs/ort/` | ONNX Runtime |
| `app/test/`, `app/tools/` | Checks and helper scripts |
| `screenshots/` | The pictures above |

Main files: `Main` (camera screen), `Suggest`, `Gl` (one shader for screen, photo and video), `Looks` (filters), `Recorder`, `Settings`, `ZoomBar`.

`tools/make-assets.mjs` rebuilds `assets/` and needs [smartcrop.js](https://github.com/jauderho/smartcrop.js) and the model from the link below, placed in a `model/` folder next to `app/`. You do not need it to build the app. `tools/test-web.mjs` expects your own test photos in `comparison/photos/`.

## Versions

All APKs are on the [Releases](https://github.com/Ayush-5500/vantage/releases) page.

| Version | What changed |
|---|---|
| **1.1** | Stronger glass with a blur slider; auto photo waits for focus; smooth zoom out of a framed view; the picture restarts itself after a drawing failure; video editing removed |
| 1.0 | Settings, zoom dial, glass panels, opening animation, Suggest in video, auto photo, back swipe closes panels |
| 0.5 | Video with filters; filter and trim existing videos |
| 0.4 | The 12 filters on photos |
| 0.3 | Level line, self-timer |
| 0.2 | Suggest |
| 0.1 | Camera, zoom buttons and pinch, photos, volume-button shutter, tap to focus |

The repository holds the source of 1.1. Separate source copies of 0.1 to 0.4 were not kept; their APKs are provided as they were.

## Known limits

- Built and tested on one phone model.
- Photos are about 12 MP; video is 1440×1920 at 30 fps.
- The filtered copy of a photo has no camera (EXIF) data.
- The self-restart after a drawing failure has not been seen happening on a real device.

## Credits and licences

Vantage is released under the [MIT License](LICENSE). It includes other people's work:

- [smartcrop.js](https://github.com/jauderho/smartcrop.js) by Jonas Wagner (MIT): the crop scorer. Licence in `app/assets/LICENSE-smartcrop.txt`.
- [smartcrop-mobilenetv2-crop](https://huggingface.co/frappe0w/smartcrop-mobilenetv2-crop) by frappe0w (Apache-2.0): the MobileNetV2 crop model, modified here so the app can run it.
- [ONNX Runtime](https://github.com/microsoft/onnxruntime) by Microsoft (MIT): runs the model.

Made by Ayush ([@Ayush-5500](https://github.com/Ayush-5500)), built with AI assistance (Claude).
