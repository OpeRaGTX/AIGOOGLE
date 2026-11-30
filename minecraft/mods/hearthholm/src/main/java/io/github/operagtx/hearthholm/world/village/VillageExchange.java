package io.github.operagtx.hearthholm.world.village;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Wave G3: once-per-season specialist hiring/swap and sending a settlement resident to boost relations. */
public final class VillageExchange {
    private VillageExchange() {}

    public static Profession specialistProfessionFor(VillageKind kind) {
        return switch (kind) {
            case FOREST -> Professions.LUMBERJACK;
            case FISHING -> Professions.FISHER;
            case MINING -> Professions.MINER;
        };
    }

    public static int currentSeasonKey(ServerLevel level) {
        long day = SettlementService.day(level);
        if (Balance.SEASONS_ENABLED != 0) {
            return Seasons.yearForDay(day) * 4 + Seasons.seasonForDay(day).ordinal();
        }
        return (int) Math.floorDiv(day, 7L);
    }

    public static boolean canExchange(ServerLevel level, VillageData v, @Nullable Settlement s) {
        if (v.isRuins() || s == null) return false;
        if (v.relation(s.id) < Balance.VILLAGE_EXCHANGE_MIN_RELATION) return false;
        return v.extra.exchangeSeasonKey != currentSeasonKey(level);
    }

    public static boolean recruitForMarks(ServerPlayer player, ServerLevel level, VillageData v,
                                          @Nullable Settlement s, NeighbourState state) {
        if (s == null || !SettlementService.canManage(player, s)) return false;
        if (!canExchange(level, v, s)) return false;
        if (s.freeBeds() <= 0 || s.residents.size() >= s.popCap()) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.village_no_beds").withStyle(ChatFormatting.RED));
            return false;
        }
        int cost = Balance.VILLAGE_EXCHANGE_MARKS;
        if (VillageTrade.countPlainItem(player.getInventory(), ModItems.HEARTH_MARK) < cost) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.village_need_marks").withStyle(ChatFormatting.RED));
            return false;
        }
        VillageTrade.takePlainItem(player.getInventory(), ModItems.HEARTH_MARK, cost);

        if (!spawnSpecialistFor(level, v, s)) return false;
        v.extra.exchangeSeasonKey = currentSeasonKey(level);
        state.setDirty();
        SettlementService.manager(level).setDirty();
        level.playSound(null, player.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1.0f, 1.05f);
        player.sendSystemMessage(Component.translatable("message.hearthholm.village_exchange_hired",
                specialistProfessionFor(v.kind).label(), v.displayName(), s.displayName()).withStyle(ChatFormatting.GREEN));
        return true;
    }

    public static boolean swapResident(ServerPlayer player, ServerLevel level, VillageData v,
                                       @Nullable Settlement s, @Nullable UUID residentId, NeighbourState state) {
        if (s == null || residentId == null || !SettlementService.canManage(player, s)) return false;
        if (!canExchange(level, v, s)) return false;
        ResidentRecord rr = validateMovableResident(s, residentId);
        if (rr == null) return false;

        departResident(level, s, rr, v);
        if (!spawnSpecialistFor(level, v, s)) return false;
        v.extra.exchangeSeasonKey = currentSeasonKey(level);
        state.setDirty();
        SettlementService.manager(level).setDirty();
        level.playSound(null, player.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1.0f, 1.05f);
        player.sendSystemMessage(Component.translatable("message.hearthholm.village_exchange_hired",
                specialistProfessionFor(v.kind).label(), v.displayName(), s.displayName()).withStyle(ChatFormatting.GREEN));
        return true;
    }

    public static boolean sendResident(ServerPlayer player, ServerLevel level, VillageData v,
                                       @Nullable Settlement s, @Nullable UUID residentId, NeighbourState state) {
        if (v.isRuins() || s == null || residentId == null || !SettlementService.canManage(player, s)) return false;
        ResidentRecord rr = validateMovableResident(s, residentId);
        if (rr == null) return false;

        Component name = rr.profile.name();
        departResident(level, s, rr, v);
        v.addRelation(s.id, Balance.VILLAGE_SEND_RESIDENT_RELATION);
        state.setDirty();
        SettlementService.manager(level).setDirty();
        level.playSound(null, player.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 1.0f, 1.0f);
        player.sendSystemMessage(Component.translatable("message.hearthholm.village_resident_sent",
                name, v.displayName(), Balance.VILLAGE_SEND_RESIDENT_RELATION).withStyle(ChatFormatting.GREEN));
        return true;
    }

    public static @Nullable ResidentRecord validateMovableResident(Settlement s, UUID id) {
        ResidentRecord rr = s.resident(id);
        if (rr == null || rr.isAway() || rr.family.stage() == io.github.operagtx.hearthholm.social.FamilyData.STAGE_CHILD || rr.family.retired()) return null;
        return rr;
    }

    private static void departResident(ServerLevel level, Settlement s, ResidentRecord rr, VillageData v) {
        Component msg = Component.translatable("message.hearthholm.village_resident_left_to_village",
                rr.profile.name(), v.displayName());
        if (level.getEntity(rr.uuid) instanceof SettlerEntity se && !se.isLeaving()) {
            se.leave(msg);
        } else {
            Families.onResidentGone(level, s, rr.uuid);
            s.removeResident(rr.uuid);
        }
    }

    private static boolean spawnSpecialistFor(ServerLevel level, VillageData v, Settlement s) {
        SettlerEntity e = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (e == null) return false;
        Profession prof = specialistProfessionFor(v.kind);
        RandomSource rnd = level.getRandom();
        SettlerProfile base = SettlerProfile.random(rnd, false);
        List<Integer> stats = new ArrayList<>();
        for (Stat st : Stat.values()) {
            int val = base.stat(st);
            if (prof.weight(st) >= 2) {
                val = Math.max(val, 7 + rnd.nextInt(3));
            } else if (prof.weight(st) >= 1) {
                val = Math.max(val, 5 + rnd.nextInt(3));
            }
            stats.add(Math.min(10, val));
        }
        SettlerProfile trained = base.withStats(stats);
        BlockPos spawnPos = SettlementService.arrivalSpot(level, s);

        e.setup(trained, s.id);
        e.snapTo(spawnPos.getX() + 0.5, spawnPos.getY(), spawnPos.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
        e.setProfession(prof);
        e.grantExpeditionXp(SettlerEntity.LEVEL_XP[2]);
        level.addFreshEntity(e);

        s.residents.add(new ResidentRecord(e.getUUID(), e.profile()));
        s.assignBeds();
        e.syncRecord();
        return true;
    }
}
