package io.github.operagtx.hearthholm.town.bard;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.FallenHero;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave B1: composes ballads from a settlement's {@link ChronicleEntry} log into {@link Settlement#ballads}
 * and prints one written-book copy per ballad, day, and player from the Town Hall Songbook.
 */
public final class Songbook {
    public static final int MAX_BALLADS = 32;

    private static final Map<String, Integer> EVENT_PRIORITY = Map.ofEntries(
            Map.entry(ChronicleEntry.KIND_GREAT_WORK, 11),
            Map.entry(ChronicleEntry.KIND_FORT, 10),
            Map.entry(ChronicleEntry.KIND_RAID_WON, 9),
            Map.entry(ChronicleEntry.KIND_RAID_LOST, 9),
            Map.entry(ChronicleEntry.KIND_FALLEN_HERO, 8),
            Map.entry(ChronicleEntry.KIND_FALLEN, 8),
            Map.entry(ChronicleEntry.KIND_VILLAGE, 7),
            Map.entry(ChronicleEntry.KIND_DISTRICT, 7),
            Map.entry(ChronicleEntry.KIND_WEDDING, 6),
            Map.entry(ChronicleEntry.KIND_FESTIVAL, 5),
            Map.entry(ChronicleEntry.KIND_FAIR, 5),
            Map.entry(ChronicleEntry.KIND_EXPEDITION, 4),
            Map.entry(ChronicleEntry.KIND_FOUNDED, 3)
    );

    /** Per-player daily book takeout limit: (playerUuid|settlementId|sourceKey) -> day. */
    private static final Map<String, Long> TAKEN_BOOKS_DAY = new HashMap<>();

    private Songbook() {}

    public static void reset() {
        TAKEN_BOOKS_DAY.clear();
    }

    public static Component bestDefenderName(Settlement s) {
        ResidentRecord bestLiving = null;
        for (ResidentRecord r : s.residents) {
            var p = Professions.get(r.profession);
            if (!p.isCombat()) {
                continue;
            }
            if (bestLiving == null || r.level > bestLiving.level) bestLiving = r;
        }
        if (bestLiving != null) return bestLiving.profile.listName();
        for (FallenHero f : s.fallen) {
            if (f.defender()) return f.profile().listName();
        }
        return Component.translatable("ballad.hearthholm.defenders");
    }

    public static Ballad fromChronicle(Settlement s, ChronicleEntry e, long fallbackDay) {
        long day = Math.max(1L, e.day() > 0 ? e.day() : fallbackDay);
        Component town = s.displayName();
        String rawKind = e.kind();
        String balladKind = switch (rawKind) {
            case ChronicleEntry.KIND_FOUNDED -> "founded";
            case ChronicleEntry.KIND_RAID_WON -> "raid_won";
            case ChronicleEntry.KIND_RAID_LOST -> "raid_lost";
            case ChronicleEntry.KIND_FALLEN_HERO, ChronicleEntry.KIND_FALLEN -> "fallen_hero";
            case ChronicleEntry.KIND_GREAT_WORK -> "great_work";
            case ChronicleEntry.KIND_FORT -> "fort";
            case ChronicleEntry.KIND_VILLAGE -> "village";
            case ChronicleEntry.KIND_FESTIVAL, ChronicleEntry.KIND_FAIR -> "festival";
            case ChronicleEntry.KIND_WEDDING -> "wedding";
            case ChronicleEntry.KIND_EXPEDITION -> "expedition";
            case ChronicleEntry.KIND_DISTRICT -> "district";
            default -> "generic";
        };
        int variants = "generic".equals(balladKind) ? 1 : 2;
        int variant = Math.floorMod((int) (day * 31L + rawKind.hashCode() + e.subject().hashCode()), variants);

        Component person = resolvePerson(s, e, balladKind);
        Component thing = resolveThing(e, balladKind);
        String sourceKey = rawKind + ":" + day + ":" + e.subject() + ":" + e.detail();
        return new Ballad(balladKind, variant, town, person, thing, day, false, sourceKey);
    }

    private static Component resolvePerson(Settlement s, ChronicleEntry e, String balladKind) {
        if (!e.subject().isBlank()) return toComponent(e.subject());
        if (e.heroId() != null) {
            for (FallenHero f : s.fallen) {
                if (f.id().equals(e.heroId())) return f.profile().listName();
            }
            ResidentRecord rr = s.resident(e.heroId());
            if (rr != null) return rr.profile.listName();
        }
        return switch (balladKind) {
            case "founded" -> s.ownerName != null && !s.ownerName.isBlank()
                    ? Component.literal(s.ownerName)
                    : Component.translatable("ballad.hearthholm.founder_fallback");
            case "raid_won", "raid_lost" -> bestDefenderName(s);
            case "fort", "expedition" -> s.ownerName != null && !s.ownerName.isBlank()
                    ? Component.literal(s.ownerName)
                    : bestDefenderName(s);
            default -> s.displayName();
        };
    }

