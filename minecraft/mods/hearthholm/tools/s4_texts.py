"""Wave S4 texts by Claude: the town council takes on defence, trade and events (guard posts, militia, caravan trade,
feasts, expeditions). Imported by gen_lang.py (T.update(s4_texts.TEXTS)). Gemini: do not rewrite these; add extra keys
in gen_lang.py. No gendered past-tense verbs.

Placeholders: guard_post %1$s = resident; militia_call %1$s = how many called up; militia_release %1$s = how many went back;
trade_sold / trade_bought %1$s = goods list ("16 x Wheat, 32 x Cobblestone"), %2$s = marks; trade_more = list tail;
feast %1$s = food spent; expedition %1$s = destination, %2$s = party size, %3$s = success chance (number);
trade_budget %1$s = marks per visit; status militia - no placeholders.
"""

TEXTS = {
    # areas
    "council.hearthholm.area.defense": ("Defence", "Оборона"),
    "council.hearthholm.area.defense.short": ("fills empty guard posts, arms a militia in a big raid", "ставит стражу на пустые посты, в большой набег созывает ополчение"),
    "council.hearthholm.area.defense.tip": ("An empty guard post gets a guard from the residents without work. When raiders far outnumber the fighters, the council hands out swords and axes from the warehouse and calls up to 4 able residents to arms. Once the raid is over, everyone goes back to their own trade and the weapons go back to the warehouse.",
                                             "На пустой пост стражи совет ставит кого-то из жителей без работы. Если налётчиков намного больше, чем бойцов, совет раздаёт мечи и топоры со склада и созывает до 4 крепких жителей. Когда набег кончится, каждый вернётся к своему делу, а оружие — на склад."),
    "council.hearthholm.area.trade": ("Trade", "Торговля"),
    "council.hearthholm.area.trade.short": ("sells surplus to the caravan, buys what is missing", "продаёт каравану излишки, покупает недостающее"),
    "council.hearthholm.area.trade.tip": ("Once per caravan visit the council sells what the warehouse has in plenty and buys food when the town is short of it, plus missing spare tools and torches. It pays only with marks from the warehouse, never spends more than the budget below and always keeps 20 marks in reserve. Valuables, building materials during construction and your own pockets are left alone.",
                                           "Раз за приезд каравана совет продаёт то, чего на складе с избытком, и покупает еду, если её не хватает, а также недостающие запасные инструменты и факелы. Платит только марками со склада, тратит не больше бюджета ниже и всегда оставляет 20 марок про запас. Ценности, стройматериалы во время стройки и ваши карманы совет не трогает."),
    "council.hearthholm.area.events": ("Events", "События"),
    "council.hearthholm.area.events.short": ("holds a feast when spirits are low, sends idle hands on expeditions", "устраивает праздник, когда люди приуныли, отправляет свободных в экспедиции"),
    "council.hearthholm.area.events.tip": ("When the town is gloomy and the warehouse holds plenty of food, the council holds a feast (not more often than every 3 days). When there is no work for several residents and an expedition table stands in town, the council sends them on the safest expedition - only if the chance of success is at least 85%. One expedition slot always stays yours.",
                                            "Когда в городе уныние, а еды на складе вдоволь, совет устраивает праздник (не чаще раза в 3 дня). Когда нескольким жителям нет работы, а в городе стоит стол экспедиций, совет отправляет их в самую надёжную экспедицию — только если шанс успеха не меньше 85%. Одно место для экспедиции всегда остаётся за вами."),

    # decrees
    "council.hearthholm.guard_post": ("%1$s takes up an empty guard post", "%1$s заступает на пустой пост стражи"),
    "council.hearthholm.militia_call": ("Too many raiders! The council hands out weapons from the warehouse: %1$s residents take up arms", "Налётчиков слишком много! Совет раздаёт оружие со склада и созывает ополчение (человек: %1$s)"),
    "council.hearthholm.militia_release": ("The raid is over: %1$s militia members return to their own work, the weapons go back to the warehouse", "Набег окончен: ополченцы (%1$s) возвращаются к своим делам, оружие — на склад"),
    "council.hearthholm.trade_sold": ("Sold to the caravan: %1$s for %2$s marks", "Продано каравану: %1$s (выручка, марок: %2$s)"),
    "council.hearthholm.trade_bought": ("Bought from the caravan: %1$s for %2$s marks", "Куплено у каравана: %1$s (потрачено марок: %2$s)"),
    "council.hearthholm.trade_more": ("%1$s and more", "%1$s и другое"),
    "council.hearthholm.feast": ("The town is gloomy, but the warehouse is full: the council holds a feast (%1$s food on the tables)", "В городе уныние, а склад полон: совет устраивает праздник (на столы ушло еды: %1$s)"),
    "council.hearthholm.expedition": ("There is no work for everyone: the council sends an expedition - %1$s, %2$s residents, chance of success %3$s%%", "Работы на всех не хватает: совет отправляет экспедицию — %1$s, жителей: %2$s, шанс успеха %3$s%%"),

    # caravan budget button
    "council.hearthholm.trade_budget": ("Caravan budget: %1$s marks", "Бюджет на караван: %1$s марок"),
    "council.hearthholm.trade_budget_off": ("Caravan budget: the council buys nothing", "Бюджет на караван: совет ничего не покупает"),
    "council.hearthholm.trade_budget.tip": ("How many marks from the warehouse the council may spend per caravan visit. Click to change. The council always keeps 20 marks in reserve.",
                                            "Сколько марок со склада совет может потратить за один приезд каравана. Нажмите, чтобы изменить. 20 марок совет всегда оставляет про запас."),

    # settler status and mood
    "status.hearthholm.militia": ("In the militia: defending the town", "В ополчении: защищает город"),
    "thought.hearthholm.militia_served": ("Defended the town with a weapon in hand (+4)", "Отстоял город с оружием в руках (+4)"),
}
