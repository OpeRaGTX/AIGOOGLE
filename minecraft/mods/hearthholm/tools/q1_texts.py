"""Q1 texts by Claude: the player's pet stone golem and the four town golems (flower, giant, rift, wooden).
Imported by gen_lang.py (T.update(q1_texts.TEXTS)). Bubble pools are keys bubble.hearthholm.golem.<character>.<situation>.<n>
and bubble.hearthholm.golem.kind.<kind>.<situation>.<n>; gen_lang counts them into bubbles.json.
Present tense only (no gendered past-tense verbs): several golem names are feminine in Russian."""

KINDS = {
    "pet": ("Stone Pet Golem", "Каменный голем-спутник"),
    "flower": ("Flower Golem", "Цветочный голем"),
    "giant": ("Giant Golem", "Голем-гигант"),
    "rift": ("Rift Golem", "Голем разлома"),
    "wood": ("Wooden Golem", "Деревянный голем"),
}

NAMES = {
    "pet": [("Cobble", "Булыжник"), ("Granite", "Гранитик"), ("Flint", "Кремень"), ("Boulder", "Валун"),
            ("Gravel", "Щебень"), ("Pebble", "Голыш"), ("Stony", "Камушек"), ("Basalt", "Базальт")],
    "flower": [("Daisy", "Ромашка"), ("Clover", "Клевер"), ("Forget-me-not", "Незабудка"), ("Buttercup", "Лютик"),
               ("Cornflower", "Василёк"), ("Poppy", "Мак"), ("Bluebell", "Колокольчик"), ("Peony", "Пион")],
    "giant": [("Colossus", "Колосс"), ("Anvil", "Наковальня"), ("Bastion", "Бастион"), ("Crag", "Утёс"),
              ("Copperback", "Медяк"), ("Rampart", "Вал"), ("Ram", "Таран"), ("Mountain", "Гора")],
    "rift": [("Shard", "Осколок"), ("Glimmer", "Мерцание"), ("Echo", "Эхо"), ("Prism", "Призма"),
             ("Dusk", "Сумрак"), ("Facet", "Грань"), ("Whisper", "Шёпот"), ("Spark", "Искра")],
    "wood": [("Stump", "Пень"), ("Knot", "Сучок"), ("Oakling", "Дубок"), ("Root", "Корень"),
             ("Birchy", "Берёзыч"), ("Snag", "Коряга"), ("Log", "Полено"), ("Ash", "Ясень")],
}

CHARACTERS = {
    "grumpy": ("Grumpy", "Ворчун"),
    "cheerful": ("Cheerful", "Весельчак"),
    "wise": ("Wise", "Мудрец"),
    "brave": ("Brave", "Храбрец"),
    "sleepy": ("Sleepy", "Соня"),
    "poet": ("Poet", "Поэт"),
}

