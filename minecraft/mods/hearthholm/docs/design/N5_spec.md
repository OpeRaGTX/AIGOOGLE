# N5 — New village buildings (spec by the orchestrator)

Goal: 13 new blueprints that make the village look like a real place and that each **do something** through the
blocks they contain. The mod recognises function by blocks (rooms, work sites, beds, tavern seats), so a new building
mostly needs a good blueprint built from existing blocks. Only 4 light-weight "building bonuses" need new code.

## Hard rules
- `blueprints/index.json`: **append only** (construction stakes store an index). Never reorder.
- `BlueprintLibrary.TIER` is a `Map.of` with 10 entries (the max) → switch to `Map.ofEntries`.
- CLAUDE.md rules 3 and 6: no Silk-Touch-only blocks (`grass_block`, `podzol`, `mycelium`, `ice`); use `anyKey` groups
  for beds/wool/carpets/flowers; no lantern under `slab[type=top]`; every functional settlement block a builder places
  (work sites, ledgers, bells, gates, workshops) must register through `PlaceBlock` (already generic, check it).
- Survival cost: each blueprint ≤ ~350 blocks, mostly cheap (planks/logs/cobble/stone bricks/glass). Wood via any-wood
  variants (blueprints already accept wood variants through `Blueprint.isWoodVariant`; still prefer oak/spruce ids in
  the palette, as existing files do).
- Use only blocks that exist (vanilla 26.3 + `assets/hearthholm/blockstates/*`). Verify each palette entry parses:
  a unit check that `BlueprintLibrary.get(id) != null` for all ids.
- Footprints 7x7 … 13x11, height ≤ 9. Doors are wooden `DoorBlock` (settlers open only those). No vanilla fence gates
  as entrances.
- Labels: `blueprint.hearthholm.<id>` + short description key `blueprint.hearthholm.<id>.desc` via `tools/gen_lang.py`
  (EN + RU). Show the description wherever the blueprint list already shows a label if a desc line fits; otherwise
  only the chronicle.

## The 13 buildings (id — tier — key blocks — purpose)
Tier indices: camp 0, hamlet 1, village 2, town 3. "rare" = locked until a blueprint scroll (expedition reward) or tier 3.

| # | id | tier | key blocks | purpose |
|---|----|------|-----------|---------|
| 1 | `woodshed` | 0 | `firewood_pile`×3, chests, roof | fuel store for winter heating (N7); chests near it get role "fuel" if a chest-role system exists, otherwise plain storage |
| 2 | `bakery` | 1 | `cook_stove`, `counter`, `plate_bread`, `sign_cook`, furnace/smoker | cook work site building |
| 3 | `smithy` | 1 | `smith_anvil`, `sign_smith`, furnace + blast furnace, `weapon_rack` | smith building (smelting ore+coal, N2) |
| 4 | `carpenter_shop` | 1 | `carpenter_bench`, `sign_carpenter`, `crate`, `wall_shelf` | carpenter building |
| 5 | `herbalist_hut` | 1 | `herbalist_table`, `hanging_herbs`, `flower_box`, any flower | herbalist building |
| 6 | `greenhouse` | 2 | glass roof+walls, farmland + water, `farm_marker` inside | sheltered farm → 50% growth in winter (N7 `Seasons.isSheltered`) — verify the blueprint's interior counts as sheltered |
| 7 | `mason_yard` | 2 | `mason_table`, `sign_mason`, stonecutter, stone piles | mason building |
| 8 | `stable` | 2 | fenced stalls, hay bales, `herd_marker`, water trough | horses/herd; cavalry mounts live here |
| 9 | `chapel` | 2 | `memorial_stone`, `candles`/`candlestick`, benches, stained glass | **bonus**: residents within 8 blocks at dusk get a small mood thought "prayed" once/day |
| 10 | `school` | 2 | `cradle`×2, benches, `bulletin_board`, bookshelf, lectern | **bonus**: children (N8) in it grow 20% faster; elders teaching here count as mentors |
| 11 | `bathhouse` | 3 | water pool (source blocks, ≤ 1 deep), cauldrons, stone bricks | **bonus**: residents who pass through get "clean" thought (+mood) once/day; rare |
| 12 | `library` | 3 | bookshelves (≥ 12), lectern, `wall_shelf`, `candlestick` | **bonus**: +10% profession XP for residents who sleep within 24 blocks; rare |
| 13 | `manor` | 3 | 2-storey big house (4 beds, any bed), `rug_red`, `long_table`, fireplace with `chimney_cap` | high-comfort housing; rare |

