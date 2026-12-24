# Optiq Suite

Two Android apps for photographers and filmmakers that work together, built around
a Liquid Glass interface. The reference phone is the OnePlus 15.

- **OptiqCamera**: photo and video capture.
- **OptiqEditor**: photo and video editing. Originals are never modified.

Signed APKs are on the [Releases](https://github.com/LinuxKernel44/OptiqSuite/releases) page.
Requires Android 12 or later; full glass refraction needs Android 13 or later.

## What works in v0.3

The AI runs on the phone: nothing you shoot or say is sent anywhere. What each phone camera
offers to other apps varies, and controls the camera does not support are left out.

### AI

The models and the engine live in OptiqEditor, so **OptiqCamera needs OptiqEditor installed for
its AI tools**. Add a model from **AI models** on the editor's home screen: download it there, or
import the files if you already have them.

| Model | Download | For |
| --- | --- | --- |
| Light (Qwen 3.5 2B) | 1.9 GB | Phones with 8 GB of memory or more |
| Max (Qwen 3.5 4B) | 3.4 GB | Phones with 12 GB or more |
| Voice (Whisper base.en) | 59 MB | Speaking instead of typing, in English |

- **Scene advisor** (camera): looks at the viewfinder, gives a framing or lighting tip and offers
  settings to apply, such as a lens, RAW, exposure compensation or a fast shutter.
- **Voice setup** (camera): say what you want to shoot, for example "slow motion of my dog".
- **Auto grade** and per-slider **Auto** (editor): corrections measured from the photo; a model
  tells it what the scene is, so that nights stay dark and sunsets stay warm.
- **Describe the look** (editor): type or say "warmer", "black and white", "more detail in the
  shadows", and the sliders move. Everything stays adjustable and can be undone.

Without a model, Auto grade and the per-slider Auto (the sparkle beside each name) still work. With a model,
Auto grade applies its correction at once and refines it when the model has looked.

On a Galaxy S10 with the Light model, the first answer takes about 10 seconds more for loading;
reading a picture then takes 15 to 25 seconds and a typed request about 10. Newer phones are
faster.

OptiqCamera:
- Full-resolution JPEG photos, or RAW (DNG) plus JPEG
- Manual ISO, shutter speed, white balance in kelvins and focus, and exposure compensation
- Histogram, zebras and focus peaking
- HEVC video up to the sizes and frame rates the phone offers, including 120 fps
  (exposure, focus and white balance are automatic at 120 fps)
- Lens buttons, tap to focus, pinch to zoom, front camera
- Flash modes, self-timer, grid, volume-key shutter
- Keeps your mode, RAW, video quality, grid, level and timer between launches
- Saves a clip in progress before storage runs out or the phone overheats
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
- Each photo's edit is kept and comes back when you open it again
- AI tools (see above)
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
- The AI can be wrong. A small model sometimes names a scene badly or misses part of a request.
- Internet access is used to look for new versions on GitHub (which you can turn off) and to
  download updates and the AI models you ask for.

## Updates

Install both APKs from the latest GitHub release once. After that, either app updates both:

- It looks for a new release when it opens, at most twice a day, and marks the update button
  (OptiqEditor) or the "More options" button (OptiqCamera). Both the check and an optional daily
  notification are switches on the update screen.
- The update screen shows what changed, downloads with progress (an interrupted download carries
  on where it stopped) and can also install the app of the suite you do not have yet.
- A download is installed only if its SHA-256 matches the one published with the release and it
  is signed with the same key as the app you are running.
- The first time, Android asks you to allow the app to install updates, and may ask you to
  confirm. An app closes while it updates itself, so it only does that while its update screen
  is open. If you leave the screen during the download, it waits for you to tap Install.

## Roadmap

| Version | Content |
| --- | --- |
| v0.4 | Framing coach, best-shot culling, masks, layers, object erase, restore and upscale |
| v0.5 | Pro video tools, multitrack timeline |
| v0.6 | Computational capture modes, looks round-trip, batch, subtitles, beat cuts, client delivery |
| v1.0 | Personal style AI, OnePlus 15 tuning |

## Building

Clone with the submodules (`git clone --recursive`, or `git submodule update --init` afterwards).
The first native build downloads Arm's KleidiAI.

JDK 17, Android SDK 37, NDK 29.0.14206865 and CMake 3.31.6 are required. Set `sdk.dir` in `local.properties`, then:

```sh
./gradlew testDebugUnitTest assembleDebug
./gradlew connectedDebugAndroidTest   # GPU renderer tests, needs a device
```

Connected tests uninstall the tested app when they finish. Release builds need a
signing key; see [docs/RELEASING.md](docs/RELEASING.md).

## License

Apache-2.0. Third-party notices are in [NOTICE](NOTICE).
