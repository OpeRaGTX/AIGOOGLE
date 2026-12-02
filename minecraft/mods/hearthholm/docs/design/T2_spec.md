# Волна T2 — шедевры мастеров (спецификация Claude)

Вторая волна серии T: **T1** — бирки и карта (готово), **T2** — шедевры мастеров, **T3** — дороги и союзы,
**T4** — порт и лодки. Делаешь **только T2**.

## Замысел владельца
У каждого ремесла появляется вершина. Мастер 5-го уровня иногда создаёт **именную вещь** — например,
«Железный меч «Зимняя заря»», работа кузнеца Ингрид, зима 3-го года. У шедевра есть бонус, о нём пишут в летописи.
Шедевр можно **выставить в ратуше**, **подарить жителю** или **продать на ярмарке** за большие деньги.

## 1. Кто и когда создаёт шедевр
- Одна точка входа: `crafting/Masterpieces.onCrafted(SettlerEntity master, ItemStack out)`. Она вызывается в каждом месте,
  где ремесленник заканчивает изделие в мастерской. Главное место — `CraftAtStation.finishBatch`, сразу после `s.store(out)`.
  Найди остальные места (`SmithJob`, `TailorJob`, `WeaverJob`, `InnkeeperJob`; ищи по `store(`, `gainXp`).
  Вызов — одна строка.
- **Условия**, все сразу:
  - профессия мастера привязана к мастерской (`Workshop.profession`, то есть плотник, каменщик, кузнец, повар, трактирщик,
    ткач или портной) и `level(profession) >= 5`;
  - мастер не ребёнок и не на пенсии, настроение не ниже `MASTERPIECE_MIN_MOOD`;
  - в поселении нет активного набега;
  - с прошлого шедевра этого мастера прошло не меньше `MASTERPIECE_MASTER_GAP_DAYS` дней, а с любого шедевра
    поселения — не меньше `MASTERPIECE_TOWN_GAP_DAYS` дней;
  - в сокровищнице есть место (меньше `MASTERPIECE_TREASURY_MAX`). Если места нет, шедевр не создаётся, а владелец
    получает `message.hearthholm.masterpiece_treasury_full` (не чаще раза в игровой день);
  - бросок `MASTERPIECE_CHANCE_PERMILLE` на тысячу за каждую готовую партию.
- Обычное изделие партии остаётся у мастера как было. Шедевр — **дополнительный** предмет: копия `out` с `count = 1`.
  Он сразу кладётся в сокровищницу ратуши, а не в инвентарь мастера и не на склад.
- Для тестов нужен публичный статический флаг `Masterpieces.forceChance` (шанс 100 %, кулдауны не сбрасывает).

## 2. Каким бывает шедевр (категории)
Категорию определяет класс предмета.

| Категория | Как определить | Бонус |
|---|---|---|
| `WEAPON` | меч, топор, трезубец, лук, арбалет, булава, копьё (по тегам `ItemTags.SWORDS`, `AXES` и классам) | `+MASTERPIECE_WEAPON_DAMAGE` урона атаки (модификатор `ATTACK_DAMAGE` в `ATTRIBUTE_MODIFIERS`, **добавлен** к ванильным модификаторам предмета, а не вместо них); прочность ×`MASTERPIECE_DURABILITY_MULT` (`MAX_DAMAGE`) |
| `ARMOR` | предмет с `EQUIPPABLE` в слоте брони, включая одежду C1 портного и щит | `+MASTERPIECE_ARMOR` брони и `+MASTERPIECE_TOUGHNESS` твёрдости в слоте этого предмета; прочность ×`MASTERPIECE_DURABILITY_MULT` |
| `TOOL` | кирка, лопата, мотыга, ножницы, удочка | прочность ×`MASTERPIECE_TOOL_DURABILITY_MULT`; `+MASTERPIECE_TOOL_SPEED_PCT` % к атрибуту `MINING_EFFICIENCY` в главной руке (проверь, что атрибут работает как модификатор предмета в 26.3) |
| `FOOD` | предмет с `FOOD` | при съедании — Регенерация I на `MASTERPIECE_FOOD_REGEN_SECONDS` с и Поглощение I на `MASTERPIECE_FOOD_ABSORB_SECONDS` с (компонент `CONSUMABLE`, эффекты при употреблении) |
| `DECOR` | всё остальное (блоки, ткань, мебель) | без бонуса к характеристикам; ценен для выставки, подарка и продажи |

