"""CHR (Claude): the Founder's Chronicle - chapters by stage, one article per block or group, texts as (en, ru, uk).

Run directly to write assets/hearthholm/chronicle.json; gen_lang.py imports TEXTS. Every item of the mod (but spawn eggs
and creative tools) must sit in some article - the script fails otherwise.
"""
import json, os

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "src", "main", "resources", "assets", "hearthholm")
SKIP = {"founders_whistle"}   # creative-only debug tool

# chapter: (id, icon, title, intro, [article]); article: (id, [items], shot or None, title or None, text)
# items without a namespace are hearthholm ones; a title of None takes the name of the first item.
CHAPTERS = [
("found", "town_hall_desk",
 ("Founding", "Основание", "Заснування"),
 ("Hearthholm is a mod about a living town. You found a settlement, hire settlers and give them work; they build, "
  "gather, trade and hold the walls. This chronicle leads you step by step - read the chapters in order.",
  "Хартхольм — мод о живом городе. Вы основываете поселение, нанимаете жителей и даёте им дело, а они строят, "
  "добывают, торгуют и держат оборону. Летопись ведёт шаг за шагом — читайте главы по порядку.",
  "Гартгольм — мод про живе місто. Ви засновуєте поселення, наймаєте жителів і даєте їм роботу, а вони будують, "
  "добувають, торгують і тримають оборону. Літопис веде крок за кроком — читайте розділи по черзі."),
 [
  ("book", ["founders_chronicle"], None, ("How to read", "Как читать", "Як читати"),
   ("You get the chronicle on your first login; lost it - craft another. The star bookmark opens the founder's path: "
    "seven first steps with rewards. Bookmarks are chapters, arrows turn pages, an item icon shows its recipe.",
    "Летопись выдаётся при первом входе; потеряли — скрафтите новую. Звёздочка открывает путь основателя: семь первых "
    "шагов с наградами. Закладки — главы, стрелки листают, иконка предмета показывает его рецепт.",
    "Літопис видається під час першого входу; загубили — скрафтіть новий. Зірочка відкриває шлях засновника: сім "
    "перших кроків із нагородами. Закладки — розділи, стрілки гортають, іконка предмета показує його рецепт.")),
  ("house", ["minecraft:oak_door", "minecraft:red_bed"], "house", ("A first house", "Первый дом", "Перший дім"),
   ("It all starts with a roof. Build a closed room: walls, a roof and a door - a humble 5×5 hut will do. "
    "The town hall desk goes inside, and every settler needs a bed of their own.",
    "Всё начинается с крыши над головой. Постройте закрытую комнату: стены, крыша, дверь — хватит и хижины 5×5. "
    "В ней встанет стол ратуши, а каждому жителю нужна своя кровать.",
    "Усе починається з даху над головою. Збудуйте закриту кімнату: стіни, дах, двері — вистачить і хатинки 5×5. "
    "У ній стане стіл ратуші, а кожному жителю потрібне своє ліжко.")),
  ("town_hall_desk", ["town_hall_desk"], "hall", None,
   ("The heart of the town. Set the desk in a house with a door - the settlement is founded. Right-click opens the "
    "town hall: overview, people, hiring, buildings, defence. The Overview tab always names the next step.",
    "Сердце города. Поставьте стол в доме с дверью — поселение основано. ПКМ открывает ратушу: обзор, жители, найм, "
    "постройки, оборона. Вкладка «Обзор» всегда подскажет следующий шаг.",
    "Серце міста. Поставте стіл у домі з дверима — поселення засновано. ПКМ відкриває ратушу: огляд, жителі, найм, "
    "будівлі, оборона. Вкладка «Огляд» завжди підкаже наступний крок.")),
  ("warehouse_ledger", ["warehouse_ledger"], "warehouse", None,
   ("A warehouse is a closed room with this ledger and a few chests. Settlers carry their haul here and take food, "
    "tools and materials from it. Without one the town never grows past a camp.",
    "Склад — закрытая комната с этой книгой и сундуками. Жители сносят сюда добычу и берут отсюда еду, инструменты "
    "и материалы. Без склада город не вырастет выше лагеря.",
    "Склад — закрита кімната з цією книгою та скринями. Жителі зносять сюди здобич і беруть звідси їжу, інструменти "
    "й матеріали. Без складу місто не виросте вище табору.")),
  ("storage_tag", ["storage_tag"], None, None,
   ("Right-click a chest with the tag to give it a role: ore, wood, food, metals, building stuff or parcels. "
    "Settlers sort the goods by role, so the warehouse never turns into a heap.",
    "ПКМ ярлыком по сундуку — и у него появляется роль: руда, дерево, еда, металлы, стройматериалы или посылки. "
    "Жители раскладывают товар по ролям, и склад не превращается в свалку.",
    "ПКМ ярликом по скрині — і в неї з'являється роль: руда, дерево, їжа, метали, будматеріали чи посилки. "
    "Жителі розкладають товар за ролями, і склад не перетворюється на звалище.")),
  ("hearth_mark", ["hearth_mark"], None, None,
   ("The coin of Hearthholm. The town hall mints marks from warehouse surplus. Marks pay for settler skills, "
    "traders, the auction, land quarters and much more.",
    "Монета Хартхольма. Ратуша чеканит марки из излишков склада. Марками платят за умения жителей, у торговцев, "
    "на аукционе, за кварталы земли и многое другое.",
    "Монета Гартгольму. Ратуша карбує марки з надлишків складу. Марками платять за вміння жителів, у купців, "
    "на аукціоні, за квартали землі та багато іншого.")),
 ]),
("people", "minecraft:bread",
 ("Settlers", "Жители", "Жителі"),
 ("A town is its people. Each has a character, talents and a mood of their own.",
  "Город — это люди. У каждого свой характер, свои таланты и своё настроение.",
  "Місто — це люди. Кожен має свій характер, хист і настрій."),
 [
  ("hire", ["minecraft:bread"], "hire", ("Hiring", "Найм", "Найм"),
   ("Town hall → «Hire»: three candidates with traits and stars of talent for each trade. Hiring costs food from the "
    "warehouse or your pockets (10, plus 5 per settler) and needs a free bed. Don't like them? Call new faces.",
    "Ратуша → «Найм»: три кандидата с чертами и звёздами таланта к каждому ремеслу. Найм стоит еды со склада или из "
    "карманов (10 и ещё 5 за каждого жителя) и требует свободной кровати. Не по душе — позовите новые лица.",
    "Ратуша → «Найм»: три кандидати з рисами та зірками хисту до кожного ремесла. Найм коштує їжі зі складу або з "
    "кишень (10 і ще 5 за кожного жителя) і потребує вільного ліжка. Не до вподоби — покличте нові обличчя.")),
  ("trades", ["minecraft:iron_pickaxe"], "settler", ("Trades", "Ремёсла", "Ремесла"),
   ("Right-click a settler: their card and a choice of trade. Work stakes employ farmers and gatherers, workshops "
    "employ crafters. A trade levels up with work. Sneak + right-click with a tool, armour or food to hand it over.",
    "ПКМ по жителю — его карточка и выбор ремесла. Колышки работы дают дело добытчикам, мастерские — ремесленникам. "
    "Ремесло растёт от работы. Shift+ПКМ с инструментом, бронёй или едой в руке — отдать вещь.",
    "ПКМ по жителю — його картка і вибір ремесла. Кілки роботи дають справу здобувачам, майстерні — ремісникам. "
    "Ремесло зростає від роботи. Shift+ПКМ з інструментом, бронею чи їжею в руці — віддати річ.")),
  ("skills", ["minecraft:experience_bottle"], None, ("Skills", "Умения", "Вміння"),
   ("At trade level 3 and 5 a settler can learn a skill for marks (25 and 100): the fisher sets nets, the farmer "
    "grows faster, the herder gets a sheepdog. Knights and other ranks level up again from 1.",
    "На 3-м и 5-м уровне ремесла житель учит умение за марки (25 и 100): рыбак ставит сети, фермер растит быстрее, "
    "у скотовода появляется пёс-пастух. Рыцари и другие ранги растут заново с 1-го уровня.",
    "На 3-му і 5-му рівні ремесла житель вчить уміння за марки (25 і 100): рибалка ставить сіті, фермер вирощує "
    "швидше, у скотаря з'являється пес-вівчар. Лицарі та інші ранги ростуть наново з 1-го рівня.")),
  ("mood", ["minecraft:cake"], None, ("Mood", "Настроение", "Настрій"),
   ("Tasty food, festivals, a cosy home, a pretty street and friends lift the mood; quarrels, cold and losses in a "
    "raid drag it down. Happy settlers work harder, unhappy ones may leave.",
    "Вкусная еда, праздники, уютный дом, красивая улица и друзья поднимают настроение; ссоры, холод и потери в "
    "налёте — опускают. Довольные работают усерднее, недовольные могут уйти.",
    "Смачна їжа, свята, затишний дім, гарна вулиця й друзі піднімають настрій; сварки, холод і втрати під час "
    "набігу — опускають. Задоволені працюють завзятіше, незадоволені можуть піти.")),
  ("tiers", ["minecraft:emerald"], None, ("Town tiers", "Уровни города", "Рівні міста"),
   ("Renown grows from work, new buildings, raids beaten and festivals. Camp 0, hamlet 60, village 300, town 1000, "
    "city 3000. Each tier raises the settler cap (2, 5, 10, 16, 24), the radius and the blueprint list.",
    "Слава растёт от работы, новых построек, отбитых налётов и праздников. Лагерь 0, хутор 60, посёлок 300, "
    "городок 1000, город 3000. Уровень поднимает предел жителей (2, 5, 10, 16, 24), радиус и список чертежей.",
    "Слава зростає від роботи, нових будівель, відбитих набігів і свят. Табір 0, хутір 60, селище 300, "
    "містечко 1000, місто 3000. Рівень піднімає межу жителів (2, 5, 10, 16, 24), радіус і список креслень.")),
  ("cradle", ["cradle"], None, ("Families", "Семьи", "Родини"),
   ("Settlers fall in love and marry; a home with a cradle soon hears children. Children grow up and take a trade, "
    "the elders tell stories by the fire.",
    "Жители влюбляются и женятся, а в доме с колыбелью появляются дети. Дети растут и берутся за ремесло, "
    "старики рассказывают истории у огня.",
    "Жителі закохуються та одружуються, а в домі з колискою з'являються діти. Діти ростуть і беруться до ремесла, "
    "старі розповідають історії біля вогню.")),
 ]),
("work", "farm_marker",
 ("Work stakes", "Колышки работы", "Кілки роботи"),
 ("A work stake is a job for one settler. Place it, assign a worker, right-click for settings and the zone map. "
  "The worker carries the haul to the warehouse.",
  "Колышек работы — рабочее место для одного жителя. Поставьте его, назначьте работника, ПКМ — настройки и карта "
  "зоны. Добычу работник несёт на склад.",
  "Кілок роботи — робоче місце для одного жителя. Поставте його, призначте працівника, ПКМ — налаштування і мапа "
  "зони. Здобич працівник несе на склад."),
 [
  ("farm_marker", ["farm_marker"], "farm", None,
   ("The farmer ploughs, sows and reaps around the barrel and keeps seeds for the next sowing. Paint a larger field "
    "on the zone map with the brush.",
    "Фермер пашет, сеет и жнёт вокруг бочки и оставляет семена на новый посев. Поле побольше можно дорисовать "
    "кистью на карте зоны.",
    "Фермер оре, сіє і жне навколо бочки та лишає насіння на новий посів. Більше поле можна домалювати пензлем "
    "на мапі зони.")),
  ("forest_marker", ["forest_marker"], None, None,
   ("The lumberjack fells trees in the zone and plants saplings in their place, so the forest never runs out.",
    "Лесоруб валит деревья в своей зоне и сажает саженцы взамен — лес не кончается.",
    "Лісоруб валить дерева у своїй зоні й садить саджанці натомість — ліс не закінчується.")),
  ("mine_marker", ["mine_marker"], "mine", None,
   ("The miner digs a spiral, a tunnel or a shaft - pick the way, depth and direction in the settings. Ore, stone "
    "and coal go to the warehouse; deep down the miner can stand up for themself.",
    "Шахтёр роет спираль, тоннель или шахту — способ, глубину и направление задайте в настройках. Руда, камень и "
    "уголь идут на склад, а в глубине шахтёр умеет постоять за себя.",
    "Шахтар риє спіраль, тунель або шахту — спосіб, глибину і напрямок задайте в налаштуваннях. Руда, камінь і "
    "вугілля йдуть на склад, а в глибині шахтар уміє постояти за себе.")),
  ("fishing_marker", ["fishing_marker", "fishing_net"], None, None,
   ("The fisher fishes by the water next to the bucket. With the «Net» skill they also set fishing nets that fill "
    "up on their own.",
    "Рыбак ловит рыбу у воды рядом с ведром. С умением «Сеть» он ставит рыболовные сети, которые наполняются сами.",
    "Рибалка ловить рибу біля води поруч із відром. З умінням «Сіть» він ставить рибальські сіті, що наповнюються "
    "самі.")),
  ("herd_marker", ["herd_marker"], None, None,
   ("The herder breeds animals in the pens around the hay and keeps each kind to its limit. They never open fence "
    "gates - feeding and shearing happen across the fence.",
    "Скотовод разводит животных в загонах вокруг снопа и держит число каждого вида в пределе. Калиток он не "
    "открывает: кормит и стрижёт через ограду.",
    "Скотар розводить тварин у загонах довкола снопа й тримає кількість кожного виду в межі. Хвірток він не "
    "відчиняє: годує і стриже через огорожу.")),
  ("hunt_marker", ["hunt_marker"], None, None,
   ("Hunting grounds of the herder: when the pens are in order, they hunt game in this zone.",
    "Охотничьи угодья скотовода: когда в загонах порядок, он охотится на дичь в этой зоне.",
    "Мисливські угіддя скотаря: коли в загонах лад, він полює на дичину в цій зоні.")),
  ("apiary_marker", ["apiary_marker"], None, None,
   ("The beekeeper tends the hives in a 50×50 zone and gathers honey and combs. Bees pollinate the fields nearby.",
    "Пчеловод смотрит за ульями в зоне 50×50 и собирает мёд и соты. Пчёлы опыляют поля рядом.",
    "Пасічник доглядає вулики в зоні 50×50 і збирає мед та стільники. Бджоли запилюють поля поруч.")),
  ("patrol_post", ["patrol_post"], None, None,
   ("The guard walks the posts, puts out light and traps at night and meets raiders first. Several posts make a "
    "route.",
    "Стражник обходит посты, ночью ставит свет и капканы и первым встречает налётчиков. Несколько постов — это "
    "маршрут.",
    "Вартовий обходить пости, вночі ставить світло й капкани і першим зустрічає нападників. Кілька постів — це "
    "маршрут.")),
  ("territory_banner", ["territory_banner"], None, None,
   ("The warrior holds a 50×50 zone round the stone: chases monsters out and draws the foes onto themself.",
    "Воин держит зону 50×50 вокруг камня: гоняет монстров и стягивает врагов на себя.",
    "Воїн тримає зону 50×50 довкола каменя: ганяє потвор і стягує ворогів на себе.")),
 ]),
("build", "construction_stake",
 ("Construction", "Стройка", "Будівництво"),
 ("Builders grow the town. Pick a blueprint and the builder brings the materials from the warehouse and raises "
  "the house.",
  "Город растёт руками строителей. Выберите чертёж — строитель сам принесёт материалы со склада и возведёт дом.",
  "Місто росте руками будівельників. Оберіть креслення — будівельник сам принесе матеріали зі складу і зведе дім."),
 [
  ("construction_stake", ["construction_stake"], "town", None,
   ("The builder's job. Right-click to pick one of the open blueprints; a ghost shows where the house will stand. "
    "The menu lists what is still missing.",
    "Рабочее место строителя. ПКМ — выбор чертежа из открытых; призрак здания показывает, где оно встанет. "
    "В меню видно, каких материалов не хватает.",
    "Робоче місце будівельника. ПКМ — вибір креслення з відкритих; привид будівлі показує, де вона стане. "
    "У меню видно, яких матеріалів бракує.")),
  ("construction_hammer", ["construction_hammer"], None, None,
   ("Sneak + right-click: the blueprint menu and a queue of up to three buildings. Right-click sets the ghost; move "
    "it with the arrow keys, turn it with R, click again to confirm.",
    "Shift+ПКМ — меню чертежей и очередь до трёх построек. ПКМ ставит призрак: двигайте его стрелками, "
    "поворачивайте клавишей R, второй клик подтверждает место.",
    "Shift+ПКМ — меню креслень і черга до трьох будівель. ПКМ ставить привид: рухайте його стрілками, "
    "повертайте клавішею R, другий клік підтверджує місце.")),
  ("foreman_hardhat", ["foreman_hardhat"], None, None,
   ("Marks ground to clear: right-click two corners and the builders tear down everything inside. Sneak + "
    "right-click switches between a box and a single block.",
    "Размечает место под расчистку: ПКМ по двум углам — и строители уберут всё внутри. Shift+ПКМ переключает "
    "рамку и одиночный блок.",
    "Розмічає місце під розчищення: ПКМ по двох кутах — і будівельники приберуть усе всередині. Shift+ПКМ "
    "перемикає рамку й одиночний блок.")),
  ("blueprints", ["minecraft:paper"], None, ("Blueprints", "Чертежи", "Креслення"),
   ("Tiers open blueprints: hamlet - workshops, bakery, smithy; village - tavern, barracks, tower, school; town - "
    "walls, bathhouse, library. Rare scrolls from expeditions open them earlier, the trader sells some.",
    "Уровни открывают чертежи: хутор — мастерские, пекарня, кузница; посёлок — таверна, казарма, башня, школа; "
    "городок — стены, баня, библиотека. Свитки из походов открывают их раньше, торговец продаёт.",
    "Рівні відкривають креслення: хутір — майстерні, пекарня, кузня; селище — шинок, казарма, вежа, школа; "
    "містечко — мури, лазня, бібліотека. Сувої з походів відкривають їх раніше, купець продає.")),
  ("boundary_stake", ["boundary_stake"], None, None,
   ("Two stakes in opposite corners offer a quarter of land for marks; right-click either one to buy it.",
    "Два колышка в противоположных углах предлагают квартал земли за марки; ПКМ по любому — купить.",
    "Два кілки в протилежних кутах пропонують квартал землі за марки; ПКМ по будь-якому — купити.")),
  ("great", ["cathedral_altar", "lighthouse_fire", "great_anvil", "founder_plinth", "harbor_post"], None,
   ("Great works", "Великие стройки", "Великі будови"),
   ("Cathedral, lighthouse, great forge, founder's monument and harbour are big blueprints with a heart block. "
    "While the heart stands, the building gives the town its bonus.",
    "Собор, маяк, великая кузница, памятник основателю и пристань — большие чертежи с сердцем-блоком. Пока сердце "
    "на месте, постройка дарит городу свой бонус.",
    "Собор, маяк, велика кузня, пам'ятник засновнику і пристань — великі креслення із серцем-блоком. Доки серце "
    "на місці, будова дарує місту свій бонус.")),
 ]),
("craft", "carpenter_bench",
 ("Workshops", "Мастерские", "Майстерні"),
 ("A workshop is a closed room with a door and a work block. Its master crafts by vanilla recipes and takes raw "
  "goods and fuel from the warehouse.",
  "Мастерская — закрытая комната с дверью и рабочим блоком. Мастер работает по ванильным рецептам, сырьё и топливо "
  "берёт со склада.",
  "Майстерня — закрита кімната з дверима й робочим блоком. Майстер працює за ванільними рецептами, сировину й "
  "паливо бере зі складу."),
 [
  ("carpenter_bench", ["carpenter_bench"], None, None,
   ("The carpenter saws planks, sticks, doors and furniture, mends buildings and builds street decor and war carts.",
    "Плотник пилит доски, палки, двери и мебель, чинит постройки, мастерит уличный декор и обозные повозки.",
    "Тесля пиляє дошки, палиці, двері й меблі, лагодить будівлі, майструє вуличний декор і обозні вози.")),
  ("mason_table", ["mason_table"], None, None,
   ("The mason fires and cuts stone: bricks, slabs, stairs. Needs a furnace in the same room.",
    "Каменщик обжигает и тешет камень: кирпичи, плиты, ступени. Нужна печь в той же комнате.",
    "Муляр випалює й теше камінь: цеглу, плити, сходи. Потрібна піч у тій самій кімнаті.")),
  ("smith_anvil", ["smith_anvil"], None, None,
   ("The smith smelts ore, forges tools, weapons and armour and sharpens the guards' blades. Needs a furnace in "
    "the room.",
    "Кузнец плавит руду, куёт инструменты, оружие и броню, точит клинки стражи. Нужна печь в комнате.",
    "Коваль плавить руду, кує інструменти, зброю й броню, гострить клинки варти. Потрібна піч у кімнаті.")),
  ("cook_stove", ["cook_stove", "lunch_basket"], None, None,
   ("The cook turns the harvest into hearty dishes and at noon carries a lunch basket to those working in the "
    "fields.",
    "Повар готовит из урожая сытные блюда, а в полдень разносит обеды в корзине тем, кто работает в поле.",
    "Кухар готує з урожаю ситні страви, а опівдні розносить обіди в кошику тим, хто працює в полі.")),
  ("loom_station", ["loom_station", "cloth"], None, None,
   ("The weaver turns the herder's wool into cloth.",
    "Ткач превращает шерсть скотовода в ткань.",
    "Ткач перетворює вовну скотаря на тканину.")),
  ("tailor_table", ["tailor_table", "warm_coat", "wool_hat"], None, None,
   ("The tailor sews warm coats and hats from cloth. Dressed settlers do not freeze in winter and work at full "
    "strength.",
    "Портной шьёт из ткани тёплые кафтаны и шапки. Одетые жители не мёрзнут зимой и работают в полную силу.",
    "Кравець шиє з тканини теплі каптани й шапки. Одягнені жителі не мерзнуть узимку і працюють на повну силу.")),
  ("herbalist_table", ["herbalist_table", "healing_salve"], None, None,
   ("The healer cures the wounded and brews healing salve at this table.",
    "Знахарь лечит раненых и варит за этим столом целебную мазь.",
    "Знахар лікує поранених і варить за цим столом цілющу мазь.")),
  ("research_table", ["research_table"], None, None,
   ("A lab for the engineer: they study drafting, ballistae, lenses and engines, then build ballistae, "
    "searchlights, a crop duster and shadow gear.",
    "Лаборатория инженера: он изучает чертёжное дело, баллисты, линзы и двигатель, а потом собирает "
    "баллисты, прожекторы, кукурузник и теневое снаряжение.",
    "Лабораторія інженера: він вивчає креслярську справу, балісти, лінзи й двигун, а потім збирає "
    "балісти, прожектори, кукурудзник і тіньове спорядження.")),
  ("order_board", ["order_board"], None, None,
   ("Standing orders for the workshops: «keep 64 planks», «keep 20 bread». The board shows what holds an order up.",
    "Постоянные заказы мастерским: «держать 64 доски», «держать 20 хлеба». Доска показывает, что мешает заказу.",
    "Постійні замовлення майстерням: «тримати 64 дошки», «тримати 20 хліба». Дошка показує, що заважає "
    "замовленню.")),
  ("goods", ["carpentry_goods", "masonry_goods", "smithy_goods", "weaving_goods", "tailoring_goods"], None,
   ("Goods for sale", "Товары", "Товари"),
   ("In spare time the masters make goods: caskets, urns, horseshoes, yarn and clothes. Traders and caravans buy "
    "them gladly.",
    "В свободное время мастера делают товары: ларцы, урны, подковы, пряжу и одежду. Торговцы и караваны охотно их "
    "скупают.",
    "У вільний час майстри роблять товари: скриньки, урни, підкови, пряжу й одяг. Купці та каравани охоче їх "
    "скуповують.")),
  ("firewood_pile", ["firewood_pile"], None, None,
   ("Fuel for winter: a woodshed with stacked piles keeps the houses warm when the snow comes.",
    "Топливо на зиму: дровяник с поленницами греет дома, когда приходит снег.",
    "Паливо на зиму: дровітня з полінницями гріє доми, коли приходить сніг.")),
 ]),
("life", "tavern_keg",
 ("Town life", "Жизнь города", "Життя міста"),
 ("Work is not everything. The tavern, the market, festivals and the theatre turn a town into a home.",
  "Работа — не всё. Таверна, рынок, праздники и театр делают город домом.",
  "Робота — не все. Шинок, ринок, свята й театр роблять місто домом."),
 [
  ("tavern_keg", ["tavern_keg"], "tavern", None,
   ("A tavern is a room with this keg and an innkeeper. In the evening settlers gather for a drink and a hot "
    "supper - the mood goes up.",
    "Таверна — комната с этим бочонком и трактирщиком. Вечером жители собираются выпить и поужинать — настроение "
    "растёт.",
    "Шинок — кімната з цим барильцем і шинкарем. Увечері жителі збираються випити й повечеряти — настрій росте.")),
  ("food", ["field_bread", "rye_loaf", "honey_bun", "porridge", "broth", "fish_soup", "meat_stew", "hearty_stew",
            "roast_vegetables", "fried_fish", "smoked_fish", "sausage", "cheese_wedge", "apple_pie", "berry_pie",
            "honey_pie", "meat_pie", "fish_pie"], None,
   ("Hearthholm kitchen", "Кухня Хартхольма", "Кухня Гартгольму"),
   ("The cook and the innkeeper make dozens of dishes. The richer the table, the merrier the settlers. Players can "
    "eat all of it too.",
    "Повар и трактирщик готовят десятки блюд. Чем богаче стол, тем веселее жители. Всё это едят и игроки.",
    "Кухар і шинкар готують десятки страв. Що багатший стіл, то веселіші жителі. Усе це їдять і гравці.")),
  ("drinks", ["ale", "cider", "mead", "herbal_tea"], None, ("Drinks", "Напитки", "Напої"),
   ("Ale, cider and mead flow in the tavern at night; herbal tea is for the morning.",
    "Эль, сидр и медовуха льются в таверне по вечерам, травяной чай — для утра.",
    "Ель, сидр і медовуха ллються в шинку вечорами, трав'яний чай — для ранку.")),
  ("market_stall", ["market_stall"], None, None,
   ("Once a week a caravan comes to the market. Right-click the stall while it is in town: sell surplus for marks, "
    "buy seeds, saplings, blueprints and rare workers.",
    "Раз в неделю на рынок приходит караван. ПКМ по лавке, пока он в городе: продайте излишки за марки, купите "
    "семена, саженцы, чертежи и редких работников.",
    "Раз на тиждень на ринок приходить караван. ПКМ по ятці, поки він у місті: продайте надлишки за марки, купіть "
    "насіння, саджанці, креслення й рідкісних працівників.")),
  ("bulletin_board", ["bulletin_board"], None, None,
   ("Three errands a day: bring items or drive pests away from a stake. Rewards are marks, renown or a gift.",
    "Три поручения в день: принести вещи или прогнать вредителей от колышка. Награда — марки, слава или подарок.",
    "Три доручення на день: принести речі або прогнати шкідників від кілка. Нагорода — марки, слава чи подарунок.")),
  ("notice_board", ["notice_board"], None, None,
   ("The town gazette: news of the day, events and rumours, and the bard's ballads.",
    "Городская газета: новости дня, события, слухи и баллады барда.",
    "Міська газета: новини дня, події, чутки та балади барда.")),
  ("lute", ["lute"], None, None,
   ("The bard's lute. One bard per town sings ballads of your deeds in the tavern and cheers everyone up.",
    "Лютня барда. Бард в городе один: поёт в таверне баллады о ваших делах и поднимает всем настроение.",
    "Лютня барда. Бард у місті один: співає в шинку балади про ваші справи й піднімає всім настрій.")),
  ("theatre", ["costume_trunk", "theatre_curtain"], None, ("Theatre", "Театр", "Театр"),
   ("A room with a costume trunk becomes a theatre. Settlers put on plays, the audience claps and remembers the "
    "evening for long.",
    "Комната с сундуком костюмов становится театром. Жители ставят спектакли, зрители хлопают и долго помнят "
    "вечер.",
    "Кімната зі скринею костюмів стає театром. Жителі ставлять вистави, глядачі плескають і довго пам'ятають "
    "вечір.")),
  ("settlement_banner", ["settlement_banner"], None, None,
   ("The town's banner. Dye it and the pattern becomes your coat of arms.",
    "Знамя города. Покрасьте его красителями — узор станет гербом поселения.",
    "Знамено міста. Пофарбуйте його барвниками — візерунок стане гербом поселення.")),
  ("memorial_stone", ["memorial_stone"], None, None,
   ("Keeps the names of fallen settlers. The town remembers its heroes.",
    "Хранит имена павших жителей. Город помнит своих героев.",
    "Зберігає імена полеглих жителів. Місто пам'ятає своїх героїв.")),
 ]),
("defense", "alarm_bell",
 ("Defence", "Оборона", "Оборона"),
 ("From the hamlet tier the ash raiders come: at dusk, every 5-8 days. Raids grow with the town's wealth. The horn "
  "warns a minute ahead; the Defence tab shows the next raid.",
  "С уровня «хутор» приходят пепельники: в сумерках, раз в 5–8 дней. Налёты растут с богатством города. Горн "
  "предупреждает за минуту, вкладка «Оборона» показывает следующий налёт.",
  "З рівня «хутір» приходять попелюхи: у сутінках, раз на 5–8 днів. Набіги ростуть із багатством міста. Ріг "
  "попереджає за хвилину, вкладка «Оборона» показує наступний набіг."),
 [
  ("alarm_bell", ["alarm_bell"], None, None,
   ("Ring the bell: peaceful settlers hide in their houses, fighters gather for battle.",
    "Ударьте в колокол — мирные жители прячутся по домам, бойцы собираются к бою.",
    "Ударте в дзвін — мирні жителі ховаються по домівках, бійці збираються до бою.")),
  ("palisade", ["palisade", "palisade_gate"], "palisade", None,
   ("The palisade holds foes back; settlers open the gate themselves. Arsonists aim at palisades, gates and doors, "
    "not roofs.",
    "Частокол задерживает врагов, ворота жители открывают сами. Поджигатели метят в частокол, ворота и двери, а не "
    "в крыши.",
    "Частокіл затримує ворогів, ворота жителі відчиняють самі. Палії цілять у частокіл, ворота й двері, а не "
    "в дахи.")),
  ("iron_trap", ["iron_trap"], None, None,
   ("Catches hostile mobs only: the caught one can neither move nor strike and slowly bleeds. Guards set traps "
    "themselves.",
    "Ловит только враждебных мобов: пойманный не двигается, не бьёт и понемногу истекает кровью. Стражники ставят "
    "капканы сами.",
    "Ловить лише ворожих мобів: спійманий не рухається, не б'є і потроху стікає кров'ю. Вартові ставлять капкани "
    "самі.")),
  ("war_horn", ["war_horn"], None, None,
   ("Blow it: up to four nearest fighters follow you and strike your foes. Blow again to send them home.",
    "Протрубите — до четырёх ближайших бойцов идут за вами и бьют ваших врагов. Ещё раз — отпустить домой.",
    "Засурміть — до чотирьох найближчих бійців ідуть за вами і б'ють ваших ворогів. Ще раз — відпустити додому.")),
  ("weapon_rack", ["weapon_rack"], None, None,
   ("A room with a weapon rack is a barracks: wounded fighters rest there and return to the line sooner.",
    "Комната с оружейной стойкой — казарма: раненые бойцы отдыхают там и быстрее встают в строй.",
    "Кімната зі збройовою стійкою — казарма: поранені бійці відпочивають там і швидше стають до строю.")),
  ("ranks", ["minecraft:shield"], None, ("Fighter ranks", "Ранги бойцов", "Ранги бійців"),
   ("A level 5 guard or warrior can become a knight, cavalryman or crossbowman for marks and gear. Archers need "
    "bows and arrows in the warehouse. Below 30% health fighters fall back.",
    "Стражник или воин 5-го уровня становится рыцарем, кавалеристом или арбалетчиком за марки и снаряжение. "
    "Лучникам нужны луки и стрелы на складе. Ниже 30% здоровья бойцы отступают.",
    "Вартовий або воїн 5-го рівня стає лицарем, кавалеристом чи арбалетником за марки й спорядження. Лучникам "
    "потрібні луки й стріли на складі. Нижче 30% здоров'я бійці відступають.")),
  ("ballista", ["ballista", "ballista_mount", "chain_bolt", "explosive_bolt", "incendiary_bolt"], None, None,
   ("Throws heavy bolts: chain bolts mow crowds, explosive ones burst, incendiary ones set fire. On a tower mount "
    "it aims steeply down. The engineer builds it.",
    "Бьёт тяжёлыми болтами: цепной косит толпу, разрывной взрывается, зажигательный поджигает. На станке в башне "
    "стреляет круто вниз. Собирает инженер.",
    "Б'є важкими болтами: ланцюговий косить натовп, розривний вибухає, запальний підпалює. На станку у вежі "
    "стріляє круто вниз. Збирає інженер.")),
  ("searchlight", ["searchlight"], None, None,
   ("No monster spawns near it, and at night it lights up every creature around - even through walls.",
    "Рядом с ним монстры не рождаются, а ночью он подсвечивает всех чудищ вокруг — даже сквозь стены.",
    "Поруч із ним потвори не народжуються, а вночі він підсвічує всіх чудиськ довкола — навіть крізь стіни.")),
  ("rift", ["rift_core", "rift_shard", "rift_lantern", "ash_shard_compass"], None, ("The Rift", "Разлом", "Розлом"),
   ("On a rift night a Rift opens at the border. Break its core with a pickaxe; the shards make a Rift Lantern - "
    "no monster spawns within 24 blocks. The compass points to the nearest open Rift.",
    "В ночь Разлома у границы открывается Разлом. Разбейте его ядро киркой: из осколков выйдет Фонарь Разлома — "
    "в 24 блоках от него монстры не рождаются. Компас укажет ближайший Разлом.",
    "У ніч Розлому біля кордону відкривається Розлом. Розбийте його ядро кайлом: з уламків вийде Ліхтар Розлому — "
    "за 24 блоки від нього потвори не народжуються. Компас вкаже найближчий Розлом.")),
 ]),
("kingdom", "state_treasury",
 ("Kingdom", "Королевство", "Королівство"),
 ("You are not alone on the server. Neighbours trade, fight, make alliances and race for a place in the season.",
  "На сервере вы не одни. Соседи торгуют, воюют, заключают союзы и спорят за место в сезоне.",
  "На сервері ви не самі. Сусіди торгують, воюють, укладають союзи й змагаються за місце в сезоні."),
 [
  ("town_ledger", ["town_ledger"], None, None,
   ("Every town of the world: its hall, honour, people, tier and marks.",
    "Все города мира: ратуша, честь, жители, уровень и марки.",
    "Усі міста світу: ратуша, честь, жителі, рівень і марки.")),
  ("auction_table", ["auction_table"], None, None,
   ("Put goods up for marks and buy other players' lots. A small fee from each deal goes to the kingdom treasury.",
    "Выставляйте товары за марки и покупайте чужие лоты. Небольшой сбор с каждой сделки идёт в казну королевства.",
    "Виставляйте товари за марки й купуйте чужі лоти. Невеликий збір з кожної угоди йде до скарбниці "
    "королівства.")),
  ("state_treasury", ["state_treasury"], None, None,
   ("The kingdom treasury: gathers the auction fee and pays the rewards of the path, tasks and seasons.",
    "Казна королевства: копит сбор с аукциона и платит награды пути, заданий и сезона.",
    "Скарбниця королівства: збирає збір з аукціону і платить нагороди шляху, завдань і сезону.")),
  ("contract_board", ["contract_board"], None, None,
   ("Orders between players and kingdom tasks: one goal for the whole server, the reward is shared by everyone who "
    "helped. Your daily task is in the path page.",
    "Заказы между игроками и задания королевства: одна цель на весь сервер, награду делят все, кто внёс вклад. "
    "Ваше задание дня — на странице пути.",
    "Замовлення між гравцями і завдання королівства: одна мета на весь сервер, нагороду ділять усі, хто зробив "
    "внесок. Ваше завдання дня — на сторінці шляху.")),
  ("tournament_table", ["tournament_table"], None, None,
   ("Sign your fighters up for bouts and bet on the outcome. Wins bring season points.",
    "Записывайте бойцов на поединки и ставьте на исход. Победы приносят очки сезона.",
    "Записуйте бійців на поєдинки й ставте на результат. Перемоги приносять очки сезону.")),
  ("capital", ["minecraft:target", "minecraft:saddle"], None,
   ("The royal capital", "Королевская столица", "Королівська столиця"),
   ("The server spawn, shared by all: no building there, PvP only on the arena and a loss costs nothing. Exchange, "
    "hall of fame, archery, horse races; the folk show the way, a signpost lists the towns.",
    "Спавн сервера, общий для всех: строить нельзя, PvP только на арене, поражение ничего не стоит. Биржа, Зал "
    "славы, стрельбище, скачки; жители подскажут дорогу, указатель покажет города.",
    "Спавн сервера, спільний для всіх: будувати не можна, PvP лише на арені, поразка нічого не коштує. Біржа, Зала "
    "слави, стрільбище, перегони; жителі підкажуть дорогу, дороговказ покаже міста.")),
  ("season", ["season_cup_gold", "season_cup_silver", "season_cup_bronze"], "podium",
   ("Season rewards", "Награды сезона", "Нагороди сезону"),
   ("At the season's end the three best towns get cups, marks and a title in chat; the winner's town hall desk "
    "turns gilded.",
    "В конце сезона три лучших города получают кубки, марки и титул в чате, а стол ратуши победителя "
    "покрывается золотом.",
    "Наприкінці сезону три найкращі міста отримують кубки, марки й титул у чаті, а стіл ратуші переможця "
    "вкривається золотом.")),
  ("war_table", ["war_table"], None, None,
   ("Targets, tribute, truces and the march of your army. Only the town's owner can open it.",
    "Цели, дань, перемирие и поход армии. Открывает только хозяин города.",
    "Цілі, данина, перемир'я і похід війська. Відкриває лише господар міста.")),
  ("campaign_banner", ["campaign_banner", "war_cart"], None, None,
   ("Leads your army: on a block - rally point, on a creature - attack, in the air - march on. Keep a war cart in "
    "the warehouse: the army takes it along, 27 more slots for loot.",
    "Ведёт войско: на блок — точка сбора, на существо — атака, в воздух — идти дальше. Держите на складе обозную "
    "повозку: войско возьмёт её в поход — ещё 27 мест для добычи.",
    "Веде військо: на блок — точка збору, на істоту — атака, у повітря — йти далі. Тримайте на складі обозний "
    "віз: військо візьме його в похід — ще 27 місць для здобичі.")),
  ("trading_post", ["trading_post"], None, None,
   ("Your shop for the neighbours: put up goods and buyers take them even from their embassy, without coming over.",
    "Ваша лавка для соседей: выставьте товар, и покупатели заберут его даже из посольства, не приходя в город.",
    "Ваша крамниця для сусідів: виставте товар, і покупці заберуть його навіть із посольства, не приходячи до "
    "міста.")),
  ("union_stone", ["union_stone"], None, None,
   ("A monument of two allied towns on their border: mood, faster convoys and treaty discounts for both.",
    "Памятник союза двух городов на их границе: обоим — настроение, быстрые обозы и скидки по договорам.",
    "Пам'ятник союзу двох міст на їхньому кордоні: обом — настрій, швидкі обози і знижки за договорами.")),
  ("expedition_table", ["expedition_table"], None, None,
   ("Send parties beyond the map: in a few days they return with loot, blueprint scrolls and tales.",
    "Отправляйте отряды за край карты: через несколько дней они вернутся с добычей, свитками чертежей и рассказами.",
    "Відправляйте загони за край мапи: за кілька днів вони повернуться зі здобиччю, сувоями креслень і "
    "розповідями.")),
 ]),
("story", "ash_sigil",
 ("Story and threats", "Сюжет и угрозы", "Сюжет і загрози"),
 ("The ash folk came for a reason. The questline «Ash over Hearthholm» leads to the lair of their chieftain.",
  "Пепельники пришли не случайно. Цепочка «Пепел над Хартхольмом» ведёт к логову их вождя.",
  "Попелюхи прийшли не випадково. Ланцюжок «Попіл над Гартгольмом» веде до лігва їхнього ватажка."),
 [
  ("ash_sigil", ["ash_sigil"], None, None,
   ("The hot brand of the ash folk. Hand it in at the town hall - the story begins.",
    "Горячее клеймо пепельников. Сдайте его в ратуше — так начинается сюжет.",
    "Гаряче тавро попелюхів. Здайте його в ратуші — так починається сюжет.")),
  ("maps", ["lair_map", "fort_map"], None, ("Maps", "Карты", "Мапи"),
   ("The lair map points to the Ash Chieftain's lair, the fort map to the nearest fort not yet cleared.",
    "Карта логова ведёт к логову Вождя Пепла, карта форта — к ближайшему незачищенному форту.",
    "Мапа лігва веде до лігва Ватажка Попелу, мапа форту — до найближчого незачищеного форту.")),
  ("forts", ["ash_war_banner", "hearth_banner", "charred_log", "charred_planks", "ash_brazier"], None,
   ("Ash forts", "Форты пепельников", "Форти попелюхів"),
   ("Camps and forts of charred wood stand in the wild. Clear one and right-click its war banner: it turns into the "
    "banner of Hearthholm and the fort becomes your outpost.",
    "В мире стоят лагеря и форты из обугленного дерева. Зачистите форт и ПКМ по боевому знамени — оно сменится "
    "знаменем Хартхольма, и форт станет вашим аванпостом.",
    "У світі стоять табори й форти з обвугленого дерева. Зачистіть форт і ПКМ по бойовому знамену — воно зміниться "
    "на знамено Гартгольму, і форт стане вашим аванпостом.")),
  ("chieftain", ["chieftain_trophy", "chieftain_banner"], None, ("The Chieftain", "Вождь Пепла", "Ватажок Попелу"),
   ("From the town tier the Ash Chieftain leads the raids. Beaten, he leaves his banner and a trophy - the sign of "
    "a Defender of Hearthholm.",
    "С уровня «городок» налёты ведёт Вождь Пепла. Поверженный, он оставляет знамя и трофей — знак Защитника "
    "Хартхольма.",
    "З рівня «містечко» набіги веде Ватажок Попелу. Переможений, він лишає знамено і трофей — знак Захисника "
    "Гартгольму.")),
  ("villages", ["village_banner_forest", "village_banner_mining", "village_banner_fishing"], None,
   ("Villages", "Деревни", "Села"),
   ("Forest, mining and fishing villages live their own way. Help them and they become allies, sharing goods and "
    "specialists.",
    "Лесные, горняцкие и рыбацкие деревни живут своим укладом. Помогайте им — и они станут союзниками, поделятся "
    "товаром и мастерами.",
    "Лісові, гірницькі й рибальські села живуть своїм укладом. Допомагайте їм — і вони стануть союзниками, "
    "поділяться товаром і майстрами.")),
 ]),
("extras", "golem_heart",
 ("Extras", "Дополнения", "Доповнення"),
 ("Not needed for the town, but a joy to have: golems, rare gear and machines.",
  "Не обязательно для города, но приятно: големы, редкое снаряжение и машины.",
  "Не обов'язково для міста, але приємно: големи, рідкісне спорядження й машини."),
 [
  ("golem_heart", ["golem_heart"], None, None,
   ("Set the heart on the ground and your stone golem rises: it follows you, fights, levels up and carries things.",
    "Поставьте сердце на землю — поднимется ваш каменный голем: ходит за вами, сражается, растёт в уровнях и "
    "носит вещи.",
    "Поставте серце на землю — підведеться ваш кам'яний голем: ходить за вами, б'ється, росте в рівнях і носить "
    "речі.")),
  ("golems", ["wood_golem_heart", "flower_golem_heart", "rift_golem_heart", "giant_golem_heart"], None,
   ("Town golems", "Големы деревни", "Големи села"),
   ("Hearts for your town: the wood golem flings monsters and can be ridden, the flower golem plants flowers, the "
    "rift golem summons spirits, the giant carries an archer on its back.",
    "Сердца для деревни: деревянный голем швыряет монстров и катает на спине, цветочный сажает цветы, голем "
    "разлома призывает духов, гигант носит лучника на спине.",
    "Серця для села: дерев'яний голем жбурляє потвор і катає на спині, квітковий садить квіти, голем розлому "
    "кличе духів, велетень носить лучника на спині.")),
  ("shard", ["steel_rod", "shard_pickaxe", "shard_axe", "shard_shovel", "shard_hoe", "shard_sword", "shard_helmet",
             "shard_chestplate", "shard_leggings", "shard_boots"], None,
   ("Shard gear", "Осколочное снаряжение", "Уламкове спорядження"),
   ("Between diamond and netherite: rift shards, diamonds and steel rods. The pickaxe digs 3×3, the axe fells a "
    "whole tree, the hoe ploughs 3×3; the full armour gives ash resistance.",
    "Между алмазом и незеритом: осколки Разлома, алмазы и стальные стержни. Кирка копает 3×3, топор валит дерево "
    "целиком, мотыга пашет 3×3; полный доспех даёт пепельную стойкость.",
    "Між діамантом і незеритом: уламки Розлому, діаманти й сталеві стрижні. Кайло копає 3×3, сокира валить "
    "дерево цілком, мотика оре 3×3; повний обладунок дає попелясту стійкість.")),
  ("obsidian_pickaxe", ["obsidian_pickaxe"], None, None,
   ("Forged in fire and tempered with obsidian: tough and fast.",
    "Выкована в огне и закалена обсидианом: прочная и быстрая.",
    "Викуване у вогні й загартоване обсидіаном: міцне і швидке.")),
  ("east", ["samurai_blade", "ninja_mask", "ninja_suit", "tamahagane", "shadow_silk"], None,
   ("Samurai and ninja", "Самурай и ниндзя", "Самурай і ніндзя"),
   ("Samurai drop tamahagane, ninjas drop shadow silk. With them the engineer makes the samurai blade (a dash that "
    "cuts all in its way), the ninja mask (a leap behind the foe) and suit (shadow clones).",
    "С самураев падает тамахаганэ, с ниндзя — теневой шёлк. Из них инженер делает клинок самурая (рывок, режущий "
    "всех на пути), маску ниндзя (прыжок за спину врага) и костюм (теневые клоны).",
    "Із самураїв падає тамахагане, з ніндзя — тіньовий шовк. З них інженер робить клинок самурая (ривок, що ріже "
    "всіх на шляху), маску ніндзя (стрибок за спину ворога) і костюм (тіньові клони).")),
  ("crop_duster", ["crop_duster"], None, None,
   ("A coal-fired biplane: pilot and passenger, a 27-slot hold. Fill it with coal, patch it with iron. The engineer "
    "builds it.",
    "Биплан на угле: пилот и пассажир, трюм на 27 мест. Заправка — уголь, починка — железо. Собирает инженер.",
    "Біплан на вугіллі: пілот і пасажир, трюм на 27 місць. Заправка — вугілля, ремонт — залізо. Збирає інженер.")),
 ]),
("decor", "flower_box",
 ("Decor", "Декор", "Декор"),
 ("Beauty works too: lights, furniture and signs near settlers give the «Pretty street» thought, and decor makes a "
  "home cosy.",
  "Красота тоже работает: свет, мебель и вывески рядом с жителями дают мысль «Красивая улица», а декор делает дом "
  "уютным.",
  "Краса теж працює: світло, меблі й вивіски поруч із жителями дають думку «Гарна вулиця», а декор робить дім "
  "затишним."),
 [
  ("furniture", ["bench", "chair", "stool", "long_table", "round_table", "counter"], None,
   ("Furniture", "Мебель", "Меблі"),
   ("Benches, chairs and tables: settlers sit at them at home and in the tavern.",
    "Скамьи, стулья и столы: жители сидят за ними дома и в таверне.",
    "Лави, стільці й столи: жителі сидять за ними вдома і в шинку.")),
  ("lights", ["hanging_lantern", "lamp_post", "candlestick", "candles"], None, ("Light", "Свет", "Світло"),
   ("Lanterns and candles. The lamp post and the hanging lantern light up by themselves at dusk.",
    "Фонари и свечи. Фонарный столб и подвесной фонарь сами зажигаются в сумерках.",
    "Ліхтарі й свічки. Ліхтарний стовп і підвісний ліхтар самі запалюються в сутінках.")),
  ("signs", ["sign_carpenter", "sign_cook", "sign_mason", "sign_smith", "sign_tavern", "signpost"], None,
   ("Signs", "Вывески", "Вивіски"),
   ("Trade signs above a workshop door and a signpost at the crossroads.",
    "Вывески ремёсел над дверью мастерской и указатель на перекрёстке.",
    "Вивіски ремесел над дверима майстерні та дороговказ на перехресті.")),
  ("storage", ["barrel_rack", "crate", "wall_shelf"], None, ("Storeroom", "Кладовая", "Комора"),
   ("Barrels, crates and shelves for a warehouse that looks the part.",
    "Бочки, ящики и полки — склад, который выглядит как склад.",
    "Бочки, ящики й полиці — склад, що має вигляд складу.")),
  ("tableware", ["mug", "bottles", "plate_bread", "plate_fish", "plate_roast", "hanging_herbs"], None,
   ("Tableware", "Утварь", "Начиння"),
   ("Mugs, bottles and plates for the tables, herbs under the ceiling.",
    "Кружки, бутылки и тарелки на столы, травы под потолок.",
    "Кухлі, пляшки й тарілки на столи, трави під стелю.")),
  ("home", ["rug_red", "rug_blue", "flower_box", "chimney_cap", "well"], None,
   ("Home and street", "Дом и улица", "Дім і вулиця"),
   ("Rugs on the floor, flowers under the windows, a chimney on the roof and a 3×3 well in the square.",
    "Коврики на пол, цветы под окна, дымоход на крышу и колодец 3×3 на площадь.",
    "Килимки на підлогу, квіти під вікна, димар на дах і криниця 3×3 на площу.")),
  ("roofs", ["royal_tiles", "royal_tile_stairs", "royal_tile_slab", "slate_tiles", "slate_tile_stairs", "slate_tile_slab"], None,
   ("Roof tiles", "Черепица", "Черепиця"),
   ("Royal blue and slate grey tiles: full blocks, stairs and slabs for steep roofs, domes and spires.",
    "Королевская синяя и сланцевая черепица: блоки, ступени и плиты для крутых крыш, куполов и шпилей.",
    "Королівська синя та сланцева черепиця: блоки, сходи й плити для крутих дахів, бань і шпилів.")),
  ("timber", ["plaster", "timber_cross", "timber_brace_left", "timber_brace_right"], None,
   ("Half-timbering", "Фахверк", "Фахверк"),
   ("White plaster between dark beams. Frame the wall with dark logs, fill it with plaster and add a cross or a brace here and there.",
    "Белая штукатурка между тёмными балками. Обрамите стену тёмными брёвнами, заполните штукатуркой, а кое-где поставьте крест или раскос.",
    "Біла штукатурка між темними балками. Обрамте стіну темними колодами, заповніть штукатуркою, а подекуди поставте хрест чи розкіс.")),
  ("awnings", ["blue_awning_stairs", "blue_awning_slab", "gold_awning_stairs", "gold_awning_slab"], None,
   ("Striped awnings", "Полосатые навесы", "Смугасті навіси"),
   ("Cloth stairs and slabs in blue or gold stripes: shade for market stalls, shop windows and the tournament stands.",
    "Тканевые ступени и плиты в синюю или золотую полоску: тень над прилавками, витринами и трибунами турнира.",
    "Тканинні сходи й плити в синю чи золоту смужку: затінок над ятками, вітринами й трибунами турніру.")),
  ("regalia", ["royal_tapestry", "race_gate"], None,
   ("Tapestry and race gate", "Гобелен и ворота скачек", "Гобелен і ворота перегонів"),
   ("The royal tapestry hangs two blocks down the wall behind it. The race gate marks the start and the turns of a horse track.",
    "Королевский гобелен свисает на два блока по стене за ним. Ворота скачек отмечают старт и повороты конной трассы.",
    "Королівський гобелен звисає на два блоки по стіні за ним. Ворота перегонів позначають старт і повороти кінної траси.")),
  ("royal_windows", ["leaded_window", "royal_flower_box"], None,
   ("Market windows", "Окна торгового квартала", "Вікна торгового кварталу"),
   ("Amber panes light both sides of a wall at night. Hang a box of roses on the solid wall below the sill.",
    "Янтарный витраж освещает и комнату, и улицу. На прочную стену под окном повесьте цветочницу с розами.",
    "Бурштиновий вітраж освітлює і кімнату, і вулицю. На міцну стіну під вікном повісьте квітницю з трояндами.")),
 ]),
]

