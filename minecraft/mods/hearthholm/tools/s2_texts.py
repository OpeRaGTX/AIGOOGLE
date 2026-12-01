"""Wave S2 texts by Claude: the town council builds (proposals, ghost plans, reasons). Imported by gen_lang.py
(T.update(s2_texts.TEXTS)). Gemini: do not rewrite these; add extra keys in gen_lang.py. No gendered past-tense verbs.

Placeholders: propose %1$s = building, %2$s = x, %3$s = z, %4$s = reason; start/cancelled/started %1$s = building;
no_plot/no_materials %1$s = building; proposal_line %1$s = building, %2$s = x, %3$s = z, %4$s = hours left.
"""

TEXTS = {
    "council.hearthholm.area.build": ("Building", "Стройка"),
    "council.hearthholm.area.build.short": ("plans houses and workshops the town needs", "закладывает дома и мастерские, которые нужны городу"),
    "council.hearthholm.area.build.tip": ("When the town runs out of beds, room in the warehouse or work for the unemployed, the council picks a plan and a flat free plot inside the territory, never on your buildings, fields or paths. A day before the work starts the plan stands as a ghost: cancel it or start it at once from this tab or the Construction Hammer's queue.",
                                          "Когда в городе кончаются кровати, место на складе или работа для безработных, совет выбирает чертёж и ровный свободный участок на территории, но никогда не на ваших постройках, полях и тропах. За день до начала работ план стоит призраком: его можно отменить или начать сразу — здесь или в очереди молота строителя."),

    # proposals and their fate
    "council.hearthholm.build_propose": ("plans %1$s at %2$s, %3$s (%4$s); work starts in a day", "закладывает: %1$s у %2$s, %3$s (%4$s); работы начнутся через день"),
    "council.hearthholm.build_start": ("work starts on %1$s", "начинаются работы: %1$s"),
    "council.hearthholm.build_started_now": ("%1$s: work starts at once, by your word", "%1$s: работы начинаются сразу, по вашему слову"),
    "council.hearthholm.build_cancelled": ("%1$s: the plan is cancelled; the council will not pick that plot again soon", "%1$s: план отменён; этот участок совет пока брать не будет"),
    "council.hearthholm.build_no_plot": ("%1$s is needed, but there is no flat free plot in the territory", "нужно здание «%1$s», но на территории нет ровного свободного участка"),
    "council.hearthholm.build_no_materials": ("%1$s is needed, but the warehouse lacks materials for it", "нужно здание «%1$s», но на складе не хватает материалов"),
    "council.hearthholm.build_no_builder": ("%1$s is needed, but the town has no builder", "нужно здание «%1$s», но в городе нет строителя"),

    # reasons (the %4$s of build_propose)
    "council.hearthholm.reason.beds": ("not enough beds", "не хватает кроватей"),
    "council.hearthholm.reason.storage": ("the warehouse is nearly full", "склад почти полон"),
    "council.hearthholm.reason.work": ("work for the unemployed", "работа для безработных"),
    "council.hearthholm.reason.leisure": ("somewhere to spend the evening", "где провести вечер"),

    # council tab: the pending proposal
    "council.hearthholm.proposal_line": ("Planned: %1$s at %2$s, %3$s - work starts in %4$s h", "Заложено: %1$s у %2$s, %3$s — начнут через %4$s ч"),
    "council.hearthholm.proposal_none": ("No plans waiting.", "Заложенных планов нет."),
    "council.hearthholm.build_now": ("Start now", "Начать сейчас"),
    "council.hearthholm.build_cancel": ("Cancel", "Отменить"),

    # construction queue: a council project is marked
    "gui.hearthholm.queue.council": ("council", "совет"),
    "gui.hearthholm.queue.council_tip": ("Planned by the town council. It waits a day as a ghost; you can start or remove it.",
                                         "Заложено советом. Сутки ждёт призраком; можно начать сразу или убрать."),
}