# character -> situation -> [(en, ru)]
LINES = {
 "grumpy": {
  "greet": [("Woke me up. Fine.", "Разбудили. Ладно уж."), ("What now?", "Ну, чего надо?")],
  "idle": [("Too much sun today.", "Солнца сегодня многовато."), ("Everyone walks too fast.", "Все тут слишком спешат."),
           ("Hmph. Grass again.", "Хм. Опять трава."), ("I could be a wall. A nice quiet wall.", "Мог бы быть стеной. Тихой стеной.")],
  "quote": [("A stone is never late. It just never leaves.", "Камень не опаздывает. Он просто не уходит."),
            ("Happiness is a dry place to stand.", "Счастье — это сухое место, где можно постоять."),
            ("Everyone wants a golem until the golem has opinions.", "Все хотят голема, пока у голема нет своего мнения."),
            ("I grumble, therefore I am.", "Ворчу — значит, существую.")],
  "fight": [("You again? Out!", "Опять ты? Вон!"), ("Ugh. Monsters.", "Тьфу. Чудища.")],
  "hurt": [("That one stings.", "А вот это больно."), ("Watch the paint!", "Осторожно, не поцарапай!")],
  "victory": [("And stay down.", "И лежи себе."), ("Hmph. Easy.", "Хм. Делов-то.")],
  "crumble": [("Told you... too many monsters...", "Говорил же... слишком много чудищ..."), ("Bah. Fix me later.", "Тьфу. Почините потом.")],
  "repaired": [("About time.", "Давно пора."), ("Still creaky. But fine.", "Скрипит ещё. Но сойдёт.")],
  "levelup": [("Stronger. Don't make it a habit.", "Стал сильнее. Не привыкайте."), ("More work for me, then.", "Значит, работы прибавится.")],
  "follow": [("Fine. Lead on.", "Ладно. Веди."), ("Walking. Again.", "Опять идти...")],
  "stay": [("Standing here. Happily.", "Стою тут. С радостью.")],
  "patrol": [("Back to the rounds. Sigh.", "Опять обход. Эх.")],
 },
 "cheerful": {
  "greet": [("Hello, hello, hello!", "Привет-привет-привет!"), ("A new friend! That's you!", "Новый друг! Это ты!")],
  "idle": [("What a lovely day!", "Какой чудесный день!"), ("I counted the clouds. Seven!", "Посчитал облака. Семь!"),
           ("La-la-la, stomp-stomp!", "Ля-ля-ля, топ-топ!"), ("Everyone here is so nice!", "Тут все такие милые!")],
  "quote": [("A good day starts with a good stomp!", "Хороший день начинается с хорошего топота!"),
            ("Smile! Even rocks can do it.", "Улыбнись! Даже камни умеют."),
            ("Every road is fun if a friend walks with you.", "Любая дорога весёлая, если идёшь с другом."),
            ("If you fall apart, just get up in pieces!", "Рассыпался? Вставай по кусочкам!")],
  "fight": [("Ooh, a game? Tag!", "О, играем? Ты водишь!"), ("Shoo, shoo, bad monster!", "Кыш-кыш, плохое чудище!")],
  "hurt": [("Ouch! Hee-hee... ouch.", "Ой! Хи-хи... ой."), ("A scratch! Just a scratch!", "Царапинка! Всего лишь!")],
  "victory": [("We won! High five!", "Победа! Дай пять!"), ("Bye-bye, monster!", "Пока-пока, чудище!")],
  "crumble": [("Whee... I'm in bits!", "Ух... я по кусочкам!"), ("Pick me up later?", "Соберёшь меня потом?")],
  "repaired": [("Good as new! Better!", "Как новенький! Даже лучше!"), ("Thank you, thank you!", "Спасибо-спасибо!")],
  "levelup": [("I'm growing up!", "Я расту!"), ("Look, look! Stronger!", "Смотри-смотри! Сильнее!")],
  "follow": [("Adventure time!", "Время приключений!"), ("Right behind you!", "Я за тобой!")],
  "stay": [("I'll wait here! Promise!", "Жду тут! Честно!")],
  "patrol": [("Off to say hi to everyone!", "Пойду со всеми поздороваюсь!")],
 },
 "wise": {
  "greet": [("We meet. As it was meant.", "Мы встретились. Так и должно было быть."), ("Greetings, maker.", "Приветствую, создатель.")],
  "idle": [("The wind carries old stories.", "Ветер несёт старые истории."), ("Mountains are patient. So am I.", "Горы терпеливы. Я тоже."),
           ("A town is people, not walls.", "Город — это люди, а не стены."), ("Listen. The soil is talking.", "Слушай. Земля говорит.")],
  "quote": [("The strongest wall is a friend at your side.", "Самая крепкая стена — друг рядом."),
            ("Even a mountain was once a pebble that refused to roll.", "Даже гора когда-то была камешком, который не захотел катиться."),
            ("Slow steps still reach the end of the road.", "Медленные шаги тоже доходят до конца дороги."),
            ("What is broken can be mended. What is mended is wiser.", "Сломанное можно починить. Починенное становится мудрее.")],
  "fight": [("Darkness does not pass here.", "Тьма здесь не пройдёт."), ("I will teach you a lesson.", "Сейчас преподам тебе урок.")],
  "hurt": [("Pain is a teacher.", "Боль — тоже учитель."), ("A crack. It will heal.", "Трещина. Заживёт.")],
  "victory": [("Return to the dust.", "Возвращайся в прах."), ("Balance restored.", "Равновесие восстановлено.")],
  "crumble": [("I rest... for a while...", "Я отдохну... немного..."), ("Every stone falls once.", "Каждый камень однажды падает.")],
  "repaired": [("Thank you. I remember this.", "Спасибо. Я это запомню."), ("Whole again. Wiser again.", "Снова цел. Снова мудрее.")],
  "levelup": [("I understand more now.", "Теперь я понимаю больше."), ("Strength grows from patience.", "Сила растёт из терпения.")],
  "follow": [("The path calls. I follow.", "Путь зовёт. Я иду."), ("Lead, and I will guard.", "Веди, а я буду охранять.")],
  "stay": [("Stillness is also a task.", "Стоять — тоже дело.")],
  "patrol": [("I will walk among them.", "Пройдусь среди них.")],
 },
 "brave": {
  "greet": [("Ready for battle!", "К бою готов!"), ("Point me at a monster!", "Покажи мне чудище!")],
  "idle": [("Any monsters around? No? Shame.", "Чудища есть? Нет? Жаль."), ("I fear nothing! Except rust.", "Ничего не боюсь! Кроме ржавчины."),
           ("I'll guard this road with my life!", "Буду стеречь эту дорогу!"), ("Hup! Hup! Training!", "Раз-два! Тренировка!")],
  "quote": [("A hero is just a golem who did not run.", "Герой — это голем, который не убежал."),
            ("No monster is too big. Some are just taller.", "Нет чудищ слишком больших. Есть просто повыше."),
            ("I don't know the word retreat. Okay, I know it.", "Не знаю слова «отступать». Ладно, знаю."),
            ("Fear knocks. Courage opens the door. Nobody there!", "Страх стучится. Смелость открывает. А там никого!")],
  "fight": [("Charge!", "В атаку!"), ("For the town!", "За город!")],
  "hurt": [("Ha! Is that all?", "Ха! И это всё?"), ("A mere dent!", "Просто вмятина!")],
  "victory": [("Next!", "Следующий!"), ("Victory is ours!", "Победа за нами!")],
  "crumble": [("I... will... return!", "Я... ещё... вернусь!"), ("Tell them... I fought well...", "Скажите им... я бился честно...")],
  "repaired": [("Back in the fight!", "Снова в строю!"), ("Ha! Unbreakable!", "Ха! Несокрушимый!")],
  "levelup": [("Stronger! Bring them on!", "Сильнее! Пусть идут!"), ("My fists are hungry!", "Кулаки чешутся!")],
  "follow": [("Into danger? I'm in!", "Навстречу опасности? Иду!"), ("Forward!", "Вперёд!")],
  "stay": [("This spot is mine. Nobody passes!", "Это моё место. Никто не пройдёт!")],
  "patrol": [("On patrol! Eyes open!", "В дозор! Глаза открыты!")],
 },
 "sleepy": {
  "greet": [("Mm... morning already?", "М-м... уже утро?"), ("*yawn* Hello...", "*зевает* Привет...")],
  "idle": [("Just resting my eyes...", "Я просто глаза прикрою..."), ("Zzz... huh? I'm up!", "Хррр... а? Я не сплю!"),
           ("Is it nap time yet?", "Уже тихий час?"), ("Soft grass... so soft...", "Мягкая травка... мягкая...")],
  "quote": [("Never do today what a nap can solve.", "Не делай сегодня того, что решит дневной сон."),
            ("Dreams are where golems go to stretch.", "Во сне големы потягиваются."),
            ("Slow and sleepy wins the race. Eventually.", "Медленный и сонный выигрывает гонку. Когда-нибудь."),
            ("The best pillow is a warm stone.", "Лучшая подушка — тёплый камень.")],
  "fight": [("Huh? Monster? Okay...", "А? Чудище? Ну ладно..."), ("Let me sleep! Go away!", "Дай поспать! Уходи!")],
  "hurt": [("Ow... that woke me up.", "Ай... вот теперь проснулся."), ("Not nice...", "Нехорошо...")],
  "victory": [("Done. Nap now?", "Готово. Теперь спать?"), ("Shh... it's quiet again.", "Тсс... опять тихо.")],
  "crumble": [("Finally... a nap...", "Наконец-то... отдых..."), ("Wake me... when it's over...", "Разбудите... когда всё кончится...")],
  "repaired": [("Five more minutes...", "Ещё пять минуточек..."), ("I'm up, I'm up.", "Встаю, встаю.")],
  "levelup": [("Oh. Stronger. Neat.", "О. Сильнее. Здорово."), ("Grew in my sleep!", "Вырос во сне!")],
  "follow": [("Coming... slowly...", "Иду... потихоньку..."), ("Wait for me...", "Подожди меня...")],
  "stay": [("Staying? Perfect. Zzz.", "Стоять? Отлично. Хррр.")],
  "patrol": [("A little walk. Then a nap.", "Немного погуляю. Потом посплю.")],
 },
 "poet": {
  "greet": [("Behold! A new verse begins!", "Внемли! Начинается новый стих!"), ("Hello, muse of mine!", "Здравствуй, муза моя!")],
  "idle": [("Stone and sky, you and I...", "Камень, небо, ты и я..."), ("The moon rhymes with nothing.", "Луне трудно подобрать рифму."),
           ("Oh roof! Oh chimney smoke!", "О крыша! О дымок трубы!"), ("My heart is a slow drum.", "Моё сердце — медленный барабан.")],
  "quote": [("I am a poem the earth wrote in stone.", "Я — стих, что земля написала камнем."),
            ("Every footprint is a line of verse.", "Каждый след — строчка стиха."),
            ("Even the night has stars to keep it company.", "Даже у ночи есть звёзды для компании."),
            ("Home is a song you can walk inside.", "Дом — это песня, внутри которой можно жить.")],
  "fight": [("A tragic scene begins!", "Начинается трагедия!"), ("Thou shalt not pass!", "Тебе не пройти, злодей!")],
  "hurt": [("A wound! How dramatic!", "Рана! Как драматично!"), ("Alas!", "Увы мне!")],
  "victory": [("And so the villain falls!", "И пал злодей!"), ("A happy ending!", "Счастливый конец!")],
  "crumble": [("Thus ends the chapter...", "Так кончается глава..."), ("Remember my verses...", "Помните мои стихи...")],
  "repaired": [("A sequel! Wonderful!", "Продолжение! Чудесно!"), ("Reborn, like spring!", "Возрождён, как весна!")],
  "levelup": [("A new stanza of strength!", "Новая строфа силы!"), ("I grow, as legends do!", "Расту, как легенда!")],
  "follow": [("Our ballad walks on!", "Наша баллада идёт дальше!"), ("Wherever you go, I rhyme.", "Куда ты — туда и рифма.")],
  "stay": [("I shall stand here like a statue.", "Встану здесь, как статуя.")],
  "patrol": [("A stroll for inspiration!", "Прогулка за вдохновением!")],
 },
}

