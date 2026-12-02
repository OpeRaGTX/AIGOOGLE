package io.github.operagtx.hearthholm.town.diplomacy;

import io.github.operagtx.hearthholm.block.UnionStoneBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.GreatWorks;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState.*;
import io.github.operagtx.hearthholm.town.road.Convoys;
import io.github.operagtx.hearthholm.town.road.Roads;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave V1: shared Union Stone monument built near the border of two allied player towns.
 * Tracks standing status, grants daily mood/convoy speed/treaty discount bonuses, and dispatches
 * free surplus material convoys from the partner town while under construction.
 */
public final class UnionStone {
    private static final String BLUEPRINT_ID = "union_monument";
    private static final int REACH = 7, BELOW = 2, ABOVE = 9;

    private UnionStone() {}

    public static void onPlaced(ServerLevel level, BlockPos pos) {
        Settlement a = SettlementManager.get(level.getServer()).at(level.dimension(), pos);
        if (a == null) return;
        DiplomacyState state = DiplomacyState.get(level.getServer());
        SettlementManager mgr = SettlementManager.get(level.getServer());

        UnionRecord best = null;
        Settlement bestAlly = null;
        int bestDist = Integer.MAX_VALUE;
        for (UnionRecord u : state.unions) {
            if (!u.agreed() || !u.involves(a.id)) continue;
            if (u.builderTown() != null && !u.builderTown().equals(a.id) && u.stonePos() != null) continue;
            Settlement b = mgr.byId(u.other(a.id));
            if (b == null || !b.dimension.equals(a.dimension)) continue;
            if (Diplomacy.level(level.getServer(), a.id, b.id) < Diplomacy.UNION) continue;
            int d = borderDistance(a, b, pos);
            if (d < bestDist) {
                bestDist = d;
                best = u;
                bestAlly = b;
            }
        }
        if (best == null || bestAlly == null) {
            SettlementService.notify(level, a, Component.translatable("message.hearthholm.union_stone_no_pact")
                    .withStyle(ChatFormatting.RED));
            return;
        }
        if (best.stonePos() != null && best.stands() && a.id.equals(best.builderTown())
                && !best.stonePos().equals(pos) && level.isLoaded(best.stonePos())
                && level.getBlockState(best.stonePos()).getBlock() instanceof UnionStoneBlock) {
            return;   // already have an active Union Stone for this union
        }
        if (bestDist > Balance.V1_UNION_MAX_DIST) {
            SettlementService.notify(level, a, Component.translatable("message.hearthholm.union_stone_far",
                    bestDist, Balance.V1_UNION_MAX_DIST).withStyle(ChatFormatting.RED));
            return;
        }

        state.replaceUnion(new UnionRecord(best.a(), best.b(), true, a.id, pos.immutable(),
                false, best.renownAwarded(), best.lastSupplyDay()));
        check(level, a);
    }

    /** Horizontal distance from {@code pos} to {@code a}'s territory border facing {@code b}. */
    public static int borderDistance(Settlement a, Settlement b, BlockPos pos) {
        double dx = b.center.getX() - a.center.getX();
        double dz = b.center.getZ() - a.center.getZ();
        double len = Math.hypot(dx, dz);
        if (len < 1.0) return Roads.horizontalDistance(pos, a.center);
        double bx = a.center.getX() + (dx / len) * a.radius();
        double bz = a.center.getZ() + (dz / len) * a.radius();
        return (int) Math.round(Math.hypot(pos.getX() - bx, pos.getZ() - bz));
    }

    public static void describe(ServerPlayer player, BlockPos pos) {
        ServerLevel sl = player.level();
        Settlement s = SettlementManager.get(sl.getServer()).at(sl.dimension(), pos);
        if (s == null) return;
        check(sl, s);
        DiplomacyState state = DiplomacyState.get(sl.getServer());
        for (UnionRecord u : state.unions) {
            if (!u.involves(s.id) || u.stonePos() == null || !u.stonePos().equals(pos)) continue;
            if (u.stands()) {
                Settlement other = SettlementManager.get(sl.getServer()).byId(u.other(s.id));
                Component name = other != null ? other.displayName() : Component.literal("?");
                player.sendSystemMessage(Component.translatable("message.hearthholm.union_stone_done", name)
                        .withStyle(ChatFormatting.GOLD));
            } else {
                int have = builtBlocks(sl, pos);
                player.sendSystemMessage(Component.translatable("message.hearthholm.union_need",
                        have, Balance.V1_UNION_MIN_BLOCKS).withStyle(ChatFormatting.YELLOW));
            }
            return;
        }
        player.sendSystemMessage(Component.translatable("message.hearthholm.union_stone_no_pact")
                .withStyle(ChatFormatting.RED));
    }

