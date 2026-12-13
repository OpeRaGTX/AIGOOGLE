# AIGOOGLE — Minecraft Java mods (NeoForge, MC 26.x; Hearthholm moved from Fabric on branch `neoforge-port`)

- Project skills live in `.claude/skills/` (sources: `.claude/skills/SOURCES.md`).
- For any non-trivial task, follow the `plan-first` skill: understand → ask key questions → plan → build.
- Keep token use low: targeted reads, short outputs, concise answers.
- The user writes in Russian — reply in Russian.
- Mods live in `minecraft/mods/<modid>/`; start any mod task with the `minecraft-launcher-run` skill (toolchain, which
  skill for what, packaging for the official launcher). Hearthholm: read `minecraft/mods/hearthholm/HANDOFF.md` first.
- Gradle and test runs: write output to a file and show only errors (`> /tmp/b.log 2>&1; grep -iE 'error|FAIL' /tmp/b.log | head`).
- Hearthholm (NeoForge, ModDevGradle) from `minecraft/mods/hearthholm`, with `JAVA_HOME=/opt/jdk-25`:
  build `./gradlew build`; server boot check `bash ../../tools/run-neoforge-server.sh .`;
  one test wave `HH_FAST_W9=1 bash ../../tools/run-client-test.sh . /tmp/ct.log` (exit 0 = PASS, never the whole suite at once);
  server GameTests (navigation) `./gradlew runGameTestServer`;
  package `bash ../../tools/package-mod.sh .` → `minecraft/dist/*-neoforge.zip` (player installs NeoForge from neoforged.net).
- Other projects moved out: video studio → `OpeRaGTX/video-studio`, Roblox game → `OpeRaGTX/roblox-game`.

## Hearthholm Engineering & Design Rules (Mandatory)
1. **Recipes — always use wood/material tags**: Never hardcode `minecraft:oak_planks` or `minecraft:oak_log` when any wood should work — always use `#minecraft:planks`, `#minecraft:logs`, `#minecraft:wooden_slabs`, `#minecraft:small_flowers`, etc.
2. **Chronicle Recipe Book sync**: Whenever adding or changing any file in `data/hearthholm/recipe/*.json`, ALWAYS regenerate `assets/hearthholm/recipe_book.json` so every craftable item/block appears in the in-game Founder's Chronicle (Chapter 10).
3. **Survival-friendly blueprints**: Never put Silk-Touch-only blocks like `minecraft:grass_block` in blueprints — use `minecraft:dirt`. Use `Blueprint.anyKey` groups (`any bed`, `any wool`, `any carpet`, `any flower`) so players don't have to farm 5 specific flower types for one building.
4. **Doors, palisade gates & vanilla fence gates (STRICT)**: Settlers open ONLY `PalisadeGateBlock` and wooden `DoorBlock` (including double doors/gates). **NPCs MUST NEVER open or path through vanilla `FenceGateBlock`s** — herders & beekeepers use 6-block reach across closed fences instead.
5. **Custom block pathfinding & zero oscillation**: Any custom solid block with a non-16×16×16 shape (`PalisadeBlock` 0..24, tables, flower boxes, desks, workstations) MUST override `isPathfindable` (and `PalisadeBlock` returns `PathType.FENCE` in `WalkNodeEvaluatorMixin`) so A* never treats walls/furniture as `PathType.OPEN` air. Never cancel healthy A* paths on a timer, never ping-pong left/right detours, never use `requireIndoors` on detours, keep `FOLLOW_RANGE >= 64`, and never count roof/outdoor `StairBlock`s as tavern seats.
6. **Builder-placed settlement blocks & blueprint support**: `PlaceBlock` must register `WorkSiteBlock` / `PalisadeGateBlock` / `WorkshopBlock` / `WarehouseLedgerBlock` / `AlarmBellBlock` with the settlement (and `Settlement.discoverWorkSites` catches existing saves). Never hang lanterns under `slab[type=top]` (`canSurvive == false`); use `slab[type=bottom]` or full blocks.
7. **Git & live Minecraft safety**: Commit and push finished, tested work to the current working branch (`neoforge-port` for Hearthholm) without asking; never force-push, never push to other branches, never commit GEMINI.md. Never run playtests or touch `.minecraft/mods` while the user's Minecraft client is running.
8. **Three languages (STRICT)**: every new player-facing string ships in English, Russian AND Ukrainian — a `(en, ru, uk)` tuple in a `tools/*_texts.py` module (see `onb_texts.py`); older strings take Ukrainian from `tools/uk/*.tsv`. `tools/gen_lang.py` writes `en_us`/`ru_ru`/`uk_ua.json` and fails on any key without Ukrainian, mismatched `%s` placeholders, Russian-only letters (ыэъё) or Latin glued to Cyrillic.
