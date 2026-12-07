"""W1 texts (Claude): the scientist-engineer, the research table and its tree, the ballista, the searchlight and the crop
duster. Imported by gen_lang.py (T.update(w1_texts.TEXTS)). Present tense only, no gendered past-tense verbs."""

TECH = {
    "drafting": (("Drafting", "Чертёжное дело"),
                 ("The basis of engineering: rulers, compasses and the first drawings. Opens every branch of the tree.",
                  "Основа инженерии: линейки, циркули и первые чертежи. Открывает все ветки дерева.")),
    "ballista": (("Ballista", "Баллиста"),
                 ("A heavy bow on a turntable. An archer or crossbowman sits behind it and shoots bolts far beyond bow range.",
                  "Тяжёлый лук на поворотном столе. Лучник или арбалетчик садится за неё и бьёт болтами дальше любого лука.")),
    "lenses": (("Lenses", "Линзы"),
               ("Polished glass and amethyst lenses: the base of everything that shines and looks far.",
                "Шлифованное стекло и аметистовые линзы: основа всего, что светит и смотрит вдаль.")),
    "searchlight": (("Searchlight", "Прожектор-маяк"),
                    ("A lamp with a lens. Monsters do not spawn nearby, and at night they glow within a large circle.",
                     "Фонарь с линзой. Рядом не появляются монстры, а ночью их видно в большом круге.")),
    "engine": (("Coal engine", "Угольный мотор"),
               ("Pistons, a boiler and a propeller shaft: a motor that runs on coal. Needed for flight.",
                "Поршни, котёл и вал винта: мотор на угле. Нужен, чтобы подняться в небо.")),
    "plane": (("Crop duster", "Кукурузник"),
              ("A biplane for two with a cargo hold. Flies on coal. After this research the engineer can assemble it.",
               "Биплан на двоих с грузовым отсеком. Летает на угле. После исследования инженер сможет его собрать.")),
}

TEXTS = {}
for tid, ((en, ru), (den, dru)) in TECH.items():
    TEXTS["lab.hearthholm.tech." + tid] = (en, ru)
    TEXTS["lab.hearthholm.tech." + tid + ".desc"] = (den, dru)

LAB_MISSING = [
    ("Not enough materials for the drawing. The warehouse, please!", "Не хватает материалов для чертежа. На склад бы!"),
    ("Theory is ready, the iron is not.", "Теория готова, а железа нет."),
    ("A genius idea needs a genius amount of resources.", "Гениальной идее нужно гениальное количество ресурсов."),
    ("I count again... no, still short.", "Пересчитываю... нет, всё равно не хватает."),
    ("Bring what is missing and we fly!", "Принесите недостающее - и полетим!"),
]
for i, (en, ru) in enumerate(LAB_MISSING):
    TEXTS[f"bubble.hearthholm.lab_missing.{i}"] = (en, ru)

