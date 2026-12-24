# Releasing

Releases are built and signed on a developer machine. There is no CI.

## Signing key

Both apps are signed with one dedicated key. The build reads
`~/.optiqsuite/keystore.properties`, or the file named by `OPTIQ_SIGNING`:

```properties
storeFile=/absolute/path/to/keystore.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Neither the keystore nor the passwords belong in this repository. Keep an offline
backup of both: without them, installed apps can never be updated.

## Steps

1. Raise `versionCode` and `versionName` in both apps' `build.gradle.kts`.
2. `git submodule update --init`, then `./gradlew testDebugUnitTest lintRelease assembleRelease`
3. Run `apksigner verify --print-certs` on both APKs and check the certificate
   digest against the one below.
4. Install the release APKs on a device and try capture, photo export, video export and,
   with a model installed, the AI tools from both apps.
   Minification can break things that debug builds do not show.
5. Tag, then publish both APKs with their SHA-256 checksums as a GitHub release.

## What the apps expect of a release

The apps update themselves from these releases (`shared/update`), so:

- The tag is `v` followed by `versionName`, such as `v0.3.4`.
- The assets are named `OptiqCamera-0.3.4.apk`, `OptiqEditor-0.3.4.apk` and `SHA256SUMS.txt`.
- `versionCode` is higher than in the release before, and the signing key is the same.
- Drafts and pre-releases are ignored, so use a pre-release to try a build before offering it.
- The release notes are shown in the apps. Write them for the person updating: short headings,
  bullet points, no tables or images. Everything from a line starting with 🤖 is left out.

Release certificate SHA-256:
`17c6242e13b0f8e160a221712d00750c0a1745ed571bdbf7401890c415e135e5`
