package io.github.operagtx.hearthholm.town.road;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Masterpieces;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.world.village.VillageData;
import io.github.operagtx.hearthholm.world.village.VillageFeasts;
import io.github.operagtx.hearthholm.world.village.VillageManager;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave T3: manages inter-town roads, construction fees, server-wide daily & minute ticks,
 * Town Hall Overview summaries, and C2S networking for {@code RoadsScreen}.
 */
public final class Roads {
    private static final int THROTTLE_TICKS = 5;
    private static final Map<UUID, Long> LAST_ACTION_TICK = new HashMap<>();
    private static long lastServerDay = Long.MIN_VALUE;

    private Roads() {}

    public static void reset() {
        LAST_ACTION_TICK.clear();
        lastServerDay = Long.MIN_VALUE;
        Convoys.reset();
        Migration.reset();
        RoadPath.reset();
    }

    public static int horizontalDistance(BlockPos a, BlockPos b) {
        return (int) Math.round(Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ()));
    }

    public static int costUnits(int dist) {
        return Math.max(1, (Math.max(0, dist) + 99) / 100);
    }

    public static int stoneCost(int dist) {
        return costUnits(dist) * Balance.ROAD_COST_STONE_PER_100;
    }

    public static int marksCost(int dist) {
        return costUnits(dist) * Balance.ROAD_COST_MARKS_PER_100;
    }

    public static boolean isRelocating(Settlement s, long now) {
        return !s.deskPresent || s.deskGraceUntil > now;
    }

    public static boolean isRoadStone(ItemStack st) {
        if (st.isEmpty() || Masterpieces.is(st)) return false;
        return st.is(Items.COBBLESTONE) || st.is(Items.GRAVEL) || st.is(Items.STONE_BRICKS);
    }

    public static int countStone(ServerLevel level, Settlement s) {
        return Storage.count(Storage.resolve(level, s.storagePositions()), Roads::isRoadStone);
    }

    public static int countMarks(ServerLevel level, Settlement s) {
        return Storage.count(Storage.resolve(level, s.storagePositions()), st -> st.is(ModItems.HEARTH_MARK));
    }

    public static boolean canLink(MinecraftServer server, Settlement a, Settlement b) {
        if (a.id.equals(b.id) || !a.dimension.equals(b.dimension)) return false;
        return a.owner.equals(b.owner)
                || io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.level(server, a.id, b.id)
                >= io.github.operagtx.hearthholm.town.diplomacy.Diplomacy.FRIENDS;
    }

    /** Finalizes a symmetric road link between two verified towns (used by both own roads and V1 Diplomacy acceptance). */
    public static void linkVerifiedRoad(MinecraftServer server, Settlement a, Settlement b, long day) {
        a.roads.add(new RoadLink(b.id, day));
        b.roads.add(new RoadLink(a.id, day));
        RoadPath.invalidate(a.id);
        RoadPath.invalidate(b.id);
        SettlementManager.get(server).setDirty();

        ServerLevel aLvl = server.getLevel(a.dimension);
        ServerLevel bLvl = server.getLevel(b.dimension);
        if (!a.owner.equals(b.owner)) {
            if (aLvl != null) {
                SettlementService.notify(aLvl, a, Component.translatable("message.hearthholm.road_neighbour_built", b.displayName())
                        .withStyle(ChatFormatting.GREEN));
            }
            if (bLvl != null) {
                SettlementService.notify(bLvl, b, Component.translatable("message.hearthholm.road_neighbour_built", a.displayName())
                        .withStyle(ChatFormatting.GREEN));
            }
        } else if (aLvl != null) {
            SettlementService.notify(aLvl, a, Component.translatable("message.hearthholm.road_built", b.displayName())
                    .withStyle(ChatFormatting.GREEN));
        }
        if (aLvl != null) {
            Memorials.recordEvent(aLvl, a, ChronicleEntry.KIND_ROAD,
                    Component.translatable("chronicle.hearthholm.road_built", b.displayName()), null,
                    a.displayName().getString(), b.displayName().getString());
        }
        if (bLvl != null) {
            Memorials.recordEvent(bLvl, b, ChronicleEntry.KIND_ROAD,
                    Component.translatable("chronicle.hearthholm.road_built", a.displayName()), null,
                    b.displayName().getString(), a.displayName().getString());
        }
    }

    /** Attempts to build a symmetric road between towns A and B, paying cost from A's warehouse. */
    public static boolean buildRoad(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b) {
        if (a.id.equals(b.id) || !a.owner.equals(b.owner) || !a.dimension.equals(b.dimension)) {
            if (player != null) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.road_not_yours").withStyle(ChatFormatting.RED));
            }
            return false;
        }
        if (player != null) {
            if (!SettlementService.canManage(player, a) || !SettlementService.canManage(player, b)) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.road_not_yours").withStyle(ChatFormatting.RED));
                return false;
            }
            if (player.blockPosition().distSqr(a.center) > (double) Balance.ROAD_REACH * Balance.ROAD_REACH) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.road_far").withStyle(ChatFormatting.RED));
                return false;
            }
        }
        long now = level.getGameTime();
        if (isRelocating(a, now) || isRelocating(b, now)) return false;
        int dist = horizontalDistance(a.center, b.center);
        if (dist > Balance.ROAD_MAX_DISTANCE) {
            if (player != null) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.road_too_far").withStyle(ChatFormatting.RED));
            }
            return false;
        }
        if (a.roadTo(b.id) != null) return false;
        if (a.roads.size() >= Balance.ROAD_MAX_PER_TOWN || b.roads.size() >= Balance.ROAD_MAX_PER_TOWN) {
            if (player != null) {
                player.sendSystemMessage(Component.translatable("message.hearthholm.road_limit", Balance.ROAD_MAX_PER_TOWN)
                        .withStyle(ChatFormatting.RED));
            }
            return false;
        }

        List<Container> storage = Storage.resolve(level, a.storagePositions());
        int stoneNeed = stoneCost(dist);
        int marksNeed = marksCost(dist);
        int stoneHave = Storage.count(storage, Roads::isRoadStone);
        int marksHave = Storage.count(storage, st -> st.is(ModItems.HEARTH_MARK));
        if (stoneHave < stoneNeed || marksHave < marksNeed) {
            Component msg = Component.translatable("message.hearthholm.road_cost_missing", stoneNeed, marksNeed)
                    .withStyle(ChatFormatting.RED);
            if (player != null) player.sendSystemMessage(msg);
            else SettlementService.notify(level, a, msg);
            return false;
        }

        takeExactCount(storage, Roads::isRoadStone, stoneNeed);
        takeExactCount(storage, st -> st.is(ModItems.HEARTH_MARK), marksNeed);

        long day = SettlementService.day(level);
        linkVerifiedRoad(level.getServer(), a, b, day);
        return true;
    }

    private static void takeExactCount(List<Container> storage, java.util.function.Predicate<ItemStack> pred, int need) {
        int left = need;
        while (left > 0) {
            ItemStack part = Storage.take(storage, pred, left);
            if (part.isEmpty()) break;
            left -= part.getCount();
        }
    }

    public static boolean closeRoad(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b) {
        if (!canManageAtDesk(player, a)) return false;
        if (player != null && a.owner.equals(b.owner) && !SettlementService.canManage(player, b)) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.road_not_yours").withStyle(ChatFormatting.RED));
            return false;
        }
        boolean removed = a.roads.removeIf(r -> r.other().equals(b.id));
        removed |= b.roads.removeIf(r -> r.other().equals(a.id));
        if (!removed) return false;

        RoadPath.invalidate(a.id);
        RoadPath.invalidate(b.id);
        SettlementManager.get(level.getServer()).setDirty();
        SettlementService.notify(level, a, Component.translatable("message.hearthholm.road_closed", b.displayName())
                .withStyle(ChatFormatting.YELLOW));
        return true;
    }

    public static boolean toggleFlag(@Nullable ServerPlayer player, ServerLevel level, Settlement a, Settlement b, int flagBit) {
        if (flagBit != RoadLink.CONVOY_FOOD && flagBit != RoadLink.CONVOY_GOODS && flagBit != RoadLink.MIGRATION) {
            return false;
        }
        if (!canManageAtDesk(player, a)) return false;
        if (player != null && !SettlementService.canManage(player, b)) return false;
        RoadLink la = a.roadTo(b.id);
        if (la == null) return false;
        RoadLink nextA = la.withFlagToggled(flagBit);
        a.replaceRoad(nextA);
        RoadLink lb = b.roadTo(a.id);
        if (lb != null) {
            b.replaceRoad(new RoadLink(a.id, lb.builtDay(), nextA.flags(),
                    lb.lastConvoyDay(), lb.lastMigrateDay(), lb.lastWeddingDay()));
        }
        SettlementManager.get(level.getServer()).setDirty();
        return true;
    }

    private static boolean canManageAtDesk(@Nullable ServerPlayer player, Settlement a) {
        if (player == null) return true;
        if (!SettlementService.canManage(player, a)) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.road_not_yours").withStyle(ChatFormatting.RED));
            return false;
        }
        if (player.blockPosition().distSqr(a.center) > (double) Balance.ROAD_REACH * Balance.ROAD_REACH) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.road_far").withStyle(ChatFormatting.RED));
            return false;
        }
        return true;
    }

    /** Cleans roads to deleted settlement and returns any in-transit cargo/movers back to source towns. */
    public static void onSettlementRemoved(MinecraftServer server, Settlement removed) {
        SettlementManager mgr = SettlementManager.get(server);
        Convoys.removeSnapshot(removed.id);
        RoadPath.invalidate(removed.id);
        long now = server.overworld() != null ? server.overworld().getGameTime() : 0L;

        for (Settlement other : mgr.all()) {
            other.roads.removeIf(r -> r.other().equals(removed.id));
            RoadPath.invalidate(other.id);
        }
        for (ConvoyRecord c : removed.convoys) {
            if (c.fromVillage()) continue;
            Settlement from = mgr.byId(c.from());
            if (from != null && !from.id.equals(removed.id)) {
                from.convoys.add(c.asReturning(now));
            }
        }
        mgr.setDirty();
    }

    /** Called every second from {@link SettlementEvents#tick} outside the loaded filter. */
    public static void tickServer(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        SettlementManager mgr = SettlementManager.get(server);
        long now = overworld.getGameTime();

        if (server.getTickCount() % 1200 == 0) {
            tickMinute(server, mgr, now);
        }

        long day = SettlementService.day(overworld);
        if (lastServerDay != day) {
            lastServerDay = day;
            tickDaily(server, mgr, day, now);
        }
    }

    public static void tickMinute(MinecraftServer server, SettlementManager mgr, long now) {
        for (Settlement s : List.copyOf(mgr.all())) {
            if (io.github.operagtx.hearthholm.settlement.Dormancy.asleep(s)) continue;   // a sleeping town's convoys wait on the road
            ServerLevel lvl = server.getLevel(s.dimension);
            if (lvl != null && lvl.isLoaded(s.center)) {
                Convoys.refreshSnapshot(lvl, s);
            }
            if (!s.convoys.isEmpty()) {
                Convoys.tickArrivals(server, s, now);
            }
        }
    }

    public static void tickDaily(MinecraftServer server, SettlementManager mgr, long day, long now) {
        boolean dirty = false;
        List<Settlement> all = List.copyOf(mgr.all());
        for (Settlement a : all) {
            if (a.roads.removeIf(r -> mgr.byId(r.other()) == null)) {
                RoadPath.invalidate(a.id);
                dirty = true;
            }
            ServerLevel aLevel = server.getLevel(a.dimension);
            if (aLevel == null || !aLevel.isLoaded(a.center)) continue;
            for (RoadLink link : List.copyOf(a.roads)) {
                Settlement b = mgr.byId(link.other());
                if (b == null || io.github.operagtx.hearthholm.settlement.Dormancy.asleep(a) || io.github.operagtx.hearthholm.settlement.Dormancy.asleep(b)) continue;   // no convoys or migrants to or from a sleeping town
                Convoys.tryDailyDispatch(aLevel, a, b, link, day, now);
                RoadLink refreshed = a.roadTo(b.id);
                if (refreshed != null) {
                    Migration.tryDaily(aLevel, a, b, refreshed, day, now);
                }
            }
        }
        if (dirty) mgr.setDirty();
    }

    /** Neighbours summary for Town Hall Overview: player's own towns within road distance first, then villages. */
    public static Component overviewSummary(ServerLevel level, Settlement s) {
        List<Settlement> ownTowns = nearbyOwnTowns(level, s);
        Component villageSummary = VillageManager.overviewSummary(level, s);
        if (ownTowns.isEmpty()) return villageSummary;

        MutableComponent combined = Component.empty();
        int shown = Math.min(2, ownTowns.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) combined.append(Component.literal(", "));
            Settlement t = ownTowns.get(i);
            boolean linked = s.roadTo(t.id) != null;
            combined.append(linked ? Component.literal("✔ ").append(t.displayName()) : t.displayName());
        }
        boolean hasVillages = !villageSummary.equals(Component.translatable("gui.hearthholm.neighbours_none"));
        if (hasVillages) {
            combined.append(Component.literal(", ")).append(villageSummary);
        } else if (ownTowns.size() > shown) {
            return Component.translatable("gui.hearthholm.neighbours_more", combined, ownTowns.size() - shown);
        }
        return combined;
    }

    private static List<Settlement> nearbyOwnTowns(ServerLevel level, Settlement s) {
        List<Settlement> out = new ArrayList<>();
        for (Settlement other : SettlementManager.get(level.getServer()).all()) {
            if (other == s || !other.owner.equals(s.owner) || !other.dimension.equals(s.dimension)) continue;
            if (horizontalDistance(s.center, other.center) <= Balance.ROAD_MAX_DISTANCE) {
                out.add(other);
            }
        }
        out.sort(Comparator.comparingInt(o -> horizontalDistance(s.center, o.center)));
        return out;
    }

    public static void handleRequest(ServerPlayer player, Payloads.RoadsRequest p) {
        if (!allowAction(player)) return;
        ServerLevel level = player.level();
        Settlement s = SettlementService.deskSettlement(level, p.desk());
        if (s == null || !SettlementService.canManage(player, s)) return;
        if (player.blockPosition().distSqr(s.center) > (double) Balance.ROAD_REACH * Balance.ROAD_REACH) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.road_far").withStyle(ChatFormatting.RED));
            return;
        }
        sendView(player, level, s);
    }

    public static void handleAction(ServerPlayer player, Payloads.RoadsAction p) {
        if (!allowAction(player)) return;
        ServerLevel level = player.level();
        Settlement a = SettlementService.deskSettlement(level, p.desk());
        if (a == null) return;
        Settlement b = SettlementManager.get(level.getServer()).byId(p.other());
        if (b == null) {
            sendView(player, level, a);
            return;
        }
        switch (p.action()) {
            case Payloads.RoadsAction.BUILD -> buildRoad(player, level, a, b);
            case Payloads.RoadsAction.CLOSE -> closeRoad(player, level, a, b);
            case Payloads.RoadsAction.TOGGLE_FLAG -> toggleFlag(player, level, a, b, p.arg());
            default -> {}
        }
        sendView(player, level, a);
    }

    private static boolean allowAction(ServerPlayer player) {
        long now = player.level().getGameTime();
        Long last = LAST_ACTION_TICK.get(player.getUUID());
        if (last != null && now - last < THROTTLE_TICKS) return false;
        LAST_ACTION_TICK.put(player.getUUID(), now);
        return true;
    }

    public static void sendView(ServerPlayer player, ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        long day = SettlementService.day(level);
        int stoneHave = countStone(level, s);
        int marksHave = countMarks(level, s);
        boolean relocatingSelf = isRelocating(s, now);
        boolean atLimit = s.roads.size() >= Balance.ROAD_MAX_PER_TOWN;

        List<Payloads.RoadsData.TownEntry> towns = new ArrayList<>();
        for (Settlement other : SettlementManager.get(level.getServer()).all()) {
            if (other == s || !other.owner.equals(s.owner) || !other.dimension.equals(s.dimension)) continue;
            int dist = horizontalDistance(s.center, other.center);
            RoadLink link = s.roadTo(other.id);
            if (link == null && dist > Balance.ROAD_MAX_DISTANCE) continue;
            towns.add(new Payloads.RoadsData.TownEntry(
                    other.id, other.displayName(), dist, link != null,
                    relocatingSelf || isRelocating(other, now),
                    atLimit, other.roads.size() >= Balance.ROAD_MAX_PER_TOWN,
                    link != null ? link.flags() : RoadLink.DEFAULT_FLAGS,
                    stoneHave, stoneCost(dist), marksHave, marksCost(dist)));
        }
        towns.sort(Comparator.comparing((Payloads.RoadsData.TownEntry e) -> !e.linked())
                .thenComparingInt(Payloads.RoadsData.TownEntry::distance));

        List<Payloads.RoadsData.VillageEntry> villages = new ArrayList<>();
        if (level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
            List<VillageData> list = io.github.operagtx.hearthholm.world.village.NeighbourState
                    .get(level.getServer()).neighboursOf(s.center, Balance.VILLAGE_NEIGHBOUR_RADIUS);
            for (VillageData v : list) {
                int dist = horizontalDistance(s.center, v.center);
                boolean allied = v.isAlly(s.id);
                int nextFeast = VillageFeasts.daysUntilNextFeast(day, v);
                villages.add(new Payloads.RoadsData.VillageEntry(
                        v.id, v.displayName(), v.kind.label(), dist, v.relation(s.id),
                        allied, nextFeast, allied && nextFeast == 0));
            }
        }

        List<Payloads.RoadsData.ConvoyLine> convoys = Convoys.clientConvoyLines(s, now);
        ServerPlayNetworking.send(player, new Payloads.RoadsData(
                s.center, s.displayName(), s.roads.size(), Balance.ROAD_MAX_PER_TOWN, towns, villages, convoys));
    }
}
