package io.github.operagtx.hearthholm.world.fort;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.BubbleLines;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Wave G2: prisoners in fort cages, waiting to be freed and recruited when the town has free beds. */
public final class FortPrisoners {
    public static final String TAG_PREFIX = "hh_fort_prisoner:";

    private FortPrisoners() {}

    public static boolean isPrisoner(SettlerEntity e) {
        for (String t : e.entityTags()) {
            if (t.startsWith(TAG_PREFIX)) return true;
        }
        return false;
    }

    public static @Nullable UUID fortIdOf(SettlerEntity e) {
        for (String t : e.entityTags()) {
            if (t.startsWith(TAG_PREFIX)) {
                try {
                    return UUID.fromString(t.substring(TAG_PREFIX.length()));
                } catch (IllegalArgumentException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    /** Spawns 2..4 prisoners inside the fort's cage according to {@code meta.prisoners}. */
    public static void spawnPrisoners(ServerLevel level, FortData fort, Blueprint bp, JsonObject meta) {
        JsonArray arr = meta.getAsJsonArray("prisoners");
        if (arr == null || arr.isEmpty()) return;
        RandomSource rnd = level.getRandom();
        int count = Math.min(arr.size(), 2 + rnd.nextInt(Math.max(1, Math.min(3, arr.size() - 1))));
        String tag = TAG_PREFIX + fort.id;
        for (int i = 0; i < count; i++) {
            JsonArray p = arr.get(i).getAsJsonArray();
            BlockPos pos = bp.toWorld(fort.stake, fort.facing, p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt());
            SettlerEntity e = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
            if (e == null) continue;
            e.setup(SettlerProfile.random(rnd, false), null);
            e.markArrived();
            e.setPersistenceRequired();
            e.addTag(tag);
            e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
            level.addFreshEntity(e);
        }
    }

    /** Keeps unclaimed cage prisoners stationary inside the cage and occasionally calls for help. */
    public static void tickPrisonerIdle(SettlerEntity s) {
        s.setStatus("prisoner");
        s.setFood(SettlerEntity.MAX_FOOD);
        if (!s.getNavigation().isDone()) s.getNavigation().stop();
        if (s.tickCount % 160 == 20 && !s.hasBubble()) {
            int idx = BubbleLines.pickIndex("fort_prisoner_help", s.getRandom(), -1);
            Component line = idx < 0 ? null : BubbleLines.line("fort_prisoner_help", idx, "", "");
            if (line != null) s.showBubble(line, 80);
        }
    }

    /** Handles right-clicking a prisoner: requires an open (or broken) cage gate and free beds in the nearest settlement. */
    public static void onInteract(ServerPlayer player, SettlerEntity prisoner) {
        if (!isPrisoner(prisoner)) return;
        ServerLevel level = player.level();
        UUID fortId = fortIdOf(prisoner);
        FortData fort = fortId == null ? null : FortStorage.get(level.getServer()).byId(fortId);

        if (fort != null && !isCageOpen(level, fort)) {
            sayBubble(prisoner, "fort_prisoner_locked", "");
            player.sendSystemMessage(Component.translatable("message.hearthholm.fort_prisoner_locked").withStyle(ChatFormatting.GOLD));
            return;
        }

        Settlement s = nearestWithFreeBed(level, player);
        if (s == null) {
            sayBubble(prisoner, "fort_prisoner_wait", "");
            player.sendSystemMessage(Component.translatable("message.hearthholm.fort_prisoner_wait").withStyle(ChatFormatting.YELLOW));
            return;
        }

        List<SettlerEntity> cohort = new ArrayList<>();
        cohort.add(prisoner);
        if (fortId != null) {
            String tag = TAG_PREFIX + fortId;
            for (SettlerEntity other : level.getEntitiesOfClass(SettlerEntity.class, prisoner.getBoundingBox().inflate(10),
                    x -> x != prisoner && x.isAlive() && x.entityTags().contains(tag))) {
                cohort.add(other);
            }
        }

        int joined = 0;
        for (SettlerEntity candidate : cohort) {
            if (s.freeBeds() <= 0 || s.residents.size() >= s.popCap()) {
                sayBubble(candidate, "fort_prisoner_wait", s.displayName().getString());
                continue;
            }
            if (recruitOne(level, s, candidate, fortId)) {
                joined++;
            }
        }
        if (joined > 0) {
            level.playSound(null, prisoner.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1f, 1.1f);
            SettlementService.manager(level).setDirty();
        }
    }

    private static boolean recruitOne(ServerLevel level, Settlement s, SettlerEntity prisoner, @Nullable UUID fortId) {
        if (fortId != null) prisoner.removeTag(TAG_PREFIX + fortId);
        prisoner.entityTags().removeIf(t -> t.startsWith(TAG_PREFIX));
        prisoner.assignSettlement(s.id);
        s.residents.add(new ResidentRecord(prisoner.getUUID(), prisoner.profile()));
        s.assignBeds();
        prisoner.addThought("rescued", 12, 48000);
        sayBubble(prisoner, "fort_prisoner_freed", s.displayName().getString());
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, prisoner.getX(), prisoner.getY() + 1.0, prisoner.getZ(), 10, 0.3, 0.5, 0.3, 0.05);
        SettlementService.notifyOwner(prisoner, Component.translatable("message.hearthholm.fort_prisoner_joined",
                prisoner.getName(), s.displayName()).withStyle(ChatFormatting.GREEN));
        return true;
    }

    public static boolean isCageOpen(ServerLevel level, FortData fort) {
        Blueprint bp = BlueprintLibrary.fort(fort.kind.id());
        JsonObject meta = BlueprintLibrary.fortMeta(fort.kind.id());
        if (bp == null || meta == null) return true;
        JsonElement el = meta.get("cage_gate");
        if (el == null || el.isJsonNull()) return true;
        JsonArray arr = el.getAsJsonArray();
        BlockPos gatePos = bp.toWorld(fort.stake, fort.facing, arr.get(0).getAsInt(), arr.get(1).getAsInt(), arr.get(2).getAsInt());
        BlockState st = level.getBlockState(gatePos);
        if (!(st.getBlock() instanceof PalisadeGateBlock) && !(st.getBlock() instanceof DoorBlock)) return true;
        return st.hasProperty(DoorBlock.OPEN) && st.getValue(DoorBlock.OPEN);
    }

    private static @Nullable Settlement nearestWithFreeBed(ServerLevel level, ServerPlayer player) {
        Settlement best = null;
        double bestDist = Double.MAX_VALUE;
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (!s.dimension.equals(level.dimension()) || !SettlementService.canManage(player, s)) continue;
            if (s.freeBeds() <= 0 || s.residents.size() >= s.popCap()) continue;
            double d = s.center.distSqr(player.blockPosition());
            if (d < bestDist) {
                bestDist = d;
                best = s;
            }
        }
        return best;
    }

    private static void sayBubble(SettlerEntity s, String pool, String townName) {
        int idx = BubbleLines.pickIndex(pool, s.getRandom(), -1);
        Component line = idx < 0 ? null : BubbleLines.line(pool, idx, townName, "");
        if (line != null) s.showBubble(line, 120);
    }
}
