"""W3 texts (Claude): special ballista bolts, the ballista tower, parry and the whirlwind. Imported by gen_lang.py
(T.update(w3_texts.TEXTS)). Present tense only, no gendered past-tense verbs."""

TEXTS = {
    "lab.hearthholm.tech.special_bolts": ("Special bolts", "Особые болты"),
    "lab.hearthholm.tech.special_bolts.desc": (
        "Incendiary, explosive and chain bolts for the ballista (made at a workbench; archers fletch them too). "
        "The flames and the blast hurt only foes and spare the town.",
        "Зажигательные, разрывные и цепные болты для баллисты (крафт на верстаке, лучники мастерят их сами). "
        "Огонь и взрыв бьют только врагов и не трогают постройки."),
    "lab.hearthholm.tech.ballista_tower": ("Ballista tower", "Башня баллисты"),
    "lab.hearthholm.tech.ballista_tower.desc": (
        "Opens the plan of a low stone tower with a ballista mount on its open deck. On the mount the ballista aims "
        "steeply down and sees foes at the tower's foot. The builder needs a ballista for it.",
        "Открывает чертёж низкой каменной башни со станком для баллисты на открытой площадке. На станке баллиста "
        "наклоняется круто вниз и видит врагов у подножия. Строителю для неё нужна баллиста."),
    "lab.hearthholm.tech.parry": ("Parry", "Парирование"),
    "lab.hearthholm.tech.parry.desc": (
        "With a blade in each hand, the use key right as a blow lands turns it aside: no damage, the attacker is "
        "stunned and your next strike hits 1.5x harder. With a shard sword: sneak + use. Settlers parry by chance.",
        "С клинком в каждой руке ПКМ в момент удара отбивает его: урона нет, враг оглушён, а следующий удар "
        "сильнее в 1,5 раза. С осколковым мечом — Shift+ПКМ. Жители парируют с некоторым шансом."),
    "lab.hearthholm.tech.whirlwind": ("Blade whirlwind", "Вихрь клинков"),
    "lab.hearthholm.tech.whirlwind.desc": (
        "Sneak + attack with both hands charged: both blades cut every foe around and both charges are spent. "
        "Surrounded settlers spin too.",
        "Shift+ЛКМ, когда обе руки заряжены: оба клинка рубят всех врагов вокруг, заряд обеих рук тратится. "
        "Окружённые жители тоже крутят вихрь."),
    "item.hearthholm.incendiary_bolt": ("Incendiary bolt", "Зажигательный болт"),
    "item.hearthholm.explosive_bolt": ("Explosive bolt", "Разрывной болт"),
    "item.hearthholm.chain_bolt": ("Chain bolt", "Цепной болт"),
    "block.hearthholm.ballista_mount": ("Ballista mount", "Станок баллисты"),
    "blueprint.hearthholm.ballista_tower": ("Ballista tower", "Башня баллисты"),
    "gui.hearthholm.research_requirement": ("the research \"%s\"", "исследование «%s»"),
    "message.hearthholm.bolts_need_research": ("Special bolts need the research \"Special bolts\" — firing an arrow",
                                               "Для особых болтов нужно исследование «Особые болты» — летит обычная стрела"),
    "message.hearthholm.parried": ("Parried! The next strike is a riposte", "Парировано! Следующий удар — ответный"),
    "status.hearthholm.fetching_bolts": ("Fetching ballista bolts", "Берёт болты со склада"),
    "status.hearthholm.fetching_bolt_parts": ("Fetching bolt materials", "Берёт материалы для болтов"),
    "status.hearthholm.fletching_bolts": ("Fletching bolts (%s/%s)", "Мастерит болты (%s/%s)"),
    "status.hearthholm.rearming_ballista": ("Setting a new ballista on the tower", "Ставит новую баллисту на башню"),
}