KIND_LINES = {
 "pet": {
  "idle": [("Where to next, friend?", "Куда дальше, друг?"), ("I carry, you lead.", "Я несу, ты ведёшь."), ("Stomp, stomp, together!", "Топ-топ, вместе!")],
  "carry": [("Put it in, I'll carry it.", "Клади, донесу."), ("My basket is your basket.", "Моя корзина — твоя корзина.")],
  "retreat": [("Too much!", "Слишком много!")],
 },
 "flower": {
  "idle": [("Smell the air! Spring!", "Чуешь? Весной пахнет!"), ("Little bees, where are you?", "Пчёлки, вы где?"), ("This patch needs colour.", "Здесь не хватает красок.")],
  "plant": [("Grow, little one!", "Расти, малыш!"), ("A flower for the town!", "Цветок для города!"), ("There. Prettier.", "Вот. Так красивее.")],
  "flee": [("Eek! A monster!", "Ой! Чудище!"), ("Run, run, run!", "Бежим-бежим!"), ("Don't step on my petals!", "Не топчи мои лепестки!")],
  "bees": [("Hello, buzzing friends!", "Привет, жужжалки!"), ("Bees love me!", "Пчёлы меня любят!"), ("Bzzz... I mean, hi!", "Ж-ж-ж... то есть привет!")],
  "retreat": [("I need a quiet room...", "Мне нужна тихая комнатка..."), ("Hiding! Hiding!", "Прячусь! Прячусь!")],
 },
 "giant": {
  "idle": [("BIG STEPS. CAREFUL STEPS.", "БОЛЬШИЕ ШАГИ. ОСТОРОЖНЫЕ ШАГИ."), ("Little one, keep watch!", "Малыш, смотри в оба!"), ("Mind the roof. And the fence.", "Осторожно, крыша. И забор.")],
  "shoot": [("Little one, shoot!", "Малыш, стреляй!"), ("Bullseye! (from the back)", "В яблочко! (со спины)"), ("Twang!", "Дзынь!")],
  "retreat": [("Too hurt. Going home to mend.", "Сильно ранен. Иду домой чиниться."), ("Fall back, little one!", "Отходим, малыш!")],
 },
 "rift": {
  "idle": [("The rift hums in me.", "Во мне гудит разлом."), ("Shards whisper of far places.", "Осколки шепчут о дальних краях."), ("I see between the stones.", "Я вижу между камней.")],
  "summon": [("Rise, shards!", "Восстаньте, осколки!"), ("Go, little spirits!", "Вперёд, духи!"), ("From the rift, to the fight!", "Из разлома — в бой!")],
  "keepaway": [("Not too close!", "Не так близко!"), ("I fight from afar.", "Я сражаюсь издалека."), ("Keep your distance, beast.", "Держись подальше, зверь.")],
  "retreat": [("My light fades...", "Мой свет гаснет...")],
 },
 "wood": {
  "idle": [("My roots itch.", "Корни чешутся."), ("Want a ride? Hop on!", "Покатать? Залезай!"), ("Creak, creak, said the golem.", "Скрип-скрип, сказал голем.")],
  "throw": [("Up you go!", "Лети!"), ("Far, far away!", "Далеко-далеко!"), ("Catch the clouds!", "Лови облака!")],
  "ride": [("Hold on to my branches!", "Держись за ветки!"), ("Where shall we walk?", "Куда пойдём?")],
  "launch": [("Fly, friend!", "Лети, друг!"), ("Wheee! You, not me.", "Уи-и-и! Ты, а не я."), ("Mind the landing!", "Мягкой посадки!")],
  "home": [("Nobody's riding. Back home.", "Никто не едет. Иду домой."), ("Back to the town, then.", "Ну, обратно в город.")],
  "retreat": [("Splinters! Going home!", "Занозы! Иду домой!"), ("Need some sap...", "Нужно смолы...")],
 },
}

