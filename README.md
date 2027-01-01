# Palette Picker

Pick an image, drop crosshairs on it (or hold anywhere to steer one with a
joystick), auto-pick the main colors, and save palette groups to your library.

## Releases

Push this project to GitHub, then create a release with a version tag:

```
git tag v1.0
git push origin v1.0
```

The Release workflow builds the release APK and publishes it under
GitHub → Releases. Running the workflow manually (Actions → Release →
Run workflow) builds the APK as a downloadable artifact instead.

## Signing (one-time, recommended)

Until signing secrets are set, release APKs fall back to the debug signing
key — installable, but future updates must be signed with the same key, so
set these up before sharing widely:

1. Create a keystore once and keep it safe (never commit it):

   ```
   keytool -genkeypair -v -keystore release.keystore -alias palettepicker \
     -keyalg RSA -keysize 2048 -validity 10000
   ```

2. Encode it and add four repository secrets
   (Settings → Secrets and variables → Actions):

   - `KEYSTORE_BASE64` — `base64 -w0 release.keystore`
   - `KEYSTORE_PASSWORD`
   - `KEYSTORE_ALIAS`
   - `KEYSTORE_ALIAS_PASSWORD`

## Build locally

```
gradle assembleRelease
```

(No Gradle wrapper is included in this export; generate one once with
`gradle wrapper` if you want `./gradlew`.)
