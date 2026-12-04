# Волна R7 — «Умения за марки» (задание для GPT 6.2 Astra)

Делаешь **только R7**. После сдачи остановись: Claude делает ревью.

## Прочитай перед началом
1. `D:\local mode\CLAUDE.md` — правила Hearthholm, особенно 4–7.
2. Раздел «LOCAL WINDOWS SETUP» в `AGENTS_BRIEF.md`: команды сборки и тестов под Windows.
3. **`docs/design/R7_spec.md`** — что делать (главное).
4. `HANDOFF.md` — последние записи, R2–R6.
5. Код, на котором строишь:
   - **опыт и уровни:** `entity/SettlerEntity` (`xp`, `level`, `addXp`, `refreshCombatStats`, `syncRecord`),
     `settlement/ResidentRecord`;
   - **повышение:** `combat/Promotions`, `SettlementService.promote` / `canPromote`, действие
     `Payloads.SettlerAction.PROMOTE`. Марки — предмет `ModItems.HEARTH_MARK` на складе (`Storage.count` / `take`);
   - **карточка жителя:** клиентский `client/screen/SettlerScreen`, данные — `network/Views`, `network/Payloads`;
   - **работы:**
     - `FisherJob`, `FarmerJob`;
     - `HerderJob` (охота R2 — `hunt`, `hunter`);
     - `CrafterJob` и `entity/ai/tasks/CraftAtStation`, `SmithJob`;
     - каталоги `crafting/Workshop`, планирование `crafting/CraftPlanner`, `crafting/Recipes`;
     - `BuilderJob` (задержка ~строка 306), `entity/ai/tasks/PlaceBlock`;
     - `HaulerJob`, `HealerJob`;
     - `GuardJob`, `WarriorJob`, `KnightJob`, `ArcherJob`, `CrossbowmanJob`, `CavalrymanJob`;
     - `combat/*` (`Cavalry`, `Strafe`, `Shields`, `CombatRoles`);
   - **образец своего моба с целями** — голем R6:
     - `entity/golem/StoneGolemEntity`;
     - общий `entity/ai/goals/OpenFenceGateGoal` (принимает `PathfinderMob`; ванильные калитки не открывает);
     - питомцы жителей с хозяином-жителем — `town/cosy/Pets`, `PetGoal`.
6. Ванильные сигнатуры 26.3 сверяй через `D:/local mode/.claude/skills/mc-source-lookup/SKILL.md` или `javap` по
   jar-файлам в `D:\local mode\.gradle\caches\fabric-loom\26.3\`. Не угадывай.

## Что уже готово (Claude)
- **Тексты** — `tools/r7_texts.py`, ~100 ключей: названия и описания умений, кнопки, сообщения, пёс, сеть, еда,
  12 кличек. Уже подключён в `gen_lang.py`. **Не переписывай.** Плейсхолдеры — в шапке файла.
- **Арт:**
  - пёс-пастух: `client/render/ShepherdDogModel`, `ShepherdDogRenderState`, `ShepherdDogRenderer` (компилируется);
    текстура `textures/entity/shepherd_dog.png`; яйцо `textures/item/shepherd_dog_spawn_egg.png`, `items/` и
    `models/item/` JSON;
  - сеть: `blockstates/fishing_net.json`, `models/block/fishing_net(_full).json`, текстуры
    `block/fishing_net(_full).png`, предмет `item/fishing_net.png` + JSON.
  - Генератор арта — `tools/gen_r7_tex.py`. **Арт не перерисовывать** и новых текстур не делать.
  - Не хватает картинки — опиши в отчёте, Claude нарисует.

## Главное по замыслу владельца
- Умения **покупаются за марки**: 25 на 3-м уровне, 100 на 5-м. Выбора между двумя нет, по одному умению на уровень.
- Повышенные ранги **качаются заново с 1-го уровня**. Повышение при этом не должно ослаблять бойца
  (`effectiveLevel`, см. спецификацию).
- **Всё старое остаётся.** Ни один существующий навык, работа или поведение жителя не убираются и не ослабляются.
  Умение только добавляет. Если твоё изменение ломает старый тест — чини код, а не тест.
- Пёс-пастух — настоящий помощник: охотится и приносит добычу в руки скотоводу. Не умирает насовсем, пасти не трогает,
  ванильные калитки не открывает.

## Ограничения
- Новый код — пакет `skills/` и новые классы сети и пса. В существующих классах — по одной-две строки вызова.
  Не раздувай `SettlerEntity`, `SettlementService`, `SettlerScreen`, работы.
- Новые поля сохранения — через `optionalFieldOf` / `getOr`. Старые сохранения обязаны грузиться.
- Каждое C2S-действие проверяй на сервере: `canManage`, уровень, марки, ремесло.
- Правила CLAUDE.md:
  - `isPathfindable` для нестандартных блоков (сеть);
  - двери и калитки (пёс);
  - теги в рецептах. Рецептов в этой волне нет; если добавишь — `tools/gen_recipe_book.py`.
- Строки только через `tools/gen_lang.py`.
- Не трогай `GEMINI.md`, не переименовывай и не удаляй файлы старых волн.

## Порядок работы
1. **Часть 0:** данные, покупка, карточка, повышение с 1-го уровня и `effectiveLevel`. Коммит.
2. **Часть 3 и 4:** военные и город. Коммит.
3. **Часть 2:** ремесленники. Коммит.
4. **Часть 1:** рыбак, фермер, скотовод, пёс. Коммит.
5. Тест `WaveR7Test`, регрессии, документы, сдача.

Не успеваешь всё — сначала 0, 3, 4, потом 2, потом 1. Без заглушек: что не сделано — в отчёт.

## Тесты
- Перед любым запуском клиента: `if (Get-Process javaw -EA SilentlyContinue) { 'JAVAW_RUNNING'; exit 2 }`.
  Minecraft владельца запущен → не запускай, напиши в отчёте.
- `HH_FAST_R7` — свой fast-блок в `HearthholmClientTest` (образец `HH_FAST_R6`) + класс `WaveR7Test`. Не больше
  **5** прогонов.
- Регрессии — по одному разу в конце:
  - `HH_FAST_R2` (охота скотовода, стражник);
  - `HH_FAST_R6` (голем, капканы);
  - `HH_FAST_P1` (ремесленники);
  - `HH_FAST_U1` (питомцы, еда);
  - `HH_FAST_N2` (кузнец);
  - `HH_ONLY_L1` (повышения — тест L1 ждёт 5-й уровень ранга? обнови **настройку**, а не проверки).
- **Полный прогон всех тестов не запускать никогда.** Не открывай игру, чтобы «посмотреть».
- Вывод Gradle — в файл, в чат только ошибки (`Select-String 'error:|FAILED|HHTEST'`).

## Сдача
1. `gradlew build -x test` — зелёный.
2. Локальные коммиты `Hearthholm R7.x: ...`. **Никогда `git push`**, никогда не коммить `GEMINI.md` и
   `tools/__pycache__`.
3. Копия `build/libs/hearthholm-0.1.0.jar` в `C:\Users\Opera\AppData\Roaming\.minecraft\mods\` с проверкой SHA256 —
   только если `javaw` не запущен.
4. Документы:
   - `docs/design/R7.md` — архитектура, по образцу `docs/design/U1.md`;
   - строка в `HANDOFF.md`;
   - строка в таблице `README.md` (по образцу R6).
5. Отчёт (по-русски):
   - что получает игрок;
   - список изменённых существующих файлов и зачем;
   - `fails=N` **каждого** прогона (R7 и регрессий);
   - пути 3 скриншотов;
   - отличия от спецификации и что не успел.
