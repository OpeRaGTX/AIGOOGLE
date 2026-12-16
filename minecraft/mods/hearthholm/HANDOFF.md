# HANDOFF — read this first after /clear

Orchestrator notes for continuing **Hearthholm** (**NeoForge** 26.3.0.119, MC 26.3; the Fabric version is frozen on branch `claude/lucid-hypatia-ri79og`, local tag `fabric-final`). Owner writes Russian → answer in Russian,
briefly. Owner wants autonomy: ask only truly key questions (the owner allows them), be creative, focus on city-building (Stonehearth / Craft the World
mechanics, no copied names/art). The orchestrator does **not** write code: it plans a wave, delegates it to ONE
background Sonnet agent (`Agent`, model sonnet, `run_in_background`), verifies, then starts the next wave.

## Where things are
- Mod: `minecraft/mods/hearthholm/` (package `io.github.operagtx.hearthholm`).
  - `AGENTS_BRIEF.md` — rules every coding agent must follow (token budget, toolchain, javap lookup, conventions,
    finish steps). Always tell agents to read it first.
  - `DESIGN.md` + `README.md` = short TOCs; per-wave files `docs/design/<WAVE>.md` (architecture, RU; `core.md` = sections 1-6) and `docs/waves/<WAVE>.md` (player guide, RU), `CONCEPTS.md` waves A–F.
  - Main code `src/main/java/.../`: `core` (professions, traits, stats), `worksite`, `settlement` (SavedData, rooms,
    storage), `entity` (SettlerEntity, `ai/` brain, activities, jobs, tasks; `ashborn/` enemies), `crafting`, `social`,
    `threat`, `party`, `blueprint`, `network`, `block`, `item`, `registry`, `api` (extension point), `mixin`.
  - Client `src/client/...`: `render/` (HumanoidModel settlers, layered tinted skins), `screen/` (town hall tabs,
    settler, work site, order board).
  - Test `src/gametest/...` (`HearthholmClientTest` + per-wave classes such as `WaveDTest`). `HH_ONLY_D/E/F=1` = run only that wave (plus the base).
  - Resource generators `tools/gen_textures.py, gen_assets.py, gen_lang.py (EN+RU), gen_sounds.py, bubbles.py`.
  - Blueprints `src/main/resources/data/hearthholm/blueprints/index.json` (append only).
- Tools: `minecraft/tools/{setup-jdk.sh, run-client-test.sh, run-neoforge-server.sh, package-mod.sh}`; zip → `minecraft/dist/hearthholm-<ver>-mc26.3-neoforge.zip`.
- Skill router: `.claude/skills/minecraft-launcher-run/SKILL.md` (Gotchas = real 26.3 API traps).
- Token rules: `.claude/settings.json` denies reading build caches; Gradle output → file, grep errors only.

## Commands
```bash
export JAVA_HOME=/opt/jdk-25 PATH=/opt/jdk-25/bin:$PATH   # bash minecraft/tools/setup-jdk.sh if missing
cd minecraft/mods/hearthholm && ./gradlew build --no-daemon -q > /tmp/b.log 2>&1; grep -iE 'error|FAIL' /tmp/b.log | head
bash minecraft/tools/run-neoforge-server.sh minecraft/mods/hearthholm      # dedicated server boots, prints "Done", stops
HH_FAST_W9=1 bash minecraft/tools/run-client-test.sh minecraft/mods/hearthholm /tmp/ct.log   # one wave; exit 0 = PASS
bash minecraft/tools/package-mod.sh minecraft/mods/hearthholm
```
Git: branch `neoforge-port`, commit trailers
`Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` + `Claude-Session: <this session's link>`.
No PR unless asked. Stop hook demands commit+push before ending a turn.

## NeoForge port (2026-12-11)
- Build: ModDevGradle 2.0.150 (`build.gradle`), `src/main/templates/META-INF/neoforge.mods.toml`, Gradle 9.8.2, Java 25.
  Host `maven.neoforged.net` must be allowed. `src/client` is a second source dir of `main` (NeoForge has no split
  source sets); client classes are loaded only from `@Mod(dist = Dist.CLIENT)` (`HearthholmClient`).
- Same mod id, registry ids, save codecs, data/assets paths: Fabric worlds open unchanged.
- Fabric API → NeoForge: registration runs inside `RegisterEvent` (vanilla registries are unfrozen there, so the old
  `ModXxx.init()` calls keep ids and order); networking `network/Net` + `client/ClientNet` (payload registrar);
  game events through `platform/HhEvents` (same handler shapes as the Fabric callbacks); vanilla changes that were
  mixins and now are events live in `platform/VanillaHooks` (spawn check, explosions, damage scaling, target change);
  HUD `client/HudLayers` (`RegisterGuiLayersEvent`); world gizmos on `SubmitCustomGeometryEvent`.
- Remaining mixins: pathfinding (`WalkNodeEvaluatorMixin`), AI/targeting, crops, winter biome, fire, enderman,
  door breaking, wither, `ServerPlayerGameModeMixin` (block-break "after" hook), client plane tilt/roll, dual wield.
- Tests: Fabric's client game test API is re-implemented in `src/gametest/.../test/harness` (lockstep 1 server +
  1 client tick per `waitTick`, screenshots with partial tick 1, real input and window focus ignored), so all
  wave classes run unchanged. Select a wave with `HH_FAST_<W>=1` / `HH_ONLY_<W>=1` as before; screenshots land in
  `build/run/clientGameTest/screenshots/`. Headless needs Mesa EGL (`run-client-test.sh` installs it).
- Test edits for NeoForge: flight in tests also sets `mayfly` (NeoForge drops `flying` without it); spawn-rule checks
  go through `EventHooks.checkSpawnPosition`.
- Compared with the Fabric build in this container (same waves, same seed): W9, W1, C1, D give the same pictures
  except settler wander/RNG; toasts last 5 s of real time, so they may show on one loader and not the other.
  Same result for WAVE4, G1, S1, T3, V1, R1, U1, Q1, W2, W3, W8 (all PASS on both). N1 (3 "max tier" checks) and
  ONLY_D ("archer did not fetch arrows") fail the same way on Fabric: stale tests, not port bugs.
- Old saves: `HH_OLDSAVE="<world dir>" bash ../../tools/run-client-test.sh . /tmp/old.log` opens a copy
  (`saves/HH_OLD_COPY`) and logs towns/entities. A Fabric W1 world opened on NeoForge: town, 4 residents, settlers
  in loaded chunks, no codec errors (2026-12-11).
- Package: `minecraft/dist/hearthholm-0.2.0-mc26.3-neoforge.zip` (jar + УСТАНОВКА.txt, NeoForge installer not bundled).
- Wave NAV1 (smarter routes, NeoForge only): `entity/ai/navigation/*` — own `SettlerPathNavigation`, road-aware
  node costs (`#hearthholm:settler_road`), coarse 4x4-cell route planner + cache for walks > 28 blocks, crowd
  avoidance. Design `docs/design/NAV1.md`. Server GameTests: `./gradlew runGameTestServer` (4 nav tests on plates
  from `tools/gen_test_structures.py`); `-Dhearthholm.debugRoutes=true` prints route lines.
- Visual waves VIS2-VIS4: real translucent ghost blocks (`client/render/GhostRenderer`), dark modern theme for all
  screens and buttons (`client/screen/HhTheme`, `mixin/client/HhButtonStyleMixin`), detailed maps (`ZoneMapWidget`:
  region borders, icons, player arrow, compass, scale, hover info), HD 32x32 textures: **gen_*_tex.py still draw 16x16;
  run `python3 tools/hd_tex.py` after any of them** (16x16 sources kept in `tools/tex16/`).
- Load test `HH_FAST_LOAD=1` (`WaveLoadTest`, `HH_LOAD_TOWNS`, default 8 towns x 12 residents, chunks force-loaded,
  dormancy off): mean tick 8.5 ms / p95 15.6 ms at 96 settlers (4-core container); JFR in `build/run/clientGameTest/load.jfr`.
  Fixed: guard dark-spot scan (column tops only, no rescan loop) was 24% of server time. Ideas: `docs/design/MP_ideas.md`.
- Wave WAR1 (player raids, rules): `town/war/{WarState,War,WarTable}` — war table block + screen (targets, army limited by
  barracks I/II/III = 4/8/12 beds, provisions, tribute 0..640 + truce 15-20 days), defender warning with `[Pay tribute]`
  (`/hhwar pay`), newcomer protection 20 days, shield 3 days, pair relations -100..100, honor 0..100, Traitor mark 30 days,
  "Chronicle of Towns" item (`town_ledger`). Decisions of the 16-question interview: `docs/design/WAR1.md` (WAR2 march,
  WAR3 assault planned there). Test `HH_FAST_WAR1=1`. Art: `tools/gen_war_tex.py` (hand-drawn 32x32 masters).
- Wave WAR2 (the march): `town/war/Armies` (real march in formation behind the slowest soldier near players, virtual
  march far from them with soldiers stored as NBT, chunk loading, stuck hops, arrival -> ASSAULT, recall, loot marked
  `hearthholm_loot` deposited at home), `MarchActivity`, `campaign_banner` item (rally / attack / formation), client
  `ClientWar` HUD lines + map markers in `ZoneMapWidget`. Test `HH_FAST_WAR2=1`.
- Wave WAR3 (the assault): `town/war/Assault` (fight -> loot phases, doors on the path smashed, retreat formula, 25%
  loot cap dearest first, village raids), `WarRules` (civilians immune, hungry -25%, break/place limits), `LootValue`,
  `Repairs` (builder restores broken doors from remembered chests, else orders), `WarCarts` + `WarCartEntity` (mule
  cart, 27 slots, follows the army), `WarTargetGoal`. Test `HH_FAST_WAR3=1`. Design `docs/design/WAR1.md`.
- Wave VIS9 (speech bubbles): one parchment panel with a coloured rounded border and a tail (`SettlerRenderer.submitBubble`).
  Design `docs/design/VIS9.md`, seen in the `HH_FAST_VIS5=1` gestures screenshot.
- **NEXT: KINGDOM** (auction, state treasury, kingdom news + season ranking, royal fair, great rift) - owner-approved plan
  for the agent "Astra 6.3" in `docs/design/KINGDOM.md` (waves AUC1 -> AUC2 -> TRS1 -> KNG1 -> EVT1 -> EVT2).
- SERVER2 (план `docs/design/SERVER2.md`): FIX-N4 (тест досуга на ярмарке под рабочий день R4), TRS2 (казна → марки в инвентарь, `/hearthholm treasury take`), INF1 (лазарет: павшие при обороне лечатся 3/2 дня, `/hearthholm infirmary`; починен порядок `SettlerEntity.die()` → ALLOW_DEATH). ORD1 (доска заказов королевства `contract_board`: залог на счёте аукциона, сдача частями, просрочка −5 чести). TRN1/TRN2 (турнирный стол и арена по двум углам, бои 1×1–3×3 без потерь, ставка победителю, ставки зрителей 5 % в казну).
- EVT1 — Королевская ярмарка (`town/kingdom/RoyalFair`, ставки, конкурсы, налог 0), EVT2 — Великий разлом (`town/kingdom/GreatRift`, босс, волны, без PvP и походов, пепел при провале). Разделы в docs/design/KINGDOM.md, тесты HH_FAST_EVT1/EVT2.
- KNG1 — Вести королевства, сезонные очки, титулы и призы. KNG1, V1, PROT, WAR1, WAR3 PASS.
- TRS1 — Главная казна, журнал, роли и перевод налога. TRS1, AUC1, V1, PROT PASS.
- AUC2 — стол аукциона, серверное меню и четыре вкладки, снимки в docs/screenshots/hh_auc2_*.png. AUC2, V1, PROT PASS.
- AUC1 — серверная биржа, счета, заявки, ящики и налог, раздел «Реализовано в AUC1» в docs/design/KINGDOM.md. AUC1, V1, PROT PASS.
- Wave PROT1 (land protection): `town/protect/Protection` (owner / guest / ally / stranger outside an assault, NPC
  villages too), `Guests` saved data, `/hearthholm guest add|remove|list` (no op needed) and a Guest button on the town
  hall's Owners tab. Works together with the V1 guest-rights mask (any layer may deny; the mask's grants still count;
  strangers now get doors by default). Design `docs/design/PERF1.md` (PROT1 section), test `HH_FAST_PROT=1`.
- Waves PERF1-PERF4 (server and FPS): `perf/ServerConfig` (`config/hearthholm-server.json`: 64 residents per town, 2
  towns per player, path budget), `PathBudget` (searches and ms per tick, `MoveTo` waits up to 10 ticks, urgent walks
  never), `SettlerPathNavigation.shouldRecomputePath` (re-plan only for blocks on the path), failure cache,
  `PathStats` + `/hearthholm perf [town]`, `/hearthholm limits`, `Reservations` (target board per town),
  `SleepingWork` (sleeping towns make 10% of a measured day), client `ClientPerf` (`config/hearthholm-client.json`).
  Design and numbers `docs/design/PERF1.md`, test `HH_FAST_PERF=1`, load `HH_FAST_LOAD=1`.
- Wave VIS10 (redraw): hand-drawn 32x32 masters for furniture wood, barrels, crates, counter, weapon rack, boundary
  stake, marker post, construction/patrol signs and 14 old items, plus new 8x8 ember/spark/dust particles (tint now
  white) - all in `tools/gen_vis10_tex.py`. Design `docs/design/VIS10.md`, test `HH_FAST_VIS10=1`.
- Wave VIS8 (daytime ambience): butterflies over flowers on spring/summer days and autumn leaves falling from
  canopies in town (`HearthParticles.Butterfly`/`FallingLeaf`, spawner `ClientMusic.tickAmbience`, sprites
  `tools/gen_ambience_tex.py`). Design `docs/design/VIS8.md`, test `HH_FAST_VIS8=1`.
- Wave VIS7 (carried loads): walking settlers with 8+ goods carry the main item in both arms (`entity/CarryLoad`,
  synced `DATA_CARRY`, `client/render/CarryLayer`, carry pose in `SettlerModel`). Design `docs/design/VIS7.md`, test `HH_FAST_VIS7=1`.
- Wave VIS6 (detailed maps): zone and territory maps show the surface at one pixel per block (`zone/MapSampler`,
  `detail` in `ZoneMapData`/`TerritoryMapData`, plus `towns` labels), residents as profession dots, town names, pins
  for beds/chests on the overview. Design `docs/design/VIS6.md`, test `HH_FAST_VIS6=1`.
- Wave VIS1 (work poses): settlers crafting at a station hammer / stir / pass a shuttle (`entity/WorkPoses`,
  synced `DATA_WORK_POSE`, `SettlerModel.work`). Design `docs/design/VIS1.md`, test `HH_FAST_VIS1=1`.
- Wave VIS5 (sound and body language):
  - Music: 5 synthesised tracks (`tools/gen_music.py`, streamed OGG in `sounds/music/`) replace the overworld music
    inside settlements: day, night, winter, festival, raid. Server `settlement/TownMusic` sends `MusicMood`;
    client `ClientMusic` hooks `SelectMusicEvent`.
  - Town entry banner: `client/TownBanner`.
  - Fireflies on warm nights in town: particle `firefly`, spawned by `ClientMusic.tickAmbience`.
  - Interface sounds: `ui.click` (`HhClickSoundMixin`) and `ui.open` (`HhScreen.added`).
  - Gestures: wave, talk, cheer, angry and sad go with speech bubbles (`entity/Gestures`, synced, `SettlerModel.gesture`).
  - Design `docs/design/VIS5.md`, test `HH_FAST_VIS5=1`.
  - **Never compile in the mod folder while a client wave runs there**: the run loads classes from `build/` and
    crashes with ClassNotFoundException.

