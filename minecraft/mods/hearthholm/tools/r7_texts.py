"""R7 texts by Claude: bought skills (perks) of level 3 and 5, the herder's shepherd dog, the fisher's net.
Imported by gen_lang.py (T.update(r7_texts.TEXTS)). No gendered past-tense verbs, no "(а)" forms.
Placeholders: perk_bought(settler, perk), perk_need_marks(cost, found), perk_need_level(settler, level),
perk_ready(settler, perk, cost), gui perk_buy(cost), perk_locked(level), dog_arrives(herder, dog), dog_hurt(dog),
oath_saved(knight), last_chance(healer, patient), promoted_level(settler, profession)."""

PERKS = {
    # id: (EN name, RU name, EN description, RU description)
    "fisher_net": ("Fishing Net", "Сеть",
                   "Sets a net in the water by his fishing spot. The net catches fish on its own, even while he is busy; he empties it into the warehouse.",
                   "Ставит сеть в воде у своего места ловли. Сеть ловит рыбу сама, даже пока он занят; улов он относит на склад."),
    "fisher_treasure": ("Treasure Hunter", "Кладоискатель",
                        "Pulls treasure out of the water much more often: books, saddles, name tags, nautilus shells; less junk.",
                        "Гораздо чаще вылавливает сокровища: книги, сёдла, бирки, раковины наутилуса; мусора меньше."),
    "farmer_growth": ("Green Thumb", "Зелёные руки",
                      "Crops on his field grow 20% faster.", "Посевы на его поле растут на 20 % быстрее."),
    "farmer_bounty": ("Rich Harvest", "Щедрый урожай",
                      "Each harvested crop has a 10% chance to give extra produce.", "С каждой грядки с шансом 10 % собирает больше урожая."),
    "herder_hunter": ("Hunter", "Охотник",
                      "Finds game farther away and brings one more piece of meat from every kill. A shepherd dog of his own joins him: it hunts with him and brings the catch to his hands.",
                      "Находит дичь дальше и приносит с каждой добычи на кусок мяса больше. У него появляется свой пёс-пастух: охотится вместе с ним и приносит добычу прямо в руки."),
    "herder_butcher": ("Butcher", "Разделка",
                       "More leather, feathers, hide and wool from every animal.",
                       "Больше кожи, перьев, шкурок и шерсти с каждого животного."),
    "carpenter_thrift": ("Thrifty Cut", "Экономный крой",
                         "15% chance to keep a piece of the material of each item.", "С шансом 15 % сберегает часть материала на каждом изделии."),
    "carpenter_double": ("Double Yield", "Двойной выход",
                         "20% chance to make twice as much from one batch.", "С шансом 20 % делает из одной закладки вдвое больше."),
    "mason_thrift": ("Thrifty Cut", "Экономный крой",
                     "15% chance to keep a piece of the material of each item.", "С шансом 15 % сберегает часть материала на каждом изделии."),
    "mason_stonecutter": ("Stonecutter", "Каменотёс",
                          "Dresses cobblestone into stone and stone into smooth stone by hand, without a furnace or fuel.",
                          "Обтёсывает булыжник в камень и камень в гладкий камень вручную, без печи и топлива."),
    "smith_temper": ("Tempering", "Закалка",
                     "Tools, weapons and armour he makes come out with Unbreaking I.", "Инструменты, оружие и броня его работы выходят с «Прочностью I»."),
    "smith_armorer": ("Armorer", "Оружейник",
                      "His swords and axes come out with Sharpness I, his armour with Protection I.",
                      "Его мечи и топоры выходят с «Остротой I», броня — с «Защитой I»."),
    "cook_hearty": ("Hearty Food", "Сытная еда",
                    "His dishes are 25% more filling.", "Его блюда насыщают на 25 % больше."),
    "cook_feast": ("Feast Table", "Праздничный стол",
                   "His dishes lift the mood and heal a little (Regeneration).", "Его блюда поднимают настроение и немного лечат (регенерация)."),
    "guard_bodyguard": ("Bodyguard", "Телохранитель",
                        "Takes 25% less damage while townsfolk are near. Stays with him as a knight.",
                        "Получает на 25 % меньше урона, когда рядом жители. Остаётся с ним и в рыцарях."),
    "knight_oath": ("Oath", "Клятва",
                    "Once a day a deadly blow leaves him standing with a sliver of health.",
                    "Раз в день смертельный удар оставляет его на ногах с каплей здоровья."),
    "warrior_dash": ("Dash", "Рывок",
                     "Rushes at a foe a few blocks away and knocks it back with the first blow.",
                     "Бросается на врага за несколько блоков и первым ударом отбрасывает его."),
    "cavalryman_banner": ("Standard Bearer", "Знаменосец",
                          "Defenders near him strike 20% harder.", "Защитники рядом с ним бьют на 20 % сильнее."),
    "archer_arrows": ("Arrow Gatherer", "Подбор стрел",
                      "After a fight picks up the arrows lying around; a quarter of his shots cost no arrow. Stays with him as a crossbowman.",
                      "После боя подбирает стрелы вокруг; каждый четвёртый выстрел не тратит стрелу. Остаётся с ним и в арбалетчиках."),
    "crossbowman_blast": ("Blasting Bolt", "Разрывной болт",
                          "Every third bolt bursts on impact and hurts the foes around (never townsfolk or blocks).",
                          "Каждый третий болт разрывается при попадании и ранит врагов вокруг (жителей и блоки не задевает)."),
    "builder_fast": ("Quick Hands", "Быстрые руки",
                     "Builds 25% faster.", "Строит на 25 % быстрее."),
    "builder_thrift": ("Thrifty", "Бережливый",
                       "One block in ten costs him no material.", "Каждый десятый блок не тратит материал."),
    "hauler_legs": ("Quick Legs", "Быстрые ноги",
                    "Walks 20% faster.", "Ходит на 20 % быстрее."),
    "hauler_bag": ("Big Sack", "Большой мешок",
                   "Carries 9 more stacks.", "Носит на 9 стопок больше."),
    "healer_medic": ("Field Medic", "Полевой медик",
                     "Mends the wounded even in the middle of a fight, sooner and 50% stronger.",
                     "Лечит раненых даже посреди боя, раньше и на 50 % сильнее."),
    "healer_last_chance": ("Last Chance", "Последний шанс",
                           "Once a day saves a townsman near him from death.", "Раз в день спасает от смерти жителя рядом с собой."),
}

