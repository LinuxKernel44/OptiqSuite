# AndroidLiquidGlass (vendored)

- Source: https://github.com/Kyant0/AndroidLiquidGlass
- Commit: 28df770f7a7b4e5aec58b3a27e4e242c72739625
- License: Apache-2.0 (see LICENSE)

Excluded from this copy: `artworks/` (images), the prebuilt demo APK, and three demo
background images that reproduce Apple artwork (`system_home_screen_light.webp` and
two `wallpaper_light.webp`). The demo apps need replacement images to build; the
library does not use them.

Local change: `backdrop/build.gradle.kts` builds only the Android target and drops
Maven publishing. Library sources are unmodified.
