# .kkrieger (2004, .theprodukkt / Farbrausch): history, team, release, reception and legacy

*Compiled 2026-12-09. Source-access note for the report writer: this session's network policy blocked direct page access to Wikipedia (en/de), pouet.net, demozoo.org, web.archive.org and the GitHub API. Items tagged **[primary, inspected]** were read directly from the original 2004 release files (the unmodified copy kept in the kznsq/kkrieger-web repo, fetched from raw.githubusercontent.com) or from farbrausch's own fr_public source repository. Items tagged **[snippet]** come from search-engine summaries of the cited page; the page itself could not be opened, so wording and numbers there should be treated as unverified secondary reporting.*

## 1. Who were .theprodukkt, how did they relate to Farbrausch, and who did what?

### Takeaway
.theprodukkt was a Farbrausch offshoot (described in 2004 as a "subdivision" of Farbrausch; by 2006 a Hamburg company, ".the produkkt GmbH"). Its 2004 readme credits four core members (fiver2, Chaos, giZMo, ryg) plus two freelance sound contributors (wayfinder, kb). The full names and roles below come straight from the original readme and farbrausch's 2012 source release.

### Cited Findings
- **Release header (2004):** the original readme is titled ".kkrieger, chapter I - Beta Version", subtitled ".a game in 96k", "by .theprodukkt", "(released at breakpoint 2004)". It gives www.theprodukkt.com as the homepage and fanmail@theprodukkt.com as the contact address. **[primary, inspected]** — [original readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
- **Detailed credits in the 2004 readme. [primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
  - .theprodukkt members:
    - **Thomas "fiver2" Mahlke:** concept, direction, textures, level geometry and lighting.
    - **Dierk "Chaos" Ohlerich:** editor, texture generator, game, physics, collision, and the 'lekktor' tool.
    - **Christoph "giZMo" Muetze:** character design, animation, weapons, items, special FX.
    - **Fabian "ryg" Giesen:** mesh generator, material/lighting systems, 3D engine, and the 'kkrunchy' packer.
  - Listed as "freelancers":
    - **Sebastian "wayfinder" Grillmaier:** music, sound design, sound effects.
    - **Tammo "kb" Hinrichs:** sound synthesizer.
- **Who invented the generators:** the readme's FAQ says the concept of the texture and mesh generators came from fiver2. It also says the team does not claim the techniques are new inventions, only a well-chosen set of operations and parameters. **[primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
- **In-game credits (corroborating):** the game's werkkzeug3 project file contains these credit strings. **[primary, inspected: local clone of the repo]** — [fr_public werkkzeug3_kkrieger/data/kkrieger.k](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/data/kkrieger.k)
  - Column headers "DIRECTED / CODE / CODE / VISUALS / VISUALS" sit over "fiver2 / chaos / ryg / fiver2 / giZMo". That reads as: directed by fiver2, code by Chaos and ryg, visuals by fiver2 and giZMo.
  - There is a separate "kb / wayfinder" line.
  - Other strings: "copyright 2004 .theprodukkt", full-name strings such as "dierk 'chaos' ohlerich", "fabian 'ryg' giesen" and "christoph 'giZMo' muetze", and a menu item "exit .kkrieger".
  - Credit-event names include based, chaos, fiver2, gizmo, kb, kk, pno, ryg and way.
- **Contributor list in the 2012 source release.** It gives full names and handles, and adds tool attributions. **[primary, inspected]** — [fr_public README](https://raw.githubusercontent.com/farbrausch/fr_public/master/README.md)
  - Ryg: GenThree, kkrunchy, ktg, lekktor, RG2, werkkzeug3, werkkzeug3_kkrieger, altona, werkkzeug4.
  - Chaos: GenThree, lekktor, werkkzeug3, werkkzeug3_kkrieger, altona, werkkzeug4.
  - fiver2, who is also listed under the handle "theunitedstatesofamerica": werkkzeug3, werkkzeug4, debris, kkrieger.
  - giZMo: genthree, Candytron, RG2, werkkzeug3, debris, kkrieger.
  - Wayfinder: RG2, several 64k intros, debris, kkrieger.
  - kb: V2, RG2, altona, werkkzeug4.
  - Dennis "Exoticorn" Ranke is credited on the later werkkzeug3_kkrieger branch, but he is not in the 2004 game credits.
- **Ryg's own description:** his homepage says he wrote large parts of the texture generator, most of the mesh-generation code, the 3D engine, the material/lighting systems and the executable compressor. **[snippet]** — [ryg's Homepage (farbrausch.de/~fg)](https://www.farbrausch.de/~fg/)
- **Relationship to Farbrausch:**
  - In April 2004 Slashdot called .theprodukkt a subdivision of Farbrausch. **[snippet]** — [Slashdot, 2004-04-15](https://games.slashdot.org/story/04/04/15/1239203/first-person-shooter---under-100kbs-of-code)
  - English Wikipedia (current) calls it a "former subdivision" of Farbrausch. **[snippet]** — [Wikipedia: .kkrieger](https://en.wikipedia.org/wiki/.kkrieger)
  - Activision Blizzard's newsroom also calls it a subdivision of the German demogroup Farbrausch. **[snippet]** — [Activision Blizzard newsroom](https://newsroom.activisionblizzard.com/p/a-brief-history-of-the-worlds-smallest)
- **Company form (2006):** a PC WELT report on the Deutscher Entwicklerpreis 2006 credits the awards to ".the produkkt GmbH" of Hamburg for the kkrieger project (spelled "k.krieger" there). **[snippet]** — [PC WELT](https://www.pcwelt.de/?p=1123968)
- **Wikipedia status:** the English Wikipedia URL for ".theprodukkt" resolves to the "Farbrausch" article, so the group has no standalone article (it is a redirect). **[snippet: the search result's title]** — [en.wikipedia.org/wiki/.theprodukkt](https://en.wikipedia.org/wiki/.theprodukkt)
- **Group pages:** Demozoo has a separate group page for .theprodukkt. **[snippet]** — [Demozoo group 5827](https://demozoo.org/groups/5827/)

### Inferences
- The two "freelancers" (wayfinder and kb) were core Farbrausch sound people. Their separate listing suggests .theprodukkt was set up as a distinct, company-like unit, not simply the whole demogroup under another name.
- The name ".theprodukkt" looks like a play on Farbrausch's breakthrough intro fr-08 ".the .product" (2000). No source I could access confirms this, so it is my inference only.
- The executable name "pno0001.exe" and the "pno" credit event suggest a .theprodukkt numbering scheme (perhaps "produkkt number 0001"), parallel to Farbrausch's "fr-xx" numbering. This is unconfirmed.

### Gaps
- When .theprodukkt GmbH was founded and registered, who owned it, and when or whether it was dissolved: none of this was found. A Handelsregister lookup or an archived theprodukkt.com is needed, and archive.org was blocked here.
- I could not tell what the in-game credit events "based", "kk" and "pno" refer to.
- Pouet's and Demozoo's credits pages could not be opened directly.

## 2. Development timeline and the Farbrausch productions and tools that led to it

### Takeaway
.kkrieger was built mostly in spare time over roughly two years (about 2002 to April 2004). It used Farbrausch's in-house procedural toolchain, a lineage that began with the "generator" tool and V2 synth debuted in fr-08 (December 2000). It was made in the then-unreleased werkkzeug3 and finished with the kkrunchy packer and a last-minute dead-code stripper, lekktor. debris (fr-041) is a later werkkzeug3 production that came after kkrieger, not before it.

### Cited Findings
- **fr-08 ".the .product":** released 2000-12-28 and placed 1st in the The Party 2000 PC 64k intro compo. Demozoo notes it debuted "generator", Farbrausch's first procedural content-creation tool, and the V2 real-time synthesizer, and calls it a breakthrough for 64k intros. **[snippet]** — [Demozoo: fr-08](https://demozoo.org/productions/10103/); [pouet: fr-08](https://www.pouet.net/prod.php?which=1221)
- **Tool lineage per farbrausch's 2012 README. [primary, inspected]** — [fr_public README](https://raw.githubusercontent.com/farbrausch/fr_public/master/README.md)
  - **RG2 (RauschGenerator 2):** used for the 64k intros fr-013 flybye, fr-022 ein.schlag, fr-024 welcome to and fr-029 dopplerdefekt.
  - **GenThree:** used only for Candytron.
  - **werkkzeug3:** used for "tons of demos and intros", including fr-038 theta, fr-041 debris and the fr-033 texture lib. Its data folder holds the "source data for kkrieger".
  - **V2:** used for all Farbrausch intros, kkrieger and debris.
  - **kkrunchy:** the README includes version 0.23alpha. **lekktor** is flagged as hazardous to use.
- **Start date:**
  - Wikipedia says development began in mid-2002 with .werkkzeug, specifically the unreleased .werkkzeug3. **[snippet]** — [Wikipedia via WikiMili](https://wikimili.com/en/.kkrieger)
  - The April 2004 readme says the project started "two years ago" and consumed many hours of spare time. **[primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
  - **CONFLICT:** Activision Blizzard's newsroom says the team had worked on the concept since 2001 **[snippet]** ([Activision Blizzard](https://newsroom.activisionblizzard.com/p/a-brief-history-of-the-worlds-smallest)). Giant Bomb says "over two years" before the party **[snippet]** ([Giant Bomb](https://giantbomb.com/wiki/Games/kkrieger_Chapter_1)). One search summary also mentioned a 2000 start, but I could not attribute it to a source.
- **How it was made (Gamasutra interview):** the game was developed in spare time, so the main problems were design problems. The development tool was built primarily for the group's demoscene projects. **[snippet]** — [Game Developer/Gamasutra: "Interview: Frugal Fragging with .kkrieger"](https://www.gamedeveloper.com/design/interview-frugal-fragging-with-i-kkrieger-i-)
- **Language:** the readme's technical FAQ says .kkrieger is mostly C++, not assembler, with small assembler parts where useful, notably many MMX optimisations in the texture generator. It also rejects the "magical data compression machine" myth: the file stores the artists' creation steps instead. **[primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
- **Final crunch (late March to early April 2004):** in "Metaprogramming for madmen" (2012-04-08), Giesen describes lekktor. **[snippet]** — [fgiesen blog, 2012-04-08](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/)
  - Lekktor instrumented the code with code-coverage tracking so that code never executed could be removed.
  - It saved about 4.5 KB, which met the size target.
  - The search summary says the post also describes the outcome as a failure on the game side, i.e. it caused bugs. That wording needs checking against the post itself.
  - A later commentary and summary appear in [GIGAZINE, 2023-09-05](https://gigazine.net/gsc_news/en/20230905-kkrieger-96kb-fps/) **[snippet]**.
- **Lekktor in the published code:** the 2004 readme credits lekktor to Chaos **[primary]**. The kkrieger player config in the published branch has `sUSE_LEKKTOR 0` (lekktor disabled), `sLINK_VIRUZ2 1` (V2 soft-synth linked) and `sINTRO 1` ("compile for small size"). **[primary, inspected]** — [kkrieger_config.hpp](https://github.com/farbrausch/fr_public/blob/master/werkkzeug3_kkrieger/player_kkrieger/kkrieger_config.hpp)
- **Build time of the released executable:** the PE header timestamp of pno0001.exe is 2004-04-11 21:45:03 UTC, which is 23:45 CEST on the Sunday of the party. I measured this locally. **[primary, inspected]** — [pno0001.exe (unmodified copy)](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/pno0001.exe)
- **Work after the party:** farbrausch's README says the werkkzeug3_kkrieger tree comes from an SVN branch called "kkrieger" and includes changes made more than a year after the original release. It also says it is not the actual 2004 game code. **[primary, inspected]** — [fr_public README](https://raw.githubusercontent.com/farbrausch/fr_public/master/README.md)
- **.werkkzeug1:** .theprodukkt published .werkkzeug1 as a public tool, reportedly in mid-2004, after kkrieger. **[snippet]** — [pouet: .werkkzeug1](https://www.pouet.net/prod.php?which=12511); [Demozoo: .werkkzeug1](https://demozoo.org/productions/112458/)

### Inferences
- The chain runs from fr-08's "generator" (2000), through RG2 and GenThree (64k intros, 2001–2003), to werkkzeug3 (kkrieger, 2004), and later to debris and werkkzeug4/altona. It shows kkrieger as an outgrowth of tools built for 64k intros. The "96k game" category let them reuse that pipeline for interactive content.
- The 23:45 CEST timestamp on 11 April 2004, against the 12 April release date, fits the last-minute crunch Giesen describes. The PE timestamp records when the file was packed or linked; it is not proof of when the game was submitted.

### Gaps
- No date was verified for debris (fr-041). It is known only as a werkkzeug3/V2 successor production; Giesen's "Debris: Opening the box" post is dated [2012-02-13](https://fgiesen.wordpress.com/2012/02/13/debris-opening-the-box/).
- The exact release dates of werkkzeug1 and werkkzeug2 are unconfirmed, and so is the role of "fr-019".
- Concrete lekktor bug examples (e.g. which code paths disappeared) need the blog post itself, which could not be opened.

## 3. Breakpoint 2004: event, competition result, file, and versions

### Takeaway
.kkrieger won the 96K game competition at Breakpoint 2004 ("The Code Inside", 9–12 April 2004, Bingen am Rhein, Germany), with 334 points according to Demozoo. The released executable is **pno0001.exe, 97,280 bytes** (exactly 95 KiB, 1,024 bytes under the 98,304-byte "96k" limit). The only public build ever released is that "chapter I – Beta Version".

### Cited Findings
- **The event:** Breakpoint 2004 was themed "The Code Inside" and ran 9–12 April 2004 **[snippet]** — [Wikipedia: Breakpoint](https://en.wikipedia.org/wiki/Breakpoint_(demoparty)); [Demozoo: Breakpoint 2004](https://demozoo.org/parties/21/). It took place in Bingen, south-west Germany **[snippet]** — [Activision Blizzard](https://newsroom.activisionblizzard.com/p/a-brief-history-of-the-worlds-smallest); [Giant Bomb](https://giantbomb.com/wiki/Games/kkrieger_Chapter_1).
- **96K Game competition results per Demozoo**, based on the official results.txt from scene.org. **[snippet]** — [Demozoo: Breakpoint 2004](https://demozoo.org/parties/21/)
  1. .kkrieger — 334 points
  2. B-Clopd 3D — 297
  3. Raptor in Javascript — 172
  4. Cubes 50k — 86
- **CONFLICT on 3rd place:** Pouet's party page lists B-Clopd 3D 2nd and Cubes 50kb 4th, with no Raptor entry shown **[snippet]** ([pouet: Breakpoint 2004](https://www.pouet.net/party.php?which=450&when=2004)). A Doom9 forum thread from April 2004, quoting the scene.org results, lists Raptor in Javascript 3rd **[snippet]** ([Doom9 forum](https://forum.doom9.org/archive/index.php/t-74616.html)). Crest's party report says the compo was won by .theprodukkt, followed by "jtmk" **[snippet]** ([Crest report](http://crest.untergrund.net/bpoint2004.html)).
- **Release date:** Demozoo gives 12 April 2004, lists the info file as readme.txt, and gives the result as 1st in the Breakpoint 2004 96K Game compo. **[snippet]** — [Demozoo: .kkrieger (production 3543)](https://demozoo.org/productions/3543/)
- **File name and exact size. [primary, inspected, measured locally]** — [pno0001.exe](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/pno0001.exe)
  - The executable is `pno0001.exe`: a PE32 (GUI) Intel 80386 Windows executable of **97,280 bytes**.
  - SHA-1 of the copy: 29413afbc3a5b5fb03de428a546235559e3170b5. The hosting repo says the copy is unmodified.
  - Size arithmetic: 97,280 = 95 × 1024. The 96 KiB limit is 98,304 bytes, which leaves 1,024 bytes of headroom.
- **Size as reported elsewhere:**
  - Wikipedia gives 97,280 bytes **[snippet]** — [Wikipedia](https://en.wikipedia.org/wiki/.kkrieger)
  - Guinness World Records gives 97,280 bytes **[snippet]** — [Guinness: fewest bytes for an FPS](https://www.guinnessworldrecords.com/world-records/421923-fewest-bytes-for-a-first-person-shooter-fps-videogame)
- **CONFLICT / misreading to flag:** the readme FAQ says a kilobyte is 1024 bytes, so kkrieger is a "game in 96k" even though it is "actually 98304 bytes" **[primary]** ([readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)).
  - 98,304 is simply 96 × 1024, the size class. The real file is 97,280 bytes.
  - Some secondary summaries present 98,304 as the game's actual size **[snippet]** ([Activision Blizzard](https://newsroom.activisionblizzard.com/p/a-brief-history-of-the-worlds-smallest)).
  - Slashdot (2004) described it as "96KB zipped" **[snippet]** ([Slashdot](https://games.slashdot.org/story/04/04/15/1239203/first-person-shooter---under-100kbs-of-code)).
- **Contents of the release archive:** pno0001.exe, readme.txt and scene.org.txt. **[primary, inspected]** — [kkrieger-web README](https://github.com/kznsq/kkrieger-web)
  - scene.org.txt is the standard ftp.scene.org banner (scene.org "since 11 March 1996"; sponsor list), so the archive was distributed through scene.org. **[primary, inspected]** — [scene.org.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/scene.org.txt)
- **System requirements (2004 readme). [primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
  - 1.5 GHz Pentium III or Athlon.
  - 512 MB RAM.
  - GeForce4 Ti or Radeon 8500 or better with pixel shader 1.3 support, preferably 128 MB+ VRAM.
  - Sound hardware.
  - DirectX 9.0b.
  - The readme describes these as "relatively high-end".
- **Controls:** WASD to move, Space to jump, left mouse to shoot, 1–5 to switch weapons. M1–M9 respawn at fixed respawn points, which the readme notes also helps when stuck in collision. **[primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
- **Version naming:**
  - Pouet titles the production ".kkrieger [beta]" **[snippet]** — [pouet prod 12036](https://www.pouet.net/prod.php?which=12036)
  - Game databases use ".kkrieger: Chapter 1" **[snippet]** — [MobyGames](https://www.mobygames.com/game/31194/kkrieger-chapter-1/); [Giant Bomb](https://giantbomb.com/wiki/Games/kkrieger_Chapter_1)
  - A Chocolatey package versions it "2004.04" **[snippet]** — [Chocolatey](https://community.chocolatey.org/packages/kkrieger/2004.04)
  - The 2026-era browser port describes what it runs as the "Breakpoint 2004 beta" **[snippet]** — [MasonDye/kkrieger-wasm](https://github.com/MasonDye/kkrieger-wasm)
- **Post-party builds:** none found. Wikipedia says the game has never been fully released and remains in beta **[snippet]** — [Wikipedia](https://en.wikipedia.org/wiki/.kkrieger)

### Inferences
- The party release and the public "beta" appear to be one and the same build, pno0001.exe dated 11–12 April 2004. Every later description (Chocolatey "2004.04", ports of the "Breakpoint 2004 beta") points back to it. I found no evidence of a separate post-party bugfix build.
- The 1,024 spare bytes suggest the team stopped crunching once they were under the limit, which is consistent with lekktor's ~4.5 KB saving "meeting the target".

### Gaps
- The exact time of the compo or showing, the number of entries, and the official results.txt text could not be opened (scene.org and Demozoo were blocked).
- The original distribution archive's file name and size (zip) are unconfirmed.
- I could not verify whether theprodukkt.com ever hosted a different build. archive.org was blocked.
- The group behind B-Clopd 3D (possibly "jtmk", per Crest) is unconfirmed.

## 4. Was a full game planned, and what happened to it and to .theprodukkt?

### Takeaway
In April 2004 the team promised an uncut "final" version and described .kkrieger as the first chapter of a planned trilogy. Neither was ever released. Work continued internally for more than a year in an SVN branch. The entity became ".the produkkt GmbH" (Hamburg), which won two Deutscher Entwicklerpreis awards in 2006 for the project; I found no source on the company's later fate.

### Cited Findings
- **Promises in the readme (April 2004). [primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
  - The team admits they ran out of time for "the most important thing: gameplay".
  - They promise an uncut "final" version soon, with more kilobytes, enhanced content and fewer bugs.
  - They say .kkrieger is "designed as a trilogy", but could not say if or when later chapters would come.
  - They ask people not to send bug reports until the final version.
- **Gamasutra interview:** the current version is a beta with code and content cut to fit 96 KB, and it has "only very basic gameplay". **[snippet]** — [Game Developer/Gamasutra interview](https://www.gamedeveloper.com/design/interview-frugal-fragging-with-i-kkrieger-i-)
- **Current status (as of the article version indexed in 2026):** Wikipedia says the game was never fully released and remains in beta. **[snippet]** — [Wikipedia](https://en.wikipedia.org/wiki/.kkrieger); [Wikiwand mirror](https://www.wikiwand.com/en/.kkrieger)
- **Internal continuation:** the "kkrieger" SVN branch has changes from more than a year after release. The README remarks that game mode in that tree "might work" and that a close-to-original 2004 tree could probably still be dug up. **[primary, inspected]** — [fr_public README](https://raw.githubusercontent.com/farbrausch/fr_public/master/README.md)
- **Company in 2006:** ".the produkkt GmbH" of Hamburg received the Innovation prize and the Förderpreis (advancement/sponsorship prize) for kkrieger at the Deutscher Entwicklerpreis 2006. **[snippet]** — [PC WELT](https://www.pcwelt.de/?p=1123968); corroborated by [Wikipedia](https://en.wikipedia.org/wiki/.kkrieger) **[snippet]** ("Innovation and Advancement").
- **Later commercial use of the tools:** farbrausch's README says the later Altona/Werkkzeug4 code saw heavy use in several companies and went through real QA departments. **[primary, inspected]** — [fr_public README](https://raw.githubusercontent.com/farbrausch/fr_public/master/README.md)

### Inferences
- The project shifted from finishing the game to licensing and evolving the toolchain (werkkzeug1 public release in 2004, then werkkzeug3/4 and Altona used commercially). The 2006 Förderpreis may have been meant to fund further development; no follow-up release appeared. This is inference from the timeline, not a documented decision.

### Gaps
- I found no statement from the developers explaining why the final version and trilogy were abandoned.
- There is no record of .theprodukkt GmbH's liquidation or renaming. theprodukkt.com's history could not be checked (archive.org blocked).
- I found no German press coverage of the company beyond PC WELT 2006.

## 5. Reception: press, awards, numbers, criticisms

### Takeaway
.kkrieger became a mainstream tech-news curiosity within days. Slashdot ran it on 15 April 2004, followed by forums, flipcode and a Gamasutra interview. It later won two German developer awards (2006) and a Guinness World Records entry for the smallest FPS. Criticism, including the team's own, focused on thin gameplay, bugs and collision problems, steep 2004 hardware requirements, long generation/loading times and large RAM use.

### Cited Findings
- **Slashdot (2004-04-15), "First Person Shooter – Under 100KBs of Code":** points to the first beta of .kkrieger by .theprodukkt, "a subdivision of Farbrausch". Commenters joked it was smaller than the UT2004 readme. **[snippet]** — [Slashdot](https://games.slashdot.org/story/04/04/15/1239203/first-person-shooter---under-100kbs-of-code)
- **Community and technical forums (April 2004):** Doom9 forum thread ".kkrieger (a 3D Shooter in 96k)" **[snippet]** ([Doom9](https://forum.doom9.org/archive/index.php/t-74616.html)) and a CGTalk thread **[snippet]** ([CGSociety archive](http://forums.cgsociety.org/archive/index.php?t-138039.html=)). flipcode ran an Image of the Day attributed to Fabian Giesen on 2004-04-20 **[snippet: title only]** ([flipcode IOTD](https://www.flipcode.com/archives/04-20-2004.shtml)).
- **Gamasutra interview "Frugal Fragging with .kkrieger":** listed in the Wikidata entry for the game. The answers are marked "FG"; who that is cannot be confirmed from the snippets. **[snippet]** — [Game Developer](https://www.gamedeveloper.com/design/interview-frugal-fragging-with-i-kkrieger-i-); [Wikidata Q160083](https://www.wikidata.org/wiki/Q160083)
- **Awards:**
  - Breakpoint 2004 96K game compo, 1st place. **[snippet]** — [Demozoo](https://demozoo.org/productions/3543/); [MobyGames](https://www.mobygames.com/game/31194/kkrieger-chapter-1/)
  - Deutscher Entwicklerpreis 2006: Innovation prize and Förderpreis. **[snippet]** — [PC WELT](https://www.pcwelt.de/?p=1123968); [Wikipedia](https://en.wikipedia.org/wiki/.kkrieger). Anno 1701 and Gothic 3 were the big winners that year **[snippet]**.
  - Guinness World Records "Fewest bytes for a first-person shooter (FPS) videogame", at 97,280 bytes **[snippet]** ([Guinness](https://www.guinnessworldrecords.com/world-records/421923-fewest-bytes-for-a-first-person-shooter-fps-videogame)). Activision Blizzard's newsroom says it featured in Guinness World Records 2017 Gamer's Edition **[snippet]** ([Activision Blizzard](https://newsroom.activisionblizzard.com/p/a-brief-history-of-the-worlds-smallest)).
- **Scene.org Awards:** not confirmed. Crest's report notes that the Scene.org Awards for 2003 were held at Breakpoint 2004 **[snippet]** ([Crest](http://crest.untergrund.net/bpoint2004.html)). The visible part of Wikipedia's Scene.org Awards 2004 list does not mention .kkrieger **[snippet]** ([Wikipedia: Scene.org Awards](https://en.wikipedia.org/wiki/Scene.org_Awards)).
- **Game-database presence:** .kkrieger is catalogued as a commercial-style game entry, ".kkrieger: Chapter 1", on MobyGames, Giant Bomb, Kotaku's games pages, TheGamesDB and VideoGameGeek **[snippet]**. — [MobyGames](https://www.mobygames.com/game/31194/kkrieger-chapter-1/); [Giant Bomb](https://giantbomb.com/wiki/Games/kkrieger_Chapter_1); [Kotaku](https://kotaku.com/games/dot-kkrieger-chapter-1); [TheGamesDB](https://thegamesdb.net/game.php?id=55900)
- **Criticisms and limitations:**
  - **Self-criticism (2004):** no time for gameplay, known bugs, collision traps, and hardware requirements the readme calls "relatively high-end". The readme also says the approach costs "some expense in artistic freedom and loading times". **[primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)
  - **Loading time:** Wikipedia ties the long loading time to the procedural approach **[snippet]** ([Wikipedia](https://en.wikipedia.org/wiki/.kkrieger)). On modern hardware, the 2026 browser port reports 8–15 seconds of generation before play **[primary, inspected]** ([kkrieger-web README](https://github.com/kznsq/kkrieger-web)).
  - **Memory:** the game reportedly expands to about 300 MB of memory at runtime **[snippet]** ([Activision Blizzard](https://newsroom.activisionblizzard.com/p/a-brief-history-of-the-worlds-smallest)). Wikipedia separately reports a developer estimate of about 200–300 MB if the content were stored conventionally **[snippet]** ([Wikipedia](https://en.wikipedia.org/wiki/.kkrieger)). These are two different measures; don't conflate them.
  - **Lekktor side-effects:** code removed by coverage-based stripping caused game-side problems. **[snippet]** — [fgiesen, 2012-04-08](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/)

### Inferences
- Coverage was unusually broad for a demoscene release: Slashdot within three days, then Gamasutra, Guinness and national industry awards. That is consistent with the release's own disclaimer, which explicitly encouraged redistribution and inclusion on magazine cover CDs (see the readme's "disclaimer" section).

### Gaps
- **No download counts** or other quantitative popularity figures were found. Pouet thumbs and comment counts could not be retrieved because pouet.net was blocked.
- No contemporaneous heise/c't, Golem, Wired, Eurogamer or The Escapist articles surfaced in searches. One targeted heise search returned nothing relevant. Their existence is unverified, not disproven.
- The date of the Gamasutra interview and the interviewee's identity are unconfirmed. Wikidata implies 2004.
- A widely repeated claim of "about 10 minutes of gameplay" appeared in a search summary without a clear source, so it is not used as a finding.

## 6. Legacy, later careers, literature, and status in 2026

### Takeaway
Farbrausch open-sourced the toolchain and a kkrieger branch in April 2012, under BSD licences or public domain depending on the project. That release, together with Fabian Giesen's blog retrospectives, keeps .kkrieger a standard reference for extreme procedural content and size-coding. By 2026 the game is preserved mainly through community ports, notably WebAssembly/WebGL2 browser versions that run the unmodified 2004 executable's data. I found no official re-release or anniversary event.

### Cited Findings
- **Source release (April 2012).**
  - farbrausch published "a history of Farbrausch tools 2001–2011" as the fr_public repository, explicitly "**not** cleaned up". The original code is preserved under an "original" tag; as of 2012-04-16 the master branch builds with Visual Studio 2010. **[primary, inspected]** — [fr_public README](https://raw.githubusercontent.com/farbrausch/fr_public/master/README.md)
  - Licences are BSD or public domain, stated per project. **[primary, inspected]** — [fr_public README](https://raw.githubusercontent.com/farbrausch/fr_public/master/README.md)
  - The README was updated in October 2014 for Altona2. **[primary, inspected]** — [fr_public README](https://raw.githubusercontent.com/farbrausch/fr_public/master/README.md)
  - Wikipedia: the 2012 release is under the 2-clause BSD licence or public domain. **[snippet]** — [Wikipedia via WikiMili](https://wikimili.com/en/.kkrieger)
- **Project data in the repo. [primary, inspected: local clone]** — [fr_public werkkzeug3_kkrieger/data](https://github.com/farbrausch/fr_public/tree/master/werkkzeug3_kkrieger/data)
  - kkrieger.k: 2,670,596 bytes, the werkkzeug3 editor document.
  - kkrieger3383.k: 2,850,792 bytes.
  - kkrieger3383.kx: 125,145 bytes, an exported data blob.
  - kkrieger6.v2m: 27,031 bytes, the V2 music module.
  - These come from the later branch, not the exact 2004 build.
- **Data licence:** the browser port states that the kkrieger3383.kx project data is CC-BY 3.0. **[primary, inspected]** — [kkrieger-web README](https://github.com/kznsq/kkrieger-web)
- **Author retrospectives:**
  - Giesen's "Debris: Opening the box" (2012-02-13) **[snippet]** — [fgiesen blog](https://fgiesen.wordpress.com/2012/02/13/debris-opening-the-box/)
  - Giesen's "Metaprogramming for madmen" (2012-04-08, lekktor and kkrieger) **[snippet]** — [fgiesen blog](https://fgiesen.wordpress.com/2012/04/08/metaprogramming-for-madmen/)
  - GIGAZINE recapped the lekktor story on 2023-09-05 **[snippet]** — [GIGAZINE](https://gigazine.net/gsc_news/en/20230905-kkrieger-96kb-fps/)
  - The Data-Oriented Design site discusses lekktor-style coverage data as a code-quality signal **[snippet]** — [dataorienteddesign.com](https://www.dataorienteddesign.com/site.php?postid=98)
- **Industry talk:** a GDC Vault session titled "Procedural Content Generation Taken to Extremes" surfaced in kkrieger-related searches. Its speaker, year and whether it covers kkrieger are unverified. **[snippet: title only]** — [GDC Vault 1012047](https://gdcvault.com/play/1012047/Procedural-Content-Generation-Taken-to)
- **Later popular retrospectives (2020s):**
  - Activision Blizzard newsroom feature "A brief history of the world's smallest first-person shooter" (date not retrieved) **[snippet]** — [Activision Blizzard](https://newsroom.activisionblizzard.com/p/a-brief-history-of-the-worlds-smallest)
  - RetroRGB, "kkrieger: fitting an FPS into 96 KB of storage" **[snippet]** — [RetroRGB](https://retrorgb.com/kkrieger-fitting-an-fps-into-96-kb-of-storage.html)
  - Dynamic Subspace (2024-07-30), around the 20th anniversary **[snippet]** — [dynamicsubspace.net](https://dynamicsubspace.net/2024/07/30/kkrieger-a-demoscene-first-person-shooter-thats-only-96k/)
  - A Japanese note.com essay about finding a German in-joke string ("wer das liest, ist rule") in the source **[snippet]** — [note.com](https://note.com/gstate_kamiya/n/nee74b7e1e2b5?hl=en)
  - A video documentary, "kkrieger: Making an Impossible FPS" **[snippet]** — [ghostarchive copy](https://ghostarchive.org/varchive/bD1wWY1YD-M)
- **Later career of Fabian "ryg" Giesen:**
  - He worked as a coder at RAD Game Tools in Kirkland, WA, mostly on graphics. He describes himself as a co-author of Oodle, now Epic Games Tools after Epic acquired RAD in late 2020. **[snippet]** — [fgiesen "About"](https://fgiesen.wordpress.com/about/); [fgiesen, 2024-08-08](https://fgiesen.wordpress.com/2024/08/08/oodle-kraken-etc-misconceptions/)
  - He studied computer science at the University of Bonn. **[snippet]** — [ryg's Homepage](https://www.farbrausch.de/~fg/)
  - **CONFLICT on when he joined RAD:** his homepage's December 2010 update says he had been at RAD over half a year, implying 2010, while a third-party blog says 2012. **[snippet]** — [ryg's Homepage](https://www.farbrausch.de/~fg/); [klimek.link](https://klimek.link/the-blog-of-fabian-ryg-giesen/)
  - MobyGames lists a Fortnite (2017) credit. **[snippet]** — [MobyGames: Fabian Giesen](https://www.mobygames.com/person/303977/fabian-giesen/)
- **Tammo "kb" Hinrichs:** still committing Farbrausch tool code in 2017. The newest commit in the local clone of fr_public is dated 2017-04-09, "wz4/screens4: new effects for Revision 2017". **[primary, inspected: local shallow clone]** — [fr_public](https://github.com/farbrausch/fr_public)
- **Status in 2026 (current):**
  - **kznsq/kkrieger-web** plays the original pno0001.exe in the browser. It unpacks the 2004 executable's data and runs it on Farbrausch's published player compiled to WebAssembly, with WebGL 2 and Web Audio. It ships pno0001.exe, readme.txt and scene.org.txt unmodified, under the readme's redistribution permission, with a hosted page at kznsq.github.io/kkrieger-web. **[primary, inspected]** — [kznsq/kkrieger-web](https://github.com/kznsq/kkrieger-web)
  - **MasonDye/kkrieger-wasm** is a WebAssembly/WebGL2 port of the Breakpoint 2004 beta "with its original 2004 renderer". **[snippet]** — [MasonDye/kkrieger-wasm](https://github.com/MasonDye/kkrieger-wasm)
  - **Other channels:** a GitHub mirror of the source **[snippet]** ([JohnCarter2021/kkrieger-werkkzeug3](https://github.com/JohnCarter2021/kkrieger-werkkzeug3)), a Chocolatey package **[snippet]** ([Chocolatey](https://community.chocolatey.org/packages/kkrieger/2004.04)), third-party Game Jolt uploads (unofficial) **[snippet]** ([Game Jolt](https://gamejolt.com/games/kkrieger/992934)), and Wikimedia Commons gameplay videos **[snippet]** ([Commons](https://commons.wikimedia.org/wiki/File:.kkrieger_gameplay.webm)).
- **Redistribution terms (2004, still governing the original binary):** the game is freeware and may be spread in original unmodified form free of charge, with credit to .theprodukkt. **[primary, inspected]** — [readme.txt](https://raw.githubusercontent.com/kznsq/kkrieger-web/main/web/original/readme.txt)

### Inferences
- The 2012 source release moved kkrieger's legacy from "impressive binary" to "studyable artifact". The 2020s ports needed detailed reverse engineering of differences between the 2004 executable and the later published source (e.g. the V2 synth rewrite and operator parameter changes). Preservation now relies on the community, not the original authors.
- Local evidence, no URL: the Linux AppImage the user uploaded in this session contains a native `player_kkrieger` binary (3,180,000 bytes) and a `kkrieger.kx` data file (125,071 bytes), with file dates of 21–22 November (2026). The player name matches the published fr_public `player_kkrieger` project. The data size is close to, but not identical with, fr_public's `kkrieger3383.kx` (125,145 bytes; 74 bytes difference). So it appears to be an unofficial community build derived from the 2012 source, not an official release. Its provenance is unknown.

### Gaps
- I found no official 2026 download page from Farbrausch or .theprodukkt, and theprodukkt.com's current status is unknown. scene.org and Demozoo download links could not be checked from this session.
- No official 20th-anniversary activity (April 2024) was found. Only third-party articles appeared.
- Academic citations of kkrieger (procedural content generation surveys, theses) were not researched within the tool budget, so treat this as unknown, not absent.
- Later careers of Dierk Ohlerich, Thomas Mahlke, Christoph Mütze, Sebastian Grillmaier and Tammo Hinrichs (beyond the 2017 commit) were not found.
- The speaker and year of the GDC Vault talk, and the publication date of the Activision Blizzard feature, are unverified.
