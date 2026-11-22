# AIGOOGLE — Minecraft Java mods (Fabric, MC 26.x)

- Project skills live in `.claude/skills/` (sources: `.claude/skills/SOURCES.md`).
- For any non-trivial task, follow the `plan-first` skill: understand → ask key questions → plan → build.
- Keep token use low: targeted reads, short outputs, concise answers.
- The user writes in Russian — reply in Russian.
- Mods live in `minecraft/mods/<modid>/`; start any mod task with the `minecraft-launcher-run` skill (toolchain, which
  skill for what, packaging for the official launcher). Hearthholm: read `minecraft/mods/hearthholm/HANDOFF.md` first.
- Gradle and test runs: write output to a file and show only errors (`> /tmp/b.log 2>&1; grep -iE 'error|FAIL' /tmp/b.log | head`).
- Other projects moved out: video studio → `OpeRaGTX/video-studio`, Roblox game → `OpeRaGTX/roblox-game`.

## Hearthholm Engineering & Design Rules (Mandatory)
1. **Recipes — always use wood/material tags**: Never hardcode `minecraft:oak_planks` or `minecraft:oak_log` when any wood should work — always use `#minecraft:planks`, `#minecraft:logs`, `#minecraft:wooden_slabs`, `#minecraft:small_flowers`, etc.
2. **Chronicle Recipe Book sync**: Whenever adding or changing any file in `data/hearthholm/recipe/*.json`, ALWAYS regenerate `assets/hearthholm/recipe_book.json` so every craftable item/block appears in the in-game Founder's Chronicle (Chapter 10).
3. **Survival-friendly blueprints**: Never put Silk-Touch-only blocks like `minecraft:grass_block` in blueprints — use `minecraft:dirt`. Use `Blueprint.anyKey` groups (`any bed`, `any wool`, `any carpet`, `any flower`) so players don't have to farm 5 specific flower types for one building.
4. **Doors, double doors, fence gates & palisade gates**: Any settler movement/door logic must support ALL three (`FenceGateBlock`, `PalisadeGateBlock`, and hand-openable `DoorBlock`, including double doors/gates), while keeping zombies/raiders/animals strictly blocked by closed gates.
5. **Settler pathfinding (no oscillation, no premature cancellation)**: Never cancel an active advancing A* path on a short timer, never alternate left/right detour waypoints on arrival, never enforce `requireIndoors` (`!canSeeSky`) on detour tiles (roof overhangs trap settlers!), and keep civilian `FOLLOW_RANGE >= 64`. For seats/furniture, never let `StairBlock` match roof or exterior stairs.
6. **Git & live Minecraft safety**: Never `git push` unless explicitly asked; commit locally. Never run playtests or touch `.minecraft/mods` while the user's Minecraft client is running.
