# N6 — Story chain "Пепел над Хартхольмом" (spec by the orchestrator)

Goal: replace the feeling of "one quest" with a 4-chapter main story that follows settlement tiers and ends with a
war-horn party assault on the Ash Chieftain's lair. Existing side quests (`masters_pickaxe`, `wolf_madness`) stay as
they are.

Build on what exists — read these first: `quest/Quest.java`, `quest/StoryQuests.java`, `quest/WolfMadnessQuest.java`
(world-placed objective, waypoint, start/tick/complete pattern — reuse it), `item/WarHornItem.java`, `party/Party.java`,
`entity/ashborn/AshChieftainEntity.java`, `threat/Threats.java` (raids, rifts, `spawnChieftain` test hook,
`hitRiftCore` from N2), `expedition/*` (N9: `Destinations`, `ExpeditionResolver`, `ExpeditionRewards`), N1 `TierGoals`,
the Town Hall screen part that shows quests, the chronicle journal (N9 writes entries there).

## Architecture
- New package files in `quest/`: `StoryChain.java` (state machine + server tick, the only entry point),
  `StoryChapter.java` (enum CH1..CH4 + FINALE_DONE with title/desc lang keys and objectives), `AshLair.java` (structure
  build + encounter), `StoryState.java` (record + codec). Keep each class < ~400 lines.
- State saved per settlement in `Extra3` (optional field `story`, default "not started"): `chapter`, `stage`,
  `int[] counters`, `@Nullable BlockPos lairPos`, `long retryAfter`, `boolean chieftainAlive`, `List<UUID> spawned`.
  Old saves load with default. Never put new fields in BASE/Extra/Civic (field caps).
- Progress is event-driven: hook existing places with one-line calls `StoryChain.onAshbornKilled(s, entity, killer)`,
  `onRiftDestroyed(s, pos)`, `onRaidRepelled(s)`, `onExpeditionReturned(s, exp)`, `onTierChanged(s, tier)`. Plus
  `StoryChain.tick(server)` once per second from `SettlementEvents`. No world scans in the tick.
- UI: show the current chapter in the existing quests area of the Town Hall (no new tab): chapter title, 2–4 objective
  lines with progress `(2/5)` and ✔. The data goes through the existing view/payload for quests (extend the record at
  the end). Chapter start/finish: title + subtitle, chat line, sound (to that player only), chronicle entry.
- All strings through `tools/gen_lang.py` (EN + RU), RU is the main language — write good Russian text.
- Only the settlement owner/managers (`canManage`) advance the chain; any C2S action (e.g. "accept chapter") is
  validated (distance to desk ≤ 8, canManage).

## Chapters
**Глава I «Дым на горизонте»** — starts when tier ≥ 1 (hamlet).
A wounded scout (a temporary visitor `SettlerEntity` or a dialog at the Town Hall — choose the simpler, robust one)
tells about the Ashborn. Objectives: repel 1 Ashborn raid (`onRaidRepelled`) *or* kill 6 Ashborn near the settlement;
deliver 3 Ashborn loot items (the existing expensive Ashborn drop, see `Loot`/`CombatLoot`) into the Town Hall desk
(via an action button; take items from player inventory server-side). Reward: renown +30, Hearth Marks, chronicle entry.
To keep a hamlet from waiting forever: if no raid happens in 3 in-game days after the chapter starts, schedule a small
raid through `Threats` (existing API).

**Глава II «Корни разлома»** — tier ≥ 2 (village) and ch. I done.
Objectives: destroy 2 rifts by sword (N2 `hitRiftCore` → `onRiftDestroyed`); the herbalist must exist (profession
present) to "study the shard" — after rifts, a 1-day timer, then the herbalist delivers an item `ash_shard_compass`
(new item, simple texture via `tools/gen_assets.py` pattern). If no rift exists in range for 2 in-game days, spawn one
via the existing rift spawn path at a valid spot 40–80 blocks from the center. Reward: renown +50, unlock blueprint
`watchtower` scroll if locked, else marks.

