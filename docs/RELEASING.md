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

Release certificate SHA-256:
`17c6242e13b0f8e160a221712d00750c0a1745ed571bdbf7401890c415e135e5`
