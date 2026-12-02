"""Wave T3 texts by Claude: roads between the player's towns, convoys, moving and weddings between towns, guests from
allied villages at town festivals, village feast invitations and village weddings. Imported by gen_lang.py
(T.update(t3_texts.TEXTS)). Gemini: do not rewrite these; add extra keys in gen_lang.py. No gendered past-tense verbs.

Placeholders:
- gui road_distance %1$s = blocks; road_cost %1$s = stone have, %2$s = stone needed, %3$s = marks have, %4$s = marks needed;
  convoy_line_transit %1$s = from town, %2$s = to town, %3$s = cargo summary, %4$s = days left;
  convoy_line_arrived %1$s = from, %2$s = to, %3$s = cargo, %4$s = day; village_rel %1$s = friendship;
  village_next_feast %1$s = days; roads_title %1$s = settlement;
- message road_built %1$s = other town; road_closed %1$s = other town; road_cost_missing %1$s = stone, %2$s = marks;
  road_limit %1$s = max roads; convoy_sent %1$s = to town, %2$s = cargo, %3$s = days; convoy_arrived %1$s = from town, %2$s = cargo;
  migrant_left %1$s = resident, %2$s = town; migrant_arrived %1$s = resident, %2$s = town;
  road_wedding %1$s, %2$s = the couple, %3$s = town they live in; village_guests_arrived %1$s = village, %2$s = count;
  village_feast_invite %1$s = village; village_feast_visited %1$s = village, %2$s = marks;
  village_wedding %1$s = village resident, %2$s = town resident, %3$s = village;
- chronicle road_built %1$s = other town; convoy %1$s = from, %2$s = to, %3$s = cargo; road_wedding / village_wedding as messages;
- cargo summary is built by code from item names: "%1$s x%2$s" joined with ", " (cargo_item).
"""

