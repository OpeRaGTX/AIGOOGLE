"""Wave B1 texts by Claude: the bard's ballads, the town gazette and the speech lines of the bard, his listeners and the
gazette readers. Imported by gen_lang.py (T.update(b1_texts.TEXTS)). Gemini: do not rewrite these; add new keys elsewhere.

Placeholders (Minecraft %n$s): %1$s = the town, %2$s = the person of the story (a hero, the founder, a leader, the first
of a couple), %3$s = the thing of the story (a great building, a fort, a village, a festival, the second of a couple,
an expedition's destination). Lines avoid gendered past-tense verbs, so any name fits.
"""

TEXTS = {}


def ballad(kind, n, title, lines):
    """title and lines are (en, ru) pairs; four lines per ballad."""
    TEXTS[f"ballad.hearthholm.{kind}.{n}.title"] = title
    for i, line in enumerate(lines):
        TEXTS[f"ballad.hearthholm.{kind}.{n}.{i}"] = line


# ---------------------------------------------------------------------------------------------------------- ballads
ballad("founded", 0, ("The Song of %1$s's Founding", "Песнь об основании: %1$s"), [
    ("A lone fire was lit where the wild wind blew,", "Глухие края — ни дорог, ни жилья,"),
    ("%2$s kept it burning the long night through.", "Но %2$s разжигает очаг — и оживает земля."),
    ("Where wolves once howled and the brambles grew,", "Где ветер выл и рыскал зверь лесной,"),
    ("Now %1$s stands, and its hearth is true.", "Теперь %1$s стоит, наш дом родной.")])
ballad("founded", 1, ("The First Hearth", "Первый очаг"), [
    ("One spark, one night, and the silence deep,", "Одна лишь искра, ночь и тишина —"),
    ("But %2$s had a promise to keep.", "Но %2$s её хранит — и вот уж не одна."),
    ("Now round that fire the neighbours meet:", "С тех пор у очага нас всё больше вокруг,"),
    ("In %1$s, no stranger walks the street.", "И каждый в %1$s — сосед и друг.")])

ballad("raid_won", 0, ("The Ballad of the Ash Night", "Баллада о пепельной ночи"), [
    ("Out of the Rift came the ash and the smoke,", "Из Разлома ползли пепел и дым,"),
    ("But %1$s held, and it did not break.", "Но %1$s стоял — и стоял не один."),
    ("%2$s stood at the gate till the dawn,", "%2$s — у самых ворот до зари,"),
    ("And their cruel fires were cold and gone.", "Пока не погасли их злые костры.")])
ballad("raid_won", 1, ("The Song of the Defenders of %1$s", "Песнь о защитниках: %1$s"), [
    ("The ash horn blew and the ground did shake,", "Трубил пепельный рог, и дрожала земля,"),
    ("But no wall of ours did the raiders take.", "Но крепче огня оказалась семья."),
    ("Shoulder to shoulder the townsfolk stood,", "Плечом к плечу стоял у стен народ,"),
    ("And %2$s in front, as a hero should.", "А впереди — %2$s, и враг не прошёл вперёд.")])

ballad("raid_lost", 0, ("A Lament for the Day of Ash", "Плач о пепельном дне"), [
    ("Black was the day and the ash fell like snow,", "Был чёрным день: шёл пепел, словно снег,"),
    ("The roofs were burning, the fires burned low.", "Горели крыши, и не спал никто из всех."),
    ("But %1$s will rise, as it rose before:", "Но %1$s поднимется — так было и в былом:"),
    ("What fire has taken, we'll build once more.", "Мы снова выстроим, что отнял враг огнём.")])
ballad("raid_lost", 1, ("The Song of What Did Not Burn", "Песнь о том, что не сгорело"), [
    ("The barn has burned and the wall is black,", "Сгорел амбар, обуглилась стена,"),
    ("But friendship and spring are not burned to the back.", "Но не сгорела в нас ни дружба, ни весна."),
    ("\"Take up the axes!\" %2$s cried,", "Но вот %2$s берётся за топор —"),
    ("And %1$s has been rebuilding with pride.", "И %1$s отстраивается с тех пор.")])

