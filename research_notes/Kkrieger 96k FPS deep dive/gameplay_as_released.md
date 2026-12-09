# .kkrieger: gameplay as released (Breakpoint 2004 "beta" and later builds)

> **Source and access notes (read first).**
> - **[S]** means the claim comes from a search engine's summary of the cited page. Direct page fetches failed in this session: en.wikipedia.org and pouet.net are not on the network allowlist, the search tool cannot reach web.archive.org, and GitHub API access to the third-party repo MasonDye/kkrieger-wasm is not enabled. Check the exact wording on the page before quoting an [S] claim.
> - **[C]** means I checked it myself in Farbrausch's published source code and level data (farbrausch/fr_public, read from a local clone at `/tmp/claude-0/s/754998393410/scratchpad/frpub/fr_public`). **Main caveat:** the repo README says the `werkkzeug3_kkrieger` folder is "not the actual kkrieger code". It comes from an SVN "kkrieger" branch that includes changes made more than a year after release. Numbers in the code are defaults, and the level data (`.k` files) can override them. There are three data revisions: `kkrieger.k`, `kkrieger1467_chaos_r.k` and `kkrieger3383.k`. Names in the data are internal developer labels, not text shown to players unless stated.
> - Lekktor removed code paths that were never run during a recorded play session. So code present in the branch may be missing from the 96k release (see Q8).

## Q1. Setting, premise, start and end, playthrough length

### Takeaway
The game has no stated story. It is one linear level, labelled "chapter I" in the data: an indoor complex of corridors, wooden halls, big staircases, caverns and "alien" sections, filled with robot and insect-like walkers. It ends with an on-screen "this is the end of chapter I" and "to be continued...". Only one source gives a playthrough time ("under 30 minutes").

