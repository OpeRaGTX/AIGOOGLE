"""Wave R2 texts by Claude: «Outings» - the "With me!" button (miner companion, fighters), the herder's hunt, the guard's torches.
Imported by gen_lang.py (T.update(r2_texts.TEXTS)). No gendered past-tense verbs.

Placeholders: message companion_* %1$s = settler name, %2$s = party size limit; companion_home_* %1$s = settler name;
status companion_ore %1$s = ore block; hunting %1$s = animal.
"""

TEXTS = {
    # ---- "With me!" button on the settler screen ----------------------------------------------------------------
    "gui.hearthholm.companion": ("With me!", "Со мной!"),
    "gui.hearthholm.companion_release": ("Release", "Отпустить"),
    "gui.hearthholm.companion_release_tip": ("Let the settler go back home and to work.", "Отпустить жителя домой, к своей работе."),
    "gui.hearthholm.companion_tip_fighter": (
        "Take this fighter along: follows you, fights at your side and answers the horn like the rest of your party.",
        "Взять бойца с собой: идёт следом, сражается рядом и слушается рога вместе с остальным отрядом."),
    "gui.hearthholm.companion_tip_miner": (
        "Take the miner along: follows you, puts torches in dark places, carries loot in the backpack and digs the ore it sees. "
        "Goes home alone when the backpack is full or health is low.",
        "Взять шахтёра с собой: идёт следом, ставит факелы в темноте, носит добычу в рюкзаке и копает руду, которую видит. "
        "Сам уходит домой, когда рюкзак полон или мало здоровья."),
    "message.hearthholm.companion_released": ("%s heads back home.", "%s возвращается домой."),
    "message.hearthholm.companion_cannot": ("%s cannot come along right now.", "%s сейчас не может пойти с вами."),
    "message.hearthholm.companion_taken": ("%s is already in someone's party.", "%s уже в чьём-то отряде."),
    "message.hearthholm.companion_full": ("Your party is full (%2$s at most).", "Отряд уже полный (не больше %2$s)."),
    "message.hearthholm.companion_fighter": ("%s is with you! Blow the horn to call the whole party.", "%s с вами! Рог созывает весь отряд."),
    "message.hearthholm.companion_miner": ("%s is with you: torches, loot and ore are on the miner now.",
                                           "%s с вами: факелы, добыча и руда теперь на шахтёре."),
    "message.hearthholm.companion_home_full": ("%s has a full backpack and heads home to unload.", "У жителя %s полный рюкзак - уходит домой разгружаться."),
    "message.hearthholm.companion_home_hurt": ("%s is badly hurt and heads home.", "%s: слишком много ран, уходит домой."),
    "status.hearthholm.companion_loot": ("Picking up loot", "Подбирает добычу"),
    "status.hearthholm.companion_ore": ("Digging %s", "Копает: %s"),

    # ---- herder's hunt -------------------------------------------------------------------------------------------
    "status.hearthholm.hunting": ("Hunting: %s", "Охотится: %s"),
    "status.hearthholm.hunting_roam": ("Tracking game around the town", "Выслеживает дичь в округе"),

    # ---- guard lights the town ----------------------------------------------------------------------------------
    "status.hearthholm.lighting_town": ("Lighting dark corners of the town", "Освещает тёмные углы города"),
    "status.hearthholm.fetching_torches": ("Fetching torches", "Берёт факелы"),
}
