"""Wave B2 texts by Claude: the theatre's four plays, the speech lines of actors and audience, and the city districts.
Imported by gen_lang.py (T.update(b2_texts.TEXTS)).

A play is ten lines; each line belongs to a role: 0 = the narrator (the bard), 1 = actor A, 2 = actor B (roles in
TheatrePlays.java). Characters (the King, the Fool...) have their own grammatical gender in Russian - like on a real
stage, an actor of any gender plays them. Placeholders: %1$s = the town.
"""

TEXTS = {}
PLAYS = {}


def play(pid, title, costumes, lines):
    """lines: (role, en, ru) x 10."""
    TEXTS[f"play.hearthholm.{pid}.title"] = title
    for i, (role, en, ru) in enumerate(lines):
        TEXTS[f"play.hearthholm.{pid}.{i}"] = (en, ru)
    PLAYS[pid] = (costumes, [r for r, _, _ in lines])


# ------------------------------------------------------------------------------------------------------------ plays
play("knight_ash", ("The Knight and the Ash Lord", "Рыцарь и Пепельный владыка"), ("knight", "ash_lord"), [
    (0, "Long ago, by a quiet river, there lived a brave knight...", "Давным-давно, в краю у тихой реки, жил отважный рыцарь..."),
    (1, "I guard this land! Not one step further, darkness!", "Я стерегу этот край! Ни шагу дальше, тьма!"),
    (2, "Ha! My ash will bury your fields and your hearths!", "Ха! Мой пепел засыплет ваши поля и очаги!"),
    (0, "And the ash crept to the houses, and the windows went dark...", "И пепел пополз к домам, и погасли окна..."),
    (1, "While one hearth still burns, I shall not retreat!", "Пока горит хоть один очаг — я не отступлю!"),
    (2, "One hearth? I'll blow it out like a candle!", "Один очаг? Я задую его, как свечу!"),
    (0, "But the townsfolk carried their lanterns to the gate...", "Но жители вынесли к воротам свои фонари..."),
    (1, "You see, Ash Lord? We are many, and each of us is light!", "Видишь, владыка? Нас много, и каждый из нас — свет!"),
    (2, "No... too bright... I crumble into cinders!", "Нет... слишком ярко... я рассыпаюсь в золу!"),
    (0, "And so the darkness ended. Take a bow, friends!", "Так кончилась тьма. Поклон, друзья!")])

play("king_jester", ("The King and the Fool", "Король и шут"), ("king", "jester"), [
    (0, "Once there was a king, and he had a fool - the only one who dared to speak the truth.",
     "Жил-был король, и был при нём шут — единственный, кто смел говорить правду."),
    (1, "Fool! Why does nobody laugh at my feast?", "Шут! Почему никто не смеётся на моём пиру?"),
    (2, "Because the feast is yours, Your Majesty, and the bread was theirs.", "Потому что пир — твой, ваше величество, а хлеб был их."),
    (1, "Insolence! I'll have you thrown in the dungeon!", "Дерзость! Я велю бросить тебя в темницу!"),
    (2, "Then who will tell you that your crown sits crooked?", "А кто тогда скажет тебе, что корона сидит криво?"),
    (0, "The king fell to thinking... and took off his crown.", "Король задумался... и снял корону."),
    (1, "Open the granaries! Let the whole town eat!", "Открыть амбары! Пусть ест весь город!"),
    (2, "There, they're laughing now - hear it? And not at me!", "Вот теперь смеются, слышишь? И не надо мной!"),
    (1, "Fool, you are wiser than all my counsellors.", "Шут, ты мудрее всех моих советников."),
    (0, "The moral is simple: a crown is held up by the heart, not the head. Bow!", "Мораль проста: корону держит не голова, а сердце. Поклон!")])