## Onboarding, kingdom tasks, seasons, Ukrainian, new chronicle (2026-12-13, see docs/design/ONB.md)
- NEW1 `town/path/FounderPath`: 7 steps (found, hire, stake, auction, order, tournament, kingdom task), marks from the
  treasury (items only when it is empty) + item per step + bonus for the whole path; 1 personal daily per day. The
  Founder's Chronicle is given once on first login; its first page is the path (`FounderPathClient`).
- QST1 `town/orders/KingdomGoal`: one operator goal at a time (`/hearthholm goal set <count> <days> <reward>`),
  hand-in tab on the contract board (inventory or warehouse), pool shared by deliveries. Tests that measure the
  treasury must settle path steps first: every first action pays a path step from the treasury too.
- SEA1 `SeasonRewards`: title in chat/Tab, cups for places 1-3 (+marks for 2-3), gilded desk for the winner.
- UK1: every player string in en/ru/uk; `tools/gen_lang.py` fails without Ukrainian (CLAUDE.md rule 8).
- CHR: `client/screen/ChronicleScreen` two-page book (`textures/gui/chronicle.png` from `tools/gen_chr_tex.py`), content
  from `tools/chr_book.py` (11 chapters, 85 articles; `check()` fails when a mod item has no article) ->
  `assets/hearthholm/chronicle.json` + lang keys. Pictures `textures/gui/chronicle/<name>[_<lang>].png` are made by
  wave `HH_FAST_CHRSHOT` + `tools/chr_shots.py <shots dir> <log>` (crop, 480x270, 128 colours). Wave F checks that
  no article overflows in any language. New mod item -> add an article to chr_book.py, rerun it and gen_lang.py.
- **26.x mouse buttons: `InputConstants.MOUSE_BUTTON_LEFT == 1` (not 0).** Never compare `button()` with a number; use the constants. Wave `HH_FAST_CHRCLICK` clicks the chronicle with a real mouse (arrows, bookmarks, keys, wheel).
- Mod HUD layers hide with F1 (`HudLayers` wraps each layer in `hud.isHidden()`).

