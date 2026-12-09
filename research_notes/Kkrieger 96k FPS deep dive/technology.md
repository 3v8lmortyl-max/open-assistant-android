# .kkrieger (2004): toolchain, content pipeline, runtime engine and size budget

## 1. werkkzeug3: what it is, how operator stacking works, which operator families exist (including the kkrieger game ops), and how a project is exported (.kx)

### Takeaway
.kkrieger was authored in werkkzeug3, Farbrausch/.theprodukkt's node-based demo tool. Content is a graph of typed operators (texture -> material -> mesh -> scene -> world). Each operator is a small C++ function with a parameter block, and an operator's inputs come from where it sits on a 2D "page" (it takes the ops stacked directly above it). The editor's File > Export writes a compact `.kx` operator stream. The player executes that stream at startup, so the shipped file holds the creation recipe rather than finished assets. The surviving `werkkzeug3_kkrieger` branch contains about 198 operators across 11 classes, among them six kkrieger game operators: KKriegerPara, Monster, KKriegerEvents, Respawn, SplashDamage and MonsterFlags.

### Cited Findings

#### Provenance caveats (these apply to every section)
- The public repo says the `werkkzeug3_kkrieger` folder came from an SVN branch called "kkrieger". Its own description is "It's not the actual kkrieger code". The branch includes changes made more than a year after the original release, though it was split off before later work stopped caring about kkrieger compatibility. The authors add that a tree close to the 2004 original would have to be dug out of 2004-era archives. — [fr_public README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- The repo was released in April 2012, and on April 16, 2012 the master branch was changed so it builds with Visual Studio 2010. An "original" tag keeps the unmodified code (with a few bug fixes). The README was updated in October 2014 for Altona2. — [fr_public README](https://github.com/farbrausch/fr_public/blob/master/README.md). Secondary sources disagree on the source-release year (2012 vs 2014). The README settles it: the werkkzeug3/kkrieger code was released in 2012, and 2014 was only an Altona2 update. — [Gamia wiki (via search excerpt)](https://gamia-archive.fandom.com/wiki/.kkrieger); [Geeks3D, Apr 2012](https://www.geeks3d.com/20120415/demoscene-source-code-of-farbrauschs-demo-tools-2001-2011-available/)
- Evidence that the branch's operator list includes post-2004 additions:
  - The branch todo log marks texture op "Bricks" as done in version 3.303, dated "050514" (14 May 2005). "Material 2.0" was done in 3.302. — [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)
  - The history log has a version "3.196 041230" (30 Dec 2004) and an entry for a "breakpoint 2005 version". — [history.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/history.txt)
  - The effect ops "BP06Spirit" and "BP06Jungle" also exist in the branch. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- The HTML help bundled in the repo is for the later commercial ".werkkzeug3 texture edition". Its footer reads "© 2007 .theprodukkt GmbH", so it is a 2007 document, not 2004 documentation. — [help/index.html](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/data/help/index.html), [listofoperators.html](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/data/help/listofoperators.html)
- Network note: in this research session, fgiesen.wordpress.com (ryg's blog) and en.wikipedia.org could not be fetched directly. Claims attributed to them below come from search-result excerpts and are marked "(via search excerpt)".

#### Design and workflow
- Chaos's design document (`concept.txt`, in German) sets the class hierarchy as Texture -> Material -> Mesh -> Scene -> World, plus FXChain -> World.
  - Meshes hold polygon data, a link to their material, and collision cubes.
  - A Scene is a set of "paint jobs": meshes, real-time lights, lightmap lights, or effects such as particle systems.
  - The World holds portals, game entities (monsters, items, doors) and "Specials". Specials are textures, materials, meshes or scenes the game logic needs, such as weapon effects, monster prototypes and the cockpit.
  - World elements are simply added together into a level; the bottom-most World-Add op is the root.
  - Source: [concept.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/concept.txt)
- Operator stacking (2007 help): the texture edition calls its non-destructive editing technique "operator stacking". Inputs are given by placement:
  - The tutorial arranges a Mask op so it "receives the input" of three ops placed above it, left to right.
  - A Store op is stacked under the Mask and given a name ("texture.main") so other ops can link to it.
  - A MatInput op placed below takes the mesh Transform as its left input and a Material 2.0 as its right input.
  - Source: [help/gettingstarted.html](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/data/help/gettingstarted.html), [help/index.html](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/data/help/index.html)
- How operators are defined in code: each entry in the operator table in `werkops.cpp` gives:
  - the name, a numeric ID, and an output class (KC_BITMAP, KC_MESH, KC_SCENE, …);
  - input-count fields;
  - a compact parameter-type string, e.g. "bbbbebbggcc" for Perlin;
  - three handlers: an Edit_* function (parameter UI), an Init_* function, and the executing function (e.g. Bitmap_Perlin, Exec_KKrieger_Monster).
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- Generic graph ops in class KC_ANY: Load, Store, Nop, Unknown, Time, Event, Trigger, Delay, If, SetIf, State, PlaySample, Menu. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)

#### Full operator catalog of the kkrieger branch (from the werkops.cpp table; my count is about 198 entries)
- **KC_BITMAP (32):** Flat, Perlin, Color, Merge, Format, Render Target, GlowRectOld, Dots, Blur, Mask, HSCB, Rotate, Distort, Normals, Light, Bump, Text, Cell, Wavelet, Gradient, Range, RotateMul, Twirl, Sharpen, GlowRect, Import, ColorBalance, Unwrap, Bricks, Bulge, Render, RenderAuto. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **KC_MESH (48):**
  - Primitives and import: Cube, Cylinder, Torus, Sphere, Grid, SingleVert, XSI.
  - Selection: Select All, Select Cube, Select Random, Select Logic, Select Grow, SelectSphere, SelectFace, SelectAngle.
  - Modelling: Subdivide, Transform, TransEx, Crease, UnCrease, Triangulate, Cut, Extrude Normal, Extrude, Displace, Bevel, Perlin, Add, Delete Faces, Multiply, Multiply 2, Bend, Bend 2, Bend Spline, Invert, Set Pivot, UVProject, Center, SmAngle, Color.
  - Recording, collision and lighting: BeginRec, CollCube, AutoColl, Lightmap, MapLight, Light Slot, ShadowEnable, MatLink.
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **KC_SCENE (30):**
  - Game ops: KKriegerPara (0x10), Monster (0x11), KKriegerEvents (0x12), Respawn (0x13), SplashDamage (0x14), MonsterFlags (0x15).
  - Other scene ops: PartEmitter, WalkTheSpline, Scene, Add, Multiply, Transform, Light, MapLight, Particles, Camera, Limb, Walk, Rotate, Forward, Sector, Portal, Physic, ForceLights, Adjust Pass, Apply Spline, Marker, LOD, Ambient, MatHack.
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **KC_MATERIAL (3):** Material (0xd0), Add Material, Material 2.0 (0xd3). — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **KC_IPP (13, image post-processing):** Viewport, Blur, Copy, Crashzoom, Sharpen, Color, Merge, Mask, Layer2D, Select, Rendertarget, HSCB, JPEG. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **KC_EFFECT (15):** Dummy, Print, Particles, PartSystem, Chaos1, Tourque, Stream, ImgLayer, Billboards, ChainLine, aRTifakktory, LineShuffle, BillboardField, BP06Spirit, BP06Jungle. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **KC_SPLINE (4):** Spline, Shaker, PipeSpline, MetaSpline. **KC_DEMO (2):** Demo, Master Camera. **KC_SMESH (1):** BSP. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **KC_MINMESH (37):** a second, later mesh system (genminmesh.cpp) with ops such as MTetra, Kopuli, BakeAnimation, BoneChain, BoneTrain, Pipe, ScaleAnim, RenderAutoMap and Compress. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp). Chaos's notes list moving "bones in GenMinMesh" under later "umbau" (rebuild) phases. — [todo_chaos.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo_chaos.txt)

#### Game-specific operator parameters (from the Edit_KKrieger_* functions)
- **KKriegerPara (player and global rules):**
  - Starting/maximum collectables: Life 100, Armor 10, two free stats called Alpha and Beta, Ammo 0–3 (default 50 each), and possession flags for weapons 0–7.
  - Player physics: gravity 0.01; damping for ground, air, height and camera (0.05 each); stair height 0.55; eye height 2.00; mouse turn/look speed 0.01; side/forward/backward speed 0.005; jump force 0.35; start position.
  - Per weapon: flags "Continuos" and "Reflect", a hit count, and a reload time.
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Monster:**
  - Optic links: Shot effect and Death effect.
  - Behaviour: Rotate, Pos, Speed (0.01), Notice-Radius (16), Wait-Radius (8), Charge-Radius (4), Min-Radius (1), an "immobile" flag, Coll-Size and Coll-Pos, a Kill Switch and a Spawn Switch (0–255).
  - Strength: Life 100, Armor 0, melee hits 10 per 3.0 s, ranged hits 5 per 3.0 s, Ranged Aim 0.5.
  - Other: WalkStyle 0–5, a Step-Spline, Weapon Kind −1..7, and Spawning mode ("when prev. dies", "when machine lives", "this is machine").
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **KKriegerEvents:** a "What" selector (Weapon Shots / Weapon Optic / Weapon Miss / Weapon Hit) plus links to effect subtrees for Weapon 0…7. **Respawn:** Zone 0–15, Position, Direction. **SplashDamage:** Hits 0–990, Range, and "Enable if >= 0". — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)

