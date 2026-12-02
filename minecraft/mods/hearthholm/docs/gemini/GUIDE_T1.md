# Волна T1 — мобы с биркой и карта территории (задание для Gemini)

Делаешь **только T1**. После сдачи остановись: Claude делает ревью. Следом пойдут T2 (шедевры), T3 (дороги и союзы),
T4 (порт) — их сейчас не трогай.

Обязательно прочитай перед началом:
1. `D:\local mode\CLAUDE.md` — особенно правило 5 (поиск пути без колебаний).
2. §0 из `docs/gemini/GUIDE_N4_N7_N8_N9.md` и §0–§2 из `docs/gemini/GUIDE_F1_C1.md`.
3. `HANDOFF.md`, последние строки: S1–S4.2.
4. **`docs/design/T1_spec.md`** — что делать (главное).
5. Бой: `docs/design/L1.md` (боевые роли, `Distress`), `I2.md` (стража и лучники).
6. Карта: `docs/design/J2.md` (`ZoneMapService`, `ZoneMapWidget`, `WorkZone`), `S2.md` (`PlotFinder`), `N8.md` (кровати семей).

## Главное по замыслу владельца
- Игрок строит автоферму с мобом, названным биркой. **Стражи и воины его не трогают, пока он не ударит жителя.**
  Удар по игроку не в счёт.
- В ратуше — **карта территории**. Игрок закрашивает места, где кровати не считаются, совет не строит, сундуки не склад
  и куда жители не заходят. По умолчанию ничего не закрыто.

## Что уже готово
- Все тексты — `tools/t1_texts.py`, подключён в `gen_lang.py`. **Не переписывай.**
- Бой: `SettlerEntity.canDefend`, `hurtServer` → `combat/Distress.raise`, `entity/ai/goals/SettlerTargetGoal`,
  `PartyTargetGoal`, `AlarmActivity`, `combat/MinerDefence`, `combat/Cavalry`, `CavalryChargeGoal`,
  `world/village/VillageAlliance.isAllyDefending`.
- Карта: `zone/ZoneMapService` (снимок, троттлинг, правки), клиент `ZoneMapWidget` (кисть, прямоугольник, ластик, масштаб),
  `zone/WorkZone` (`Spec`, битовая маска, кодек).
- Кровати: `Settlement.housingBeds`, `housingCradles`, `assignBeds`, `freeBeds`. Склад: `Settlement.storagePositions`.
  Путь: `mixin/WalkNodeEvaluatorMixin`. Совет: `town/council/PlotFinder`.

## Ограничения
- Новый код — в маленьких классах `combat/NamedMobs`, `settlement/TerritoryMask`, клиентском `TerritoryMapScreen`.
- **Не раздувай** `SettlementService`, `SettlerEntity`, `TownHallScreen`: там — по одной-две строки вызова.
- Проверка `TerritoryMask.closed` вызывается при поиске пути на каждую клетку — она должна быть O(1), без аллокаций.
- Новых вкладок ратуши не добавлять: кнопка во вкладке «Обзор».
- Поля — `optionalFieldOf`, старые сохранения должны грузиться. C2S проверяй на сервере.
- Числа — `int` в `core/Balance.java`.

## Бюджет (строго)
- До ~2,5 часа.
- `HH_FAST_T1` — максимум 3 прогона.
- Регрессии по одному разу: `HH_FAST_S4`, `HH_FAST_S2` (участки совета), `HH_FAST_N8` (кровати семей),
  `HH_FAST_G2` (пепельный капитан форта с именем), `HH_FAST_G3` (союзники деревень), `HH_FAST_WAVE4` (конница).
  - Отдельных флагов для L1, I2, J2 нет: бой стражи и лучников проверяет твой `WaveT1Test`, карту зоны — экран T1.
- **Полный прогон всех тестов не запускать никогда.**
- Перед запуском клиента — проверка `javaw`. Если Minecraft владельца запущен — тесты не запускать.
- Не ослабляй проверки тестов. Не открывай игру, чтобы «посмотреть».
- Имена файлов: `WaveT1Test`, `docs/design/T1.md`, `docs/waves/T1.md`. Claude проверил: сейчас они свободны.
  Если окажутся заняты — не затирай, назови иначе и напиши в отчёте.

## Сдача
1. `gradlew build -x test`.
2. Локальные коммиты `Hearthholm T1.x: ...`. Никогда `git push`, никогда не коммить `GEMINI.md`.
3. Копия jar в `.minecraft\mods` с проверкой SHA256 (только если `javaw` не запущен).
4. Документы: `docs/design/T1.md`, `docs/waves/T1.md` (по-русски, для игрока), ссылки в `README.md` и `DESIGN.md`, строка в `HANDOFF.md`.
5. Отчёт:
   - что получает игрок;
   - изменённые существующие файлы с причиной;
   - `fails=N` **всех** прогонов;
   - 3 скриншота;
   - отличия от спецификации.
