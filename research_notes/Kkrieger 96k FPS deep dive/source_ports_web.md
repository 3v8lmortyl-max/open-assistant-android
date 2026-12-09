# .kkrieger: the 2012 Farbrausch source release, community ports, the user's Linux AppImage, and what a faithful browser/mobile port needs

Research date: 2026-12-09. Every statement about a project's status is "as of 2026-12-09" unless another date is given. Repository facts come from reading the repositories directly: blobless git clones, file trees, commit logs and README/LICENSE text, plus GitHub's search API. Nothing was built or run. No binaries were downloaded or run, and no game data is reproduced here. The user's AppImage was examined only statically (strings/readelf/nm) at `/tmp/claude-0/s/754998393410/scratchpad/appimage_extract/root`. **Network limits:** news.ycombinator.com, en.wikipedia.org, bugs.webkit.org and github.com HTML pages could not be fetched from this session. Claims from those sites rely on search-result summaries and are marked that way.

## 1. The farbrausch/fr_public repository: release, licences, kkrieger folders, game data, toolchain

### Takeaway
Fabian "ryg" Giesen published fr_public on GitHub on 10–11 April 2012, and other Farbrausch members added to it later. It holds the Farbrausch tools from 2001–2011, licensed folder by folder. The code is BSD-2-Clause (werkkzeug3, werkkzeug3_kkrieger) or public domain (V2, kkrunchy, ktg). The .kkrieger *project data* (the `.k` werkkzeug3 project files, the V2 song and the sound effects) is included under CC-BY 3.0. It is a later development snapshot, not the exact 2004 release. The kkrieger branch is a Visual Studio .NET 2003 / DirectX 9 / NASM project. The authors themselves expected it would probably not build.

