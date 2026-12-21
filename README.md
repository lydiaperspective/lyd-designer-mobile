# Lyd Designer Mobile

A free, native Android sewing-pattern drafting app in Kotlin and Jetpack Compose. No account, ads, paid brushes, internet permission, or backend. The initial web prototype remains in history at commit 7e82664. MIT licensed.

## Drafting features

- Native Compose canvas with real centimetre coordinates, adjustable 0.1–100 cm graph-paper grid, endpoint/midpoint/intersection snapping, grid alignment, horizontal/vertical constraints and measurement labels.
- Pen (0–100% smoothing, guided turns), line (tap two endpoints or drag), rectangle, polyline, measurement, select/move and pan tools. Two-finger pan/pinch and a pen-only option; active stylus ignores additional finger contacts.
- Type exact rectangle dimensions and line endpoints or length/angle. Cut, stitch, fold, guide and notes layers with visibility and locks.
- Curtain generator takes finished panel width/height plus side, top and bottom allowances. Rectangle seam offsets.
- Undo/redo, local autosave, Android file picker for project JSON, and physical-size SVG export. Print SVG at actual size and verify with a ruler.

This is an initial native implementation. Pressure-sensitive stroke width, arbitrary polygon seam allowances, Bézier curves, text/notches, real-device stylus/palm rejection testing are future work. The native JSON schema is versioned and does not directly read the old web prototype's JSON.

## Precision workflow

- In the Precision panel, choose centimetre grid spacing (including fractional values) and show or hide graph paper independently of snapping. At low zoom, the display coarsens the grid; the status chip shows the visible spacing separately from the actual snap increment.
- Choose **Snap** to quantize endpoints to grid intersections, **Align** to draw parallel to the axes from any start, or **Off** for free drawing. Object snapping independently targets visible endpoints, midpoints and nearby vector intersections, taking priority over grid snapping. For strict grid-only work, turn object snapping off.
- **Line** supports both tapping two endpoints and dragging a single straight vector. **Horizontal / vertical lines** optionally constrains line and polyline directions even with the grid guide off. Exact shape accepts numeric coordinates or length and angle without applying snapping.
- With the Pen tool, Snap or Align makes straight guided strokes by default; enable **Allow guided pen turns** for orthogonal polylines. Set smoothing to 100% for straight vector strokes, or turn grid guidance off for freehand with adjustable smoothing. Measurements are physical centimetres regardless of zoom.

### Editing measurements on the canvas

With measurements visible, tap any outlined centimetre label to type a new value. Line and measurement-tool lengths keep their start point and angle; rectangle width and height resize independently around the top-left corner. Editing a polyline segment moves its shared endpoint and may change an adjacent edge. Separate objects are not automatically linked. Exact numerical edits ignore snapping and participate in undo/redo and autosave.

The **Pen only** toolbar toggle prevents non-stylus drawing; fingers can still pan, pinch and tap measurement labels. **Focus canvas** hides the top bar, right inspector and footer while keeping the left drawing tools available. Tap **Expand** in the left rail (or Android Back) to restore the workspace without switching tools. Panels opens a temporary inspector dialog in focus mode.

### Combined lengths and groups

- Enable **Combined straight lengths** in Precision to display a second, read-only total for touching or overlapping collinear line, rectangle and polyline edges across visible layers. Corners, genuine gaps, freehand curves and measurement tools are excluded; overlapping lengths are counted only once. Individual measurement labels remain editable.
- Choose **Select**, turn on **Multi-select**, and tap the outlines to select several shapes or existing groups. Tap **Group** to join them into one selectable unit. In normal Select mode, tap or drag any member to select or move the whole group. Use **Ungroup**, **Duplicate** or **Delete** in Panels to manage the selection. A group cannot be moved, duplicated, deleted or regrouped while any member is hidden or locked. Groups and settings are saved in project JSON, and undo/redo works for group changes. They are not geometric constraints: editing a member's individual measurement does not resize other members. SVG exports the vector geometry, not editable project-group metadata.

### Letter print patterns and measurement SVGs

Choose **Print pattern (Letter PDF)** in the toolbar or Sewing panel. The export writes real vector PDF pages at 612 × 792 points (portrait) or 792 × 612 points (landscape), with 0.5 in side margins and 0.75 in top/bottom margins. Default overlap is 1 cm. Visible layers print; optional measurement labels and colour are available. PDF page 1 is a 10 cm calibration square and assembly map. Print it at actual size (100%, Letter, single-sided, no fit/shrink or borderless expansion); measure the square horizontally and vertically before printing the remaining pages. Trim the indicated left/top edges at the gray frame, align the matching crosses and tape sheets together. The exported PDF already contains tiles, so do not use a second poster-tiling operation. Printer drivers and physical feed accuracy must be checked with the calibration page.

