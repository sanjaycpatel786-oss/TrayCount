# TrayCount — Offline Pill Counter

A native Android MVP for taking a photo of tablets on a flat, contrasting surface, estimating a count on the device, and reviewing/correcting that estimate. It does not identify pills or provide medication advice.

## What it does

- Shows a live back-camera preview, then captures a still photo for review. CameraX requests the largest supported 4:3 capture size when available and uses maximize-quality mode; analysis bounds the decoded image at 2048 pixels on its longest side to limit memory use.
- Requires the phone to be within 5° of flat before capture, using the accelerometer. It meters focus at the center and locks exposure for the capture when supported; if the camera cannot lock, the app continues with auto settings and warns you to inspect the photo.
- Uses a launcher icon cropped from the photo supplied for TrayCount's app icon. This image is included in the APK and is visible wherever the app is installed.
- On the first capture, tries to detect the tray's rectangular outline from local image contrast. The first accepted or manually adjusted boundary is saved on the device.
- On later captures, reuses that saved boundary without running tray detection; only objects inside it are counted. Keep camera framing consistent, and use **Check tray boundary** then recount if the tray position or size changes. The saved region remains fixed until you deliberately adjust and recount.
- When a boundary is saved, a non-adjustable green outline is shown over the live camera preview each time the app opens. It is a framing guide; keep the tray aligned within it before capturing. The preview uses a fit-center view so the guide corresponds to the full captured frame.
- Objects partly crossing the selected boundary can still affect an estimate.
- Saves the accepted tray boundary locally (not the photo).
- Normally processes the captured image in memory and discards it; no photo is uploaded. Use **+ / −** to correct the total. After changing the count, you can optionally check **Save photo + corrected count on this device for future evaluation** and confirm. This stores the photo and corrected total in the app's private storage; examples can be deleted in the app. Count-only examples do not label individual pill locations and do not train a model automatically. No internet permission, analytics, or cloud inference is used.
- Estimates bright regions against a darker background and uses distance peaks to attempt to split some touching regions. It no longer extrapolates counts from foreground area, which can be inflated by glare, shadows, and textured surfaces; disagreements between detected centers and area estimates raise an uncertainty warning. Small green dots show the detected centers; the center marks do not indicate that a tablet was positively identified.
- Ignores bright connected objects cut by the selected area or image edge and warns that framing/boundary may need review, rather than treating a partial object as a complete tablet.
- Shows the estimated total prominently and keeps correction, tray-boundary review, retake, and confirmation controls together on the result screen. The **+ / −** correction and warnings for touching objects, large joined regions, or uncertain backgrounds still require careful review; no warning is evidence that the estimate is accurate.
- Keeps the confirmation only in the current screen/session. Retaking or closing the app discards the captured image.
- Optional corrected examples are stored only on this device to support future evaluation/training work; collecting examples does not train or update an AI model automatically. App data, including these examples, is removed if TrayCount is uninstalled.

## Limitations

The tray finder and counter are simple image-processing heuristics, not trained models or medically validated tools. Automatic tray detection works best when the full rectangular tray is visible and its edges contrast with the surrounding surface. Its confidence score is a heuristic, not a probability of correctness. If detection is uncertain, verify or set the boundary manually. Shadows, glare, patterned surfaces, pills similar in color to the tray, camera angle, touching or overlapping pills, and dense trays can cause missed detections or substantial count errors. The provided V2 benchmark is synthetic and does not establish accuracy on real phone photos. The review warning is also heuristic; no warning is evidence that the estimate is accurate. Inspect the highlighted boundary and every pill, and correct/verify the displayed count yourself. Do not rely on this app for medication dosing or other medical decisions.

## Build and run

1. Install Android Studio with JDK 17 and Android SDK Platform 35.
2. The project uses the included Gradle wrapper, Android Gradle Plugin 8.8.2, and Kotlin 2.0.21. On Windows, run `.\gradlew.bat :app:testDebugUnitTest` for the counting tests and `.\gradlew.bat :app:assembleDebug` to build. On macOS or Linux, use `./gradlew` with the same tasks. Alternatively, open this folder in Android Studio and run the `app` configuration.
3. Install the debug APK on Android 8.0 (API 26) or later and grant camera permission when prompted.

Gradle may require internet access during the initial build to download build dependencies. The installed app itself has no internet permission and counts locally.

## Install a debug APK

Build with `.\gradlew.bat :app:assembleDebug` (Windows) or `./gradlew :app:assembleDebug` (macOS/Linux), then install `app/build/outputs/apk/debug/app-debug.apk`. Alternatively, download the `TrayCount-debug` artifact from a successful GitHub Actions build. This is a debug-signed build for testing; Android may ask you to confirm installation or allow installs from your file manager.
