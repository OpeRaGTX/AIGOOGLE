"""W5 texts (Claude): food at work - heavy labour, the double shift, rations on the march, expeditions and convoys,
the healer's broth. Imported by gen_lang.py (T.update(w5_texts.TEXTS)). Present tense only, no gendered past-tense verbs.
Placeholders: shift_on/off %s profession; shift_no_food %s food needed; shift_food %s percent; shift_row_* %s speed
percent; shift_stock %1$s food in the warehouse, %2$s the minimum; expedition_short_ration %1$s paid, %2$s needed,
%3$s power percent."""

TEXTS = {
    "item.hearthholm.broth": ("Broth", "Бульон"),
    # town hall: People tab -> double shifts
    "gui.hearthholm.shift_tab": ("Double shifts...", "Двойные смены..."),
    "gui.hearthholm.shift_back": ("Back to residents", "К жителям"),
    "gui.hearthholm.shift_tip": (
        "A double shift: a trade works faster but eats twice as much in work hours.",
        "Двойная смена: ремесло работает быстрее, но в рабочие часы ест вдвое больше."),
    "gui.hearthholm.shift_help": (
        "Heavy work eats more. A double shift speeds a trade up and doubles its hunger; it ends by itself when the warehouse runs low.",
        "Тяжёлый труд ест больше. Двойная смена ускоряет ремесло и удваивает голод; при пустом складе она кончается сама."),
    "gui.hearthholm.shift_on": ("Double shift: ON", "Двойная смена: ВКЛ"),
    "gui.hearthholm.shift_off": ("Double shift: off", "Двойная смена: выкл"),
    "gui.hearthholm.shift_food": ("food at work %s%%", "еда в работе %s%%"),
    "gui.hearthholm.shift_row_on": ("Works at %s%% speed and eats twice as much. Click to stop.",
                                    "Работают со скоростью %s%% и едят вдвое больше. Нажми, чтобы остановить."),
    "gui.hearthholm.shift_row_off": ("A double shift: %s%% speed, twice the food in work hours.",
                                     "Двойная смена: скорость %s%%, вдвое больше еды в рабочие часы."),
    "gui.hearthholm.shift_stock": ("Warehouse: %1$s food · shifts need %2$s", "Склад: %1$s еды · сменам нужно %2$s"),
    "message.hearthholm.shift_on": ("Double shift for %s: faster work, twice the food.", "Двойная смена для профессии «%s»: работа быстрее, еды вдвое больше."),
    "message.hearthholm.shift_off": ("The double shift of %s ends.", "Двойная смена для профессии «%s» окончена."),
    "message.hearthholm.shift_no_food": ("Not enough food for a double shift: the warehouse needs at least %s.",
                                         "Для двойной смены мало еды: на складе нужно хотя бы %s."),
    "message.hearthholm.shift_stopped": ("The warehouse runs low: every double shift ends.",
                                         "Склад пустеет: все двойные смены окончены."),
    # expeditions
    "message.hearthholm.expedition_short_ration": (
        "The expedition leaves with a short ration (%1$s of %2$s food): its strength is %3$s%%.",
        "Экспедиция уходит с неполным пайком (%1$s из %2$s еды): её сила %3$s%%."),
    # thoughts
    "thought.hearthholm.hungry_march": ("Hungry on the march", "Голодный поход"),
    "thought.hearthholm.warm_broth": ("Warm broth", "Горячий бульон"),
    "thought.hearthholm.warm_soup": ("A bowl of soup", "Миска похлёбки"),
    "mood.hearthholm.hungry_march": ("Hungry on the march", "Голодный поход"),
    "mood.hearthholm.warm_broth": ("Warm broth", "Горячий бульон"),
    "mood.hearthholm.warm_soup": ("A bowl of soup", "Миска похлёбки"),
}

BUBBLES = {
    "ration_packed": [("Bread in the bag, ready to march.", "Хлеб в сумке, можно в путь."),
                      ("A ration for the road!", "Паёк в дорогу есть!"),
                      ("Food packed. Lead on.", "Еда собрана. Веди.")],
    "ration_missing": [("No ration from the warehouse...", "Со склада нечего взять в дорогу..."),
                       ("We march hungry, then.", "Значит, идём голодными."),
                       ("Not a crumb in the bag.", "В сумке ни крошки.")],
    "ration_hungry": [("My legs give way... is there any bread?", "Ноги подкашиваются... есть хлеб?"),
                      ("I cannot fight on an empty belly.", "На пустой желудок не повоюешь."),
                      ("Food, please, anything.", "Еды бы, хоть чего-нибудь.")],
    "broth_thanks": [("Warm broth... already better.", "Горячий бульон... уже легче."),
                     ("Thank you, the soup helps.", "Спасибо, похлёбка помогает."),
                     ("Now I can heal.", "Теперь можно и поправиться.")],
}
for sit, lines in BUBBLES.items():
    for i, line in enumerate(lines):
        TEXTS[f"bubble.hearthholm.{sit}.{i}"] = line