play("jester_knight", ("The Fool in Armour", "Шут в доспехах"), ("jester", "knight"), [
    (0, "A comedy! One day the fool found an old suit of armour in the armoury...", "Комедия! Однажды шут нашёл в оружейной старые доспехи..."),
    (1, "Oho! I'm a knight now! Tremble, dragons and mosquitoes!", "Ого! Теперь я рыцарь! Трепещите, драконы и комары!"),
    (2, "Hey, that's my armour! Take it off this instant!", "Эй, это мои доспехи! Снимай сейчас же!"),
    (1, "Never! First I'll do a great deed. Lunch, for example.", "Ни за что! Сначала я совершу подвиг. Например, обед."),
    (2, "A great deed is fighting evil, not a pie!", "Подвиг — это сразиться со злом, а не с пирогом!"),
    (1, "It was a very evil pie. And it lost.", "Пирог был очень злой. И он проиграл."),
    (0, "Just then, into the hall burst... a chicken!", "И тут в зал ворвалась... курица!"),
    (2, "To arms! ...Where's my sword? Fool, where is my sword?!", "К оружию! ...Где мой меч? Шут, где мой меч?!"),
    (1, "Fear not, friend! I gave her some crumbs - she's on our side now!", "Не бойся, друг! Я дал ей крошек — теперь она за нас!"),
    (0, "So the fool and the knight saved the feast. Applause!", "Так шут и рыцарь спасли пир. Аплодисменты!")])

play("ash_crown", ("The Crown of Ash", "Корона из пепла"), ("king", "ash_lord"), [
    (0, "A tragedy. A king greedy for power struck a bargain with the Ash Lord...",
     "Трагедия. Король, жадный до власти, заключил сделку с Пепельным владыкой..."),
    (2, "I'll give you a crown that never tarnishes. In return - only your town.", "Я дам тебе корону, что не тускнеет. Взамен — лишь твой город."),
    (1, "My town? Well... towns can be built again. Give me the crown!", "Мой город? Что ж... город можно отстроить. Давай корону!"),
    (0, "And the crown shone bright... and the streets fell empty.", "И корона засияла... а улицы опустели."),
    (1, "Where are my people? Whose king am I now?", "Где мои люди? Чей я теперь король?"),
    (2, "The ashes', Your Majesty. Only the ashes'.", "Пепла, ваше величество. Только пепла."),
    (1, "Take back your crown! Give me back the children's laughter in the square!", "Забери свою корону! Верни мне смех детей на площади!"),
    (2, "Too late... A bargain with ash cannot be undone.", "Поздно... Сделку с пеплом не отменить."),
    (1, "Then let my story warn the others.", "Тогда пусть моя история станет уроком другим."),
    (0, "Remember: a town is its people, not its crowns. Bow.", "Помните: город — это люди, а не короны. Поклон.")])

# ------------------------------------------------------------------------------------------------ speech bubbles
BUBBLES = {
    "theatre_dress": [("Where's my crown? Who took my crown?", "Где моя корона? Кто взял корону?"),
                      ("Break a leg, everyone!", "Ни пуха ни пера!"),
                      ("I hope I remember my lines...", "Только бы не забыть слова..."),
                      ("This costume is itchy. Art requires sacrifice.", "Костюм колется. Искусство требует жертв.")],
    "theatre_watch": [("Shh! It's starting!", "Тсс! Начинается!"),
                      ("Look at that costume!", "Ты посмотри, какой костюм!"),
                      ("Oh no, behind you!", "Ой, оглянись!"),
                      ("I can't believe it's our neighbour up there.", "Не верится, что это наш сосед на сцене."),
                      ("Ha-ha-ha!", "Ха-ха-ха!"),
                      ("I've got goosebumps...", "У меня мурашки..."),
                      ("I saw that ending coming!", "Чем кончится — было ясно с первой сцены!")],
    "theatre_applause": [("Bravo! Bravo!", "Браво! Браво!"),
                         ("Encore!", "Бис!"),
                         ("Best evening in years!", "Лучший вечер за много лет!"),
                         ("I'm coming again next time!", "В следующий раз приду снова!"),
                         ("The fool stole the show!", "Шут — просто звезда!")],
    "theatre_bow": [("Thank you, thank you!", "Спасибо, спасибо!"),
                    ("You were a wonderful audience!", "Вы — чудесная публика!")],
}
for sit, lines in BUBBLES.items():
    for i, line in enumerate(lines):
        TEXTS[f"bubble.hearthholm.{sit}.{i}"] = line