ballad("fallen_hero", 0, ("In Memory: %2$s", "Память: %2$s"), [
    ("There's a name we sing by the hearth at night:", "Есть имя, что поют у очага:"),
    ("\"%2$s!\" — and the ash folk shrink from the light.", "«%2$s» — и дрогнет пепельный враг."),
    ("Gone into legend, to stone and to song,", "Ушло в легенду, в камень и в напев,"),
    ("In %1$s it lives, and it lives on strong.", "Но в %1$s живёт, не отгорев.")])
ballad("fallen_hero", 1, ("A Lullaby of the Brave Heart", "Колыбельная о храбром сердце"), [
    ("Sleep, little one, the wall keeps us warm —", "Спи, малыш, за стеною тепло —"),
    ("A brave heart stood between us and harm.", "Это храброе сердце нас всех сберегло."),
    ("The name was %2$s. Hold it near:", "Имя — %2$s. Запомни его:"),
    ("While we remember, there's nothing to fear.", "Пока его помнят, не страшно ничего.")])

ballad("great_work", 0, ("The Song of the Great Building", "Песнь о великой постройке"), [
    ("Stone upon stone and beam upon beam,", "Камень на камень, бревно за бревном,"),
    ("By day and by night we worked at the dream.", "Год мы трудились и ночью и днём."),
    ("Now %3$s rises over %1$s high —", "Над %1$s теперь — %3$s до небес,"),
    ("Let the travellers marvel as they pass by!", "Пусть же дивятся и люди, и лес!")])
ballad("great_work", 1, ("In Praise of the Masters", "Хвала мастерам"), [
    ("The saws were singing, the hammers rang,", "Пели пилы, звенел молоток,"),
    ("Everyone carried a stone as they sang.", "Каждый принёс хоть один кирпичок."),
    ("And there stands %3$s, our pride and our art:", "И вот стоит %3$s — гордость и честь:"),
    ("Know, traveller, %1$s has masters at heart!", "Знай, путник, в %1$s мастера есть!")])

ballad("fort", 0, ("The Song of the Taken Fort", "Песнь о взятой крепости"), [
    ("On the hill stood a fort of ash and of stone,", "На холме стоял чёрный пепельный форт,"),
    ("And the ash lord boasted of it as his own.", "И гордился им пепельный лорд."),
    ("But %2$s came with a band of the bold —", "Но %2$s с отрядом пришли лихим —"),
    ("Now there's only the wind and the ashes cold.", "И теперь там лишь ветер да дым.")])
ballad("fort", 1, ("The Song of the Freed", "Песнь об освобождённых"), [
    ("Our friends were locked in the fort's dark keep,", "За решёткой томились в форте друзья,"),
    ("But we would not sit by and sleep.", "Но сидеть сложа руки было нельзя."),
    ("The gates gave way to a shoulder's blow,", "Пали ворота от удара плечом —"),
    ("And the prisoners walked out into the glow.", "И пленники вышли, и всё нипочём.")])

ballad("village", 0, ("The Song of Good Neighbours", "Песнь о дружбе соседей"), [
    ("Past the forest and river our neighbours dwell,", "За лесом и речкой — соседний народ,"),
    ("They came as guests and we feasted well.", "Пришли они в гости, и пир у ворот."),
    ("%1$s and %3$s are one family now,", "%1$s и %3$s — отныне одна семья:"),
    ("In trouble and feast, side by side, we vow.", "В беде и на празднике — рядом друзья.")])
ballad("village", 1, ("The Song of the Messenger", "Песнь о гонце"), [
    ("A messenger ran: \"Help us, the ash is here!\"", "Прибежал гонец: «Помогите, беда!»"),
    ("And %1$s answered: \"We're coming, no fear!\"", "И %1$s ответил: «Конечно! Всегда!»"),
    ("Since then %3$s and we share one flame,", "С тех пор между нами — открытый очаг,"),
    ("And the ash and the dark are our only foe's name.", "И общий наш враг — только пепельный мрак.")])

ballad("festival", 0, ("A Song from the Feast", "Песня с праздника"), [
    ("The drum is booming, the people dance,", "Гремит барабан, и пляшет народ,"),
    ("%3$s is here, so take your chance!", "Сегодня — %3$s, веселье идёт!"),
    ("Mead in the mugs and cheese on the board,", "В кружках медовуха, на скатерти — сыр,"),
    ("All %1$s feasting in one accord!", "Весь %1$s сегодня — один большой пир!")])
