---
trigger: always_on
---

# Hearthholm Mod — Mandatory Engineering & Gameplay Rules

Always follow these rules whenever modifying the Hearthholm Minecraft mod (`minecraft/mods/hearthholm/`):

1. **Crafting Recipes — Use Material Tags, Never Hardcode Oak**
   - Never hardcode `minecraft:oak_planks`, `minecraft:oak_log`, `minecraft:oak_slab`, etc. when any wood type should work.
   - Always use vanilla tags (`#minecraft:planks`, `#minecraft:logs`, `#minecraft:wooden_slabs`, `#minecraft:small_flowers`).

2. **Founder's Chronicle Recipe Book Must Stay In Sync**
   - Every time you add or modify any recipe in `data/hearthholm/recipe/*.json`, ALWAYS update/regenerate `assets/hearthholm/recipe_book.json` so players can see the recipe in the in-game Chronicle book (Chapter 10).

3. **Survival-Friendly Blueprints**
   - Never use Silk-Touch-only blocks like `minecraft:grass_block` in building blueprints — use `minecraft:dirt`.
   - Group interchangeable decorative blocks via `Blueprint.anyKey` (`bed`, `wool`, `carpet`, `flower`) so blueprints ask for "Any flower" instead of 5 separate flower species.

4. **Doors, Double Doors, Fence Gates & Palisade Gates**
   - Settler movement, pathfinding, and barrier-opening goals must support ALL three: `FenceGateBlock`, `PalisadeGateBlock`, and hand-openable `DoorBlock` (including paired double doors and double palisade gates).
   - When opening a `FenceGateBlock`, NEVER rotate its `FACING` 90° perpendicular to the fence line — ONLY flip 180° (`current == mobDir.getOpposite()`) so animal pens never get broken open.
   - Include `ItemTags.FENCE_GATES` (and all other wooden tags) in `Blueprint.woodGroup` so blueprints never require oak-only fence gates.
   - Hostile mobs (zombies, raiders) and animals must remain strictly blocked by closed fence gates and palisade gates.
   - Guards/warriors must be able to detect surface threats right outside palisade walls/gates (without chasing cave mobs underground) and sally out through palisade gates.

5. **Settler Navigation & Tavern Seats — Zero Oscillation**
   - Never cancel a healthy advancing A* path on a short timer (accept progressive partial paths for long distances).
   - Never alternate left/right detour waypoints on every arrival (causes ping-pong / running in circles).
   - Never enforce `requireIndoors` (`!canSeeSky`) on detour waypoints (traps settlers under roof overhangs).
   - Keep settler `FOLLOW_RANGE >= 64` so A* plans full paths around large buildings.
   - Never allow outdoor or roof `StairBlock`s to qualify as tavern seats (`Tavern.isSeat`).

6. **Git & Live Minecraft Safety**
   - Never run `git push` unless the user explicitly asks; make clean local commits.
   - Never launch playtests or modify `.minecraft/mods` while the user's Minecraft client is running.
   - Explain changes to the user in plain, non-technical Russian.
