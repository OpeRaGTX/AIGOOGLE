"""W8 texts (Claude): the Samurai nation, its raids, the ninja gear and the rare materials.
Imported by gen_lang.py (T.update(w8_texts.TEXTS)). Present tense only, no gendered past-tense verbs.
Placeholders as in the Ashborn raid texts: *_warning %1$s direction %2$s seconds; *_start %s direction;
raid_won_samurai %1$s fallen %2$s renown %3$s marks; bossbar %s left; chronicle won %s fallen, lost %s casualties."""

TEXTS = {
    "entity.hearthholm.samurai": ("Samurai", "Самурай"),
    "entity.hearthholm.ninja": ("Ninja", "Ниндзя"),
    "entity.hearthholm.shadow_clone": ("Shadow clone", "Теневой клон"),
    "item.hearthholm.samurai_spawn_egg": ("Samurai Spawn Egg", "Яйцо призыва самурая"),
    "item.hearthholm.ninja_spawn_egg": ("Ninja Spawn Egg", "Яйцо призыва ниндзя"),
    "item.hearthholm.ninja_mask": ("Ninja mask", "Маска ниндзя"),
    "item.hearthholm.ninja_mask.desc": ("On hit: step behind the foe, facing its back (every 20 s)",
                                        "При ударе: прыжок за спину врага, прицел точно на спину (раз в 20 с)"),
    "item.hearthholm.ninja_suit": ("Ninja suit", "Костюм ниндзя"),
    "item.hearthholm.ninja_suit.desc": ("On hit: two shadow clones join the fight - 5 hearts, weak blows, they confuse (every 30 s)",
                                        "При ударе: два теневых клона — 5 сердец, слабый удар, сбивают врага с толку (раз в 30 с)"),
    "item.hearthholm.tamahagane": ("Tamahagane", "Тамахаганэ"),
    "item.hearthholm.shadow_silk": ("Shadow silk", "Теневой шёлк"),
    "message.hearthholm.samurai_war": (
        "The samurai learn that someone stole their secret sword art. They feel the threat and swear to destroy the "
        "town! Expect their raids every ten days.",
        "Самураи узнают, что кто-то похитил их тайное искусство меча. Почуяв угрозу, они клянутся уничтожить "
        "поселение! Жди их набегов раз в десять дней."),
    "chronicle.hearthholm.samurai_war": ("The samurai swear to destroy the town for the stolen sword art.",
                                         "Самураи клянутся уничтожить поселение за похищенное искусство меча."),
    "message.hearthholm.samurai_trophy": (
        "The samurai are beaten back! The engineer studies the gear they leave behind - a new research branch soon.",
        "Самураи отбиты! Инженер изучает брошенное ими снаряжение — скоро новая ветка исследований."),
    "message.hearthholm.raid_warning_samurai": ("War drums from the %s - a samurai party! They strike in %s seconds. The alarm is ringing.",
                                                "Боевые барабаны с %s — отряд самураев! Нападут через %s секунд. Бьёт колокол тревоги."),
    "message.hearthholm.raid_start_samurai": ("The samurai attack from the %s! Beware of their dashes.",
                                              "Самураи атакуют с %s! Берегись их рывков."),
    "message.hearthholm.raid_won_samurai": ("The samurai are beaten! %s fell. +%s renown, %s hearth marks to the warehouse.",
                                            "Самураи разбиты! Пало врагов: %s. +%s славы, %s марок на склад."),
    "message.hearthholm.raid_retreat_samurai": ("The samurai withdraw in silence. They will be back.",
                                                "Самураи молча уходят. Они ещё вернутся."),
    "bossbar.hearthholm.raid_samurai": ("Samurai raid: %s left", "Набег самураев: осталось %s"),
    "chronicle.hearthholm.raid_won_samurai": ("A samurai raid is repelled! Enemies defeated: %s.",
                                              "Набег самураев отбит! Повержено врагов: %s."),
    "chronicle.hearthholm.raid_lost_samurai": ("The samurai withdraw. Village casualties: %s.",
                                               "Самураи отступают. Потери деревни: %s."),
}