ballad("festival", 1, ("The Ring Dance", "Хоровод"), [
    ("Join hands, join hands, and into the ring,", "Взялись за руки — и в круг, и в пляс,"),
    ("The moon over %1$s hears us sing.", "Луна над %1$s смотрит на нас."),
    ("A hard year it was — but tonight, who cares?", "Пусть год был трудным — сегодня не в счёт:"),
    ("%3$s has come, and joy is in the air!", "Сегодня — %3$s, и сердце поёт!")])

ballad("wedding", 0, ("A Wedding Song", "Свадебная песня"), [
    ("Ring out, bell, over field and hill:", "Звени, колокол, на всю округу:"),
    ("%2$s and %3$s have said \"I will!\"", "%2$s и %3$s нашли друг друга!"),
    ("May their house be warm and their table wide,", "Пусть дом их будет полон тепла,"),
    ("Bread in the oven and kindness inside.", "А в печке — хлеба, а в сердце — добра.")])
ballad("wedding", 1, ("The Song of Two Hearths", "Песнь о двух очагах"), [
    ("Two little fires burned far apart,", "Два огонька горели врозь,"),
    ("But together they burn with a brighter heart.", "Но вместе ярче — так повелось."),
    ("%2$s and %3$s, one family new —", "%2$s и %3$s — теперь одна семья,"),
    ("Make merry, %1$s, the whole night through!", "Гуляй же, %1$s, шумите, друзья!")])

ballad("expedition", 0, ("The Song of the Long March", "Песнь о дальнем походе"), [
    ("Over the hills where no foot had been,", "Ушли за холмы, где не ступала нога,"),
    ("Through storm and through marsh and through ice unseen,", "Сквозь бури, болота, сквозь лёд и снега."),
    ("%2$s leads them there and back again,", "Ведёт их %2$s — туда и назад,"),
    ("And home they come, rich men and women then!", "И вот они дома, и каждый богат!")])
ballad("expedition", 1, ("The Wanderer's Song", "Песнь путника"), [
    ("The road is long and the pack is light,", "Дорога длинна, и котомка пуста,"),
    ("But far-off places call day and night.", "Но манят в дорогу чужие места."),
    ("The band is back, and %1$s feasts —", "Вернулся отряд, и в %1$s — пир:"),
    ("They have tales to tell of the world and its beasts!", "Им есть что поведать про огромный мир!")])

ballad("generic", 0, ("The Song of %1$s", "Песнь о %1$s"), [
    ("There's a town called %1$s, small but alive,", "Есть на свете %1$s — небольшой, но живой,"),
    ("Where the chimneys smoke and the gardens thrive,", "Где дым из трубы и очаг золотой,"),
    ("Where every neighbour knows your face,", "Где каждый знает соседа в лицо"),
    ("And a song can reach any porch in the place.", "И песня летит на любое крыльцо.")])

TEXTS.update({
    "ballad.hearthholm.book_author": ("%1$s, the bard of %2$s", "%1$s, бард из %2$s"),
    "ballad.hearthholm.book_footer": ("Sung in %1$s on day %2$s.", "Спето в %1$s, день %2$s."),
})

