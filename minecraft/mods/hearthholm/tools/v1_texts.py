"""Wave V1 texts by Claude: «Neighbours» - peaceful multiplayer between towns of different players (relations, embassy,
roads, trade treaty, parcels, trading post, weddings, migrants, students, raid aid, festival guests, the weekly contest,
the union stone, guest rights). Imported by gen_lang.py (T.update(v1_texts.TEXTS)). No gendered past-tense verbs.

Placeholders:
- %1$s is usually the other town, %2$s its owner (player name).
- relation names: gui.hearthholm.relation.<0..3>; use them as %N$s arguments (Component).
- embassy_inbox_waiting %1$s = number of proposals.
- relation_up %1$s = town, %2$s = relation name; relation_down %1$s = town, %2$s = new relation name.
- proposal_* lines (inbox) %1$s = town, %2$s = owner; wedding %3$s/%4$s = the two residents; student %3$s = apprentice,
  %4$s = profession; road %3$s = stone, %4$s = marks (each side's half).
- embassy_points %1$s = points, %2$s = max; embassy_need_points %1$s = points needed.
- cooldown %1$s = days left; road_half_cost %1$s stone, %2$s marks.
- treaty_sent %1$s = town, %2$s = cargo summary, %3$s = marks; treaty_paid %1$s = town, %2$s = marks.
- parcel_sent/parcel_arrived %1$s = town, %2$s = cargo summary (Convoys.cargoSummary), %3$s = marks.
- lot_line %1$s = item (count x name), %2$s = price; lot_bought %1$s = item, %2$s = town, %3$s = price;
  lot_sold %1$s = item, %2$s = town, %3$s = price.
- student_sent %1$s = resident, %2$s = town, %3$s = days; student_back %1$s = resident, %2$s = xp.
- aid_alert %1$s = town under attack; aid_sent %1$s = fighters, %2$s = town; aid_arrived %1$s = fighters, %2$s = town;
  aid_back %1$s = fighters, %2$s = town; aid_helper_name %1$s = resident name, %2$s = home town.
- feast_invite %1$s = town, %2$s %3$s %4$s = x y z of the square; feast_gift %1$s = town, %2$s = marks;
  neighbour_guests_arrived %1$s = number of guests, %2$s = town.
- contest_week %1$s = category, %2$s = days left; contest_row %1$s = place, %2$s = town, %3$s = score;
  contest_won %1$s = category, %2$s = score; contest_result %1$s = place, %2$s = category, %3$s = winner;
  contest_banner_name %1$s = category, %2$s = week number.
- union_stone_done %1$s = other town; union_stone_far %1$s = blocks, %2$s = max; union_need %1$s/%2$s = blocks have/need.
- chronicle: relation %1$s = town, %2$s = relation; trade %1$s = town, %2$s = cargo; parcel %1$s = town, %2$s = cargo;
  aid %1$s = town, %2$s = fighters; contest %1$s = place, %2$s = category; union %1$s = town;
  wedding_neighbour %1$s, %2$s = residents, %3$s = town they settle in.
"""