# ------------------------------------------------------------------------------------------------- theatre strings
TEXTS.update({
    "block.hearthholm.costume_trunk": ("Costume Trunk", "Сундук с костюмами"),
    "block.hearthholm.theatre_curtain": ("Stage Curtain", "Театральный занавес"),
    "workshop.hearthholm.theatre": ("Theatre", "Театр"),
    "blueprint.hearthholm.theatre": ("Theatre", "Театр"),
    "blueprint.hearthholm.theatre.desc": ("A playhouse with a raised stage, velvet curtains, a costume trunk backstage and rows of chairs. Every few evenings the bard stages a play with two residents in costume, and the whole town comes to watch.",
                                          "Театр: высокая сцена, бархатный занавес, сундук с костюмами за кулисами и ряды стульев. Раз в несколько вечеров бард ставит пьесу с двумя жителями в костюмах, и посмотреть приходит весь город."),
    "status.hearthholm.theatre_dressing": ("Putting on a costume", "Переодевается в костюм"),
    "status.hearthholm.theatre_acting": ("Acting on stage", "Играет на сцене"),
    "status.hearthholm.theatre_directing": ("Staging the play", "Ведёт спектакль"),
    "status.hearthholm.theatre_watching": ("Watching the play", "Смотрит спектакль"),
    "status.hearthholm.going_theatre": ("Going to the theatre", "Идёт в театр"),
    "thought.hearthholm.theatre": ("A wonderful play (+4)", "Чудесный спектакль (+4)"),
    "thought.hearthholm.theatre_star": ("Applauded on stage (+6)", "Аплодисменты на сцене (+6)"),
    "message.hearthholm.theatre_tonight": ("Tonight at the theatre of %1$s: \"%2$s\"!", "Сегодня вечером в театре %1$s — «%2$s»!"),
    "message.hearthholm.theatre_curtain_up": ("The curtain rises: \"%1$s\". Starring %2$s and %3$s.", "Занавес поднят: «%1$s». В ролях: %2$s и %3$s."),
    "message.hearthholm.theatre_done": ("\"%1$s\" is over: %2$s spectators, +%3$s renown.", "«%1$s» сыгран: зрителей — %2$s, славы +%3$s."),
    "message.hearthholm.theatre_info": ("Theatre: seats %1$s/%2$s. Next play: \"%3$s\" in %4$s day(s). %5$s", "Театр: мест %1$s/%2$s. Следующий спектакль — «%3$s» через %4$s дн. %5$s"),
    "message.hearthholm.theatre_info_tonight": ("Theatre: seats %1$s/%2$s. Tonight: \"%3$s\"! %5$s", "Театр: мест %1$s/%2$s. Сегодня вечером — «%3$s»! %5$s"),
    "message.hearthholm.theatre_need_bard": ("Needs a bard to stage plays.", "Нужен бард, чтобы ставить пьесы."),
    "message.hearthholm.theatre_need_seats": ("Needs at least %1$s seats near the stage.", "Нужно хотя бы %1$s мест для зрителей."),
    "message.hearthholm.theatre_ready": ("Ready for the show.", "Всё готово к спектаклю."),
    "message.hearthholm.theatre_none": ("The trunk must stand in a closed room (a valid building).", "Сундук должен стоять в закрытой комнате (настоящем здании)."),
    "chronicle.hearthholm.theatre": ("The theatre staged \"%1$s\" with %2$s and %3$s; %4$s came to watch.",
                                     "В театре дали «%1$s», в ролях %2$s и %3$s; зрителей — %4$s."),
    "gazette.hearthholm.headline.theatre": ("Full house! \"%3$s\" at the theatre", "Аншлаг! В театре — «%3$s»"),
    "gazette.hearthholm.headline.district": ("%1$s grows: a new district, the %3$s!", "%1$s растёт: основан новый квартал — %3$s!"),
})