    public static int builtBlocks(ServerLevel level, BlockPos stone) {
        int n = 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = -BELOW; y <= ABOVE; y++) {
            for (int x = -REACH; x <= REACH; x++) {
                for (int z = -REACH; z <= REACH; z++) {
                    m.set(stone.getX() + x, stone.getY() + y, stone.getZ() + z);
                    if (GreatWorks.isBuilt(level.getBlockState(m))) n++;
                }
            }
        }
        return n;
    }

    /** Periodic 30 s check + daily pride thought grant called from {@link Diplomacy}. */
    public static void tick(ServerLevel level, Settlement s) {
        if (level.getGameTime() % 600 == 17) {
            check(level, s);
        }
        if (level.getGameTime() % 100 != 0) return;
        DiplomacyState state = DiplomacyState.get(level.getServer());
        boolean standing = false;
        for (UnionRecord u : state.unions) {
            if (u.stands() && u.involves(s.id) && Diplomacy.level(level.getServer(), u.a(), u.b()) >= Diplomacy.UNION) {
                standing = true;
                break;
            }
        }
        if (!standing) return;
        for (ResidentRecord rr : s.residents) {
            if (rr.isAway()) continue;
            if (level.getEntity(rr.uuid) instanceof SettlerEntity se && se.isAlive() && !se.hasThought("union_pride")) {
                se.addThought("union_pride", 3, 24000L);
            }
        }
    }

    public static void check(ServerLevel level, Settlement s) {
        MinecraftServer server = level.getServer();
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);

        for (UnionRecord u : List.copyOf(state.unions)) {
            if (!u.agreed() || !u.involves(s.id) || u.builderTown() == null || !u.builderTown().equals(s.id)) continue;
            BlockPos pos = u.stonePos();
            if (pos == null || !level.isLoaded(pos)) continue;

            Settlement other = mgr.byId(u.other(s.id));
            boolean unionLevel = other != null && Diplomacy.level(server, u.a(), u.b()) >= Diplomacy.UNION;
            boolean heartHere = level.getBlockState(pos).getBlock() instanceof UnionStoneBlock;
            boolean up = heartHere && unionLevel && s.contains(level.dimension(), pos)
                    && builtBlocks(level, pos) >= Balance.V1_UNION_MIN_BLOCKS;

            if (up && !u.stands()) {
                boolean firstTime = !u.renownAwarded();
                state.replaceUnion(new UnionRecord(u.a(), u.b(), true, u.builderTown(), pos, true, true, u.lastSupplyDay()));
                if (firstTime && other != null) {
                    s.addRenown(Balance.V1_UNION_RENOWN);
                    other.addRenown(Balance.V1_UNION_RENOWN);
                    mgr.setDirty();
                    ServerLevel otherLvl = server.getLevel(other.dimension);
                    String aName = s.displayName().getString();
                    String bName = other.displayName().getString();
                    Memorials.recordEvent(level, s, ChronicleEntry.KIND_UNION,
                            Component.translatable("chronicle.hearthholm.union", other.displayName()), null, aName, bName);
                    if (otherLvl != null) {
                        Memorials.recordEvent(otherLvl, other, ChronicleEntry.KIND_UNION,
                                Component.translatable("chronicle.hearthholm.union", s.displayName()), null, bName, aName);
                    }
                }
                if (other != null) {
                    SettlementService.notify(level, s, Component.translatable("message.hearthholm.union_stone_done",
                            other.displayName()).withStyle(ChatFormatting.GOLD));
                    ServerLevel otherLvl = server.getLevel(other.dimension);
                    if (otherLvl != null) {
                        SettlementService.notify(otherLvl, other, Component.translatable("message.hearthholm.union_stone_done",
                                s.displayName()).withStyle(ChatFormatting.GOLD));
                    }
                }
                Fx.levelUp(level, pos, true);
                level.playSound(null, pos, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.NEUTRAL, 1.0f, 1.0f);
            } else if (!up && u.stands()) {
                BlockPos nextPos = heartHere ? pos : null;
                state.replaceUnion(new UnionRecord(u.a(), u.b(), true, u.builderTown(), nextPos, false, u.renownAwarded(), u.lastSupplyDay()));
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.union_stone_lost")
                        .withStyle(ChatFormatting.RED));
                if (other != null) {
                    ServerLevel otherLvl = server.getLevel(other.dimension);
                    if (otherLvl != null) {
                        SettlementService.notify(otherLvl, other, Component.translatable("message.hearthholm.union_stone_lost")
                                .withStyle(ChatFormatting.RED));
                    }
                }
            }
        }
    }

    /** True when this pair currently has an active standing Union Stone and union relation. */
    public static boolean activeBonus(MinecraftServer server, UUID a, UUID b) {
        if (Diplomacy.level(server, a, b) < Diplomacy.UNION) return false;
        UnionRecord u = DiplomacyState.get(server).union(a, b);
        return u != null && u.agreed() && u.stands();
    }

    public static @Nullable UnionRecord forPair(MinecraftServer server, UUID a, UUID b) {
        return DiplomacyState.get(server).union(a, b);
    }

    /** Daily pass: if ally A has a queued {@code union_monument}, ally B sends up to half its missing materials free. */
    public static void tryDailySupply(MinecraftServer server, long day, long now) {
        DiplomacyState state = DiplomacyState.get(server);
        SettlementManager mgr = SettlementManager.get(server);
        for (UnionRecord u : List.copyOf(state.unions)) {
            if (!u.agreed() || u.stands() || day <= u.lastSupplyDay()) continue;
            if (Diplomacy.level(server, u.a(), u.b()) < Diplomacy.UNION) continue;

            for (UUID sideId : List.of(u.a(), u.b())) {
                Settlement builder = mgr.byId(sideId);
                Settlement partner = mgr.byId(u.other(sideId));
                if (builder == null || partner == null) continue;
                if (!hasQueuedUnionMonument(builder)) continue;

                ServerLevel pLevel = server.getLevel(partner.dimension);
                if (pLevel == null || !pLevel.isLoaded(partner.center)) continue;
                List<ItemStack> cargo = Convoys.collectBuildHalfForProject(pLevel, partner, builder, BLUEPRINT_ID);
                if (cargo.isEmpty()) continue;

                int dist = Roads.horizontalDistance(partner.center, builder.center);
                int days = transitDays(server, partner, builder, dist, partner.roadTo(builder.id) != null);
                long arriveTick = now + days * 24000L;
                UUID cid = UUID.randomUUID();
                builder.convoys.add(new ConvoyRecord(cid, partner.id, partner.displayName().getString(),
                        now, arriveTick, List.copyOf(cargo), null, new net.minecraft.nbt.CompoundTag(),
                        null, new net.minecraft.nbt.CompoundTag(), null, false, "", false, 0, "union_mat"));
                Component sum = Convoys.cargoSummary(cargo, false);
                long dispDay = day + 1L;
                partner.recordConvoyLog(new ConvoyRecord.ConvoyLog(cid, builder.id, builder.displayName().getString(),
                        true, dispDay, arriveTick, sum, false));
                builder.recordConvoyLog(new ConvoyRecord.ConvoyLog(cid, partner.id, partner.displayName().getString(),
                        false, dispDay, arriveTick, sum, false));
                state.replaceUnion(new UnionRecord(u.a(), u.b(), true, builder.id, u.stonePos(),
                        u.stands(), u.renownAwarded(), day));
                mgr.setDirty();
                break;
            }
        }
    }

    private static boolean hasQueuedUnionMonument(Settlement s) {
        for (var p : s.buildQueue) {
            if (BLUEPRINT_ID.equals(p.blueprintId.getPath())) return true;
        }
        return false;
    }

    public static int transitDays(MinecraftServer server, Settlement a, Settlement b, int dist, boolean hasRoad) {
        int base = Convoys.transitDays(dist) + (hasRoad ? 0 : Balance.V1_PARCEL_EXTRA_DAYS);
        if (activeBonus(server, a.id, b.id)) {
            base = Math.max(1, base - 1);
        }
        return base;
    }
}
