# G2 assets — delivered by Claude (fort layouts, decor blocks, art)

G2 may start: everything the spec `G2_spec.md` lists as Claude's part is in the repo. **Do not redraw, regenerate with
changes, or replace any of it.** If you need something else (another block, a model variant), ask in the report.

## Blocks (registered in `ModBlocks`, models/blockstates/items/loot via `tools/gen_assets.py` + `tools/g2_models.py`)
| id | class | notes |
|---|---|---|
| `charred_log` | `RotatedPillarBlock` | in `#minecraft:logs` (item + block tags), `mineable/axe` |
| `charred_planks` | `Block` | `#minecraft:planks`; recipe: 1 charred log → 4 planks |
| `ash_brazier` | `block/FortDecorBlock` (facing, shape 2..14 × 0..13) | light 15, `mineable/pickaxe`; recipe `ICI` / ` I ` (I = iron ingot, C = `#minecraft:coals`) |
| `ash_war_banner` | `FortDecorBlock` (shape 3..13 × 0..16) | the fort's banner. **The capture interaction is yours**: subclass `FortDecorBlock` or use `UseBlockCallback` |
| `hearth_banner` | `FortDecorBlock` | what the war banner turns into when a fort becomes an outpost |

`FortDecorBlock` does **not** register with a settlement; it blocks pathfinding (via `HorizontalBlock.isPathfindable`).

## Item art
- `textures/item/fort_map.png` + `models/item/fort_map.json` + `items/fort_map.json` exist. **Register the item
  `fort_map`** in `ModItems` (the name is in `gen_lang.py`: «Карта форта»).

## Fort layouts (`data/hearthholm/blueprints/forts/`)
- `ash_camp.json` (13×13), `ash_fort.json` (27×27), `ash_warcamp.json` (35×35): the normal blueprint format.
  Generator: `tools/gen_g2_forts.py`. **They are not in `index.json`**, so the builder never offers them.
- Load: `BlueprintLibrary.fort("ash_fort")` → `Blueprint`; markers: `BlueprintLibrary.fortMeta("ash_fort")` →
  JSON.
- Frame: `x` west→east, `z` from the gate (z = 0) back, `layer` 0 = ground cover, layer 1 = ground level. World
  position = `bp.toWorld(stake, facing, x, layer, z)`. With `facing = SOUTH` the gate faces north (towards the stake).
  Use any of the 4 facings for variety; block states rotate with the blueprint.
- **Instant placement** (reference: `test/G2ArtPreview.place`):
  1. set air for all `clear` ops;
  2. place the other ops with their companions (door/gate upper halves).

  Fences and iron bars already carry explicit side connections. Layer-0 `~` cells are "keep the ground".
- Before placing, flatten the terrain under the footprint (the spec's foundation rule): fill air below layer 0 down to
  solid ground with dirt; the clear pass removes trees inside the box.

### Marker file `<name>.meta.json`
```json
{"size": [w, h, d],
 "chests": [{"pos": [x, layer, z], "kind": "camp|fort|captain|warcamp"}],
 "banner": [x, layer, z],          // ash_war_banner: the capture point
 "cage_gate": [x, layer, z] | null, // lower half of the palisade gate of the prisoners' cage
 "prisoners": [[x, layer, z], ...], // where the prisoners stand inside the cage
 "archers": [[...]],                // tower tops / the watch post
 "captain": [x, layer, z] | null,   // inside the captain's tent
 "garrison": [[...]],               // melee spawn spots
 "rift": [x, layer, z] | null}      // warcamp only: a rift_core block on the dais
```
- Chests are placed **empty**. Fill them with the G2 loot tables by kind (`RandomizableContainer` loot table + seed).
- The cage gate is a `PalisadeGateBlock`; the spec's "open the gate and talk to a prisoner" works with it as it is.
- The warcamp `rift_core` is the rift of the camp. Hook it into the existing rift logic or your own wisp spawner;
  when the warcamp is cleared or captured, remove it (a normal `rift_core` is unbreakable).

## Screenshots (Claude's art check, `HH_FAST_G2ART`)
`docs/screenshots/hh_g2art_{ash_camp,ash_fort,ash_warcamp}_{air,gate,inside}.png`. This preview test only places and
photographs the layouts. Your gameplay test is `HH_FAST_G2`.
