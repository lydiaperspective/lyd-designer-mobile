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
- Undo/redo, autosave to localStorage, JSON project import/export, SVG export, and tiled A4 print from browser (using print at 100%).
- Pointer events, palm/touch distinction, pinch zoom and two-finger pan.

## Architecture

No build system, dependencies, telemetry, account, subscription or server. All design coordinates are stored as centimetres; SVG viewBox is display-only. The app uses a scene list of objects and renders from canonical geometry.

## Notes

This is an initial working editor. It is **not yet production-verified on a physical Android tablet**, and the tiled print workflow needs printer calibration. SVG export uses millimetre dimensions to preserve physical size.

## Next milestones

- Add bezier curves, darts, notches and pattern-piece labels.
- Add seam allowance on arbitrary closed polygons, with robust corner joins.
- Implement calibrated PDF print pagination and export verification.
- Add stronger history persistence, file-system integration and a formal automated test suite.
- Android usability testing with active stylus/palm rejection and low-latency drawing.
- Accessible editing controls and localization.
