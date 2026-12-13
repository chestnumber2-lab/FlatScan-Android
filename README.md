# FlatScan

FlatScan is an offline Android scanner for Android 9 (API 28) and later. It turns photos into straightened pages and saves them as JPEG, PNG, or a multi-page PDF. All processing uses the OpenCV libraries bundled with the app.

## Get the APK

Open [Build FlatScan debug APK](https://github.com/chestnumber2-lab/FlatScan-Android/actions/workflows/android.yml), select a successful run and download **FlatScan-debug-APK** under Artifacts. GitHub requires sign-in to download Actions artifacts. Extract the ZIP, then open **FlatScan-debug.apk** on your device. You can also install it with `adb install -r FlatScan-debug.apk`. The archive includes a SHA-256 checksum.

**Already have scans in an older debug build?** Each Actions runner generates its own debug key, so Android may block an in-place upgrade. Download **FlatScan-Preview-APK** from the same run and install **FlatScan-Preview.apk** alongside the original. The two apps have separate private storage. Keep the old app until you have exported your scans. To transfer individual pages, save them as PNG in the old app and import them in order in Preview. Choose **Full**, **Original**, switch off shadow removal, and reset the curve to keep your existing edits. Uninstalling an app deletes its private pages.

## Scan a document

1. Choose **Take photo** for the system camera or **Import from gallery** for an existing local image.
2. Check the four suggested corners. Drag a handle for a magnified view, use **Full** for an uncropped image, or rotate and detect again. Tap **Correct perspective**.
3. Try **Original**, enhanced **Color**, **Gray**, or adaptive **B&W**. Turn off **Remove shadows** for photos, colored stock, or when you want to preserve the original lighting.
4. **Curve** estimates the bow of text lines. Use the two sliders to correct a book page manually. For localized ripples, select **Fine tune** and drag the nine grid points up or down. Return to Filters to see the result without the guides.
5. Tap **Add page** and repeat for other pages. Use the arrows to reorder.
6. Tap **Rotate** under a saved page number, or open a page and tap **Rotate 90° clockwise**. Each tap saves a quarter turn for that page alone. The thumbnail updates and the page stays in the same position. Four turns return it to the original orientation.
7. Tap a page or its menu to save JPEG or PNG. **Export PDF** writes all pages in order with their saved orientations. Export again to include changes made after a previous export.

## Privacy and limits

- The app has no internet permission. The camera and file picker are Android components, and the picker requests local files. No account, external OpenCV Manager, cloud API, or broad storage permission is needed.
- A single working document persists as PNG files in app-private storage with an atomic JSON index. Clearing a document keeps external exports. Unfinished edits can be lost if Android terminates the app.
- Detection runs on capture or import. Canny and Otsu contours provide candidates for the perspective transform. Low contrast or a missing edge may require manual cropping.
- The automatic curve estimator works best on horizontal text. Global bow and the local mesh use one bounded inverse remap. Sharp folds, hidden text, and severe 3D distortion require a new photo. Shadow removal estimates local paper brightness and can lighten dark pictures.
- Decoding honors orientation and limits the long side to 3,000 pixels. Corrected pages are capped at 2,400 pixels. A scaled preview keeps the controls responsive. JPEG exports use quality 94. The streaming PDF writer fits each scan on portrait or landscape A4 paper. These are image PDFs without OCR.

## Build and test

Use JDK 17, Android SDK Platform 35, Build Tools 34.0.0, Gradle 8.9, and Android Gradle Plugin 8.7.3. Set `ANDROID_HOME` to the SDK. The first build downloads dependencies from Google and Maven Central. The scanner itself works offline.

```sh
bash tests/run.sh
gradle :app:assembleDebug :app:assembleAlongside :app:assembleDebugAndroidTest :app:lintDebug
# With an emulator or phone connected
gradle :app:connectedDebugAndroidTest
```

The regular build is written to `app/build/outputs/apk/debug/app-debug.apk`. The side-by-side build is `app/build/outputs/apk/alongside/app-alongside.apk`. On Windows the included `build-apk.bat` can download and checksum Gradle using the installed JDK and SDK. Use `build-apk.bat -Offline` after caching dependencies.

The [workflow](.github/workflows/android.yml) runs on pushes to main and manual dispatch. It runs the Java tests and Android lint, builds the app, checks its signature and permissions, confirms the ARM64 OpenCV library is packaged, and uploads the APK and checksum. The device suite separately exercises native detection, perspective, local flattening, illumination correction, rotation of page two in a five-page document, persistent page order, image codecs, and PDF rendering.

## Implementation

| Files | Purpose |
| --- | --- |
| MainActivity, CropView, MeshView | Camera and picker intents, editing, preview, page management and export |
| ScanEngine, Geometry, CurveModel | OpenCV contours, homography, curve estimation, remapping, shadow removal and filters |
| PageStore, Exporter, RasterPdf | Private page storage, image encoding and streaming PDF generation |
| tests/CoreTest.java, app/src/androidTest | JVM tests and Android instrumentation tests |

The app uses [OpenCV Android 4.12.0](https://central.sonatype.com/artifact/org.opencv/opencv/4.12.0) and [AndroidX Core 1.13.1](https://developer.android.com/jetpack/androidx/releases/core), both under Apache 2.0.
