# Optiq Suite

Two Android apps for photographers and filmmakers that work together, built around
a Liquid Glass interface. The reference phone is the OnePlus 15.

- **OptiqCamera**: photo and video capture.
- **OptiqEditor**: photo and video editing. Originals are never modified.

Signed APKs are on the [Releases](https://github.com/LinuxKernel44/OptiqSuite/releases) page.
Requires Android 12 or later; full glass refraction needs Android 13 or later.

## What works in v0.2

**There are no AI features yet.** What each phone camera offers to other apps varies, and
controls the camera does not support are left out.

OptiqCamera:
- Full-resolution JPEG photos, or RAW (DNG) plus JPEG
- Manual ISO, shutter speed, white balance in kelvins and focus, and exposure compensation
- Histogram, zebras and focus peaking
- HEVC video up to the sizes and frame rates the phone offers, including 120 fps
  (exposure, focus and white balance are automatic at 120 fps)
- Lens buttons, tap to focus, pinch to zoom, front camera
- Flash modes, self-timer, grid, volume-key shutter
- Level: a horizon line, or two crosses to square up when aimed straight down
- Tap the thumbnail to edit your latest shot, or hold it to open the library
- Device report: what your phone's cameras and encoders allow third-party apps to do

OptiqEditor:
- Light and color: exposure, contrast, highlights, shadows, temperature, tint, saturation,
  curves, an eight-color mixer, shadow, midtone and highlight wheels, and vignette
- Looks: `.cube` lookup tables, Lightroom `.xmp` presets (the settings that have an
  equivalent here), and saving your own settings as `.xmp`
- Histogram, waveform and vectorscope
- RAW development with LibRaw: DNG, CR3, NEF, ARW and other formats
- Rotate, mirror, undo and redo, compare with original, neutral viewing surround
- JPEG export that keeps the capture metadata
- Library of the suite's shots and exports, with star ratings, filters and sharing
- Video: trim, remove audio, export (the color tools apply to photos only)

Both apps have dedicated portrait and landscape layouts.

### Limits to know about

- RAW: DNG files with lossy JPEG compression are not supported, and sensors above
  40 megapixels are developed at half size.
- CR3 exports keep the camera, lens and exposure data, but not the location.
- On phones that combine their rear lenses into one camera, such as the OnePlus 15, 120 fps
  video uses the main sensor only, at 1× and 2×.
- On the OnePlus 15, 4K 120 fps clips lose some frames: up to 5% in tests.
- Star ratings are kept inside OptiqEditor and are lost if it is uninstalled.
- To see camera shots in the library, OptiqEditor asks for access to photos and videos.

## Roadmap

| Version | Content |
| --- | --- |
| v0.3 | On-device model manager, scene advisor, voice setup, AI color grading, per-slider AI, chat editing |
| v0.4 | Framing coach, best-shot culling, masks, layers, object erase, restore and upscale |
| v0.5 | Pro video tools, multitrack timeline |
| v0.6 | Computational capture modes, looks round-trip, batch, subtitles, beat cuts, client delivery |
| v1.0 | Personal style AI, OnePlus 15 tuning |

AI will run on the phone (llama.cpp plus dedicated vision models).

## Building

JDK 17, Android SDK 37, NDK 29.0.14206865 and CMake 3.31.6 are required. Set `sdk.dir` in `local.properties`, then:

```sh
./gradlew testDebugUnitTest assembleDebug
./gradlew connectedDebugAndroidTest   # GPU renderer tests, needs a device
```

Connected tests uninstall the tested app when they finish. Release builds need a
signing key; see [docs/RELEASING.md](docs/RELEASING.md).

## License

Apache-2.0. Third-party notices are in [NOTICE](NOTICE).
