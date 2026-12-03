"""Wave R1 texts by Claude: «Crafts» - the smith's ore furnaces, the lumberjack's charcoal, the carpenter-tanner, archer arrows.
Imported by gen_lang.py (T.update(r1_texts.TEXTS)). No gendered past-tense verbs.

Placeholders: kiln_fetch / kiln_load / kiln_collect / kiln_pit %1$s = item; kiln_pit_progress %1$s = result item, %2$s done, %3$s total;
fletching %1$s done, %2$s total sets.
"""

TEXTS = {
    # ---- furnaces (smith ore, lumberjack charcoal) -----------------------------------------------------------
    "status.hearthholm.kiln_fetch": ("Fetching %s for the furnace", "Несёт к печи: %s"),
    "status.hearthholm.kiln_load": ("Loading the furnace: %s", "Загружает печь: %s"),
    "status.hearthholm.kiln_collect": ("Taking %s out of the furnace", "Забирает из печи: %s"),
    "status.hearthholm.kiln_pit": ("Firing %s without a furnace", "Обжигает без печи: %s"),
    "status.hearthholm.kiln_pit_progress": ("Firing: %s (%s/%s)", "Обжиг: %s (%s/%s)"),
    "status.hearthholm.kiln_no_fuel": ("No fuel for the furnace", "Нет топлива для печи"),
    "option.hearthholm.log_limit": ("Logs kept (stacks)", "Держать брёвен (стаков)"),
    "option.hearthholm.log_limit.tip": (
        "How many stacks of logs stay in the warehouse. The lumberjack burns the rest into charcoal in a furnace near the "
        "stake (or slowly in a pit by the stake), using spare saplings first, then spare sticks, then logs as fuel. 0 - off.",
        "Сколько стаков брёвен остаётся на складе. Остальное лесоруб пережигает в древесный уголь в печи у колышка (без печи - "
        "медленно в яме у колышка). Топит сначала лишними саженцами, потом лишними палками, потом брёвнами. 0 - не жечь."),

    # ---- archer -------------------------------------------------------------------------------------------------
    "status.hearthholm.fletching": ("Fletching arrows (%s/%s)", "Мастерит стрелы (%s/%s)"),
    "status.hearthholm.fetching_fletching": ("Fetching flint, sticks and feathers", "Берёт кремень, палки и перья"),
}
