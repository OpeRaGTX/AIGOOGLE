# Волна S2 — совет строит сам (задание для Gemini)

Делаешь **только S2**. После сдачи остановись: Claude делает ревью.

Обязательно прочитай перед началом:
1. `D:\local mode\CLAUDE.md`.
2. §0 из `docs/gemini/GUIDE_N4_N7_N8_N9.md` и §0–§2 из `docs/gemini/GUIDE_F1_C1.md`.
3. `HANDOFF.md`, последние строки: B2, S1, S1.3.
4. **`docs/design/S2_spec.md`** — что делать (главное).
5. `docs/design/S1.md` — как устроен совет (`town/council/Council`), его области, указы и вкладка, включая раздел S1.3.

## Главное по замыслу владельца
- Совет сам закладывает дома, склад, мастерские и таверну, когда они нужны.
- **Никогда — на постройках, полях и тропинках игрока.** Деревья не рубит.
- За сутки до начала план стоит призраком. Игрок может отменить его или начать сразу.
- Область «Стройка» выключается во вкладке «Совет».

## Что уже готово
- Все тексты — `tools/s2_texts.py`, подключён в `gen_lang.py`. **Не переписывай.**
- Очередь построек и призраки уже есть:
  - `blueprint/BuildProject`;
  - `Settlement.buildQueue`;
  - `settlement/ConstructionService` (`handleEnqueueBuild`, `handleBuildQueueAction`, `syncBuildQueue` — призраки у игроков);
  - `entity/ai/jobs/BuilderJob` (берёт только `active`).

## Где искать
- Чертежи: `blueprint/Blueprint` (`ops`, `worldBox`, `materials`, `accepts`), `BlueprintLibrary` (`get`, `isUnlocked`, `TIER`, `SCROLL_ONLY`).
- Здания: `Settlement.buildings`, `builtStructures` (P1), `sites`, `WorkSiteTypes` (`preview`).
- Склад: `settlement/Storage`.
- Призраки на клиенте: ищи получателя `BuildQueueSync` в `src/client`.
- Совет: `town/council/Council`, вкладка `TownHallScreen.council`, `Payloads.TownHallAction`.

## Ограничения
- Новый код — в маленьких классах `town/council/` (`CouncilBuild`, `PlotFinder`, `BlueprintFacts`).
- **Не раздувай** `SettlementService`, `ConstructionService`, `SettlerEntity`.
- Поля — `optionalFieldOf`, старые сохранения и очереди должны грузиться.
- Поиск участка ограничен `COUNCIL_PLOT_CHECKS` на заседание (продолжение по курсору), без полного перебора территории за тик.
  Читай блоки только в загруженных чанках.
- C2S проверяй на сервере. Числа — `int` в `core/Balance.java`.

## Бюджет (строго)
- До ~2 часов.
- `HH_FAST_S2` — максимум 3 прогона.
- Регрессии по одному разу: `HH_FAST_S1`, `HH_FAST_B2`, `HH_FAST_B1`, `HH_FAST_P1`, `HH_FAST_N4`.
- **Полный прогон всех тестов не запускать никогда.**
- Перед запуском клиента — проверка `javaw`. Если Minecraft владельца запущен — тесты не запускать.
- Не ослабляй проверки тестов. Не открывай игру, чтобы «посмотреть».
- Имена файлов: `WaveS2Test`, `docs/design/S2.md`, `docs/waves/S2.md`. Проверь, что такие файлы не принадлежат старой волне.
  Если принадлежат — не затирай, назови новые иначе и напиши в отчёте.

## Сдача
1. `gradlew build -x test`.
2. Локальные коммиты `Hearthholm S2.x: ...`. Никогда `git push`, никогда не коммить `GEMINI.md`.
3. Копия jar в `.minecraft\mods` с проверкой SHA256 (только если `javaw` не запущен).
4. Документы: `docs/design/S2.md`, `docs/waves/S2.md` (по-русски, для игрока), ссылки в `README.md` и `DESIGN.md`, строка в `HANDOFF.md`.
5. Отчёт:
   - что получает игрок;
   - изменённые существующие файлы с причиной;
   - `fails=N` **всех** прогонов;
   - 3 скриншота;
   - отличия от спецификации (например, если призрак не стал бледнее).