Tier map additions: woodshed 0, bakery 1, smithy 1, carpenter_shop 1, herbalist_hut 1, greenhouse 2, mason_yard 2,
stable 2, chapel 2, school 2, bathhouse 3, library 3, manor 3.

Rare blueprints: `bathhouse`, `library`, `manor` → put them in `ExpeditionRewards.RARE_BLUEPRINT_IDS` (the N9 hook)
**and** keep tier 3 as the normal unlock. Check how `isUnlocked(id, tier, bought)` and `civic.unlocked` relate (the
expedition hook writes `civic.unlocked`; make sure the blueprint list actually treats `civic.unlocked` as unlocked —
if it uses a different "bought" collection, wire them together in one place).

## Building bonuses (new code, small)
New class `town/BuildingBonuses.java` (server, stateless):
- detection: cached per settlement, recomputed at most once per in-game hour or on `discoverWorkSites`/room rescan —
  **never** scan blocks per tick. Detect a building by a signature inside a settlement room (existing room detection
  in `Settlement`, see how tavern/HOUSING rooms are classified): chapel = room with `memorial_stone` + ≥2 candles;
  school = room with cradle + lectern; bathhouse = ≥4 water source blocks + cauldron in a room; library = ≥12
  bookshelves in a room. Store results transiently (not saved) as `Map<String, List<BlockPos>>` per settlement id,
  cleared on server stop.
- effects hook into existing systems: thoughts (mood system), Families child growth (N8 `Families`), XP gain path.
  Read how each is implemented and add the smallest hook. All numbers in `Balance` (int).
- Goals tab (N1 `TierGoals`): no new rows required; optional hint line "built: chapel, school…" in the Overview only if
  space exists. Do NOT add a Town Hall tab.

## Chronicle
`assets/hearthholm/recipe_book.json` is for recipes — no new recipes are expected in N5. If the Founder's Chronicle has
a buildings chapter (check `ChronicleScreen`/book data), add the 13 entries with their tier and purpose.

## Test `HH_FAST_N5` in HearthholmClientTest
1. Every new id parses (`BlueprintLibrary.get != null`), index order of the 17 old ids unchanged.
2. Required tiers as in the table; rare ones locked at tier 2, unlocked after adding to `civic.unlocked`.
3. Build each blueprint instantly (use the existing test helper that pastes a blueprint, or `Blueprint` ops) on a
   flat area, take screenshots of all 13 in a row/grid from 2–3 angles (`hh_n5_*.png`), plus a survival-style check
   that no palette entry is Silk-Touch-only.
4. Builder settler builds one small one (`woodshed`) from a construction stake end-to-end (regression of the build
   pipeline with new palette blocks).
5. Bonuses: chapel thought applied; school speeds a child's growth counter; library XP multiplier; greenhouse interior
   `Seasons.isSheltered == true`.
Regressions: HH_FAST_N1, HH_FAST_N9 (expedition can now give a scroll), the existing blueprint/builder wave test
(find it: grep `HH_FAST_` for builder/blueprint tests).

## Docs
`docs/design/N5.md` (what was built, deviations), `docs/waves/N5.md`, HANDOFF.md line, screenshots copied to
`docs/screenshots/`.