## Royal capital = server spawn (SPN1-SPN4, 2026-12-14, see docs/design/SPN.md)
- Op command `/hearthholm spawn build [force]` at the player's feet (plaza centre), `info | cancel | tp |
  protect on|off`. Plan from `tools/gen_capital.py` -> `data/hearthholm/capital/capital.bin` + `capital_marks.json`
  (rerun the script after changing the city; `--preview png` draws it from above). `world/capital/Capital` builds it
  over ticks (30 ms budget, forced chunks, 12-block blend ring, shape pass, marks), resumes after a restart.
- `CapitalGuard`: PROT1 treats players in the capital as allies (no build/break/chests; creative ops free), no hostile
  spawns, explosions break nothing, PvP only on the arena, an arena death heals and sends to spawn (keeps items).
- `CapitalFolk`: 36 folk on marks + 4 wall guards (tags `hh_capital_*`, `FolkActivity` in `SettlerBrain`),
  invulnerable, bubbles, right click = a hint. `CapitalGames`: hall of fame (armor stands with heads: current season
  top 3 + past podiums from `SeasonRewards.award`), archery (lectern, 40 s), horse race (gates), signposts list towns.
- 16 new blocks (royal/slate tiles, plaster, timber, awnings, tapestry, race gate): `tools/spn_assets.py`,
  `tools/gen_spn_tex.py`, texts `tools/spn_texts.py`. Wave `HH_FAST_SPN` (~15 min: chunk rendering is slow).

## Status (waves A-F built, tested headless, pushed)
- **Base v0.1**: town hall desk, hiring (food + bed + renown), rooms/houses auto-detect, warehouse, stats/traits,
  builder (blueprints + free mode), miner (spiral/tunnel/shaft), lumberjack, farmer, fisher, guard, warrior, zone markers.
- **RU/EN localization** (all strings in `gen_lang.py`).
- **A Workshops**: carpenter, mason, smith, cook, hauler, order board, hearth marks (mint). Gaps: furnace fuel not
  consumed; mason/smith not exercised in the test.
- **B Voices**: speech bubbles (~180 lines), relationships, thoughts, harvest festival, legendary candidates, sounds.
  Gap: legendary hire not covered by the test.
- **C Threats**: Ashborn raids (raider, firestarter, archer, brute), rift nights, Ash Chieftain boss, alarm bell,
  palisade + gate, watchtower/palisade blueprints, defense tab. Gaps: fire markers in memory only; raiders still
  burn wooden roofs; casualties not deterministic (0–2 in test).
- **D Retinue**: war horn party (≤4, teleport, persisted), archer, healer + herbalist table + healing salve, knight
  promotion (lvl 5, 10 marks + iron armor, shield, taunt), barracks + weapon rack + blueprint, combat scaling,
  retreat at 30% HP, raider door-breaking/target drop, no friendly fire. Gaps: party members in unloaded chunks stay
  behind; cross-dimension teleport untested.

- **E Square and market**: tier-unlocked blueprints (hamlet: workshop, farmhouse; village: tavern, market stall, watchtower;
  town: barracks, wall), tavern + innkeeper, trader caravan (weekly, llama, buys surplus for marks), decor blocks +
  "Beautiful street", bulletin board quests, fuel consumption, roof-fire fix.
- **F Polish**: Founder's Chronicle guide book (given once at founding, `civic.guideGiven`), `core/Balance.java` (all economy
  numbers; changes in DESIGN §7), `town/Fx` particles + 5 new procedural sounds, decor items in the carpenter/mason/smith
  order catalogues (lazy `Supplier` catalogue, paged picker), watchtower needs village tier, trade label ellipsis,
  README/DESIGN refreshed, screenshots in `docs/screenshots/`, zip rebuilt. Test: `WaveFTest` (`HH_ONLY_F=1`).

- **G Reshoot and gaps**: retroactive guide book (desk visit), `config/hearthholm.json` (Balance via reflection), `party/PartyRoster` +
  force-load rescue of members in unloaded chunks, nether round trip tested, horn summons stragglers, GUI-less overview shot
  (GUI hidden via `ctx.getInput().pressKey(o -> o.keyToggleGui)`), tavern reshoot. Test: `WaveGTest` (`HH_ONLY_G=1`).

- **H1 Coziness** (furniture, well 3x3, 18 foods, reworked textures) and **H2 Houses and people**: pitched-roof furnished blueprints
  (generator `tools/gen_h2_blueprints.py`; small_house, farmhouse, workshop, tavern, market_stall, barracks, watchtower redesigned,
  new cottage/townhouse/fisher_hut/l_house appended), 20 settler skin presets (`Appearance.PRESETS`, layers by `tools/gen_h2_skins.py`),
  richer desk/keg/lamp post/lantern models, well posts grounded. Test `WaveH2Test` (`HH_ONLY_H2=1`).

- **H3 Visual polish**: the well holds real water (centre + 8 ring blocks `waterlogged`, `WellBlock`/`WellPartBlock implements SimpleWaterloggedBlock`,
  bucket fills without emptying it, no flow, `collapse` removes the water; old `complete` wells get water by the property default); slim wrought-iron lamp post
  model; women: long hair/braids/tails on outer layers + faces (`tools/gen_h3_skins.py`), skirt flare + hair volume via `client/render/SettlerModel`; profession
  overlays are accents only (filter in `gen_h3_skins.py`); stair corner shapes (`PlaceBlock.reshapeStairs`, `gen_h2_blueprints.fix_stairs`); `BuilderJob` no longer
  loops "unloading" when pockets are full of needed materials. Test `WaveH3Test` (`HH_ONLY_H3=1`) also re-arms the base builder and checks it finishes `small_house`.

- **I1 Playability: workers** (owner playtest feedback): GUI overlaps fixed (settler + stake screens, ellipsis, HP bar/line also in the town hall list), walk-through markers,
  builder 3x slower with `Balance.BUILD_DELAY_TICKS`, origin +1 block from the stake, any bed/carpet/wool colour and wood fallback (`Blueprint.accepts/variant`), miner 2-wide
  with torches/vein mining/vanilla pickaxe speed, tools wear and are re-fetched (`BaseJob.toolTrip`, bubbles `need_pickaxe|axe|hoe`), XP time-based (`workTick`, curve `Balance.LEVEL_XP`).
  Test `WaveI1Test` (`HH_ONLY_I1=1`); earlier waves run with an accelerated builder/miner (`Balance` overridden in `HearthholmClientTest`). Next: **I2** guard/archer combat, shifts, loot pickup.

- **I2 Playability: guards and archers**: combat settlers walk 4.3 / chase 5.6 b/s (`SettlerEntity.setSpeed`), damage comes from the held weapon (bare hand 1, vanilla modifiers, attack-speed cooldown, 1 durability per hit, re-arm from post chest/warehouse), archer uses real arrows (draw 1 s, ~6 dmg, bow wear, refill, `needs_arrows` status + bubble, melee fallback), loot (`town/Loot`, `tasks/Fetch`, tag `hh_loot`), shifts Always/Day/Night per settler and per post (`shift` option, settler screen button), alarm calls everybody. Test `WaveI2Test` (`HH_ONLY_I2=1`). Test rule: run only your wave while developing, full test once at the end.

- **J1 Architecture: settler inventory** (first of a series; owner decided: per-profession work-site blocks with a map GUI for miner/lumberjack = J2/J3, working inventory for all settlers = J1): `menu/SettlerMenu` + `SettlerMenuProvider` + `registry/ModMenus` (Fabric `ExtendedMenuType`, opening data = entity id), client `SettlerInventoryScreen` (background `textures/gui/settler_inventory.png` drawn in `gen_textures.py`), Shift+RMB or the settler-screen button opens it, owner only, <= 6.5 blocks, settler paused while open (`isImmobile` + `holdForInventory`). I2 leftovers: archer retreat (`wantsArcherRetreat`), shift values `SHIFT_POST/DAY/NIGHT/ALWAYS` (0 stays "post default"), lumberjack sweep filter. `api/ProfessionModule(s)` = registry of thin adapters (job factory, site screen opener, zone data); J2/J3 plug in there (DESIGN §14). Test `WaveJ1Test` (`HH_ONLY_J1=1`). Next: **J2** lumberjack work-site block + zone map GUI, **J3** miner.

- **J2 Map zones + chopping block**: generic `zone/WorkZone` + `ZoneMapService` (snapshot, throttle, validated diffs) + client `ZoneMapWidget/Screen`; the lumberjack's block is a chopping block with an axe (same block id), its job works only inside the drawn zone (empty zone = old radius), plants saplings in the zone (`plant` option); settler screen bottom row sized to labels. Test `WaveJ2Test` (`HH_ONLY_J2=1`). Next: **J3** the miner reuses it (`WorkZone.register(MINE_ID, Spec(100, 2, true))`, layer mode snapshots, `ZoneMapScreen` layer row).

- **J3 Miner's stone + 3D dig plan**: `zone/MinerModule`, `WorkZone` heights 1-4 + `Spec.MINER` (50x50 cells of 2), `entity/ai/jobs/DrawnPlanner` (access stair 1:1, flood by layer, islands, open-to-sky = no stair), `zone/MineGuard` (protected places), options `plan`/`after`, map screen `ZoneMapScreen.initMiner` (slider, height, ghosts, ore, red cells, summary), block `mine_marker` = boulder with pickaxe (`tools/gen_j3_tex.py`). Zone edits: reach 16, rejection told to the owner (`message.zone_rejected`). Test `WaveJ3Test` (`HH_ONLY_J3=1`) incl. REAL simulated mouse painting on both maps. I2/D tests made robust (loot race, chase speed by game time, barracks wait). DESIGN section 16.

- **K1 Builder, recipes, co-owners**: builder reshapes neighbours (panes/bars/fences/walls/double chests/stairs), attachables only on an existing support (`Blueprint.needsSupport`, `PlaceBlock.hasSupport`), missing material = skip and return (cursor stays on the first unfinished op), stake option `stake` keep/carry (never dropped), all mod recipes unlocked on login, Chronicle chapter 10 with recipe pictures (`recipe_book.json`), co-owners (town hall tab "Owners", `Civic.coOwners`, founder-only removal and hall break). Test `WaveK1Test` (`HH_ONLY_K1=1`) incl. recipe collision check against all vanilla recipes. Docs split into docs/waves + docs/design; K1 full client test passed; zip rebuilt. Next: **K2**.

- **K2 Workday, shift-end unload, miner pace**: civilians work from sunrise (tick 0 = 06:00) for 75% of daylight (0..9000, ~15:00), then leisure (idle/chat/tavern), sleep at night; the military (guard, archer, warrior, knight) keep their old hours and explicit shifts (`Balance.inWorkday`, `SettlerEntity.workAt`). `ShiftEndActivity` + `Job.endOfShift`/`BaseJob.unloadInto`: once per workday everything except tool/weapon, armour, shield (archer: arrows) and 2 food items goes to the chest by the work site, else the warehouse. Lumberjack sweeps every drop again (J1 filter reverted, `LumberjackJob.wanted`). Miner: `breakTicks` x2.0 at level 1 falling to x1.0 at level 5 (`SettlerEntity.minerSlowdown`, only the miner; this slows the digging time only, not walking/placing). Config keys in `config/hearthholm.json`: `WORKDAY_START_TICK`, `WORKDAY_DAYLIGHT_PERCENT`, `SHIFT_END_KEEP_FOOD`, `MINER_SLOW_PERCENT_AT_LEVEL1`, `MINER_FULL_PACE_LEVEL`. Test `WaveK2Test` (`HH_ONLY_K2=1`). Docs `docs/waves/K2.md`, `docs/design/K2.md`.

- **M1 bugs and small things** (`docs/waves/M1.md`): blueprint names + `util/Labels` fallback (never a raw key), `Workshop.smelts()` (furnace hint only where it matters), owners/co-owners are never fought by settlers
  (`SettlerEntity.isProtectedOwner`), `SettlementService.notify` reaches online co-owners, hunger x2.5 (`HUNGER_RATE_PERCENT`), shift-end `BaseJob.keepPlan` + `Job.shiftEndKeep/shiftEndFood` (miner keeps torches, ladders, filler, 8 food),
  builder picks pickaxe/shovel per block (`ToolKit`). Test `WaveM1Test` (`HH_ONLY_M1=1`).
- **M2 stake and miner** (`docs/waves/M2.md`): check marks per material + "Order missing" button (`crafting/MaterialOrders`, idempotent), miner `direction` option (forward/right/left/back/all) over the SHARED staircase
  (`MinePlanner.arms`, spiral hub behind the pillar), branches 12 long (`MINE_BRANCH_LENGTH`). Test `WaveM2Test` (`HH_ONLY_M2=1`).
- **L1 combat roles** (`docs/waves/L1.md`, package `combat/`): `CombatRoles` (hp 100/90/81, speed 80/100/100), `Distress`, `Shields`, `Strafe` (edge-safe), `Promotions` (25 marks: guard to knight, archer to crossbowman, warrior to cavalryman),
  `Cavalry` + `CavalryChargeGoal` + `CavalrymanJob` (settler steers the horse by handing out the HORSE's navigation, see docs/design/L1.md). Test `WaveL1Test` (`HH_ONLY_L1=1`).
- **L2 zones** (`docs/waves/L2.md`): farmer 30x30 / fisher 10x10 / warrior 50x50 on the J2/J3 framework (`zone/ZoneModules`, `WorkZone.Spec.FARMER/FISHER/WARRIOR`), new markers (fertilizer barrel, fish bucket, sword in stone, generated in `tools/gen_assets.py` + `gen_l2_tex.py`).
  Test `WaveL2Test` (`HH_ONLY_L2=1`). Markers must stand inside the settlement radius (village 72) to register as sites.
- **L3 visuals** (`docs/waves/L3.md`): own particles (`registry/ModParticles`, `client/particle/HearthParticles`, `tools/gen_l3_tex.py`) and the 30% ghost blueprint (`client/GhostPreview`, called from `ZonePreview`). Test `WaveL3Test` (`HH_ONLY_L3=1`).
- **Herder profession** (`docs/waves/Herder.md`, `docs/design/Herder.md`): neat hay bundle marker (`herd_marker`), 60x60 zone map, per-animal limit storage (22 species), settler fence gate opening/closing (`OpenFenceGateGoal`), dynamic tool swapping (shears for sheep, sword for culling, feed for breeding), continuous sustainable food production cycle. Test `WaveHerderTest` (`HH_ONLY_HERDER=1`).
- **Gemini/Antigravity waves (2026-11, 37 commits after `8d3c905`, no wave docs yet)**: chest roles (`settlement/ChestRole`, storage tag item, shift+RMB) + stack-first
  deposit (`StoragePlanner`); Wolf Madness story quest (`quest/WolfMadnessQuest`); civilians flee hostiles; military loot to warehouse; `navigation/SmartRouting` detours;
  Beekeeper (`apiary_marker`, 50x50 zone, pollination) + bee_farm blueprint; tavern keg menu + honey pie; Construction Hammer + 3-slot build queue
  (`blueprint/BuildProject`, `client/HammerPlacement`, `ConstructionScreen`); `ToolKit` smart tool choice for all breakers; Wave 4 builder roof reach + cavalry steering/ramming;
  Wave 5 travelling Tavern Master (`entity/master`, `town/TavernMasters`) + caravan rework (`CaravanCatalog`); Wave 6 personal requests "!" + Devoted trait (`social/PersonalRequests`);
  Wave 7 mentorship (`social/Mentorship`), town chronicle, memorial stones (`town/Memorials`); Wave 8 cavalry tether, door closing, farm composter, smithy, archer stealth/kite
  (`mixin/HostileTargetMixin`). `OpenFenceGateGoal` now handles ONLY wooden doors + palisade gates (name kept). Fast tests: `HH_FAST_WAVE4..8`, `HH_FAST_FIXES` (`run_tests.bat`).
- **N1 settlement tier goals** (2026-11-29): town hall tab "Goals/Цели" shows what the next tier needs - `settlement/TierGoals` (rows renown / hall / warehouse = exactly `Settlement.meetsTier`, plus an info row "residents vs cap of the new tier", unlocks: blueprints, radius, cap), sent as the last field of `Views.Settlement`; tier-up notify now adds a "next goal" chat line (`TierGoals.nextGoalLine`). Test `WaveN1TierGoalsTest` (`HH_FAST_N1=1`). NB: `tools/gen_lang.py` is stale (467 keys live only in the lang JSONs; it also asserts on `bee_farm`) - do NOT run it, patch the JSONs and mirror the keys in the script.
- **N2 owner bug list** (2026-11-29): `tools/gen_lang.py` is the source of truth again (467 JSON-only keys imported, bubble pool counts kept); settlers never walk lying down (`SettlerBrain` wakes an orphaned sleep after a chunk reload + `SettlerEntity.sleepSafetyNet`); smith smelts raw ore/ore blocks with coal (no nugget->ingot recipe in `crafting/Recipes`, "needs fuel" only when ore is there); the rift core is unbreakable by mining and closes after sword hits (`Threats.hitRiftCore`, `AttackBlockCallback` in `SettlementEvents`, crack overlay + bossbar); Ashborn raid drops are claimed near town, get the extended despawn timer and are collected settlement-wide and during the alarm (`Loot`, `CombatLoot`, `AlarmActivity`); town hall desk removal starts a 30 min grace (`Balance.DESK_GRACE_TICKS`, `Settlement.deskGraceUntil`, chat + action bar countdown) and the desk may be placed anywhere inside the radius to move the center. Test: `HH_FAST_N2=1` (`WaveN2BugsTest`).
- **N3 miner: deep work & survival** (2026-11-29): each working miner holds his own chunk ticket (`entity/ai/jobs/MinerTickets`: non-persistent 5 s ticket type, radius 3 on his chunk, followed while he walks, plus load-only anchors on the marker and warehouse chunks; only on shift, owner/co-owner online in the dimension, cap `Balance.MINER_TICKETS_MAX`=3 per settlement, released at shift end after `MINER_TICKET_GRACE_TICKS`, on death/profession change/leaving) so he digs at diamond depth with the player far away; self-defence `combat/MinerDefence` (fight if a mob is within 6 blocks, <=2 mobs, no brute, HP>50%, has a sword: sword drawn, 70% damage / 80% attack speed via transient attribute modifiers, leash 10 blocks from where the fight began, `SettlerMeleeGoal` via `fightsInMelee()`; else flee with `MinerEscapeGoal` up the shaft to the marker + `Distress.raise` every 5 s; creeper/warden/ravager/ghast always flee; `SettlerFleeGoal` skips miners); `MinerGear` fetches the best sword + leather..iron armour (+shield) from the post chest/warehouse; `MinerJob.extraTorch` hangs a torch where light <= 7. Strings: `status.miner_fight/miner_flee/placing_torch`, bubbles `miner_fight/miner_flee`. Test: `HH_FAST_N3=1` (`WaveN3MinerTest`; the test world is superflat, the arena is a sealed box at y=-48). Gaps: surface guards beyond 64 blocks (vertical) do not hear a deep miner's call until he reaches the entrance; warehouse-trip anchors are not covered by the test.
- **N4 caravan archetypes & Market Fair** (2026-11-29): `town/MerchantArchetype` (5 specializations, no repeat twice in a row), tier-scaled offers (`Balance.CARAVAN_OFFERS_BY_TIER`), ±15% variance, livestock animal purchases spawned leashed to nearby fence, rotating 2-item demand (+50% sell), `settlement/FairState` in new `Settlement.Extra3` (`"fair"`), `town/Fair` (Village+ with market stalls, day-before notice, 200% stay, up to 3 extra `TraderEntity` vendors, +20% sell bonus, `FairActivity`, stall-break cleanup, +10 renown + `KIND_FAIR` chronicle), Town Hall Overview status box, `TradeScreen` demand/fair badges, validated `TradeAction` (`vendorIndex`). Test: `HH_FAST_N4=1` (`WaveN4Test`, regression `HH_FAST_WAVE5=1`). Screenshots: `docs/screenshots/hh_n4_*`.
- **N7 four seasons, greenhouses & winter survival** (2026-11-29): stateless `world/Seasons` (`Season` enum by overworld day, `isSheltered` using `MOTION_BLOCKING` so glass greenhouses work in 26.3, `SeasonSync`, season-change title + bell), `settlement/Heating` (daily house fuel Coal->Logs->Planks via `stats["heat_day"]`/`"heat_buffer"`, `warm_home`/`cold` thoughts, autumn warning, `Views.WinterReadiness`), `CropGrowthMixin` (`CropBlock`/`StemBlock`/`SweetBerryBushBlock`/`SaplingBlock` 125/100/70/0% or 50% sheltered), seasonal hooks (`FarmerJob`, `SettlerEntity` hunger & no cold sleep heal, `Tavern`, `HerderJob`, `FisherJob`, `CaravanCatalog`/`Caravan`), `client/ClientSeason` (`HudElementRegistry` + `mc.gui.hud.isHidden()` + snow particles), Town Hall Overview season line + Goals Winter Readiness block. Test: `HH_FAST_N7=1` (`WaveN7Test`), regressions `HH_FAST_N1=1`, `HH_FAST_WAVE8=1`. Screenshots: `docs/screenshots/hh_n7_*`.
- **N8 families, children, cradle & elders** (2026-11-29): `social/FamilyData` (`Codec` all optional + `ResidentRecord.family` + `SettlerEntity` `DATA_STAGE`), `social/Families` (courtship/wedding after `FAMILY_ENGAGE_DAYS` or Festival, breakup on quarrel <20, daily births checking popCap/sleep spot/food/mood/<3 kids/heated winter, child growth after 10d, elders after 60d+lv4 or `SettlerAction.RETIRE`, evening stories `+3`, bereavement `widowed`/`lost_parent`), `block/CradleBlock` + recipe/recipe_book + `RoomScanner`/`Settlement.assignBeds` couple/child housing, `ChildPlayActivity` + child protection (`SCALE 0.55`, food>=4, alarm shelter, never attacked), `Mentorship` elder lv>=4 & radius ×1.5, `SettlerScreen` family panel + `TownHallScreen` overview/badges/chronicle. Test: `HH_FAST_N8=1` (`WaveN8Test`), regressions `HH_FAST_WAVE7=1`, `HH_FAST_N1=1`. Screenshots: `docs/screenshots/hh_n8_*`.
- **N9 off-world expeditions** (2026-11-29): `block/ExpeditionTableBlock` (recipe on `#minecraft:planks` + `paper` + `compass`, `recipe_book.json` updated), `expedition/Destinations` (5 routes, 3-slot rotation every 3d via `EXPEDITION_REFRESH_DAYS`), `expedition/ExpeditionRewards` (`RARE_BLUEPRINT_IDS` empty hook for N5), `expedition/Expedition` (`tablePos` optional in `Extra3` alongside `expeditions`/`exp_destinations`/`exp_history`) & `ResidentRecord.awayUntil`/`expeditionId`, `expedition/ExpeditionResolver` (deterministic seed outcomes, power formula, 10-95% chance, 3-5 events, 26.3 loot tables `data/hearthholm/loot_table/expedition/*.json`, 30-90% HP, max 1 death on fail danger>=4), `expedition/Expeditions` (`TagValueOutput`/`TagValueInput` snapshot/restore + cavalry/party detach, bed preservation, overflow to table chest/warehouse, Chronicle/Journal/Memorials, `SettlementManager.remove` cancel hook), `ExpeditionScreen` (Board/Active/Journal). Test: `HH_FAST_N9=1` (`WaveN9Test`), regressions `HH_FAST_WAVE7=1`, `HH_FAST_N8=1`. Screenshots: `docs/screenshots/hh_n9_*`.
- **N7.5 vanilla winter + review fixes** (2026-11-29): season HUD/particles removed; `world/SeasonHooks` (thread-based winter flag: server thread, client thread via `SeasonSync`, other threads = vanilla) + `mixin/BiomeWinterMixin` (`Biome.warmEnoughToRain` -0.80 for biomes with precipitation, `shouldFreeze` stays vanilla) = real snowfall and snow layers; `world/WinterWeather` (daily snowfall roll via `MinecraftServer.setWeatherParameters`, settlement snow boost, spring melt around settlements/players); season chat tips, 1-day-before-winter warning, join action bar, bell only to the own player. Review fixes: Expeditions per-member restore/deferred return/400-tick gather/no dispatch in raid, `Families.pendingWidowed/pendingFamily` + `onResidentGone` + daily sweep, `Heating` all-or-nothing fuel, caravan animal cap, `ResidentRecord` away fields in a `mapPair` (same JSON). Test: `HH_FAST_N75=1` (`WaveN75Test`), regressions N7/N8/N9/N4 green. Docs `docs/design/N75.md`.
- **N5 village buildings** (2026-11-29): 13 blueprints appended to `index.json` (woodshed 0; bakery, smithy, carpenter_shop, herbalist_hut 1; greenhouse, mason_yard, stable, chapel, school 2; bathhouse, library, manor 3 = rare, `ExpeditionRewards.RARE_BLUEPRINT_IDS`; `BlueprintLibrary.TIER` is `Map.ofEntries`; `civic.unlocked` was already the single "bought" list), generated by `tools/gen_n5_blueprints.py` (validates room/door/signature offline; `tools/bp_preview.py` = crude offline render), no new blocks. `town/BuildingBonuses` (server, in-memory cache, refresh <= once per in-game hour or after a rescan found something): chapel (memorial stone + >= 2 candles) = thought `prayed` at dusk within 8 blocks, school (lectern + cradle) = children grow 20% faster via `stats["school_<uuid>"]` credit in `Families.tickDailyGrowth` (+10% and mentor state with a teaching elder), bathhouse (>= 4 water sources + cauldron) = thought `clean`, library (>= 12 bookshelves) = +10% XP for residents whose bed is within 24 blocks (`SettlerEntity.addXp`), woodshed chests (outside rooms, >= 3 `firewood_pile` within 5) = fuel store (`Heating.fuelStorage`); `IdleActivity`/`ChildPlayActivity` stroll to these buildings (`strollTarget`); `ConstructionScreen` shows `blueprint.hearthholm.<id>.desc` as a hover tooltip; Chronicle ch.6 lists the new plans. Test: `HH_FAST_N5=1` (`WaveN5Test`; `HH_N5_SHOWCASE_ONLY=1` = only the far showcase + screenshots, ~100 s), regressions N1/N9/WAVE4/N7. Docs `docs/design/N5.md`, `docs/waves/N5.md`. Screenshots `docs/screenshots/hh_n5_*`. Deviations: library 384 / manor 506 blocks (>350), manor height 12, dirt instead of farmland in the greenhouse.
- **N6 main story chain «Пепел над Хартхольмом»** (2026-11-29): 4-chapter questline in `quest/` (`StoryChapter`, `StoryState` optional `"story"` in `Settlement.Extra3`, `StoryChain`, `AshLair`, `StoryUi`, `StoryView`), items `ASH_SIGIL`/`ASH_SHARD_COMPASS`/`LAIR_MAP`/`CHIEFTAIN_TROPHY`, loot tables `expedition/ash_scar` & `story/ash_lair`, Town Hall Quests sub-tabs (`QUESTS = 6`) + `Defender of Hearthholm` title, `Destinations.ASH_SCAR` exclusivity in Ch.III, `AshLair` basalt ruins + 3+ War-Horn party assault (`S_ENCOUNTER`/`S_LOSING`/`retryAfter` + `STORY_DESPAWN_TICKS` cleanup & `onEntityLoad`), `StoryUi.DUE` warehouse flush. N6.2 fixes: Ch.IV despawn timer preservation in `StoryChain.complete`, `!r.isAway()` healer filter, `ch2.need_tier` status, full-inventory/offhand sigil & map checks, `AshLair.buildIfLoaded` settlement overlap guard, `SettlerEntity.canDefend` 28-block party radius, RU `"на на "` & `ch4.reward` truncation fixes. Test: `HH_FAST_N6=1` (`WaveN6StoryTest`, `fails=0 PASS`), regressions N1/N5/N9/WOLF_QUEST/CHIEFTAIN green. Docs `docs/design/N6.md`, `docs/waves/N6.md`. Screenshots `docs/screenshots/hh_n6_*`. Deviations: Town Hall card intro instead of scout entity, dedicated `ash_sigil`, Ch.IV rare blueprint fallback grants +12 marks at Tier 3 since `BlueprintLibrary.TIER` unlocks tier-3 plans automatically.
- **S1 stabilization + farmer seed flood** (2026-11-30): cause = `ApiaryEcology` grew 3 crops per hive every 5 s by a bone-meal jump (~2500 steps/hive/day); now 1 step per hive per 30 s (max 3 hives). Farmer keeps a planting reserve (`FARMER_SEED_RESERVE` 64) and `settlement/SeedPolicy` caps the warehouse (seeds 128, carrots/potatoes 1280, wheat 1920): the surplus is composted or left on the ground. Also: beekeeper scan cache, seasonal growth only inside settlement claims (`SEASONS_WORLDWIDE_CROPS`), bathhouse/library/manor are scroll-only, adaptive Town Hall tabs, I1/N5/N7/Wave8 test fixes, `SettlerEntity`/`SettlementService` split (see `docs/design/Stab.md`, test `WaveStabTest` / `HH_FAST_STAB`; the name S1 now belongs to the town council).
- **F1 seasonal festivals** (2026-11-30): `town/Festivals` (day 4 of each season, tier>=1 and >=5 residents; phases PREP 0 / ACTIVE 6000 / FEAST 12000 / END 14500; alarm/raid/rift cancels), `settlement/FestivalState` in Extra3 (`festival`, optional), `SeasonFestivalActivity` (the old wave-B `FestivalActivity`/`Festival` stay), tracked temporary decorations (<=24, only into air, removed also after reload), Sowing (romance boost, farmers late), Midsummer race (vanilla bell, `UseBlockCallback`), Harvest fair (forced N4 fair, crop hand-in `TownHallAction.FEST_HANDIN`, no manage rights needed; F1.4: overflow-safe accepted count & one-time variety bonus + dirty on cleared decor + RU polish), Hearth night (campfire, free heating, gifts, children). No raid/rift on a festival day. Details `docs/design/F1.md`; test `HH_FAST_F1` + regressions N4/N7/N8 green.
- **C1 wool -> cloth -> warm clothing** (2026-11-30): items `cloth`/`warm_coat`/`wool_hat`, workshops `loom_station` (`Workshop.WEAVING` 1024) & `tailor_table` (`TAILORING` 2048) via `HorizontalBlock` (`isPathfindable=false`) + `Settlement.discoverChunkWorkSites`, professions `weaver` (`WeaverJob`: 3 `#minecraft:wool` -> 2 `cloth`, faster with level) & `tailor` (`TailorJob`: `warm_coat` 5 cloth + 1 leather & `wool_hat` 3 cloth up to `undressed + TAILOR_STOCK_SPARE`), `HerderJob` shear cooldown (`HERDER_SHEAR_COOLDOWN_TICKS = 40`) over closed fences, `settlement/Clothing` + `ResidentRecord` optional CODEC fields + `SettlerEntity` `DATA_WARM_CLOTHING` (`SettlerRenderer` dyed leather stand-in), Autumn/Winter auto-dressing (incl. children), winter wear (`CLOTHING_MAX_DURABILITY = 14`), no outdoor `"cold"`, half cold-house penalty (`Heating`), `60%` outdoor job speed & earlier return (`SettlerSchedule`, `BuilderJob`), `CaravanCatalog` cloth buy & coat sell, Goals tab `WinterReadiness` clothing row. Details `docs/design/C1.md`; regressions N7/N8/N5/HERDER green, `WaveC1Test` (`HH_FAST_C1`, 3-run budget).
- **Q1 golems & pets** (wave id Q1: G1 is the shard gear) (2026-12-05): `entity/golem/` - `TownGolemEntity` (abstract base: dormant/crumble + repair, levels 1-5 +15% hp/dmg, `GolemCharacter` x6 with bubble pools `golem.<char>.<situation>` + `golem.kind.<kind>.<x>` from `tools/g1_texts.py`, orders PATROL/FOLLOW/STAY, retreat <30% to `shelter()` until 75%, regen) + `PetGolemEntity` (heart on the ground = player's own stone golem, 27-slot bag, never hauls), `FlowerGolemEntity` (plants flowers, calms/feeds bees, flees foes, hides at night), `GiantGolemEntity` (archer rider, own non-pickable arrows), `RiftGolemEntity` + `ShardSpiritEntity` (keeps distance, 2 spirits), `WoodGolemEntity` (`PlayerRideableJumping`; grabs/throws mobs; hurls the rider up to 30+11*(lvl-1) blocks, soft landing via `Golems.HURLED` + `ALLOW_DAMAGE`, returns to patrol 1 min after). `Golems` = raise/handleAction; hearts `GolemHeartItem(kind)` (old `golem_heart` on a miner still = R6 miner golem); payloads `OpenGolem`/`GolemAction`; `client/screen/GolemScreen`; `SmithJob.townGolemDuty` repairs town golems from the warehouse. No limit on town golems. Textures `tools/gen_g1_tex.py`. Test `HH_FAST_G1=1` (`WaveG1Test`), regression `HH_FAST_R6=1`. Docs `docs/waves/G1.md`. NB: a fresh container needs `apt-get install libegl1 libgl1-mesa-dri` for the client test.
- **W1 scientist-engineer** (2026-12-07): `town/lab/` - `LabTech` (Tech tree DRAFTING->BALLISTA/LENSES->SEARCHLIGHT/ENGINE->PLANE, Craft BALLISTA/SEARCHLIGHT/PLANE; costs via tags), `LabState` (in `Settlement.lab`, Extra7 codec: done/queue/progress/paid; queue cap 6, queueable = prereqs done or earlier in queue), `Lab` (table lookup = `CraftPlanner.workshop(LABORATORY)`, all-or-nothing pay, finish -> chronicle `KIND_RESEARCH` / item to warehouse, payloads `OpenLab`/`LabAction`, cascade cancel with refund). `Workshop.LABORATORY` role 8192, block `research_table`, `EngineerJob` (pays from warehouse, `Study` at the table, ticks `Balance.LAB_*`). `entity/vehicle/`: `CropDusterEntity` (client-simulated Mob, `isFlyingVehicle`, fuel synced, 2 seats, 27-slot cargo), `BallistaEntity` + `Ballistas` (archer/crossbowman mans it via `ArcherJob`, heartbeat `manned()` ejects idle riders, settler bolts hit only foes), `VehicleItem`. `SearchlightBlock` + `SEARCHLIGHT_POI` (glowing at night, `MobSpawnMixin` blocks natural spawns). Client: `LabScreen`, `CropDusterModel/Renderer`, `BallistaModel/Renderer`, `PlaneHud`. Art `tools/gen_w1_tex.py`, assets `tools/w1_assets.py`, texts `tools/w1_texts.py`. Test `HH_FAST_W1=1` (`WaveW1Test`). Docs `docs/waves/W1.md`.
- **W2 dual wielding** (2026-12-07): `LabTech` branch MARTIAL: FENCING (drafting; `SettlerMeleeGoal` interval x0.9) -> DUAL_WIELD. `combat/DualWield`: `isWeapon` = #swords/#axes, `allowed(ServerPlayer)` = any managed settlement researched (synced each second by `DualWieldSync`, client flag `clientAllowed`), `asMainHand` swaps hands + their MAINHAND attribute modifiers for one blow, `handleOffhandAttack` (payload `OffhandAttack`, own per-player off cooldown via game time, main `attackStrengthTicker` saved/restored with `LivingEntityAccessor`), `openGuard` clears `damageCooldownTime` for charged dual blows (also `AttackEntityCallback` for the main hand). Client: `ClientDualWield` + `DualWieldAttackMixin` (`Minecraft.startAttack` HEAD: main recharging + off ready -> off blow), off-charge bar under the crosshair. Settlers: `SettlerMeleeGoal` second cooldown `nextOff` (blades alternate), `CombatGear` takes the most durable spare blade instead of the shield (`takeSecondBlade`). Shard sword: per-stack `USE_COOLDOWN` group a/b (`ShardSwordItem.ensureOwnDash`), off-hand dash only with the research; settlers `DASH_COOLDOWN_OFF`. Texts `tools/w2_texts.py`. Test `HH_FAST_W2=1` (`WaveW2Test`). Docs `docs/waves/W2.md`.
- **W3 bolts, ballista tower, parry, whirlwind** (2026-12-07): `LabTech` SPECIAL_BOLTS (ballista) -> BALLISTA_TOWER; PARRY (dual_wield) -> WHIRLWIND; `LabScreen` 5 columns (NODE_W 52, panel 412). `entity/vehicle/Bolts`: kinds ARROW/INCENDIARY/EXPLOSIVE/CHAIN (items `incendiary_bolt`/`explosive_bolt`/`chain_bolt`, shapeless recipes), `choose` for settlers, `takeFor` for the player (bolt in the main hand), foes-only effects (fire patches ticked server-side, no fire blocks; `blast` = custom damage, no block damage), chain = pierce via `AbstractArrowInvoker`. `BallistaEntity.fire(level, shooter, target, kind)`, `maxPitch()` 62 on a `BallistaMountBlock`. Mount: `Blueprint.cost` = one ballista; `onPlace` -> scheduled tick -> `Ballistas.install`. Blueprint `ballista_tower` (tools/gen_w3_blueprint.py), research-only via `BlueprintLibrary.RESEARCH_ONLY` + `Lab.finish` adds it to `civic.unlocked`. Archers (`BoltWork`): fetch bolts, fletch bolts (town target 16 each), rearm empty mounts from the warehouse (`Ballistas.emptyMount` scans `builtStructures`). `combat/BladeArts`: parry window via payload `BladeArt` (client `startUseItem` HEAD in `DualWieldAttackMixin`; shard sword -> sneak), `ALLOW_DAMAGE` cancels front melee blows, stun + riposte x1.5 (`ShardArmorMixin` chain); settlers parry 25%; whirlwind (client sneak+attack, both charges; settlers in `SettlerMeleeGoal` when >=3 foes). `DualWieldSync` is now an int bit set. Texts `tools/w3_texts.py`, art `tools/gen_w3_tex.py`. Test `HH_FAST_W3=1` (`WaveW3Test`). Docs `docs/waves/W3.md`.
- **W4 land, quarters, hunting grounds** (2026-12-08): `settlement/Land` (in `Extra7.land`): painted 4x4 cells on the hall grid (`TerritoryMask` reused) + `Quarter` rects; `Settlement.contains` / `inLand` / `TerritoryMask.closed` use it. Until `edited`, `Land.refresh` (every 20 ticks, on create/remove) fills the old tier circle split Voronoi-style with neighbours; `Land.budget` = circle cells; `Land.chunks` replaces the radius box in `discoverWorkSites` and the bed scan. Hall map: `TerritoryEdit.layer` LAND/CLOSED, `TerritoryMask.editLand` (budget, never a neighbour's cell, CLEAR_ALL = back to the circle); `TerritoryMapData` carries land/quarter/foreign bits; `TerritoryMapScreen` tabs (opens on land), `ZoneMapWidget.setTerritoryMode(land, quarters, foreign, landMode)`. Boundary stake block (`BoundaryStakeBlock`, no collision) + `settlement/Quarters`: two stakes -> offer, click buys (`Caravan.payMarks`, 1 mark / 64 new blocks, side <= 128, <= 512 from the hall, no overlap), sneak-click twice releases, dust outlines while holding a stake. Work site `hunt` (`hunt_marker`, `WorkZone.Spec.HUNT` 64x64 cells of 2): `HerderJob.grounds/prey/huntable` hunt only inside drawn grounds and never on another town's land (no grounds = no hunting); `CullTask` lets fleeing game go. Texts `tools/w4_texts.py`, art `tools/gen_w4_tex.py`. Test `HH_FAST_W4=1` (`WaveW4Test`). Perf probe `HH_PERF=<save>` (`PerfProbe`: copy of a real save, dormancy off, census, 60 s mspt + JFR to `build/run/clientGameTest/perf.jfr`). Docs `docs/waves/W4.md`. Perf/fixes in W4: codec defaults for `closed_zone`/`harbor`/`lab`/`land` were ONE shared instance for every town loaded from an older save (DFU `optionalFieldOf(name, new X())`) - now marker defaults + `Settlement.fresh(...)`; never use a mutable default instance in a codec again. `tier()` checks hall/warehouse once; `SettlerMilitary.wantsRetreat` does cheap checks before `retreatSpot`; `SmartRouting.findReachableApproach` runs two multi-target A* searches (touching tiles, then the rest of the best 20) instead of up to 20 single ones (that was a 180 ms tick).
- **W5 food at work** (2026-12-08): `town/Provisions` - `hungerFactor` (work hours: `Balance.WORK_HUNGER_PERCENT` by profession path, double shift x2, party march 150/200 % off the land / beyond 256 blocks or another dimension, wounded <70 % x1.5; cached once a second in `SettlerEntity.provisionsFactor` - start the cache tick at -100, never Integer.MIN_VALUE: the subtraction overflows and the cache never refreshes), `shiftSpeed` (x1.5 in `workSpeed`, `breakTicks`, builder delay), `Settlement.doubleShift` (Extra7 `double_shift`), `TownHallAction.DOUBLE_SHIFT` (text = profession path, refused below 15 food/resident, `checkFood` ends all shifts), People tab sub-view `peopleSub` (stats `shift.<path>`, `shift.min`). Rations: `packRation` in `Party.call/companion` (30 nutrition, portable food only, not `#hearthholm:healing_soups`), `marchTick` (starving: weakness+slowness+`hungry_march`), `expeditionRation` (18/member/day, power x60-100 %), `convoyRation` (12/day, short = +1 day). Healer: `HealerJob.Heal` calls `serveBroth` once on arrival (pocket then warehouse, broth first; `warm_broth` x2 heal + regen, `warm_soup` x1.5). New food `broth` (bowl + cooked chicken + carrot). Texts `tools/w5_texts.py`, art `tools/gen_w5_tex.py`. Test `HH_FAST_W5=1`. Docs `docs/waves/W5.md`.
- **W6 feasts and famine** (2026-12-08): `town/Feasts` - `Kind` REGULAR/MOOD/WEDDING/WORK (`FESTIVAL` action arg = kind; cost = festival cost x `FEAST_COST_MULT`; stats `feast_kind`/`feast_until`, 3 days): MOOD +mood thought, WEDDING engagements as on sowing day and birth chance x3 (`Families`), WORK x1.15 in `Provisions.shiftSpeed` via `workBoost`. Helping dishes `hearty_stew` (haste, +25 % work for heavy trades miner/lumberjack/builder/mason/smith) and `field_bread` (absorption); `EatActivity` lets heavy trades pick them first, `CraftPlanner` KITCHEN asks `Feasts.dishOrders` first (1 per worker, max 8). Famine: `VillageRequests` famine template (chance 35 % winter / 15 %, marks >= 24, relation +25), `Feasts.tickFamine` sends `town_famine` news to other owners within 600 blocks when food < 3/resident. Town Hall Overview: kind-cycle + start buttons (`feastKind`). Texts `tools/w6_texts.py`, art in `tools/gen_w5_tex.py`. Test `HH_FAST_W6=1`. Docs `docs/waves/W6.md`.
- **W7 samurai blade** (2026-12-08): `item/samurai/SamuraiBladeItem` (sword props from `Balance.SAMURAI_BLADE_*`, own ToolMaterial 2400 durability, `#minecraft:swords`; use = dash, per-hand USE_COOLDOWN groups `samurai_dash_a/b` like the shard sword; client parry moves to sneak+use in `ClientDualWield.tryParry`). `SamuraiBlade.dash(e, dir, hand[, max])` works for any LivingEntity: steps 0.25 along the horizontal look, stops at walls (steps up 1), teleports, cuts `victims` (foes within 0.9 + half width of the segment: dasher target / who hunts it / last hurt mob, plus `TownGolemEntity.isFoe` for players and settlers) for `SAMURAI_DASH_DAMAGE_X10`. Smith-only recipe: no JSON; `CraftPlanner.evaluate` (SMITHY) refuses with `order.hearthholm.needs_research` before `LabTech.Tech.SAMURAI_BLADE` (MARTIAL 3,4, needs dual_wield), then `SamuraiBlade.forgeOptions` adds the hard-coded option. Settlers: `SamuraiBlade.settlerTick` from `SettlerMilitary.tick` (target 2..4.5 blocks, stops 1 block short). `LabScreen` queue now two columns of three under row 4 (`QUEUE_Y`). Texts `tools/w7_texts.py`, art `tools/gen_w7_tex.py`. Test `HH_FAST_W7=1`. Docs `docs/waves/W7.md`.
- **W8 Samurai nation** (2026-12-08): `threat/SamuraiWar` (stats `samurai_war`/`samurai_next`/`raid_nation`/`samurai_ash_next`/`samurai_won`; `onResearch` from `Lab` on SAMURAI_BLADE; `tryStart` in `Threats.tick` before the Ashborn check; `start` saves the Ashborn day, `onEnd` from `endRaid`/`cancelRaid` restores it, plans +10 days and puts `samurai_trophy` into `lab.done` on the first win). `Threats.nk` swaps raid texts to `*_samurai`; `spawnWave` uses `SamuraiWar.raiderType`. `entity/samurai/SamuraiEntity` + `NinjaEntity` extend `AshbornEntity` (`ashLoot()=false` skips charcoal/sigils/story kills; dash in `customServerAiStep`; drop chances set after `finalizeSpawn`), `ShadowCloneEntity` (PathfinderMob, not saved, owner side via `townSide`). `combat/ShadowArts` (AFTER_DAMAGE, melee only: mask `stepBehind`, suit `callClones`; armour material `ARMOR`, repair tag `ninja_repair`). `SamuraiBlade.foe`: raider dashers cut players/settlers/golems. Art `tools/gen_w8_tex.py`, texts `tools/w8_texts.py`. Test `HH_FAST_W8=1` (use a fresh dummy per blow: hurt-time blocks AFTER_DAMAGE). Docs `docs/waves/W8.md`.
- **W9 Samurai camp + shadow arts** (2026-12-08): `FortKind.SAMURAI_DOJO` (no captain/prisoners/rift/raid link, never in `planForRegion`; `FortGarrison.dojoMember` samurai + every 3rd ninja; chest kind `dojo` -> `loot_table/fort/dojo.json`; no banner = no outpost). `SamuraiWar.planDojo` (from `declare`, 220..360 blocks), `tickDojo` (from `Threats.tick` each second: builds via `FortPlacer.placeAt` with checks once `footprintChunksLoaded`, shifts 0.12 rad around the town on failure, 8 tries then +3 days; watches `liveDojo` and plans the next one +10 days after clearing), stats `samurai_dojo_*`. `SamuraiEntity.materialChance` (tag `hh_fort:` -> 15 %). Lab: `Branch.SHADOW`, techs `NINJA_MASK` (requires lab marker `samurai_trophy`) / `NINJA_SUIT`, crafts `NINJA_MASK`/`NINJA_SUIT`; `LabScreen.hidden` hides the branch until the trophy. Tree layout: MARTIAL on row 0, the chain parry(3,0) -> samurai_blade(3,1) -> ninja_mask(3,2) -> ninja_suit(3,3) runs down (same-column links drawn vertically), MECHANICS moved to row 4. 26.x: black wool is `Items.WOOL.black()`. Blueprint `tools/gen_w9_dojo.py`, texts `tools/w9_texts.py`, test `HH_FAST_W9=1`, docs `docs/waves/W9.md`.
- Test dispatch: `HH_ONLY_<W>=1` for the legacy waves D..J3 means "this wave and the later legacy ones"; the **standalone** waves K1, K2, L0, M1, M2, L1, L2, L3 run only alone (or several at once: `HH_ONLY_L1=1 HH_ONLY_L2=1`) or in the full run;
  waves M1 and later collect their failures (`WAVE <x> FAILED`) so the others still run. New wave = flag + `standalone` entry + one line in `HearthholmClientTest`.
- Tools: `minecraft/tools/tg-report.sh <text> [--zip f] [photos...]` sends the Telegram report (token/chat in `~/.config/hearthholm/`), `minecraft/tools/package-offline.sh <mod dir>` repacks the zip with a fresh jar when Modrinth is unreachable.
  Screenshots of the night run are in `docs/screenshots/hh_m1_*, hh_m2_*, hh_l1_*, hh_l2_*, hh_l3_*`.

## Owner feedback channel (Telegram bot)
The owner playtests in real survival and sends fixes + screenshots to a Telegram bot made for us. The token is NOT in
the repo (public). It is in `~/.config/hearthholm/telegram_bot_token` (lost on container restart → ask the owner once and
save it there again, chmod 600). Read only new messages:
`curl -s "https://api.telegram.org/bot$(cat ~/.config/hearthholm/telegram_bot_token)/getUpdates?offset=<last_update_id+1>"`;
photos: `getFile?file_id=` → `https://api.telegram.org/file/bot<token>/<file_path>` into the scratchpad. Last read
update_id = **331527548**. Ignore the old .mp4/.mp3 documents (another project).

## L0 DONE (2026-11-19 evening): lumberjack + levels + config
- Lumberjack: `LumberjackJob.Fell` (walk, chop from up to 6.2 blocks when the approach fails, give an unreachable tree a 1200-tick rest instead of retrying it forever); levels
  1.5x slower (`Balance.LEVEL_XP` {0,150,450,900,1425}); `config/hearthholm.json` now carries `CONFIG_VERSION` (2): an older file is moved to `.v1.bak` and the new defaults are used.
  `WaveL0Test` (`HH_ONLY_L0=1`) OK; docs `docs/waves/L0.md`, `docs/design/L0.md`.
- **Real cause of the random J2 failures** ("tree not chopped", "radius behaviour no longer chops"): the test trees stood on GRASS blocks, which are not in `BlockTags.DIRT`; the
  lumberjack only counts a log with a dirt-tag block below, so a tree became choppable only when the grass randomly turned into dirt (~1400 ticks). Fixed in the J2/L0 tests by putting
  dirt under the trunk (worldgen does the same). Production code was fine.
- Other test flakes fixed on the way: wave E fuel check (coal count vs concurrent deliveries), I2 loot (archer frozen), C chieftain minions (sampled), D healer hours.
  Still flaky and unrelated: wave C `brute did not break through the palisade` (the brute wanders off 34 blocks), seen once in about eight runs.
- (L1, L2 and L3 were done in the night run of 2026-11-19 to 20.)

## NIGHT PLAN 2026-11-19 -> 20: DONE (M1, M2, L1, L2, L3 implemented, each tested alone with its screenshots; see the Status lines above; the report of each wave went to Telegram)
(original plan text below, kept as the reference of the owner decisions; owner asleep: work through it without questions, report to Telegram after every wave)
Owner decisions (answered 2026-11-19 late): **order = bugs and small things first**; miner directions = **one choice on the stone** (forward / right / left / back / all);
food kept at the end of a shift = **miner 8, everybody else 2**; torches, ladders, pickaxes and tools are never handed in by miner and builder; reporting = **Telegram report + zip after every wave**.

**Telegram reporting** (owner's own bot chat): token in `~/.config/hearthholm/telegram_bot_token`, chat id in `~/.config/hearthholm/telegram_chat_id` (both chmod 600, NOT in the repo; if a
file is missing: ask the owner for the token once, the chat id is `message.chat.id` in `getUpdates`). After each finished wave:
`curl -s -X POST "https://api.telegram.org/bot$TOK/sendMessage" --data-urlencode chat_id=$CHAT --data-urlencode text="..."` and
`curl -s -X POST "https://api.telegram.org/bot$TOK/sendDocument" -F chat_id=$CHAT -F document=@minecraft/dist/hearthholm-0.1.0-mc26.3.zip -F caption="..."`
(zip is ~3 MB, limit 50 MB). Keep reports short: what changed, test evidence, what to look at in the game, known gaps. Last read update_id = 331527548.

**Order of work** (each wave: implement, own test `HH_ONLY_<W>=1`, docs `docs/waves|design/<W>.md` + TOC lines, zip, commit, push to `claude/lucid-hypatia-ri79og`, Telegram report;
one full run at the very end; unrelated known flaky tests are NOT worth more than one rerun):
1. **M1 bugs and small things** (all from messages 162-165):
   a. Blueprint names show the raw key `blueprint.hearthholm.c...` (photo 162): 4 of 16 blueprints have no names in `tools/gen_lang.py`: `cottage`, `townhouse`, `fisher_hut`, `l_house`
      (EN + RU). Also add a fallback label (humanized id) when a key is missing, and a test that every id in `blueprints/index.json` has both translations.
   b. The carpenter's workshop message "В комнате нет печи: плавки не будет" (`gui.hearthholm.heat_no`, photo 164): show the furnace hint only for workshops that
      smelt (find which: furnace recipes via `Recipes.usable(level, item, kind, true)` / `CraftPlanner`), never for the carpenter.
   c. **Owners vs guards:** a player who is an owner or co-owner (`Settlement.owner`, `Civic.coOwners`) who hits a guard must NOT be attacked or killed by guards (find the
      retaliation target logic of settlers/guards; the hit may still hurt, no retaliation, no "hostile" memory). Strangers keep the old behaviour.
   d. **Co-owners get the village chat notifications** the founder gets (raids, tier-ups, deaths, hunger...): every message sent to the owner also goes to every online co-owner.
   e. **Food use x2.5:** `SettlerEntity.tickNeeds` hunger rate `1/1800` per tick x2.5 (new `Balance.HUNGER_RATE_PERCENT = 250`; the settlement ate too little, food piled up).
   f. **End-of-shift unload keeps work supplies** (my K2 `BaseJob.keptGear/unloadInto`): add a per-job hook (`Job`/`BaseJob.keepsAtShiftEnd(ItemStack)`): the miner keeps torches,
      ladders, filler blocks he needs, his pickaxes, and up to **8** food (`SHIFT_END_KEEP_FOOD_MINER`; everybody else 2); the builder keeps shovel and pickaxes.
   g. **Builder fetches pickaxes** (like the shovel): `BuilderJob` tool handling takes a pickaxe from chests/warehouse when he has none or it broke, and digs stone/ores with it
      (equip the best tool for the block being cleared); today he clears stone by hand/shovel (x100 slower).
2. **M2 stake and miner QoL:**
   a. **Stake screen: checkmark / cross** per material (warehouse has enough / not) next to the icons (photo 162: "Материалы (9x7, высота 10)"), needs the stock counts from the server
      (extend the site payload); plus a button **"Добавить недостающее в заказ"**: orders for the missing items go to the workshops present in the settlement
      (`SettlementService.setOrder`), only items some present workshop can craft, the rest stay crosses with a chat hint; pressing twice must not duplicate orders.
   b. **Miner tunnels:** longer branches (`MinePlanner`/`DrawnPlanner`, new Balance key for the branch length, he under-digs the sides now) and a **direction option** on the stone:
      forward (the way the marker/sign faces) / right / left / back / all. He goes down the EXISTING access stair and digs the branch in the chosen direction, never re-digging the
      shaft; test: a plan per direction, the stair is shared.
3. **L1 combat roles** (spec in the next section; cavalryman LAST inside L1, highest risk: an NPC rider has to steer a horse; the vanilla `WOODEN/IRON/NETHERITE_SPEAR` items exist in 26.3).
4. **L2 work zones** (farmer 30x30 + fertilizer barrel, fisher 10x10 + fish bucket, warrior 50x50 + stone-with-sword marker), reuse `WorkZone`/`ZoneMapService`.
5. **L3 visuals** (custom particles, ghost blueprint preview ~30%).
Verbatim of the new Telegram messages (Russian):

```
[message 163]
Исправить баг с выводом названий чертежей, на множестве есть такая ошибка + добавить фичу, что галочкой отмечено то что есть на складе, а то чего нет крестиком.

[message 164 (photo caption)]
Какие функции сейчас исполняет плотник? В комнате нет печи - плавки не будет, что это за сообщение и если там обязательна печь и какая именно, то почему она не входит в чертеж дома

[message 165]
С плотником разобрался но сообщение с печью не особо актуально для дома плотника.

Дополнительно хочу добавить им такую логику:
На колышке строителя будет как я ранее сказал галочка и крестик, и рядом будет кнопка «добавить недостающее в заказ» чтобы автоматически то чего не хватает перешло в заказы к мастерам которые присутствуют в поселении.

Увеличить расход еды в 2.5 раза у поселения, т.к сейчас слишком быстро еда копиться

Также шахтеру в его тоннели добавить дальность самих веток, т.к сейчас он мало обкапывает по сторонам, и добавить направление «вперед к табличке, вправо, влево, назад» чтобы он мог копать в противоположных направлениях к таблице, но чтобы не перекапывал свой спуск вниз из-за этого, а спускался по уже имеющемуся и копал в другом направлении.

Также шахтер сейчас выкладывает факелы и еду в сундук по окончанию дня, что неудобно, нужно сделать чтобы они не выкладывали нужные инструменты для работы

И еще хочу чтобы строитель тоже автоматически в инструменты брал себе кирки для работы, т.к руками ему долго обкапывать если кирка сломалась и ты этого не заметил.

Также когда игрок которого добавили в владельцы деревни случайно бьет стражника, стражники нападают на него и убивают, этого не нужно делать, и плюс новому владельцу деревни не приходят уведомления о деревне в чат, он их не видит

пока на этом остановимся
```

## OWNER REQUEST 2026-11-19 evening (Telegram message 161, final edited text) - THE NEXT WORK, start after K1/K2 are packaged
Owner: "for now these changes; after my test we go on with everything else. Write the code architecturally, so functions can later be changed or
reworked without breakage." Verbatim (Russian):

```
Разница между воином и стражником должна быть более видимой:
Стражник должен получать сигнал о том, что кто то из жителей атакован, и бежать туда , где его атаковали, и убивать враждебного моба, также стражник должен быть больше по здоровью на 10% чем воин, и медленнее на 20% бегать.
Воин должен патрулировать территорию, без знака территорию поселения, со знаком территорию отмеченную игроком.
Также у него должно быть на 10% меньше здоровья чем у стражника, но он должен быть быстрее чем стражник.
При этом каждому из них можно выдать щит, которым он сможет блокировать удары врагов. 
Лучник должен быть меньше чем воин по здоровью на 10%, и стрелять во врагов по логике скелета, то есть ходить в бок или взад при прицеливании, чтобы по нему было сложнее попасть или догнать. Также лучнику можно выдать арбалет, если он достиг 5го уровня, и ему был повышен ранг до арбалетчика за 25 марок (столько же стоит повышение стражника до рыцаря, а воина можно повысить до Кавалериста, с этого момента, если на территории поселения есть лошадь, и в сундуках, либо на лошади, либо у него, есть седло, Кавалерист может сесть на седло а ему можно выдать копье, которым он будет таранить врагов, бежать дальше, разворачиватся и снова таранить врагов.)

Также понизить скорость повышения уровней жителей уменьшено еще в 1.5х раз для баланса.

Для фермера, и рыбака, воина, мы делаем логику как у шахтера и лесоруба.

У фермера будет бочка с удобрениями, по нажатию правой кнопкой мыши теперь можно дополнительно выбрать на карте где он будет работать, зона 30х30 нарисована.

У рыбака ведро с рыбой (рыбу можно взять текстуру с самого майнкрафта), и можно настроить 10х10 блоков на карте где он будет рыбачить

У воина можно на марке выбрать зону 50х50, по которой он будет патрулировать и обходить. Марка теперь не таблица, а аккуратная модель камня в который воткнут железный меч.

Также подтверждаю концепт по поводу своих частиц, и подтверждаю концепт призрачных принтов зданий для строителя. Это тоже хочу чтобы было реализовано, прозрачность примерно 30%, но можешь определить на глаз, если не понравится мой вариант.

Также нужно исправить баг с лесорубом, т.к. если листва мешает ему добраться до дерева он стоит и смотрит на него вечно. Нужно чтобы он либо прокапывал листву либо все равно добывал это дерево с немного большего расстояния, это реализуй так как это будет проще и меньше шансов что сломает оптимизацию.

Пока такие нововведения,делаем, после моего теста пойдем по всему дальше. Также не забывай писать архитектурно код, чтобы потом можно было без поломок поменять какие либо функции, и переработать их если что-то изменится не в лучшую сторону.
```

**Planned split (one wave at a time, test + docs + zip + push after each; defaults chosen where the text is ambiguous):**
- **L0 quick fixes:** (a) lumberjack stuck looking at a tree behind leaves: dig the leaves OR chop from a slightly larger distance, whichever is simpler and cheaper
  for performance; (b) level-up speed 1.5x slower again (`Balance.LEVEL_XP` x1.5, for every profession).
- **L1 combat roles:** guard = warrior HP x1.1 and 20% slower; warrior = guard HP x0.9 (the text says "10% less than the guard") and faster than the guard; archer = warrior HP
  x0.9. Guard gets a distress signal when ANY resident is attacked: runs to the place and kills the hostile mob. Shields for guard and warrior (offhand, real blocking: today only
  the knight blocks, see `SettlerEntity` knight shield code). Archer strafes like a skeleton while aiming (sideways/back). Crossbow for the archer at level 5 via promotion
  "crossbowman" for 25 marks; knight promotion (from guard) also costs 25 marks (now 10); warrior -> "cavalryman" for 25 marks: needs a horse in the settlement and a saddle (in the
  chests, on the horse or on him), mounts it, holds a spear (check the vanilla spear item of 26.3) and charges: ram, ride on, turn, ram again.
  Warrior without a territory marker patrols the settlement, with a marker the player's marked territory.
- **L2 work zones (the miner/lumberjack WorkZone + ZoneMapService framework, J2/J3):** farmer: barrel with fertilizer, right click opens the map, 30x30 zone; fisher: bucket with a
  fish (vanilla fish texture), 10x10 zone; warrior: the marker block becomes a neat model "stone with an iron sword stuck in it" (not a table), 50x50 patrol zone.
- **L3 visuals:** own particle types (concept confirmed) and ghost blueprint preview for the builder (concept confirmed, ~30% opacity, judge by eye).
Defaults to remember: ask nothing, record assumptions in the wave docs; keep every new number in `Balance`/config; keep new behaviour in separate small classes/activities
(like `ShiftEndActivity`) so it can be swapped.

## RESUME HERE (2026-11-19)
- **Owner plan (2026-11-19):** the owner is play-testing the next professions one by one and will give direction on 2026-11-20; the project then
  goes profession by profession, each polished "to ideal". There is NO "K3" in any plan: after K2 only the idea list at the bottom exists.
  Do not start a new wave before the owner's message; first make sure K2 is green and packaged.
- **K2 status:** implemented, `HH_ONLY_K2=1` passes alone (workday, leisure, unload to the work-site chest and to the warehouse, once per workday, exact miner
  pace vs the old formula). Full-run findings fixed on the way: wave D healer test needs the civilians' workday (`time set 2000` for that phase);
  warriors/knights keep the old hours (D/I2 tests rely on them at 10000); wave C chieftain minion count is sampled every 10 ticks (one count after
  50 ticks was a race. The three minions DO spawn (max seen = 3); who removes them within 50 ticks is not established: the settlers or the test's noon sun, unverified).
- **K1 is finished.** `HH_ONLY_K1=1`: `K1 RESULT: OK` + `HHTEST DONE` (skip-missing, panes/chests/fences connected, stake keep/carry, 75 recipes without
  collisions, recipe book 77/77, chronicle pages, co-owners). **Root cause of the two old full-run failures** (`skip failed`, `panes missing`): NOT the builder
  logic but the test platform. The blueprint floor was cleared out of a STONE layer with an iron SHOVEL (wrong tool, x100): 76..195 ticks per block depending on
  the settler's random traits, 20 blocks overran the 2400-tick phase A budget, so nothing else was built yet (panes still air). Seen in a real full run
  (progress 11 -> 23 in 2400 ticks). Fix: the top layer of the test platform is DIRT (phase A now ends after ~240 ticks). The "stale builder job" theory
  was wrong; the test still resets the builder (UNEMPLOYED -> BUILDER) and switches off other stakes, harmless.
- Full client test in this 4-vCPU container: early runs failed at random places (wave D `warehouse full` once, J2 `tree not chopped` once, wave C
  chieftain minions once); the last full run passed C, D, E, F, G, H, H2, H3, I1, I2, J1, J2, J3 and failed only at K1 (fixed above). If D/J2 fail again, they are
  fixture timing (D `stockUp` now prints positions/loaded containers/empty slots). Note `HH_ONLY_<W>=1` means "that wave and every later one except K1" (K1 runs only with `HH_ONLY_K1`
  or with no flag), so `HH_ONLY_D` is ~20 min.
- New container checklist (this one had none of it): `apt-get install openjdk-25-jdk-headless libegl1 libegl-mesa0 libgles2 libgbm1`
  and `ln -s /usr/lib/jvm/java-25-openjdk-amd64 /opt/jdk-25`. Without EGL the client opens no window, Gradle still says
  BUILD SUCCESSFUL and `run-client-test.sh` prints `exit=0` with ZERO `HHTEST` lines: always check for `HHTEST DONE`.
  Allowed hosts needed: maven.fabricmc.net, meta.fabricmc.net, piston-meta/piston-data.mojang.com, libraries.minecraft.net,
  resources.download.minecraft.net, launcher.mojang.com. api.modrinth.com / cdn.modrinth.com are NOT allowed there, so
  `package-mod.sh` cannot run; the K1 zip was assembled by hand (fresh jar + the Fabric API jar and УСТАНОВКА.txt from the previous zip,
  same versions). Maven Central may answer 429 once: just rerun the build.
- Token economy: run long tests with plain background bash (`run-client-test.sh ... > file; tail`), not inside an agent.
  Gemini CLI is unusable (Google ended personal-subscription access, June 2026). Next: **K2**.
- Default branch is the old `claude/msayib-roblox-dev-skill-setup-xhh2j6`; it has 4 video commits (Aatrox vs
  Mordekaiser, calibration) not yet in `OpeRaGTX/video-studio`; move them there BEFORE merging PR #1.

## Waves K1 and K2 (both implemented, kept as the reference of the owner decisions)
**Retest note:** owner reported "drawing on the zone map does nothing" (J2 build); J3 could not reproduce it with real
simulated mouse input, raised edit reach to 16 and now shows the rejection reason in chat. Ask the owner to retest J3.

**K1 — builder, recipes, co-owners**
0. Zone map brush bug (owner retest, Windows): MC 26.3 SDL uses `InputConstants.MOUSE_BUTTON_LEFT=1, RIGHT=3`; `ZoneMapWidget`/`ZoneMapScreen` and J2/J3 tests used 0/1 → left click panned. Fix = constants everywhere (sent to the K1 agent).
1. Builder (owner photo: glass panes and chests stand unconnected):
   - after placing, update neighbour shapes: panes, fences, walls, iron bars, chests (double chests), stairs;
   - attachables (torches, lanterns, ladders, buttons, wall signs, trapdoors, doors) are placed only after their support
     block, never into air; facing is kept;
   - missing material: skip that block, keep building the rest, return to skipped blocks when materials arrive;
   - when the build is finished the stake is NOT dropped: it stays (option) or the builder carries it to the warehouse chest.
2. Recipes:
   - unlock ALL mod recipes in the recipe book on login;
   - add a Founder's Chronicle chapter with recipe pictures;
   - signpost and miner stone recipes must not collide with vanilla. The test checks every mod recipe against vanilla
     recipes for collisions.
3. Town hall "Add owner":
   - list of online players with "Add", co-owner list with "Remove";
   - co-owners manage everything; only the founder removes co-owners or breaks the town hall;
   - Codec default is an empty list.

**K2 — daily routine, miner pace**
1. The workday starts when undead begin to burn (sunrise, MC time ~0 = 06:00) and lasts 0.75 of daylight
   (~06:00–15:00). Then leisure (walk, talk, tavern) until dark; sleep at night. Guards keep their shifts.
2. At the end of the shift settlers deposit EVERYTHING except the held tool/weapon, armor and a couple of food items:
   to the chest near their work site, else the warehouse. Lumberjack: revert the J1 sweep filter (pick up all junk again).
3. Miner 2x slower than now; reaches the current (I1) speed only at level 5.

## Orchestration notes
- One background Sonnet agent at a time (they share files). Test rules are in AGENTS_BRIEF "Test runs": develop on
  `HH_ONLY_<wave>=1`, one full run at the end (~15–18 min).
- After a rate limit (429) or a container restart: commit+push the agent's leftover changes, then SendMessage the same
  agent to continue (it keeps its context). The stop hook demands pushing WIP whenever the tree is dirty or ahead.
- Verify each wave yourself: `git log`, `HHTEST DONE`, 1–3 new screenshots; then send the zip to the owner (SendUserFile).

## Remaining gaps / ideas
- Balance is theory + headless test only: tune after real play (now via `config/hearthholm.json`).
- End dimension untested for the party; raid casualties non-deterministic.
- Legendary hire, mason and smith lightly covered by the test.
- Ideas: ghost preview of blueprints, families and children, custom particle types, Balance as a JSON config.

## Agent prompt template
"Read `minecraft/mods/hearthholm/AGENTS_BRIEF.md` first and follow its token rules. Implement wave X: <scope>.
Extend the client test (keep ≤ ~14 min), review only your new screenshots, update README/DESIGN briefly (RU),
package, commit, push. Never ask questions. Report ≤ 20 lines." On HTTP 429/crash: agent commits WIP; resume it
via SendMessage (or start a new agent pointing at `git log`).
- C1.5 (Claude): перерисована графика C1 — иконки одежды, 3D-модели станка и стола портного, одежда вшита в скин жителя (вместо кожаной брони); HH_FAST_C1 fails=0.
- G0 (Claude): шахтёр копает до мировой Y (`bottom_y`, `MinePlanner.depth`), старые шахты конвертируются из `depth`; HH_FAST_N3 fails=0.
- G1 (Gemini): осколочное снаряжение (`steel_rod`, 5 инструментов, 4 предмета брони, пакет `item/shard`, `ShardArmorMixin`, выбор лучшего инструмента и осколочной брони/меча жителями); HH_FAST_G1 fails=0.
- План G: G1 осколочное снаряжение (код — Gemini, графика готова: `tools/gen_g1_tex.py`), G2 пепельные форты, G3 соседние поселения (код — Gemini после `G2_assets.md`/`G3_assets.md` от Claude), G4 великие постройки — целиком Claude. Спеки: `docs/design/G1_spec.md`, `G2_spec.md`, `G3_spec.md`; задание Gemini: `docs/gemini/GUIDE_G1.md` + `PROMPT_G1.md`.
- G1.3 (Claude): кирка 3×3 без приседа (в приседе 1 блок); боевые жители получают все способности осколочного снаряжения (рывок, лечение, броня); G1 и N3 fails=0.
- G2 prep (Claude): блоки фортов (charred_log/planks, ash_brazier, ash_war_banner, hearth_banner), иконка fort_map, макеты ash_camp/ash_fort/ash_warcamp + метки (`blueprints/forts/`, `BlueprintLibrary.fort/fortMeta`), превью HH_FAST_G2ART; задание Gemini: `docs/gemini/GUIDE_G2.md` + `PROMPT_G2.md`, ресурсы: `docs/design/G2_assets.md`.
- G2 (Gemini): пепельные форты в мире (пакет `world/fort/*`, `FortMapItem`, гарнизон с капитаном, пленники, аванпосты со Знаменем Хартхольма, связь с рейдами, добыча и свитки чертежей); HH_FAST_G2 fails=0.
- G2.3 (Claude): ревью G2 — гарнизон и отбитие аванпоста не считают бойцов мёртвыми, пока сущности форта не загружены (не было авто-зачистки стоянок и двойных гарнизонов); G2/N9 fails=0, N6 нестабилен (0 и 12), диагностика добавлена.
- G3 prep (Claude): макеты деревень village_forest/fishing/mining + метки (`blueprints/villages/`, `BlueprintLibrary.village/villageMeta`), знамёна деревень, наряды старейшины и гонца, превью HH_FAST_G3ART; спецификация G3 переписана: деревень много по миру, но редко (регионы 48×48 чанков, 35%), соседи — в 1200 блоках; задание Gemini: `docs/gemini/GUIDE_G3.md` + `PROMPT_G3.md`, ресурсы: `docs/design/G3_assets.md`.
- G3 (Gemini): редкие NPC-деревни трёх типов по всему миру на общем `WorldSitePlacer` (`world/village/`, `hearthholm:neighbours`), 7–8 жителей через `ForeignVillageActivity`, 4-вкладочный UI старейшины `VillageElderScreen` (торговля/просьбы/обмен специалистом/союз с приходом бойцов к воротам), гонцы зова о помощи и путевая метка (`VillageAid`), блок «Соседи» в ратуше; тесты `HH_FAST_G3`/`N4`/`N8`/`G2` все fails=0 PASS.
- G4 (Claude): великие постройки — собор, маяк, великая кузня, памятник основателю (чертежи `tools/gen_g4_blueprints.py`, сердца `block/GreatWorkBlock`, модели/текстуры `tools/g4_models.py`/`gen_g4_tex.py`), эффекты в `town/GreatWorks` (`hearthholm:great_works`), хук маяка в `Threats.startWarning`, строка в Обзоре; тест HH_FAST_G4. Спека и итог: `docs/design/G4.md`, `docs/waves/G4.md`.
- Фикс (Claude): мирные жители не быстрее бегущего игрока (`SettlerEntity.setSpeed`; бегство на 1.0–1.25 давало 11–17 б/с).
- P1 prep (Claude): спрайты товаров мастерских и обеденной корзины (`tools/gen_p1_tex.py`), спецификация `docs/design/P1_spec.md`, задание для Gemini `docs/gemini/GUIDE_P1.md` / `PROMPT_P1.md`.
- P1 (Gemini): свободные дела для 6 ремесленников (`entity/ai/spare/`: ремонт по чертежам `RepairBuildings` + `Settlement.Extra4`/`BuiltStructure`, натоптанные тропы `TrailTracker`/`PaveTrails` + `TOGGLE_TRAILS` в ратуше, броня в `SmithJob` и заточка `SharpenWeapons`, обед в поле `LunchRound` + `lunch_basket`, штопка `MendClothes`, стрижка через забор `ShearHelp`, товары `MakeGoods` для 5 мастерских + `Mint`/`CaravanCatalog`/`VillageTrade` + `recipe_book.json`, помощь стройке `HelpConstruction`, отдых `SpareRest`) и утилизация саженцев (`SeedPolicy` 32/вид, `LumberjackJob`, компостер в `FarmerJob`, приоритет топлива `Fuel`, `Mint` 64→1); `HH_FAST_N4`/`N8`/`G3`/`G4` fails=0 PASS (`HH_FAST_P1` 3/3 прогона, фикс координат тропы в `WaveP1Test` перекомпилирован); доки `docs/design/P1.md`, `docs/waves/P1.md`.
- P1 (Gemini) + P1.3 ревью (Claude): свободная работа мастеров (`entity/ai/spare/`), товары, саженцы; ревью — ремонт не спорит со стройкой, старые дома находятся по колам, заточка не в бою, тропы только от идущих, статус нехватки виден, 6 товаров/день.
- B1 prep (Claude): наряд барда, лютня, доска вестей, бумага «Вестника» (`tools/gen_b1_tex.py`, `tools/b1_models.py`), баллады/газета/реплики (`tools/b1_texts.py`, подключены в `gen_lang.py`), спецификация `docs/design/B1_spec.md` (ремонт по журналу разрушений от врагов, бард, газета), задание `docs/gemini/GUIDE_B1.md` / `PROMPT_B1.md`. Театр — B2.
- B1 (Gemini): журнал вражеских разрушений (`world/damage/` + 5 миксинов + `BreakBarrierGoal` + переписанный `RepairBuildings` + `WaveP1Test` Check #1), уникальный Бард при таверне (`Professions.BARD`, `Songbook`, `BardPerformance`, `BardJob`, «Песенник» в ратуше и выдача 2-стр. книги), еженедельная газета «Вестник» (`NoticeBoardBlock`, `GazetteService`, `GazetteScreen`, `GazetteReadActivity`), тест `WaveB1Test`. Театр — B2.
- B1.3 (ревью Claude): трава/камень чинятся землёй/булыжником, враги рядом — один запрос, песенник 32 без ежедневных пустых баллад, чтение газеты от прихода к доске, первый выпуск сразу, нейтральные тексты, тест TNT без владельца и травы.
- B2 (Claude: код, арт, тексты): кварталы после уровня «Город» (+6 жителей/+8 радиуса за квартал, без потолка; кнопка в «Целях»), театр — чертёж, сундук с костюмами, занавес, 4 костюма и 4 пьесы, спектакль раз в 3 дня с бардом и двумя актёрами, зрители на стульях, тест WaveB2Test.
- S1 prep (Claude): спецификация городского совета `docs/design/S1_spec.md` (запасы, работа, новосёлы, кварталы; вкладка «Совет», указы, выключение областей), тексты `tools/s1_texts.py`, задание `docs/gemini/GUIDE_S1.md` / `PROMPT_S1.md`; несобранный черновик Claude — локальная ветка `s1-draft-claude`.
- S1 (Gemini): городской совет (`town/council/`: `Council`, `Decree`, области `SUPPLY`/`WORK`/`HIRE`/`GROWTH`, `Extra6` с `councilOff`/`decrees`, `CraftPlanner.ordersFor`/`mealTarget`, `Districts.foundBy`, `SettlementService.spawnHire` + `COUNCIL_TOGGLE = 18`, вкладка «Совет» в `TownHallScreen` на 420 px с прокруткой указов), `WaveS1Test` + скриншоты (`fails=0 PASS`), регрессии B2/B1/P1/N4/N8 (`fails=0`).
- S1.3 (ревью Claude): совет не зовёт новосёлов, пока безработных не меньше свободных мест; указ о смене нормы — не чаще раза в день на вещь; документ старой волны стабилизации восстановлен как `docs/design/Stab.md` (её тест — `HH_FAST_STAB`).
- S2 prep (Claude): спецификация «совет строит сам» `docs/design/S2_spec.md` (нужды → чертёж, поиск ровного свободного участка без построек/полей/троп игрока, сутки призраком, начать/отменить, отвергнутые участки), тексты `tools/s2_texts.py`, задание `docs/gemini/GUIDE_S2.md` / `PROMPT_S2.md`.
- S2 (Gemini, ревью S2.3 Claude): совет строит сам (`town/council/`: `BlueprintFacts`, `PlotFinder`, `CouncilBuild`, `RejectedPlot`, `Council.Area.BUILD`, `BuildProject.council/startAt`, `Settlement.Extra6.rejectedPlots`, `COUNCIL_BUILD = 19`, бледный призрак без молота в `HammerPlacement`, «Начать сейчас / Отменить» в `TownHallScreen` и `[совет]` в `ConstructionScreen`), `WaveS2Test` (`fails=0 PASS`) и скриншоты (`hh_s2_ghost`, `hh_s2_council`, `hh_s2_building`).
- S3 prep (Claude): спецификация «совет заботится о людях» `docs/design/S3_spec.md` (область «Люди», бит 32: ученичество детей — семейное ремесло, уроки у мастера, опыт до 2-го уровня, профессия при взрослении; переучивание работников без места через полдня; ручное назначение игрока главнее 3 дня, мастера 4+ не трогаются), тексты `tools/s3_texts.py`, задание `docs/gemini/GUIDE_S3.md` / `PROMPT_S3.md`.
- S3 (Gemini): область совета «Люди» (`town/council/People`, `Council.Area.PEOPLE(32)`, рефактор `Council.slots()`, `Settlement.Extra6.apprentices`, `People.markManual`/`s3_manual_` на `SET_PROFESSION`, уроки в `ChildPlayActivity`, `Families.onGrownUp`, `Views.Settler.apprentice`, `SettlerScreen`, компактные 6 областей в `TownHallScreen`), `WaveS3Test` (`fails=0 PASS`) и скриншоты (`hh_s3_apprentice`, `hh_s3_card`, `hh_s3_council`).
- S3.2 (ревью Claude): код по спецификации без правок; S3, S2, S1, N8, N4 PASS; в N5 две устаревшие проверки, не связанные с S3 (число чертежей, теплица вне территории) — см. `docs/design/S3.md`.
- S4 prep (Claude): спецификация «совет берёт на себя оборону, торговлю и события» `docs/design/S4_spec.md` (области «Оборона» 64: пустые посты стражи, ополчение со склада в большой набег с возвратом профессий и оружия; «Торговля» 128: раз за караван продажа излишков и покупка еды/норм на марки склада в пределах бюджета игрока {0,10,25,50}, резерв 20 марок; «События» 256: праздник при унынии и полном складе, экспедиция для безработных с шансом ≥ 85 %; вкладка «Совет» — сетка 3×3), тексты `tools/s4_texts.py`, задание `docs/gemini/GUIDE_S4.md` / `PROMPT_S4.md`.
- S4 (Gemini): области совета «Оборона», «Торговля» и «События» (`town/council/`: `MilitiaRecord`, `CouncilDefense`, `CouncilTrade`, `CouncilEvents`, биты `DEFENSE(64)`/`TRADE(128)`/`EVENTS(256)` и порядок заседания в `Council`, `Settlement.Extra6.militia`, `Caravan.sellForTown`/`buyForTown`, `Expeditions.dispatch`, `Payloads.TownHallAction.COUNCIL_BUDGET = 20`, `Views.Settlement.councilBudget`, сетка `3×3` и кнопка бюджета в `TownHallScreen`, `TestKit.clickButtonKey`, `WaveS4Test`), прогоны `HH_FAST_S4` Run 2 / `S3` / `S2` / `S1` / `N4` / `F1` (`fails=0 PASS`, в `HH_FAST_N6` предсуществующие `fails=12` на гонке подгрузки отряда у `partyDiag`, не связанной с S4), доки `docs/design/S4.md`, `docs/waves/S4.md` и 3 скриншота (`hh_s4_militia`, `hh_s4_expedition`, `hh_s4_council`).
- S4.2 (ревью Claude): код по спецификации; добавлен перевод статуса `idle`, русские указы торговли без «2 марок»; S4, S3, S2, S1, N4, N6, F1 PASS — см. `docs/design/S4.md`.
- T1 prep (Claude): серия T (T1 бирки и карта территории, T2 шедевры мастеров, T3 дороги и союзы, T4 порт и лодки). Спецификация T1 `docs/design/T1_spec.md`: бойцы не трогают враждебного моба с биркой, пока он не ударит жителя (тег `hearthholm_provoked`, враги мода и налётчики — исключение); карта территории в ратуше с закрытыми клетками 4×4 (кровати не в счёт, совет не строит, сундуки не склад, жители не заходят). Тексты `tools/t1_texts.py`, задание `docs/gemini/GUIDE_T1.md` / `PROMPT_T1.md`.
- T1 (Gemini): защита именных мобов для автоферм (`combat/NamedMobs`, провокация `hearthholm_provoked` при ударе по жителю, защита от прямых ударов, пепельной волны осколка, тарана конницы и шальных стрел, исключения для мобов мода/`raid`/`rift`) и карта закрытой территории `4×4` (`settlement/TerritoryMask`, `Settlement.Extra6.closed_zone` через `optionalFieldOf`, исключение кроватей/люлек, участков `PlotFinder`, сундуков склада, мастерских/площадок и `WalkNodeEvaluatorMixin` с исключениями погони/выхода/колышка игрока, C2S пакеты с проверками в `Payloads`/`HhNetwork`, экран `TerritoryMapScreen` во вкладке «Обзор» ратуши), `WaveT1Test` (`HH_FAST_T1` Run 3: `fails=0 PASS`, 3 скриншота `hh_t1_farm`, `hh_t1_map`, `hh_t1_beds`), регрессии `S4`/`S2`/`N8`/`G2`/`G3`/`WAVE4` (`fails=0 PASS`), `build -x test` + деплой, доки `docs/design/T1.md` и `docs/waves/T1.md`.
- T1.3 (ревью Claude): код совпадает со спецификацией; подсказка кроватей в «Обзоре» получила свой ключ `territory_beds_tip` вместо чатового «карта сохранена»; T1/S4/S2/N8/G2/G3/WAVE4 `fails=0 PASS`; jar развёрнут. Дальше — подготовка T2 (шедевры мастеров).
- T2 prep (Claude): спецификация шедевров мастеров `docs/design/T2_spec.md` — мастер 5-го уровня в мастерской иногда создаёт дополнительный именной шедевр (эпитет сезона, мастер, год, лор, `ITEM_NAME`/`EPIC`/отблеск, компонент `hearthholm:masterpiece`) с бонусом по категории (оружие, броня, инструмент, еда, украшение); сокровищница ратуши (кнопка «Шедевры» во вкладке «Хроника»): выставить (до 3, слава и настроение каждый день), подарить подходящему жителю, забрать, продать при караване или на ярмарке; жители сами шедевр не трогают; записи в летописи. Тексты `tools/t2_texts.py`, задание `docs/gemini/GUIDE_T2.md` / `PROMPT_T2.md`.
- T2 (Gemini): шедевры мастеров 5-го уровня в 7 производственных мастерских (`crafting/MasterpieceData`, `crafting/Masterpieces`, `registry/ModComponents`, `CraftAtStation.finishBatch`, бонусы по 5 категориям с `Attributes.BLOCK_BREAK_SPEED` + `breakTicks` для инструментов в MC 26.3), сокровищница ратуши и выставка до 3 штук (`settlement/MasterpieceRecord`, `Settlement.Extra6`, `town/Treasury`, `SettlementEvents.onNewDay`, записи летописи и вестей `KIND_MASTERPIECE*`), защита шедевров от жителей/склада/крафта/торговли S4/каравана/смены экипировки (`Storage`, `CraftPlanner`, `ToolKit`, `CombatGear`, `CouncilDefense`, `SettlerEntity`, `BaseJob`, `EatActivity`, `PartyActivity`, `Caravan`), экран `MasterpiecesScreen` и кнопка «Шедевры» во вкладке «Хроника» с C2S/S2C (`Payloads`, `HhNetwork`, `TownHallScreen`), тест `WaveT2Test` (`HH_FAST_T2`: Run 2 `fails=0 PASS`, 3 скриншота `hh_t2_chronicle`, `hh_t2_treasury`, `hh_t2_tooltip`), доки `docs/design/T2.md`, `docs/waves/T2.md`.
- T2.3 (ревью Claude): шедевры совпадают со спецификацией; подаренное пальто/шапка-шедевр больше не вытесняет нагрудник жителя (носится как одежда C1, проверка в `WaveT2Test`); T2/WAVE8/S4/N4 `fails=0 PASS`; C1 `fails=1` — старая проверка портного, падает и до T2 (совет S1 нанимает новосёла посреди теста), чинить отдельно. Дальше — подготовка T3 (дороги и союзы).
- T3 prep (Claude): спецификация дорог и союзов `docs/design/T3_spec.md`:
  - дорога между своими городами (камень и марки со склада, тропа каменщика внутри территории по правилам `PaveTrails`);
  - обозы излишков: еда, нормы совета и материалы стройки, ничего не теряется;
  - переезд жителя туда, где есть кровать и работа (сущность сохраняется целиком), свадьбы между городами;
  - гости союзных деревень на празднике города, приглашение на праздник деревни, свадьба с деревней;
  - экран `RoadsScreen` из панели «Соседи».

  Тексты `tools/t3_texts.py`, задание `docs/gemini/GUIDE_T3.md` / `PROMPT_T3.md`.
- T3.1 (Gemini) + T3.2 (Claude, доводка соло): дороги, обозы, переезды, праздники деревень, `RoadsScreen`; тест `WaveT3Test` (`HH_FAST_T3`).
  - Правки T3.2:
    - на снимках больше нет чата и заголовка главы;
    - каменщик кладёт тропу несколькими заходами (34 блока);
    - гости сняты на открытой траве: у тестового города площадь падает в ратушу;
    - в списке городов «бл.» вместо «m» (ключ `gui.hearthholm.road_list_line`).
  - Конфликт P1 и C1: портной и ткач больше не показывают `tailor_idle`/`weaver_idle` во время отдыха (P1 считает это простоем, было 480 тиков). Тест C1 принимает «Переводит дух», когда норма выполнена, и ждёт до 1500 тиков.
  - Прогоны: T3, G3, F1, N8, N75, S4, P1, C1 — `fails=0 PASS`. Jar установлен (sha совпадает).
  - Ограничение: обоз уходит только из загруженного города; свадьба между городами требует, чтобы оба были загружены.
  - Дальше: T4 (порт и лодки) — Claude соло.
- T4 (Claude соло): порт и лодки по решениям владельца — рыболовные лодки, торговый корабль, морские экспедиции;
  лодки условные, порт по чертежу. Спецификация `docs/design/T4_spec.md`, архитектура `docs/design/T4.md`,
  для игроков `docs/waves/T4.md`, тексты `tools/t4_texts.py`.
  - Пристань: чертёж `harbor` (деревушка; совет не строит) с причальной тумбой `harbor_post` — сердцем по схеме G4.
    Работает при 80+ блоках пристани и открытой воде (60 клеток, 10 глубоких).
  - Лодки: 2, в городе 3. Утром рыбак уходит в море из `FisherJob` в `SeaTrip`; в море он скрыт и неуязвим,
    улов — 5 бросков с удачей +2. Прерванное плавание заканчивается без улова.
  - Корабль: раз в 9 дней (`Caravan`, продавец `-2`, свой запас `s:<i>`). Морские места на доске: отмели, галеон, остров.
  - Книга рецептов теперь пересобирается без перезаписи ассетов: `tools/gen_recipe_book.py`.
  - Прогоны: T4, N9, N6, N75, WAVE5, G4, S4, F1, T3 — `fails=0 PASS`. Jar установлен (sha совпадает).
- V1 prep (Claude): серия V (мультиплеер). Волна V1 «Соседи» — только мирное, одна волна для Gemini: спецификация `docs/design/V1_spec.md`.
  - Отношения между городами разных игроков (знакомые → друзья → союз, по согласию обоих, понижение в одиночку), мировые данные `DiplomacyState`, экран «Посольство» с входящими.
  - Дорога пополам, платный договор на излишки, посылки (роль сундука `parcel`), Торговая контора с лотами.
  - Свадьбы с двойным согласием, переселенцы к союзнику, ученик у мастера соседа.
  - Подмога при набеге (временные помощники, настоящие стражи вне карты), гости на праздниках, недельный конкурс, Камень союза, права гостей (`Settlement.Extra7`).
  - Тексты `tools/v1_texts.py` (167 ключей), задание `docs/gemini/GUIDE_V1.md` / `PROMPT_V1.md`. Тест `WaveV1Test` (`HH_FAST_V1`) подключает Gemini в `HearthholmClientTest`.
- Волна V1 («Соседи» — мирный мультиплеер): реализованы `DiplomacyState`, `Diplomacy`, `Treaty`, `TradingPosts` + `TradingPostBlock`/`TradingPostScreen`, `Aid`, `NeighbourFeasts`, `Contest`, `UnionStone` + `UnionStoneBlock`/`union_monument`, `GuestRights`, `Settlement.Extra7`, `ConvoyRecord.marks`, `ChestRole.parcel`, `EmbassyScreen` (4 вкладки), пакеты `Payloads`/`Views` и `+8` ключей `# --- Gemini ---` в `tools/v1_texts.py`. Плейтесты `HH_FAST_V1` и 9 регрессий (`T3`, `T4`, `G3`, `G4`, `F1`, `N8`, `N75`, `S3`, `S4`) прошли с `fails=0 PASS`; документация в `docs/design/V1.md` и `docs/waves/V1.md`.
- V1.5 review (Claude): волна V1 Gemini принята, исправлено:
  - вторая Торговая контора в городе больше не перехватывает лоты и не теряет оплаченные покупки (`TradingPosts.isRegisteredPost`, возврат марок в `syncSnapshot`);
  - контора не считается складским сундуком (`RoomScanner`);
  - гость больше не открывает двери и прилавки вприсядку с пустыми руками (`GuestRights.onUseBlock`);
  - тексты: покупателю по договору `treaty_bought`, отправителю посылки `parcel_delivered`; табличка помощника «Имя (Город)»;
  - отметки праздников и набегов в `DiplomacyState` ограничены 256 последними.
  - В `WaveV1Test` две новые проверки. Прогоны: V1 (дважды), T3, G3 — `fails=0 PASS`. Jar установлен (sha совпадает).
  - Известное, не трогал: возврат резерва за дорогу приходит булыжником (любой камень → булыжник); договор работает, только когда загружены оба города.
- **U1 prep (Claude):** спецификация волны «Уют» — `docs/design/U1_spec.md`. Пять частей:
  - пчёлы: опылённая грядка даёт урожай +1 и ровно 1 семя на пересадку;
  - вечерние огни (`lit` у `lamp_post` и `hanging_lantern`);
  - питомцы (ванильные `Cat`/`Wolf`);
  - новоселье;
  - чертёж `pen_farm`: 8 загонов, скотовод работает через забор.

  Сделано заранее:
  - тексты `tools/u1_texts.py` (53 ключа) и реплики в `bubbles.py` (раздел `Wave U1`), подключены в `gen_lang.py`;
  - текстуры `lamp_post_glass_off.png` и `hanging_lantern_off.png`;
  - задание для Gemini — `docs/gemini/GUIDE_U1.md` и `PROMPT_U1.md`.
- **U1 «Уют» (Claude, код; Gemini исчерпал лимиты):** `GUIDE_U1`/`PROMPT_U1` больше не нужны, оставлены для истории.
  - Пчёлы снова сильнее (пульс 200 тиков, 6 ульев × 3 грядки). Опылённый сбор фермера — урожай +1 и ровно 1 семя
    (`ApiaryEcology.pollinatedHarvest`).
  - Чертёж `pen_farm` — «Хлев» (`tools/gen_barn.py`): 8 стойл под крышей, сено в стенах, зона метки по хлеву (`PenFarm`).
  - Новоселье у порога с подарками (`Housewarming`).
  - Вечерние огни: `lit` у `lamp_post`/`hanging_lantern`, свечи и фонари домов, фонарщик, запасной вариант зажигает
    и гасит всё по фазам (`EveningLights`).
  - Питомцы: ванильные кошки и собаки, хозяин — житель, `PetGoal` вместо `FollowOwnerGoal`, корм со склада, охрана
    дома, помощь в набеге с отступлением при 35 % здоровья (возврат при 70 %), лечение семьёй, жители не ранят
    питомцев (`Pets`).
  - Поручения жителей — `Errands` + `CosyActivity`.
  - `WaveStabTest` обновлён под новые числа пчёл.
  - Прогоны: U1 — 3 (два последних `fails=0 PASS`); S1, N8, F1, P1, T1, V1, G3, S4 — `PASS`; STAB — после правки
    проверки чисел.
- **R1 «Ремёсла» (Claude, код):** заказ пользователя — больше постоянной работы производственным профессиям.
  - Кузнец плавит руду со склада в печах и доменках у наковальни, без печей — медленно у наковальни
    (`Kilns`, `KilnWork`, `BurnAtSpot`).
  - Лесоруб: опция колышка `log_limit` (стаки), излишек брёвен — в древесный уголь; топливо: саженцы, палки, брёвна.
  - Плотник-шорник (`Tannery`): кожа из шкурок, кожаные доспехи бойцам без брони, сёдла кавалерии.
  - Лучник мастерит стрелы, пока в городе меньше 64.
  - Прогоны: R1 `PASS`; P1, S1, T2 — `PASS`. N2 падает и до R1 (проверено отключением плавки) — старая проблема.
- **R2 «Вылазки» (Claude, код):**
  - Кнопка «Со мной!» / «Отпустить» в окне шахтёра и бойцов (`Payloads.COMPANION`, `Party.companion`,
    `Views.Settler.companion`). Бойцы — в отряд горна (до `Party.MAX`).
  - Шахтёр-напарник (`MinerCompanion` в `PartyActivity`): факелы в темноте, подбор добычи, копание видимой руды,
    сам уходит домой при полном рюкзаке или здоровье ниже 35 %.
  - Скотовод охотится во второй половине смены (`HerderJob.hunt/prey`): вне загонов, не детёныши/именные/питомцы,
    без лимита за день и без правила «оставить последних» (по просьбе пользователя: дичь и так появляется заново).
    Без колышка (нет свободного) — охотник на весь рабочий день (`HerderJob.hunter`).
- **R3 «Правки по игре» (Claude, код):**
  - Голод обратно ×1 (`HUNGER_RATE_PERCENT` 250 → 100). `CONFIG_VERSION` 3: старый `config/hearthholm.json` уходит в `.v2.bak`,
    иначе новые значения по умолчанию не применились бы (файл переписывается всеми полями при каждом запуске).
  - Ростки: при включённом угле (`log_limit` > 0 на любом колышке леса) лимит склада на ростки снят (`SeedPolicy.charcoal`).
  - Колышек: у числовых настроек всегда видно значение, обрезается только название; «Брёвен, стаков».
  - Фермер подбирает все семена; лишнее сверх запаса и склада (`SEED_STORAGE_CAP` 192 = 3 стака) компостирует «в руках»
    (`compostByHand`, шансы как у компостера) — ничего не выбрасывается; при запасе муки ≥ 16 удобряет в 8 раз чаще.
  - Скотовод: сырое мясо и рыба больше не «корм» (кроме загона с волками/кошками/лисами) — раньше мясо копилось в карманах
    навсегда, на склад не попадало. Разносчик тоже не держит мясо у колышка. Охотник без дичи сначала разгружается.
- **R4 «Шахтёр и рабочий день» (Claude, код):**
  - Рабочий день 75 % → 93 % светлого времени (`WORKDAY_DAYLIGHT_PERCENT`).
  - Конфиг: в `hearthholm.json` теперь пишется `_defaults`; значение, равное записанному умолчанию, считается не тронутым
    владельцем и уступает новому умолчанию кода — больше не нужно поднимать `CONFIG_VERSION` ради новых чисел (последний подъём — 4).
  - Шахтёр: при разносчике в городе разгружается в сундук у колышка шахты (`BaseJob.nearDropOff`, статус `depositing_site`),
    разносчик уносит на склад. Пустая порода (земля, гравий, гранит, диорит, андезит, туф, кальцит...) остаётся в шахте сверх
    одного стака наполнителя; опция колышка `waste` (выкл. по умолчанию) — нести всё.
  - `WaveR4Test` (`HH_FAST_R4`): замер дня шахтёра (гистограмма статусов), разгрузка у колышка.
- **R5 «Чуйка шахтёра» (Claude, код):**
  - `MinerJob.startSense/route/followSense`: с `ORE_SENSE_LEVEL` (3) шахтёр каждые `ORE_SENSE_INTERVAL` тиков чует уголь/железо/медь/редстоун/лазурит в радиусе `ORE_SENSE_RADIUS` (15), с `ORE_SENSE_RARE_LEVEL` (5) ещё алмазы/изумруды/золото (редкие в приоритете). Только руда, которую добудет инструмент из карманов.
  - Туннель 1x2 лестницей (шаг по длинной оси ±1 по Y, пол из филлера, факел каждые 7 шагов); отказ, если туннель открывает небо, задевает жидкость/лаву рядом, block entity, неломаемое или `MineGuard`. Руду доводит обычная логика жилы (`findVein`). Не в лестничных шахтах. Переключатель колышка `ore_sense` (вкл.).
  - Статистика `ore_sensed`; тексты `tools/r5_texts.py`; `WaveR5Test` (`HH_FAST_R5`).
- **Шлифовка после R5 (Claude):** русские тексты без «(а)/(ла)» (настоящее время или безличные формы, ~47 строк в `gen_lang.py`); перевод тега `tag.item.hearthholm.shard_repair` (`tools/polish_texts.py`); `LumberjackJob.findTree` кэширует базовые брёвна радиуса на 100 тиков (как зона); `WaveN2BugsTest` держит `GOODS_MIN_IRON` на время проверки плавки (с P1 кузнец пускал излишек слитков в товар — тест падал ложно).
- **R6 «Каменный голем» и «Железные капканы» (Claude, код + арт):**
  - Голем (`entity/golem/StoneGolemEntity`, `StoneGolems`): «Сердце голема» (рецепт: каменные кирпичи по тегу + железо + блок редстоуна) ПКМ по шахтёру → голем, один на шахтёра. Ходит за шахтёром, защищает его (враги в 10 блоках), шахтёр сгружает добычу в его корзину (18 ячеек, `MinerJob.golemHandover`), при ≤6 свободных голем сам несёт груз на склад и возвращается. Смертельный урон → рассыпается грудой (неуязвим), кузнец (`SmithJob.golemDuty`) или игрок чинит железом/камнем; встаёт при ≥50 % прочности. Shift+ПКМ — корзина, ПКМ — сводка. Проходит только деревянные двери и ворота частокола (общий `OpenFenceGateGoal`).
  - Клиент: `StoneGolemModel/Renderer/RenderState` (64×64, глаза и ядро светятся, корзина заполняется рудой), арт `tools/gen_r6_tex.py`.
  - Капкан (`block/IronTrapBlock` + BE, `combat/Traps`, эффект `ensnared`): ловит только `Enemy`, 6 урона + 1/2 с, пойманный стоит на месте и не может бить (эффект снимает цель каждый тик). Стражник (`GuardJob.trapTask`) копит карту «тепла» по врагам в городе, ставит до 6 капканов на самые людные места, перезаряжает сработавшие, переносит пустующие 2+ дня. Кузнец держит запас капканов (`Traps.standingOrder`).
  - Тексты `tools/r6_texts.py`; `WaveR6Test` (`HH_FAST_R6`): сердце, защита, рейс на склад, рассыпание+починка, капкан держит хаска, стражник перезаряжает и ставит.
- **R7 «Умения за марки» (код GPT 6.2 Astra, доводка части 1, тест и ревью Claude; тексты и арт Claude):** см. `docs/design/R7.md`.
  - На 3-м и 5-м уровне ремесла житель изучает умение за марки со склада (25 / 100) в карточке жителя (вкладка «Умения»); у бойцов и рангов — одно умение 3-го уровня. Пакет `skills/` (`Perks`, `PerkShop`, `PerkHooks`, `ArtisanSkills`, `CitySkills`, `FieldSkills`, `Hunting`, `HaulerBag`, сеть `FishingNet*`, пёс `ShepherdDogEntity`).
  - Повышенные ранги (рыцарь, арбалетчик, кавалерист) качаются с 1-го уровня; сила и навыки — по `effectiveLevel` = max(ранг, исходное ремесло). Умения стражника/лучника/воина остаются в ранге.
  - Пёс-пастух приходит с «Охотником» (3-й уровень скотовода): охотится с ним, приносит добычу в руки, пасти и ванильные калитки не трогает, не умирает (отлёживается дома).
  - `WaveR7Test` (`HH_FAST_R7`).
- **Спящая деревня (Claude, просьба владельца для игры с другом):** `settlement/Dormancy`. Город, у которого ни основатель, ни совладельцы не в сети, стоит на паузе: жители, големы, псы и питомцы неподвижны (`isImmobile`) и неуязвимы (`ALLOW_DAMAGE`), не работают и не едят; идущий набег отменяется (`Threats.cancelRaid`), налётчики исчезают; нет сюжетных глав, квеста волков, караванов и переселения; посевы на его земле не растут. Дни сна не считаются: при пробуждении дни рождения и стадий (`FamilyData.shifted`), сроки ратуши, экспедиций, набегов и разлома сдвигаются; сообщение `town_woke`. Сезон общий для мира. Засыпает только город настоящего игрока этого мира (есть файл `playerdata/<uuid>.dat`), тестовые города со случайными хозяевами не спят. Флаг `Balance.DORMANT_TOWNS`. Тест `WaveSleepTest` (`HH_FAST_SLEEP`).
- **Плейтест (Claude):** голем без своего шахтёра (не загружен или привязка устарела) идёт к его последнему месту (`ResidentRecord.lastPos`), устаревшая привязка переходит к свободному шахтёру (`rebind`); голем не бьёт мобов с биркой (`canAttack`, `NamedMobs.allowDamage`). Жители без дела сначала возвращаются к рабочему месту (`BaseJob.idleAt`, `IDLE_RETURN_DISTANCE` 10): скотовод, фермер, лесоруб, мастера, портной, ткач. Скотовод (и на охоте) и пасечник больше не разгружаются при паре предметов — только при полных карманах или в конце смены. Диагностика: `MoveTo` пишет в лог `[HH path]` житель, ремесло, статус, откуда→куда, когда не дошёл (раз в минуту на жителя).
- **Генерация фортов и деревень (Claude):** с G2/G3 ни один форт и ни одна соседняя деревня не строились сами: в `FortManager.tick` / `VillageManager.tick` проверка `now - lastBuildTick >= interval` при `lastBuildTick = Long.MIN_VALUE` переполнялась в минус, все места навсегда оставались «pending» (в мире владельца — 31 форт). Исправлено; тест `FortGenProbe` (`HH_FAST_FORTGEN`): игрок встаёт на запланированное место — форт переносится с неподходящего места и строится на следующем, деревня строится.
- **Починка U1:** с R4 рабочий день длится до 11160, а новоселье начиналось в 10800 и «сгорало», пока гости работали. Теперь `HOUSEWARMING_TIME` 11200, занятые соседи не тратят вечер; время в тесте U1 перенесено после работы.
  - Стражник ставит факелы в тёмных местах под открытым небом (`GuardJob.lightTown`), делает их из угля и палок.
  - Тест `WaveR2Test` (`HH_FAST_R2`).