# ---------------------------------------------------------------------------------------------------------- gazette
TEXTS.update({
    "gazette.hearthholm.masthead": ("The %1$s Herald", "Вестник: %1$s"),
    "gazette.hearthholm.issue": ("Issue %1$s · day %2$s", "Выпуск %1$s · день %2$s"),
    "gazette.hearthholm.section.headline": ("Front page", "Главное"),
    "gazette.hearthholm.section.news": ("News of the week", "Новости недели"),
    "gazette.hearthholm.section.gossip": ("Overheard at the well", "Слухи у колодца"),
    "gazette.hearthholm.section.ads": ("Notices", "Объявления"),
    "gazette.hearthholm.section.almanac": ("Almanac", "Календарь"),
    "gazette.hearthholm.footer": ("Pinned to the notice board by the town hall. Price: one smile.",
                                  "Висит на доске вестей у ратуши. Цена — одна улыбка."),
    "gazette.hearthholm.no_issue": ("The first issue comes out at the end of the week.",
                                    "Первый выпуск выйдет в конце недели."),
    "gazette.hearthholm.archive": ("Earlier issues", "Прошлые выпуски"),
    "gazette.hearthholm.news_line": ("Day %1$s. %2$s", "День %1$s. %2$s"),
    "gazette.hearthholm.no_news": ("Nothing worth the ink this week.", "На этой неделе ничего такого, на что стоит тратить чернила."),
    # front page, one per chronicle kind (+ quiet)
    "gazette.hearthholm.headline.founded": ("A new hearth is lit: %1$s is founded!", "Зажжён новый очаг: основано поселение %1$s!"),
    "gazette.hearthholm.headline.tier": ("%1$s grows: it is a %3$s now!", "%1$s растёт: теперь это %3$s!"),
    "gazette.hearthholm.headline.raid_won": ("Raid beaten off! The defenders held the gate", "Набег отбит! Защитники удержали ворота"),
    "gazette.hearthholm.headline.raid_lost": ("A black day: the raid has hurt the town", "Чёрный день: набег нанёс городу урон"),
    "gazette.hearthholm.headline.fallen_hero": ("The town mourns a hero: %2$s", "Город скорбит о герое: %2$s"),
    "gazette.hearthholm.headline.fallen": ("Sad news: %2$s is no longer with us", "Печальная весть: %2$s — теперь лишь в нашей памяти"),
    "gazette.hearthholm.headline.great_work": ("It is finished! %3$s is the pride of the town", "Достроено! %3$s — гордость города"),
    "gazette.hearthholm.headline.fort": ("An ash fort has fallen!", "Пепельный форт пал!"),
    "gazette.hearthholm.headline.village": ("Friends beyond the forest: an alliance with %3$s", "Друзья за лесом: союз с деревней %3$s"),
    "gazette.hearthholm.headline.festival": ("%3$s was a feast to remember", "Праздник «%3$s» удался на славу"),
    "gazette.hearthholm.headline.fair": ("The fair: results and winners", "Ярмарка: итоги и победители"),
    "gazette.hearthholm.headline.wedding": ("A wedding! %2$s and %3$s said \"yes\"", "Свадьба! %2$s и %3$s сказали «да»"),
    "gazette.hearthholm.headline.birth": ("Welcome to the world, %2$s!", "Добро пожаловать в мир, %2$s!"),
    "gazette.hearthholm.headline.grown": ("Yesterday a child, today a worker: %2$s", "Вчера ребёнок — сегодня работник: %2$s"),
    "gazette.hearthholm.headline.expedition": ("The expedition is back from %3$s", "Экспедиция вернулась: %3$s"),
    "gazette.hearthholm.headline.master": ("A new master of the craft: %2$s", "Новый мастер своего дела: %2$s"),
    "gazette.hearthholm.headline.repair": ("The craftsmen have mended the town's wounds", "Мастера залатали раны города"),
    "gazette.hearthholm.headline.quiet": ("A quiet week: all is well in %1$s", "Тихая неделя: в %1$s всё спокойно"),
    "gazette.hearthholm.headline.ballad": ("New song! The bard has made \"%3$s\"", "Новая песня! Бард сложил «%3$s»"),
    # gossip: %1$s and %2$s are two residents
    "gazette.hearthholm.gossip.0": ("They say %1$s and %2$s sit side by side at the tavern more and more. Coincidence?",
                                    "Говорят, %1$s и %2$s всё чаще сидят рядом в таверне. Неспроста?"),
    "gazette.hearthholm.gossip.1": ("%1$s and %2$s argued at the well again. The neighbours had to step in.",
                                    "%1$s и %2$s опять что-то не поделили у колодца. Соседям пришлось разнимать."),
    "gazette.hearthholm.gossip.2": ("Someone saw %1$s secretly feeding a stray cat behind the warehouse.",
                                    "Кто-то видел, как %1$s тайком подкармливает бездомного кота за складом."),
    "gazette.hearthholm.gossip.3": ("Rumour has it %1$s bakes the best pie around. %2$s strongly disagrees.",
                                    "Ходят слухи, что у %1$s самый вкусный пирог в округе. Но у %2$s на этот счёт своё мнение."),
    "gazette.hearthholm.gossip.4": ("%1$s swears there were lights at the old ruins last night.",
                                    "%1$s клянётся, что прошлой ночью у старых руин горели огни."),
    "gazette.hearthholm.gossip.5": ("%1$s sings at work so loudly that %2$s complains to the neighbours.",
                                    "%1$s поёт за работой так громко, что %2$s жалуется соседям."),
    "gazette.hearthholm.gossip.6": ("%2$s is teaching %1$s the tricks of the trade. Will the pupil outdo the master?",
                                    "%2$s учит %1$s тонкостям ремесла. Превзойдёт ли ученик учителя?"),
    "gazette.hearthholm.gossip.7": ("%1$s has been seen staring at the stars for hours. Dreaming of far roads?",
                                    "%1$s часами смотрит на звёзды. Мечтает о дальних дорогах?"),
    # notices
    "gazette.hearthholm.ad.lacks": ("%1$s is looking for: %2$s. Ask at the workshop.", "%1$s ищет: %2$s. Спросить в мастерской."),
    "gazette.hearthholm.ad.beds": ("The town hall announces: free beds for newcomers — %1$s.", "Ратуша объявляет: свободных кроватей для новосёлов — %1$s."),
    "gazette.hearthholm.ad.caravan": ("The caravan is expected in %1$s days.", "Караван ожидается через %1$s дн."),
    "gazette.hearthholm.ad.goods": ("For sale at the warehouse: %1$s.", "На складе продаётся: %1$s."),
    "gazette.hearthholm.ad.request": ("%1$s asks for a favour: %2$s.", "%1$s просит помочь: %2$s."),
    # almanac
    "gazette.hearthholm.almanac.season": ("Season: %1$s, day %2$s of %3$s.", "Сезон: %1$s, день %2$s из %3$s."),
    "gazette.hearthholm.almanac.festival": ("%1$s in %2$s days.", "До праздника «%1$s» — %2$s дн."),
    "gazette.hearthholm.almanac.weather.clear": ("Clear skies are expected.", "Ожидается ясная погода."),
    "gazette.hearthholm.almanac.weather.rain": ("Take an umbrella: rain is coming.", "Берите плащи: идут дожди."),
    "gazette.hearthholm.almanac.weather.snow": ("Snow on the roofs — keep the stoves warm.", "Снег на крышах — топите печи."),
})

