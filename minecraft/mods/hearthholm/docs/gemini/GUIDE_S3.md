# Волна S3 — совет заботится о людях (задание для Gemini)

Делаешь **только S3**. После сдачи остановись: Claude делает ревью.

Обязательно прочитай перед началом:
1. `D:\local mode\CLAUDE.md`.
2. §0 из `docs/gemini/GUIDE_N4_N7_N8_N9.md` и §0–§2 из `docs/gemini/GUIDE_F1_C1.md`.
3. `HANDOFF.md`, последние строки: S1, S1.3, S2, S2.3.
4. **`docs/design/S3_spec.md`** — что делать (главное).
5. `docs/design/S1.md` и `docs/design/S2.md` — как устроен совет (`town/council/Council`), области, указы, вкладка.
6. `docs/design/N8.md` — семьи, дети, взросление (`social/Families`), и `N5.md` — школа.

## Главное по замыслу владельца
- Дети выбирают ремесло (семейное, если подходит), днём смотрят на мастера и копят опыт. Повзрослев — сразу за дело.
- Работника без рабочего места совет переучивает туда, где нужны руки.
- **Слово игрока главнее**: кому игрок сам назначил профессию, того совет 3 дня не трогает. Мастеров (уровень 4+) не трогает никогда.
- Область «Люди» выключается во вкладке «Совет».

## Что уже готово
- Все тексты — `tools/s3_texts.py`, подключён в `gen_lang.py`. **Не переписывай.**
- Совет: `town/council/Council` (`openings`, `idle`, `work`, `decree`, `Area`), вкладка `TownHallScreen.council`.
- Дети: `social/FamilyData` (`STAGE_CHILD`, `parents`), `social/Families` (`tickDailyGrowth`, `growUp`),
  `entity/ai/activity/ChildPlayActivity` (`pickPlayTarget`), школа `town/BuildingBonuses` (`strollTarget`).
- Опыт: `SettlerEntity.xp(id)`, `level(id)`, `setXp(id, v)`, `Balance.LEVEL_XP`; наставники `social/Mentorship` (`isWorkingState`).
- Профессии: `core/Professions`, `core/Profession` (`siteType`, `isCombat`, `promotionOnly`, `aptitude`), мастерские `crafting/Workshop`.
- Ручное назначение: `SettlementService` → `SettlerAction.SET_PROFESSION`.

## Ограничения
- Новый код — в маленьком классе `town/council/People`.
- **Не раздувай** `SettlementService`, `SettlerEntity`, `Families`: там — по одной-две строки вызова.
- `Council.openings` должен вести себя как раньше (S1, S2 тесты). Выносишь `slots` — только рефакторинг.
- Поля — `optionalFieldOf`, старые сохранения должны грузиться.
- Детский урок не должен мешать мастеру и ломать ему путь: ребёнок стоит рядом, а не на рабочей клетке.
- C2S проверяй на сервере. Числа — `int` в `core/Balance.java`.

## Бюджет (строго)
- До ~2 часов.
- `HH_FAST_S3` — максимум 3 прогона.
- Регрессии по одному разу: `HH_FAST_S2`, `HH_FAST_S1`, `HH_FAST_N8`, `HH_FAST_N5`, `HH_FAST_N4`.
- **Полный прогон всех тестов не запускать никогда.**
- Перед запуском клиента — проверка `javaw`. Если Minecraft владельца запущен — тесты не запускать.
- Не ослабляй проверки тестов. Не открывай игру, чтобы «посмотреть».
- Имена файлов: `WaveS3Test`, `docs/design/S3.md`, `docs/waves/S3.md`. Claude проверил: сейчас они свободны.
  Если окажутся заняты — не затирай, назови иначе и напиши в отчёте.

## Сдача
1. `gradlew build -x test`.
2. Локальные коммиты `Hearthholm S3.x: ...`. Никогда `git push`, никогда не коммить `GEMINI.md`.
3. Копия jar в `.minecraft\mods` с проверкой SHA256 (только если `javaw` не запущен).
4. Документы: `docs/design/S3.md`, `docs/waves/S3.md` (по-русски, для игрока), ссылки в `README.md` и `DESIGN.md`, строка в `HANDOFF.md`.
5. Отчёт:
   - что получает игрок;
   - изменённые существующие файлы с причиной;
   - `fails=N` **всех** прогонов;
   - 3 скриншота;
   - отличия от спецификации.