### Cited Findings
- MobyGames describes it as a first-person shooter with no real story. It was made for the Breakpoint 2004 96k game competition to show that Quake/Unreal-style games are possible with smarter programming. It has enemies, weapons and power-ups, real-time 3D and mouse aiming. [S] — [MobyGames](https://www.mobygames.com/game/31194/kkrieger-chapter-1/)
- Developer: .theprodukkt (a former Farbrausch sub-group). It won the 96k game competition at Breakpoint in April 2004. File size is 97,280 bytes, and the developers estimated a conventional version would need about 200–300 MB. It was 120 KiB when first playable, cut to 102 KiB, and finally fit 96k. It was never fully released and remains in "beta". [S] — [Wikipedia](https://en.wikipedia.org/wiki/.kkrieger)
- Loading is long because all textures and meshes are generated at load time. Textures are stored as creation histories, and meshes are built by deforming simple solids such as boxes and cylinders. The V2 software synthesizer generates the music in real time. [S] — [Wikipedia](https://en.wikipedia.org/wiki/.kkrieger)
- Release date conflict: MobyGames gives 10 April 2004 (Windows, freeware, published by .theprodukkt GmbH) [S] — [MobyGames](https://www.mobygames.com/game/31194/kkrieger-chapter-1/). A search summary of Demozoo gives 12 April 2004, tagged "unfinished" [S] — [Demozoo](https://demozoo.org/productions/3543/).
- A MobyGames player review (Gargaj) praises the lighting and size but criticizes the linear design and short length, calling it more a tech demo than a game. It cites a "98304 byte" executable, which is the 96 KiB compo limit; Wikipedia gives the actual size as 97,280 bytes. [S] — [MobyGames review](https://www.mobygames.com/game/31194/kkrieger-chapter-1/user-review/2347213/)
- Acid-Play: the beta has only one level, and a full run takes under 30 minutes. It describes the guns as "space-age" firearms. [S, single source for playtime] — [Acid-Play](https://acid-play.com/download/kkrieger)
- NamuWiki: the freeware version is playable for one stage only. The path is linear: you clear zone after zone to reach the destination. [S] — [NamuWiki](https://en.namu.wiki/w/.kkrieger)
- End text in all three data revisions: ".this is the end of chapter I" and ".to be continued...". There is also a page named `game.room.won`, plus `event.logoend` and `cam.end01`. [C] — [fr_public data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- The game-state switches in code are: run, in-game menu, restart, quit, won, lost, start (main menu), credits scroller, an intro sequence "shown only once", and options. On death, the switch to "lost" is commented out, so the game calls Continue() instead (see Q5). [C] — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp), [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Developer page names show the setting the team had in mind: `castle.kerker` (German for castle dungeon), `castle.bridge`, `castle.out`, a joke page named "return to castle pillepalle" (a nod to Return to Castle Wolfenstein), sewer textures (`flat.sewers.*`), wooden halls and corridors, and "alien" corridors. [C] — [fr_public data/kkrieger3383.k](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)

### Inferences
- The game opens on a main menu, then a start room. It closes with a win room or sequence, end text, a logo, and probably credits (credit pages exist for each team member). The "chapter I" framing matches the MobyGames title ".kkrieger: Chapter 1" and the planned full game that never shipped.
- The setting is a dark castle- or dungeon-like interior mixing stone, wood, metal and "alien" architecture, with sci-fi enemies. There is no on-screen narrative.

### Gaps
- No official premise or readme story text was reachable. The theprodukkt.com archive and the release .nfo/readme were blocked or not found.
- No reliable typical playthrough time beyond Acid-Play's "under 30 minutes". YouTube runtimes for the longplays could not be retrieved (see Q9).

## Q2. Level structure: areas, sequence, doors, switches, lifts, secrets, final encounter

### Takeaway
There is one continuous linear level. In order, the item-placement pages are: start room, first corridor, wooden corridors, wooden hall, big staircase, "mega staircase", alien corridor or rotating section, and end room. The engine supports doors and moving geometry, switches you shoot or "use", jump impulses, timed or one-shot pickups and up to 16 respawn checkpoints. A "giant robot" in a narrow corridor is the best-documented big encounter.

### Cited Findings
- StrategyWiki walkthrough: after the first corridor, the first explosive weapon is in the far right corner of a room. The first large spider-like enemy dies to two launcher shots. Later, a "giant robot" comes at you down a tight corridor and needs many hits (use the launcher or energy rifle), but you can run past it. [S] — [StrategyWiki Walkthrough](https://strategywiki.org/wiki/.kkrieger/Walkthrough)
- Item-placement pages in the data (German developer names; the order follows the names):
  - `items_startraum` (start room)
  - `items_1st_gang_linksbogen` (first corridor, left bend)
  - `items_1st_holzgang` (first wooden corridor)
  - `items_2nd_holzgang_mit_saeule` (second wooden corridor, with pillar)
  - `items_holzsaal` (wooden hall)
  - `items_grosse_treppe` (big staircase)
  - `items_megatreppe` (mega staircase)
  - `items_aliengang` (alien corridor)
  - `items_alien_rotate1..3`
  - `items_endraum` (end room)
  
  [C] — [fr_public data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- Geometry and scene pages in the data:
  - `r1.cavern.*` and `r1.gangs.*` (corridors) with many gate and shutter-door pieces
  - `r1.spiral.staircase`, `r1.stairs.lotsofstairs`, `r1.up.catwalk.01`
  - `elevator`, `o.r1.end.elev01` (an elevator in the end section), `the.end.hall`, `o.r1.end.hall01`
  - `o.r1.end.jumpyswitch-on/off`, `o.r1.end.brunnen` ("well" or "fountain")
  - `door.openers`, `mech.door.opener`, `o.door.opener.off.*`, wooden doors, `o.r1.door.big01`, double doors and crates
  - `chapter.0`, `chapter.I`, `OLD.chapter.III`, `mon.theend.01`
  
  [C] — [fr_public data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- Zone trigger types in the engine:
  - one-time collect (never respawns)
  - collect with respawn after 10 s, 30 s, 60 s or 5 min
  - hit by weapon fire (shootable triggers)
  - "use" (player inside the zone and presses Use)
  - always, while inside, and hit-or-enter
  
  Zone actions are: enable, disable, toggle or set a switch; set, max, min, add or subtract a player stat (pickups); add an upward jump impulse (jump pads); and activate a respawn point. [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- There are up to 16 respawn points, using switches 32–47. Moving collision boxes ("dynamic cells") handle doors and lifts. A killed monster can increment a "kill switch" that drives scripted events. [C] — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
- Pouet players report getting stuck in doors and in a wall. They also report walking into a new room and back out before its door shut, which left them locked out. [S] — [pouet.net prod 12036](https://www.pouet.net/prod.php?which=12036)
- A pouet player describes a corridor of enemies that crawl until you shoot "a certain alien", after which they speed up. [S] — [pouet.net prod 12036](https://www.pouet.net/prod.php?which=12036)

### Inferences
- Progress is gated by doors that open via switch logic or after kill counts. The end sequence likely involves an elevator, a "jumpy switch" (possibly a jump pad, since the engine supports jump impulses) and an end hall before the win room. This is inferred from internal names only.
- The "locked out" reports suggest at least one door closes behind you after a trigger, so going back can soft-lock you.

### Gaps
- No source lists secret areas. None were found.
- The final encounter is not confirmed. `mon.theend.01` and the `ultimatebot` assets suggest an end-of-level monster, but no player-facing source names a boss.
- The exact room-by-room route and door logic would need the data decoded or a longplay watched. Neither was possible here.

## Q3. Enemies: types, behavior, attacks, health and damage, boss

### Takeaway
Player guides describe four walker types: small, medium (ranged), giant (slow, heavy) and horned (melee only). The internal assets name robospiders (including a spawner "machine"), killerbugs, hellbugs (horned), an "ultimatebot" (big horned biped) and a "mech" (claw). Mapping guide names to asset names is uncertain. Monster AI is parameter-driven: notice radius, melee range, line-of-sight ranged fire, charge or keep-distance, and spawn chains.

### Cited Findings
- StrategyWiki lists four implemented enemies [S] — [StrategyWiki Enemies](https://strategywiki.org/wiki/.kkrieger/Enemies):
  - **Small walker:** two shots from guns 1–2 kill it; guns 3–5 kill it in one shot.
  - **Medium walker:** much more health and fires back; strafe to dodge its projectile.
  - **Giant walker:** slow, but deals heavy damage quickly if you get close.
  - **Horned walker:** melee attack only.
- Monster asset names in the data [C] — [fr_public data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data):
  - `robospider` (spider-leg parts `spider.bein_oben/unten`, `spider.korpus`), plus `robospider_machine_game` (a spawner) and `robospider_chain_game`. The latter two are only in `kkrieger.k` and `kkrieger3383.k`.
  - `kkillerbug` (chitin, glass and metal materials)
  - `hellbug` (with `hellbug.horn`)
  - `ultimatebot` (horns, hooved feet `fuss_hufe`, arms, chest, shoulders and spine; there is an ultimatebot game object in all three revisions, named `kk.g.ultimatebot_game` or, in 1467, `g.ultimatebot_game`)
  - `mech` (body, feet `fuss`, claw `klaue.open`)
  - `kbot.endo_tex`, `turri.bein` (possibly a turret leg)
  - two monster projectile types: `monster.shot.w0` and `monster.shot.w1`
- Each monster has these parameters: speed, notice radius, charge radius, max life, armor, melee damage and interval, ranged damage, interval and aim, kill switch, wait radius and min radius. Its spawn flags are: spawn only when the previous monster is dead, spawn only while a spawn-machine is alive, is itself a spawn-machine, and immobile. [C] — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
- AI in the branch code [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp):
  - A monster activates when the player enters its notice radius and drops back to idle beyond 1.5× that radius.
  - It attacks in melee when within 1.5 units. Otherwise it fires its ranged weapon, but only with a clear line of sight. Both attack timers must be full before it attacks.
  - Inside its charge radius it closes to its min radius; outside it, it holds its wait radius.
  - Being shot while "in range" activates it. A monster that ends up outside the level geometry is killed.
- Damage formula, used for both player and monsters: if damage is greater than armor, life drops by (damage − armor) + armor/4; otherwise by damage/4. [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- A pouet player says spiders could not be killed until they had detected the player. [S] — [pouet.net prod 12036](https://www.pouet.net/prod.php?which=12036)
- StrategyWiki's walkthrough mentions a large spider-like enemy (two launcher shots) and a giant robot that takes many hits. [S] — [StrategyWiki Walkthrough](https://strategywiki.org/wiki/.kkrieger/Walkthrough)

### Inferences
- A tentative mapping, not confirmed by any source: small walker = robospider; horned walker = hellbug; giant walker = ultimatebot and/or mech; medium walker = killerbug.
- `robospider_machine` plus the spawn flags imply that some spiders keep spawning until a "machine" is destroyed. This is inferred from code and names only.
- The "cannot kill until detected" report fits code in which monsters only become fully active once noticed. The exact cause is unverified.

### Gaps
- No documented health or damage numbers. They are in the binary `.k` operator parameters, which I did not decode.
- No confirmed boss. The walkthrough's "giant robot" is the strongest candidate for the climactic encounter.

## Q4. Weapons and ammo

### Takeaway
There are five selectable weapons on keys 1–5. Guides call them the basic rifle or "pistol", the machine gun or "assault rifle", the powerful or energy rifle, the explosive launcher and the powerful launcher. The engine has 8 weapon slots and 4 ammo types: the starting gun has unlimited ammo and the other four each use their own pool. The code has no secondary or alternate fire. Weapons beyond the start are picked up in the level.

### Cited Findings
- StrategyWiki controls: 1 = basic rifle, 2 = machine gun, 3 = powerful rifle, 4 = basic explosive launcher, 5 = powerful explosive launcher. [S] — [StrategyWiki Controls](https://strategywiki.org/wiki/.kkrieger/Controls)
- StrategyWiki walkthrough [S] — [StrategyWiki Walkthrough](https://strategywiki.org/wiki/.kkrieger/Walkthrough):
  - The second gun fires rapidly, so conserve its ammo.
  - The "energy" gun is single-shot like the starter but does double damage and has its own ammo pool.
  - The first explosive weapon is found in the room after the first corridor.
- YouTube challenge-run titles call the weapons "Pistol" and "Assault Rifle" (e.g. "Pistol Only and No Damage Run" by VoltinSportage), which shows player naming. [S] — [YouTube](https://www.youtube.com/watch?v=d3OpVIH8zS4), [YouTube](https://www.youtube.com/watch?v=nSDekem82NM)
- In the branch code, keys 1–5 map to internal weapon slots 0, 1, 2, 4 and 6. The data has exactly `player.weapon0/1/2/4/6` in all three revisions. [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp), [data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- Ammo pool = slot ÷ 2. Slot 0 (key 1) never uses ammo. Slot 1 (key 2) uses pool 0, slot 2 (key 3) pool 1, slot 4 (key 4) pool 2 and slot 6 (key 5) pool 3. Firing with an empty pool plays a click sound. [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Fire is left mouse or right Ctrl. Right mouse is not handled, so there is no alternate fire. Each weapon has a "continuous" flag (hold to keep firing; otherwise one shot per press), a "reflect" flag (old shells bounce away) and a per-weapon cooldown. You cannot fire until the weapon-swap animation is at least a quarter done, and a switch only completes when the animation ends. [C] — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp), [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Picking up a weapon always switches to it, even if you already own it (German code comment). [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Code defaults, which the level's "Para" operator overrides: you start with slots 0–2, ammo 100/50/0/0, ammo maximums 500/200/100/1000, life 100/100 and armor 0/100. Per-weapon damage ("hits"), cooldown and flags are loaded from level data (24 values). [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Explosive splash damage hurts monsters and also the player, at half strength. [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Data material names include `weapon.pistol`, `weapon.rocket_launcher` (two variants), `p-rocket`, `obj.gun` and `gun_store`. [C] — [data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)

### Inferences
- The "launchers" are rocket launchers (asset names `rocket_launcher` and `p-rocket`).
- The machine gun probably shares no pool with the energy rifle, which matches StrategyWiki's "own ammo pool" for the energy gun.
- The starting gun's unlimited ammo is why pistol-only no-damage runs are possible.

### Gaps
- The actual damage per shot, fire rate, starting loadout and ammo per pickup in the released data are not documented anywhere I could reach.
- StrategyWiki's dedicated Weapons page could not be read.
- It is unconfirmed whether the 2004 build starts you with 3 weapons (the code default) or only the pistol.

## Q5. Items and pickups

### Takeaway
Pickups are health, armor, ammo (four types) and weapons, collected by walking into them. The code also allows pickups that respawn on 10 s, 30 s, 60 s or 5 min timers, but whether the level uses them is unknown. The code shows no keycards. Dying sends you back to the last checkpoint with full health instead of ending the game.

### Cited Findings
- MobyGames lists "power-ups" among the game's contents. [S] — [MobyGames](https://www.mobygames.com/game/31194/kkrieger-chapter-1/)
- Player "collectables" are life, armor, two spare counters ("Alpha" with default max 100 and "Beta" with default max 8, both commented "free for use"), four ammo types and eight weapon slots. A pickup adds its value up to the maximum. [C] — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp), [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Data assets: `g.health`, `health.schweben` (German for "floating health"), `g.mat.ammo`, `kk.collect.ammo0.event`, and pickup events (`dco.apickup.event`, `dco.ipickup.event`, `dco.pickup.event`). [C] — [data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- Armor reduces damage through the formula in Q3. In the branch code the hit routine never lowers armor. [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- At 0 life (the "game lost" transition is commented out), the player respawns at the last activated respawn point. Life is reset to 100, pool-0 ammo is topped up to at least 200, and living monsters reset. [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Crate smashing ("PartBox ... for smashing crates") is commented out in the branch header, although crate meshes exist in the data. [C] — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)

### Inferences
- If the release matches the branch, armor is a permanent damage reducer rather than a depleting shield. Treat this as unverified for the 2004 build.
- Crates are probably decorative or cover, not breakable containers.

### Gaps
- Pickup amounts (how much health or ammo each gives) and how many pickups the level has are not documented.
- No player source describes armor or shield pickups specifically.

## Q6. HUD, menus, options, difficulty, save/load, pause

### Takeaway
The main menu has "start new game", "credits", "options" and "exit .kkrieger". The in-game menu has "continue", "restart" and "quit the game". The options are resolution (640/800/1024/1280), texture (half/full), shadows, glare (off/simple/full), invert mouse, mouse speed, brightness and specular reflections. The HUD shows life and ammo as three-digit numbers. There are no difficulty levels and no save/load, only checkpoints. The 3D view is letterboxed.

### Cited Findings
- Menu strings in `kkrieger.k` and `kkrieger3383.k`: main menu "start new game", "credits", "options", "exit .kkrieger"; in-game menu "continue", "restart", "quit the game". [C] — [data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- Options strings (identical in `kkrieger.k` and `kkrieger3383.k`):
  - resolution: 640 / 800 / 1024 / 1280
  - texture: half / full
  - shadows: off / on
  - glare: off / simple / full
  - invert mouse: off / on
  - mouse speed: single digit
  - brightness: single digit
  - specular reflections: off / on
  
  [C] — [data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- The matching code switches note that resolution and textures are checked when the game restarts, glare is image post-processing low/med/high, and mouse speed and brightness (gamma) each run 0–9. [C] — [kkriegergame.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.hpp)
- The older-looking revision `kkrieger1467_chaos_r.k` frames its menu items like "---- start new game ----" and also has "---- quit this game ----". It contains the word "options", but none of the option-setting strings (resolution, texture and so on), and its HUD string also shows an FPS counter ("life: %3l; fps: %6f;"). [C] — [data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- HUD strings: "life: %3l;" and "ammo: %3W;", meaning life and current-weapon ammo as three-digit fields. No armor HUD string was found. [C] — [data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
- The player draws the 3D view only in the middle two-thirds of the screen height (black bands of 1/6 at top and bottom). [C] — [kkrieger_main.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/player_kkrieger/kkrieger_main.cpp)
- PCGamingWiki shows the image as letterboxed, with widescreen support "1024x768 only (letterboxed 16:9)". This snippet sits awkwardly next to the four resolutions in the options menu, so check the page. It also says no configuration files and no save data are used. [S] — [PCGamingWiki](https://www.pcgamingwiki.com/wiki/.kkrieger)
- Menu navigation: arrow keys move, Enter or left mouse selects, and Backspace or Escape goes back. [C] — [kdoc.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kdoc.cpp)
- Lekktor bug: in the start menu, cursor-down works but cursor-up does not (see Q8). [S] — [ryg blog](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/)
- Pouet players thought the menu looked "ugly" and had odd selection colours. [S] — [pouet.net prod 12036](https://www.pouet.net/prod.php?which=12036)

### Inferences
- With 4:3 modes, the letterbox gives a roughly 2:1 image (e.g. 800×400 inside 800×600). This is my own calculation from the code.
- Pausing is done through the in-game menu, which sets a game switch that stops the simulation. The key that opens it is probably Esc, but this is not verified.
- There is no difficulty setting: none of the menu strings in any revision mention one.

### Gaps
- Which resolution is the default, and whether the 2004 party build already had the options menu or only the older 1467-style menu, could not be confirmed.

## Q7. Default controls (PC)

### Takeaway
Mouse to look, left mouse (or right Ctrl) to fire, WASD to move, Space to jump, 1–5 for weapons, left Shift to "use", and Shift+Esc to quit at once. There is a developer cheat: M followed by a number teleports to a checkpoint, and M followed by N (code only) refills everything.

### Cited Findings
- StrategyWiki: mouse to aim and turn, left click to fire, W/A/S/D to move and strafe, Space to jump, 1–5 for weapons, and M1–M9 to respawn at the respawn points ("best used when stuck"). [S] — [StrategyWiki Controls](https://strategywiki.org/wiki/.kkrieger/Controls)
- Bindings in the branch code (`KKriegerGame::OnKey`) [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp):
  - W/S: forward and back. A/D: strafe.
  - Space: jump, only on the ground, with a short delay before you can jump again.
  - Left Shift: Use.
  - Left mouse or right Ctrl: fire.
  - 1–5: weapon slots 0/1/2/4/6. Quirk: key 9 also selects slot 0, because of how the key code is masked.
  - M then 1–9: respawn at checkpoint 1–9.
  - M then N: copy every maximum into the current values, giving full life, armor and ammo and all weapons. Any movement key cancels the M prefix.
  - K: deal 10 damage to yourself. It is not excluded from the player build.
  - Y: toggle "fly mode", in which movement follows the view pitch. It is not excluded from the player build.
  - R (restart), I (intro) and Z (third-person camera) are editor-only.
- In the player executable, Shift+Esc or closing the window exits immediately. [C] — [kkrieger_main.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/player_kkrieger/kkrieger_main.cpp)
- In menus: arrow keys, Enter or left mouse to select, Backspace or Esc to go back. [C] — [kdoc.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kdoc.cpp)

### Inferences
- "Y" for fly mode sits where Z is on a German QWERTZ keyboard, which fits a German team's debug habits.
- Because lekktor stripped unexecuted code, cheat and debug keys that weren't pressed during the training run (K, Y, M+N) may not work in the 96k release. Only M+number is confirmed by a player-facing source.

### Gaps
- No source confirms the 2004 readme's own key list. The readme text was unreachable; mirror pages only quote its system requirements.
- Mouse sensitivity defaults are unknown.

## Q8. Known bugs and quirks (lekktor and others); party vs later builds

### Takeaway
Lekktor, the coverage-based code stripper, caused documented bugs: cursor-up does not work in the start menu, enemy projectiles reportedly do no damage, and part of the collision-resolution code is missing. A separate "unnoticed build error" caused severe shadow bugs (an overly dark image) on GeForce4 and Radeon 8500/9000 cards, plus an "everything is red" bug on some NVIDIA setups. Players report getting stuck in doors and walls. The game was never released beyond "beta", and the promised final version (no 96k limit, target under 128 KB) never shipped.

### Cited Findings
- About lekktor [S] — [ryg blog](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/):
  - Fabian "ryg" Giesen describes it as a source-level tool. It first instrumented the code to measure coverage during a trial play-through, then removed code that never ran.
  - He calls it "a terrible hack" and a last-ditch effort.
  - The team tried to mark "taboo" code sections, but got sloppy under stress.
  - It saved about 4.5 KB, which met their goal.
- Lekktor bugs ryg lists [S] — [ryg blog](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/):
  - In the start menu, cursor-down works but cursor-up does not, because the tester never pressed cursor-up.
  - Part of the collision resolution code disappeared because the trial run never used it.
  - A second secondary source repeats the cursor-up story. [S] — [Data-Oriented Design](https://www.dataorienteddesign.com/site.php?postid=98)
- Enemy shots: a search summary of ryg's post says enemy shots deal no damage in the released version [S] — [ryg blog](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/). A Hacker News comment gives the same reason: the small enemies at the start can hurt you, but the tester was never hit by an enemy shot [S] — [Hacker News](https://news.ycombinator.com/item?id=9251477).
  - **Partial conflict:** StrategyWiki tells players to strafe to dodge the medium walker's projectile [S] — [StrategyWiki Enemies](https://strategywiki.org/wiki/.kkrieger/Enemies). Verify against the original wording.
- ryg also says lekktor never had enough information to work out static call relationships, and getting it running on the current code took 1–2 hours. He concludes kkrieger was a poor game with or without these bugs. [S] — [ryg blog](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/)
- In the branch code the operator section is wrapped in `#pragma lekktor(on)` and `lekktor(off)` markers. [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp), [kkrieger_main.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/player_kkrieger/kkrieger_main.cpp)
- Developer notice, quoted on forums [S] — [i4Games forum](http://www.i4games.eu/forum/t4818-.kkrieger-and-.debris), [CCleaner forum](https://community.ccleaner.com/t/1mb-fps/5332):
  - An "unnoticed build error" in the released version causes severe shadow bugs on GeForce4 and Radeon 8500/9000. The game stays playable but everything is far too dark.
  - Some NVIDIA card and driver combinations show an "everything is red" bug.
  - The beta was cut down to fit 96 KB; a final version would not be bound by that limit but would aim to stay under 128 KB.
- Official minimum specs: 1.5 GHz Pentium 3 or Athlon, 512 MB RAM, a GeForce4 Ti or Radeon 8500 (or newer) with pixel shader 1.3 (ideally 128 MB VRAM), sound hardware, and DirectX 9.0b. [S] — [IzzYgames](https://www.izzygames.com/kkrieger-t7838.html), [i4Games forum](http://www.i4games.eu/forum/t4818-.kkrieger-and-.debris)
- Pouet reports:
  - Very low frame rates on a GeForce4 Ti 4200 and jerky play on a Radeon 9600 Pro.
  - One comment, citing flipcode, says the shadows are stencil (volume) shadows rendered at a quarter of the resolution to save fill rate, which explains their blocky look.
  - Players got stuck in doors and in a wall, and could be locked out of a room after its door closed.
  
  [S] — [pouet.net prod 12036](https://www.pouet.net/prod.php?which=12036)
- Release status [S]:
  - The pouet entry is titled ".kkrieger [beta]", and a pouet thread asks ".kkrieger final ?". — [pouet.net prod 12036](https://www.pouet.net/prod.php?which=12036), [pouet thread](https://www.pouet.net/topic.php?which=2316&page=2)
  - Wikipedia says the game was never fully released. — [Wikipedia](https://en.wikipedia.org/wiki/.kkrieger)
  - In a Game Developer interview (12 April 2005, Howard Wen), Giesen calls it a beta whose code and content were cut to fit 96 KB. — [Game Developer interview](https://www.gamedeveloper.com/design/interview-frugal-fragging-with-i-kkrieger-i-)
- A browser port says it targets the Breakpoint 2004 beta with its original renderer: four lights per frame, one half-resolution shadow mask, and one four-light pass per mesh. It notes that the later public source renders differently from the beta. [S] — [kkrieger-wasm (GitHub)](https://github.com/MasonDye/kkrieger-wasm)
- The fr_public README says the published kkrieger tree is not the original code and includes changes made more than a year after release. [C] — [fr_public README](https://github.com/farbrausch/fr_public/blob/master/README.md)
- Other quirks visible in the branch code [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp):
  - key 9 selects the first gun
  - armor never depletes
  - your own explosions hurt you at half strength
  - death means respawning at a checkpoint, never game over
  - K damages you and Y toggles fly mode

### Inferences
- The missing collision-resolution code is a plausible cause of the "stuck in doors or walls" reports. No source draws that link explicitly.
- If enemy projectiles really do no damage, nearly all real damage comes from melee (small and horned walkers, close-range giants). That would explain why no-damage runs are feasible, though their descriptions still call them hard.
- "Party version vs. later builds": every source treats the Breakpoint release as "the beta". I found no evidence of a separately distributed fixed build, and the developers' notice about the build error suggests the bug was documented rather than patched. The older data revision (1467, simpler menu with an FPS counter) against `kkrieger.k` and 3383 (full options menu) shows that the content kept changing, but I cannot tie a revision to a public release.

### Gaps
- The exact original wording of ryg's lekktor examples, beyond the cursor-up bug, could not be checked directly; the page fetch was blocked.
- I found no changelog listing differences between the Breakpoint party build and any later download (e.g. theprodukkt.com builds); web.archive.org was unreachable.

## Q9. What longplays, speedruns and guides reveal: times, routes, cheats, debug keys

### Takeaway
StrategyWiki is the only structured player guide (controls, enemies, walkthrough). YouTube has full longplays and challenge runs: no-damage, all enemies destroyed, pistol-only and assault-rifle-only. I found no speedrun.com board. The M+1–9 checkpoint teleport is a player-documented cheat. The branch code adds M+N (full refill), K (self-damage) and Y (fly).

### Cited Findings
- StrategyWiki has .kkrieger pages for Controls, Enemies, Walkthrough and Weapons (the Weapons page was not readable). [S] — [StrategyWiki](https://strategywiki.org/wiki/.kkrieger)
- YouTube videos [S]:
  - ".KKRIEGER - No Damage Clear - All Destroyed": free version, keyboard and mouse; the description says it was harder than expected. — [YouTube](https://www.youtube.com/watch?v=tou-6lVH9MA)
  - VoltinSportage, "Pistol Only and No Damage Run". — [YouTube](https://www.youtube.com/watch?v=d3OpVIH8zS4)
  - VoltinSportage, "Assault Rifle Only and No Damage Run". — [YouTube](https://www.youtube.com/watch?v=nSDekem82NM)
  - A longplay titled ".Kkrieger: The 96KB First-Person Shooter - Full Walkthrough". — [YouTube](https://www.youtube.com/watch?v=3UCI0nZpMNQ)
- Cheats and debug keys:
  - M1–M9 respawn at the checkpoints [S] — [StrategyWiki Controls](https://strategywiki.org/wiki/.kkrieger/Controls)
  - M+N full refill, K self-damage and Y fly toggle [C] — [kkriegergame.cpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/kkriegergame.cpp)
- Route note: you can run past the giant robot in the narrow corridor. [S] — [StrategyWiki Walkthrough](https://strategywiki.org/wiki/.kkrieger/Walkthrough)
- Completion time: the only explicit figure is "under 30 minutes". [S] — [Acid-Play](https://acid-play.com/download/kkrieger)

### Inferences
- The pistol-only run means the unlimited-ammo starting gun is enough to finish the game.
- "All Destroyed" means every enemy can be killed, which suggests spawners stop eventually.

### Gaps
- No speedrun.com listing or world-record times were found.
- Longplay and run durations, chapter lists and transcripts could not be retrieved, because search results show no runtimes and YouTube pages could not be fetched.
- Whether K, Y and M+N work in the 2004 96k executable has not been tested. Running the original executable, or decoding the Para and monster operator values from `werkkzeug3_kkrieger/data/*.k`, would settle this and the missing numbers.
