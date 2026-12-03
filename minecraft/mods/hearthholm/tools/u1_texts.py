"""Wave U1 texts by Claude: «Cosy» - pollinating bees, evening lights, pets, housewarming, the pen farm blueprint.
Imported by gen_lang.py (T.update(u1_texts.TEXTS)). Speech bubbles are in bubbles.py (section "Wave U1").
No gendered past-tense verbs.

Placeholders:
- pet_adopted %1$s = family (head resident), %2$s = pet name, %3$s = kind (pet.hearthholm.kind.cat/dog);
  pet_lost %1$s = pet name, %2$s = family; pet_info %1$s = pet name, %2$s = kind, %3$s = family, %4$s = fed status.
- housewarming_done %1$s = new residents (list), %2$s = number of guests;
  chronicle housewarming %1$s = new residents; chronicle pet %1$s = family, %2$s = pet name, %3$s = kind.
- status lamplighter_round / lights_home / housewarming_* / pet: no args.
- gazette headline.housewarming %1$s = town, %2$s = new residents.
"""

TEXTS = {
    # ---- bees ------------------------------------------------------------------------------------------------

    # ---- evening lights --------------------------------------------------------------------------------------
    "status.hearthholm.lamplighter_round": ("Lighting the street lamps", "Зажигает уличные фонари"),
    "status.hearthholm.lamplighter_morning": ("Putting out the street lamps", "Гасит уличные фонари"),
    "status.hearthholm.lights_home": ("Lighting the candles at home", "Зажигает свечи дома"),
    "status.hearthholm.lights_home_off": ("Putting out the lights at home", "Гасит огни дома"),
    "thought.hearthholm.evening_lights": ("Cosy evening by the candlelight", "Уютный вечер при свечах"),

    # ---- pets ------------------------------------------------------------------------------------------------
    "pet.hearthholm.kind.cat": ("cat", "кошка"),
    "pet.hearthholm.kind.dog": ("dog", "собака"),
    "message.hearthholm.pet_adopted": (
        "A stray %3$s comes to the family of %1$s and stays. They name it %2$s.",
        "К семье %1$s прибилась бездомная %3$s и осталась. Её зовут %2$s."),
    "message.hearthholm.pet_lost": (
        "%1$s, the pet of the family of %2$s, is gone. The family grieves.",
        "Питомца семьи %2$s, %1$s, больше нет. Семья горюет."),
    "message.hearthholm.pet_info": ("%1$s, %2$s of the family of %3$s. %4$s", "%1$s, %2$s семьи %3$s. %4$s"),
    "message.hearthholm.pet_fed": ("Fed today.", "Сегодня накормлена."),
    "message.hearthholm.pet_hungry": ("No food for it in the warehouse today.", "Сегодня на складе для неё нет корма."),
    "message.hearthholm.pet_new_family": (
        "%1$s stays by the house and is now with the family of %2$s.",
        "%1$s остаётся у дома и теперь живёт с семьёй %2$s."),
    "thought.hearthholm.pet_new": ("A new pet at home!", "Дома завёлся питомец!"),
    "thought.hearthholm.pet_fed": ("The pet is purring at home", "Дома ласковый питомец"),
    "thought.hearthholm.pet_lost": ("Misses the lost pet", "Скучает по пропавшему питомцу"),
    "status.hearthholm.pet_heal": ("Tending the wounded pet", "Лечит раненого питомца"),
    "chronicle.hearthholm.pet": ("The family of %1$s takes in a %3$s named %2$s", "Семья %1$s приютила питомца: %3$s по имени %2$s"),

    "pet.hearthholm.name.cat.0": ("Whiskers", "Мурка"),
    "pet.hearthholm.name.cat.1": ("Ember", "Уголёк"),
    "pet.hearthholm.name.cat.2": ("Mittens", "Пушинка"),
    "pet.hearthholm.name.cat.3": ("Smudge", "Дымка"),
    "pet.hearthholm.name.cat.4": ("Biscuit", "Плюшка"),
    "pet.hearthholm.name.cat.5": ("Tansy", "Рыжик"),
    "pet.hearthholm.name.cat.6": ("Pip", "Кузя"),
    "pet.hearthholm.name.cat.7": ("Hearth", "Барсик"),
    "pet.hearthholm.name.cat.8": ("Moss", "Василиса"),
    "pet.hearthholm.name.cat.9": ("Sorrel", "Тимоша"),
    "pet.hearthholm.name.cat.10": ("Clover", "Муся"),
    "pet.hearthholm.name.cat.11": ("Nutmeg", "Маркиза"),
    "pet.hearthholm.name.dog.0": ("Rex", "Шарик"),
    "pet.hearthholm.name.dog.1": ("Bramble", "Дружок"),
    "pet.hearthholm.name.dog.2": ("Acorn", "Полкан"),
    "pet.hearthholm.name.dog.3": ("Badger", "Тузик"),
    "pet.hearthholm.name.dog.4": ("Pepper", "Жучка"),
    "pet.hearthholm.name.dog.5": ("Hazel", "Найда"),
    "pet.hearthholm.name.dog.6": ("Rusty", "Рыжий"),
    "pet.hearthholm.name.dog.7": ("Shadow", "Буян"),
    "pet.hearthholm.name.dog.8": ("Tumble", "Верный"),
    "pet.hearthholm.name.dog.9": ("Bones", "Барбос"),
    "pet.hearthholm.name.dog.10": ("Juniper", "Пират"),
    "pet.hearthholm.name.dog.11": ("Scout", "Лайка"),

    # ---- housewarming ----------------------------------------------------------------------------------------
    "status.hearthholm.housewarming_host": ("Welcoming housewarming guests", "Встречает гостей на новоселье"),
    "status.hearthholm.housewarming_guest": ("Going to a housewarming", "Идёт на новоселье"),
    "message.hearthholm.housewarming_done": (
        "Housewarming! The neighbours welcome %1$s to their new home: %2$s guests with gifts.",
        "Новоселье! Соседи поздравляют %1$s с новым домом: пришло гостей с подарками — %2$s."),
    "message.hearthholm.housewarming_soon": (
        "%1$s move into a new house: the neighbours plan a housewarming tonight.",
        "%1$s въезжают в новый дом: вечером соседи собираются на новоселье."),
    "thought.hearthholm.housewarming_host": ("Housewarming in the new home!", "Новоселье в новом доме!"),
    "thought.hearthholm.housewarming_guest": ("Happy for the new neighbours", "Рады за новых соседей"),
    "chronicle.hearthholm.housewarming": ("Housewarming: %1$s move into a new home", "Новоселье: %1$s въезжают в новый дом"),
    "gazette.hearthholm.headline.housewarming": ("Housewarming in %1$s: welcome, %2$s!", "Новоселье в %1$s: добро пожаловать, %2$s!"),

    # ---- pen farm --------------------------------------------------------------------------------------------
    "blueprint.hearthholm.pen_farm": ("Barn", "Хлев"),
    "blueprint.hearthholm.pen_farm.desc": (
        "A timber barn on a stone footing: eight stalls under a gable roof on both sides of an open walkway, hay "
        "mangers set into the walls, lanterns on the beam. Bring the animals in through the stall gates yourself: "
        "the herder tends them over the stall fences from the walkway and never opens a gate.",
        "Бревенчатый хлев на каменном основании: восемь стойл под двускатной крышей по обе стороны открытого "
        "прохода, сено в кормушках в стенах, фонари на балке. Животных заведите сами через калитки стойл: "
        "скотовод ухаживает за ними из прохода через забор и калитки не открывает."),
    "message.hearthholm.pen_farm_zone": (
        "The barn is ready: the pasture zone covers all eight stalls. Lead the animals in through the gates.",
        "Хлев готов: зона пастбища охватывает все восемь стойл. Заведите животных через калитки."),
}
