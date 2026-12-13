# Server performance, limits and land protection (PERF1–PERF4, PROT1)

Owner's request (2026-12-13): "5. Server" from the multiplayer ideas (`docs/design/MP_ideas.md` §5). The goal is a
smooth server with many towns without losing the mod's quality, plus land protection outside raids. Decisions come from
the grill-me interview (three rounds); recommended options unless marked.

## Facts from the code (before the wave)
- A* path searches are called from about 70 places; there is no common limit.
- A work site (stake) belongs to one worker of its profession, but zones may overlap, and nobody reserves the target
  blocks inside a zone. Guards look for dark spots each on their own.
- A sleeping town (no manager online, `settlement/Dormancy`) is fully paused: nobody works or eats.
- Population: tier caps 2/5/10/16/24, +6 per district, `Balance.POP_HARD_CAP = 0` (off). No per-player town limit.
- Load test `HH_FAST_LOAD=1` (8 towns x 12 residents, dormancy off): mean tick 8.5 ms, p95 15.6 ms.
- Configs are JSON files in `config/` (`threat/ThreatConfig`, `config/hearthholm-threats.json`).

## Decisions
| # | Topic | Decision |
|---|---|---|
| 1 | Path limit | Priority queue. Combat, alarm, flight and player orders search at once, outside the limit. Work and walks go into one server-wide queue: about 30 searches per tick, a settler waits no longer than 10 ticks, and his old path stays meanwhile. AI by distance: far from players, decisions come every 5–20 ticks, while steps and combat run as usual. |
| 2 | Target reservations | One reservation board per town: block -> settler, with a time-out. It covers everyone who gathers or builds: lumberjack (tree), farmer (crop to harvest or plant), guard (dark spot for a torch), herder (animal), beekeeper (hive), fisher (spot by the water), hauler (load), builder (block of the site). Scans are cached per town and refreshed every 5 s. |
| 3 | Sleeping towns | They produce 10% of the real rate, from real statistics: what each profession actually brought in over the last 3 awake days. Without data, a table by profession, level and tool is used. Crafters use raw goods from the warehouse. Food is not used up, and goods stop when the warehouse is full. At most 7 days of sleep are counted. |
| 4 | Limits (server config) | 64 residents per town (tier caps still apply below it), 2 founded towns per player, no server-wide cap (owner's choice). |
| 5 | Commands (op level 2) | `/hearthholm perf` lists the busiest towns: ms per tick, residents, asleep or awake, path searches per second, queue and mean wait. `/hearthholm perf <town>` breaks that down by profession. `/hearthholm limits` shows the limits and the path budget and changes them without a restart (written to the config). |
| 6 | Client FPS | Past 32 blocks, carried loads, armour and clothing layers, speech bubbles and profession signs are not drawn; past 48 blocks the animation is simpler. The client config has a "light mode" switch (half the distances, fewer butterflies and leaves) and the distance values. |
| 7 | Success | Owner: "any noticeable improvement". Measured with the load test before and after. Quality must not drop: profession waves pass, and daily output does not fall. |
| 8 | Land protection | Done now, in this wave set (PROT1). |
| 9 | Strangers outside a raid | They may walk, open doors and gates, talk to residents and trade at the market and the tavern. They may not break, place, open chests, barrels or furnaces, use work blocks or the war table, hit the town's animals, empty buckets or light fires. |
| 10 | Rights | Founder and co-owners may do everything. Players of allied towns may also use crafting tables, anvils and beds. A guest (`/hearthholm guest add <player>` or a button at the town hall) may build and break, but may not open the warehouse or the war table. |
| 11 | Explosions and fire | As in vanilla (owner's choice): nothing extra. |
| 12 | NPC villages | Protected outside raids the same way (trade and doors allowed). |

## Waves
- **PERF1**: server config `config/hearthholm-server.json` (limits, path budget, AI distances) plus limits, the
  `/hearthholm perf` and `limits` commands, the path queue with priorities and AI by distance. Load test before and after.
- **PERF2**: the town reservation board and the per-town scan cache for all gathering and building jobs.
- **PERF3**: production in sleeping towns from statistics (10%, up to 7 days).
- **PERF4**: client FPS: details by distance, light mode, client config `config/hearthholm-client.json`.
- **PROT1**: land protection for player towns and NPC villages; guests; allies.

## Risks
- The queue can make a settler hesitate: the old path is kept, and the wait is capped at 10 ticks; combat bypasses it.
- AI by distance can slow work far from players. Movement and work steps keep running; only new decisions are
  rarer, and output is checked by the load test and the profession waves.
- Reservations can stick if a holder dies or changes job: they time out and are freed on death, job change and
  stuck paths.
- Statistics for sleep could be inflated by unusual days. The 3-day mean is capped by the table value × 2.

## Реализовано в PERF1–PERF4
Код в пакете `perf/` (сервер) и `client/ClientPerf` (клиент). Тест `HH_FAST_PERF=1` (29 проверок), нагрузка `HH_FAST_LOAD=1`.

- **Конфиг сервера** `config/hearthholm-server.json` (`perf/ServerConfig`): `maxResidentsPerTown` 64 (min с лимитом
  тира в `Settlement.popCap`), `maxTownsPerPlayer` 2 (проверка в `SettlementService.onDeskPlaced`), `pathSearchesPerTick`
  30, `pathMsPerTick` 10, `pathMaxWaitTicks` 10, `aiFarDistance` 96. Меняется командой `/hearthholm limits <ключ> <число>`.
- **Очередь поиска путей** (`perf/PathBudget`): два лимита на тик — число поисков и миллисекунды. `MoveTo` откладывает
  планирование (`pending`), пока лимит исчерпан, житель идёт по старому пути, ждёт не дольше `pathMaxWaitTicks`.
  Срочные ходьбы (скорость ≥ 0.85, бой, недавний удар, тревога) не ждут. Ванильный пересчёт (`recomputePath`) тоже
  ждёт через свой флаг отложенного пересчёта.
- **Пересчёт только по делу** (`SettlerPathNavigation.shouldRecomputePath`): ваниль пересчитывает путь при любом
  изменении блока в большой сфере — это была половина всех поисков в нагрузочном тесте. Теперь только если блок рядом
  с оставшимися узлами пути (пол, ноги, голова, соседний столбец); двери и калитки не считаются.
- **Память неудач**: поиск, не дошедший до цели, запоминается на 1 с; тот же запрос с того же блока отвечается копией.
- **ИИ по дальности** (`SettlerBrain.far`): без игрока в 96 блоках, без тревоги и врага — выбор занятия раз в 2 с
  вместо 1 с. Ходьба, работа и бой не замедляются.
- **Статистика** (`perf/PathStats`, окно 10 с): мс/тик жителей, поиски, неудачи, ответы из памяти, ожидания — по
  городу и профессии. `/hearthholm perf [город]`.
- **PERF2, доска брони** (`perf/Reservations`, в памяти): лесоруб — дерево, фермер — грядка, стража — пятно для
  факела (несколько за обход, соседние в 8 блоках заняты), пастух — дичь, пчеловод — улей, рыбак — место, носильщик —
  сундук для разгрузки и стройка для подвоза. Бронь живёт по времени, снимается при смерти, выгрузке из мира, смене
  профессии; держатель должен быть живым жителем того же города. Строители уже владеют проектом целиком (claim
  проекта), поэтому отдельная бронь блоков не нужна. Сканы деревьев/грядок уже кэшируются в работе (100 тиков).
- **PERF3, спящий город работает** (`perf/SleepingWork`): выгрузка в сундук (`BaseJob.unloadInto`) считается выработкой
  дня по предмету (сборщики `g`, ремесленники `c`; носильщики, военные и строители не считаются), 3 слота дней в
  `stats`. При пробуждении: 10% среднего дня × min(дней сна, 7); сырьё появляется, изделия делаются по рецепту из
  ингредиентов склада; склад полон — стоп; нет замеров — таблица по профессии × уровню × инструменту; замер не больше
  таблицы × 2. Сообщение `message.hearthholm.town_woke_goods`.
- **PERF4, клиент** (`config/hearthholm-client.json`): дальше 32 блоков у жителя не рисуются груз, броня/одежда,
  значки «!» и наставника; облачка дальше 24; дальше 48 — без рабочих поз и жестов; «лёгкий режим» делит дистанции
  пополам и спавнит вдвое меньше бабочек и листьев.

### Замеры (нагрузочный тест, 12 жителей на город, сервер теста)
| Фаза | До: среднее / p95 | После: среднее / p95 | Поисков путей/с | Товары на складах |
|---|---|---|---|---|
| 4 города | 4.43 / 10.29 мс | 4.21 / 8.38 мс | 20 → 7 | 4523 → 4642 |
| 8 городов | 8.28 / 15.84 мс | 6.58 / 11.34 мс (−21% / −28%) | 28 → 16 | 8825 → 8998 |

Оставшееся время сервера в тесте — в основном тик принудительно загруженных чанков теста (≈28%) и движение сущностей.

## Реализовано в PROT1 (защита земли)
Код `town/protect/` — `Protection` (роли и обработчики), `Guests` (сохранённые гости по городам), `GuestCommands`.
Тест `HH_FAST_PROT=1`.

- **Роли**: хозяин и совладельцы — всё; **гость** — строить и ломать, всё кроме сундуков склада, учётной книги склада
  и военного стола; **союзник** (пакт уровня `Diplomacy.UNION`, для деревни NPC — союз с деревней) — как чужак плюс
  верстак, наковальня, кровать; **чужак** — ходить, двери/калитки/люки, торговля и разговоры (жители, торговцы,
  рыночный прилавок, торговый пост, доски, сиденья, мемориал, стол ратуши), но не ломать, не ставить, не открывать
  сундуки и рабочие блоки, не бить и не трогать животных города, рамки и стойки для брони, не лить вёдра и не
  пользоваться предметами, меняющими блоки (огниво, огненный заряд, топор/лопата/мотыга, костная мука, яйца призыва).
- **Свободно**: во время штурма (правила WAR3), в деревне NPC во время её набега или в руинах, в творческом режиме и
  у зрителей, для фейковых игроков механизмов. Взрывы и огонь — как в ванили.
- **Гости**: `/hearthholm guest add|remove <игрок>`, `/hearthholm guest list` (без прав оператора, для хозяев города,
  в котором стоишь, или единственного своего); кнопка «Гость» у онлайн-игроков на вкладке «Совладельцы» ратуши.
- **Связь с правами гостей V1** (`town/diplomacy/GuestRights`, маска на вкладке дипломатии): маска остаётся
  настройкой хозяина и проверяется вместе с PROT1 — запрет любого слоя побеждает, а разрешения маски (стройка,
  сундуки, животные для друзей/прочих) PROT1 уважает. По умолчанию прочим теперь открыты двери (`DEFAULT_OTHERS =
  DOORS | TRADE`), хозяин может закрыть. Гости PROT1 проходят все проверки маски; склад им закрывает `Protection`.
- Корень `/hearthholm` больше не требует оператора: права стоят на подкомандах `forts`, `villages`, `perf`, `limits`.

## Большой нагрузочный тест (16 городов × 24 жителя)
`HH_LOAD_TOWNS=16 HH_LOAD_RES=24 HH_FAST_LOAD=1` — 4 ядра контейнера, сервер и клиент в одной JVM (кучa 3.4 ГБ).

| Фаза | Жителей | Средний тик | p95 | Худший | Пути/с | Куча |
|---|---|---|---|---|---|---|
| 8 городов | 192 | 9.10 мс | 15.70 мс | 30.8 мс | 28.9 | 413 МБ |
| 16 городов | 384 | 14.84 мс | 23.28 мс | 42.0 мс | 41.5 | 663 МБ |
| 16, сон разрешён | 384 | 14.10 мс | 21.58 мс | 447 мс (разовый, все засыпают разом) | 27.1 | 523 МБ |

Все 384 жителя живы. Запас до 50 мс: ~2×. Оценка для 20 игроков по 24 жителя (480): ~18–19 мс средний, ~29 мс p95.
