"""PERF texts (Claude): server limits, /hearthholm perf and /hearthholm limits. Imported by gen_lang.py after war3
(T.update(perf_texts.TEXTS)). Present tense only, no gendered past-tense verbs in Russian."""

TEXTS = {
    "message.hearthholm.town_woke_goods": (
        "%s wakes up after %s days of sleep. While no owner is in the game, the town works at a tenth of its pace: %s new goods in the warehouse.",
        "%s просыпается после %s дн. сна. Пока хозяев нет в игре, город работает в десять раз медленнее: на складе %s новых товаров."),
    "message.hearthholm.town_limit": (
        "You already have %s towns: that is the limit on this server.",
        "Ваших городов: %s - это предел сервера, новый основать нельзя."),
    "command.hearthholm.perf.head": (
        "Server: %s ms/tick. Settlers: %s ms/tick, %s ticking. Path searches: %s/s (budget %s per tick), mean wait %s ticks.",
        "Сервер: %s мс/тик. Жители: %s мс/тик, активных %s. Поиск путей: %s/с (лимит %s за тик), среднее ожидание %s тиков."),
    "command.hearthholm.perf.town": (
        "%s: %s ms/tick, %s residents, %s, paths %s/s, failed %s, cached %s, waits %s (mean %s ticks)",
        "%s: %s мс/тик, жителей %s, %s, пути %s/с, неудачных %s, из кэша %s, ожиданий %s (в среднем %s тиков)"),
    "command.hearthholm.perf.town_asleep": ("%s: asleep, %s residents", "%s: спит, жителей %s"),
    "command.hearthholm.perf.awake": ("awake", "активен"),
    "command.hearthholm.perf.asleep": ("asleep", "спит"),
    "command.hearthholm.perf.prof": (
        "  %s ×%s: %s ms/tick (paths %s ms), %s searches/s, failed %s, waits %s",
        "  %s ×%s: %s мс/тик (пути %s мс), поисков %s/с, неудачных %s, ожиданий %s"),
    "command.hearthholm.perf.empty": (
        "No data yet: wait 10 seconds.", "Данных пока нет: подождите 10 секунд."),
    "command.hearthholm.perf.no_town": ("No town called %s.", "Города %s нет."),
    "command.hearthholm.perf.limits": (
        "Server limits (config/hearthholm-server.json):", "Лимиты сервера (config/hearthholm-server.json):"),
    "command.hearthholm.perf.limit": ("  %s = %s", "  %s = %s"),
    "command.hearthholm.perf.limit_set": ("%s is now %s", "%s теперь %s"),
    "command.hearthholm.perf.bad_key": ("Unknown limit: %s", "Неизвестный лимит: %s"),
    # PROT1: land protection, guests
    "message.hearthholm.protected": (
        "This is the land of %s: only its owners and guests may change it.",
        "Это земля %s: менять здесь могут только хозяева и гости."),
    "command.hearthholm.guest.no_town": (
        "Stand in a town you own (or own just one) to manage its guests.",
        "Чтобы управлять гостями, встаньте в своём городе (или владейте только одним)."),
    "command.hearthholm.guest.added": ("%s is now a guest of %s: may build and break there.", "%s теперь гость города %s: может строить и ломать."),
    "command.hearthholm.guest.already": ("%s is already a guest of %s.", "%s уже гость города %s."),
    "command.hearthholm.guest.removed": ("%s is no longer a guest of %s.", "%s больше не гость города %s."),
    "command.hearthholm.guest.not_guest": ("%s is not a guest of %s.", "%s не гость города %s."),
    "command.hearthholm.guest.you_added": (
        "You are a guest of %s: you may build and break there (not the warehouse or the war table).",
        "Вы гость города %s: можно строить и ломать (кроме склада и военного стола)."),
    "command.hearthholm.guest.list": ("Guests of %s: %s", "Гости города %s: %s"),
    "gui.hearthholm.owners.guest": ("Guest", "Гость"),
    "gui.hearthholm.owners.unguest": ("Unguest", "Не гость"),
    "gui.hearthholm.owners.guest_tip": (
        "A guest may build and break on the town's land, but not open the warehouse or use the war table.",
        "Гость может строить и ломать на земле города, но не открывать склад и не пользоваться военным столом."),
}