# ---------------------------------------------------------------------------------------------------------- speech lines
def bubbles(sit, lines):
    for i, line in enumerate(lines):
        TEXTS[f"bubble.hearthholm.{sit}.{i}"] = line


bubbles("bard_announce", [("Gather round! A new song tonight!", "Собирайтесь! Сегодня новая песня!"),
                          ("Who wants a ballad? Come closer!", "Кто хочет балладу? Подходите ближе!"),
                          ("Quiet, please, the song begins…", "Тише, тише, начинаю…")])
bubbles("bard_compose", [("Hm… what rhymes with \"ash\"?", "Хм… что рифмуется с «пеплом»?"),
                         ("This chronicle is full of songs!", "Эта хроника полна песен!"),
                         ("One more line and it's done.", "Ещё строчка — и готово.")])
bubbles("ballad_listen", [("Bravo!", "Браво!"), ("One more verse!", "Ещё куплет!"), ("Oh, I'm in tears…", "Эх, до слёз…"),
                          ("That's about us!", "Это же про нас!"), ("Sing it again tomorrow!", "Спой завтра ещё раз!")])
bubbles("gazette_read", [("Let's see what's new…", "Посмотрим, что нового…"), ("Ha! They wrote about me!", "Ха! Про меня написали!"),
                         ("The caravan is coming soon, good.", "Скоро караван — это хорошо."),
                         ("Gossip again… who writes this?", "Опять сплетни… кто это пишет?")])
bubbles("hero_of_ballad", [("They sing about me? Oh my…", "Про меня поют? Ну надо же…"),
                           ("Don't make it sound bigger than it was!", "Ну не так уж всё было героически!")])
