# G1 — Shard gear: tools and armour from rift shards (spec by the orchestrator)

Goal: a late-game gear set between diamond and netherite. Each piece has one or two abilities you notice at once.
Settlers can use the gear from storage too, so it helps the town grow, not only the player.
**Art is ready.** Claude drew it; see "Assets" below. Gemini writes the code and data only and does not redraw
textures.

## Items (ids)
| id | RU name | recipe (shaped, tags where possible) |
|---|---|---|
| `steel_rod` | Стальной стержень | `I` / `C` / `I` (I = `minecraft:iron_ingot`, C = `#minecraft:coals`) → 2 |
| `shard_pickaxe` | Осколочная кирка | `SDS` / ` R ` / ` R ` |
| `shard_axe` | Осколочный топор | `SD` / `SR` / ` R ` (mirrored allowed) |
| `shard_shovel` | Осколочная лопата | `D` / `S` / `R` |
| `shard_hoe` | Осколочная мотыга | `SD` / ` R` / ` R` |
| `shard_sword` | Осколочный меч | `S` / `D` / `R` |
| `shard_helmet` | Осколочный шлем | `SDS` / `S S` |
| `shard_chestplate` | Осколочный нагрудник | `S S` / `SDS` / `SDS` |
| `shard_leggings` | Осколочные поножи | `SDS` / `S S` / `S S` |
| `shard_boots` | Осколочные сапоги | `S S` / `D D` |

S = `hearthholm:rift_shard`, D = `minecraft:diamond`, R = `hearthholm:steel_rod`.
Regenerate `assets/hearthholm/recipe_book.json` after the recipes (CLAUDE.md rule 2). The smith (N2) may also craft
`steel_rod` through the craft pipeline if it is cheap to add; this is optional.

## Stats
- `ToolMaterial SHARD`: `BlockTags.INCORRECT_FOR_DIAMOND_TOOL` (same mining tier as diamond); durability **1800**, speed **8.5**, attack bonus **3.5**, enchantability **18**, repair item
  `rift_shard` (an item tag `hearthholm:shard_repair` holding `rift_shard`).
- Armour material `SHARD`: defence 3/8/6/3 (helmet/chest/legs/boots), toughness **2.5**, knockback resistance 0,
  durability multiplier **35**, enchantability **18**, equip sound `ARMOR_EQUIP_NETHERITE`, repair `rift_shard`,
  equipment asset `hearthholm:shard`.
- Rarity RARE. Every piece shows a one-line purple italic ability tooltip (like `ObsidianPickaxeItem`).

## Abilities (server side; all numbers in `Balance`, int)
- **Pickaxe — "Разломный бур"**:
  - Sneaking: mines 3×3 on the plane of the hit face. Only blocks the pickaxe is correct for whose hardness is at most
    the centre block's. Never breaks block entities, unbreakable blocks or our settlement blocks.
  - 1 durability per extra block. Drops go through the normal `Block.dropResources` with the tool.
  - **"Рудное чутьё"**: when you mine stone, a 10% chance (cooldown 10 s) to show ore blocks within 6 blocks for 3 s
    (server sends particles at the ores to that player only).
- **Axe — "Лесоповал"**: breaking a log (not sneaking) fells the whole connected tree, up to 64 logs. It works only
  when at least 3 natural leaves (`persistent=false`) touch the logs, so **player houses never fall**. The logs drop
  where they stood; 1 durability per log.
- **Shovel**:
  - Sneaking: digs 3×3 of `#minecraft:mineable/shovel`, with the same rules as the pickaxe.
  - Right-clicking grass or dirt makes a 3×1 path across your view direction (vanilla path rule for each block).
- **Hoe**:
  - Right-click tills 3×3 (vanilla till rule for each block).
  - Left-clicking a mature crop harvests it and replants it, using a seed from the drops.
- **Sword**:
  - +50% damage against Ashborn (`hearthholm:ashborn` entity tag; create it if missing).
  - Each hit on an Ashborn heals the holder 2 HP (cooldown 1 s).
  - Right-click: a forward dash of about 6 blocks (impulse, not a teleport; no dash through walls), cooldown 20 s,
    shown with the item cooldown overlay.
- **Armour**:
  - Helmet: night vision underground (Y < 50 and sky light 0). Apply 220 ticks every 100 ticks, so it never flickers.
  - Chestplate: −40% fire and lava damage.
  - Leggings: +10% speed on `dirt_path`, snow and snow layers (attribute modifier added and removed by tick).
  - Boots: −50% fall damage.
  - **Full set — "Пепельная стойкость"**:
    - permanent Fire Resistance;
    - when HP drops below 30%: an "ash wave" that knocks back hostile mobs in radius 4 and deals 4 damage to
      Ashborn, cooldown 60 s, with particles and a sound.

## Settlers
- Tool picking (`ToolKit` and the jobs that take tools from storage) must rank shard tools **above diamond**. A miner
  with a shard pickaxe and a lumberjack with a shard axe work faster through `getDestroySpeed`.
- **No** 3×3 or tree felling for settlers. Their plans already decide every block.
- Guards and soldiers (N3 gear pick) take shard swords and armour before diamond. The sword's Ashborn bonus works for
  them too; the dash and the heal are player-only.

## Assets (already drawn by Claude: use exactly these paths)
- `textures/item/{steel_rod,shard_pickaxe,shard_axe,shard_shovel,shard_hoe,shard_sword,shard_helmet,shard_chestplate,shard_leggings,shard_boots}.png`.
  Item models: `handheld` for the tools and the sword, `generated` for the rest (via `gen_assets.py` helpers).
- Armour on the body:
  - `textures/entity/equipment/humanoid/shard.png` and `textures/entity/equipment/humanoid_leggings/shard.png`;
  - `assets/hearthholm/equipment/shard.json` (layers `humanoid` and `humanoid_leggings` → `hearthholm:shard`).
- If a model needs another texture, ask in the report. Do not draw one yourself.

## Test `HH_FAST_G1`
- All 10 recipes exist and are in `recipe_book.json`. Stats as above.
- The pickaxe 3×3 while sneaking; no 3×3 while standing; a chest or block entity in the 3×3 is untouched.
- The axe fells a natural tree. A log wall with no natural leaves stays.
- Shovel paths, the hoe's 3×3 and the replant.
- The sword deals more damage to an Ashborn than a diamond sword; heal; the dash moves ≥ 4 blocks and goes on
  cooldown.
- Armour: night vision underground, fire reduction, the full-set ash wave.
- A miner takes the shard pickaxe over a diamond one from storage; a guard takes shard armour.
- Screenshots `hh_g1_*.png`:
  - the 10 items in an item frame row or the inventory;
  - a player in full shard armour;
  - the 3×3 hole;
  - a felled tree.
- Budget: ≤ 3 runs of `HH_FAST_G1`, regressions once each: `HH_FAST_N3` (miner and guard gear), `HH_FAST_N2`.