### Cited Findings
**Release date and who released it**
- The GitHub repo `farbrausch/fr_public` was created 2012-04-11 (UTC). Its description is "Farbrausch demo tools 2001-2011". It had 3,858 stars on 2026-12-09. — [GitHub search API result for fr_public](https://github.com/farbrausch/fr_public)
- The first commits are dated 2012-04-10 (US Pacific time). All are by "Fabian 'ryg' Giesen": "ktg Initial checkin", "Werkkzeug3 initial checkin", "werkkzeug3_kkrieger Initial checkin", kkrunchy, lekktor, GenThree, RG2, README. Tammo "kb" Hinrichs added V2 on 2012-04-14. "Chaos" added Altona2 on 2014-09-07. The repo has 376 commits. The last one is dated 2017-04-09 (kb, screens4/wz4 changes for Revision 2017). — [fr_public commit history](https://github.com/farbrausch/fr_public/commits/master), [first commit 1829c80](https://github.com/farbrausch/fr_public/commit/1829c80), [last commit 8c8f82c](https://github.com/farbrausch/fr_public/commit/8c8f82c)
- Licence work was finished over 10–13 April 2012. Commits include "Werkkzeug3 kkrieger license" (2012-04-12, [7c6d56c](https://github.com/farbrausch/fr_public/commit/7c6d56c)) and "More licenses finalized: kkrieger, debris" (2012-04-13, [2d2795e](https://github.com/farbrausch/fr_public/commit/2d2795e)). A third-party font was also removed: "Get rid of Nationalyze.ttf, replace with notice" (2012-04-12, [5d5f84b](https://github.com/farbrausch/fr_public/commit/5d5f84b)).
- The README is written in the team's voice. Paraphrased: the dump is deliberately **not** cleaned up, and parts are hard to compile. The unmodified code is kept under the git tag `original`. As of 16 April 2012, `master` was changed to build with Visual Studio 2010. The README footer says "released April 2012" and "updated October 2014 for Altona2". — [fr_public README.md](https://github.com/farbrausch/fr_public/blob/master/README.md); [tag `original`](https://github.com/farbrausch/fr_public/tree/original)
- The README lists contributors. Those it ties to kkrieger or the kkrieger branch: Fabian "ryg" Giesen (werkkzeug3, werkkzeug3_kkrieger, kkrunchy), Sebastian "Wayfinder" Grillmaier (kkrieger), Thomas "fiver2" Mahlke (werkkzeug3, kkrieger), Christoph "giZMo" Muetze (werkkzeug3, kkrieger), Dierk "Chaos" Ohlerich (werkkzeug3, werkkzeug3_kkrieger), Dennis "Exoticorn" Ranke (werkkzeug3_kkrieger), and Tammo "kb" Hinrichs (V2). — [fr_public README.md](https://github.com/farbrausch/fr_public/blob/master/README.md)
- Press coverage in 2012: a Hacker News thread on 15 April 2012 (about 270 points, per a search-result summary of an HN mirror; HN itself was unreachable from this session), a Geeks3D article and a Changelog post. — [HN mirror](https://igor.root.sx/item?id=3843427); [Geeks3D](https://glslhacker.geeks3d.com/?p=8264); [Changelog](https://changelog.com/posts/fr-public-demoscene-tools)

**Licence terms (paraphrased; no licence text copied)**
- Repo-wide statement: everything is either BSD-licensed or put in the public domain, as stated per project. The authors add that they see no reason to stop people who want to use it. — [fr_public README.md](https://github.com/farbrausch/fr_public/blob/master/README.md)
- `werkkzeug3/LICENSE.txt` and `werkkzeug3_kkrieger/LICENSE.txt` are the standard 2-clause BSD licence. The copyright is "2002-2012" and names Dierk Ohlerich, Fabian Giesen, Thomas Mahlke, Christoph Muetze, Tammo Hinrichs and Bastian Zuehlke. The two conditions are: keep the notice in source redistributions, and reproduce it in the documentation of binary redistributions. A no-warranty disclaimer follows. — [werkkzeug3_kkrieger/LICENSE.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/LICENSE.txt); [werkkzeug3/LICENSE.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/LICENSE.txt)
- `v2/LICENSE.txt`: Tammo "kb" Hinrichs (code written 2000–2008) puts into the public domain the code in `v2/` and in its subfolders `bin`, `conv2m`, `in_v2m`, `libv2`, `tinyplayer` and `tool`. Other V2 subfolders have their own LICENSE files, which were not read: `v2/appearances`, `v2/v2m`, `v2/vsti`, `v2/bin/lib`. — [v2/LICENSE.txt](https://github.com/farbrausch/fr_public/blob/master/v2/LICENSE.txt)
- `kkrunchy/LICENSE` and `kkrunchy_k7/LICENSE`: ryg puts the kkrunchy code (written 2003–2007) into the public domain. — [kkrunchy/LICENSE](https://github.com/farbrausch/fr_public/blob/master/kkrunchy/LICENSE); [kkrunchy_k7/LICENSE](https://github.com/farbrausch/fr_public/blob/master/kkrunchy_k7/LICENSE)
- `ktg` (OpenKTG) is public domain, per the commit "ktg: Licensed as PD" on 2012-04-10. — [commit b04d9b5](https://github.com/farbrausch/fr_public/commit/b04d9b5)
- **Data exception:** `werkkzeug3/data/LICENSE` says the folder holds the project file, music and sound effects for .kkrieger, plus several demo and test projects. All of them are released under **CC-BY 3.0**. — [werkkzeug3/data/LICENSE](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/data/LICENSE)
- Other per-folder licence files exist and were not read: `werkkzeug3/data/debris/LICENSE`, `werkkzeug3/data/theta/LICENSE`, `RG2/*/LICENSE`, `genthree/data/LICENSE`, `altona_wz4/LICENSE.txt`, `Altona2/LICENSE.txt` and `lekktor/LICENSE.txt`. The README also notes that altona_wz4 and altona2 include Sean Barrett's stb libraries. — [fr_public tree](https://github.com/farbrausch/fr_public); [README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- `werkkzeug3_kkrieger/` also ships prebuilt third-party Ogg libraries (`_ogg1d.lib`, `_ogg1r.lib`, `_ogg2d.lib`, `_ogg2r.lib`). No licence file for them was found in that folder. — [werkkzeug3_kkrieger tree](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger)

**Folders that relate to .kkrieger**
- The README's directory map: `werkkzeug3/` (tool used for many demos/intros; its `data/` holds "source data for kkrieger"), `werkkzeug3_kkrieger/` ("kkrieger branch"), `v2/` (used for all intros, kkrieger and debris), `kkrunchy/` (0.23alpha) and `kkrunchy_k7/` (0.23a4/asm07). — [README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- The README stresses that `werkkzeug3_kkrieger` comes from an SVN branch named "kkrieger". It is **not the actual kkrieger code**: it includes changes made more than a year after release, though it was branched before the team stopped caring about kkrieger compatibility. The README says it has a better chance of building the game than the main tree, but both are unlikely to work. It adds that a close-to-original 2004 tree "should be possible to dig up". — [README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- Player sources exist in both trees, for example `werkkzeug3_kkrieger/player_kkrieger/` (`kkrieger_main.cpp`, `kkrieger_config.hpp`, `kkrieger_oplist.cpp`, `kkrieger_data.asm`, `player_kkrieger.vcproj`) and `werkkzeug3/player_kkrieger/` (with VS2010 `.vcxproj`). There is also game code (`kkriegergame.cpp/hpp`), the V2 wrapper (`_viruz2.cpp`, `_viruz2a.asm`), a `ronan.cpp` speech synth, `shadercodegen.cpp`, `materials/` and generators (`genbitmap`, `genmesh`, `genscene`, ...). — [werkkzeug3_kkrieger tree](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger)
- Farbrausch's own mobile experiment is in the kkrieger branch: `player_mobile/` (software engine `engine_soft.cpp`, eMbedded Visual C++ `.vcp/.vcw` project files, `start_mobile.cpp` includes the Pocket PC GAPI header `gx.h`, integer-math config) and `wz_mobile/`. The README calls Werkkzeug Mobile something that "never got used for anything". — [player_mobile/start_mobile.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/player_mobile/start_mobile.cpp); [README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- `werkkzeug3_kkrieger/history.txt` records an early OpenGL path that was dropped: it notes the "opengl port" was removed because, without a render-state interface, it was not worth much. — [history.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/history.txt)

**Is the actual game content included?**
- Yes, as *editable project data*. `werkkzeug3/data/` contains `kkrieger.k`, `kkrieger1467_chaos_r.k`, `kkrieger3383.k` (werkkzeug3 projects), `kkrieger6.v2m` (V2 song) and `effekkte_optimized.vfx` (sound effects). `werkkzeug3_kkrieger/data/` holds byte-identical copies (same git blob IDs), one **exported** player file `kkrieger3383.kx` (125,145 bytes) and the shader sources (`light20.psh/vsh`, `material11.psfr/vsfr`). — [werkkzeug3/data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3/data); [werkkzeug3_kkrieger/data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- `werkkzeug3_kkrieger/data/` has no licence file of its own. One porting-notes repo recommends treating its `.kx` as CC-BY, since it is a copy or export of the licensed data. — [reiqwazaaa/.kkrieger-js-port-notes](https://github.com/reiqwazaaa/.kkrieger-js-port-notes)
- The 2004 release data (the operator graph stored inside `pno0001.exe`) is **not** in fr_public as a separate file. Port authors describe it as an *earlier* werkkzeug3 export format than the published loader reads. They also say `kkrieger3383.kx` is an unfinished development snapshot that behaves differently: its game view renders white in one web port, and the level is darker than the release in another. — [kznsq/kkrieger-web web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md); [MasonDye/kkrieger-wasm wasm/README.md](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/README.md)

**Toolchain needed**
- `werkkzeug3_kkrieger/wz3projects.sln` uses "Format Version 8.00" and `player_kkrieger.vcproj` uses `Version="7.10"`, i.e. **Visual Studio .NET 2003** project formats. The `.asm` files build with a `nasmw -f win32` custom step (NASM for Windows). The player links `dinput.lib`, `dxguid.lib` and `winmm.lib`. `_start.cpp` includes `d3d9.h` and `dinput.h`, so a **DirectX 9 SDK** is needed. — [wz3projects.sln](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/wz3projects.sln); [player_kkrieger.vcproj](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/player_kkrieger/player_kkrieger.vcproj); [_start.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_start.cpp)
- The main `werkkzeug3/` tree was converted to **Visual Studio 2010** ("Format Version 11.00", MSBuild `ToolsVersion="4.0"` `.vcxproj` files). This matches the README's 16 April 2012 note. — [werkkzeug3/wz3projects.sln](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/wz3projects.sln); [werkkzeug3/player_kkrieger/player_kkrieger.vcxproj](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/player_kkrieger/player_kkrieger.vcxproj)
- A community copy (steven-schronk, Jan–Feb 2023) says the kkrieger tree builds "without much fuss" on **Visual Studio 2022 Community** with YASM added to PATH. jaromil/kkrieger-werkkzeug3 (created 2023-12-10, 363 stars on 2026-12-09) is a copy of that history. — [steven-schronk/Kkrieger-Werkkzeug3](https://github.com/steven-schronk/Kkrieger-Werkkzeug3); [jaromil/kkrieger-werkkzeug3](https://github.com/jaromil/kkrieger-werkkzeug3)
- Users still report build and run trouble on the issue tracker. Issue #102 (2022) is about compiling W3 with VS2010. In #103 (2022) `player_kkrieger` compiles but loads nothing. In #109 (2026-09-21, open) a user plays `kkrieger3383.kx` in a self-built `player_kkrieger.exe` and gets music but no sound effects, and asks whether `sINTRO=1` is the cause. — [issue #109](https://github.com/farbrausch/fr_public/issues/109); [issue #103](https://github.com/farbrausch/fr_public/issues/103); [issue #102](https://github.com/farbrausch/fr_public/issues/102)
- Issue #88 (2014) asked the authors to relicense werkkzeug under MIT and was closed on 2017-04-28. Its comments could not be read from this session, so the authors' answer is unknown. — [issue #88](https://github.com/farbrausch/fr_public/issues/88)

### Inferences
- In practice the release gives a port **three** things: (1) BSD code for the engine, generators and player; (2) public-domain V2 synth, kkrunchy and ktg; (3) CC-BY 3.0 project data for a *development* version of the game. It does not include a buildable copy of the exact 2004 game. That gap is why the serious 2026 ports reverse-engineer the 2004 executable (see §3).
- The Ogg `.lib` files and the removed font show that third-party pieces were handled ad hoc. A port that redistributes the whole folder should check those parts separately.

### Gaps
- The text of `werkkzeug3/data/debris/LICENSE`, `theta/LICENSE` and the V2 subfolder licences was not reviewed. They are not needed for kkrieger.
- No blog post or other statement by ryg about the release could be retrieved. His blog was not reachable through search, and HN was blocked, so the README is the only first-party statement used here.
- The answer to issue #88 (MIT relicensing) is unknown.

## 2. Legal status of the game itself (content, name) versus the code

### Takeaway
The content has two layers. **Development project data** in fr_public (the `.k` projects, `kkrieger6.v2m`, the sound effects) is explicitly CC-BY 3.0. Modified versions and ports are allowed with attribution. The **2004 release** (`pno0001.exe`, ".kkrieger chapter I – beta") is freeware under its own readme. The readme allows spreading the archive unmodified, free of charge, with credit to .theprodukkt. It grants nothing about modifying the release or extracting its data. No source was found on the ".kkrieger" name as a trademark.

### Cited Findings
- fr_public's code licences (BSD-2 / public domain) cover code only. The kkrieger project file, music and sound effects are put under CC-BY 3.0 by a separate LICENSE file in `werkkzeug3/data`. — [werkkzeug3/data/LICENSE](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/data/LICENSE)
- The original 2004 readme ("chapter I – Beta Version, released at breakpoint 2004") says in its disclaimer section that .kkrieger is freeware. Spreading the archive in its original, unmodified form is allowed if no fee is charged for .kkrieger itself. Linking, magazine cover-disc inclusion and public presentation are explicitly welcomed. Proper credit to .theprodukkt is required. — [original readme.txt, as mirrored unmodified in kznsq/kkrieger-web](https://github.com/kznsq/kkrieger-web/blob/main/web/original/readme.txt)
- The same readme promises an uncut "final" version with more content. No final version is known; the README calls the published code a later branch. — [original readme.txt](https://github.com/kznsq/kkrieger-web/blob/main/web/original/readme.txt)
- Port authors read these terms differently. kznsq/kkrieger-web ships the unmodified `pno0001.exe` plus readme in `web/original/`. It unpacks the exe in the browser at runtime and keeps the release files separate from the WebAssembly, "as the release's terms ask". — [kznsq/kkrieger-web web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md)
- smhgzll/kkrieger-linux commits more: the original exe, an unpacked exe, Ghidra decompiler output of all 573 functions, and the extracted 2004 game data (`pno0001_release.kx`). Its licence file adds a 2026 copyright for the port to the Farbrausch BSD notice. — [smhgzll/kkrieger-linux README](https://github.com/smhgzll/kkrieger-linux)
- MasonDye/kkrieger-wasm commits the unpacked and converted beta data (`kkrieger_beta.kx`, `kkrieger_beta_conv.kx`). Its credits section lists only "BSD license or public domain" and does not mention CC-BY or the beta's own terms. — [MasonDye/kkrieger-wasm README](https://github.com/MasonDye/kkrieger-wasm)
- Sanvirtus/KkriegerNet says it uses `kkrieger.k`, `kkrieger6.v2m` and `effekkte_optimized.vfx` unchanged "from the original release". Those files are in fact the fr_public development data, not the 2004 release. — [Sanvirtus/KkriegerNet README](https://github.com/Sanvirtus/KkriegerNet); [fr_public README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- One porting-notes repo sums up the obligations this way: BSD-2 for the engine (keep the notice), public domain for ktg and V2 (none), CC-BY 3.0 for the data (credit the authors). — [reiqwazaaa/.kkrieger-js-port-notes](https://github.com/reiqwazaaa/.kkrieger-js-port-notes)

### Inferences
- **Lowest-risk legal basis for a browser or mobile port:** the BSD engine code plus the CC-BY development data from fr_public, with the BSD notice and CC-BY attribution shown in the app (e.g., an About screen). Modifying, re-exporting or "baking" that data is allowed under CC-BY 3.0.
- **The exact 2004 experience** needs the beta's own data. Its readme permits only unmodified redistribution. Loading the user-supplied or unmodified `pno0001.exe` at runtime (as kznsq does) stays closest to those terms. Committing extracted or converted release data, decompiled code or an unpacked exe (as some 2026 ports do) goes beyond what the readme grants. It may be tolerated, but there is no explicit permission. This is an assessment, not legal advice.
- The **name ".kkrieger"** and .theprodukkt/Farbrausch branding: no licence grants trademark-type rights, and none were found. Ports conventionally say "unofficial, not endorsed", and KkriegerNet does so explicitly.
- The user's AppImage (§4) bundles BSD code, CC-BY-derived data and OFL fonts but has **no licence or notice files** (static file listing). BSD clause 2 requires the notice in the documentation or materials of binary redistributions. CC-BY requires attribution. Redistributing it as-is would therefore be a compliance gap.

### Gaps
- No statement from .theprodukkt/Farbrausch after 2012 about ports, extracted release data, or use of the name was found. The fr_public issue comments, HN and pouet could not be read from this session.
- Whether CC-BY 3.0 was meant to cover the 2004 release data too, not only the published development snapshots, is not addressed by any source found.

## 3. Community ports and builds (Linux, Wine, macOS, 64-bit, web, Android/console)

### Takeaway
Until 2026 the practical options were Wine/Proton running the original exe, and the authors' Windows sources. Between September and November 2026 a burst of open-source ports appeared on GitHub. The burst includes **two browser ports that the authors describe as playable** (kznsq/kkrieger-web, MasonDye/kkrieger-wasm; WebAssembly + WebGL2 + Web Audio). It also includes a reverse-engineered **32-bit Linux** port (smhgzll/kkrieger-linux; OpenGL 4.5/Vulkan/DXVK, packed to 95 KB), a **macOS** SDL2/OpenGL port, a C#/.NET port and a Rust rewrite. No Android or game-console port was found. Several of these repos are single-commit drops. At least one is explicitly AI-written and another shows signs of AI-assisted authoring. None of these ports was run for this report, so every completeness claim below is the author's own.

### Cited Findings
**Wine / Proton (running the original exe)**
- A Lutris installer runs the 2004 beta (`kkrieger-beta.zip` from scene.org) under Wine with DXVK disabled. — [Lutris installer](https://lutris.net/games/install/27534/view) (per search-result summary)
- A Gamers on Linux guide (PlayOnLinux + Wine 3.0) reports that the game ran well. Fullscreen may need the desktop set to 1024×768 or 800×600. — [Gamers on Linux guide](https://www.gamersonlinux.com/forum/threads/kkrieger-guide.2609/) (per search-result summary)
- Two port authors used Wine or Proton as the reference renderer. smhgzll compared the original under Proton frame by frame. MasonDye recorded original frames under Wine and matched them stage by stage. — [smhgzll/kkrieger-linux](https://github.com/smhgzll/kkrieger-linux); [MasonDye/kkrieger-wasm](https://github.com/MasonDye/kkrieger-wasm)
- An Arch AUR package named `kkrieger` exists (version 0.1-4, "Tiny first person shooter"). How it is packaged was not verified; it is probably a Wine wrapper. — [AUR kkrieger](https://aur.archlinux.org/packages/kkrieger)
- A separate approach for D3D9-era games in general: onpe5679/boxedwine-d3d9web (created 2026-11-05) is a BoxedWine fork with a D3D9-to-WebGL2 bridge for running 2000s Direct3D 9 Windows games in the browser (source only). — [onpe5679/boxedwine-d3d9web](https://github.com/onpe5679/boxedwine-d3d9web)

**Browser ports**
- **kznsq/kkrieger-web.** Commits run 2026-10-14 to 2026-10-22 (8 commits). The README lists a GitHub Pages build at kznsq.github.io/kkrieger-web; it was not checked live from this session. — [repo](https://github.com/kznsq/kkrieger-web); [web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md)
  - Toolchain: Clang targeting WebAssembly directly (not Emscripten), with a minimal C library in `libc/`.
  - Runtime: everything runs in a **Web Worker** that draws into an **OffscreenCanvas**. A JS **WebGL2** backend includes a translator from D3D9 shader *bytecode* to GLSL. The engine generates vs_1_1 and ps_1_1–ps_1_4 bytecode at load time, and the backend translates it.
  - Game data: it loads the unmodified 2004 `pno0001.exe`, unpacks kkrunchy with a C++ port of the stub decoder, and converts the 2004 operator data to the published layouts.
  - Game logic: rebuilt from 2004 machine code. This covers Verlet particle bodies, collision rays, shots and monster walking. The published code's collision does not work.
  - Sound: the **V2 synth** was patched to match the 2004 build, including the Ronan "lisa" speech channel. Music is rendered ahead in the worker and played by an **AudioWorklet**.
  - Platform fixes: x86 assumptions removed, namely MMX/x87 inline asm, parameter adjacency on the stack, and the 0x143f float-rounding control word.
  - Load time: 8–15 s of generation.
  - Known gaps: a grey haze in the intro, the `?kx` development data renders white, and some bitmap operators differ by one step.
- **MasonDye/kkrieger-wasm.** History starts from the steven-schronk/jaromil copies; the port commits are dated 2026-09-25 and the repo was last updated 2026-11-16. The README lists a Pages build at masondye.github.io/kkrieger-wasm; it was not checked live. — [repo](https://github.com/MasonDye/kkrieger-wasm); [wasm/README.md](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/README.md); [wasm/build.sh](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/build.sh)
  - Toolchain: **Emscripten** with SDL2, WebGL2 and Web Audio. D3D shader bytecode becomes GLSL ES 3.00 through a vendored **MojoShader** (zlib licence).
  - Game data: the Breakpoint 2004 beta data is unpacked from the exe and converted with Python tools.
  - Renderer: a **reconstructed 2004 renderer**, rebuilt from the beta exe and an apitrace of it: four lights per frame, a half-resolution shadow mask, one four-light pass per mesh, and the 2004 blend table.
  - Link flags: `-sMIN_WEBGL_VERSION=2 -sFULL_ES3=1 -sALLOW_MEMORY_GROWTH=1 -sINITIAL_MEMORY=536870912 -sASYNCIFY=1`.
  - Release output: about 1.30 MB of wasm, 216 KB of JS and 250 KB of data.
  - Known issues: the level is darker than videos of the release; pointer lock is untested in headless Chromium; loading is slow in hidden tabs. A stencil-shadow bug, caused by the EQUAL compare being mapped to LEQUAL, was fixed on 2026-09-26.
- **reiqwazaaa/.kkrieger-js-port-notes** (2026-10-30). Reconnaissance only, with no port. It documents the `kkrieger3383.kx` layout: V2M song first, then VFX0 sound effects, BPM 89, 5,174 operators, 23 splines, 78 classes. It also breaks down operator counts by type. — [repo](https://github.com/reiqwazaaa/.kkrieger-js-port-notes)
- No other kkrieger WebAssembly or WebGL build turned up in web search. Search results mostly returned unrelated wasm ports such as Doom 3 and Warzone 2100. — [web search results, e.g. InfoQ Doom 3 wasm](https://www.infoq.com/news/2019/07/doom3-web-assembly-port)

**Linux / 64-bit / macOS / other native**
- **smhgzll/kkrieger-linux.** One commit, dated 2026-11-21; GitHub shows it updated 2026-11-22. — [repo README](https://github.com/smhgzll/kkrieger-linux)
  - Method: it unpacks the kkrunchy-packed `pno0001.exe` by running the original stub in a 32-bit Linux process with single-stepping. Headless Ghidra then decompiles 573 functions. The missing 2004 code is "recovered" from the binary, mainly particle physics and monster AI.
  - Target: native **32-bit i386** Linux, in three versions. The OpenGL 4.5 core version has its own renderer and 62 minified GLSL shaders. The Vulkan 1.3 version uses SPIR-V. The DXVK version uses DXVK-native and keeps the engine's original D3D9 code.
  - Sound: SDL3, plus the V2 synth assembled from its original assembly source.
  - Verification: 3,634 generated textures and meshes are hashed, and screenshots are compared with the original under Proton.
  - Size: repacked with a kkrunchy_k7-derived packer to **95,088 bytes** for the OpenGL version, versus the original's 97,280.
- **varrtto/kkrieger** — native **macOS** port. One commit, dated 2026-10-15. — [repo README](https://github.com/varrtto/kkrieger)
  - Approach: the fr_public player plus an exported `data/kkrieger.kx`, with Win32/D3D9 replaced by **SDL2 + OpenGL 3.2** and a D3D shader shim (`src/port/d3dshader.cpp`).
  - Status: the README calls the renderer an OpenGL stand-in, "not pixel-accurate SM 1.4". The README text also contains leftover output from an AI coding tool.
- **Sanvirtus/KkriegerNet** — C#/**.NET 10** port of kkrieger and werkkzeug3. One commit, dated 2026-10-21. — [repo README](https://github.com/Sanvirtus/KkriegerNet)
  - Features: a Veldrid renderer (Direct3D 11/Vulkan/OpenGL) with z-fail stencil shadows, a level editor that writes `.k` files byte for byte, SDL2 audio from a V2 port, and 12 UI languages.
  - Authorship: the README says it was written by Claude (Anthropic) in Claude Code for the repo owner. It is not endorsed by Farbrausch. It follows the later `werkkzeug3_kkrieger` branch.
- **fentz26/kkrieger-oxide** — **Rust** rewrite with 387 commits between 2026-11-14 and 2026-11-20. — [PORT_STATUS.md](https://github.com/fentz26/kkrieger-oxide/blob/main/PORT_STATUS.md)
  - Data: it runs the unchanged development project, `kkrieger3383.kx`.
  - Sound: native macOS audio from a Rust V2/Ronan synth.
  - Status: its own status file says that complete fidelity and a full playthrough "remain unverified".
- **blueboar2/kkrieger-rework** (Oct 2026). Work in progress; so far it has reverse-engineered the kkrunchy unpacker in Python. — [repo](https://github.com/blueboar2/kkrieger-rework)
- **steven-schronk/Kkrieger-Werkkzeug3** (2023, Windows VS2022 build) and its copy **jaromil/kkrieger-werkkzeug3**: Windows rebuilds of the fr_public tree, not ports. — [steven-schronk](https://github.com/steven-schronk/Kkrieger-Werkkzeug3); [jaromil](https://github.com/jaromil/kkrieger-werkkzeug3)
- Related V2 audio ports: **jgilje/v2m-player** (2016, "Farbrausch V2M player"), and **spheenik/v2redux** (2026-06-20), which describes itself as a deterministic C++ port of V2 that is "bit-exact against the original engines". — [jgilje/v2m-player](https://github.com/jgilje/v2m-player); [spheenik/v2redux](https://github.com/spheenik/v2redux)
- fr_public's Altona/Werkkzeug4 framework (not kkrieger) has Linux bootstrap support (`altona_wz4/altona/doc/readme_linux.txt`). Issues #37 (2012) and #94 (2017) discuss Linux builds of it. — [issue #37](https://github.com/farbrausch/fr_public/issues/37); [issue #94](https://github.com/farbrausch/fr_public/issues/94)

**Android / consoles**
- GitHub repository search on 2026-12-09 found no kkrieger Android, iOS or console port. Queries were "kkrieger", "kkrieger android", "kkrieger port", "kkrieger emscripten", "werkkzeug linux" and similar. — [GitHub search (gh search repos)](https://github.com/search?q=kkrieger&type=repositories)
- Farbrausch's own handheld experiment was a Pocket PC/GAPI software-rendered "werkkzeug mobile" player in the kkrieger branch, never used for a release (§1). — [player_mobile](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/player_mobile)

### Inferences
- Two different porting strategies exist:
  - (A) **Run the 2004 data and reconstruct the 2004 logic, renderer and synth from the binary.** kznsq, MasonDye and smhgzll do this. It is the only route to "faithful", and it carries the licensing grey area of §2.
  - (B) **Run the published development snapshot through the published player.** varrtto, KkriegerNet, kkrieger-oxide and probably the user's AppImage do this. It is legally clean through CC-BY, but by the authors' own accounts it differs in visible ways from 2004 (collision, lighting, sounds).
- The cluster of ports between September and November 2026, mostly single-commit repos, several AI-assisted and with zero or few stars, means their quality claims need hands-on checking before anyone relies on them.

### Gaps
- The live GitHub Pages builds (kznsq, MasonDye) were not opened. Whether they run on phones is unknown; neither README claims mobile support.
- Older non-GitHub ports (pouet or demozoo threads, any 2005–2011 attempts) could not be checked because pouet, demozoo and HN were unreachable or not indexed by the search tool.
- No WineHQ AppDB rating was found.

## 4. Origin of the user's AppImage, and what "fr-044: patient zero" is

### Takeaway
**The AppImage's origin could not be confirmed.** No public repository found on 2026-12-09 matches its distinctive features: x86-64, SDL2, a GLSL 1.20 renderer with an `sD3DToGLSL` translator, a combined werkkzeug3/player binary, the `--bake` "console builds" option, and its particular `kkrieger.kx`. smhgzll/kkrieger-linux was created on the same days (21–22 Nov 2026) but is a different project. "fr-044: patient zero" is a leftover default window title from fr_public's kkrieger branch. It names Farbrausch's 64k intro **fr-044 "Patient Zero"** (reportedly 1st at Simulaatio 2005), which suggests the kkrieger SVN branch was later reused for that intro.

### Cited Findings
**Additional static facts about the AppImage (beyond those already established)**
- No DWARF debug info. The `.comment` section reads "GCC: (Ubuntu 11.4.0-1ubuntu1~22.04.3) 11.4.0". Build-ID is `a2c6a14ce8a2902e7d65156e13206e7121564700`. NEEDED libraries: libSDL2-2.0.so.0, libOpenGL.so.0, libstdc++.so.6, libm, libgcc_s and libc. — [static inspection of player_kkrieger](file:///tmp/claude-0/s/754998393410/scratchpad/appimage_extract/root/usr/bin/player_kkrieger)
- The ELF `FILE` symbols list these source files:
  - `_glshader.cpp`, `_startgl.cpp`, `bake.cpp` and `sEmbFont{MonoRegular,SansBold,SansRegular,SerifBold,SerifRegular}.c`. None of these exist in fr_public's werkkzeug3_kkrieger, which uses `_start.cpp`/`_startdx.hpp`.
  - fr_public-named files: `_start.cpp`, `_types.cpp`, `_viruz2.cpp`, `engine.cpp`, `gen*.cpp`, `kdoc.cpp`, `kkrieger_oplist.cpp`, `kkriegergame.cpp`, `mainplayer.cpp`, `material11.cpp`, `material20.cpp`, `materialdirect.cpp`, `rtmanager.cpp`, `shadercodegen.cpp`.
  - `synth_core.cpp`, the later C++ V2 core.
  — [static inspection](file:///tmp/claude-0/s/754998393410/scratchpad/appimage_extract/root/usr/bin/player_kkrieger)
- Other strings in the binary:
  - stb_image symbols (`stbi__…`, used by `Bitmap_Import`).
  - zenity file dialogs (`zenity --file-selection`, `--getopenfilename`/`--getsavefilename`), which point to a working Linux **werkkzeug3 editor mode**.
  - bake log formats such as "bake: %d sectors, %d portals, … %d monsters, %d models …" and "BakeMonsterWalk".
  - Physics and AI symbols from the published code (`Init/Exec_Scene_Physic`, `KKMonsterWalk`, `Mesh_CollisionCube`).
  - No URLs, author names, repo names or build paths. No strings point to the 2004 exe (no "pno0001", unpacker or kkrunchy).
  — [static inspection](file:///tmp/claude-0/s/754998393410/scratchpad/appimage_extract/root/usr/bin/player_kkrieger)
- The AppImage tree has only AppRun, two `.desktop` files, icons, `usr/bin/{player_kkrieger,kkrieger.kx}` and `usr/lib/libSDL2-2.0.so.0`. There are no licence or notice files. — [static file listing](file:///tmp/claude-0/s/754998393410/scratchpad/appimage_extract/root)
- The bundled `kkrieger.kx` (125,071 bytes; git blob ID `58e1ceec…`) matches **none** of the `.kx` files in fr_public or the ports checked. That includes fr_public's `kkrieger3383.kx` (125,145 bytes, blob `3b69510c…`, also in kznsq, MasonDye and fentz26), smhgzll's 2004 extraction `pno0001_release.kx` (`aa8e65dc…`), MasonDye's `kkrieger_beta.kx` (`ea0cdcdf…`) and varrtto's `data/kkrieger.kx` (`7c745e3f…`). Its header starts with a small integer and then the string "demo name". fr_public's `kkrieger3383.kx` starts with the V2M song size, per the porting notes. The string "demo name" occurs in fr_public's `werkkzeug.cpp`, the editor application source, which also contains the `Export` routine. — [static inspection](file:///tmp/claude-0/s/754998393410/scratchpad/appimage_extract/root/usr/bin/kkrieger.kx); [reiqwazaaa notes](https://github.com/reiqwazaaa/.kkrieger-js-port-notes); [GitHub code search: "demo name" in fr_public werkkzeug.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/werkkzeug.cpp)

**Candidate matches checked (all negative)**
- **smhgzll/kkrieger-linux** (created 2026-11-21, updated 2026-11-22) does **not** match.
  - Architecture: it is 32-bit i386, and the AppImage is x86-64.
  - Libraries: it uses SDL3, and the AppImage SDL2.
  - Renderer: OpenGL 4.5 core, Vulkan or DXVK, against GLSL `#version 120` in the AppImage.
  - Compiler: clang, against GCC 11.4.
  - Executable: a 95 KB packed exe without symbols, against a 3.18 MB unstripped binary.
  - Data: the 2004 release data, not a re-export.
  — [smhgzll/kkrieger-linux README](https://github.com/smhgzll/kkrieger-linux)
- **varrtto/kkrieger** (macOS, SDL2 + OpenGL 3.2) uses a different source layout (`src/port/start_macos.cpp`, `d3dshader.cpp`) and a different `.kx`. — [varrtto/kkrieger](https://github.com/varrtto/kkrieger)
- GitHub code search returned **no** hits for `sD3DToGLSL`, `EngBakeHook`, the `--bake … console builds` help text or "low quality textures" + werkkzeug. Repository search on "kkrieger" (all repos created since 2024, sorted by update) shows no other Linux or SDL2 port. — [GitHub search](https://github.com/search?q=sD3DToGLSL&type=code)
- Web search for a kkrieger AppImage or SDL2 build found nothing relevant. — [search results incl. AUR kkrieger](https://aur.archlinux.org/packages/kkrieger)

**"fr-044: patient zero"**
- In fr_public, `werkkzeug3_kkrieger/_start.cpp` sets the window title to ".theprodukkt" when `sINTRO` is off and to **"fr-044: patient zero"** when `sINTRO` is on. — [werkkzeug3_kkrieger/_start.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/_start.cpp)
- The kkrieger player configuration sets `sINTRO` to 1 ("compile for small size") and `sPLAYER` to 1. A player_kkrieger built from that branch therefore gets the "fr-044: patient zero" title. — [player_kkrieger/kkrieger_config.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/player_kkrieger/kkrieger_config.hpp)
- The same lines are in the `original` tag, so this is not a later edit. In the main `werkkzeug3/_start.cpp` the intro title is "fr-052: platinum". — [tag original](https://github.com/farbrausch/fr_public/tree/original); [werkkzeug3/_start.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3/_start.cpp)
- On 2012-04-15 kb "re-added Patient Zero v2m" (`v2/v2m/pzero_new.v2m`), so Patient Zero was a production with a V2 soundtrack. — [commit ca1d8dc](https://github.com/farbrausch/fr_public/commit/ca1d8dc)
- A Wikipedia-mirror copy of the Farbrausch article lists **fr-044: Patient Zero** as a 64 kB intro that placed **1st at Simulaatio 2005**. This comes from search-result summaries only; Wikipedia, pouet and demozoo were not reachable. — [cavac.at mirror of the Farbrausch article](https://cavac.at/cavacopedia/Farbrausch); [wikiless mirror](https://wikiless.copper.dedyn.io/wiki/Farbrausch?lang=en)

### Inferences
- The AppImage seems to be a **separate, unpublished (or unindexed) source port** built from fr_public's werkkzeug3_kkrieger sources. It most likely:
  - replaced `_startdx` (D3D9/DirectInput/DirectSound) with an SDL2 + OpenGL 2.1-class back end (`_startgl.cpp`, `_glshader.cpp`) that translates the engine's generated D3D shader code to GLSL 1.20 (`sD3DToGLSL`);
  - kept the editor and tool code paths (`--export`, zenity dialogs);
  - added a "baker" that writes level, textures and song for unpublished "console builds".
  
  Its `kkrieger.kx` is most likely a **re-export of the CC-BY development project** (`kkrieger.k`/`kkrieger3383.k`) made by the port's own `--export`, not the 2004 release data. In that case it inherits the published branch's gameplay differences unless the porter fixed them; the 2026 browser ports' authors say the published collision does not work.
- The file dates (21–22 Nov, inside the last six months, so 2026) fall on the same days smhgzll/kkrieger-linux was created. This looks like a coincidence of timing within the wider 2026 porting wave, not a shared origin, because the technical fingerprints differ.
- Because the binary is built with `sINTRO=1`, its window title is probably "fr-044: patient zero", exactly as an unmodified fr_public player_kkrieger build would show. The binary was not run, so this is unconfirmed.
- The "fr-044" title in the kkrieger branch fits the README's note that the branch has changes from more than a year after 2004. The branch was apparently used next for the 2005 intro Patient Zero.

### Gaps
- No author, URL or repository for the AppImage could be identified. GitHub code search does not index every repository, so a match on GitLab, Codeberg, a private repo or a very new repo cannot be ruled out.
- The "console builds" target platform(s) is unknown.
- The fr-044 party placing (Simulaatio 2005) rests on one mirrored source.

## 5. Requirements for a faithful browser / mobile-web port

### Takeaway
Desktop browsers have already shown that the approach works: a C++ → wasm32 build, D3D9 bytecode translated to GLSL ES on WebGL2, the V2 synth in an AudioWorklet, and everything in a worker with an OffscreenCanvas. On phones, the hard parts are:
- **memory** (the web port reserves about 512 MB of heap, while iOS reliably gives Wasm pages only about 300 MB);
- **startup time** (8–15 s of generation on desktop);
- **input** (no pointer lock on iOS Safari and no Fullscreen API on iPhone, so touch dual-stick controls must be designed in);
- **audio unlock** (a user gesture is required).

"Faithful" also means reproducing 2004 game logic, renderer and synth behaviour that the published source does not contain.

### Cited Findings
**Compilation to WebAssembly**
- Two routes are proven in the 2026 ports.
  - **Emscripten** (MasonDye) with `-sUSE_SDL=2`, WebGL2-only flags (`MIN/MAX_WEBGL_VERSION=2`, `FULL_ES3=1`) and memory growth from a 512 MiB initial heap. It uses `ASYNCIFY` so generation can yield to the browser. Release output is about 1.3 MB wasm, 216 KB JS and 250 KB data.
  - **Bare Clang `--target=wasm32`** plus a hand-written minimal libc and JS imports (kznsq).
  — [MasonDye wasm/build.sh](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/build.sh); [MasonDye wasm/README.md](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/README.md); [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md)
- Code changes that wasm32 forces, per kznsq:
  - Replace MMX and x87 inline asm (texture generators, V2 64-bit math) with equivalent C++.
  - Fix code that reads adjacent by-value parameters as an array (`InitSRT(&s.x)`, `(&tx)[j]`). Otherwise scenes come out rolled and mis-lit.
  - Zero-fill the heap, because V2's `memset(this,0,sizeof(this))` bug relied on fresh OS memory being zero.
  - Reproduce the 2004 round-down float→int conversion (control word 0x143f) in the operators that depend on it.
  — [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md)
- Operator dispatch: the original calls operators through the x86 stack. The web port generates a typed call wrapper per operator class (`thunks.inc` from `genthunks.py`). — [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md)

**Data and game logic (faithfulness)**
- The 2004 data uses an older export format, so a converter is required. Specific behaviours must also be restored:
  - one root graph switched by `If` operators;
  - the camera taken from inside Viewport scenes;
  - **portal processing re-enabled**, because the later player compiled it out;
  - font pages re-enabled for the HUD and menus;
  - the HUD alpha-invert flag;
  - the song tempo read from the V2M header (89 BPM).
  — [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md)
- The published game code is a later snapshot. Its collision pushes spheres out of walls by half the overlap per step, so monsters and the player pass through walls and doors. Its particle code is commented out. kznsq rebuilt the player and monster physics from the 2004 machine code: five-particle Verlet bodies, ray-based sliding, door pushing, monster walking and shots. smhgzll likewise "recovered" particle physics and monster AI from the binary. — [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md); [smhgzll/kkrieger-linux](https://github.com/smhgzll/kkrieger-linux)

**Mapping the Direct3D 9 renderer to WebGL2**
- The engine *generates* D3D9 shader bytecode at load time: vs_1_1 and ps_1_1 to ps_1_4. A port must translate it to GLSL ES 3.00, either with a custom JS translator (kznsq) or with MojoShader plus a program cache per material setup (MasonDye). MasonDye also hand-writes the 2004 lighting shaders (four-light pass and specular pass), transcribed from traced vs_1_1/ps_1_3 code. — [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md); [MasonDye wasm/README.md](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/README.md)
- Convention pitfalls the ports document:
  - D3D treats clockwise faces as front-facing and GL counter-clockwise. Culling and two-sided stencil states must be translated, with an extra flip for upside-down render targets; if this is wrong, room walls vanish.
  - Depth range: use `EXT_clip_control` where available to keep D3D's 0..1 clip range.
  - Stencil compares must not reuse the depth-compare mapping. MasonDye's EQUAL→LEQUAL bug disabled all stencil shadows.
  - Half-texel offsets in post-processing copies.
  - **highp** fragment precision. MojoShader asks for `mediump`, which some drivers really run as fp16 (a 10-bit mantissa), so tiled texture coordinates quantise to 1/256. This matters on mobile GPUs.
  - Dynamic geometry and shadow volumes must be discarded every frame to mimic D3D ring-buffer semantics.
  - The light list must be capped at 4 lights.
  — [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md); [MasonDye wasm/README.md](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/README.md)
- The 2004 shadow technique as reconstructed by MasonDye: per shadowed light, volumes stamp the stencil, and a quad adds that light's channel into a half-resolution mask where the stencil is 0. KkriegerNet describes the published pipeline as multipass bump/specular lighting with **z-fail stencil shadows** plus glare post-processing. — [MasonDye wasm/README.md](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/README.md); [Sanvirtus/KkriegerNet](https://github.com/Sanvirtus/KkriegerNet)
- Browser API support from MDN browser-compat-data (main branch, fetched 2026-12-09):
  - WebGL2: Chrome Android 58+, Safari/iOS 15+.
  - OffscreenCanvas: Safari 16.4+; its WebGL2 context needs Safari 17+.
  - AudioWorklet: Chrome 66+, Safari 14.1+.
  - WebGPU (`GPU`): Chrome Android 121+, Safari 26+ (iOS mirrors Safari); Firefox for Android not supported.
  — [BCD WebGL2RenderingContext.json](https://github.com/mdn/browser-compat-data/blob/main/api/WebGL2RenderingContext.json); [BCD OffscreenCanvas.json](https://github.com/mdn/browser-compat-data/blob/main/api/OffscreenCanvas.json); [BCD AudioWorklet.json](https://github.com/mdn/browser-compat-data/blob/main/api/AudioWorklet.json); [BCD GPU.json](https://github.com/mdn/browser-compat-data/blob/main/api/GPU.json)

**Audio (V2 synth, Web Audio)**
- The published C++ V2 (`synth_core.cpp`) is a later rewrite that differs from the 2004 assembly synth. To match 2004 output, kznsq had to:
  - compile in the Ronan speech synth for channel 15, without which the intro was about 30 dB too bright;
  - remove the DC filters;
  - use 32 voices;
  - fix the noise, overdrive, FM-phase, chorus, reverb and compressor differences.
  
  The result is reported within 0.1 dB below 4 kHz. smhgzll instead assembled the original V2 asm for x86 Linux, which is not an option on wasm. — [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md); [smhgzll/kkrieger-linux](https://github.com/smhgzll/kkrieger-linux)
- Playback design in kznsq: music is rendered in the worker slightly ahead and played through an `AudioWorkletNode`. Sound effects are short buffers. DirectSound volume and pan conventions are reproduced. — [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md)
- Emscripten's Wasm Audio Worklets API runs Wasm inside the AudioWorklet but is built on **Wasm Workers**, i.e. shared memory. — [Emscripten Wasm Audio Worklets docs](https://emscripten.org/docs/api_reference/wasm_audio_worklets.html)
- Emscripten pthreads and shared memory need `SharedArrayBuffer`, which browsers expose only under cross-origin isolation (COOP `same-origin` + COEP `require-corp`). Chrome made this mandatory on desktop from version 92 and on Android from Chrome 88. — [Emscripten pthreads docs](https://emscripten.org/docs/porting/pthreads.html); [web.dev COOP/COEP](https://web.dev/articles/coop-coep); [Chrome SAB update](https://developer.chrome.com/blog/enabling-shared-array-buffer)
- Autoplay: an `AudioContext` created outside a user gesture starts "suspended" and has to be resumed from a click or tap handler. — [MDN Web Audio best practices](https://developer.mozilla.org/en-US/docs/Web/API/Web_Audio_API/Best_practices); [Chrome: Web Audio, autoplay policy and games](https://developer.chrome.com/blog/web-audio-autoplay)
- kznsq's page starts sound with the first click. Its `index.html` sets up an `AudioContext` plus an `AudioWorkletNode`, and an on-page button switches sound on and off. MasonDye's README does not say how it handles the audio unlock (SDL2/Emscripten audio). — [kznsq README](https://github.com/kznsq/kkrieger-web); [kznsq index.html (static check)](https://github.com/kznsq/kkrieger-web/blob/main/web/index.html); [MasonDye README](https://github.com/MasonDye/kkrieger-wasm)

**Memory and startup on phones**
- The original's minimum spec: 1.5 GHz Pentium III/Athlon, **512 MB RAM**, GeForce4 Ti or Radeon 8500 with pixel shader 1.3, preferably 128 MB+ VRAM, DirectX 9.0b. — [original readme.txt](https://github.com/kznsq/kkrieger-web/blob/main/web/original/readme.txt)
- The developers are reported to have said the content would take about 200–300 MB if stored conventionally. — [jaromil/kkrieger-werkkzeug3 README](https://github.com/jaromil/kkrieger-werkkzeug3)
- The Emscripten port starts with a 512 MiB heap plus growth; its ASan debug build uses 1 GiB. The other web port reports 8–15 s of generation. Hidden tabs clamp timers to 1 s, which slows loading. — [MasonDye wasm/build.sh](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/build.sh); [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md); [MasonDye wasm/README.md](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/README.md)
- iOS: WebKit bug 269777 is titled "Only ~300 MB of RAM is reliably available to WebAssembly pages" (iOS 17 era). Bug 221530 reports that a failed `memory.grow()` gets the tab killed or reloaded instead of returning an error. Other reports describe jetsam kills and `WebAssembly.Memory` failures after reloads. These details come from search-result summaries; bugs.webkit.org was unreachable, so the current status was not verified. — [WebKit bug 269777](https://bugs.webkit.org/show_bug.cgi?id=269777); [WebKit bug 221530](https://bugs.webkit.org/show_bug.cgi?id=221530); [Emscripten issue 19374](https://github.com/emscripten-core/emscripten/issues/19374)
- Scaling hooks already exist. The user's AppImage has `--low` ("low quality textures") and a `--bake` mode that pre-writes level, textures and song "for the console builds". It also carries several material paths (ps00/ps11/ps14/ps20). The kkrieger branch's todo list mentions ps2.0 autodetection. Whether the 2004 release itself had a low-texture switch was not verified. — [static inspection](file:///tmp/claude-0/s/754998393410/scratchpad/appimage_extract/root/usr/bin/player_kkrieger); [werkkzeug3_kkrieger/todo.txt](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/todo.txt)

**Touch controls and browser input/fullscreen constraints**
- **Pointer Lock** per MDN compat data: Chrome for Android from version **144**; **not supported on Safari iOS**. MasonDye notes that browsers grant pointer lock only from a user gesture. kznsq turns the browser's forced Esc-on-unlock into the game's Esc menu. — [BCD Element.json (requestPointerLock)](https://github.com/mdn/browser-compat-data/blob/main/api/Element.json); [MasonDye wasm/README.md](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/README.md); [kznsq web/README.md](https://github.com/kznsq/kkrieger-web/blob/main/web/README.md)
- **Fullscreen API** on iOS: partial, "only available on iPad, not on iPhone". It shows an overlay button that cannot be disabled, and a swipe down exits fullscreen, which BCD calls "unsuitable for some use cases like games". — [BCD Element.json (requestFullscreen)](https://github.com/mdn/browser-compat-data/blob/main/api/Element.json)
- Neither web port has touch controls; a static check of their HTML found no touch handlers. Controls are keyboard and mouse:
  - WASD to move, mouse to look, left button to fire, Space to jump;
  - 1–9 (or 1–5) for weapons, Shift to use, Esc for the menu;
  - arrows and Enter in menus, M + digit to respawn.
  — [kznsq index.html](https://github.com/kznsq/kkrieger-web/blob/main/web/index.html); [MasonDye shell.html](https://github.com/MasonDye/kkrieger-wasm/blob/master/werkkzeug3_kkrieger/wasm/shell.html); [MasonDye README](https://github.com/MasonDye/kkrieger-wasm)
- Common mobile-FPS patterns from forum and wiki sources (none authoritative):
  - twin virtual joysticks are the most common layout (PlayCanvas forum);
  - a left-thumb movement stick plus right-thumb drag-to-look (dmnshd.gg guide);
  - one bottom-left stick plus swipe-anywhere-to-look, as in early iPhone FPS games (Giant Bomb);
  - landscape-only play (indie browser-FPS devlog).
  — [PlayCanvas forum](https://forum.playcanvas.com/t/fps-mobile-input/14016); [dmnshd.gg mobile guide](https://dmnshd.gg/help/mobile); [Giant Bomb: Virtual Joystick](https://giantbomb.com/wiki/Concepts/Virtual_Joystick); [SuperTripLand devlog](https://supertripland.itch.io/supertripland/devlog/860727/supertripland-3007); [MDN mobile touch controls](https://developer.mozilla.org/en-US/docs/Games/Techniques/Control_mechanisms/Mobile_touch)

**Precedents for Farbrausch / demoscene work on the web**
- The kkrieger web ports themselves (Sept–Oct 2026) are the direct precedents (above).
- The fr_public README suggests ktg (OpenKTG) could be turned into pixel shaders plus JS for WebGL texture generation. — [fr_public README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- Farbrausch's 4k "FJRD" (Deadline 2025) was prototyped in the browser tool cables.gl, according to the patch page. — [cables.gl: FJRD by Farbrausch](https://cables.gl/p/5Z34IW)
- 9elements' "Webbzeug" is a browser procedural texture editor named after werkkzeug (date not verified). — [9elements blog](https://9elements.com/blog/webbzeug-procedural-texture-editor-for-your-browser/)
- General D3D/GL-era game-to-wasm precedents: Doom 3 (2019) and Warzone 2100 (WebGL2). BoxedWine + d3d9→WebGL2 is a whole-exe emulation route. — [InfoQ Doom 3 wasm](https://www.infoq.com/news/2019/07/doom3-web-assembly-port); [Warzone 2100 wasm](https://wz2100.net/news/journey-to-the-web-porting-warzone-2100-to-webassembly/); [boxedwine-d3d9web](https://github.com/onpe5679/boxedwine-d3d9web)

### Inferences
- **Recommended architecture for mobile web:**
  - wasm32 in a Worker with OffscreenCanvas and WebGL2 (iOS 17+ and Chrome Android cover this).
  - Shaders translated once and cached.
  - V2 music rendered in the worker and streamed to an AudioWorklet through `postMessage` or ring buffers, avoiding `SharedArrayBuffer`, so the page works on static hosts that cannot send COOP/COEP headers. Assumption, not verified here: GitHub Pages cannot send custom headers.
  - A tap-to-start overlay that does three jobs: resumes audio, tries fullscreen and pointer lock where available, and unlocks orientation hints.
- **Memory budget:** a 512 MiB heap is unsafe on iOS given the ~300 MB reports. A mobile port should:
  - measure the peak heap;
  - free intermediate operator results (texture and mesh caches) after generation;
  - generate at reduced texture resolution (the original `--low` idea);
  - or pre-bake to compressed textures (ETC2/ASTC/KTX2) and cache them in IndexedDB or OPFS after the first run.
  
  Baking breaks the "96k" purity but is allowed for CC-BY data. Baking the 2004 release data is not covered by its readme.
- **Startup:** with 8–15 s on desktop and phones several times slower, a mobile port needs progress UI, yielding (ASYNCIFY or cooperative chunks) and ideally caching generated assets across visits.
- **Faithful rendering on mobile GPUs:** multipass four-light lighting, stencil shadow volumes and full-screen post-processing are heavy on fill rate and tile-based GPUs. A scaled render resolution and a "no shadows/no glare" option, matching the original's options menu, would be needed for frame rate. highp fragment precision must be requested explicitly.
- **WebGPU** is now available on Chrome Android and Safari 26 but not Firefox Android, so WebGL2 remains the baseline, with WebGPU at most an optional backend.
- **Touch design for this game:**
  - left virtual stick for WASD;
  - right-half drag for mouse-look, with sensitivity tuned for the 2004 game's turn speed;
  - on-screen buttons for fire, jump, use and weapon cycle (replacing 1–9);
  - a menu button for Esc;
  - a respawn helper for the M+digit unstick trick;
  - menu navigation by tapping, which the original menus (arrow keys/Enter) do not support without a mapping layer;
  - multi-touch tracked per pointer ID so the move and look thumbs stay independent.
  
  With an external mouse on Android Chrome 144+, pointer lock can be offered.
- **Legal packaging for a public web port:** show BSD notices and CC-BY attribution in the UI. Either use fr_public's development data, or load the unmodified beta exe as kznsq does. Avoid hosting extracted or modified release data without permission.

### Gaps
- Real-device measurements were not found: peak memory, generation time on phones, and frame rate of either web port on mobile.
- The current iOS 26 Wasm memory limits could not be verified (bugs.webkit.org unreachable). Figures come from older bug titles and summaries.
- No authoritative (non-forum) design guidance on touch-FPS sensitivity or dead zones was found.
- No evidence was found of WebGL2 `EXT_depth_clamp` or infinite-far-plane handling for the z-fail shadow volumes in either web port. Both READMEs treat depth range only through `EXT_clip_control`.
