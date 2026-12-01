"""Wave S3 texts by Claude: the town council looks after people (apprentice children, retraining). Imported by gen_lang.py
(T.update(s3_texts.TEXTS)). Gemini: do not rewrite these; add extra keys in gen_lang.py. No gendered past-tense verbs.

Placeholders: apprentice / apprentice_family %1$s = child, %2$s = trade; grown_trade %1$s = resident, %2$s = trade;
grown_no_place %1$s = resident, %2$s = trade; retrain %1$s = resident, %2$s = old trade, %3$s = new trade;
status apprentice / apprentice_watch %1$s = trade; gui apprentice %1$s = trade, apprentice_progress %1$s = trade, %2$s = level.
"""

TEXTS = {
    "council.hearthholm.area.people": ("People", "Люди"),
    "council.hearthholm.area.people.short": ("children learn a trade, idle hands are retrained", "дети учатся ремеслу, оставшихся без дела переучивают"),
    "council.hearthholm.area.people.tip": ("Every child picks a trade - the family one if it suits them - and by day goes to watch a master at work. Grown up, they start in that trade with the experience already gained. A worker whose workplace is gone for half a day is retrained for a trade the town needs. Masters (level 4 and above) and anyone you have given a trade by hand in the last 3 days are left alone.",
                                            "Каждый ребёнок выбирает ремесло — семейное, если оно ему подходит, — и днём ходит смотреть, как работает мастер. Повзрослев, он сразу берётся за это дело с уже накопленным опытом. Работника, у которого полдня нет рабочего места, совет переучивает на нужное городу ремесло. Мастеров (с 4-го уровня) и тех, кому вы сами назначили дело за последние 3 дня, совет не трогает."),

    # decrees
    "council.hearthholm.apprentice": ("%1$s starts learning a trade: %2$s", "%1$s начинает учиться ремеслу: %2$s"),
    "council.hearthholm.apprentice_family": ("%1$s follows the family trade: %2$s", "%1$s учится семейному ремеслу: %2$s"),
    "council.hearthholm.grown_trade": ("%1$s, now grown up, takes up the trade learned as a child: %2$s", "%1$s, повзрослев, берётся за дело, которому учились с детства: %2$s"),
    "council.hearthholm.grown_no_place": ("%1$s is grown up, but there is no workplace for a %2$s yet; the council will find other work", "%1$s: повзрослев, пока не находит места по ремеслу «%2$s»; совет подыщет другое дело"),
    "council.hearthholm.retrain": ("%1$s is retrained: %2$s -> %3$s (the old workplace is gone)", "%1$s переучивается: %2$s → %3$s (прежнего рабочего места больше нет)"),

    # settler status while a child learns
    "status.hearthholm.apprentice": ("Learning: %1$s", "Учится: %1$s"),
    "status.hearthholm.apprentice_watch": ("Watching a master at work: %1$s", "Смотрит, как работает мастер: %1$s"),

    # settler card and People tab
    "gui.hearthholm.apprentice": ("Apprentice: %1$s", "Ученик: %1$s"),
    "gui.hearthholm.apprentice_progress": ("Learning %1$s - already level %2$s", "Учится ремеслу «%1$s» — уже %2$s-й уровень"),
    "gui.hearthholm.apprentice_none": ("Has not picked a trade yet", "Ремесло ещё не выбрано"),

    # mood
    "thought.hearthholm.watched_master": ("A lesson from a master (+2)", "Урок у мастера (+2)"),
}