SVG exports the visible measurement labels in the selected unit and combined lengths if enabled. Both vector formats preserve the physical geometry, independent of the displayed grid, zoom, and unit. PDF export is capped at 400 pattern sheets, plus one calibration page.

### Layer and dimension editing

Use **New layer** to create a named layer with a colour and line style, select it to draw, and edit custom layers with the pencil button. Empty custom layers can be removed. Existing layers, geometry and projects remain compatible. Select cm, mm, in, ft or yd in Precision; all geometry remains stored in centimetres, and changing the display unit never rescales the pattern.

In Select mode, select an individual vector shape and drag a visible corner or endpoint. The opposite rectangle corner stays fixed. Polyline editing moves the shared vertex; groups move as units, not by individual handles.

## Build locally

Open the repository root in Android Studio. Install JDK 17, Android SDK platform 35, build-tools 35.0.0 and Gradle 8.11.1 (AGP 8.9.2), then sync. If you use the CLI, install Gradle 8.11.1 and set ANDROID_HOME:

```sh
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The debug package has a separate .debug suffix. Release application ID: com.lydiaperspective.designer, minimum Android 8.0 (API 26). No wrapper binary is checked in; CI provisions the pinned Gradle version.

## Signed releases via GitHub Actions and Obtainium

**Never commit your private signing keystore or its base64 text, or paste passwords into issues or chat. Base64 is not encryption.** Keep a secure offline backup of your keystore and its passwords. Reuse the same release certificate for each update.

In the repository, go to Settings → Secrets and variables → Actions → New repository secret. Add:

| Name | Value |
|---|---|
| ANDROID_KEYSTORE_BASE64 | Base64 of the entire JKS or PKCS12 keystore file |
| ANDROID_KEYSTORE_PASSWORD | Keystore password |
| ANDROID_KEY_ALIAS | Key entry alias (not the filename) |
| ANDROID_KEY_PASSWORD | Private key password, optional if the same as the keystore password |

On Linux, you can use the GitHub CLI instead (replace the path):

```sh
gh auth login
base64 -w 0 /path/to/release.jks | gh secret set ANDROID_KEYSTORE_BASE64 --repo lydiaperspective/lyd-designer-mobile
gh secret set ANDROID_KEYSTORE_PASSWORD --repo lydiaperspective/lyd-designer-mobile
gh secret set ANDROID_KEY_ALIAS --repo lydiaperspective/lyd-designer-mobile
gh secret set ANDROID_KEY_PASSWORD --repo lydiaperspective/lyd-designer-mobile
```

Each of the last three commands prompts for the value. To find an alias locally, use `keytool -list -keystore /path/to/release.jks` (it prompts for the password). If you already have a base64 text file, pipe it directly into the first secret instead of encoding it again.

### Publish a release

The Android CI workflow runs tests/lint and builds a debug APK as independent parallel jobs on main or PRs, without needing secrets. Once CI succeeds and your repo secrets are set, open Actions → Signed Android release → Run workflow, select main and enter a new version tag (e.g. v0.1.0). The workflow creates the tag and release only after signing succeeds. Alternatively, change release-version.txt on main to a new version to trigger the same verified release without needing to create a tag manually, or push a version tag from Git:

```sh
git switch main
git pull --ff-only
git tag v0.1.0
git push origin v0.1.0
```

The release workflow validates the semantic tag, derives versionName and a monotonically increasing Android versionCode (MAJOR*1000000 + MINOR*1000 + PATCH), runs tests/lint and the signed universal APK build concurrently, verifies the APK signature, and publishes only after both jobs have passed. Different release requests can build concurrently; publication is serialized per version tag to avoid duplicate releases. The GitHub release contains the universal APK and a SHA-256 checksum. Use increasing tags, e.g. v0.1.1, v0.2.0. It never publishes a debug APK and fails if required signing credentials are missing. Releases are not created on ordinary commits; only manual dispatch, a version tag, or an explicit release-version.txt change requests a release.

In Obtainium, add:
https://github.com/lydiaperspective/lyd-designer-mobile

Once the first release is published, Obtainium can find the single APK asset; allow installations from Obtainium when Android prompts. Subsequent APKs must be signed with the same release key and have higher version codes. Do not install the debug variant expecting it to update into release.

## Development roadmap

1. Device testing with active stylus and palm rejection.
2. Editable Bézier curves, polygon closure/offset, notches and pattern text.
3. Additional paper sizes and physical printer calibration.
4. Multiple saved designs, accessibility and larger-pattern performance.