# ------------------------------------------------------------------------------------------------------- districts
DISTRICT_NAMES = [("Market Row", "Торговый ряд"), ("Riverside", "Заречье"), ("Hill End", "Нагорный"), ("Crafts Lane", "Ремесленный"),
                  ("Old Mill", "Мельничный"), ("Lantern Way", "Фонарный"), ("Orchard", "Садовый"), ("Gate Ward", "Привратный"),
                  ("Bell Yard", "Колокольный"), ("Weavers' End", "Ткацкий"), ("Stonebridge", "Каменный Мост"), ("Sunny Side", "Солнечный")]
for i, name in enumerate(DISTRICT_NAMES):
    TEXTS[f"district.hearthholm.{i}"] = name
TEXTS.update({
    "district.hearthholm.numbered": ("District %1$s", "Квартал %1$s"),
    "tier.hearthholm.district": ("New district", "Новый квартал"),
    "gui.hearthholm.goals.district_title": ("Next: district %1$s (\"%2$s\")", "Следующий квартал №%1$s: «%2$s»"),
    "gui.hearthholm.goals.districts": ("Districts founded: %1$s. Residents: up to %2$s.", "Основано кварталов: %1$s. Жителей: до %2$s."),
    "gui.hearthholm.found_district": ("Found the district", "Основать квартал"),
    "goal.hearthholm.district_beds": ("Beds ready for newcomers", "Готовые кровати для новосёлов"),
    "goal.hearthholm.district_beds_tip": ("Build houses first: every bed of the town counts, the new district brings %1$s more residents.",
                                          "Сначала постройте дома: считаются все кровати города, а новый квартал приведёт ещё %1$s жителей."),
    "goal.hearthholm.district_full": ("The town is full", "Город заполнен"),
    "goal.hearthholm.district_full_tip": ("A new district is founded when the old ones are full.", "Новый квартал закладывают, когда старые заполнены."),
    "goal.hearthholm.unlock.district": ("Residents +%1$s, territory radius +%2$s blocks", "Жителей +%1$s, радиус территории +%2$s блоков"),
    "goal.hearthholm.unlock.district_maxradius": ("Residents +%1$s (the territory is at its widest)", "Жителей +%1$s (территория уже предельно широка)"),
    "message.hearthholm.district_founded": ("A new district is founded: %1$s! Up to %2$s residents now.", "Основан новый квартал — %1$s! Теперь жителей может быть до %2$s."),
    "message.hearthholm.district_not_ready": ("The town is not ready for a new district yet - see the Goals tab.", "Город пока не готов к новому кварталу — загляните во вкладку «Цели»."),
    "message.hearthholm.district_hard_cap": ("The town has reached the server's resident limit (%1$s).", "Город достиг предела жителей, заданного на сервере (%1$s)."),
    "chronicle.hearthholm.district": ("A new district was founded: %1$s. The town can now house %2$s residents.",
                                      "Основан новый квартал — %1$s. Теперь в городе может жить %2$s человек."),
})

# district ballads (two variants)
TEXTS.update({
    "ballad.hearthholm.district.0.title": ("The Song of %3$s", "Песня о квартале %3$s"),
    "ballad.hearthholm.district.0.0": ("Beyond the last fence lay meadow and stone,", "За крайним забором был луг да бурьян,"),
    "ballad.hearthholm.district.0.1": ("Now %3$s rises with roofs of its own.", "Теперь там %3$s — и крыши, и дым."),
    "ballad.hearthholm.district.0.2": ("New doors, new neighbours, new lamps in a row -", "Новые двери, соседи, огни —"),
    "ballad.hearthholm.district.0.3": ("Still %1$s, wherever its new streets go.", "И всё это %1$s, куда ни взгляни."),
    "ballad.hearthholm.district.1.title": ("A Street Without an End", "Улица без конца"),
    "ballad.hearthholm.district.1.0": ("They laid the first stone where the old road bends,", "Заложен первый камень у поворота дорог,"),
    "ballad.hearthholm.district.1.1": ("And called it %3$s - the town extends.", "И имя ему — %3$s, новый наш уголок."),
    "ballad.hearthholm.district.1.2": ("Each house that we raise is a hearth more to keep,", "Где дом поднялся, там очаг зажжён,"),
    "ballad.hearthholm.district.1.3": ("And %1$s grows wide as its roots grow deep.", "И %1$s растёт, как добрый сон."),
})