Компоненты шедевра (все сохраняются с предметом):
- `ITEM_NAME` — `masterpiece.hearthholm.name` (`%1$s «%2$s»`: обычное название и эпитет). Именно `ITEM_NAME`,
  не `CUSTOM_NAME`: имя не курсивом и не стирается наковальней.
- `RARITY` — `EPIC`, `ENCHANTMENT_GLINT_OVERRIDE` — `true`.
- `LORE`, три строки:
  1. `masterpiece.hearthholm.lore_maker` — мастер и профессия;
  2. `masterpiece.hearthholm.lore_made` — сезон, год, поселение;
  3. строка категории `masterpiece.hearthholm.lore_<category>`.
- Новый компонент данных `hearthholm:masterpiece` → `MasterpieceData(UUID maker, String makerName, String profession,
  String category, long day, String settlementId)`. У компонента есть кодек для сохранения и `StreamCodec` для сети.
  По нему код узнаёт шедевр: `Masterpieces.is(ItemStack)`.
- **Эпитет**: случайный из пула сезона, когда сделан шедевр, — `masterpiece.hearthholm.epithet.<season>.<0..5>`,
  по 6 на сезон. Сезон — `world/Seasons.season(level)`, год — `Seasons.year(level)`.

## 3. Защита от «съедения» системой
Шедевр — сокровище, жители сами его не трогают:
- `Storage.take` и все места, где житель берёт из сундука (материалы `CraftPlanner`, еда, топливо, оружие `CombatGear`,
  инструменты `ToolKit`), пропускают `Masterpieces.is(stack)`. Найди через `grep` (`Storage.take`, `removeItem`,
  `CombatGear`, `ToolKit`).
- Торговля совета (S4 `Trade`) и продажа каравану **никогда** не продают шедевр.
- Подаренный шедевр, надетый жителем, `CombatGear`/`ToolKit` не снимают, не меняют на «лучшее» и не сдают на склад.
  Шедевр всегда считается лучше обычной вещи своего слота.
- После смерти жителя подаренный шедевр выпадает как обычная экипировка. Ничего дополнительно не делать.

## 4. Сокровищница ратуши
- `Settlement.masterpieces` — `List<MasterpieceRecord(ItemStack stack, boolean exhibited)>`, до `MASTERPIECE_TREASURY_MAX`.
  Поле — `optionalFieldOf("masterpieces", List.of())` в свободном расширении `Settlement` (как `closed_zone` в `Extra6`;
  если `Extra6` полон — создай `Extra7`). Старые сохранения — пусто. `ItemStack` — через `ItemStack.CODEC`.
- Плюс два поля учёта (`optionalFieldOf`): `lastMasterpieceDay` (поселение) и `Map<UUID, Long> masterLastDay` (по мастерам).
- **Действия игрока** (экран ниже; C2S проверяется на сервере: `canManage`, игрок ближе `MASTERPIECE_REACH` блоков к ратуше,
  индекс в границах, троттлинг):
  1. **Выставить / убрать с выставки.** Выставить можно не больше `MASTERPIECE_EXHIBIT_MAX` шедевров.
  2. **Забрать.** Предмет уходит в инвентарь игрока; если места нет — отказ `masterpiece_inventory_full`.
     Дальше это обычный предмет игрока: бонусы на нём работают везде. Если игрок положит его на склад, жители его не трогают (§3).
     Вернуть шедевр в сокровищницу нельзя (в T2 не нужно).
  3. **Подарить жителю.** Список жителей, которым вещь подходит:
     - `WEAPON` — бойцы (`isCombatant`), лук и арбалет только стрелкам, остальное — ближнему бою;
     - `ARMOR` — любой взрослый житель;
     - `TOOL` — житель, чья профессия пользуется этим инструментом (`ToolKit` знает, кто что берёт);
     - `FOOD` и `DECOR` — любой житель.

     Оружие, броня и инструмент надеваются в нужный слот, прежняя вещь уходит на склад. `FOOD` житель съедает,
     `DECOR` уходит ему «домой», то есть исчезает как подарок. У жителя появляется мысль `masterpiece_gift`
     (`+MASTERPIECE_GIFT_MOOD` на `MASTERPIECE_GIFT_DAYS` дней), в летописи — запись `chronicle.hearthholm.masterpiece_gift`.
  4. **Продать.** Можно только пока в городе караван или ярмарка (найди, как это проверяют `Caravan` и `Fair`).
     Цена — `MASTERPIECE_PRICE[category]` марок, на ярмарке ×`MASTERPIECE_FAIR_PRICE_PCT` / 100. Марки кладутся на склад
     (`Storage.insert`, `ModItems.HEARTH_MARK`, как в `StoryUi`). Если склад полон, остаток — игроку. В летописи — запись `masterpiece_sold`.
