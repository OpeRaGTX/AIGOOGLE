"""W4 texts (Claude): the town's painted land, quarters bought with boundary stakes, the herder's hunting grounds.
Imported by gen_lang.py (T.update(w4_texts.TEXTS)). Present tense only, no gendered past-tense verbs.
Placeholders: land_summary %1$s painted cells, %2$s budget, %3$s quarters; quarter_offer %1$s x %2$s blocks, %3$s new
blocks, %4$s price, %5$s marks at hand; land_budget / land_saved %1$s cells, %2$s budget."""

TEXTS = {
    # town hall map
    "gui.hearthholm.land_mode": ("Town land", "Земли деревни"),
    "gui.hearthholm.land_mode.tip": ("Paint where the town is: its residents, buildings and herders count only here.",
                                     "Закрась, где находится деревня: жители, постройки и работа считаются только здесь."),
    "gui.hearthholm.closed_mode": ("Closed places", "Закрытые места"),
    "gui.hearthholm.closed_mode.tip": ("Paint the places inside the town where residents do not go.",
                                       "Закрась места внутри деревни, куда жители не ходят."),
    "gui.hearthholm.land_help": (
        "Green is the town's land. Paint it where the town really is - the hall has a limit of cells that grows with the "
        "town's rank. Red is a neighbour's land, blue your quarters. More land: two boundary stakes in opposite corners, "
        "anywhere nearby, for hearth marks.",
        "Зелёное — земли деревни. Закрась, где деревня на самом деле: у ратуши лимит клеток, он растёт с рангом. "
        "Красное — земли соседей, синее — твои кварталы. Ещё земля: два межевых колышка в противоположных углах, "
        "где угодно рядом, за очаговые марки."),
    "gui.hearthholm.land_summary": ("Land: %1$s / %2$s cells · quarters: %3$s", "Земля: %1$s / %2$s клеток · кварталов: %3$s"),
    "gui.hearthholm.land_reset": ("Back to the circle", "Вернуть круг"),
    "gui.hearthholm.land_reset_confirm": (
        "Click again: the land becomes the old circle of the rank again (shared with neighbours). Quarters stay.",
        "Нажми ещё раз: земля снова станет кругом по рангу (поровну с соседями). Кварталы остаются."),
    "gui.hearthholm.land_legend_land": ("Town land", "Земли деревни"),
    "gui.hearthholm.land_legend_quarter": ("Quarter", "Квартал"),
    "gui.hearthholm.land_legend_foreign": ("A neighbour's land", "Земли соседей"),
    "gui.hearthholm.land_foreign_here": ("A neighbour's land: cannot be taken", "Земля соседей: занять нельзя"),
    "gui.hearthholm.land_quarter_here": ("Your quarter (bought with stakes)", "Твой квартал (куплен колышками)"),
    "gui.hearthholm.territory_outside": ("Beyond the town's land: closed places work only on the land",
                                         "За землями деревни: закрытые места действуют только на земле"),
    "message.hearthholm.land_budget": ("Not enough land limit: %1$s of %2$s cells. Erase elsewhere or buy a quarter with stakes.",
                                       "Не хватает лимита земли: %1$s из %2$s клеток. Сотри в другом месте или купи квартал колышками."),
    "message.hearthholm.land_saved": ("Town land: %1$s of %2$s cells", "Земли деревни: %1$s из %2$s клеток"),
    # boundary stakes
    "block.hearthholm.boundary_stake": ("Boundary Stake", "Межевой колышек"),
    "message.hearthholm.quarter_no_town": ("You have no town to mark a quarter for.", "Нет деревни, для которой можно разметить квартал."),
    "message.hearthholm.quarter_foreign": ("This is the land of %s.", "Это земля деревни %s."),
    "message.hearthholm.quarter_far": ("Too far from the town hall: a quarter must lie within %s blocks.",
                                       "Слишком далеко от ратуши: квартал должен быть не дальше %s блоков."),
    "message.hearthholm.quarter_first": ("First corner of a quarter for %s. Set the second stake in the opposite corner.",
                                         "Первый угол квартала для %s. Поставь второй колышек в противоположном углу."),
    "message.hearthholm.quarter_offer": (
        "Quarter %1$s x %2$s (%3$s new blocks). Price: %4$s hearth marks (you have %5$s in the warehouse and pockets). Right-click a stake to buy.",
        "Квартал %1$s × %2$s (%3$s новых блоков). Цена: %4$s очаговых марок (у тебя %5$s на складе и в карманах). ПКМ по колышку — купить."),
    "message.hearthholm.quarter_too_big": ("Quarter %1$s x %2$s is too big: a side may be at most %3$s blocks.",
                                           "Квартал %1$s × %2$s слишком большой: сторона — не больше %3$s блоков."),
    "message.hearthholm.quarter_too_small": ("Too small: set the second stake further from the first.",
                                             "Слишком мало: поставь второй колышек подальше от первого."),
    "message.hearthholm.quarter_overlaps": ("The quarter would take land of %s.", "Квартал заходит на земли деревни %s."),
    "message.hearthholm.quarter_already_owned": ("All of this is already the town's land.", "Всё это уже земли деревни."),
    "message.hearthholm.quarter_need_marks": ("Not enough hearth marks: %1$s needed, %2$s at hand.",
                                              "Не хватает очаговых марок: нужно %1$s, есть %2$s."),
    "message.hearthholm.quarter_bought": ("Quarter %1$s x %2$s bought for %3$s marks: now the land of %4$s.",
                                          "Квартал %1$s × %2$s куплен за %3$s марок: теперь это земля деревни %4$s."),
    "message.hearthholm.quarter_wait_second": ("Set the second stake in the opposite corner of the quarter.",
                                               "Поставь второй колышек в противоположном углу квартала."),
    "message.hearthholm.quarter_none_here": ("No quarter here. Two stakes in opposite corners mark a new one.",
                                             "Здесь нет квартала. Два колышка в противоположных углах размечают новый."),
    "message.hearthholm.quarter_info": ("Quarter %1$s x %2$s of %3$s. Sneak + right-click twice to give it up.",
                                        "Квартал %1$s × %2$s деревни %3$s. Shift+ПКМ дважды — отказаться от него."),
    "message.hearthholm.quarter_release_confirm": ("Sneak + right-click again to give up the quarter (marks are not returned).",
                                                   "Ещё раз Shift+ПКМ — отказаться от квартала (марки не вернутся)."),
    "message.hearthholm.quarter_released": ("Quarter %1$s x %2$s given up.", "От квартала %1$s × %2$s отказались."),
    # hunting grounds
    "block.hearthholm.hunt_marker": ("Hunting Sign", "Охотничий знак"),
    "worksite.hearthholm.hunt": ("Hunting grounds", "Охотничьи угодья"),
    "worksite.hearthholm.hunt.hint": (
        "Right-click the hunting sign to draw the hunting grounds on the map (up to 128 x 128 blocks). Herders hunt "
        "wild game only there and never on another town's land; with no grounds drawn they do not hunt at all.",
        "ПКМ по охотничьему знаку — нарисовать угодья на карте (до 128 × 128 блоков). Скотоводы охотятся на дичь "
        "только там и никогда на чужой земле; без угодий не охотятся вовсе."),
    "status.hearthholm.hunting_roam": ("Tracking game in the hunting grounds", "Выслеживает дичь в угодьях"),
    "status.hearthholm.hunting_no_grounds": ("No hunting grounds: set a hunting sign and draw them",
                                             "Нет угодий: поставь охотничий знак и нарисуй их"),
}