#### Export (.kx)
- The editor's File menu has an "Export" command that forces the ".kx" extension. It calls `WerkExport::Export(Doc,data)` and then shows "Export ok, size %d bytes!". The exporter has helpers `WerkExport::SkipNops` (drops Nop ops) and `WerkExport::ExportSpline`. — [werkkzeug.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkkzeug.cpp)
- The branch history includes a fix for the "kkrieger exbort" (sic): the bevel operator had to be added to the player. It also mentions the compile defines `sPROJ_DEMO` / `sPROJ_KKRIEGER` and "#ifdefs for kkrieger code in mainplayer". — [history.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/history.txt)
- Size of the editor project files (full editor documents, not the compact export):
  - `kkrieger.k` 2,670,596 bytes; `kkrieger1467_chaos_r.k` 2,643,616 bytes; `kkrieger3383.k` 2,850,792 bytes.
  - These sit under werkkzeug3/data, which the README describes as "Source data for kkrieger".
  - Source: [werkkzeug3/data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3/data), [README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- Credits per the README:
  - Fabian "ryg" Giesen: werkkzeug3, werkkzeug3_kkrieger, kkrunchy, lekktor.
  - Dierk "Chaos" Ohlerich: werkkzeug3, werkkzeug3_kkrieger, lekktor.
  - Thomas "fiver2" Mahlke, Christoph "giZMo" Muetze and Sebastian "Wayfinder" Grillmaier: kkrieger.
  - Tammo "kb" Hinrichs: V2.
  - Dennis "Exoticorn" Ranke: werkkzeug3_kkrieger.
  - Source: [README](https://github.com/farbrausch/fr_public/blob/master/README.md)

### Inferences
- Because an op's inputs come from where it sits on the page, the content is a DAG. Store/Load make named results reusable, so each texture or mesh is built once and linked into many places. This, not storing pixels or vertices, is the core of the size saving.
- The `.kx` export is a serialized operator graph (op IDs plus their compact typed parameter strings). Nop ops are stripped at export. The "bevel operator added to player" fix suggests the player includes only the operator implementations a production needs; that explains why the export and the player build had to agree on which ops exist.
- The 2004 kkrieger most likely used the classic GenMesh (KC_MESH) ops and the original "Material" op. Material 2.0 (3.302), Bricks (May 2005), the MinMesh family, XSI import (planned for a later production, fr-042) and BP06 effects all appear to come after the release.

### Gaps
- The exact operator set of the 2004 build, and the size of kkrieger's real `.kx` export, are not recoverable from these sources. The kkrieger.k files are binary and were not parsed.
- I found no 2004-era documentation of the file format beyond the exporter function names.
- I could not open Chaos's talks or Breakpoint seminar material; none were found via search.

## 2. Procedural textures: generators and filters, text with Windows fonts, resolutions, startup generation time

### Takeaway
Textures are generated on the CPU at load time by werkkzeug3's bitmap operators:
- generators: Flat, Perlin noise, Cell (cellular), Gradient, Dots, Text, GlowRect, Bricks (2005 only);
- filters: Blur, Sharpen, Distort, Twirl, Rotate/RotateMul, Bulge, Range, HSCB, ColorBalance, Mask/Merge, Unwrap;
- lighting and surface ops: Normals (height -> normal map), Bump and Light (baked lighting).

Bitmaps are stored at 16 bits per channel (64 bits per pixel). Sizes are power-of-two from 1 to 2048 per axis. The Text op draws with installed Windows fonts through GDI. I found no measured figure for generation time.

### Cited Findings
- **Pixel format:** class `GenBitmap` stores `sU64 *Data`, i.e. 64 bits per pixel. — [genbitmap.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/genbitmap.hpp)
- ryg explains that the texture generators in RG2, GenThree, Werkkzeug3 and Werkkzeug4 store 16 bits per colour channel but use only 15 of them, to work around limits of the original MMX instruction set. Rounding to 8 bits after every step would cost quality and convenience. — [ryg, "Fast blurs 1" (via search excerpt)](https://fgiesen.wordpress.com/2012/07/30/fast-blurs-1/); same rationale (precision headroom across many stages) in [ryg, "GenThree overview" (via search excerpt)](https://fgiesen.wordpress.com/2012/04/15/genthree-overview/)
- **CPU, not GPU:** per ryg, most of the texture generator was written in late 2002 / early 2003. At that time PS 2.0 hardware was not yet available, and he calls PS 1.x hardware inadequate for texture synthesis. — [ryg, "Debris: Opening the box" (via search excerpt)](https://fgiesen.wordpress.com/2012/02/13/debris-opening-the-box/)
- **Sizes:** the Flat, Perlin and Cell ops offer Width/Height choices of 1, 2, 4, 8, 16, 32, 64, 128, 256, 512, 1024 and 2048. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Perlin:** Frequency, Octaves, Fadeoff, Seed, Mode (norm / abs / sin / abs+sin), Amplify, Gamma. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Cell (cellular/Voronoi-style):** Max (cell count), Min Distance, Seed, Amplify, Gamma, Aspect, flags (inner/outer, cell-color, invert), Cell-Color-Mode, Percentage. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Normals:** Strength, plus Mode 2d / 3d / tangent 2d / tangent 3d, for building normal maps from height maps. **Bump:** light Mode spot / point / directional, Pos, Dir, Outer, Falloff, Amplify, Specular, Power. **Blur:** modes 0–5, separate X/Y blur, Amplify. **Distort:** Strength, border handling off/x/y/both. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Text:**
  - Parameters: Position, Height, Line feed, Width, Center x/y, a "Font Mode" (off or pages 1–7), "Store font in demo" (no/yes), external/internal spacing, Font. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
  - The runtime system layer creates fonts with Win32 `CreateFont` and draws with GDI `ExtTextOut` / `ExtTextOutW`. — [_start.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_start.cpp)
- **Texture-pipeline structure:** Texture feeds Material, which feeds Mesh. Under the animation model, textures always act globally: if several instances animate a texture, the last one wins. — [concept.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/concept.txt)
- **Later work:** in 2007 the group sold the texture generator separately as ".werkkzeug3 texture edition". Its tutorial builds a rusty barrel from Flat + two Perlins + Mask, then makes a normal map and specular map and exports them. — [help/index.html](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/data/help/index.html), [gettingstarted.html](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/data/help/gettingstarted.html). Around 2007 ryg designed "OpenKTG", a clean, orthogonal subset of texture-generation functions. — [README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- **General description:** secondary descriptions say textures and meshes are generated algorithmically from basic elements during loading rather than stored. — [Gamia wiki (via search excerpt)](https://gamia-archive.fandom.com/wiki/.kkrieger)

### Inferences
- The "Store font in demo" option suggests text can be rendered at runtime from a Windows system font (zero bytes in the file) or embedded when needed. That fits the brief's mention of text rendered with Windows fonts.
- 64-bit pixels at up to 2048×2048 means a single bitmap can take 32 MB of CPU memory while being generated. That helps explain the large RAM requirement described in section 7.

### Gaps
- I found no measured texture count, resolutions of kkrieger's actual textures, or per-texture generation time.
- I found no published total load or generation time, from the developers or from measurement.
- I don't know whether the "Wavelet" and "Import" ops (Import uses an embedded PNG loader in the tree) were used in kkrieger. They are probably editor/demo features.

## 3. Procedural meshes and animation: level geometry, enemies and weapons; animation and skinning; collision geometry

### Takeaway
Meshes are built by chains of modelling operators applied to primitives (cube, cylinder, torus, sphere, grid):
- selection, extrude (repeatable, with per-step scale and rotation), subdivide (up to 8 levels), bevel, bend, displace/Perlin, multiply (instancing);
- materials are attached through MatLink/MatInput.

Monsters are animated procedurally rather than with keyframed skinning:
- a "Walk" scene op plans footsteps for up to 8 legs and switches between walk and run;
- "Limb" ops solve two-segment legs;
- in the game, a small particle-and-constraint "body" carries the feet.

Collision geometry comes from mesh ops (CollCube, AutoColl) that emit convex "cells".

### Cited Findings
- **Mesh ops (classic GenMesh):** see the KC_MESH list in section 1. Selected parameters:
  - Subdivide: Alpha (smoothing), Count 1–8.
  - Extrude: modes individual normal / average normal / direction / face normal; scale global or local; selection add/sub/set/set-not; Count; Distance/Dir; Scale; Rotation.
  - Bevel: Elevation, Pull, normal/faces mode.
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Mesh data types:** lekktor's type registry lists the editor/engine mesh types GenMeshVert, GenMeshEdge, GenMeshFace, GenMeshMtrl, GenMeshSilEdge, GenMeshColl, GenMeshCurve, GenMeshMatrix and RecorderProc. — [lekktor/typelist.txt](https://github.com/farbrausch/fr_public/blob/master/lekktor/typelist.txt)
- **Animation model** (from the design doc):
  - Every scene instance gets variables such as TIME, VELOCITY, SCALE, ROTATE and TRANSLATE.
  - The op tree is walked toward the leaves. Animating a "soft" parameter does not mark the op as changed; soft parameters include mesh-recorder parameters and material UV/colour. Animating a "hard" parameter marks the op outdated, and it is fully re-executed on the way back.
  - Re-evaluation stops at class boundaries (Texture→Material, Material→Mesh, Mesh→Scene).
  - Mesh animation must be global; per-instance motion happens only through scene transforms.
  - Per-instance material values (UV-SRT, colours) are stored with the paint jobs, so the same mesh can fade differently in different instances, e.g. explosion hemispheres.
  - Source: [concept.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/concept.txt)
- **Splines and scripting:** spline ops (Spline, Shaker, PipeSpline, MetaSpline) and an "Apply Spline" scene op exist. The editor has a timeline and spline editor (wintimeline.cpp, winspline.cpp) and a script interpreter (script.cpp). — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp), [werkkzeug3_kkrieger tree](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger)
- **Procedural walking, Walk op:**
  - Flags: next leg / best leg / collision.
  - Body rotation: straight, y-axis, xy-axes, xz-axes.
  - Animation helpers: walk cycle, run cycle, long steps, in place.
  - Leg Count 1–8 (default 2); Step Threshold 0.15; "Switch back to Walk" 0.75; "Switch to Run" 1.25; a Step-Spline.
  - Feet Groups 2; Step Length 1.25; Cycle Time 0.5 s; Next Step Time 0.5 s; Step Scan Up/Down 2; positions for Foot 0–7.
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Limb op:** Translate, Plane, Upper Length, Lower Length, flags hang/break and absolute/relative. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **In-game walking:**
  - `KKMonsterWalkMem` is commented "copied from the walk operator". It holds walk/run state, last and next leg, idle, a wall-avoidance "Deviation", and up to 8 foot-contact offsets.
  - `KKriegerBody` has 5 particles that make the feet, 10 constraints that link them, and a dynamic "HitCell" used for hitting the monster.
  - The cpp's step logic tracks animation/state-change phases.
  - Source: [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp), [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- **Planned final polish:** the "Krieger Final" todo assigns Chaos to rework the walk operator settings ("nicer, cleaner legwork", collision slower than legs) and to make movement AI nicer (side-stepping). — [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)
- **Bones:** in this branch, bone and skinning support shows up only in later material:
  - MinMesh ops BoneChain, BoneTrain and BakeAnimation (see the KC_MINMESH list in section 1);
  - `BoneInfos` handling in engine.cpp;
  - Chaos's notes on "real bones" in an XSI loader planned for fr-042.
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp), [engine.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/engine.cpp), [todo_chaos.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo_chaos.txt)
- **Collision geometry:**
  - Mesh op CollCube (0x9c), and AutoColl (0xa7) with parameters: Enlarge; Mode add/sub; "only for shots"; cube/cylinder; "Tesselation (careful!)" 1–255; Output selection. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
  - The design doc says meshes carry collision boxes/cubes alongside polygons. — [concept.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/concept.txt)
  - The game has `KKriegerMesh` and `KKriegerMeshCell` types tying cells to meshes. — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
- **Level structure:** Sector and Portal scene ops. The Portal op links Scene 1, Scene 2 and an "Inbetween" scene, with an X/Y/Z box, a Cost (default 32, range 0–255) and a "Door" value (<0.02 = closed). — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)

### Inferences
- Level architecture, weapons and monsters are most likely primitives pushed through Extrude/Bevel/Subdivide/Bend/Multiply chains. Monsters move by procedurally placing feet (Walk + Limb + particle body) rather than through stored animation data, which saves the bytes keyframes would cost.
- Collision is not taken from the render mesh. Designers create simplified convex volumes alongside each mesh (CollCube/AutoColl), which the game turns into cells (see section 8).

### Gaps
- I found no source that says, mesh by mesh, how kkrieger's specific enemies, weapons and rooms were built. That would need parsing kkrieger.k or the editor.
- Whether the 2004 build used any vertex skinning or morphing is unconfirmed. The evidence points to rigid parts driven by scene transforms plus procedural leg placement.

## 4. Audio: V2 synthesizer architecture, music/SFX storage, Ronan speech, audio size

### Takeaway
All audio comes from Tammo "kb" Hinrichs's V2, a real-time software synthesizer. In the 2004 player it was x86 assembly (synth.asm).
- Per voice: 3 oscillators, 2 filters, 2 envelopes, 2 LFOs, distortion, and a modulation matrix.
- Per channel: effects including distortion, chorus and a compressor.
- Global: reverb, delay, compressor, low/high cut.
- 64-voice polyphony over 16 MIDI channels.

Music is stored as a .v2m file: compact MIDI-like per-channel event streams plus patch data. The kkrieger branch compiles the "Ronan" speech synthesizer into the player, but I could not confirm that kkrieger actually speaks. A kkrieger .v2m in the repo is 27,031 bytes uncompressed.

### Cited Findings
- The README describes V2 as the synthesizer system used for all their intros, kkrieger and debris. — [README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- kb's V2 README says:
  - the synth core in `synth.asm` is fully self-contained;
  - leaving out the speech synthesizer (undefining `RONAN`) and supplying patch data gives a complete synthesizer that turns MIDI notes into waveform data;
  - libv2, the conv2m converter (upgrades old V2M files to the newest synth version) and a tiny player build under VS2010.
  - Source: [v2/README.txt](https://github.com/farbrausch/fr_public/blob/master/v2/README.txt)
- **Assembly original vs C++ port:** `synth.asm` is 174,897 bytes of assembly source. `synth_core.cpp` (83,553 bytes) is a C++ implementation whose header has switches for "Ye olde original V2 bugs you can turn on and off" (e.g. `BUG_V2_FM_RANGE`), i.e. it reproduces the asm synth's quirks. — [v2 tree](https://github.com/farbrausch/fr_public/tree/master/v2), [synth_core.cpp](https://github.com/farbrausch/fr_public/blob/master/v2/synth_core.cpp)
- **Voice architecture** (from synth_core.cpp):
  - Per voice: NOSC = 3 oscillators, NFLT = 2 filters, NENV = 2 envelope generators, NLFO = 2 LFOs.
  - Oscillator modes: off, tri/saw, pulse, sine, noise, FM-sine, aux A, aux B; ring modulation available.
  - Filter modes: bypass, low, band, high, notch, all-pass, Moog low, Moog high. Filter routing: single, serial or parallel. The implementations are V2LRC and V2Moog.
  - LFO shapes: saw, tri, pulse, sine, sample-and-hold.
  - Distortion modes: overdrive, clip, bitcrusher, decimator, or any filter mode.
  - Key sync: none / oscillator / full.
  - A modulation-matrix structure (V2Mod).
  - Source: [synth_core.cpp](https://github.com/farbrausch/fr_public/blob/master/v2/synth_core.cpp)
- **Channel and global effects** (from synth_core.cpp):
  - Each channel has a compressor and an FX-routing choice of "distortion then chorus" or "chorus then distortion".
  - Compressor modes: peak or RMS, mono or stereo.
  - The global synth has reverb, a modulated delay (V2ModDel), a DC filter, a compressor, and low-cut and high-cut filters.
  - There is also a "Boost" stage (V2Boost).
  - POLY = 64 voices; CHANS = 16 channels; MIDI decoding keeps running status.
  - Source: [synth_core.cpp](https://github.com/farbrausch/fr_public/blob/master/v2/synth_core.cpp)
- **Song format (V2M) in the kkrieger player:**
  - `CV2MPlayer` keeps per-channel stream pointers for 16 channels, including a pitch-bend stream and 7 controller streams.
  - When RONAN is defined, it also keeps `speechdata` plus 256 speech-text pointers.
  - The same header contains `#define RONAN` and `V2MPLAYER_SYNC_FUNCTIONS`.
  - Source: [_viruz2.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_viruz2.hpp)
- The kkrieger branch includes `ronan.cpp`, and the V2 tree has a phoneme table (`phonemtab.h`). — [werkkzeug3_kkrieger tree](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger), [v2 tree](https://github.com/farbrausch/fr_public/tree/master/v2)
- `_viruz2.cpp` (the synth glue) opens with `#pragma lekktor(off)`, so the dead-code stripper (section 5) was told not to touch it. — [_viruz2.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_viruz2.cpp)
- **Sizes and SFX:**
  - `werkkzeug3/data/kkrieger6.v2m` is 27,031 bytes. — [werkkzeug3/data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3/data)
  - The engine has a generic "PlaySample" op. The branch todo lists "better 3d sound (partially done)". — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp), [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)

### Inferences
- A .v2m holds note/event data split into per-channel, per-event-type streams (good for entropy coding) plus the patch parameter sets. Waveforms are synthesized in real time, so there are no sample banks. The 27,031-byte raw .v2m would shrink a lot under kkrunchy because event streams are highly repetitive.
- The `_viruz2` naming suggests V2's internal name is "Viruz 2", but this is unconfirmed.

### Gaps
- I found no reliable figure for how many compressed bytes audio takes in the final 97,280-byte file.
- It is unconfirmed whether `kkrieger6.v2m` is the shipped soundtrack.
- It is unconfirmed whether kkrieger uses Ronan speech at runtime. The code path is compiled in, but no source says the game speaks.
- I didn't verify how sound effects are produced, e.g. as V2 notes triggered by game events. ryg's and kb's blog/talk material on this was not reachable.

## 5. Executable size techniques: kkrunchy, lekktor, compiler tricks, size breakdown

### Takeaway
The 97,280-byte final file came from three things:
1. a recipe-style data format (section 1);
2. **kkrunchy**, ryg's executable compressor. In the 2003–2005 era it was LZ with optimal parsing plus arithmetic coding, with an x86-aware preprocessing filter. Its later "k7" successor (about 2006–2008) switched to PAQ-style context mixing.
3. **lekktor**, a source-to-source tool that instruments C++ for code coverage, records what runs during a play-through, and rewrites the source without the unexecuted code. It was created about a week before Breakpoint 2004 because the game would not fit otherwise.

When first playable, the executable was about 120 KB. No authoritative byte-level breakdown (code vs data vs music) was found.

### Cited Findings
- **Final size:** .kkrieger uses 97,280 bytes. The developers claim it would need roughly 200–300 MB if stored conventionally. — [Wikipedia (via search excerpt)](https://en.wikipedia.org/wiki/.kkrieger); [Gamia wiki (via search excerpt)](https://gamia-archive.fandom.com/wiki/.kkrieger)
- **Growth and trimming:** per a 2023 retrospective summarized by GIGAZINE, the executable was 120 KB when kkrieger first became playable, and further optimization brought it under 96 KB. — [GIGAZINE, 5 Sep 2023 (via search excerpt)](https://gigazine.net/gsc_news/en/20230905-kkrieger-96kb-fps/)
- **Lekktor timing:** in a Game Developer interview, lekktor is described as created about one week before the competition, once the team realized it could not both finish the beta and fit in 96k. The released version is called a beta, with code and content cut to fit. — [Game Developer interview "Frugal Fragging with .kkrieger" (via search excerpt)](https://www.gamedeveloper.com/design/interview-frugal-fragging-with-i-kkrieger-i-)
- **Lekktor mechanics, primary source:**
  - The `lekktor/` project (VS project name "dce", i.e. dead-code elimination) is a C++ tokenizer/parser (`scan.cpp`, `parse.cpp`). It writes modified source files stamped "// proceesed by Lekktor".
  - `convert.bat` runs it over the player's modules into a parallel tree `werkkzeug3_lekktor`: genbitmap, genmesh, genmaterial, genoverlay, genscene, geneffect, _start, kdoc, mainplayer, kkriegergame, _types, _viruz2.
  - `diff.bat` runs a "test" pass and then a "post" pass and diffs the two outputs.
  - Source: [lekktor tree](https://github.com/farbrausch/fr_public/tree/master/lekktor), [convert.bat](https://github.com/farbrausch/fr_public/blob/master/lekktor/convert.bat), [diff.bat](https://github.com/farbrausch/fr_public/blob/master/lekktor/diff.bat), [main.cpp](https://github.com/farbrausch/fr_public/blob/master/lekktor/main.cpp)
- **Lekktor type registry and limits:**
  - Lekktor needs a hand-maintained list of type names (`typelist.txt`) so it can tell casts and declarations from expressions. The list includes engine and game types such as KKriegerGame, KKriegerCell, KKriegerMonster, GenMesh and IDirect3DDevice9. — [typelist.txt](https://github.com/farbrausch/fr_public/blob/master/lekktor/typelist.txt)
  - A commenter on ryg's post notes the tool could not simply be re-run months later, because new types first had to be registered. — [ryg, "Metaprogramming for madmen" (via search excerpt)](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/)
  - Its todo file marks pragmas, `case` labels and functions as handled. Still open: an "else trick", `&&`/`||`, and `?:`. — [lekktor/todo.txt](https://github.com/farbrausch/fr_public/blob/master/lekktor/todo.txt)
- **Opt-out pragmas:**
  - Code is protected from removal with `#pragma lekktor(off)` / `#pragma lekktor(on)`. These appear in `_types.cpp`, `kdoc.cpp` and `_viruz2.cpp`.
  - `_types.hpp` disables MSVC warning 4068 ("unknown pragma (for lekktor)").
  - The branch todo still lists "lekktor-brauchbarkeit" (lekktor usability) under "later".
  - Source: [_types.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_types.cpp), [_types.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_types.hpp), [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)
- **Lekktor's best-known side effect:** in kkrieger's opening menu, cursor-down works but cursor-up does not, because the tester never pressed cursor-up in menus during the coverage run. — [ryg, "Metaprogramming for madmen" (via search excerpt)](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/)
- **Unverified claim:** a reader comment reportedly says the lekktor-processed build compressed to under 90k. I could not check this. — [ryg, "Metaprogramming for madmen" (via search excerpt)](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/)
- **kkrunchy versions:**
  - The repo holds `kkrunchy` 0.23alpha ("latest we could find") and `kkrunchy_k7` 0.23a4/asm07 ("most recent version"). — [README](https://github.com/farbrausch/fr_public/blob/master/README.md)
  - The classic kkrunchy banner reads "radical exe packer (c) f. giesen 2003-2005". — [kkrunchy/main.cpp](https://github.com/farbrausch/fr_public/blob/master/kkrunchy/main.cpp)
  - Options: `--good` (default), `--best` (notably slower), `--new` (experimental), and `--refsize <KB>`, which prints the delta to a reference size such as a compo limit. It can load a PDB or .map file and write a "pack ratio analysis". — [kkrunchy/main.cpp](https://github.com/farbrausch/fr_public/blob/master/kkrunchy/main.cpp)
- **Classic kkrunchy algorithm:**
  - `packer.cpp` does LZ matching with hash chains and optimal-parse "pathfinding".
  - It encodes literals, matches and previous-match references with an arithmetic coder and adaptive "Gamma"-style length/offset codes.
  - The pipeline step "preprocessing, filtering & reslicing" is an x86 filter (`dis.cpp`) that splits instruction fields into separate streams.
  - Source: [kkrunchy/packer.cpp](https://github.com/farbrausch/fr_public/blob/master/kkrunchy/packer.cpp), [kkrunchy/main.cpp](https://github.com/farbrausch/fr_public/blob/master/kkrunchy/main.cpp)
  - The author's description: early versions were LZ + arithmetic coding plus a "secret ingredient"; the later 0.23alpha2 is context mixing akin to PAQ and Crinkler, using PAQ7's neural-network mixer with simpler custom models, and decompression is about as slow as compression. — [pouët kkrunchy page (via search excerpt)](https://www.pouet.net/prod.php?which=26088)
  - Per ryg, the x86 preprocessing typically cuts final compressed size by about 20% compared with no preprocessing, and the second-generation (context-mixing) kkrunchy was developed roughly 2006–2008. — [ryg, "x86 code compression in kkrunchy" (via search excerpt)](https://fgiesen.wordpress.com/2011/01/24/x86-code-compression-in-kkrunchy/)
  - A 2008 OpenRCE post likewise describes the latest kkrunchy as neural-network context mixing plus arithmetic coding. — [OpenRCE (via search excerpt)](https://www.openrce.org/forums/posts/783)
- **kkrunchy_k7 build details:** it needs NASM because it compiles the stage-1 depacker as an RDF object and then applies fixups. It has a range coder and an assembly model (`model_asm.asm`). — [kkrunchy_k7/HOW_TO_BUILD.txt](https://github.com/farbrausch/fr_public/blob/master/kkrunchy_k7/HOW_TO_BUILD.txt), [kkrunchy_k7 tree](https://github.com/farbrausch/fr_public/tree/master/kkrunchy_k7)
- **Packer inside werkkzeug:** the kkrieger tree carries its own copies of the packer components: `exepacker.cpp`, `packer.cpp`, `dis.cpp`, `depacker.hpp`, `pdbfile.cpp`. — [werkkzeug3_kkrieger tree](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger)
- **Derivative:** BeRoEXEPacker includes a slightly modified, bug-fixed kkrunchy-derived algorithm called "CTX1". — [BeRoEXEPacker page (via search excerpt)](https://blog.rosseaux.net/page/875fbe6549aa072b5ee0ac9cefff4827/BeRoEXEPacker)

### Inferences
- Timeline: kkrunchy_k7 (2006+) postdates kkrieger, so the April 2004 release must have used a classic LZ + arithmetic-coding kkrunchy with x86 filtering, not context mixing.
- 97,280 bytes is exactly 95 × 1,024. That leaves 1,024 bytes of headroom under a 96 KiB (98,304-byte) limit.
- Lekktor's coverage run was effectively a profile-guided "remove what wasn't executed" pass at C++ source level. Its granularity (functions, `case` labels, but not yet else-branches or short-circuit operators) explains why fragile behaviour such as the missing cursor-up slipped through.
- The PDB/.map-driven "pack ratio analysis" was most likely how the team found which functions cost the most compressed bytes. This is supported by the kkrunchy strings but not by a direct statement.

### Gaps
- I found no authoritative size breakdown of the 97,280 bytes (code vs `.kx` content vs `.v2m` music vs depacker).
- Not found: the exact kkrunchy version and compression ratio used on kkrieger; the compiler and linker flags (e.g. size-optimized MSVC, CRT avoidance, `_DOPE`-style defines); and before/after-lekktor figures from a primary source.
- The "under 90k" lekktor figure comes from an unverified comment.

## 6. Runtime renderer: Direct3D 9, shader paths, per-pixel lighting, normal mapping, specular, stencil shadows, post-processing; comparison with Doom 3

### Takeaway
The player is a Direct3D 9 engine. It refuses to start without pixel-shader hardware and picks a shader tier (ps1.1, ps1.4 or ps2.0) from device caps. Rendering is multi-pass, per light, Doom-3 style:
- a Z/lightmap pre-pass fills depth;
- for each light, a stencil shadow volume (silhouette extracted on the CPU, two-sided stencil when supported) masks a per-pixel bump-mapped lighting pass that is added to the framebuffer;
- textures are then multiplied in;
- specular is accumulated in destination alpha and added with one full-screen quad;
- additive environment and effect passes come last.

Visibility uses portals between sectors.

### Cited Findings
- **Device creation:**
  - Uses `D3DCREATE_HARDWARE_VERTEXPROCESSING` on a HAL device.
  - Device creation aborts if the caps report pixel-shader version 0.0.
  - If PS is present, the engine builds a cube-map normalizer and an attenuation volume texture.
  - Shader level: `sPS_11` for any PS, `sPS_14` for PS ≥ 1.4, `sPS_20` for PS ≥ 2.0.
  - Two-sided stencil support (`D3DSTENCILCAPS_TWOSIDED`) sets `sGPU_TWOSIDESTENCIL`.
  - Source: [_start.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_start.cpp), [_start.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_start.hpp)
- **Shader sources:**
  - `material11` is written as `vs.1.1` / `ps.1.1` assembly.
  - The `material20_*` family (light, tex, vcolor, envi, zfill, "fat") is `vs.2.0` / `ps.2.0`.
  - There is also a render-target manager (`rtmanager.cpp`) and a shader compiler unit (`shadercompile.cpp`).
  - Source: [materials/](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/materials)
- **Render phases (design doc):**
  1. *Lightmap*: draw all meshes sorted by lightmap texture. This fills the Z-buffer and puts something sensible in colour cheaply.
  2. *Prebump*: bump-mapped meshes are drawn for the segment's 3–4 most important lights.
  3. *Light*: per light, fill the stencil buffer by drawing shadow casters, then draw shadow receivers with per-pixel bump lighting, added to the framebuffer.
  4. *Mul*: multiply in textures and detail textures.
  5. *Specular*: a screen-filling quad adds the alpha channel, which holds the specular highlights, to colour.
  6. *Add*: environment maps and other additive effects.
  7. *Extra*: everything outside the light pipeline.
  - The doc says "6 phases" but names 7.
  - Source: [concept.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/concept.txt)
- **Shadow volumes in code:**
  - `engine.cpp` builds per-mesh silhouette-edge data (`EngMesh::SilEdge`, "silhouette extraction edge", plus face planes) and caches shadow volumes (`UpdateShadowCacheJob`).
  - With two-sided stencil, it draws the volume once with inc/dec and double-sided state. Otherwise it draws twice: once incrementing, once decrementing with inverted culling.
  - Mesh op `ShadowEnable` and the material flag "Cast Shadow" control which meshes cast shadows.
  - Source: [engine.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/engine.cpp), [genmesh.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/genmesh.cpp), [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Shader constant layout (ryg's notes):**
  - Vertex shader: c0–c3 model→screen transform, c4 light position (model space), c5 light attenuation, c6 camera position, c7 texture scale, c8–c19 texture transforms, c20 fog.
  - Vertex inputs v3/v4 hold a "compressed tangent-space basis" (packed normal and tangent).
  - Pixel shader constants are either material colours, three light colours (diffuse), or light intensities plus specular parameters.
  - Source: [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)
- **Material op (0xd0) options:**
  - Light flags (Light, Cast Shadow, Texture, Envi) and a Renderpass number.
  - Envi-reflection, specular, specular map, alpha test, env alpha mask/opaque, Spec Power.
  - A Bump texture with tile/clamp and filter options; an unlit/base layer with alpha test, double-sided, invert-cull, fog and Z modes.
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Material 2.0 op (added 2005, v3.302):** flags specular, parallax, smooth light, vertex color, shadows, renorm bump, x2 intensity, specularity map; texture combine ops mul / mul2 / mul4 / add / addsmooth; filtering up to trilinear/anisotropic. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp), [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)
- **Visibility:**
  - Design: the camera's collision box identifies its segment. Visible segments are found by recursing through portals with a flood-fill value starting at 10, where each portal has a "resistance" of 1–10 and the fill stops at 0. Moving meshes and lights are then assigned to segments. — [concept.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/concept.txt)
  - In code, Portal has a "Cost" parameter (default 32) and a door-closed threshold. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Post-processing:**
  - IPP ops include Blur (sizes Large/Medium/Small/Full/Screen; Radius; Amplify; Square/Diamond kernel; "Overbright"; Max Stages), Crashzoom (Steps, Zoom, Amplify, Center), Sharpen, HSCB, Color, Merge, Mask, Rendertarget, JPEG. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
  - The overlay/post module `genoverlay` is among the player modules lekktor processed. — [convert.bat](https://github.com/farbrausch/fr_public/blob/master/lekktor/convert.bat)
- **Planned "Krieger Final" items for ryg:** gamma correction, specular on/off, an error message for wrong hardware, and "ps2.0 autodetect (for specular)". — [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)
- **Later ports:** there is a community "kkrieger for macOS (Metal)" release built from a fork of fr_public; it is not part of the 2004 Windows/D3D9 original. — [pycz2/fr_public release v1.0.0 (via search result)](https://github.com/pycz2/fr_public/releases/tag/v1.0.0). Other community forks update the build for newer Visual Studio. — [steven-schronk/Kkrieger-Werkkzeug3](https://github.com/steven-schronk/Kkrieger-Werkkzeug3), [jaromil/kkrieger-werkkzeug3](https://github.com/jaromil/kkrieger-werkkzeug3)

### Inferences
- **Doom 3 comparison (my own inference):** per-light additive passes, CPU silhouette extraction, stencil shadow volumes with two-sided stencil, a depth pre-pass, and tangent-space normal mapping with specular are the same technique family as id Tech 4 (Doom 3, 2004). kkrieger did this on DX8/DX9-class GPUs with ps1.1/1.4 fallbacks. Storing specular in destination alpha and adding it with one full-screen quad is a typical DX8-era trick.
- **Shader-tier conflict:** the branch's code accepts any PS ≥ 1.1, yet the public requirement is PS 1.3 (section 7). The stated minimum may reflect what was tested or what the ps1.x material path needed in 2004, or the 2004 code may have differed. This is unresolved.

### Gaps
- Not verified: whether shadow volumes use z-pass or z-fail (Carmack's reverse) stencil ops; the exact ps1.4 shader path; and which post effects (glow/bloom) actually appear in kkrieger.
- I found no developer statement comparing kkrieger to Doom 3.

## 7. Resource use: load and generation time, RAM/VRAM after generation, minimum and recommended requirements

### Takeaway
Widely repeated requirements:
- CPU: Pentium 3 / Athlon at 1.5 GHz;
- RAM: 512 MB;
- GPU: Pixel Shader 1.3 or better (GeForce4 Ti / Radeon 8500 class), 128 MB VRAM preferred;
- software: DirectX 9.0b and sound hardware.

Generated content is said to occupy about 300 MB of RAM, and the developers say the game would need 200–300 MB if stored conventionally. I found no measured load-time figure.

### Cited Findings
- **Requirements from forum reposts of the release notes:**
  - 1.5 GHz Pentium 3/Athlon or faster; 512 MB RAM or more.
  - A GPU supporting pixel shaders 1.3, i.e. GeForce4 Ti / Radeon 8500 or better; 128 MB+ VRAM "preferably".
  - DirectX 9.0b; sound hardware.
  - Source: [Guru3D forum thread (via search excerpt)](https://forums.guru3d.com/threads/kkrieger-96k-fps-free-download.139067/); [VideoHelp forum thread (via search excerpt)](https://forum.videohelp.com/threads/161973-kkrieger-a-game-on-a-floppy-disc!)
- **RAM:** footprint said to approach 300 MB, because everything is unpacked into RAM after a long decompression phase. Single secondary source. — [Baidu Baike (via search excerpt)](https://baike.baidu.com/en/item/kkrieger/3531734)
- **Conventional-storage equivalent:** about 200–300 MB per the developers. — [Wikipedia (via search excerpt)](https://en.wikipedia.org/wiki/.kkrieger)
- **Low-end failure report:** a forum user reports that on a 128 MB-RAM PC with no 3D hardware the game crashed at 2% loading. — [search summary of forum threads](https://forum.videohelp.com/threads/161973-kkrieger-a-game-on-a-floppy-disc!)
- **Code confirms hard requirements:** the engine requires pixel-shader-capable hardware and hardware vertex processing. Its "Krieger Final" plan included an error message for wrong hardware. — [_start.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_start.cpp), [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)
- **Loading screen:** the branch history mentions re-enabling Escape in the progress bar "except for kkrieger", i.e. the game shows a generation progress bar that cannot be skipped. — [history.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/history.txt)
- **Release facts:**
  - Placed 1st in the 96k game competition at Breakpoint 2004 (Bingen, Germany, 9–12 April 2004).
  - Released as a beta ("Chapter 1"). Development reportedly began in mid-2002.
  - Some secondary sources say it needs XP compatibility mode on Vista and later.
  - Source: [Wikipedia (via search excerpt)](https://en.wikipedia.org/wiki/.kkrieger); [pouët prod page](https://www.pouet.net/prod.php?which=12036); [MobyGames](https://www.mobygames.com/game/31194/kkrieger-chapter-1/); [Gamia wiki (via search excerpt)](https://gamia-archive.fandom.com/wiki/.kkrieger)

### Inferences
- The ~300 MB RAM figure is plausible given 64-bit-per-pixel working bitmaps (section 2), cached intermediate operator results, and the final textures and meshes, but it is not verified.
- "Minimum" vs "recommended": the sources list a single set of requirements. Only the 128 MB VRAM is described as "preferably".

### Gaps
- Not found: a developer-measured load or generation time, VRAM use after generation, or a primary-source "minimum vs recommended" table. The original release notes and theprodukkt site could not be fetched.
- The PS 1.3 requirement conflicts with the branch code's ≥1.1 check (see section 6). This is unresolved.

## 8. Gameplay code: enemy AI, collision "cells", physics and game events

### Takeaway
`kkriegergame.cpp/.hpp` implements the game:
- **World:** a convex-cell world of up to 32,768 static cells and 512 dynamic cells. Each cell is up to 12 inward-facing planes, in mode ADD (open space), SUB (solid) or ZONE (trigger).
- **Physics:** a particle/constraint system (Verlet-style: current, old and new positions) for the player, monsters and shots.
- **Monsters:** a per-monster state machine (RESPAWN → IDLE → SPAWNED → INRANGE → ACTIVE) driven by distance radii (notice/wait/charge/min), melee and ranged timers, mutual repulsion and wall-avoidance. Spawn machines produce new monsters.
- **Events:** integer "switches" (256), zones, respawn points, and graph-level logic ops (Event, Trigger, Delay, If, State) tie gameplay to scenes and effects.

### Cited Findings
- **Limits:**
  - MAXCELL 0x8000 (32,768); MAXDCELL 0x200 (512); MAXPARTICLE 0x4000 (16,384); MAXCONSTRAINT 0x1000 (4,096).
  - MAXMONSTER 512; MAXSHOT 512; MAXPLANES 12 per cell.
  - 256 switches; 4 ammo kinds; 8 weapon kinds; 16 player stats.
  - Source: [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
- **Cells:**
  - Modes: KCM_ADD, KCM_SUB, KCM_ZONE. Flags: NOTFORPLAYER, ONLYMONSTER, DISABLED and UNCONFIRMED (the last two for dynamic cells).
  - A cell stores planes (normals point inside), 8 world-space vertices, a centre "for hit-reaction", an "only for shot" flag, enter/leave/collided bitmasks per particle kind (for zones), and a respawn counter.
  - Dynamic cells (`KKriegerCellDynamic`) add an inverted movement delta, a "blocked" flag, and original planes/vertices, for moving geometry.
  - Source: [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
- **Ray collision:** results (`KKriegerCollideInfo`) carry the hit plane, position, penetration depth, a radius that "makes the point thicker", a zone mask, flags (is-player, is-monster, collide-with-player/monster) and the dynamic cell hit. — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
- **Physics:**
  - `KKriegerParticle` has Pos, OldPos, NewPos and a "Force" (position delta from a hit). It belongs to an ADD cell, can skip a SUB cell, and carries a dynamic-cell state and constraint list.
  - `KKriegerConstraint` links two particles.
  - Source: [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
  - The Physic scene op exposes collision flags, Monster/Shot kinds, Speed, Scale, RMass, Mass and "Particle Kind" 0–31. — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Monster AI:**
  - States: KMS_RESPAWN, KMS_IDLE ("dead monsters are here too"), KMS_SPAWNED, KMS_INRANGE ("in range, but AI is not activated"), KMS_ACTIVE.
  - Flags: WHENPREVDEAD, WHENMACHINELIVES, MACHINE ("this is a spawn-machine"), IMMOBILE.
  - The monster struct keeps MeleeTimer and RangedTimer and a "MagnetForce" that pushes monsters away from each other.
  - Source: [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
  - Designer-tunable radii and combat values come from the Monster op (section 1). — [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Player:** current/next weapon, use key, weapon cooldown, Life, Armor, Alpha/Beta free stats, Ammo[4], Weapon[8] and per-weapon maximums. **Respawn points:** "Valid" (set by the Respawn op), "Active" (activated by the player), Pos. — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
- **History-log tuning notes:**
  - "monsters have a 1 meter radius"; monster up/down aiming added.
  - Fixed: monsters were hit twice and took double damage; division by zero when monsters share a position; memory leaks in the event system for monsters and shots.
  - Monster/player hit handling rewritten; inactive monsters can now be hit; on respawn all living monsters are reset (position and hits).
  - Key 'm' moved to 'h' in the 3D view because 'm' is a game cheat.
  - Source: [history.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/history.txt)
- **Event and logic ops:**
  - Generic: Time, Event (with "Event Duration" and parameters), Trigger, Delay, If, SetIf, State, PlaySample, Menu.
  - Game-specific: KKriegerEvents maps weapon shots, optics, misses and hits to effect scenes. SplashDamage sets area damage. Respawn defines zones 0–15.
  - Source: [werkops.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkops.cpp)
- **Planned final content:** spawn machines, a full level, monster placement, special effects (shot, hit/miss, monster death, big explosion, spawn effects, player-was-hit) and a "showcase mode". — [todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)

### Inferences
- Collision and AI are data-driven:
  - Designers place convex ADD volumes for walkable space, SUB volumes for obstacles and ZONE volumes for triggers through mesh ops.
  - Monsters are parameter blocks attached to scene subtrees (the mesh, plus Shot/Death effect links).
  - Kill/Spawn "switch" numbers (0–255) are the glue to doors and other events.
  - This keeps game logic code small and generic, and the level-specific data inside the compact operator graph.
- Pos/OldPos/NewPos plus distance constraints point to Verlet integration with constraint relaxation, applied to both character bodies and debris. This is inferred from the field names, not documented.

### Gaps
- No prose description of the AI decision logic beyond state names and parameters was found. Reading the bodies in kkriegergame.cpp in full would be needed.
- The branch includes post-2004 fixes, so the exact 2004 behaviour may differ (e.g. some history-log fixes may postdate the beta).
- I found no source for the shipped level's actual counts of cells, monsters or weapons.
