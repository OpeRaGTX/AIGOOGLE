"""Wave S1 texts by Claude: the town council (town hall tab, areas, decrees). Imported by gen_lang.py (T.update(s1_texts.TEXTS)).
Gemini: do not rewrite these; add any extra keys in gen_lang.py. Lines avoid gendered past-tense verbs, so any name fits.

Placeholders: council.hearthholm.stock %1$s = item, %2$s = count; work %1$s = resident, %2$s = profession; hire %1$s = newcomer,
%2$s = food paid; district %1$s = district name; area_on/area_off %1$s = area name; decree_line %1$s = day, %2$s = decree text;
announce %1$s = decree text.
"""

TEXTS = {
    "gui.hearthholm.tab.council": ("Council", "Совет"),
    "council.hearthholm.intro": ("The council runs the town on its own. Switch off what you want to do by hand.",
                                 "Совет ведёт город сам. Выключите то, что хотите делать вручную."),
    "council.hearthholm.mode_on": ("Council decides", "Решает совет"),
    "council.hearthholm.mode_off": ("By hand", "Вручную"),
    "council.hearthholm.decrees": ("Latest decrees", "Последние указы"),
    "council.hearthholm.no_decrees": ("No decrees yet - the council has not had to decide anything.", "Указов пока нет: совету ещё нечего было решать."),
    "council.hearthholm.decree_line": ("Day %1$s: %2$s", "День %1$s: %2$s"),
    "council.hearthholm.announce": ("Council: %1$s", "Совет: %1$s"),

    "council.hearthholm.area.supply": ("Supplies", "Запасы"),
    "council.hearthholm.area.supply.short": ("spare tools, torches, meals for all", "запасные инструменты, факелы, еда на всех"),
    "council.hearthholm.area.supply.tip": ("The council keeps stock norms in the warehouse: spare tools for every trade, torches, and three meals per resident. The workshops fill them like your orders; your own order for the same item always wins.",
                                           "Совет держит на складе нормы: запасные инструменты для каждого ремесла, факелы и по три порции еды на жителя. Мастерские пополняют их, как ваши заказы; ваш заказ на ту же вещь всегда главнее."),
    "council.hearthholm.area.work": ("Work", "Работа"),
    "council.hearthholm.area.work.short": ("the unemployed take free workplaces", "безработные занимают свободные места"),
    "council.hearthholm.area.work.tip": ("An unemployed resident takes a workplace nobody works at - a field, a forest, a mine, a workshop - the one that suits them best. Food jobs first when food is short. Guards and warriors are still yours to appoint.",
                                         "Безработный житель берётся за место, где никто не работает: поле, лес, шахта, мастерская — то, к чему у него больше таланта. Когда мало еды, сначала еда. Стражей и воинов по-прежнему назначаете вы."),
    "council.hearthholm.area.hire": ("Newcomers", "Новосёлы"),
    "council.hearthholm.area.hire.short": ("takes in settlers when there are beds and food", "принимает переселенцев, если есть кровати и еда"),
    "council.hearthholm.area.hire.tip": ("Once a day the council takes in a candidate from the Hire tab if there is a free bed, room under the resident cap and enough food left in the warehouse after paying.",
                                         "Раз в день совет принимает кандидата из вкладки «Найм», если есть свободная кровать, место под лимитом и после платы на складе остаётся запас еды."),
    "council.hearthholm.area.growth": ("Districts", "Кварталы"),
    "council.hearthholm.area.growth.short": ("founds a new district when the town is ready", "основывает новый квартал, когда город готов"),
    "council.hearthholm.area.growth.tip": ("As soon as every goal of the next district is met, the council founds it without waiting for you.",
                                           "Как только все цели следующего квартала выполнены, совет основывает его, не дожидаясь вас."),

    "council.hearthholm.area_on": ("%1$s: the council decides again", "%1$s: снова решает совет"),
    "council.hearthholm.area_off": ("%1$s: by hand from now on", "%1$s: теперь вручную"),
    "council.hearthholm.stock": ("keep in stock: %1$s, %2$s", "держать на складе: %1$s — %2$s шт."),
    "council.hearthholm.stock_changed": ("stock norm changed: %1$s, %2$s", "новая норма: %1$s — %2$s шт."),
    "council.hearthholm.work": ("%1$s takes up a trade: %2$s", "%1$s берётся за дело: %2$s"),
    "council.hearthholm.hire": ("a newcomer in town: %1$s (paid %2$s food)", "новосёл в городе — %1$s (плата: %2$s ед. еды)"),
    "council.hearthholm.district": ("a new district is founded: %1$s", "основан новый квартал — %1$s"),
}