UI = {
    "chr.hearthholm.craft": ("Crafting", "Крафт", "Крафт"),
    "chr.hearthholm.no_recipe": ("Not crafted: made by settlers, found or dropped.",
                                 "Не крафтится: делают жители, находят или выпадает.",
                                 "Не крафтиться: роблять жителі, знаходять або випадає."),
    "chr.hearthholm.vanilla": ("A vanilla block - craft it as usual.", "Ванильный блок — крафт как обычно.",
                               "Ванільний блок — крафт як зазвичай."),
    "chr.hearthholm.contents": ("Contents", "Содержание", "Зміст"),
    "chr.hearthholm.zoom": ("Click to enlarge", "Нажмите, чтобы увеличить", "Натисніть, щоб збільшити"),
    "chr.hearthholm.page": ("%1$s / %2$s", "%1$s / %2$s", "%1$s / %2$s"),
}


def full(i):
    return i if ":" in i else "hearthholm:" + i


def texts():
    t = dict(UI)
    for cid, icon, title, intro, arts in CHAPTERS:
        t[f"chr.hearthholm.ch.{cid}"] = title
        t[f"chr.hearthholm.ch.{cid}.intro"] = intro
        for aid, items, shot, atitle, text in arts:
            if atitle:
                t[f"chr.hearthholm.a.{aid}"] = atitle
            t[f"chr.hearthholm.a.{aid}.text"] = text
    return t


