"""Wave T1 texts by Claude: named mobs are left alone until they hit a resident; the town hall territory map with closed
places (beds, council building, chests, walking). Imported by gen_lang.py (T.update(t1_texts.TEXTS)). Gemini: do not
rewrite these; add extra keys in gen_lang.py. No gendered past-tense verbs.

Placeholders: territory_summary %1$s = beds that count, %2$s = beds in closed places, %3$s = closed cells;
territory_title %1$s = settlement name; message territory_saved %1$s = beds in use, %2$s = beds in closed places.
"""

TEXTS = {
    # town hall Overview button and map screen
    "gui.hearthholm.territory_map": ("Territory map", "Карта территории"),
    "gui.hearthholm.territory_map.tip": ("Mark the places residents must leave alone: your own house, a farm, a private store.",
                                         "Отметьте места, которые жители не должны трогать: ваш дом, ферму, личный склад."),
    "gui.hearthholm.territory_title": ("Territory of %1$s", "Территория: %1$s"),
    "gui.hearthholm.territory_help": ("Red places are closed. There the beds do not count, the council does not build, the chests are not the warehouse, and residents do not walk in (fighters still chase enemies there). Paint with the brush or a rectangle, erase with the eraser.",
                                      "Красным отмечены закрытые места. Там кровати не считаются, совет не строит, сундуки не считаются складом, а жители туда не заходят (бойцы всё равно догоняют там врагов). Закрашивайте кистью или прямоугольником, стирайте ластиком."),
    "gui.hearthholm.territory_summary": ("Beds in use: %1$s, in closed places: %2$s; closed cells: %3$s",
                                         "Кроватей в счёт: %1$s, в закрытых местах: %2$s; закрыто клеток: %3$s"),
    "gui.hearthholm.territory_clear": ("Open everything", "Открыть всё"),
    "gui.hearthholm.territory_clear_confirm": ("Open all closed places? Click again to confirm.", "Открыть все закрытые места? Нажмите ещё раз, чтобы подтвердить."),
    "gui.hearthholm.territory_outside": ("Beyond the territory: takes effect once the town grows this far",
                                         "За границей территории: начнёт действовать, когда город дорастёт сюда"),
    "gui.hearthholm.territory_legend_bed": ("bed in use", "кровать в счёт"),
    "gui.hearthholm.territory_legend_bed_closed": ("bed in a closed place", "кровать в закрытом месте"),
    "gui.hearthholm.territory_legend_chest": ("warehouse chest", "сундук склада"),
    "gui.hearthholm.territory_legend_hall": ("town hall", "ратуша"),

    # work site screen
    "gui.hearthholm.territory_closed_site": ("This work site stands in a closed place: nobody comes to work here. Open the place on the town hall territory map.",
                                             "Эта рабочая площадка стоит в закрытом месте: сюда никто не придёт работать. Откройте место на карте территории в ратуше."),

    # chat replies
    "message.hearthholm.territory_far": ("Come closer to the town hall to edit the territory map.", "Подойдите ближе к ратуше, чтобы править карту территории."),
    "message.hearthholm.territory_saved": ("Territory map saved: beds in use %1$s, in closed places %2$s.", "Карта территории сохранена: кроватей в счёт %1$s, в закрытых местах %2$s."),
}
