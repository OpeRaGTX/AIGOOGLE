package io.github.operagtx.hearthholm.world.village;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.BubbleLines;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** Wave G3: village alliances, relation-threshold collapse, and allied fighters joining town raid defence. */
public final class VillageAlliance {
    private VillageAlliance() {}

    public static boolean formAlliance(ServerPlayer player, ServerLevel level, VillageData v,
                                       @Nullable Settlement s, NeighbourState state) {
        if (v.isRuins() || s == null || !SettlementService.canManage(player, s)) return false;
        if (v.isAlly(s.id)) return false;
        if (v.relation(s.id) < Balance.VILLAGE_ALLIANCE_MIN_RELATION) return false;

        int cost = Balance.VILLAGE_ALLIANCE_GIFT_MARKS;
        if (VillageTrade.countPlainItem(player.getInventory(), ModItems.HEARTH_MARK) < cost) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.village_need_marks").withStyle(ChatFormatting.RED));
            return false;
        }
        VillageTrade.takePlainItem(player.getInventory(), ModItems.HEARTH_MARK, cost);

        v.allies.add(s.id);
        state.setDirty();
        Fx.levelUp(level, player.blockPosition(), false);
        level.playSound(null, player.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1.0f, 1.15f);

        String vKey = "village.hearthholm.name." + Math.floorMod(v.nameIndex, 48);
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_VILLAGE,
                Component.translatable("chronicle.hearthholm.village_allied", v.displayName()), null,
                s.ownerName, vKey);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.village_alliance_formed",
                v.displayName()).withStyle(ChatFormatting.GOLD));
        return true;
    }

    public static void checkAllianceBreak(ServerLevel level, VillageData v, Settlement s, NeighbourState state) {
        if (!v.allies.contains(s.id)) return;
        if (v.relation(s.id) >= Balance.VILLAGE_ALLIANCE_BREAK_RELATION) return;
        v.allies.remove(s.id);
        state.setDirty();
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_VILLAGE,
                Component.translatable("chronicle.hearthholm.village_alliance_lost", v.displayName()), null);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.village_alliance_broken",
                v.displayName()).withStyle(ChatFormatting.RED));
    }

    /** Called when an Ashborn raid starts on a player settlement: allied neighbour villages send 2-3 guards. */
    public static void onSettlementRaidStart(ServerLevel level, Settlement s) {
        if (!level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) return;
        NeighbourState state = NeighbourState.get(level.getServer());
        List<VillageData> neighbours = state.neighboursOf(s.center, Balance.VILLAGE_NEIGHBOUR_RADIUS);
        int sentVillages = 0;
        for (VillageData v : neighbours) {
            if (!v.isAlly(s.id) || v.isRaidActive() || v.isRuins()) continue;
            if (sentVillages >= 2) break;
            int count = 2 + (s.raid.strength >= 8 ? 1 : 0);
            int spawned = spawnAlliesForSettlement(level, v, s, count);
            if (spawned > 0) {
                sentVillages++;
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.village_allies_arrived",
                        v.displayName(), spawned).withStyle(ChatFormatting.GOLD));
            }
        }
    }

    private static int spawnAlliesForSettlement(ServerLevel level, VillageData v, Settlement s, int count) {
        RandomSource rnd = level.getRandom();
        BlockPos gatePos = pickGateOrArrival(level, s);
        String tag = VillageResidents.TAG_ALLY_PREFIX + v.id + ":" + s.id;
        int spawned = 0;

        for (int i = 0; i < count; i++) {
            SettlerEntity f = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
            if (f == null) continue;
            BlockPos at = Threats.ground(level, gatePos.getX() + rnd.nextInt(5) - 2, gatePos.getZ() + rnd.nextInt(5) - 2);
            if (at == null) at = gatePos;

            f.setup(SettlerProfile.random(rnd, false), null);
            f.markArrived();
            f.setPersistenceRequired();
            f.addTag(tag);
            f.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
            f.setProfession(Professions.GUARD);
            f.grantExpeditionXp(SettlerEntity.LEVEL_XP[2]);
            f.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
            f.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            f.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            f.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            level.addFreshEntity(f);

            int idx = BubbleLines.pickIndex("village_ally_arrive", rnd, -1);
            if (idx >= 0) {
                Component line = BubbleLines.line("village_ally_arrive", idx, v.displayName().getString(), "");
                if (line != null) f.showBubble(line, 100);
            }
            spawned++;
        }
        return spawned;
    }

    private static BlockPos pickGateOrArrival(ServerLevel level, Settlement s) {
        if (!s.gates.isEmpty()) {
            BlockPos g = s.gates.get(level.getRandom().nextInt(s.gates.size()));
            if (level.isLoaded(g)) return g;
        }
        return SettlementService.arrivalSpot(level, s);
    }

    public static boolean isAllyDefending(SettlerEntity ally, LivingEntity target) {
        if (io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(target)) return false;
        if (!VillageResidents.isAlly(ally) || !(target instanceof Enemy)) return false;
        UUID sid = VillageResidents.targetSettlementOf(ally);
        if (sid == null || !(ally.level() instanceof ServerLevel sl)) return false;
        Settlement s = SettlementService.manager(sl).byId(sid);
        if (s == null || !s.dimension.equals(sl.dimension())) return false;
        double max = s.radius() + 36.0;
        return target.blockPosition().distSqr(s.center) <= max * max;
    }

    public static boolean tickAlly(ServerLevel level, SettlerEntity s, ForeignVillageActivity act) {
        UUID sid = VillageResidents.targetSettlementOf(s);
        UUID vid = VillageResidents.villageIdOf(s);
        Settlement town = sid == null ? null : SettlementManager.get(level.getServer()).byId(sid);
        VillageData v = vid == null ? null : NeighbourState.get(level.getServer()).byId(vid);

        boolean activeRaid = town != null && town.dimension.equals(level.dimension())
                && (town.raid.phase == RaidState.WARNING || town.raid.phase == RaidState.ACTIVE);
        s.setStatus("village_ally");

        if (activeRaid && !act.isDeparted()) {
            if (s.getTarget() != null && s.getTarget().isAlive()) return true;
            if (act.currentWalk() != null) {
                if (act.currentWalk().tick(s) != Task.Status.RUNNING) act.setWalk(null);
                return true;
            }
            if (act.waitTicks() > 0) {
                act.setWaitTicks(act.waitTicks() - 1);
                return true;
            }
            act.setWaitTicks(50);
            BlockPos guardSpot = town.gates.isEmpty()
                    ? town.center
                    : town.gates.get(Math.abs(s.getId()) % town.gates.size());
            Vec3 t = Vec3.atBottomCenterOf(guardSpot).add(s.getRandom().nextInt(9) - 4, 0, s.getRandom().nextInt(9) - 4);
            act.setWalk(new MoveTo(t, 2.5, 0.55));
            return true;
        }

        if (!act.isDeparted()) {
            act.setDeparted(true);
            String vName = v != null ? v.displayName().getString() : "";
            int idx = BubbleLines.pickIndex("village_ally_farewell", s.getRandom(), -1);
            if (idx >= 0) {
                Component line = BubbleLines.line("village_ally_farewell", idx, vName, "");
                if (line != null) s.showBubble(line, 100);
            }
            BlockPos leaveTarget = town != null ? SettlementService.arrivalSpot(level, town) : s.blockPosition().offset(20, 0, 20);
            act.setWalk(new MoveTo(Vec3.atBottomCenterOf(leaveTarget), 2.5, 0.55).noHop());
            act.setWaitTicks(220);
            return true;
        }

        if (act.currentWalk() != null && act.currentWalk().tick(s) == Task.Status.RUNNING && act.waitTicks() > 0) {
            act.setWaitTicks(act.waitTicks() - 1);
            return true;
        }
        s.discard();
        return false;
    }
}
