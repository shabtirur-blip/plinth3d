# Plinth — 3D architectural modeler for Android

Plinth is an original, lightweight push/pull 3D modeler for Android phones and tablets, made for
architecture: house exteriors, interiors, rooms and furniture layouts. It works with touch, and with a
Bluetooth or USB mouse and keyboard.

Plinth is an independent project. It is not affiliated with or endorsed by Trimble or SketchUp, and it
contains no SketchUp code. It exchanges models with SketchUp through open file formats.

## Features

- **Drawing:** Line, Rectangle, Circle, Arc. Faces are created automatically when edges close a loop, and holes are supported.
- **Modeling:** Push/Pull (double-tap repeats the last distance; pushing through a wall cuts an opening), Move/Copy (with `x5` and `/5` arrays), Rotate (15° snaps), Scale, Offset, Eraser, Paint.
- **Inference snapping:** endpoint, midpoint, on edge, on face, axis inference (red/green/blue), and arrow-key axis lock.
- **Exact input:** type values into the measurement box (`2.4`, `300mm`, `10'6"`, `4,3` for rectangles, `12s` for circle sides).
- **Groups and components:** double-tap to edit inside, Explode, and shared component definitions.
- **Organization:** tags/layers, 36 architectural material swatches plus custom colors, Tape Measure, and Dimensions.
- **Views:** Top, Front, Back, Left, Right, Iso, Zoom Extents, perspective/parallel, X-ray, grid.
- **Editing:** Undo/redo, autosave, and the native `.plinth` file format.

## SketchUp and AutoCAD compatibility

| Direction | Format | Notes |
|---|---|---|
| Plinth → SketchUp | **COLLADA .dae** | In SketchUp: File → Import → .dae. Groups/components, colors and meters are kept. |
| SketchUp → Plinth | **COLLADA .dae** | In SketchUp: File → Export → 3D Model → .dae. Use this for furniture (chairs, sofas, beds, decor) from 3D Warehouse. |
| Both directions | OBJ (.zip with .mtl), STL | General 3D exchange. |
| AutoCAD → Plinth | **DXF** (R12–2018) | Plans: each layer becomes a tagged group; walls and rooms become faces ready for push/pull; blocks become components. |
| Plinth → AutoCAD | DXF R12 | Units are millimeters. |

**Not supported directly:** `.skp` and `.dwg` are closed formats. Convert them first:
- `.skp`: export DAE from SketchUp.
- `.dwg`: Save As DXF in AutoCAD, or use the free ODA File Converter.

Imported textures come in as their average color. Image textures are on the roadmap.

### Plan to 3D workflow
1. Open the plan with File → Import (DXF) and pick the drawing units.
2. Double-tap the wall layer group, then push/pull the wall ring up to the wall height (e.g. `3000mm`).
3. Draw door and window rectangles on the walls, then push them through to cut openings.
4. Import furniture as DAE and place it with Move/Rotate.

## Controls

- **Touch:** one finger = active tool (Select tool: drag orbits); two fingers = pan + pinch zoom; three fingers = orbit; long-press = context menu.
- **Mouse:** left = tool; middle-drag = orbit; Shift + middle-drag = pan; wheel = zoom at cursor; right-click = context menu.
- **Keyboard:**

| Key | Action | Key | Action |
|---|---|---|---|
| Space | Select | L | Line |
| R | Rectangle | C | Circle |
| A | Arc | P | Push/Pull |
| M | Move | Q | Rotate |
| S | Scale | F | Offset |
| E | Eraser | B | Paint |
| T | Tape | D | Dimension |
| O | Orbit | H | Pan |
| Shift+Z | Zoom extents | G | Make group |
| Ctrl+Z / Ctrl+Y | Undo / redo | Ctrl+S / Ctrl+O | Save / open |
| Ctrl+A | Select all | Del | Delete |
| Esc | Cancel or exit group | Arrow keys | Lock to an axis while drawing |

  The full list is in Help inside the app.

## Building

Requirements: JDK 17+, Android SDK (platform 34, build-tools 34).

```sh
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

The app is pure Java with OpenGL ES 2.0 and has no third-party libraries. It runs on Android 5.0 (API 21) and up.

The core geometry and file I/O have plain-JVM tests in `devtest/`:

```sh
mkdir -p /tmp/ct && find app/src/main/java -name '*.java' | grep -v -e /ui/ -e SceneRenderer -e MainActivity > /tmp/ct/src.txt
javac -d /tmp/ct @/tmp/ct/src.txt devtest/*.java && java -cp /tmp/ct CoreTest && java -cp /tmp/ct OpsTest && java -cp /tmp/ct IoTest
```

## Roadmap

- Image textures (DAE/OBJ import and export) and a texture-aware paint tool
- Magnifier loupe for precise touch snapping
- Follow Me, Intersect Faces, solid tools
- Saved scenes and section planes
- glTF/GLB import and export
- Performance work for large models (instancing, level of detail)
