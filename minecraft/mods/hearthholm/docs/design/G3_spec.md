# G3 — Neighbour villages: trade, alliance, resident exchange, calls for help (spec by the orchestrator)

Goal: the world has other people. NPC villages scattered sparsely over the world trade with it, ask for help
against the Ashborn and remember what you did. **Layouts, banners and the elder's outfit are designed by Claude**
(delivered: `docs/design/G3_assets.md`). Gemini writes the code.

## Villages (many across the world, sparse — owner's wish)
- **Not 2–3 fixed neighbours**: villages appear all over the overworld like the G2 forts, through the same
  region-grid machinery (`FortPlacer`-style: a deterministic spot per region, footprint checks, building when loaded,
  rate limit).
  - Regions of **48×48 chunks**; a **35%** chance of a village per region, so roughly one village per ~1500×1500
    blocks.
  - **Distances**:
    - ≥ 256 blocks from a player settlement;
    - ≥ 160 from any fort;
    - ≥ 600 from another village;
    - ≥ 200 from world spawn.
  - Kind by biome when sensible (forest in forest/taiga, fishing near water or beach, mining in hills or mountains,
    else random). The layouts are Claude's, in `blueprints/villages/`.
- **Neighbours** are the villages within **1200 blocks** of one of the player's settlements; only they send
  messengers and requests to that settlement. Any village can be visited and traded with.
- Each village has:
  - a name from a list (RU/EN in `gen_lang.py`; at least 40 names: Ольховка, Каменный Брод, Сосновый Яр,
    Рыбачья Заводь, …), unique per world;
  - a **character** that follows the layout:
    - forest: sells logs and planks, needs iron;
    - fishing: sells fish and rope, needs wheat;
    - mining: sells stone, coal and iron, needs food and cloth;
  - a relation from −100 to 100 **per player settlement**, starting at 10;
  - NPC residents, one per bed in the layout (7–8).
- **NPC residents** reuse `SettlerEntity` with a `foreign` village id. They run a light schedule only: wander, work
  near their blocks, sleep; no full jobs, no player orders.
  - The **elder** (старейшина) stands at the `elder` marker in front of the hall. Outfit: profession skin
    `village_elder`.
  - The messenger wears `village_messenger`.
- **Building**: instant, from Claude's layouts, when the area loads. A village never overwrites player blocks.
- Saved in `NeighbourState` (`SavedData`): village id, pos, facing, kind, name, relations map, resident uuids, stock,
  flags. Old worlds get villages only in new or safe chunks.
- **Performance**: nothing ticks for villages far from every player. A village's NPCs spawn on the first approach
  (like the fort garrisons) and persist. Calls for help are only rolled for neighbours.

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
- Overview line: the 3 nearest neighbours, e.g. "Соседи: Ольховка (дружба 45), Каменный Брод (союзник) и ещё 2".
- Atlas (optional, if cheap): a list of neighbours with direction and distance.
- Elder screen tabs inside one screen: Торговля / Просьбы / Обмен / Союз.

## Balance (int)
Counts, distances, relation steps, attack interval, hold-out time, trade price modifiers, alliance thresholds,
ally fighter count.

## Test `HH_FAST_G3`
- Villages are planned on the region grid and built when loaded (fast path); a neighbour is found within 1200 blocks.
- Trading moves marks and items; a request is fulfilled and its timer works; resident exchange moves a settler.
- Alliance → allied fighters come to a raid.
- A call for help: the messenger arrives, the raid at the village is beaten → relation up; refusing → relation
  down and NPC loss; ruins at 0 NPCs.
- Save/reload keeps `NeighbourState`.
- Screenshots `hh_g3_*.png`: a village overview, the elder trade screen, the messenger at the Town Hall, the
  defence of a village, allied fighters at your gate.
- Budget: ≤ 3 runs, regressions once: `HH_FAST_N4`, `HH_FAST_N8`, `HH_FAST_G2`.
