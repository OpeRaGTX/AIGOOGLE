# C1 — Wool → cloth → warm clothing (spec by the orchestrator)

Goal: a production chain that ties into winter (N7). Sheep wool becomes cloth, cloth becomes warm clothing, and
residents in warm clothing suffer less from cold and can keep working outside in winter. Two new professions:
**weaver (ткач)** and **tailor (портной)**. No brewer.

## Pieces
- **Items**: `cloth` (ткань), `warm_coat` (тёплый кафтан), `wool_hat` (шерстяная шапка), `wool_mittens`
  (рукавицы) — or a simpler 2-piece set (coat + hat) if a 3-piece set is too much UI; textures via the
  `tools/gen_assets.py`/`gen_textures.py` pattern.
- **Blocks / work sites**: `loom_station` (ткацкий станок, weaver's work site — can wrap vanilla loom look but must be a
  mod block with a proper `isPathfindable` override if not a full cube) and `tailor_table` (стол портного). Both
  register through `PlaceBlock` and `Settlement.discoverWorkSites` like other work sites; recipes with tags
  (`#minecraft:planks`, `#minecraft:wool`, `#minecraft:logs`) + regenerate `assets/hearthholm/recipe_book.json`.
- **Professions** `weaver`, `tailor` registered like existing ones (`Professions` / `ProfessionModule`), with level
  progression, job classes using the existing craft pipeline (`Recipes` / `CraftPlanner` — the smith smelting from N2
  is the reference for "worker turns inputs from storage into outputs").
  - weaver: 3 wool (any color, `#minecraft:wool`) → 2 cloth; higher level = faster.
  - tailor: 5 cloth + 1 leather → warm coat; 3 cloth → wool hat; keeps a stock target = number of residents without
    clothing (+2 spare), then idles.
- **Wool supply**: the herder (existing herd marker job) shears sheep when there are shears in storage; check what the
  herder already does — add shearing if missing, with a cooldown, without fence-gate rule violations (CLAUDE.md
  rule 4: herders reach over fences, never open vanilla fence gates).
- **Wearing**: residents take clothing from storage in autumn/winter (one set each), stored on the entity (equipment
  slot or a saved field), visible on the model if the render layer allows (a simple tint/overlay or vanilla leather
  armor dyed brown as visual stand-in is acceptable — document). Clothing wears out slowly (durability per winter day);
  worn-out clothing disappears; tailor makes replacements.
- **Effects** (hook into N7 `Heating` / cold-house thoughts and winter work rules):
  - a resident with warm clothing does not get the "cold" thought outdoors and gets half the cold-house penalty;
  - in winter, outdoor jobs (lumberjack, herder, fisher, guard patrol, builder) work at full speed only with clothing;
    without clothing their work speed is reduced (Balance.WINTER_UNDRESSED_WORK_PERCENT, default 60) and they go
    home sooner;
  - children (N8) need clothing too (smaller set allowed = same items).
- **Caravan** (N4): clothier archetype or the existing ones may sell 1–2 coats at a high price and buy cloth.
- **Goals tab** (N1) winter-readiness rows: add "Тёплая одежда: 6/9 жителей".
- **N5 buildings**: optionally one blueprint `weaver_house` (loom_station + tailor_table + wool storage) appended to
  `blueprints/index.json` (append only), tier 1.

## Balance (int)
Recipe amounts, wear per day, stock spare, undressed work percent, shear cooldown.

## Test `HH_FAST_C1`
Herder shears sheep → wool in storage; weaver turns wool into cloth; tailor makes coats up to the target and idles;
residents dress in autumn; winter without clothing → reduced outdoor work and cold thought; with clothing → no
penalty; wear-out and replacement; recipes in recipe_book.json; blocks pathfindable. Screenshots `hh_c1_*.png`
(weaver at work, tailor, dressed residents in snow, Goals row). Budget ≤ 3 HH_FAST_C1 runs; regressions once:
HH_FAST_N7, HH_FAST_N8, HH_FAST_N5, the herder test (grep).