TEXTS = texts()


def book():
    out = []
    for cid, icon, title, intro, arts in CHAPTERS:
        a = []
        for aid, items, shot, atitle, text in arts:
            e = {"id": aid, "items": [full(i) for i in items]}
            if shot:
                e["shot"] = shot
            if atitle:
                e["title"] = True
            a.append(e)
        out.append({"id": cid, "icon": full(icon), "articles": a})
    return {"chapters": out}


def check():
    have = {i[11:] for cid, *_r, arts in CHAPTERS for a in arts for i in map(full, a[1]) if i.startswith("hearthholm:")}
    ids = {a[0] for c in CHAPTERS for a in c[4]}
    assert len(ids) == sum(len(c[4]) for c in CHAPTERS), "duplicate article ids"
    items = {f[:-5] for f in os.listdir(os.path.join(ASSETS, "items")) if f.endswith(".json")}
    missing = sorted(i for i in items if i not in have and not i.endswith("_spawn_egg") and i not in SKIP)
    assert not missing, "chronicle misses: " + ", ".join(missing)
    unknown = sorted(i for i in have if i not in items)
    assert not unknown, "chronicle names unknown items: " + ", ".join(unknown)


if __name__ == "__main__":
    check()
    with open(os.path.join(ASSETS, "chronicle.json"), "w", encoding="utf-8") as f:
        json.dump(book(), f, ensure_ascii=False, indent=1)
    print("chronicle:", len(CHAPTERS), "chapters,", sum(len(c[4]) for c in CHAPTERS), "articles")