TEXTS.update({
    # profession, workshop, blocks, items, entities
    "profession.hearthholm.engineer": ("Engineer", "Учёный-инженер"),
    "profession.hearthholm.engineer.desc": ("Researches new machines at the research table and assembles them: ballistas, searchlights, the crop duster.",
                                            "Изучает новые машины за исследовательским столом и собирает их: баллисты, прожекторы, кукурузник."),
    "workshop.hearthholm.laboratory": ("Laboratory", "Лаборатория"),
    "block.hearthholm.research_table": ("Research Table", "Исследовательский стол"),
    "block.hearthholm.searchlight": ("Searchlight", "Прожектор-маяк"),
    "item.hearthholm.crop_duster": ("Crop Duster", "Кукурузник"),
    "item.hearthholm.ballista": ("Ballista", "Баллиста"),
    "entity.hearthholm.crop_duster": ("Crop Duster", "Кукурузник"),
    "entity.hearthholm.ballista": ("Ballista", "Баллиста"),
    # statuses
    "status.hearthholm.engineer_idle": ("Thinking over new drawings", "Обдумывает новые чертежи"),
    "status.hearthholm.lab_missing": ("Waiting for materials: %s %s/%s", "Ждёт материалы: %s %s/%s"),
    "status.hearthholm.lab_fetching": ("Fetching materials: %s", "Несёт материалы: %s"),
    "status.hearthholm.lab_research": ("Researching: %s (%s%%)", "Исследует: %s (%s%%)"),
    "status.hearthholm.lab_assemble": ("Building: %s (%s%%)", "Собирает: %s (%s%%)"),
    "status.hearthholm.manning_ballista": ("At the ballista", "За баллистой"),
    "status.hearthholm.to_ballista": ("Going to the ballista", "Идёт к баллисте"),
    # research table screen
    "gui.hearthholm.lab.title": ("Research Table", "Исследовательский стол"),
    "gui.hearthholm.lab.engineer": ("Engineer: %s", "Инженер: %s"),
    "gui.hearthholm.lab.no_engineer": ("No engineer - assign one in a settler's card", "Нет инженера - назначьте в карточке жителя"),
    "gui.hearthholm.lab.research": ("Research", "Исследовать"),
    "gui.hearthholm.lab.assemble": ("Assemble", "Собрать"),
    "gui.hearthholm.lab.state_done": ("Researched", "Исследовано"),
    "gui.hearthholm.lab.state_queued": ("In the queue", "В очереди"),
    "gui.hearthholm.lab.state_locked": ("Needs first: %s", "Сначала нужно: %s"),
    "gui.hearthholm.lab.price": ("Cost (warehouse):", "Цена (со склада):"),
    "gui.hearthholm.lab.price_assemble": ("To assemble:", "Для сборки:"),
    "gui.hearthholm.lab.queue": ("Queue", "Очередь"),
    "gui.hearthholm.lab.queue_empty": ("Empty - pick a research or an assembly", "Пусто - выберите исследование или сборку"),
    "gui.hearthholm.lab.not_paid": ("Materials are not taken yet: the engineer waits until the warehouse has everything",
                                    "Материалы ещё не взяты: инженер ждёт, пока на складе будет всё"),
    "lab.hearthholm.branch.mechanics": ("Mechanics", "Механика"),
    "lab.hearthholm.branch.optics": ("Optics", "Оптика"),
    "lab.hearthholm.branch.aviation": ("Aviation", "Воздухоплавание"),
    "lab.hearthholm.cost.planks": ("Any planks", "Любые доски"),
    "lab.hearthholm.cost.coals": ("Coal or charcoal", "Уголь или древесный уголь"),
    "lab.hearthholm.cost.fabric": ("Wool or cloth", "Шерсть или ткань"),
    "lab.hearthholm.assemble": ("Assemble: %s", "Сборка: %s"),
    # messages
    "message.hearthholm.lab_research_done": ("%s finishes the research: %s", "%s завершает исследование: %s"),
    "message.hearthholm.lab_built_warehouse": ("%s assembles: %s. It is in the warehouse.", "%s собирает: %s. Уже на складе."),
    "message.hearthholm.lab_built_table": ("%s assembles: %s. The warehouse is full, it lies at the research table.",
                                           "%s собирает: %s. Склад полон, лежит у исследовательского стола."),
    "message.hearthholm.lab_queue_full": ("The research queue is full.", "Очередь исследований заполнена."),
    "message.hearthholm.plane_tank_full": ("The tank is full.", "Бак полон."),
    "message.hearthholm.plane_fuel": ("Fuel: %s%%", "Топливо: %s%%"),
    "message.hearthholm.plane_repaired": ("Repaired: %s/%s", "Починено: %s/%s"),
    "message.hearthholm.plane_controls": ("Mouse - where to fly, W/S - throttle, A/D - bank, Shift - get out",
                                          "Мышь - куда лететь, W/S - газ, A/D - крен, Shift - выйти"),
    "message.hearthholm.plane_no_fuel": ("The tank is empty: right-click the plane with coal", "Бак пуст: ПКМ по самолёту углём"),
    "message.hearthholm.plane_out_of_fuel": ("Out of fuel - gliding down!", "Топливо кончилось - планируем вниз!"),
    "message.hearthholm.ballista_seated": ("Mouse - aim, Space - shoot (arrows from your inventory), Shift - get off",
                                           "Мышь - наводка, пробел - выстрел (стрелы из инвентаря), Shift - слезть"),
    "message.hearthholm.ballista_no_arrows": ("No arrows for the ballista", "Нет стрел для баллисты"),
    "gui.hearthholm.plane_cargo": ("Cargo hold", "Грузовой отсек"),
    "chronicle.hearthholm.research": ("%s completes a research: %s.", "%s завершает исследование: %s."),
    "chronicle.hearthholm.plane_built": ("%s assembles a crop duster. The town takes to the sky!", "%s собирает кукурузник. Город поднимается в небо!"),
    # HUD
    "hud.hearthholm.ballista": ("Ballista: mouse - aim, Space - shoot, Shift - get off", "Баллиста: мышь - наводка, пробел - выстрел, Shift - слезть"),
    "hud.hearthholm.plane_fuel": ("Fuel", "Топливо"),
    "hud.hearthholm.plane_speed": ("%s bl/s", "%s бл/с"),
    "hud.hearthholm.plane_alt": ("Height %s", "Высота %s"),
    "hud.hearthholm.plane_empty": ("Tank empty - gliding", "Бак пуст - планирование"),
    "hud.hearthholm.plane_stall": ("Stalling - more throttle or nose down!", "Мало скорости - газ или нос вниз!"),
    "hud.hearthholm.plane_throttle": ("Throttle %s%%", "Газ %s%%"),
    # Founder's Chronicle, chapter 5: one more sentence about the laboratory
    "guide.hearthholm.ch5.p1": (
        "A carpenter's bench, mason's table, smith's anvil or kitchen stove in a closed room with a door makes a workshop with its own crafter. Masons and smiths need a furnace in the room. Crafters use vanilla recipes and burn fuel from the warehouse when smelting or cooking. A Research Table makes a laboratory: the engineer researches ballistas, searchlights and the crop duster (a day each) and then assembles them.",
        "Верстак плотника, стол каменщика, наковальня кузнеца или плита в закрытой комнате с дверью делают мастерскую со своим мастером. Каменщику и кузнецу нужна печь в комнате. Мастера работают по ванильным рецептам и жгут топливо со склада. Исследовательский стол делает лабораторию: инженер изучает баллисту, прожектор и кукурузник (по дню на каждое) и затем собирает их."),
})
