"""R6 texts by Claude: the miner's stone golem and the guard's iron traps. Imported by gen_lang.py (T.update(r6_texts.TEXTS)).
No gendered past-tense verbs, no "(а)" forms."""

TEXTS = {
    "entity.hearthholm.stone_golem": ("Stone Golem", "Каменный голем"),
    "item.hearthholm.stone_golem_spawn_egg": ("Stone Golem Spawn Egg", "Яйцо призыва каменного голема"),
    "item.hearthholm.golem_heart": ("Golem Heart", "Сердце голема"),
    "item.hearthholm.golem_heart.tip": (
        "Use on a miner: a stone golem rises beside him. It follows the miner, fights for him and carries his load to the warehouse.",
        "Используйте на шахтёре: рядом поднимется каменный голем. Он ходит за шахтёром, дерётся за него и носит его добычу на склад."),
    "block.hearthholm.iron_trap": ("Iron Trap", "Железный капкан"),
    "block.hearthholm.iron_trap.tip": (
        "Catches hostile mobs only: the caught mob cannot move or strike and slowly bleeds. Guards set traps where monsters roam.",
        "Ловит только враждебных мобов: пойманный не может ни двигаться, ни бить и понемногу истекает кровью. Стражники ставят капканы там, где бродят монстры."),
    "effect.hearthholm.ensnared": ("Ensnared", "В капкане"),

    "message.hearthholm.golem_made": ("A stone golem rises beside %s.", "Рядом с шахтёром %s поднимается каменный голем."),
    "message.hearthholm.golem_not_miner": ("%s is not a miner: the golem heart answers only a miner.",
                                           "%s — не шахтёр: сердце голема откликается только шахтёру."),
    "message.hearthholm.golem_has_one": ("%s already has a stone golem.", "У шахтёра %s уже есть каменный голем."),
    "message.hearthholm.golem_crumbled": ("The stone golem of %s crumbles into a heap. A smith can set it up again with iron and stone.",
                                          "Каменный голем шахтёра %s рассыпается грудой камней. Кузнец поднимет его железом и камнем."),
    "message.hearthholm.golem_info": ("Golem of %s: load %s/%s slots, strength %s/%s. Shift+click opens the basket.",
                                      "Голем шахтёра %s: груз %s/%s ячеек, прочность %s/%s. Shift+ПКМ открывает корзину."),
    "message.hearthholm.golem_info_dormant": ("Golem of %s lies crumbled (%s/%s slots, strength %s/%s). Iron ingots or stone mend it.",
                                              "Голем шахтёра %s лежит грудой (%s/%s ячеек, прочность %s/%s). Его чинят железные слитки и камень."),

    "status.hearthholm.loading_golem": ("Loading the golem", "Грузит добычу в голема"),
    "status.hearthholm.waiting_golem": ("Waiting for the golem", "Ждёт голема"),
    "status.hearthholm.fetching_golem_repair": ("Fetching iron and stone for the golem", "Несёт железо и камень для голема"),
    "status.hearthholm.repairing_golem": ("Mending the stone golem", "Чинит каменного голема"),
    "status.hearthholm.resetting_trap": ("Setting a sprung trap again", "Заново взводит капкан"),
    "status.hearthholm.moving_trap": ("Picking up a trap to move it", "Забирает капкан, чтобы переставить"),
    "status.hearthholm.fetching_traps": ("Fetching traps", "Берёт капканы"),
    "status.hearthholm.setting_trap": ("Setting a trap", "Ставит капкан"),
}
