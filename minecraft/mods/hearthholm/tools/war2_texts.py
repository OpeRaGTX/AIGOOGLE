"""WAR2 texts (Claude): the march - campaign banner, HUD line, map markers, recall, march statuses and bubbles.
Imported by gen_lang.py after war1 (T.update(war2_texts.TEXTS)); the bubble pools go into bubbles.B.
Present tense only, no gendered past-tense verbs in Russian."""

TEXTS = {
    "item.hearthholm.campaign_banner": ("Campaign Banner", "Знамя похода"),
    "item.hearthholm.campaign_banner.desc": (
        "Leads your army: use on a block - rally point, on a creature - attack it, in the air - march on.",
        "Ведёт ваше войско: на блок - точка сбора, на существо - атаковать, в воздух - идти дальше к цели."),
    "item.hearthholm.campaign_banner.desc2": (
        "Sneak + use in the air: next formation. Recall: at the war table.",
        "Присесть + в воздух: следующий строй. Отозвать войско: у стола войны."),
    "message.hearthholm.war_banner_none": ("You have no army on a campaign.", "У вас нет войска в походе."),
    "message.hearthholm.war_banner_help": (
        "Banner: block - rally point, creature - attack, sneak - formation.",
        "Знамя: блок - точка сбора, существо - атака, присесть - строй."),
    "message.hearthholm.war_banner_form": ("Formation: %s", "Строй: %s"),
    "message.hearthholm.war_banner_on": ("The army marches on to %s.", "Войско идёт дальше на %s."),
    "message.hearthholm.war_banner_rally": ("Rally point: %s %s %s.", "Точка сбора: %s %s %s."),
    "message.hearthholm.war_banner_attack": ("%s soldiers attack: %s.", "Воинов в атаке: %s. Цель: %s."),
    "message.hearthholm.war_banner_no_attack": (
        "Nobody can attack: the soldiers are far away, or the target is a person.",
        "Атаковать некому: воины далеко, или цель - человек."),
    "war.hearthholm.form.column": ("column", "колонна"),
    "war.hearthholm.form.line": ("line", "шеренга"),
    "war.hearthholm.form.wedge": ("wedge", "клин"),

    "message.hearthholm.war_arrived": (
        "The army of %1$s reaches %2$s: %3$s soldiers at the walls!",
        "Войско города %1$s у стен города %2$s: воинов %3$s!"),
    "message.hearthholm.war_army_lost": (
        "The campaign of %1$s against %2$s ends: the whole army falls.",
        "Поход %1$s на %2$s окончен: войско погибает целиком."),
    "message.hearthholm.war_home": ("The army is home: %s soldiers back from %s.", "Войско дома: вернулось воинов - %s, поход на %s окончен."),
    "message.hearthholm.war_recalled": ("The army turns home from %s.", "Войско поворачивает домой от %s."),

    "gui.hearthholm.war_recall": ("Recall", "Отозвать"),
    "gui.hearthholm.war_hud.enemy": ("⚔ %s marches on you: %s · %s · %s m %s", "⚔ %s идёт на вас: %s · %s · %s м, %s"),
    "gui.hearthholm.war_hud.assault_enemy": ("⚔ %s storms your town: %s · %s · %s m %s", "⚔ %s штурмует ваш город: %s · %s · %s м, %s"),
    "gui.hearthholm.war_hud.march": ("⚑ Campaign on %s: %s soldiers · %s", "⚑ Поход на %s: воинов %s · %s"),
    "gui.hearthholm.war_hud.assault": ("⚑ Assault on %s: %s soldiers · %s", "⚑ Штурм: %s, воинов %s · %s"),
    "gui.hearthholm.war_hud.return": ("⚑ Back from %s: %s soldiers · %s", "⚑ Домой от %s: воинов %s · %s"),
    "gui.hearthholm.dir.n": ("north", "север"),
    "gui.hearthholm.dir.ne": ("north-east", "северо-восток"),
    "gui.hearthholm.dir.e": ("east", "восток"),
    "gui.hearthholm.dir.se": ("south-east", "юго-восток"),
    "gui.hearthholm.dir.s": ("south", "юг"),
    "gui.hearthholm.dir.sw": ("south-west", "юго-запад"),
    "gui.hearthholm.dir.w": ("west", "запад"),
    "gui.hearthholm.dir.nw": ("north-west", "северо-запад"),

    "status.hearthholm.war_march": ("On a campaign", "В походе"),
    "status.hearthholm.war_return": ("Marching home", "Идёт домой из похода"),
    "status.hearthholm.war_assault": ("Storming", "На штурме"),
}

BUBBLES = {
    "war_march": [("Left, right, left, right!", "Левой, правой, левой, правой!"), ("How far is it still?", "Далеко ещё?"),
                  ("Keep in step, lads!", "Шаг держать!"), ("For %1$s!", "За %1$s!"), ("My boots are full of dust.", "Сапоги полны пыли.")],
    "war_return": [("Home, at last.", "Домой, наконец-то."), ("I can almost smell the bread.", "Уже чую запах хлеба."),
                   ("What a march.", "Ну и поход."), ("Back to %1$s!", "Назад в %1$s!")],
}