TEXTS = {
    # town hall Overview neighbours box and the roads screen
    "gui.hearthholm.roads_open": ("Roads and neighbours…", "Дороги и соседи…"),
    "gui.hearthholm.roads_open.tip": ("Build roads to your other towns, send convoys and see your village allies.",
                                      "Проложите дороги к своим городам, отправляйте обозы, смотрите союзные деревни."),
    "gui.hearthholm.roads_title": ("Roads of %1$s", "Дороги: %1$s"),
    "gui.hearthholm.roads_towns": ("Your towns", "Ваши города"),
    "gui.hearthholm.roads_villages": ("Villages", "Деревни"),
    "gui.hearthholm.roads_empty": ("No other towns of yours and no villages nearby yet.", "Рядом пока нет ни ваших городов, ни деревень."),
    "gui.hearthholm.road_distance": ("%1$s blocks away", "Расстояние: %1$s бл."),
    "gui.hearthholm.road_status_none": ("no road", "дороги нет"),
    "gui.hearthholm.road_status_built": ("road built", "дорога есть"),
    "gui.hearthholm.road_status_far": ("too far for a road", "слишком далеко для дороги"),
    "gui.hearthholm.road_status_limit": ("this town has all its roads", "у города уже все дороги"),
    "gui.hearthholm.road_cost": ("Stone: %1$s of %2$s, marks: %3$s of %4$s", "Камень: %1$s из %2$s, марки: %3$s из %4$s"),
    "gui.hearthholm.road_cost.tip": ("Cobblestone, gravel or stone bricks in any mix, taken from this town's warehouse.",
                                     "Булыжник, гравий или каменный кирпич в любой смеси — со склада этого города."),
    "gui.hearthholm.road_build": ("Build the road", "Проложить дорогу"),
    "gui.hearthholm.road_close": ("Close the road", "Закрыть дорогу"),
    "gui.hearthholm.road_close_confirm": ("Close the road? Convoys on the way still arrive. Click again to confirm.",
                                          "Закрыть дорогу? Обозы в пути всё равно доедут. Нажмите ещё раз, чтобы подтвердить."),
    "gui.hearthholm.road_flag_food": ("Convoys with food", "Обозы с едой"),
    "gui.hearthholm.road_flag_goods": ("Convoys with goods and building materials", "Обозы с товарами и материалами"),
    "gui.hearthholm.road_flag_migration": ("Residents may move and marry", "Жители могут переезжать и жениться"),
    "gui.hearthholm.road_path_hint": ("Builders lay a path toward this town in their spare time.",
                                      "Строители в свободное время прокладывают тропу к этому городу."),
    "gui.hearthholm.road_convoys": ("Latest convoys", "Последние обозы"),
    "gui.hearthholm.convoy_none": ("No convoys yet. They go when one town lacks what the other has in plenty.",
                                   "Обозов пока не было. Они едут, когда одному городу не хватает того, что у другого в избытке."),
    "gui.hearthholm.convoy_line_transit": ("%1$s → %2$s: %3$s (days left: %4$s)", "%1$s → %2$s: %3$s (в пути, дней: %4$s)"),
    "gui.hearthholm.convoy_line_arrived": ("%1$s → %2$s: %3$s (day %4$s)", "%1$s → %2$s: %3$s (прибыл, день %4$s)"),
    "gui.hearthholm.cargo_item": ("%1$s x%2$s", "%1$s ×%2$s"),
    "gui.hearthholm.cargo_resident": ("a resident", "житель"),
    "gui.hearthholm.village_rel": ("Friendship: %1$s", "Дружба: %1$s"),
    "gui.hearthholm.village_ally": ("Ally: sends guards in a raid and guests to your festivals",
                                    "Союзник: присылает стражу при набеге и гостей на ваши праздники"),
    "gui.hearthholm.village_not_ally": ("Not an ally yet: make friends and sign the alliance with the elder",
                                        "Пока не союзник: подружитесь и заключите союз у старейшины"),
    "gui.hearthholm.village_next_feast": ("Village feast in %1$s days", "Праздник в деревне через %1$s дн."),
    "gui.hearthholm.village_feast_today": ("Village feast today: come and visit!", "Сегодня праздник в деревне: приходите в гости!"),

    # builder status
    "status.hearthholm.laying_road": ("Laying the road", "Прокладывает дорогу"),

    # chat and overlay messages
    "message.hearthholm.road_built": ("A road to %1$s is built. Convoys can go now.", "Дорога до %1$s проложена. Теперь могут ходить обозы."),
    "message.hearthholm.road_closed": ("The road to %1$s is closed.", "Дорога до %1$s закрыта."),
    "message.hearthholm.road_cost_missing": ("The warehouse lacks materials for the road: %1$s stone and %2$s marks are needed.",
                                             "На складе не хватает материалов для дороги: нужно камня %1$s и марок %2$s."),
    "message.hearthholm.road_far": ("Come closer to the town hall to manage roads.", "Подойдите ближе к ратуше, чтобы распоряжаться дорогами."),
    "message.hearthholm.road_not_yours": ("You can only build roads between towns you run.", "Дороги можно прокладывать только между вашими городами."),
    "message.hearthholm.road_too_far": ("That town is too far for a road.", "Этот город слишком далеко для дороги."),
    "message.hearthholm.road_limit": ("A town can have at most %1$s roads.", "У города может быть не больше дорог: %1$s."),
    "message.hearthholm.convoy_sent": ("A convoy leaves for %1$s: %2$s. Days on the road: %3$s.",
                                       "Обоз уходит в %1$s: %2$s. Дней в пути: %3$s."),
    "message.hearthholm.convoy_arrived": ("A convoy from %1$s arrives: %2$s.", "Прибывает обоз из %1$s: %2$s."),
    "message.hearthholm.migrant_left": ("%1$s moves to %2$s: there is a bed and work there.", "%1$s переезжает в %2$s: там есть кровать и работа."),
    "message.hearthholm.migrant_arrived": ("%1$s arrives from %2$s to live here.", "%1$s приезжает из %2$s и остаётся жить у нас."),
    "message.hearthholm.road_wedding": ("Wedding on the road: %1$s and %2$s marry and will live in %3$s.",
                                        "Свадьба на дороге: %1$s и %2$s женятся и будут жить в %3$s."),
    "message.hearthholm.village_guests_arrived": ("Guests from %1$s come to the festival: %2$s.", "На праздник приходят гости из деревни %1$s: %2$s."),
    "message.hearthholm.village_feast_invite": ("%1$s invites you to its feast today. Follow the marker!",
                                                "Деревня %1$s зовёт вас сегодня на праздник. Идите по метке!"),
    "message.hearthholm.village_feast_visited": ("The elder of %1$s thanks you for coming and gives you %2$s marks.",
                                                 "Старейшина деревни %1$s благодарит за визит и дарит марок: %2$s."),
    "message.hearthholm.village_wedding": ("%1$s from %3$s marries %2$s and moves to your town.",
                                           "%1$s из деревни %3$s и %2$s из вашего города играют свадьбу. %1$s переезжает к вам."),

    # chronicle
    "chronicle.hearthholm.road_built": ("A road to %1$s is built", "Проложена дорога до %1$s"),
    "chronicle.hearthholm.convoy": ("A convoy from %1$s to %2$s: %3$s", "Обоз из %1$s в %2$s: %3$s"),
    "chronicle.hearthholm.road_wedding": ("%1$s and %2$s marry on the road and settle in %3$s", "%1$s и %2$s женятся на дороге и поселяются в %3$s"),
    "chronicle.hearthholm.village_wedding": ("%1$s from %3$s marries %2$s", "Свадьба с соседями: %1$s из деревни %3$s и %2$s"),
    "chronicle.hearthholm.migrant": ("%1$s moves here from %2$s", "%1$s переезжает к нам из %2$s"),

    # thoughts (mood)
    "thought.hearthholm.moved_town": ("Settling into a new town", "Обживается на новом месте"),
    "thought.hearthholm.village_guests": ("Glad to see guests from the villages", "Радуется гостям из деревень"),
}