    private static Component resolveThing(ChronicleEntry e, String balladKind) {
        if (!e.detail().isBlank()) return toComponent(e.detail());
        return switch (balladKind) {
            case "festival" -> Component.translatable("fair.hearthholm.name");
            default -> Component.empty();
        };
    }

    private static Component toComponent(String raw) {
        if (raw.contains(".") && !raw.contains(" ") && !raw.contains(":")) {
            return Component.translatable(raw);
        }
        return Component.literal(raw);
    }

    public static boolean composeFromChronicle(ServerLevel level, Settlement s, @Nullable SettlerEntity bard) {
        long day = SettlementService.day(level.getServer().overworld()) + 1L;
        if (s.lastBalladDay == day) return false;

        Set<String> seen = new HashSet<>();
        for (Ballad b : s.ballads) seen.add(b.sourceKey());

        ChronicleEntry best = null;
        int bestScore = -1;
        for (ChronicleEntry e : s.chronicle) {
            Ballad cand = fromChronicle(s, e, day);
            if (seen.contains(cand.sourceKey())) continue;
            int score = EVENT_PRIORITY.getOrDefault(e.kind(), 1);
            if (best == null || score > bestScore || (score == bestScore && e.day() > best.day())) {
                best = e;
                bestScore = score;
            }
        }

        Ballad created;
        if (best != null) {
            created = fromChronicle(s, best, day);
        } else {
            // No new event: a generic song only for an empty songbook, otherwise daily filler would push real ballads out.
            String genKey = "generic:" + day;
            if (!s.ballads.isEmpty() || seen.contains(genKey)) return false;
            created = new Ballad("generic", 0, s.displayName(),
                    bard != null ? bard.getDisplayName() : s.displayName(), Component.empty(), day, false, genKey);
        }

        s.ballads.add(0, created);
        while (s.ballads.size() > MAX_BALLADS) s.ballads.removeLast();
        s.lastBalladDay = day;
        SettlementService.manager(level).setDirty();
        return true;
    }

    public static void handleTakeBook(ServerPlayer player, Settlement s, int index) {
        if (index < 0 || index >= s.ballads.size()) return;
        ServerLevel level = player.level();
        long day = SettlementService.day(level.getServer().overworld()) + 1L;
        Ballad b = s.ballads.get(index);
        String key = player.getUUID() + "|" + s.id + "|" + b.sourceKey();
        if (Long.valueOf(day).equals(TAKEN_BOOKS_DAY.get(key))) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.ballad_book_limit").withStyle(ChatFormatting.YELLOW));
            return;
        }
        TAKEN_BOOKS_DAY.put(key, day);

        String rawTitle = b.title().getString();
        if (rawTitle.length() > WrittenBookContent.TITLE_MAX_LENGTH) {
            rawTitle = rawTitle.substring(0, WrittenBookContent.TITLE_MAX_LENGTH);
        }
        String authorName = findBardName(s);
        String authorLine = Component.translatable("ballad.hearthholm.book_author", authorName, b.townName()).getString();
        if (authorLine.length() > 64) authorLine = authorLine.substring(0, 64);

        MutableComponent page1 = Component.empty()
                .append(b.title().copy().withStyle(ChatFormatting.DARK_RED, ChatFormatting.BOLD))
                .append("\n\n");
        for (int i = 0; i < 4; i++) {
            page1.append(b.line(i)).append(i < 3 ? "\n" : "");
        }
        MutableComponent page2 = Component.empty()
                .append(Component.translatable("ballad.hearthholm.book_author", authorName, b.townName())
                        .copy().withStyle(ChatFormatting.DARK_GRAY))
                .append("\n\n")
                .append(Component.translatable("ballad.hearthholm.book_footer", b.townName(), b.day())
                        .copy().withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));

        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        book.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                Filterable.passThrough(rawTitle),
                authorLine,
                0,
                List.of(Filterable.passThrough(page1), Filterable.passThrough(page2)),
                true));
        if (!player.getInventory().add(book)) {
            player.spawnAtLocation(level, book);
        }
        player.sendSystemMessage(Component.translatable("message.hearthholm.ballad_book_given", b.title())
                .withStyle(ChatFormatting.GOLD));
    }

    private static String findBardName(Settlement s) {
        for (ResidentRecord r : s.residents) {
            if (Professions.BARD.id().equals(r.profession)) return r.profile.listName().getString();
        }
        return ModItems.LUTE != null ? Component.translatable("profession.hearthholm.bard").getString() : s.ownerName;
    }
}
