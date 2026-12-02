"""Wave T2 texts by Claude: masterpieces of level-5 masters, the town hall treasury (exhibit, gift, take, sell) and the
chronicle records. Imported by gen_lang.py (T.update(t2_texts.TEXTS)). Gemini: do not rewrite these; add extra keys in
gen_lang.py. No gendered past-tense verbs.

Placeholders:
- masterpiece.hearthholm.name %1$s = ordinary item name, %2$s = epithet;
- lore_maker %1$s = master name, %2$s = profession; lore_made %1$s = season, %2$s = year, %3$s = settlement;
- chronicle masterpiece %1$s = master, %2$s = profession, %3$s = masterpiece name; masterpiece_gift %1$s = resident,
  %2$s = masterpiece; masterpiece_sold %1$s = masterpiece, %2$s = marks;
- message masterpiece_made %1$s = master, %2$s = masterpiece; masterpiece_gifted %1$s = resident, %2$s = masterpiece;
  masterpiece_sold %1$s = marks;
- gui masterpieces_title %1$s = settlement; masterpieces_count %1$s / %2$s; exhibited_count %1$s / %2$s;
  masterpiece_maker %1$s = master, %2$s = profession; masterpiece_made %1$s = season, %2$s = year;
  masterpiece_sell %1$s = marks; masterpiece_gift_title %1$s = masterpiece.
"""

_EPITHETS = {
    "spring": [("Spring Thunder", "Весенний гром"), ("Morning Dew", "Утренняя роса"), ("First Furrow", "Первая борозда"),
               ("Birch Song", "Берёзовая песнь"), ("Ice Break", "Ледоход"), ("Young Oak", "Молодой дуб")],
    "summer": [("Midday Sun", "Летний полдень"), ("Sunrise on the River", "Рассвет над рекой"), ("Swift Swallow", "Быстрая ласточка"),
               ("Golden Field", "Золотое поле"), ("Warm Wind", "Тёплый ветер"), ("Long Day", "Долгий день")],
    "autumn": [("Autumn's Gift", "Дар осени"), ("Harvest Star", "Звезда урожая"), ("Red Leaf", "Красный лист"),
               ("Strong Root", "Крепкий корень"), ("Hearth Heart", "Сердце очага"), ("Fox Tail", "Лисий хвост")],
    "winter": [("Winter Dawn", "Зимняя заря"), ("First Snow", "Первый снег"), ("North Wind", "Северный ветер"),
               ("Frost Edge", "Ледяная кромка"), ("Quiet Fire", "Тихий огонь"), ("Mountain Voice", "Голос гор")],
}