REPAIR = {
    "pet": ("iron ingots or stone", "железными слитками или камнем"),
    "flower": ("bone meal, flowers or earth", "костной мукой, цветами или землёй"),
    "giant": ("iron ingots, copper ingots or an iron block", "железными или медными слитками или блоком железа"),
    "rift": ("rift shards, amethyst or redstone", "осколками разлома, аметистом или редстоуном"),
    "wood": ("logs, planks or sticks", "брёвнами, досками или палками"),
}

TIPS = {
    "golem_heart": (
        "Set on the ground: your own stone golem rises. It follows you, fights, levels up and carries what you put in its bag (Shift+click). Used on a miner it becomes the miner's golem.",
        "Поставьте на землю: поднимется ваш каменный голем. Ходит за вами, сражается, растёт в уровнях и носит вещи в сумке (Shift+ПКМ). На шахтёре станет его големом."),
    "flower_golem_heart": (
        "Set on the ground inside your town: a flower golem rises. It grows flowers, makes friends with bees, flees monsters and hides indoors at night.",
        "Поставьте на землю в своей деревне: поднимется цветочный голем. Сажает цветы, дружит с пчёлами, боится монстров и ночью прячется в домах."),
    "giant_golem_heart": (
        "Set on the ground inside your town: a giant golem rises with a little archer on its back (its arrows are its own). Huge health; retreats to a house when hurt.",
        "Поставьте на землю в своей деревне: поднимется голем-гигант с маленьким лучником на спине (стрелы свои). Очень много здоровья, раненый отступает к дому."),
    "rift_golem_heart": (
        "Set on the ground inside your town: a rift golem rises. It keeps away from monsters and summons two shard spirits that strike a few times and fade.",
        "Поставьте на землю в своей деревне: поднимется голем разлома. Держит дистанцию и призывает двух осколковых духов, которые бьют несколько раз и исчезают."),
    "wood_golem_heart": (
        "Set on the ground inside your town: a wooden golem rises. It hurls monsters far away. Ride it (click), hold and release Jump to be hurled where you look.",
        "Поставьте на землю в своей деревне: поднимется деревянный голем. Швыряет монстров далеко. На нём можно ездить (ПКМ), а зажав и отпустив прыжок — улететь, куда смотрите."),
}

