# Lyd Designer Mobile

A free, open-source, offline-first sewing pattern drafting PWA for Android tablets and styluses. Inspired by precision-oriented sketching workflows, with an original interface.

## Getting started

Open `index.html` directly in Chrome/Firefox on Android or desktop, or serve the directory with `python3 -m http.server 8080` and open http://localhost:8080.

For full offline installation as a PWA, serve the app over HTTPS (or localhost). Use the browser's **Install app / Add to Home Screen** action.

## Current features

- Infinite panning/zooming SVG vector canvas using real centimetre geometry.
- Grid with adjustable spacing and grid/endpoint snapping.
- Pen-friendly tools: Select, Freehand, Line, Rectangle, Polyline, Measurement, Pan.
- Accurate numeric geometry in the inspector; draw exact rectangles and adjust line endpoints.
- Snap-aware live preview and measurement labels.
- Sewing layer presets: Cut, Stitch, Fold, Guides, Notes, with per-layer visibility and locking.
- Seam allowance offsets for rectangles.
- Undo/redo, autosave to localStorage, JSON project import/export, SVG export, and exact physical-size SVG export. Large patterns need an external SVG/PDF tool for calibrated tiling.
- Pointer events, palm/touch distinction, pinch zoom and two-finger pan.

## Architecture

No build system, dependencies, telemetry, account, subscription or server. All design coordinates are stored as centimetres; SVG viewBox is display-only. The app uses a scene list of objects and renders from canonical geometry.

## Notes

This is an initial working editor. It is **not yet production-verified on a physical Android tablet**, and printing large patterns requires an external SVG/PDF layout tool and printer calibration. SVG export uses millimetre dimensions to preserve physical size.

## GitHub Pages hosting

Go to **Settings → Pages**, choose **Deploy from a branch** and select **main / (root)**. Once published over HTTPS, use Android Chrome's **Install app** or **Add to Home Screen**. GitHub Pages is not enabled automatically by this commit.

## Next milestones

- Add bezier curves, darts, notches and pattern-piece labels.
- Add seam allowance on arbitrary closed polygons, with robust corner joins.
- Implement calibrated PDF print pagination and export verification.
- Add stronger history persistence, file-system integration and a formal automated test suite.
- Android usability testing with active stylus/palm rejection and low-latency drawing.
- Accessible editing controls and localization.
