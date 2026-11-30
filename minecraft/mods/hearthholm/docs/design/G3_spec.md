# G3 — Neighbour villages: trade, alliance, resident exchange, calls for help (spec by the orchestrator)

Goal: the world has other people. 2–3 NPC villages near the player's first settlement trade with it, ask for help
against the Ashborn and remember what you did. **Layouts, banners and the elder's outfit are designed by Claude**
(delivered as `docs/design/G3_assets.md` before G3 starts). Gemini writes the code.

## Villages
- When the player's first settlement reaches tier 1, the game picks 2–3 neighbour sites 350–900 blocks away. It uses
  the G2 placement machinery: footprint checks, building when loaded, never near player builds.
- Each village has:
  - a name from a list (RU/EN in `gen_lang.py`): Ольховка, Каменный Брод, Сосновый Яр, Рыбачья Заводь, …;
  - a **character**:
    - forest: sells logs and planks, needs iron;
    - fishing: sells fish and rope, needs wheat;
    - mining: sells stone, coal and iron, needs food and cloth;
  - a relation from −100 to 100, starting at 10;
  - a size of 6–10 NPC residents.
- **NPC residents** reuse `SettlerEntity` with a `foreign` settlement id. They run a light schedule only: wander, work
  near their blocks, sleep; no full jobs, no player orders. The **elder** (старейшина) stands by the village hall.
- **Building**: Claude's village layouts (blueprints for houses, a hall, a market, a palisade), built instantly when
  the area loads.
- Saved in `NeighbourState` (`SavedData`): village id, pos, name, character, relation, resident uuids, stock, flags.

## Interactions (talk to the elder; one screen, our usual `HhScreen` style, no new Town Hall tab)
1. **Trade**:
   - a barter list from the village character: 4–6 offers bought and sold for hearth marks;
   - prices are better at a high relation, and stock refills weekly;
   - deliveries go to/from the player's inventory.
2. **Requests**:
   - the elder asks for goods ("Нам не хватает 64 пшеницы до зимы"), with a 5-day timer;
   - fulfilled: relation +10–15, marks, sometimes a rare blueprint scroll;
   - expired: relation −5.
3. **Resident exchange**:
   - at relation ≥ 30, the village offers a specialist once per season (a named NPC with a high profession level)
     for marks or for one of your residents in exchange;
   - you can also send a resident to them, which gives relation +15.
   - The resident walks there, so the normal arrival and leave paths are reused.
4. **Alliance**:
   - at relation ≥ 60 plus a gift (marks or goods), the elder offers an alliance;
   - allies send 2–3 fighters to help when your town is raided (they walk in and fight under the N3 guard AI);
   - allies trade 10% cheaper and show "Союзник" in the Overview.
   - An alliance breaks at relation < 40.

## Calls for help (the core event)
- The Ashborn attack a neighbour every 8–14 days. If a G2 fort lies within 500 blocks of it, the attacks come more
  often.
- A **messenger** NPC from the village runs to the player's Town Hall. Chat and a title on arrival: "Ольховка просит
  помощи! Пепельные у ворот." A quest waypoint (existing `QuestWaypointRenderer`) points to the village. The village
  holds out for **1.5 in-game days**.
- **Help**:
  - the player goes there with or without the war-horn party (N6 `Party`) and kills the raid wave spawned at the
    village;
  - success: relation +25, marks, a chronicle entry, renown +15; the elder thanks you.
- **Refuse** (a button in the messenger dialog) or time out:
  - relation −20;
  - the village loses 1–2 NPCs and some blocks burn (a few placed fire/ash decor blocks, never player blocks);
  - at a relation below −40 the village refuses to trade until helped once.
- A village with 0 NPCs becomes **ruins**: the blocks stay, there is no trade, and the chronicle says so. It never
  respawns by itself.
- Allied villages also send their fighters to your raids (see above), so helping pays back.

## UI
- Overview line: "Соседи: Ольховка (дружба 45), Каменный Брод (союзник)".
- Atlas (optional, if cheap): a list of neighbours with direction and distance.
- Elder screen tabs inside one screen: Торговля / Просьбы / Обмен / Союз.

## Balance (int)
Counts, distances, relation steps, attack interval, hold-out time, trade price modifiers, alliance thresholds,
ally fighter count.

## Test `HH_FAST_G3`
- Neighbours are created at tier 1 and built when loaded (fast path).
- Trading moves marks and items; a request is fulfilled and its timer works; resident exchange moves a settler.
- Alliance → allied fighters come to a raid.
- A call for help: the messenger arrives, the raid at the village is beaten → relation up; refusing → relation
  down and NPC loss; ruins at 0 NPCs.
- Save/reload keeps `NeighbourState`.
- Screenshots `hh_g3_*.png`: a village overview, the elder trade screen, the messenger at the Town Hall, the
  defence of a village, allied fighters at your gate.
- Budget: ≤ 3 runs, regressions once: `HH_FAST_N4`, `HH_FAST_N8`, `HH_FAST_G2`.