ITEM_NAMES = {
    "flower_golem_heart": ("Flower Golem Heart", "Сердце цветочного голема"),
    "giant_golem_heart": ("Giant Golem Heart", "Сердце голема-гиганта"),
    "rift_golem_heart": ("Rift Golem Heart", "Сердце голема разлома"),
    "wood_golem_heart": ("Wooden Golem Heart", "Сердце деревянного голема"),
}

KIND_DESC = {
    "pet": ("Your companion: follows you, fights, carries your things.", "Ваш спутник: ходит за вами, дерётся, носит вещи."),
    "flower": ("Grows flowers, befriends bees, hides from monsters and at night.", "Сажает цветы, дружит с пчёлами, прячется от монстров и ночью."),
    "giant": ("Stomps foes; the little archer on its back shoots them.", "Топчет врагов; маленький лучник на спине стреляет по ним."),
    "rift": ("Keeps its distance and summons shard spirits.", "Держит дистанцию и призывает осколковых духов."),
    "wood": ("Hurls monsters far. Ride it; Jump hurls you where you look.", "Швыряет монстров вдаль. Можно ездить; прыжок метает вас, куда смотрите."),
}

TEXTS = {
    "entity.hearthholm.shard_spirit": ("Shard Spirit", "Осколковый дух"),
    "message.hearthholm.tgolem_need_town": ("This heart only answers inside your town.", "Это сердце откликается только на земле вашей деревни."),
    "message.hearthholm.tgolem_no_room": ("There is no room here for the golem to stand.", "Здесь голему негде встать."),
    "message.hearthholm.tgolem_not_yours": ("This golem does not answer to you.", "Этот голем вас не слушается."),
    "message.hearthholm.tgolem_made": ("%s rises and looks around the town.", "%s поднимается и оглядывает деревню."),
    "message.hearthholm.pet_golem_made": ("%s rises beside you. Your own stone golem!", "Рядом с вами поднимается %s — ваш собственный каменный голем!"),
    "message.hearthholm.tgolem_dormant": ("%s lies crumbled: mend it first.", "%s лежит грудой: сначала почините."),
    "message.hearthholm.tgolem_crumbled": ("%1$s crumbles at %2$s %3$s %4$s (it glows through walls). Mend it with %5$s, or the smith will bring them.",
                                            "%1$s рассыпается на %2$s %3$s %4$s (груда светится сквозь стены). Почините %5$s — или кузнец принесёт их сам."),
    "message.hearthholm.tgolem_levelup": ("%s reaches level %s!", "%s достигает %s-го уровня!"),
    "gui.hearthholm.golem.level": ("Level %s", "Уровень %s"),
    "gui.hearthholm.golem.xp": ("Experience %s / %s", "Опыт %s / %s"),
    "gui.hearthholm.golem.xp_max": ("Top level", "Высший уровень"),
    "gui.hearthholm.golem.health": ("Strength %s / %s", "Прочность %s / %s"),
    "gui.hearthholm.golem.character": ("Character: %s", "Характер: %s"),
    "gui.hearthholm.golem.mode": ("Order: %s", "Приказ: %s"),
    "gui.hearthholm.golem.mode.0": ("patrol the town", "патрулировать деревню"),
    "gui.hearthholm.golem.mode.1": ("follow", "идти следом"),
    "gui.hearthholm.golem.mode.2": ("stay here", "стоять здесь"),
    "gui.hearthholm.golem.dormant": ("Crumbled - mend it with %s", "Рассыпан — почините %s"),
    "gui.hearthholm.golem.retreating": ("Mending at a house", "Чинится у дома"),
    "gui.hearthholm.golem.follow": ("With me!", "За мной!"),
    "gui.hearthholm.golem.patrol": ("Patrol", "Патруль"),
    "gui.hearthholm.golem.stay": ("Stay", "Стоять"),
    "gui.hearthholm.golem.bag": ("Bag", "Сумка"),
    "gui.hearthholm.golem.ride": ("Ride", "Оседлать"),
    "gui.hearthholm.golem.close": ("Close", "Закрыть"),
    "gui.hearthholm.golem.power": ("Hurl: up to %s blocks", "Бросок: до %s блоков"),
    "gui.hearthholm.golem.spirits": ("Spirits strike %s times", "Духи бьют %s раз"),
    "gui.hearthholm.golem.arrows": ("Archer: arrows of its own", "Лучник: стрелы свои"),
    "gui.hearthholm.golem.bag_load.0": ("Bag: empty", "Сумка: пустая"),
    "gui.hearthholm.golem.bag_load.1": ("Bag: a few things", "Сумка: немного вещей"),
    "gui.hearthholm.golem.bag_load.2": ("Bag: half full", "Сумка: наполовину полна"),
    "gui.hearthholm.golem.bag_load.3": ("Bag: almost full", "Сумка: почти полна"),
    "gui.hearthholm.golem.flowers": ("Plants a flower every ~%s s", "Сажает цветок каждые ~%s с"),
}

