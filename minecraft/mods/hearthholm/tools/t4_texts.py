"""Wave T4 texts by Claude: the harbour (pier blueprint, mooring post), fishing boats, the trading ship and the sea
expeditions. Imported by gen_lang.py (T.update(t4_texts.TEXTS)). No gendered past-tense verbs.

Placeholders:
- message harbor_done %1$s = boats, %2$s = days between ships;
  harbor_no_water %1$s = water columns, %2$s = needed, %3$s = deep columns, %4$s = needed;
  harbor_other_post %1$s %2$s %3$s = x y z of the working post; harbor_status_ok %1$s = boats at sea, %2$s = boats;
  harbor_ship_in %1$s = days; harbor_status_no %1$s/%2$s = pier blocks have/need, %3$s/%4$s = water, %5$s/%6$s = deep water.
- status sea_back %1$s = fish caught.
"""

TEXTS = {
    "block.hearthholm.harbor_post": ("Mooring Post", "Причальная тумба"),
    "blueprint.hearthholm.harbor": ("Pier", "Пристань"),
    "blueprint.hearthholm.harbor.desc": (
        "A wooden pier with a mooring post, built from the shore out over the water. With open water around it, fishers "
        "sail out in boats, a trading ship calls and sea expeditions open.",
        "Деревянная пристань с причальной тумбой, строится с берега на воду. Если вокруг открытая вода, рыбаки выходят "
        "в море на лодках, приходит торговый корабль и открываются морские экспедиции."),

    "message.hearthholm.harbor_done": (
        "The pier is ready! Fishers sail out in %1$s boats, and a trading ship calls every %2$s days.",
        "Пристань готова! Рыбаки выходят в море на %1$s лодках, а торговый корабль приходит раз в %2$s дн."),
    "message.hearthholm.harbor_lost": (
        "The pier no longer stands: the boats stay ashore.",
        "Пристани больше нет: лодки остаются на берегу."),
    "message.hearthholm.harbor_no_water": (
        "The pier stands, but there is too little open water around the mooring post: %1$s of %2$s water blocks, "
        "%3$s of %4$s deep. Build it on a lake, a wide river or the sea.",
        "Пристань построена, но у причальной тумбы мало открытой воды: %1$s из %2$s клеток, глубоких — %3$s из %4$s. "
        "Ставьте её на озере, широкой реке или у моря."),
    "message.hearthholm.harbor_outside": (
        "The mooring post works only inside your town.",
        "Причальная тумба работает только внутри вашего города."),
    "message.hearthholm.harbor_other_post": (
        "The town already has a working pier: its mooring post is at %1$s %2$s %3$s.",
        "В городе уже есть пристань: её тумба стоит на %1$s %2$s %3$s."),
    "message.hearthholm.harbor_status_ok": (
        "Pier: works. Boats at sea: %1$s of %2$s.",
        "Пристань работает. Лодок в море: %1$s из %2$s."),
    "message.hearthholm.harbor_ship_here": (
        "The trading ship is moored at the pier: talk to the sea merchant.",
        "У пристани стоит торговый корабль: поговорите с морским купцом."),
    "message.hearthholm.harbor_ship_in": (
        "Next trading ship: in %1$s days.",
        "Следующий торговый корабль: через %1$s дн."),
    "message.hearthholm.harbor_status_no": (
        "Pier: does not work yet. Pier blocks: %1$s of %2$s, open water: %3$s of %4$s, deep water: %5$s of %6$s.",
        "Пристань пока не работает. Блоков пристани: %1$s из %2$s, открытой воды: %3$s из %4$s, глубокой: %5$s из %6$s."),
    "message.hearthholm.ship_arrived": (
        "A trading ship is moored at the pier! The sea merchant brings goods from over the sea and stays for a day.",
        "К пристани причалил торговый корабль! Морской купец с заморскими товарами простоит день."),
    "message.hearthholm.ship_left": (
        "The trading ship sails away.",
        "Торговый корабль уходит в море."),

    "trade.hearthholm.ship_title": ("Trading ship", "Торговый корабль"),

    "status.hearthholm.sea_to_pier": ("Going to the boat", "Идёт к лодке"),
    "status.hearthholm.sea_fishing": ("Fishing out at sea in a boat", "Рыбачит в море на лодке"),
    "status.hearthholm.sea_back": ("Sea catch: %1$s fish", "Улов с моря: рыбы — %1$s"),

    "chronicle.hearthholm.harbor_built": (
        "The town built a pier: the first boats went out to sea.",
        "Город построил пристань: в море вышли первые лодки."),
    "chronicle.hearthholm.harbor_first_ship": (
        "The first trading ship moored at the pier.",
        "К пристани причалил первый торговый корабль."),

    "expedition.hearthholm.dest.pearl_shoals": ("Pearl Shoals", "Жемчужные отмели"),
    "expedition.hearthholm.dest.pearl_shoals.desc": (
        "Shallow reefs a day's sail away: rich fishing and shells, with sharp rocks and the odd drowned.",
        "Мелкие рифы в дне пути под парусом: богатый лов и раковины, но острые камни и утопленники."),
    "expedition.hearthholm.dest.pearl_shoals.loot": ("Fish, prismarine, shells, emeralds", "Рыба, призмарин, раковины, изумруды"),
    "expedition.hearthholm.dest.shipwreck": ("Broken Galleon", "Разбитый галеон"),
    "expedition.hearthholm.dest.shipwreck.desc": (
        "A galleon wrecked on the rocks. Its holds still keep a cargo, if the hull holds while you dive.",
        "Галеон, разбитый о скалы. В трюмах ещё лежит груз, если корпус выдержит, пока ныряете."),
    "expedition.hearthholm.dest.shipwreck.loot": ("Gold, iron, maps, Heart of the Sea", "Золото, железо, карты, Сердце моря"),
    "expedition.hearthholm.dest.smugglers_isle": ("Smugglers' Isle", "Остров контрабандистов"),
    "expedition.hearthholm.dest.smugglers_isle.desc": (
        "A rocky island where smugglers hide their goods. They guard it well and do not share.",
        "Скалистый остров, где контрабандисты прячут товар. Охраняют его хорошо и делиться не любят."),
    "expedition.hearthholm.dest.smugglers_isle.loot": ("Gold, diamonds, spices, spyglass", "Золото, алмазы, пряности, подзорная труба"),
}
