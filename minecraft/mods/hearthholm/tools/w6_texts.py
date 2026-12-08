"""W6 texts (Claude): feasts by choice, the helping dishes, hungry neighbours.
Imported by gen_lang.py (T.update(w6_texts.TEXTS)). Present tense only, no gendered past-tense verbs.
Placeholders: feast_start %s food; feast_kind.*.tip / message.feast_* %s days; feast_active.* %s days left;
village_famine %1$s village, %2$s count, %3$s item, %4$s marks; town_famine %1$s town, %2$s its owner."""

TEXTS = {
    "item.hearthholm.hearty_stew": ("Hearty Stew", "Сытный котёл"),
    "item.hearthholm.field_bread": ("Field Bread", "Полевой каравай"),
    # town hall: feast kinds
    "gui.hearthholm.feast_start": ("Start (%s food)", "Начать (%s еды)"),
    "gui.hearthholm.feast_kind.regular": ("Plain feast", "Обычный пир"),
    "gui.hearthholm.feast_kind.mood": ("A feast for all", "Пир горой"),
    "gui.hearthholm.feast_kind.wedding": ("Wedding feast", "Свадебный пир"),
    "gui.hearthholm.feast_kind.work": ("Labour feast", "Праздник труда"),
    "gui.hearthholm.feast_kind.regular.tip": ("The usual weekly feast: dancing on the square and renown. Click to choose another feast.",
                                              "Обычный пир раз в неделю: танцы на площади и слава. Нажми, чтобы выбрать другой."),
    "gui.hearthholm.feast_kind.mood.tip": ("Three times the food: everybody is in high spirits for %s days. Click: next kind.",
                                           "Втрое больше еды: у всех отличное настроение %s дн. Нажми — следующий."),
    "gui.hearthholm.feast_kind.wedding.tip": ("Three times the food: for %s days couples marry sooner and children are born more often. Click: next kind.",
                                              "Втрое больше еды: %s дн. пары женятся быстрее, а дети рождаются чаще. Нажми — следующий."),
    "gui.hearthholm.feast_kind.work.tip": ("Three times the food: for %s days everybody works faster. Click: next kind.",
                                           "Втрое больше еды: %s дн. все работают быстрее. Нажми — следующий."),
    "gui.hearthholm.feast_active.mood": ("A feast for all: %s more days", "Пир горой: ещё %s дн."),
    "gui.hearthholm.feast_active.wedding": ("Wedding feast: %s more days", "Свадебный пир: ещё %s дн."),
    "gui.hearthholm.feast_active.work": ("Labour feast: %s more days", "Праздник труда: ещё %s дн."),
    "message.hearthholm.feast_mood": ("A feast for all! Everybody is in high spirits for %s days.",
                                      "Пир горой! У всех отличное настроение на %s дн."),
    "message.hearthholm.feast_wedding": ("A wedding feast! For %s days couples marry sooner and children are born more often.",
                                         "Свадебный пир! %s дн. пары женятся быстрее, а дети рождаются чаще."),
    "message.hearthholm.feast_work": ("A labour feast! For %s days everybody works faster.",
                                      "Праздник труда! %s дн. все работают быстрее."),
    # thoughts
    "thought.hearthholm.grand_feast": ("A feast for all", "Пир горой"),
    "thought.hearthholm.wedding_feast": ("Wedding feast", "Свадебный пир"),
    "thought.hearthholm.labour_feast": ("Labour feast", "Праздник труда"),
    "thought.hearthholm.hearty_meal": ("Hearty stew: strength for the work", "Сытный котёл: силы на работу"),
    "thought.hearthholm.field_bread": ("Field bread: ready for battle", "Полевой каравай: к бою готов"),
    "mood.hearthholm.grand_feast": ("A feast for all", "Пир горой"),
    "mood.hearthholm.wedding_feast": ("Wedding feast", "Свадебный пир"),
    "mood.hearthholm.labour_feast": ("Labour feast", "Праздник труда"),
    "mood.hearthholm.hearty_meal": ("Hearty stew: strength for the work", "Сытный котёл: силы на работу"),
    "mood.hearthholm.field_bread": ("Field bread: ready for battle", "Полевой каравай: к бою готов"),
    # hungry neighbours
    "message.hearthholm.village_famine": (
        "Famine in %1$s! The elder asks for %2$s x %3$s and pays %4$s hearth marks. Help is remembered.",
        "В деревне %1$s голод! Староста просит %2$s × %3$s и платит %4$s очаговых марок. Помощь запомнят."),
    "message.hearthholm.town_famine": (
        "%1$s (%2$s) is starving: its warehouse is empty. Help with food - a parcel or a road treaty.",
        "Деревня %1$s (%2$s) голодает: склад пуст. Помоги едой — посылкой или договором по дороге."),
}