**Глава III «Карта логова»** — ch. II done and an `expedition_table` exists.
Adds a special destination `ash_scar` to the N9 destination list *only while this chapter is active* (danger high,
2 days). When that expedition returns with ≥1 survivor, it brings the `lair_map` item (new item); its use shows the
direction/distance to the lair (chat + particle trail for 10 s, like the wolf-madness waypoint). The lair position is
chosen now: 280–420 blocks from the center in a random direction, on dry land (not ocean/river, not inside another
settlement's claim), ground height from heightmap — compute only when the chunk is being generated/loaded is NOT
required; use `level.getChunk` once at this moment (one time, acceptable). Reward: renown +50.

**Глава IV «Пепельный вождь» (финал)** — tier ≥ 3 (town) and ch. III done.
- `AshLair.build(level, pos)`: procedural ruined fortress (~17×17, blackstone/basalt/cobbled deepslate, broken walls,
  `chieftain_banner` on a throne, `rift_lantern`s, a few fires on netherrack inside a stone ring, a loot chest with a
  loot table `loot_table/story/ash_lair.json`). Build it when chapter IV starts **only when the chunk is loaded**; if
  not loaded, build on first load (a pending flag checked by the second tick when `level.isLoaded(lairPos)`).
  Never use Silk-Touch-only blocks. Never overwrite blocks of another settlement.
- Encounter trigger: the player who leads a war-horn party with **≥ 3 members** (`Party.members`) comes within 24
  blocks of the lair. Then spawn the `AshChieftainEntity` (existing boss, 3 phases) + 6 Ashborn raiders around the
  throne; boss bar is existing. If the player comes without a party: action-bar hint "Нужен отряд: протрубите в рог
  (3+ бойца)" (at most once per 30 s).
- Win: chieftain dies → chapter done: big renown (+150), trophy item `chieftain_trophy` (or the banner block drop),
  title "Защитник Хартхольма" stored on the settlement and shown in the Overview, raids pause for 5 in-game days
  (Balance), rare blueprint unlocked (N5 `manor` if present), final chronicle page.
- Lose / leave: if the player dies, the party is wiped or everyone leaves 64+ blocks, despawn the remaining spawned
  Ashborn after 60 s, set `retryAfter` = now + 1 in-game day; the next approach re-spawns the encounter. Spawned
  entity UUIDs are saved (`spawned`) so a restart mid-fight cleans up correctly.
- Party members do follow the leader already; make sure they actually fight (existing combat AI) and do not try to
  path home (check `Party`/leash distance).

## Balance (int only) in `core/Balance.java`
Renown rewards, counts (6 kills, 3 items, 2 rifts), lair distance min/max, party min size 3, retry delay, raid pause
days, fallback timers.

## Test `HH_FAST_N6` in HearthholmClientTest
Drive the whole chain with test hooks (fast-forward each objective via the same `on*` event calls, not by cheating the
state directly) and check: chapter gates by tier; ch.I counters and item delivery; ch.II rift counter + fallback rift
spawn; ch.III destination appears only during the chapter and returns `lair_map`; lair is built, the encounter does
not start without a party, starts with a 3-member party (spawn 3 guards and call `Party.call`), chieftain killed →
chain finished, raids paused, rewards granted; a save/reload in the middle of ch.IV keeps the state (use the existing
reload-world test pattern if present). Screenshots `hh_n6_*.png`: the Town Hall quest area for each chapter, the lair
from outside, the boss fight with the party, the victory title.
Regressions: HH_FAST_N1, HH_FAST_N9, the wolf-madness quest test (grep), the raid/chieftain wave test (grep
`spawnChieftain`).

## Docs
`docs/design/N6.md`, `docs/waves/N6.md`, HANDOFF.md line, screenshots in `docs/screenshots/`.
