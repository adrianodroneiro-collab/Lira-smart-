# Lira Smart Android build

The application targets Android 8.0 (API 26) and uses the Android Gradle
Plugin through the checked-in Gradle wrapper.

## Local checks

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

An Android SDK with platform 35 and Java 17 are required. The README is kept
unchanged as the original prototype reference.

## Signed release from GitHub Actions

The workflow builds and tests every pull request. It publishes
`app-release.apk` only after `apksigner` verifies the APK. Add these repository
secrets to enable release signing:

- `SIGNING_KEY_BASE64`: base64-encoded JKS/PKCS12 signing keystore.
- `SIGNING_STORE_PASSWORD`: keystore password.
- `SIGNING_KEY_ALIAS`: signing key alias.
- `SIGNING_KEY_PASSWORD`: key password.

Keep the keystore and passwords private and back up the keystore securely;
the same signing key is needed for future app updates. Without all four
secrets, the workflow still runs tests and builds, but does not publish an APK.

## Hardware validation still required

Android Auto Desktop Head Unit and real-vehicle tests require an Android Auto
host, a compatible phone, a paired Bluetooth SPP ELM327-compatible adapter,
and audio files on the device. CI cannot certify connection to Android Auto or
vehicle hardware.

The OBD reader reports only standard PIDs that the vehicle and adapter actually
return: speed, engine RPM, coolant and ambient temperatures, control-module
voltage, and oil temperature. It does not claim to read every vehicle sensor.
Battery temperature is manufacturer-specific and is shown as unavailable
unless a compatible OEM PID implementation is added and tested for the exact
vehicle/adapter. The current reader uses Bluetooth Classic SPP with an
ELM327-compatible adapter; BLE-only adapters are not yet supported. The public
Android media SDK does not expose a definitive
Android Auto session-connected signal to media apps; the dashboard reports
Android car mode separately.

The app links in the dashboard are phone-side shortcuts and are shown only
when the corresponding app is installed. Android Auto receives the media
browser service, not a custom launcher screen.

The Yaris is represented by a vector illustration, not a photograph; no
vehicle image asset was present in the repository.
