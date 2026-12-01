# Волна S1 — городской совет (задание для Gemini)

Делаешь **только S1**. После сдачи остановись: Claude делает ревью.

Обязательно прочитай перед началом:
1. `D:\local mode\CLAUDE.md`.
2. §0 из `docs/gemini/GUIDE_N4_N7_N8_N9.md` и §0–§2 из `docs/gemini/GUIDE_F1_C1.md`.
3. `HANDOFF.md`, последние строки: B1, B1.3, B2.
4. **`docs/design/S1_spec.md`** — что делать (главное).
5. `docs/design/B2.md` — кварталы (`town/Districts`) и кодек `Extra6`, который ты расширяешь.

## Главное по замыслу владельца
- Жители решают **сами**, игрок может **выключить** любую область во вкладке «Совет» ратуши.
- По умолчанию всё включено.
- Каждое решение — указ в списке. Важные решения (новосёл, квартал) объявляются в чате.

## Что уже готово
- Все тексты: `tools/s1_texts.py`, уже подключён в `tools/gen_lang.py`. Языковые файлы перегенерированы.
  **Не переписывай.** Новые строки, если понадобятся, — через `gen_lang.py`.
- **Черновик Claude** в локальной ветке `s1-draft-claude`: ядро `town/council/Council.java`, `Decree.java`, правки
  `CraftPlanner`, `SettlementService.spawnHire`, `Districts.foundBy`, `Extra6`, `Views`, вкладка.
  - Черновик **не собирался и не тестировался**.
  - Смотри его так: `git diff claude/lucid-hypatia-ri79og s1-draft-claude -- minecraft/mods/hearthholm`.
  - Можно взять за основу, но каждую строку проверь по спецификации и по коду 26.3.
  - **Не переключайся** на эту ветку и не сливай её — работай в текущей.

## Где искать
- Заказы и мастерские: `crafting/CraftPlanner` (`ordersFor`, `choose`, `workshop`, `hasCrafter`), `crafting/Workshop`, `settlement/OrdersService`.
- Найм: `SettlementService.hire`, `arrivalSpot`, `Settlement.candidates`, `hireCost`, `freeBeds`.
- Профессии: `core/Professions`, `core/Profession` (`isTool`, `siteType`, `aptitude`, `isCombat`, `promotionOnly`).
- Площадки: `worksite/WorkSiteTypes` (`get(type).profession()`), `Settlement.sites`.
- Кварталы: `town/Districts` (`ready`, `found`).
- Ратуша: `client/screen/TownHallScreen`, `settlement/TownHallViews`, `network/Views.Settlement`, `network/Payloads.TownHallAction`.
- Цикл поселений: `settlement/SettlementEvents` (тик раз в секунду, `reset()` при старте).

## Ограничения
- Новый код — в маленьких классах пакета `town/council/`.
- **Не раздувай** `SettlerEntity`, `SettlementService`, `Threats`, `CrafterJob`. В `SettlementService` — только вынос
  `spawnHire` и одна строка `case`.
- Поля `Settlement` — в кодеке `Extra6`, старые сохранения должны грузиться.
- C2S проверяй на сервере.
- Совет никогда не трогает постройки и заказы игрока, не назначает боевых и не тратит еду из инвентаря игрока.
- Балансные числа — `int` в `core/Balance.java`.

## Бюджет (строго)
- До ~2 часов.
- `HH_FAST_S1` — максимум 3 прогона.
- Регрессии по одному разу: `HH_FAST_B2`, `HH_FAST_B1`, `HH_FAST_P1`, `HH_FAST_N4`, `HH_FAST_N8`.
- **Полный прогон всех тестов не запускать никогда.**
- Перед запуском клиента — проверка `javaw`. Если Minecraft владельца запущен — тесты не запускать.
- Не ослабляй проверки тестов. Не открывай игру, чтобы «посмотреть».

## Сдача
1. `gradlew build -x test`.
2. Локальные коммиты `Hearthholm S1.x: ...`. Никогда `git push`, никогда не коммить `GEMINI.md`.
3. Копия jar в `.minecraft\mods` с проверкой SHA256 (только если `javaw` не запущен).
4. Документы: `docs/design/S1.md`, `docs/waves/S1.md` (по-русски, для игрока), ссылка в `README.md`, строка в `HANDOFF.md`.
5. Отчёт:
   - что получает игрок;
   - изменённые существующие файлы с причиной;
   - что взято из черновика и что изменено;
   - `fails=N` **всех** прогонов;
   - 3 скриншота из спецификации;
   - отличия от спецификации.
