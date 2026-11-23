---
trigger: always_on
---

# Hearthholm Mod — Mandatory Engineering & Gameplay Rules

Always follow these rules whenever modifying the Hearthholm Minecraft mod (`minecraft/mods/hearthholm/`):

1. **Crafting Recipes — Use Material Tags, Never Hardcode Oak**
   - Never hardcode `minecraft:oak_planks`, `minecraft:oak_log`, `minecraft:oak_slab`, etc. when any wood type should work.
   - Always use vanilla tags (`#minecraft:planks`, `#minecraft:logs`, `#minecraft:wooden_slabs`, `#minecraft:small_flowers`).

2. **Founder's Chronicle Recipe Book Must Stay In Sync**
   - Every time you add or modify any recipe in `data/hearthholm/recipe/*.json`, ALWAYS update/regenerate `assets/hearthholm/recipe_book.json` (normalizing list ingredients to strings) so players can see every recipe in the in-game Chronicle book (Chapter 10).

3. **Survival-Friendly & Structurally Valid Blueprints**
   - Never use Silk-Touch-only blocks like `minecraft:grass_block` in building blueprints — use `minecraft:dirt`.
   - Group interchangeable decorative blocks via `Blueprint.anyKey` (`bed`, `wool`, `carpet`, `flower`) and include all wood tags (`ItemTags.FENCE_GATES`, buttons, pressure plates, etc.) in `Blueprint.woodGroup`.
   - Verify every attached block (`hanging=true` lantern, torch, ladder, flower, door) has a valid vanilla support block (`canSurvive == true`) — e.g., hanging lanterns MUST hang under a full block or `slab[type=bottom]`, NEVER under `slab[type=top]`!
   - When builders place settlement blocks (`WorkSiteBlock`, `PalisadeGateBlock`, `AlarmBellBlock`, `WarehouseLedgerBlock`, `WorkshopBlock`) via `PlaceBlock`, ALWAYS register them with the settlement (since `level.setBlock` bypasses `Block.setPlacedBy`), and keep `Settlement.discoverWorkSites` active for existing saves.

4. **Doors, Palisade Gates & Vanilla Fence Gates (STRICT)**
   - Settlers open ONLY Hearthholm `PalisadeGateBlock` and hand-openable wooden `DoorBlock` (including paired double doors and double palisade gates).
   - **NPCs MUST NEVER open or path through vanilla Minecraft `FenceGateBlock`s!** Closed vanilla fence gates stay 100% vanilla `PathType.FENCE` so livestock pens stay permanently sealed.
   - Herders and Beekeepers instead operate at **6-block reach** (`INTERACT_REACH = 6.0`, `PICKUP_REACH = 6.0`) cleanly across closed fences (feeding, shearing, culling, harvesting hives, collecting eggs/drops).
   - Hostile mobs (zombies, raiders) and animals remain strictly blocked by closed palisade gates and fence gates.
   - Guards/warriors detect surface threats right outside palisade walls/gates (`ignoreLineOfSight()` + surface filter, never chasing cave mobs underground) and sally out through palisade gates.

5. **Custom Block Pathfinding & Settler Navigation — Zero Wall-Bouncing or Oscillation**
   - ANY custom block with a non-16×16×16 collision shape (especially `PalisadeBlock` `0..24`, furniture, tables, desks, workstations, flower boxes, wells) MUST override `isPathfindable` (and `PalisadeBlock` MUST return `PathType.FENCE` in `WalkNodeEvaluatorMixin`), otherwise vanilla `BlockBehaviour.isPathfindable()` treats non-full-cube solid blocks as walkable `PathType.OPEN` air!
   - Never cancel a healthy advancing A* path on a short timer (accept progressive partial paths for long distances).
   - Never alternate left/right detour waypoints on every arrival (causes ping-pong / running in circles).
   - Never enforce `requireIndoors` (`!canSeeSky`) on detour waypoints (traps settlers under roof overhangs).
   - Keep settler `FOLLOW_RANGE >= 64` so A* plans full paths around large buildings.
   - Never jump blindly into 2-block-tall walls/palisades (`canStepUpAhead`).
   - Never allow outdoor or roof `StairBlock`s to qualify as tavern seats (`Tavern.isSeat`).

6. **Builder Construction Reach & Mounted Cavalry**
   - Keep general settler navigation (`MoveTo`, `SmartRouting`) unchanged when tuning Builders — give Builders extended construction reach (`canReachForBuild` / `ConstructionReach`) and a builder-only `hopNearBuild` scaffold fallback so they finish roofs and chimneys without circling houses.
   - `SettlerBrainGoal` MUST allow `settler.isCavalryMounted()` so mounted Cavalrymen run patrol, alarm, and party activities on horseback.
   - Always clear `horse.setEating(false)` and `horse.clearStanding()` every tick while ridden (`Cavalry.tickMounted`) — NEVER pass `0` to `setStanding(0)` (which sets `FLAG_STANDING=true` and freezes `AbstractHorse.isImmobile()`). Prioritize already-saddled free horses over unsaddled ones.
   - Apply cavalry charge damage atomically via temporary `ATTACK_DAMAGE` attribute modifier inside `doHurtTarget` (avoiding vanilla i-frame swallowing), then apply calibrated ~2-block ram knockback with `target.needsSync = true`.

7. **Caravan Trader & Traveling Tavern Master (Wave 5)**
   - **Caravan Trader NEVER sells blueprints.** Buying assortment shuffles every visit with limited per-item stock (`Settlement.caravanBought`), includes real MC 26.3 enchanted books at **50 marks** (`Balance.PRICE_ENCHANTED_BOOK = 50`) and occasional random collector mob spawn eggs at **100 marks** (`Balance.PRICE_COLLECTOR_EGG = 100`). Selling economy is tiered (easy bulk = `1` mark per large batch; mid/mod dishes = `2–4` marks; rare gems/treasures >= `5` marks sold strictly 1-by-1 per click) across both warehouse and player inventory.
   - **Traveling Master** (`TavernMasterEntity` / `TavernMasters`) visits valid taverns every 5 days (`PHASE_ARRIVING` -> `PHASE_IN_TAVERN` sitting via `SeatEntity.sit` -> 3-stage dialog: fine meal treat, mini-errand, reward choice of masterwork gift OR training any resident `+1★` -> `PHASE_DEPARTING` walk-out). Master obeys strict Rule 4: NEVER opens vanilla `FenceGateBlock`s!

8. **Git & Live Minecraft Safety**
   - Never run `git push` unless the user explicitly asks; make clean local commits (never commit `GEMINI.md`, which holds local Telegram credentials).
   - Never launch playtests or modify `.minecraft/mods` while the user's Minecraft client (`javaw`) is running.
   - Explain changes to the user in plain, non-technical Russian.
