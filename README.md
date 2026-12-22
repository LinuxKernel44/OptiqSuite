# Optiq Suite

Two Android apps for photographers and filmmakers that work together, built around
a Liquid Glass interface. The reference phone is the OnePlus 15.

- **OptiqCamera**: photo and video capture.
- **OptiqEditor**: photo and video editing. Originals are never modified.

Signed APKs are on the [Releases](https://github.com/LinuxKernel44/OptiqSuite/releases) page.
Requires Android 12 or later; full glass refraction needs Android 13 or later.

## What works in v0.1

v0.1 is the foundation release. **It has no AI features yet.**

OptiqCamera:
- Full-resolution JPEG photos, and HEVC video up to the sizes and frame rates the phone offers to apps
- Lens buttons, tap to focus, pinch to zoom, front camera
- Flash modes, self-timer, grid, volume-key shutter
- Level: a horizon line, or two crosses to square up when aimed straight down
- One tap to open your latest shot in OptiqEditor
- Device report: what your phone's cameras and encoders allow third-party apps to do

OptiqEditor:
- Photo: exposure, contrast, highlights, shadows, temperature, tint, saturation, vignette,
  rotate, mirror, undo and redo, compare with original, neutral viewing surround
- JPEG export that keeps the capture metadata, including GPS location when Android passes it to the app
- Video: trim, remove audio, export

Both apps have dedicated portrait and landscape layouts.

## Roadmap

| Version | Content |
| --- | --- |
| v0.2 | Manual controls and RAW capture, editor color pipeline, RAW development, shared library |
| v0.3 | On-device model manager, scene advisor, voice setup, AI color grading, per-slider AI, chat editing |
| v0.4 | Framing coach, best-shot culling, masks, layers, object erase, restore and upscale |
| v0.5 | Pro video tools, multitrack timeline |
| v0.6 | Computational capture modes, looks round-trip, batch, subtitles, beat cuts, client delivery |
| v1.0 | Personal style AI, OnePlus 15 tuning |

AI will run on the phone (llama.cpp plus dedicated vision models).

## Building

JDK 17 and Android SDK 37 are required. Set `sdk.dir` in `local.properties`, then:

```sh
./gradlew testDebugUnitTest assembleDebug
./gradlew connectedDebugAndroidTest   # GPU renderer tests, needs a device
```

Connected tests uninstall the tested app when they finish. Release builds need a
signing key; see [docs/RELEASING.md](docs/RELEASING.md).

## License

Apache-2.0. Third-party notices are in [NOTICE](NOTICE).
