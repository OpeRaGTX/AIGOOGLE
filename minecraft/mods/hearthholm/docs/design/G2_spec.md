# G2 — Ash forts in the world (spec by the orchestrator)

Goal: give players a reason to leave the town. Ashborn camps and forts appear in the wild, with a garrison, loot,
prisoners and a captain. Clearing one weakens the raids on your town and can turn the fort into your outpost.
Forts are also the main source of rift shards for the G1 gear.

**Design and art are Claude's.** Fort layouts are blueprint JSON files, and the new decor blocks get textures and
models from Claude. Gemini writes the code. **Do not start G2 until `docs/design/G2_assets.md` exists**: Claude adds
it with the assets after the G1 review.

## Kinds (layouts by Claude, in `data/hearthholm/blueprints/forts/`, existing `Blueprint` format)
| kind | size | garrison | loot |
|---|---|---|---|
| `ash_camp` (стоянка) | about 13×13: tents, a fire, 1 watch post | 3–4 raiders + 1 archer | 1 chest |
| `ash_fort` (форт) | about 27×27: palisade of charred logs, 2–4 towers, barracks, forge, cage with prisoners, captain's tent | 8–10 mixed + **captain** (a brute with the chieftain banner effect, weaker than the N6 chieftain) | 2–3 chests + the captain's chest |
| `ash_warcamp` (военный лагерь, rare, far) | about 35×35: double palisade, a rift core in the middle | 12+ and a rift that spawns wisps until closed | the best chest: shards, a rare blueprint scroll |

## Placement (no vanilla jigsaw; the same idea as `AshLair.buildIfLoaded`)
- A deterministic grid: the world is cut into regions of 40×40 chunks. Each region gets at most one fort, with a
  position from `seed ^ regionX ^ regionZ`. Kind chance: camp 55%, fort 35%, warcamp 10% (warcamp only ≥ 1500
  blocks from spawn).
- **Pending forts** live in a `SavedData` (`FortState`: pos, kind, rotation, built, garrison spawned, cleared,
  captured, last respawn day). A fort is built once all its chunks are loaded and the terrain check passes:
  - land only (no water/lava in the footprint);
  - height spread ≤ 6 (the blueprint gets a dirt foundation, as the builder's terrain prep already does);
  - ≥ 192 blocks from any settlement and ≥ 128 blocks from world spawn.
  If the check fails, try 2 other spots in the same region, then drop the region.
- Building is instant (server side, not by settlers). It never replaces block entities. Each fort records its
  bounding box, so the chunks are never processed twice.

## Garrison and life
- The garrison spawns when a player first comes within 48 blocks. They are persistent (no despawn) and tagged with
  the fort id. Archers stand on the towers; the captain stays in the tent until the alarm.
- Uncleared forts regrow lost raiders every 3 days, up to the start size (not the captain once he is dead).
- **Cleared** = captain dead + ≤ 2 garrison left. The players nearby get a chat line, a title and a sound;
  renown +25; a chronicle entry.
- **Prisoners** (2–4 in the cage, only at `ash_fort`/`ash_warcamp`):
  - open the cage gate (it is a mod block: a palisade gate the settlers may use) and talk to a prisoner;
  - if the nearest settlement of the player has free beds, they walk there and join as new residents (normal
    arrival path); otherwise they stay at the fort and say they wait.

## Captured outpost
- After clearing, a player with `canManage` uses the fort's **ash banner** (right-click): "Занять форт".
- The fort becomes an outpost of that settlement:
  - the banner turns into a Hearthholm banner (Claude's block);
  - the garrison never respawns;
  - the outpost shows in the Overview line "Аванпосты: 1".
- Outpost effect (simple, this wave): raids on that settlement −25% strength while it holds ≥ 1 outpost within 600
  blocks; one outpost chest receives 2–4 rift shards per week (an "ash scavengers" trickle).
- The Ashborn may try to take it back. Once per 10 days there is a 30% chance of a small raid on the outpost
  (camp-size), announced in chat. If the player does not defend it within the day, the outpost is lost and turns
  back to an uncleared fort.

## Raids link
- When a settlement has an uncleared `ash_fort` or `ash_warcamp` within 400 blocks, its raids come from that
  direction and get +1 raider. Clearing it removes both, so the player has a reason to go and fight.

## Finding forts
- **Caravan rumours**: each caravan visit there is a 50% chance a trader tells "Видели пепельных к северо-востоку,
  ~600 блоков" (direction to the nearest uncleared fort).
- **`fort_map` item** (art by Claude):
  - sold by the caravan for marks, or found in fort chests;
  - right-click shows direction and distance to the nearest uncleared fort in the action bar, with a short particle
    trail;
  - once a fort is found, the map says "найден".
- Optional, if cheap: a chunk-scan command `/hearthholm forts` for operators that lists the pending forts.

## Loot (`data/hearthholm/loot_table/fort/*.json`)
- Camp chest: food, arrows, iron, 1–2 rift shards.
- Fort chests: iron, gold, 2–5 shards, 10% a diamond.
- Captain chest: 4–8 shards, 1–2 diamonds, a 15% rare blueprint scroll, a 5% random G1 shard piece.
- Warcamp chest: 8–14 shards, 2–4 diamonds, a 35% rare blueprint scroll, a 12% shard piece.
- Each chest is filled once when it is built (a loot table seed).

## Safety
- Never inside or near a settlement claim.
- No griefing of player builds: if any non-natural block (planks, glass, our blocks) is in the footprint, choose
  another spot.
- An old world gets forts only in **new** chunks, plus in loaded ones that pass the checks. That is fine.
- **Performance**: the region check is O(1) per new chunk; building is capped at 1 fort per 5 seconds.

## Balance (int)
Region size, kind chances, distances, garrison sizes, respawn days, renown, raid bonus, outpost shards per week,
retake chance.

## Test `HH_FAST_G2`
- Place a fort by API on flat ground; garrison spawns on approach; killing the captain and the garrison clears it.
- Cage gate → a prisoner joins the town that has a free bed.
- Capture → the banner swaps and the respawn stops.
- Loot chests are filled.
- A fort within 400 blocks shifts the raid direction and adds +1; clearing restores it.
- `fort_map` points at the fort.
- A footprint with planks is rejected.
- Save/reload keeps `FortState`.
- Screenshots `hh_g2_*.png`: a camp, a fort from above, the garrison on towers, the freed prisoners, the captured
  outpost banner.
- Budget: ≤ 3 runs, regressions once: `HH_FAST_N6`, `HH_FAST_N9`.
