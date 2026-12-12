"""WAR3 texts (Claude): the assault - retreat, loot, broken doors and repairs, the rules of a town under assault,
the war cart. Imported by gen_lang.py after war2 (T.update(war3_texts.TEXTS)); bubble pools go into bubbles.B.
Present tense only, no gendered past-tense verbs in Russian."""

TEXTS = {
    "entity.hearthholm.war_cart": ("War Cart", "Обозная повозка"),
    "item.hearthholm.war_cart": ("War Cart", "Обозная повозка"),
    "item.hearthholm.war_cart.desc": (
        "A covered cart with a mule. Keep it in the warehouse: the army takes it along for 27 more slots of loot.",
        "Повозка под тентом с мулом. Держите на складе: войско берёт её в поход - ещё 27 мест для добычи."),
    "gui.hearthholm.war_cart_on": ("Cart ✔", "Обоз ✔"),
    "gui.hearthholm.war_cart_off": ("Cart: %s", "Обоз: %s"),
    "message.hearthholm.war_def_retreat": (
        "The defenders of %2$s give up: the army of %1$s loots the town!",
        "Защитники города %2$s отступают: войско %1$s грабит город!"),
    "message.hearthholm.war_no_defenders": (
        "%2$s has no fighters at home: the army of %1$s loots the town!",
        "В городе %2$s нет воинов: войско %1$s грабит город!"),
    "message.hearthholm.war_retreat_att": (
        "The army of %1$s loses too many soldiers at %2$s and retreats.",
        "Войско %1$s теряет слишком много воинов у стен %2$s и отступает."),
    "message.hearthholm.war_retreat_time": (
        "The army of %1$s cannot take %2$s and turns home.",
        "Войско %1$s не может взять %2$s и поворачивает домой."),
    "message.hearthholm.war_looted": (
        "The army of %1$s carries off the loot of %2$s. Bring it home to win the raid!",
        "Войско %1$s уносит добычу из %2$s. Довезите её домой, чтобы набег засчитали!"),
    "message.hearthholm.war_no_break": (
        "The town is under assault: only doors, gates and palisade can be broken.",
        "Город в осаде: ломать можно только двери, ворота и частокол."),
    "message.hearthholm.war_no_place": (
        "The town is under assault: only ladders can be placed.",
        "Город в осаде: ставить можно только лестницы."),
    "message.hearthholm.war_repaired": (
        "The builders put back every door and wall broken in the assault.",
        "Строители восстанавливают все двери и стены после штурма."),
    "message.hearthholm.war_village_grudge": (
        "This village remembers your raid: no trade with you for now.",
        "Эта деревня помнит ваш набег: торговать с вами пока не будут."),
    "message.hearthholm.war_home_loot": (
        "The army is home with the loot: %s items go to the warehouse. The raid is a success!",
        "Войско дома с добычей: на склад уходит предметов - %s. Набег удаётся!"),
}

BUBBLES = {
    "war_repair": [("A new door, good as the old one.", "Новая дверь, не хуже старой."), ("Nail by nail.", "Гвоздь за гвоздём."),
                   ("They will not get in so easily again.", "Больше так легко не войдут."), ("Back in its place.", "На место.")],
}