TEXTS = {
    # the item itself
    "masterpiece.hearthholm.name": ("%1$s \"%2$s\"", "%1$s «%2$s»"),
    "masterpiece.hearthholm.lore_maker": ("Masterpiece by %1$s, %2$s", "Шедевр. Мастер: %1$s (%2$s)"),
    "masterpiece.hearthholm.lore_made": ("%1$s, year %2$s, %3$s", "%1$s, %2$s-й год, %3$s"),
    "masterpiece.hearthholm.lore_weapon": ("Keener than usual and twice as durable", "Острее обычного и вдвое прочнее"),
    "masterpiece.hearthholm.lore_armor": ("Sturdier than usual and twice as durable", "Крепче обычного и вдвое прочнее"),
    "masterpiece.hearthholm.lore_tool": ("Works faster and lasts three times as long", "Работает быстрее и служит втрое дольше"),
    "masterpiece.hearthholm.lore_food": ("Heals and shields whoever eats it", "Лечит и защищает того, кто его съест"),
    "masterpiece.hearthholm.lore_decor": ("A treasure for the town hall: put it on display", "Украшение для ратуши: выставьте его"),
    "masterpiece.hearthholm.category.weapon": ("Weapon", "Оружие"),
    "masterpiece.hearthholm.category.armor": ("Armour", "Доспех"),
    "masterpiece.hearthholm.category.tool": ("Tool", "Инструмент"),
    "masterpiece.hearthholm.category.food": ("Dish", "Угощение"),
    "masterpiece.hearthholm.category.decor": ("Decoration", "Украшение"),

    # chronicle
    "chronicle.hearthholm.masterpiece": ("%1$s (%2$s) creates a masterpiece: %3$s", "%1$s (%2$s) создаёт шедевр: %3$s"),
    "chronicle.hearthholm.masterpiece_gift": ("%1$s receives the masterpiece %2$s as a gift from the town", "%1$s получает в дар от города шедевр %2$s"),
    "chronicle.hearthholm.masterpiece_sold": ("The masterpiece %1$s goes to a merchant for %2$s marks", "Шедевр %1$s уходит к купцу (выручка, марок: %2$s)"),

    # thoughts (mood)
    "thought.hearthholm.masterpiece_made": ("Proud of a masterpiece", "Гордится своим шедевром"),
    "thought.hearthholm.masterpiece_gift": ("Delighted by a masterpiece from the town", "Радуется подарку города — шедевру"),
    "thought.hearthholm.town_treasures": ("Admires the town's masterpieces", "Любуется шедеврами города"),

    # chat and overlay messages
    "message.hearthholm.masterpiece_made": ("%1$s creates a masterpiece: %2$s. It waits in the town hall treasury.",
                                            "%1$s создаёт шедевр: %2$s. Он ждёт в сокровищнице ратуши."),
    "message.hearthholm.masterpiece_treasury_full": ("The town hall treasury is full: a new masterpiece will not fit. Take, gift or sell one.",
                                                     "Сокровищница ратуши полна: новый шедевр не поместится. Заберите, подарите или продайте какой-нибудь."),
    "message.hearthholm.masterpiece_far": ("Come closer to the town hall to handle the treasury.", "Подойдите ближе к ратуше, чтобы распоряжаться сокровищницей."),
    "message.hearthholm.masterpiece_inventory_full": ("No room in your inventory.", "В инвентаре нет места."),
    "message.hearthholm.masterpiece_exhibit_full": ("Only %1$s masterpieces fit on display. Take one down first.",
                                                    "На выставке помещается шедевров: %1$s. Сначала уберите какой-нибудь."),
    "message.hearthholm.masterpiece_gifted": ("%1$s receives %2$s.", "%1$s получает %2$s."),
    "message.hearthholm.masterpiece_gift_unfit": ("This resident has no use for that thing.", "Этому жителю такая вещь не подходит."),
    "message.hearthholm.masterpiece_sold": ("Masterpiece sold: %1$s marks went to the warehouse.", "Шедевр продан, на склад поступило марок: %1$s."),
    "message.hearthholm.masterpiece_sell_closed": ("Masterpieces sell only while a caravan or a fair is in town.",
                                                   "Шедевры продаются, только пока в городе караван или ярмарка."),

    # chronicle tab button and the treasury screen
    "gui.hearthholm.masterpieces": ("Masterpieces", "Шедевры"),
    "gui.hearthholm.masterpieces.tip": ("The town hall treasury: masterpieces of your level 5 masters.",
                                        "Сокровищница ратуши: шедевры ваших мастеров 5-го уровня."),
    "gui.hearthholm.masterpieces_title": ("Treasury of %1$s", "Сокровищница: %1$s"),
    "gui.hearthholm.masterpieces_empty": ("No masterpieces yet. A master of level 5 sometimes creates one at the workshop.",
                                          "Шедевров пока нет. Мастер 5-го уровня иногда создаёт шедевр в мастерской."),
    "gui.hearthholm.masterpieces_count": ("Masterpieces: %1$s of %2$s", "Шедевров: %1$s из %2$s"),
    "gui.hearthholm.exhibited_count": ("On display: %1$s of %2$s", "На выставке: %1$s из %2$s"),
    "gui.hearthholm.exhibit_help": ("Masterpieces on display cheer the residents and add renown every day.",
                                    "Шедевры на выставке радуют жителей и каждый день прибавляют славы."),
    "gui.hearthholm.masterpiece_maker": ("Master: %1$s (%2$s)", "Мастер: %1$s (%2$s)"),
    "gui.hearthholm.masterpiece_made": ("Made: %1$s, year %2$s", "Создан: %1$s, %2$s-й год"),
    "gui.hearthholm.masterpiece_exhibit": ("Put on display", "Выставить"),
    "gui.hearthholm.masterpiece_unexhibit": ("Take off display", "Убрать с выставки"),
    "gui.hearthholm.masterpiece_gift": ("Give to a resident…", "Подарить жителю…"),
    "gui.hearthholm.masterpiece_take": ("Take", "Забрать"),
    "gui.hearthholm.masterpiece_sell": ("Sell for %1$s marks", "Продать (марок: %1$s)"),
    "gui.hearthholm.masterpiece_sell_closed": ("Sells only while a caravan or a fair is in town", "Продать можно, только пока в городе караван или ярмарка"),
    "gui.hearthholm.masterpiece_gift_title": ("Who gets %1$s?", "Кому подарить %1$s?"),
    "gui.hearthholm.masterpiece_gift_none": ("Nobody in town can use this thing", "В городе нет жителя, которому подойдёт эта вещь"),
    "gui.hearthholm.masterpiece_back": ("Back", "Назад"),
}

for _season, _list in _EPITHETS.items():
    for _i, (_en, _ru) in enumerate(_list):
        TEXTS[f"masterpiece.hearthholm.epithet.{_season}.{_i}"] = (_en, _ru)