for k, (en, ru) in KINDS.items():
    TEXTS[f"entity.hearthholm.{k}_golem"] = (en, ru)
    TEXTS[f"item.hearthholm.{k}_golem_spawn_egg"] = (en + " Spawn Egg", "Яйцо призыва: " + ru[0].lower() + ru[1:])
    TEXTS[f"golem.hearthholm.repair.{k}"] = REPAIR[k]
    TEXTS[f"gui.hearthholm.golem.desc.{k}"] = KIND_DESC[k]
    assert len(NAMES[k]) == 8, k
    for i, (en_n, ru_n) in enumerate(NAMES[k]):
        TEXTS[f"golem.hearthholm.name.{k}.{i}"] = (en_n, ru_n)
TEXTS["item.hearthholm.shard_spirit_spawn_egg"] = ("Shard Spirit Spawn Egg", "Яйцо призыва: осколковый дух")
for k, v in ITEM_NAMES.items():
    TEXTS[f"item.hearthholm.{k}"] = v
for k, v in TIPS.items():
    TEXTS[f"item.hearthholm.{k}.tip"] = v
for c, v in CHARACTERS.items():
    TEXTS[f"golem.hearthholm.character.{c}"] = v
SITUATIONS = ["greet", "idle", "quote", "fight", "hurt", "victory", "crumble", "repaired", "levelup", "follow", "stay", "patrol"]
for c, sits in LINES.items():
    assert set(sits) == set(SITUATIONS), (c, set(SITUATIONS) ^ set(sits))
    for sit, lines in sits.items():
        for i, (en, ru) in enumerate(lines):
            TEXTS[f"bubble.hearthholm.golem.{c}.{sit}.{i}"] = (en, ru)
for k, sits in KIND_LINES.items():
    for sit, lines in sits.items():
        for i, (en, ru) in enumerate(lines):
            TEXTS[f"bubble.hearthholm.golem.kind.{k}.{sit}.{i}"] = (en, ru)
