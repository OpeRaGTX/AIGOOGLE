package io.github.operagtx.hearthholm.town.bard;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.town.Tavern;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave B1: manages unique-bard validation and evening tavern performances (12000..14500),
 * awarding mood buffs to listeners within 12 blocks and renown on first performance of each ballad.
 */
public final class BardPerformance {
    public static final long WINDOW_START = 12000L;
    public static final long WINDOW_END = 14500L;
    private static final double LISTEN_RADIUS = 12.0;

    private static final class Active {
        UUID bardId;
        long lastTick;
        int perfTicks;
        int balladIndex;
        boolean heroReacted;
    }

    private static final Map<UUID, Active> ACTIVE = new HashMap<>();
    private static final Map<UUID, Long> LAST_ANNOUNCED_DAY = new HashMap<>();

    private BardPerformance() {}

    public static void reset() {
        ACTIVE.clear();
        LAST_ANNOUNCED_DAY.clear();
    }

    public static boolean isWindow(long tod) {
        return tod >= WINDOW_START && tod < WINDOW_END;
    }

    public static boolean isUniqueProfessionTaken(Settlement s, @Nullable SettlerEntity candidate) {
        UUID skip = candidate == null ? null : candidate.getUUID();
        for (ResidentRecord r : s.residents) {
            if (skip != null && skip.equals(r.uuid)) continue;
            if (Professions.BARD.id().equals(r.profession)) return true;
        }
        return false;
    }

    public static boolean isActiveFor(@Nullable Settlement s) {
        if (s == null) return false;
        if (ACTIVE.containsKey(s.id)) return true;
        if (Tavern.keg(s) == null) return false;
        for (ResidentRecord r : s.residents) {
            if (Professions.BARD.id().equals(r.profession)) return true;
        }
        return false;
    }

    public static @Nullable SettlerEntity activeBard(ServerLevel level, Settlement s) {
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (!isWindow(tod)) {
            ACTIVE.remove(s.id);
            return null;
        }
        Active a = ACTIVE.get(s.id);
        if (a == null || level.getGameTime() - a.lastTick > 40L) return null;
        if (level.getEntity(a.bardId) instanceof SettlerEntity se && se.isAlive()) return se;
        return null;
    }

    public static void ensureLute(SettlerEntity s) {
        if (ModItems.LUTE != null && !s.getMainHandItem().is(ModItems.LUTE)) {
            s.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.LUTE));
        }
    }

    public static boolean tickEvening(ServerLevel level, Settlement st, SettlerEntity bard, BlockPos keg) {
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (!isWindow(tod)) {
            ACTIVE.remove(st.id);
            return false;
        }

        if (bard.getVehicle() instanceof SeatEntity) bard.stopRiding();
        bard.getNavigation().stop();
        ensureLute(bard);
        bard.setStatus("bard_singing");
        bard.getLookControl().setLookAt(Vec3.atCenterOf(keg));

        if (st.ballads.isEmpty()) {
            Songbook.composeFromChronicle(level, st, bard);
        }
        if (st.ballads.isEmpty()) return false;

        long now = level.getGameTime();
        long day = SettlementService.day(level.getServer().overworld()) + 1L;
        Active a = ACTIVE.computeIfAbsent(st.id, k -> new Active());
        boolean freshSession = a.bardId == null || !a.bardId.equals(bard.getUUID()) || now - a.lastTick > 40L;
        if (freshSession) {
            a.bardId = bard.getUUID();
            a.perfTicks = 0;
            a.heroReacted = false;
            a.balladIndex = pickBalladIndex(st, day);
        }
        a.lastTick = now;
        a.perfTicks++;

        int idx = Math.max(0, Math.min(a.balladIndex, st.ballads.size() - 1));
        Ballad current = st.ballads.get(idx);

        if (!Long.valueOf(day).equals(LAST_ANNOUNCED_DAY.get(st.id))) {
            LAST_ANNOUNCED_DAY.put(st.id, day);
            SettlementService.notify(level, st,
                    Component.translatable("message.hearthholm.bard_performs", bard.getDisplayName(), current.title())
                            .withStyle(ChatFormatting.GOLD));
            Social.say(bard, "bard_announce", 3);
        }

        if (a.perfTicks % 18 == 1) {
            level.sendParticles(ParticleTypes.NOTE,
                    bard.getX() + (level.getRandom().nextDouble() - 0.5) * 0.6,
                    bard.getY() + 2.1,
                    bard.getZ() + (level.getRandom().nextDouble() - 0.5) * 0.6,
                    1, 0.0, 0.0, 0.0, level.getRandom().nextInt(24) / 24.0);
            float pitch = 0.8f + level.getRandom().nextFloat() * 0.5f;
            level.playSound(null, bard.blockPosition(), SoundEvents.NOTE_BLOCK_HARP.value(), SoundSource.NEUTRAL, 0.8f, pitch);
        }

        if (a.perfTicks % 20 == 5) {
            AABB box = bard.getBoundingBox().inflate(LISTEN_RADIUS, 4.0, LISTEN_RADIUS);
            String targetHeroName = current.person().getString();
            for (SettlerEntity listener : level.getEntitiesOfClass(SettlerEntity.class, box,
                    e -> e != bard && e.isAlive() && st.id.equals(e.settlementId()))) {
                if (listener.distanceToSqr(bard) > LISTEN_RADIUS * LISTEN_RADIUS) continue;
                listener.addThought("ballad", Balance.BALLAD_MOOD, 2400);
                if (!a.heroReacted && !targetHeroName.isBlank()
                        && listener.getName().getString().equals(targetHeroName)) {
                    Social.say(listener, "hero_of_ballad", 2);
                    a.heroReacted = true;
                }
            }
        }

        if (!current.sung() && a.perfTicks >= 40) {
            st.ballads.set(idx, current.withSung());
            st.addRenown(Balance.BALLAD_RENOWN);
            bard.gainXp(5);
            SettlementService.manager(level).setDirty();
        }
        return true;
    }

    private static int pickBalladIndex(Settlement st, long day) {
        for (int i = 0; i < st.ballads.size(); i++) {
            if (!st.ballads.get(i).sung()) return i;
        }
        return Math.floorMod((int) day, st.ballads.size());
    }
}
