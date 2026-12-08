"""W7 texts (Claude): the samurai blade. Imported by gen_lang.py (T.update(w7_texts.TEXTS)).
Present tense only, no gendered past-tense verbs. Placeholders: samurai_blade.desc %1$s blocks, %2$s seconds;
order.needs_research %s research name."""

TEXTS = {
    "item.hearthholm.samurai_blade": ("Samurai blade", "Клинок самурая"),
    "item.hearthholm.samurai_blade.desc": (
        "Use: dash %1$s blocks forward and cut every foe on the way (every %2$s s)",
        "ПКМ: рывок на %1$s блока вперёд, режет всех врагов на пути (раз в %2$s с)"),
    "lab.hearthholm.tech.samurai_blade": ("Samurai blade", "Клинок самурая"),
    "lab.hearthholm.tech.samurai_blade.desc": (
        "The smith learns to forge the samurai blade: faster strikes, far tougher than iron. The use key dashes 4 blocks "
        "forward and cuts every foe on the way (15 s). One in each hand works too. Forged only at the smithy: "
        "6 iron, 2 diamonds, 2 steel rods, 2 leather, 1 obsidian. Settlers with the blade dash at their foes.",
        "Кузнец учится ковать клинок самурая: бьёт быстрее и куда прочнее железа. ПКМ — рывок на 4 блока вперёд, "
        "режет всех врагов на пути (раз в 15 с). Можно взять в обе руки. Куётся только в кузнице: 6 железа, "
        "2 алмаза, 2 стальных стержня, 2 кожи, 1 обсидиан. Жители с клинком тоже делают рывки."),
    "order.hearthholm.needs_research": ("Needs the research \"%s\" (engineer's table)",
                                        "Нужно исследование «%s» (стол инженера)"),
}
