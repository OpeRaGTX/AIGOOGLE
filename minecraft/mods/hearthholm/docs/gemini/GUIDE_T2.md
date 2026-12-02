# Волна T2 — шедевры мастеров (задание для Gemini)

Делаешь **только T2**. После сдачи остановись: Claude делает ревью. Следом пойдут T3 (дороги и союзы) и T4 (порт) —
их сейчас не трогай.

Обязательно прочитай перед началом:
1. `D:\local mode\CLAUDE.md`.
2. §0 из `docs/gemini/GUIDE_N4_N7_N8_N9.md` и §0–§2 из `docs/gemini/GUIDE_F1_C1.md`.
3. `HANDOFF.md`, последние строки: S1–T1.3.
4. **`docs/design/T2_spec.md`** — что делать (главное).
5. Ремесло: `docs/design/C1.md` (портной и ткань), `L0.md` (уровни и опыт), `S4.md` (торговля совета).
6. Ярмарка и летопись: `docs/design/N4.md`, `F1.md`; образец экрана и пакетов — `docs/design/T1.md`.

## Главное по замыслу владельца
- Мастер 5-го уровня иногда создаёт **именную вещь с бонусом**: имя, эпитет, мастер, сезон и год. Запись в летописи.
- Шедевр живёт в **сокровищнице ратуши**. Его можно выставить, подарить жителю, забрать или продать при караване или на ярмарке.
- Жители **никогда сами** не тратят, не продают и не меняют шедевр.

## Что уже готово
- Все тексты — `tools/t2_texts.py`, подключены в `gen_lang.py`. **Не переписывай.**
- Изделие: `entity/ai/tasks/CraftAtStation.finishBatch` (`s.store(out)`), крафтеры `entity/ai/jobs/CrafterJob`,
  `SmithJob`, `TailorJob`, `WeaverJob`, `InnkeeperJob`; мастерские `crafting/Workshop` (поле профессии).
- Уровни: `SettlerEntity.level(Identifier)`, максимум 5 (`Balance.LEVEL_XP`).
- Сезон и год: `world/Seasons.season(level)` / `year(level)`; ключи `season.hearthholm.*`.
- Летопись: `settlement/ChronicleEntry`, `Settlement.addChronicle`, `town/Memorials.recordEvent`, вести `town/gazette/GazetteService`.
- Марки: `ModItems.HEARTH_MARK`, `Storage.insert` (пример — `quest/StoryUi`). Караван — `town/Caravan`, ярмарка — `town/Fair`, `FairState`.
- Склад и экипировка: `settlement/Storage`, `entity/ai/jobs/CombatGear`, `ToolKit`; торговля совета — `town/council` (S4).
- Ежедневные эффекты построек — `town/GreatWorks`. Экран и C2S по образцу — `TerritoryMapScreen`, `TerritoryMask.handle*`.

## Ограничения
- Новый код — в маленьких классах: `crafting/Masterpieces`, `crafting/MasterpieceData`, `settlement/MasterpieceRecord`,
  `town/Treasury`, клиентский `MasterpiecesScreen`.
- **Не раздувай** `SettlementService`, `SettlerEntity`, `TownHallScreen`: там по одной-две строки вызова.
- Своих компонентов данных в моде ещё нет. Компонент `hearthholm:masterpiece` регистрируй в новом `registry/ModComponents`
  (`Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, …)`, `persistent` + `networkSynchronized`), вызов — из `Hearthholm.onInitialize`
  до регистрации предметов.
  Ванильные компоненты 26.3 (`ITEM_NAME`, `LORE`, `RARITY`, `ENCHANTMENT_GLINT_OVERRIDE`, `ATTRIBUTE_MODIFIERS`,
  `MAX_DAMAGE`, `CONSUMABLE`) и атрибут `MINING_EFFICIENCY` сверяй по `.claude/skills/mc-source-lookup/SKILL.md`.
- Модификаторы атрибутов шедевра **добавляются** к модификаторам по умолчанию, а не заменяют их: меч-шедевр бьёт сильнее обычного.
- Новых вкладок ратуши не добавлять: кнопка во вкладке «Хроника». Новых звуков и текстур не нужно.
- Поля — `optionalFieldOf`, старые сохранения должны грузиться. C2S проверяй на сервере.
- Числа — `int` в `core/Balance.java`.

## Бюджет (строго)
- До ~2,5 часа.
- `HH_FAST_T2` — максимум 3 прогона.
- Регрессии по одному разу:
  - `HH_FAST_T1`;
  - `HH_FAST_S4` (торговля совета);
  - `HH_FAST_N4` (ярмарка);
  - `HH_FAST_C1` (портной, ремесло);
  - `HH_FAST_WAVE8` (экипировка бойцов);
  - `HH_FAST_B1` (вести).
- **Полный прогон всех тестов не запускать никогда.**
- Перед запуском клиента — проверка `javaw`. Если Minecraft владельца запущен — тесты не запускать.
- Не ослабляй проверки тестов. Не открывай игру, чтобы «посмотреть».
- Имена файлов: `WaveT2Test`, `docs/design/T2.md`, `docs/waves/T2.md`. Claude проверил: сейчас они свободны.
  Если окажутся заняты — не затирай, назови иначе и напиши в отчёте.

## Сдача
1. `gradlew build -x test`.
2. Локальные коммиты `Hearthholm T2.x: ...`. Никогда `git push`, никогда не коммить `GEMINI.md`.
3. Копия jar в `.minecraft\mods` с проверкой SHA256 (только если `javaw` не запущен).
4. Документы:
   - `docs/design/T2.md`;
   - `docs/waves/T2.md` (по-русски, для игрока);
   - ссылки в `README.md` и `DESIGN.md`;
   - строка в `HANDOFF.md`.
5. Отчёт:
   - что получает игрок;
   - изменённые существующие файлы и зачем;
   - `fails=N` **всех** прогонов;
   - 3 скриншота;
   - отличия от спецификации.