TEXTS = {}
for pid, (en, ru, den, dru) in PERKS.items():
    TEXTS["perk.hearthholm." + pid] = (en, ru)
    TEXTS["perk.hearthholm." + pid + ".desc"] = (den, dru)

TEXTS.update({
    # settler card
    "gui.hearthholm.perks": ("Skills", "Умения"),
    "gui.hearthholm.perk_tier": ("Level %s", "%s-й уровень"),
    "gui.hearthholm.perk_buy": ("Learn: %s marks", "Изучить: %s марок"),
    "gui.hearthholm.perk_owned": ("Learned", "Изучено"),
    "gui.hearthholm.perk_locked": ("From level %s", "С %s-го уровня"),
    "gui.hearthholm.perk_needs_prev": ("Learn the level 3 skill first", "Сначала умение 3-го уровня"),
    "gui.hearthholm.perk_none": ("This trade has no skills to learn yet.", "У этого ремесла пока нет умений для изучения."),
    "gui.hearthholm.perk_carried": ("From the old trade", "С прежнего ремесла"),
    # messages
    "message.hearthholm.perk_bought": ("%s learns the skill «%s».", "%s изучает умение «%s»."),
    "message.hearthholm.perk_need_marks": ("The skill costs %s hearth marks in the warehouse (found: %s).",
                                           "Умение стоит %s очаговых марок на складе (найдено: %s)."),
    "message.hearthholm.perk_need_level": ("%s needs level %s in this trade for that.", "%s: для этого нужен %s-й уровень в ремесле."),
    "message.hearthholm.perk_ready": ("%s can learn the skill «%s» for %s marks: open the settler's card.",
                                      "%s может изучить умение «%s» за %s марок: откройте карточку жителя."),
    "message.hearthholm.promoted_level": ("%s starts the new path of %s from level 1.", "%s начинает новый путь (%s) с 1-го уровня."),
    "message.hearthholm.oath_saved": ("The oath keeps %s on his feet!", "Клятва держит рыцаря %s на ногах!"),
    "message.hearthholm.last_chance": ("Healer %s pulls %s back from the brink.", "Лекарь %s в последний миг спасает жителя %s."),
    # the shepherd dog
    "entity.hearthholm.shepherd_dog": ("Shepherd Dog", "Пёс-пастух"),
    "item.hearthholm.shepherd_dog_spawn_egg": ("Shepherd Dog Spawn Egg", "Яйцо призыва пса-пастуха"),
    "message.hearthholm.dog_arrives": ("Herder %s gets a shepherd dog: %s.", "У скотовода %s появляется пёс-пастух %s."),
    "message.hearthholm.dog_hurt": ("The shepherd dog %s is hurt and runs home to rest.", "Пёс-пастух %s ранен и бежит домой отлежаться."),
    "message.hearthholm.dog_info": ("%s, the dog of herder %s.", "%s, пёс скотовода %s."),
    "thought.hearthholm.good_dog": ("A good dog by my side", "Рядом верный пёс"),
    # the fisher's net
    "block.hearthholm.fishing_net": ("Fishing Net", "Рыболовная сеть"),
    "status.hearthholm.setting_net": ("Setting the net", "Ставит сеть"),
    "status.hearthholm.emptying_net": ("Emptying the net", "Выбирает улов из сети"),
    # the cook's dishes
    "item.hearthholm.tip.hearty": ("Hearty: 25% more filling", "Сытное: насыщает на 25 % больше"),
    "item.hearthholm.tip.festive": ("Festive: lifts the mood and heals", "Праздничное: поднимает настроение и лечит"),
    "thought.hearthholm.festive_meal": ("A festive meal", "Праздничное угощение"),
})

DOG_NAMES = [("Bars", "Барс"), ("Vulcan", "Вулкан"), ("Taiga", "Тайга"), ("Buran", "Буран"), ("Lada", "Лада"), ("Pirate", "Пират"),
             ("Blizzard", "Метель"), ("Count", "Граф"), ("Haze", "Дымка"), ("Kazbek", "Казбек"), ("Alma", "Альма"), ("Baikal", "Байкал")]
for i, (en, ru) in enumerate(DOG_NAMES):
    TEXTS["dogname.hearthholm.%d" % i] = (en, ru)
