# F1 — Seasonal festivals (spec by the orchestrator)

Goal: each season gets one village festival day that the player sees and feels. Reuse the N4 fair
(`town/Fair.java`, `FairState`, `FairActivity`, street vendors), N7 seasons (`world/Seasons.java`, season-change
notifications), N8 families (`social/Families.java`, courting/weddings), the mood/thought system and N5 buildings
(chapel, tavern). No new Town Hall tab.

## Common frame
- New `town/Festivals.java` (server, stateless rules) + `FestivalState` saved in `Extra3` (optional field):
  `type`, `dayStarted`, `phase`, small counters. Old saves load with default.
- Festival day = day 4 of each season (Balance.FESTIVAL_DAY, int). Requirements: tier ≥ 1 and ≥ 5 residents; if not
  met, no festival and nothing breaks. Announced one day ahead with the existing season notification style (chat +
  title on the day, sound to each player individually).
- Day plan: morning prep → noon–dusk festival activity → evening feast at the tavern/long tables (if any) → normal night.
  Residents keep essential safety jobs (guards on alarm). An Ashborn alarm cancels the festival activity for that day
  (players get a chat line); no raid is ever scheduled on a festival day (consult Threats before raid start).
- A new activity `FestivalActivity` (pattern of `FairActivity`): residents gather at the plaza (Town Hall/bell area or
  market stall), stroll, sit, chat bubbles from `tools/bubbles.py` (new festival lines EN+RU).
- Decorations: while a festival runs, place temporary decorations only on air above solid ground near the plaza —
  e.g. lanterns on fences / colored wool banners / candles — tracked in state and **always removed** at the end, after
  reload too. Never overwrite blocks. Max ~24 blocks. (If this is too risky, use particles instead and document it.)
- Rewards: a festival-day thought (+mood) for everyone who attended; renown +10; a chronicle entry.

## The four festivals
1. **Spring — Sowing day (День сева)**: farmers plant first; couples with high affinity are more likely to start
   courting/marry that day (bump N8 chances ×2 for the day); flower-giving bubbles.
2. **Summer — Midsummer games (Летние игры)**: a mini-contest: residents race to the bell and back (simple path goals,
   no PvP); the winner gets a "champion" thought; the player can join by touching the bell within the race window
   (if the player wins → small reward: marks).
3. **Autumn — Harvest fair (Ярмарка урожая)**: if the caravan/fair system can run, force a fair visit that day
   (N4 `Fair`); a **best harvest contest**: the player may hand in crops at the Town Hall desk (C2S action, validated:
   canManage not required — any player within 8 blocks; items taken server-side); the more and the more varied, the
   bigger the reward (marks + renown); residents' farm output that week counts too.
4. **Winter — Hearth night (Ночь у очага)**: a big bonfire (campfire placed temporarily at the plaza, removed after),
   gift exchange — each resident gives another a small gift item from storage if available (moves items between
   residents' pockets or "gives" a thought if nothing available); +big mood; children (N8) get an extra thought;
   heating costs for that night are waived (`Heating`).

## UI
- Town Hall Overview: one line "Праздник: Ярмарка урожая через 2 дня" / "сегодня". No new tab.
- Optional: the season-change chat message mentions the coming festival.

## Balance (int)
FESTIVAL_DAY, FESTIVAL_MIN_RESIDENTS, FESTIVAL_RENOWN, mood values, contest rewards, decoration cap, wedding chance
multiplier.

## Test `HH_FAST_F1`
Fast-forward to each festival day (via the Seasons API used by HH_FAST_N7): festival starts, residents gather (≥ 60% at
the plaza within N seconds), decorations placed and fully removed at the end and after a save/reload roundtrip, alarm
cancels the activity, no raid planned that day, harvest contest hand-in validated and rewarded, hearth night waives
heating. Screenshots `hh_f1_*.png` of all four festivals. Strict budget: ≤ 3 HH_FAST_F1 runs, regressions once:
HH_FAST_N4, HH_FAST_N7, HH_FAST_N8.
