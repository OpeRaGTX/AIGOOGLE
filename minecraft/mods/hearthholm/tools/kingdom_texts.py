"""Kingdom messages in English and Russian."""

TEXTS = {
    "message.hearthholm.auction.sold": (
        "Sold %1$s × %2$s for %3$s marks. Tax: %4$s.",
        "Продано: %1$s × %2$s за %3$s марок. Налог: %4$s."),
    "message.hearthholm.auction.offline": (
        "Auction proceeds while you were away: %s marks after tax.",
        "За время отсутствия на счёт аукциона зачислено %s марок после уплаты налога."),
    "command.hearthholm.auction.stats": (
        "Lots: %s. Buy orders: %s. Available: %s marks. Reserved: %s. Tax collected: %s.",
        "Лоты: %s. Заявки: %s. Доступно марок: %s. В резерве: %s. Собрано налогов: %s."),
    "command.hearthholm.auction.clear": (
        "All lots and orders cancelled. Goods sent to mailboxes and reserved marks released.",
        "Лоты и заявки отменены. Товары в ящиках получения, резерв марок снят."),
}