- **Выставка** — ежедневный эффект по образцу ежедневных эффектов `GreatWorks`:
  - `+MASTERPIECE_EXHIBIT_RENOWN` славы за каждый выставленный шедевр;
  - всем взрослым жителям — мысль `town_treasures` на день, `+MASTERPIECE_EXHIBIT_MOOD` за каждый выставленный, не больше
    `MASTERPIECE_EXHIBIT_MOOD × MASTERPIECE_EXHIBIT_MAX`.

## 5. Летопись и вести
- Новые виды записей в `ChronicleEntry`: `KIND_MASTERPIECE` (создан), `KIND_MASTERPIECE_GIFT`, `KIND_MASTERPIECE_SOLD`.
  `heroId` — мастер (для подарка — получатель). Вес в `GazetteService` — как у `KIND_MASTER`.
- Тексты записей: `chronicle.hearthholm.masterpiece`, `masterpiece_gift`, `masterpiece_sold`. Имя предмета внутри — компонент
  `ITEM_NAME`, чтобы на клиенте он переводился.
- Когда шедевр создан: владельцу — `message.hearthholm.masterpiece_made`; мастеру — мысль `masterpiece_made`
  (`+MASTERPIECE_MADE_MOOD`, `MASTERPIECE_MADE_DAYS` дней); поселению — `+MASTERPIECE_RENOWN` славы;
  у мастерской — `Fx.levelUp` (или похожий эффект) и фраза мастера, если у `Social` есть подходящий повод.
  Новых звуков не добавлять.

## 6. Интерфейс
- Вкладка **«Хроника»** ратуши: четвёртая кнопка `gui.hearthholm.masterpieces` («Шедевры») рядом с фильтрами.
  Новых вкладок не добавлять. Ширины подобрать так, чтобы четыре кнопки влезли при 854×480 (RU и EN).
- Новый клиентский экран `MasterpiecesScreen`:
  - слева сетка ячеек (иконки предметов, у выставленных — золотая рамка);
  - справа карточка выбранного шедевра: имя, `masterpiece_maker`, `masterpiece_made`, категория, строка бонуса и кнопки
    `exhibit`/`unexhibit`, `gift`, `take`, `sell`. Неактивная `sell` показывает подсказку `sell_closed`;
  - наверху `masterpieces_count` и `exhibited_count`, пустая сокровищница — `masterpieces_empty`;
  - наведение на ячейку — ванильная подсказка предмета (видно имя, строки лора, атрибуты);
  - «Подарить…» открывает список подходящих жителей (`gift_title`; если никто не подходит — `gift_none`).
- Сеть: запрос снимка и действие — по образцу пакетов T1. Снимок: список `ItemStack` (`ItemStack.OPTIONAL_STREAM_CODEC`) +
  флаги выставки + `canSell` + цены + кандидаты на подарок для выбранного шедевра (или отдельный запрос).

