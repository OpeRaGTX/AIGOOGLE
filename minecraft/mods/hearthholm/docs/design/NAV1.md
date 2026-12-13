# NAV1 — smarter settler routes (NeoForge)

Settlers walk long distances on a coarse route and use vanilla A* only for short legs.

## Parts
- `entity/ai/navigation/SettlerPathNavigation` — the settler's own `GroundPathNavigation` (`SettlerEntity.createNavigation`).
  - Builds paths with `SettlerNodeEvaluator`; doors and palisade gates stay open/passable as before (rule 4: never vanilla fence gates).
  - Crowd avoidance every 4 ticks: when another settler stands or walks toward it within 1.8 blocks in front, it steps 0.9 blocks
    to the right for 8 ticks (only onto a safe stand). If it can't, the settler with the higher id waits 15 ticks. Paths are never cancelled.
- `SettlerNodeEvaluator` — walkable nodes off a road cost `OFFROAD_MALUS` (0.6) more.
  - Road = a block in `#hearthholm:settler_road` (paths, gravel, cobble, bricks, planks, slabs) or a trail cell with heat ≥ 40 (wave P1).
  - Vanilla A* weights its heuristic by 1.5, so the malus must be above 0.5 for the road to win.
- `RoutePlanner` — 8-neighbour A* over 4×4 cells, height-aware (no heightmap), for walks over 28 blocks (span ≤ 320, 9000 expansions).
  - Road cells cost 0.7, trail cells 0.85, others 1.0; each block of climb adds 0.5.
  - A step between cells needs a clear line (≤ 1 block up or down; a door or palisade gate counts as a passage).
  - A cell's stand is the first of five columns (centre first) within one block of the height it is reached from; a
    bigger climb or drop is tried only when no column is that close. Before, a wall through the cell centre gave the
    cell a "stand" on the wall top and cut it off: a 2-wide gap was not found for 3 of 16 grid alignments.
  - Smoothed into waypoints ≤ 14 blocks apart; the last one is the target.
  - Door portals: when the line between two cell stands hits a wall, a wooden door or palisade gate in either cell
    joins them (stand → door → stand) and the door becomes a waypoint. Before this, a doorway off the centre line read
    as a solid wall and settlers walked around short walls (WAVE8 C2) or found no way through a gated palisade.
- `RouteCache` — per-dimension LRU of 512 routes keyed by (from cell, to cell), 6000-tick TTL.
  - A→B is reused backwards for B→A. A blocked leg invalidates both directions. Cleared on server stop.
  - A walk whose ends are within 2 blocks (one up or down) of a cached route's ends reuses it from the neighbouring
    cells too: one block over can be another cell, and the walk was planned again.
- `MoveTo` — `followRoute` plans once per walk.
  - Walks each leg with vanilla A* (reach 1, `createPath(Set, 1)`: no surface lift, so a doorway waypoint is not moved onto the wall top), skips waypoints within 2.5 blocks, and switches to the old direct/approach logic for the last 21 blocks.
  - While the settler is airborne it keeps the route and retries next tick. A failed leg or a 40-tick stall drops the route.
  - The last metre: A* ends a path a block from the goal and path following stops up to ~0.45 short of a node, so a
    walker could stand 1.2-1.5 blocks away, out of a small range, re-planning a one-node path until it gave up. Once
    its path is done within range + 1.5 on the same level over safe ground, it steps straight to the target.

## Tests
Server GameTests in `src/gametest/.../test/server` (`./gradlew runGameTestServer`), plates from `tools/gen_test_structures.py`:
- `nav_road_preference` — road share ≥ 0.6 when a road runs 2 blocks to the side.
- `nav_long_route_cached` — a 57-block walk past two walls gets a cached route; the walk back reuses it.
- `nav_crowd_pass` — two walkers meet head-on in a 2-wide lane and both get through.
- `nav_doors_and_gates` — a door and a double palisade gate are used and closed again; a vanilla fence gate is never opened.

Debug: `-Dhearthholm.debugRoutes=true` prints `HHROUTE` (planner) and `HHNAV` (test trace) lines.