TEXTS = {
    # ---- relations ---------------------------------------------------------------------------------------------
    "gui.hearthholm.relation.0": ("strangers", "незнакомцы"),
    "gui.hearthholm.relation.1": ("acquaintances", "знакомые"),
    "gui.hearthholm.relation.2": ("friends", "друзья"),
    "gui.hearthholm.relation.3": ("union", "союз"),
    "gui.hearthholm.relation.0.tip": (
        "You do not know this town yet. Offer acquaintance to start.",
        "Вы пока не знакомы с этим городом. Предложите знакомство, чтобы начать."),
    "gui.hearthholm.relation.1.tip": (
        "Acquaintances send parcels, buy from each other's trading post, invite guests to festivals and take part "
        "in the weekly contest.",
        "Знакомые шлют посылки, покупают в торговой конторе друг друга, зовут гостей на праздники и участвуют "
        "в недельном конкурсе."),
    "gui.hearthholm.relation.2.tip": (
        "Friends can build a road, sign a trade treaty, marry their residents and send apprentices to each other's masters.",
        "Друзья могут проложить дорогу, заключить торговый договор, женить жителей и отправлять учеников к мастерам "
        "друг друга."),
    "gui.hearthholm.relation.3.tip": (
        "A union takes in migrants, sends fighters to help in a raid and can build the Union Stone together.",
        "Союз принимает переселенцев, присылает бойцов на подмогу при набеге и может вместе построить Камень союза."),

    # ---- embassy screen ----------------------------------------------------------------------------------------
    "gui.hearthholm.embassy_open": ("Embassy…", "Посольство…"),
    "gui.hearthholm.embassy_open.tip": (
        "Towns of other players: relations, trade, guests and help.",
        "Города других игроков: отношения, торговля, гости и помощь."),
    "gui.hearthholm.embassy_title": ("Embassy of %1$s", "Посольство: %1$s"),
    "gui.hearthholm.embassy_tab_towns": ("Towns", "Города"),
    "gui.hearthholm.embassy_tab_inbox": ("Proposals", "Предложения"),
    "gui.hearthholm.embassy_tab_inbox_n": ("Proposals (%1$s)", "Предложения (%1$s)"),
    "gui.hearthholm.embassy_tab_contest": ("Contest", "Конкурс"),
    "gui.hearthholm.embassy_tab_rights": ("Guest rights", "Права гостей"),
    "gui.hearthholm.embassy_empty": (
        "There are no towns of other players in this world yet.",
        "В этом мире пока нет городов других игроков."),
    "gui.hearthholm.embassy_town_line": ("%1$s · %2$s · %3$s blocks", "%1$s · %2$s · %3$s бл."),
    "gui.hearthholm.embassy_owner": ("Owner: %1$s", "Владелец: %1$s"),
    "gui.hearthholm.embassy_relation": ("Relation: %1$s", "Отношения: %1$s"),
    "gui.hearthholm.embassy_points": ("Friendship: %1$s of %2$s", "Дружба: %1$s из %2$s"),
    "gui.hearthholm.embassy_points.tip": (
        "Friendship grows from trade, parcels, festival visits, students, weddings and help in raids.",
        "Дружба растёт от торговли, посылок, визитов на праздники, учёбы, свадеб и помощи при набеге."),
    "gui.hearthholm.embassy_propose": ("Offer: %1$s", "Предложить: %1$s"),
    "gui.hearthholm.embassy_lower": ("Step down to: %1$s", "Понизить до: %1$s"),
    "gui.hearthholm.embassy_lower_confirm": (
        "Step down to «%1$s»? The other town is told, and half of the friendship is lost.",
        "Понизить отношения до «%1$s»? Другой город узнает об этом, половина дружбы пропадёт."),
    "gui.hearthholm.embassy_need_points": ("Needs %1$s friendship", "Нужно дружбы: %1$s"),
    "gui.hearthholm.embassy_need_tier": ("Both towns must be at least a hamlet", "Оба поселения должны быть не меньше деревушки"),
    "gui.hearthholm.embassy_cooldown": ("A new offer in %1$s days", "Новое предложение — через %1$s дн."),
    "gui.hearthholm.embassy_pending": ("Offer sent, waiting for an answer", "Предложение отправлено, ждём ответа"),
    "gui.hearthholm.embassy_settings": ("Your town towards them", "Ваш город к ним"),
    "gui.hearthholm.embassy_flag_export_food": ("Sell surplus food", "Продавать излишки еды"),
    "gui.hearthholm.embassy_flag_export_goods": ("Sell surplus goods", "Продавать излишки товаров"),
    "gui.hearthholm.embassy_flag_migrants": ("Take in migrants", "Принимать переселенцев"),
    "gui.hearthholm.embassy_flag_auto_aid": ("Help in raids without asking", "Помогать при набеге без спроса"),
    "gui.hearthholm.embassy_flag_feasts": ("Invite to festivals", "Звать на праздники"),
    "gui.hearthholm.embassy_flag_students": ("Take students", "Принимать учеников"),
    "gui.hearthholm.embassy_discount": ("Treaty discount: %1$s%%", "Скидка по договору: %1$s%%"),
    "gui.hearthholm.embassy_discount.tip": (
        "Your prices for this neighbour: the caravan's buying price with a mark-up, minus this discount.",
        "Ваши цены для этого соседа: цена, по которой покупает караван, с надбавкой и минус эта скидка."),
    "gui.hearthholm.embassy_locked": ("Opens at «%1$s»", "Откроется на уровне «%1$s»"),

    # road to a neighbour
    "gui.hearthholm.embassy_road": ("Road", "Дорога"),
    "gui.hearthholm.embassy_road_none": ("No road between you yet.", "Дороги между вами пока нет."),
    "gui.hearthholm.embassy_road_built": ("A road links your towns.", "Ваши города связаны дорогой."),
    "gui.hearthholm.embassy_road_propose": ("Offer a road", "Предложить дорогу"),
    "gui.hearthholm.road_half_cost": ("Each town pays half: %1$s stone, %2$s marks", "Каждый город платит половину: камня %1$s, марок %2$s"),
    "gui.hearthholm.road_neighbour_tip": (
        "Your half is set aside from the warehouse now and comes back if the neighbour says no.",
        "Ваша половина откладывается со склада сразу и вернётся, если сосед откажется."),

    # parcels, trading post shop
    "gui.hearthholm.embassy_parcel": ("Send a parcel", "Отправить посылку"),
    "gui.hearthholm.embassy_parcel.tip": (
        "Everything from the chests marked «Parcels» goes to the neighbour by convoy, together with the marks below.",
        "Всё из сундуков с ролью «Посылки» уедет соседу обозом вместе с марками ниже."),
    "gui.hearthholm.embassy_parcel_marks": ("Marks: %1$s", "Марок: %1$s"),
    "gui.hearthholm.embassy_parcel_empty": ("The «Parcels» chests are empty.", "Сундуки «Посылки» пусты."),
    "gui.hearthholm.embassy_shop": ("Neighbour's shop", "Лавка соседа"),
    "gui.hearthholm.embassy_shop_none": ("The neighbour has no trading post or no lots.", "У соседа нет торговой конторы или лотов."),
    "gui.hearthholm.lot_line": ("%1$s — %2$s marks", "%1$s — %2$s марок"),
    "gui.hearthholm.lot_buy": ("Buy", "Купить"),
    "gui.hearthholm.lot_buy.tip": (
        "Paid with marks from your warehouse; the goods come by convoy.",
        "Оплата марками с вашего склада, товар приедет обозом."),

    # student
    "gui.hearthholm.embassy_student": ("Send a student", "Отправить ученика"),
    "gui.hearthholm.embassy_student_none": (
        "None of your apprentices has a master of the same craft in this town.",
        "Ни у одного вашего ученика нет здесь мастера того же дела."),
    "gui.hearthholm.embassy_student.tip": (
        "The apprentice studies there for %1$s days for %2$s marks and comes back much more skilled.",
        "Ученик проведёт там %1$s дн. за %2$s марок и вернётся куда опытнее."),

    # union stone
    "gui.hearthholm.embassy_union": ("Union Stone", "Камень союза"),
    "gui.hearthholm.embassy_union_propose": ("Offer to build it together", "Предложить строить вместе"),
    "gui.hearthholm.embassy_union_agreed": (
        "Agreed: build the Union Stone near the border facing the neighbour. They send half of the materials.",
        "Договорились: стройте Камень союза у границы со стороны соседа. Половину материалов пришлёт сосед."),
    "gui.hearthholm.embassy_union_stands": ("The Union Stone stands: bonuses for both towns.", "Камень союза стоит: бонусы у обоих городов."),

    # inbox
    "gui.hearthholm.inbox_empty": ("No proposals.", "Предложений нет."),
    "gui.hearthholm.inbox_incoming": ("Incoming", "Входящие"),
    "gui.hearthholm.inbox_outgoing": ("Sent", "Отправленные"),
    "gui.hearthholm.inbox_accept": ("Accept", "Принять"),
    "gui.hearthholm.inbox_decline": ("Decline", "Отклонить"),
    "gui.hearthholm.inbox_withdraw": ("Withdraw", "Отозвать"),
    "gui.hearthholm.inbox_expires": ("%1$s days left", "Осталось %1$s дн."),
    "gui.hearthholm.proposal_relation": ("%1$s (%2$s) offers: %3$s", "%1$s (%2$s) предлагает: %3$s"),
    "gui.hearthholm.proposal_road": (
        "%1$s (%2$s) offers a road. Your half: %3$s stone, %4$s marks.",
        "%1$s (%2$s) предлагает дорогу. Ваша половина: камня %3$s, марок %4$s."),
    "gui.hearthholm.proposal_wedding": (
        "%3$s from %1$s and %4$s want to marry. Both towns must agree.",
        "%3$s из %1$s и %4$s хотят пожениться. Нужно согласие обоих городов."),
    "gui.hearthholm.proposal_student": (
        "%1$s asks to send the apprentice %3$s (%4$s) to your master.",
        "%1$s просит взять ученика %3$s (%4$s) к вашему мастеру."),
    "gui.hearthholm.proposal_union_work": (
        "%1$s (%2$s) offers to build the Union Stone together.",
        "%1$s (%2$s) предлагает вместе построить Камень союза."),
    "gui.hearthholm.proposal_aid": (
        "%1$s is under attack! Send your fighters to help.",
        "На %1$s напали! Пошлите своих бойцов на подмогу."),
    "gui.hearthholm.proposal_aid_send": ("Send help", "Послать подмогу"),

    # contest
    "gui.hearthholm.contest_week": ("This week: %1$s, results in %2$s days", "Эта неделя: %1$s, итоги через %2$s дн."),
    "gui.hearthholm.contest_row": ("%1$s. %2$s — %3$s", "%1$s. %2$s — %3$s"),
    "gui.hearthholm.contest_none": (
        "The contest starts once your town knows at least one neighbour.",
        "Конкурс начнётся, когда ваш город познакомится хотя бы с одним соседом."),
    "gui.hearthholm.contest_past": ("Past weeks", "Прошлые недели"),
    "gui.hearthholm.contest_past_row": ("%1$s: %2$s", "%1$s: %2$s"),
    "gui.hearthholm.contest.fish": ("most fish", "больше всех рыбы"),
    "gui.hearthholm.contest.harvest": ("biggest harvest", "лучший урожай"),
    "gui.hearthholm.contest.built": ("most buildings finished", "больше всех построек"),
    "gui.hearthholm.contest.renown": ("most renown gained", "больше всех славы"),

    # guest rights
    "gui.hearthholm.rights_title": ("What guests may do on your land", "Что гости могут делать на вашей земле"),
    "gui.hearthholm.rights_friends": ("Friends and union", "Друзья и союз"),
    "gui.hearthholm.rights_others": ("Everyone else", "Все остальные"),
    "gui.hearthholm.rights.doors": ("Open doors and gates", "Открывать двери и калитки"),
    "gui.hearthholm.rights.trade": ("Trade", "Торговать"),
    "gui.hearthholm.rights.chests": ("Open chests", "Открывать сундуки"),
    "gui.hearthholm.rights.build": ("Break and place blocks", "Ломать и ставить блоки"),
    "gui.hearthholm.rights.animals": ("Touch animals", "Трогать животных"),
    "gui.hearthholm.rights.tip": (
        "Co-owners and players in creative mode can always do everything. Nobody may hurt your residents.",
        "Совладельцы и игроки в творческом режиме могут всё. Ваших жителей не может ранить никто."),

    # ---- messages ----------------------------------------------------------------------------------------------
    "message.hearthholm.embassy_inbox_waiting": (
        "The embassy has %1$s proposals waiting for your answer.",
        "В посольстве ждут ответа предложений: %1$s."),
    "message.hearthholm.embassy_not_yours": ("Only the owner of this town can do that.", "Это может сделать только владелец города."),
    "message.hearthholm.embassy_too_far": ("Stand closer to your town hall.", "Подойдите ближе к ратуше."),
    "message.hearthholm.embassy_conditions_changed": (
        "Conditions have changed since the offer: nothing happened.",
        "С момента предложения что-то изменилось: ничего не произошло."),
    "message.hearthholm.embassy_proposal_sent": ("Offer sent to %1$s.", "Предложение отправлено: %1$s."),
    "message.hearthholm.embassy_new_proposal": ("%1$s sends a new proposal: see the embassy.", "%1$s присылает предложение: загляните в посольство."),
    "message.hearthholm.embassy_declined": ("%1$s declines your offer.", "%1$s отклоняет ваше предложение."),
    "message.hearthholm.embassy_expired": ("The offer to %1$s has expired.", "Предложение для %1$s истекло."),
    "message.hearthholm.relation_up": ("%1$s and your town are now: %2$s!", "Вы с %1$s теперь: %2$s!"),
    "message.hearthholm.relation_down": ("%1$s steps down your relation to: %2$s.", "%1$s понижает отношения до уровня: %2$s."),
    "message.hearthholm.road_neighbour_built": ("A road now links your town with %1$s.", "Дорога связала ваш город с %1$s."),
    "message.hearthholm.road_neighbour_refund": ("Your half of the road cost is back in the warehouse.", "Ваша половина цены дороги вернулась на склад."),
    "message.hearthholm.treaty_sent": ("Convoy to %1$s under the treaty: %2$s for %3$s marks.", "Обоз в %1$s по договору: %2$s за %3$s марок."),
    "message.hearthholm.treaty_paid": ("%1$s pays %2$s marks under the treaty.", "%1$s платит по договору: %2$s марок."),
    "message.hearthholm.treaty_bought": ("Convoy from %1$s under the treaty: %2$s for %3$s marks.", "Обоз из %1$s по договору: %2$s за %3$s марок."),
    "message.hearthholm.parcel_delivered": ("Your parcel reached %1$s: %2$s and %3$s marks.", "Посылка дошла до %1$s: %2$s и %3$s марок."),
    "message.hearthholm.treaty_no_marks": (
        "No marks in the warehouse to pay %1$s under the treaty: the convoy stays home.",
        "На складе нет марок, чтобы заплатить %1$s по договору: обоз не едет."),
    "message.hearthholm.parcel_sent": ("Parcel to %1$s: %2$s and %3$s marks.", "Посылка в %1$s: %2$s и %3$s марок."),
    "message.hearthholm.parcel_arrived": ("A parcel from %1$s: %2$s and %3$s marks.", "Посылка из %1$s: %2$s и %3$s марок."),
    "message.hearthholm.trading_post_outside": ("The trading post works only inside your town.", "Торговая контора работает только внутри вашего города."),
    "message.hearthholm.trading_post_other": ("The town already has a trading post.", "В городе уже есть торговая контора."),
    "message.hearthholm.lot_changed": ("The lot has changed or is sold: look again.", "Лот изменился или уже продан: посмотрите ещё раз."),
    "message.hearthholm.lot_no_marks": ("Not enough marks in the warehouse.", "На складе не хватает марок."),
    "message.hearthholm.lot_bought": ("Bought %1$s from %2$s for %3$s marks: it comes by convoy.", "Куплено %1$s у %2$s за %3$s марок: приедет обозом."),
    "message.hearthholm.lot_sold": ("%2$s buys %1$s for %3$s marks.", "%2$s покупает %1$s за %3$s марок."),
    "message.hearthholm.student_sent": ("%1$s goes to study in %2$s for %3$s days.", "%1$s уходит учиться в %2$s на %3$s дн."),
    "message.hearthholm.student_arrived": ("A student from %1$s comes to learn from your master.", "К вашему мастеру приходит ученик из %1$s."),
    "message.hearthholm.student_back": ("%1$s is back from studies: +%2$s experience.", "%1$s возвращается с учёбы: +%2$s опыта."),
    "message.hearthholm.student_back_empty": ("%1$s is back early, without new skills.", "%1$s возвращается раньше срока и без новых навыков."),
    "message.hearthholm.aid_alert": ("Your ally %1$s is under attack!", "На вашего союзника %1$s напали!"),
    "message.hearthholm.aid_sent": ("%1$s fighters go to help %2$s.", "Бойцов на подмогу в %2$s: %1$s."),
    "message.hearthholm.aid_arrived": ("Help is here: %1$s fighters from %2$s!", "Подмога прибыла: бойцов из %2$s — %1$s!"),
    "message.hearthholm.aid_back": ("%1$s fighters are back from %2$s with trophies.", "Бойцы вернулись из %2$s с трофеями: %1$s."),
    "message.hearthholm.aid_none": ("No free fighters to send.", "Нет свободных бойцов, чтобы послать."),
    "message.hearthholm.aid_busy": ("Your town is in danger itself: help cannot leave.", "Вашему городу самому грозит беда: подмога не уходит."),
    "message.hearthholm.feast_invite": (
        "%1$s invites you to a festival! The square is at %2$s %3$s %4$s.",
        "%1$s зовёт вас на праздник! Площадь: %2$s %3$s %4$s."),
    "message.hearthholm.feast_gift": ("%1$s thanks you for coming: %2$s marks to your warehouse.", "%1$s благодарит за визит: %2$s марок на ваш склад."),
    "message.hearthholm.neighbour_guests_arrived": ("Guests from %2$s come to the festival: %1$s.", "На праздник пришли гости из %2$s: %1$s."),
    "message.hearthholm.contest_won": ("Your town wins the week's contest (%1$s) with %2$s!", "Ваш город побеждает в конкурсе недели (%1$s): %2$s!"),
    "message.hearthholm.contest_result": ("Contest of the week: place %1$s (%2$s), winner %3$s.", "Конкурс недели: %1$s место (%2$s), победитель — %3$s."),
    "message.hearthholm.union_stone_done": ("The Union Stone with %1$s stands! Both towns are proud of it.", "Камень союза с %1$s стоит! Им гордятся оба города."),
    "message.hearthholm.union_stone_lost": ("The Union Stone no longer stands: its bonuses are gone.", "Камня союза больше нет: его бонусы пропали."),
    "message.hearthholm.union_stone_far": (
        "The Union Stone must stand near the border facing the ally: %1$s blocks away, at most %2$s.",
        "Камень союза должен стоять у границы со стороны союзника: сейчас %1$s бл., можно не дальше %2$s."),
    "message.hearthholm.union_stone_no_pact": (
        "Agree on the Union Stone with an ally in the embassy first.",
        "Сначала договоритесь о Камне союза с союзником в посольстве."),
    "message.hearthholm.union_need": ("Union Stone: %1$s of %2$s blocks built.", "Камень союза: построено %1$s из %2$s блоков."),
    "message.hearthholm.guest_denied_1": ("The owner does not let guests open doors here.", "Хозяин не разрешает гостям открывать здесь двери."),
    "message.hearthholm.guest_denied_2": ("The owner does not let you trade here.", "Хозяин не разрешает вам здесь торговать."),
    "message.hearthholm.guest_denied_4": ("The owner does not let guests open chests here.", "Хозяин не разрешает гостям открывать здесь сундуки."),
    "message.hearthholm.guest_denied_8": ("The owner does not let guests build here.", "Хозяин не разрешает гостям здесь строить."),
    "message.hearthholm.guest_denied_16": ("The owner does not let guests touch the animals.", "Хозяин не разрешает гостям трогать животных."),
    "message.hearthholm.guest_denied_resident": ("Residents of other towns cannot be hurt.", "Жителей чужих городов ранить нельзя."),

    # ---- blocks, blueprint, chest role, banner -----------------------------------------------------------------
    "block.hearthholm.trading_post": ("Trading Post", "Торговая контора"),
    "block.hearthholm.union_stone": ("Union Stone", "Камень союза"),
    "blueprint.hearthholm.union_monument": ("Union Stone", "Камень союза"),
    "blueprint.hearthholm.union_monument.desc": (
        "A monument of two allied towns, built near the border. The ally sends half of the materials, "
        "and both towns get the bonuses.",
        "Памятник двух союзных городов, строится у границы. Половину материалов присылает союзник, "
        "бонусы получают оба города."),
    "gui.hearthholm.trading_post_title": ("Trading post of %1$s", "Торговая контора: %1$s"),
    "gui.hearthholm.trading_post_price": ("Price: %1$s marks", "Цена: %1$s марок"),
    "gui.hearthholm.trading_post_tip": (
        "Put goods in the slots and set a price: neighbours see these lots in their embassy and buy from home.",
        "Положите товар в ячейки и назначьте цену: соседи видят лоты в своём посольстве и покупают из дома."),
    "gui.hearthholm.trading_post_no_price": ("no price — not for sale", "без цены — не продаётся"),
    "gui.hearthholm.chest_role.parcel": ("Parcels (sent to neighbours from the embassy)", "Посылки (отправляются соседям из посольства)"),
    "item.hearthholm.contest_banner_name": ("Contest trophy: %1$s, week %2$s", "Трофей конкурса: %1$s, неделя %2$s"),
    "entity.hearthholm.aid_helper_name": ("%1$s from %2$s", "%1$s (%2$s)"),   # review: «из Ольховка» read wrong; the town name is not declined

    # ---- thoughts ----------------------------------------------------------------------------------------------
    "thought.hearthholm.studied_abroad": ("Learned a lot from a foreign master", "Учёба у чужого мастера пошла впрок"),
    "thought.hearthholm.aid_wounded": ("Wounded helping the neighbours", "Раны после помощи соседям"),
    "thought.hearthholm.neighbour_feast": ("Celebrating with the neighbours", "Празднует вместе с соседями"),
    "thought.hearthholm.union_pride": ("Proud of the union with the neighbours", "Гордится союзом с соседями"),

    # ---- chronicle and gazette ---------------------------------------------------------------------------------
    "chronicle.hearthholm.relation": ("%1$s and our town are now: %2$s", "Мы с %1$s теперь: %2$s"),
    "chronicle.hearthholm.trade": ("Trade with %1$s: %2$s", "Торговля с %1$s: %2$s"),
    "chronicle.hearthholm.parcel": ("A parcel from %1$s: %2$s", "Посылка из %1$s: %2$s"),
    "chronicle.hearthholm.aid": ("Help from %1$s: %2$s fighters stand with us against the raid", "Подмога из %1$s: бойцов — %2$s, вместе против набега"),
    "chronicle.hearthholm.aid_given": ("Our fighters help %1$s against a raid", "Наши бойцы помогают %1$s отбить набег"),
    "chronicle.hearthholm.contest": ("Weekly contest: place %1$s (%2$s)", "Недельный конкурс: %1$s место (%2$s)"),
    "chronicle.hearthholm.union": ("The Union Stone with %1$s is raised", "Поднят Камень союза с %1$s"),
    "chronicle.hearthholm.wedding_neighbour": ("%1$s and %2$s marry and settle in %3$s", "%1$s и %2$s женятся и поселяются в %3$s"),
    "gazette.hearthholm.headline.contest": ("%1$s wins the contest of the week", "%1$s побеждает в конкурсе недели"),
    "gazette.hearthholm.headline.union": ("%1$s and %3$s raise the Union Stone", "%1$s и %3$s поднимают Камень союза"),
    # --- Gemini ---
    "gui.hearthholm.embassy_sub_rel": ("Relations", "Отношения"),
    "gui.hearthholm.embassy_sub_cfg": ("Settings", "Настройки"),
    "gui.hearthholm.embassy_sub_deal": ("Trade & shop", "Дела и лавка"),
    "gui.hearthholm.trading_post_withdraw": ("Take item", "Забрать"),
    "gui.hearthholm.trading_post_clear_price": ("Unlist (0)", "Снять цену"),
    "gui.hearthholm.trading_post_put": ("Put in slot %1$s", "Положить в %1$s"),
    "gui.hearthholm.embassy_confirm_lower": ("Confirm step down", "Подтвердить понижение"),
    "gui.hearthholm.student_pick_next": ("Apprentice: %1$s", "Ученик: %1$s"),
}