## Числа (`core/Balance`, int)
- `MASTERPIECE_CHANCE_PERMILLE 20`, `MASTERPIECE_MIN_MOOD 0`;
- `MASTERPIECE_MASTER_GAP_DAYS 5`, `MASTERPIECE_TOWN_GAP_DAYS 1`, `MASTERPIECE_TREASURY_MAX 18`, `MASTERPIECE_EXHIBIT_MAX 3`;
- `MASTERPIECE_WEAPON_DAMAGE 2`, `MASTERPIECE_ARMOR 1`, `MASTERPIECE_TOUGHNESS 1`;
- `MASTERPIECE_DURABILITY_MULT 2`, `MASTERPIECE_TOOL_DURABILITY_MULT 3`, `MASTERPIECE_TOOL_SPEED_PCT 25`;
- `MASTERPIECE_FOOD_REGEN_SECONDS 20`, `MASTERPIECE_FOOD_ABSORB_SECONDS 120`;
- `MASTERPIECE_RENOWN 3`, `MASTERPIECE_EXHIBIT_RENOWN 1`, `MASTERPIECE_EXHIBIT_MOOD 2`;
- `MASTERPIECE_MADE_MOOD 6`, `MASTERPIECE_MADE_DAYS 3`, `MASTERPIECE_GIFT_MOOD 8`, `MASTERPIECE_GIFT_DAYS 4`;
- `MASTERPIECE_PRICE` по категориям `{WEAPON 60, ARMOR 50, TOOL 40, FOOD 20, DECOR 30}`, `MASTERPIECE_FAIR_PRICE_PCT 150`;
- `MASTERPIECE_REACH 16`.

## Тексты
Все готовы в `tools/t2_texts.py` (подключены в `gen_lang.py`). Не переписывать; недостающие ключи — в `gen_lang.py`.

## Код
- Новые: `crafting/Masterpieces` (создание, категории, бонусы, `is`), `crafting/MasterpieceData` (компонент),
  `settlement/MasterpieceRecord`, `town/Treasury` (действия, выставка, C2S), клиент `MasterpiecesScreen`, пакеты.
- Существующие — по одной-две строки: `CraftAtStation` (и другие места окончания изделия), `Storage`, `CombatGear`,
  `ToolKit`, `Trade` (S4), `ChronicleEntry`, `GazetteService`, `GreatWorks` (ежедневный вызов) или подходящий
  ежедневный тик, `Settlement` (поле), `TownHallScreen` (кнопка), регистрация компонента.
- Не раздувай `SettlementService`, `SettlerEntity`, `TownHallScreen`.

## Тест `WaveT2Test` (`HH_FAST_T2`)
1. Создание:
   - кузнец 5-го уровня (`forceChance`) куёт железный меч → в сокровищнице 1 шедевр, у мастера обычный меч партии;
     у шедевра `ITEM_NAME`, `RARITY EPIC`, отблеск, 3 строки лора, компонент `hearthholm:masterpiece` с именем мастера;
     урон атаки больше обычного на `MASTERPIECE_WEAPON_DAMAGE`, ванильный урон сохранён; прочность ×2;
   - кузнец 4-го уровня с `forceChance` → шедевра нет;
   - второй шедевр того же мастера раньше `MASTER_GAP_DAYS` → нет;
   - категории: броня (+броня, +твёрдость), кирка (прочность ×3, атрибут скорости), еда (съедена игроком → регенерация
     и поглощение), блок (`DECOR`, `count == 1`);
   - сокровищница полна → шедевр не создан, владельцу сообщение.
2. Защита: шедевр на складе не берёт `Storage.take`, крафтер не тратит его как материал, совет S4 не продаёт,
   страж с подаренным мечом не меняет его на алмазный меч со склада.
3. Действия:
   - выставить 3 → четвёртый отказ; ежедневный эффект даёт славу и мысль `town_treasures`;
   - подарить меч стражу → меч в руке, мысль `masterpiece_gift`, запись в летописи;
   - подарить меч фермеру → отказ (не подходит);
   - продать без каравана → отказ; с караваном → марки на складе по цене; на ярмарке — ×1,5;
   - забрать → предмет в инвентаре игрока с компонентами;
   - C2S: чужой игрок, далеко, неверный индекс → отказ.
4. Сохранение: сокровищница и учёт мастеров переживают кодек; старое сохранение без полей → пусто;
   компонент `hearthholm:masterpiece` переживает сохранение предмета.
5. Экран: кнопка «Шедевры» в «Хронике» открывает экран, «Выставить» уходит на сервер настоящим C2S, RU/EN 854×480 без
   обрезанных подписей.
6. Скриншоты (`docs/screenshots/`):
   - `hh_t2_treasury.png` — экран сокровищницы с несколькими шедеврами, один выставлен;
   - `hh_t2_tooltip.png` — подсказка меча-шедевра (имя, лор, урон);
   - `hh_t2_chronicle.png` — вкладка «Хроника» с записью о шедевре и кнопкой «Шедевры».
