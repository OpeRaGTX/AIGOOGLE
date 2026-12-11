package io.github.operagtx.hearthholm.world.village;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.BubbleLines;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Wave G3: neighbour village Ashborn calls for help, messengers, village raid defence, refuse/timeout losses, and fire decor cleanup. */
public final class VillageAid {
    private static final String WAYPOINT_PREFIX = "village_aid:";
    private static final String TAG_MSG_ANNOUNCED = "hh_msg_announced";

    private VillageAid() {}

    /** Starts a call-for-help raid on {@code v} targeting player settlement {@code s} and dispatches a messenger. */
    public static @Nullable SettlerEntity triggerCallForHelp(ServerLevel level, VillageData v, Settlement s, NeighbourState state) {
        if (v.isRuins() || v.isRaidActive()) return null;
        long now = level.getGameTime();
        v.setRaidActive(true);
        v.setRaidSpawned(false);
        v.setRaidAccepted(false);
        v.raid.raidTargetSettlement = s.id;
        v.raid.raidStartTick = now;
        v.raid.raidEndTick = now + Balance.VILLAGE_RAID_HOLD_TICKS;
        v.raid.raiderIds.clear();

        SettlerEntity messenger = spawnMessenger(level, v, s);
        if (messenger != null) {
            v.raid.messengerId = messenger.getUUID();
        }
        long day = SettlementService.day(level);
        int span = Math.max(1, Balance.VILLAGE_RAID_MAX_DAYS - Balance.VILLAGE_RAID_MIN_DAYS + 1);
        v.raid.nextRaidDay = day + Balance.VILLAGE_RAID_MIN_DAYS + level.getRandom().nextInt(span);
        state.setDirty();
        return messenger;
    }

    private static @Nullable SettlerEntity spawnMessenger(ServerLevel level, VillageData v, Settlement s) {
        level.getChunk(s.center.getX() >> 4, s.center.getZ() >> 4);
        SettlerEntity m = ModEntities.SETTLER.create(level, EntitySpawnReason.EVENT);
        if (m == null) return null;

        RandomSource rnd = level.getRandom();
        BlockPos start = SettlementService.arrivalSpot(level, s);
        m.setup(SettlerProfile.random(rnd, false), null);
        m.setCosmeticProfession(VillageResidents.MESSENGER_PROF);
        m.markArrived();
        m.setPersistenceRequired();
        m.addTag(VillageResidents.TAG_MESSENGER_PREFIX + v.id + ":" + s.id);
        m.snapTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
        level.addFreshEntity(m);
        return m;
    }

    public static void announceCall(ServerLevel level, VillageData v, Settlement s, @Nullable SettlerEntity messenger) {
        int dist = NeighbourState.horizDist(s.center, v.center);
        Component dir = Threats.direction(Threats.dirOf(s.center, v.center));
        Component msg = Component.translatable("message.hearthholm.village_help_call", v.displayName(), dist, dir)
                .withStyle(ChatFormatting.GOLD);
        SettlementService.notify(level, s, msg);

        Component title = Component.translatable("title.hearthholm.village_help").withStyle(ChatFormatting.GOLD);
        Component sub = Component.translatable("subtitle.hearthholm.village_help", v.displayName()).withStyle(ChatFormatting.RED);
        Payloads.QuestWaypointSync wp = new Payloads.QuestWaypointSync(WAYPOINT_PREFIX + v.id, v.center.above(5), v.displayName());
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level() == level && SettlementService.canManage(sp, s)) {
                sp.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 15));
                sp.connection.send(new ClientboundSetTitleTextPacket(title));
                sp.connection.send(new ClientboundSetSubtitleTextPacket(sub));
                io.github.operagtx.hearthholm.network.Net.send(sp, wp);
                level.playSound(null, sp.blockPosition(), ModSounds.RAID_HORN, SoundSource.NEUTRAL, 0.9f, 1.15f);
            }
        }
        if (messenger != null) {
            messenger.setRequestBadge(1);
            int idx = BubbleLines.pickIndex("village_messenger_plea", messenger.getRandom(), -1);
            if (idx >= 0) {
                Component line = BubbleLines.line("village_messenger_plea", idx, v.displayName().getString(), "");
                if (line != null) messenger.showBubble(line, 120);
            }
        }
    }

    public static boolean tickMessenger(ServerLevel level, SettlerEntity s, ForeignVillageActivity act) {
        UUID vid = VillageResidents.villageIdOf(s);
        UUID sid = VillageResidents.targetSettlementOf(s);
        NeighbourState state = NeighbourState.get(level.getServer());
        VillageData v = state.byId(vid);
        Settlement town = sid == null ? null : SettlementManager.get(level.getServer()).byId(sid);

        if (v == null || v.isRuins() || !v.isRaidActive() || town == null) {
            s.setRequestBadge(0);
            s.discard();
            return false;
        }
        s.setStatus("village_messenger");

        if (!s.entityTags().contains(TAG_MSG_ANNOUNCED)) {
            double dSq = s.blockPosition().distSqr(town.center);
            if (dSq <= 10.0 * 10.0 || s.tickCount >= 160) {
                s.addTag(TAG_MSG_ANNOUNCED);
                announceCall(level, v, town, s);
                act.setWalk(null);
            } else if (act.currentWalk() == null) {
                act.setWalk(new MoveTo(Vec3.atBottomCenterOf(town.center), 3.0, 0.58));
            } else {
                act.currentWalk().tick(s);
            }
            return true;
        }

        if (act.isDeparted()) {
            if (act.currentWalk() != null && act.currentWalk().tick(s) == Task.Status.RUNNING && act.waitTicks() > 0) {
                act.setWaitTicks(act.waitTicks() - 1);
                return true;
            }
            s.discard();
            return false;
        }

        if (s.blockPosition().distSqr(town.center) > 49) {
            if (act.currentWalk() == null) {
                act.setWalk(new MoveTo(Vec3.atBottomCenterOf(town.center), 3.0, 0.55));
            } else {
                act.currentWalk().tick(s);
            }
        } else {
            s.getNavigation().stop();
        }
        if (s.tickCount % 160 == 40 && !s.hasBubble()) {
            int idx = BubbleLines.pickIndex("village_messenger_plea", s.getRandom(), -1);
            if (idx >= 0) {
                Component line = BubbleLines.line("village_messenger_plea", idx, v.displayName().getString(), "");
                if (line != null) s.showBubble(line, 100);
            }
        }
        return true;
    }

    public static void openMessengerDialog(ServerPlayer player, SettlerEntity messenger) {
        ServerLevel level = player.level();
        UUID vid = VillageResidents.villageIdOf(messenger);
        UUID sid = VillageResidents.targetSettlementOf(messenger);
        VillageData v = NeighbourState.get(level.getServer()).byId(vid);
        if (v == null || v.isRuins() || !v.isRaidActive()) return;

        Settlement s = sid != null ? SettlementManager.get(level.getServer()).byId(sid) : VillageManager.managedSettlementNear(level, player, v.center);
        int dist = s != null ? NeighbourState.horizDist(s.center, v.center) : NeighbourState.horizDist(player.blockPosition(), v.center);
        long ticksLeft = Math.max(0L, v.raid.raidEndTick - level.getGameTime());
        int hoursLeft = (int) Math.max(1L, (ticksLeft + 999L) / 1000L);

        Views.VillageMessenger view = new Views.VillageMessenger(
                messenger.getId(), messenger.getName(), messenger.lookBits(), v.displayName(), v.kind.label(),
                dist, hoursLeft, v.isRaidAccepted());
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenVillageMessenger(view));
    }

    public static void handleMessengerAction(ServerPlayer player, int entityId, int action) {
        ServerLevel level = player.level();
        if (!(level.getEntity(entityId) instanceof SettlerEntity m) || !m.isAlive() || !VillageResidents.isMessenger(m)) return;
        if (player.distanceToSqr(m) > 16.0 * 16.0) return;
        UUID vid = VillageResidents.villageIdOf(m);
        UUID sid = VillageResidents.targetSettlementOf(m);
        NeighbourState state = NeighbourState.get(level.getServer());
        VillageData v = state.byId(vid);
        if (v == null || !v.isRaidActive() || v.isRuins()) return;
        Settlement s = sid != null ? SettlementManager.get(level.getServer()).byId(sid) : VillageManager.managedSettlementNear(level, player, v.center);
        if (s != null && !SettlementService.canManage(player, s)) return;

        if (action == Payloads.VillageMessengerAction.ACCEPT) {
            v.setRaidAccepted(true);
            state.setDirty();
            Payloads.QuestWaypointSync wp = new Payloads.QuestWaypointSync(WAYPOINT_PREFIX + v.id, v.center.above(5), v.displayName());
            io.github.operagtx.hearthholm.network.Net.send(player, wp);
            player.sendSystemMessage(Component.translatable("message.hearthholm.village_help_accepted", v.displayName()).withStyle(ChatFormatting.GREEN));
            sayMessengerBubble(m, "village_messenger_thanks", v.displayName().getString());
            m.setRequestBadge(0);
            m.discard();
        } else if (action == Payloads.VillageMessengerAction.REFUSE) {
            sayMessengerBubble(m, "village_messenger_refused", v.displayName().getString());
            m.setRequestBadge(0);
            player.sendSystemMessage(Component.translatable("message.hearthholm.village_help_refused",
                    v.displayName(), Balance.VILLAGE_RAID_REFUSE_RELATION).withStyle(ChatFormatting.RED));
            resolveRaidLost(level, v, state);
            m.discard();
        }
    }

    public static void tickVillageRaid(ServerLevel level, VillageData v, NeighbourState state) {
        if (!v.isRaidActive() || v.isRuins()) return;
        long now = level.getGameTime();

        if (!v.isRaidSpawned() && isAnyPlayerNear(level, v.center, 80)) {
            spawnRaidWaveNow(level, v, state);
        }

        if (v.isRaidSpawned() && VillageResidents.chunksEntitiesLoaded(level, v)) {
            v.raid.raiderIds.removeIf(id -> !(level.getEntity(id) instanceof AshbornEntity a) || !a.isAlive());
            if (v.raid.raiderIds.isEmpty()) {
                resolveRaidWon(level, v, state);
                return;
            }
        }

        if (now >= v.raid.raidEndTick) {
            if (level.isLoaded(v.center)) {
                for (UUID id : List.copyOf(v.raid.raiderIds)) {
                    if (level.getEntity(id) instanceof AshbornEntity a) a.discard();
                }
            }
            resolveRaidLost(level, v, state);
        }
    }

    /** Spawns 4-6 Ashborn raiders at the village's {@code raid_spawns} markers. */
    public static int spawnRaidWaveNow(ServerLevel level, VillageData v, NeighbourState state) {
        if (v.isRaidSpawned() || v.isRuins()) return 0;
        Blueprint bp = BlueprintLibrary.village(v.kind.id());
        JsonObject meta = BlueprintLibrary.villageMeta(v.kind.id());
        if (bp == null || meta == null) return 0;

        JsonArray spawns = meta.getAsJsonArray("raid_spawns");
        RandomSource rnd = level.getRandom();
        int count = 4 + rnd.nextInt(3);
        String tag = VillageResidents.TAG_RAID_PREFIX + v.id;
        int spawned = 0;

        for (int i = 0; i < count; i++) {
            BlockPos raw = spawns != null && !spawns.isEmpty()
                    ? VillageResidents.worldPos(bp, v, spawns.get(i % spawns.size()).getAsJsonArray())
                    : v.center.offset(i % 2 == 0 ? 18 : -18, 0, 0);
            BlockPos at = Threats.ground(level, raw.getX() + rnd.nextInt(5) - 2, raw.getZ() + rnd.nextInt(5) - 2);
            if (at == null) at = new BlockPos(raw.getX(), Math.max(level.getMinY() + 1, v.stake.getY() + 1), raw.getZ());

            EntityType<? extends AshbornEntity> type = i % 3 == 1 ? ModEntities.ASH_ARCHER
                    : (i == count - 1 ? ModEntities.ASH_ARSONIST : ModEntities.ASH_RAIDER);
            AshbornEntity e = type.spawn(level, at, EntitySpawnReason.EVENT);
            if (e != null) {
                e.joinRaid(null, v.center);
                e.addTag(tag);
                e.setHomeTo(v.center, 28);
                v.raid.raiderIds.add(e.getUUID());
                level.sendParticles(ParticleTypes.LARGE_SMOKE, e.getX(), e.getY() + 1, e.getZ(), 6, 0.3, 0.4, 0.3, 0.02);
                spawned++;
            }
        }
        v.setRaidSpawned(true);
        state.setDirty();
        return spawned;
    }

    /** G3 review: raiders left in unloaded chunks when a raid ended there vanish on load instead of haunting the village. */
    public static void onEntityLoad(net.minecraft.world.entity.Entity entity, ServerLevel level) {
        VillageFeasts.onEntityLoad(entity, level);
        if (!(entity instanceof AshbornEntity a)) return;
        for (String t : a.entityTags()) {
            if (!t.startsWith(VillageResidents.TAG_RAID_PREFIX)) continue;
            UUID vid;
            try {
                vid = UUID.fromString(t.substring(VillageResidents.TAG_RAID_PREFIX.length()));
            } catch (IllegalArgumentException ex) {
                return;
            }
            VillageData v = NeighbourState.get(level.getServer()).byId(vid);
            if (v == null || !v.isRaidActive() || !v.raid.raiderIds.contains(a.getUUID())) a.discard();
            return;
        }
    }

    public static void onAshbornDied(ServerLevel level, AshbornEntity dead) {
        for (String t : dead.entityTags()) {
            if (!t.startsWith(VillageResidents.TAG_RAID_PREFIX)) continue;
            try {
                UUID vid = UUID.fromString(t.substring(VillageResidents.TAG_RAID_PREFIX.length()));
                NeighbourState state = NeighbourState.get(level.getServer());
                VillageData v = state.byId(vid);
                if (v == null || !v.isRaidActive() || !v.isRaidSpawned()) return;
                v.raid.raiderIds.remove(dead.getUUID());
                if (!VillageResidents.chunksEntitiesLoaded(level, v)) return;
                v.raid.raiderIds.removeIf(id -> !(level.getEntity(id) instanceof AshbornEntity a) || !a.isAlive());
                if (v.raid.raiderIds.isEmpty()) {
                    resolveRaidWon(level, v, state);
                } else {
                    state.setDirty();
                }
            } catch (IllegalArgumentException ignored) {}
            return;
        }
    }

    public static void resolveRaidWon(ServerLevel level, VillageData v, NeighbourState state) {
        if (!v.isRaidActive()) return;
        UUID targetSid = v.raid.raidTargetSettlement;
        clearRaidState(level, v);

        Settlement s = targetSid != null
                ? SettlementService.manager(level).byId(targetSid)
                : SettlementService.manager(level).near(level.dimension(), v.center, Balance.VILLAGE_NEIGHBOUR_RADIUS);

        if (s != null) {
            v.addRelation(s.id, Balance.VILLAGE_RAID_WIN_RELATION);
            v.extra.helpedSettlements.add(s.id);
            s.addRenown(Balance.VILLAGE_RAID_WIN_RENOWN);
            ItemStack marks = new ItemStack(ModItems.HEARTH_MARK, Balance.VILLAGE_RAID_WIN_MARKS);
            ServerPlayer nearPlayer = findManagedPlayerNear(level, v.center, s, 96);
            if (nearPlayer != null) {
                VillageTrade.giveStack(nearPlayer, level, marks);
            } else {
                List<Container> boxes = Storage.resolve(level, s.storagePositions());
                ItemStack rest = Storage.insert(boxes, marks);
                if (!rest.isEmpty()) {
                    level.addFreshEntity(new ItemEntity(level, s.center.getX() + 0.5, s.center.getY() + 1, s.center.getZ() + 0.5, rest));
                }
            }
            Memorials.recordEvent(level, s, ChronicleEntry.KIND_VILLAGE,
                    Component.translatable("chronicle.hearthholm.village_saved", v.displayName()), null,
                    s.ownerName, "village.hearthholm.name." + Math.floorMod(v.nameIndex, 48));
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.village_help_won",
                    v.displayName(), Balance.VILLAGE_RAID_WIN_RELATION, Balance.VILLAGE_RAID_WIN_RENOWN,
                    Balance.VILLAGE_RAID_WIN_MARKS).withStyle(ChatFormatting.GOLD));
            SettlementService.manager(level).setDirty();
        }

        if (v.elderId != null && level.getEntity(v.elderId) instanceof SettlerEntity elder) {
            sayMessengerBubble(elder, "village_elder_thanks", v.displayName().getString());
        }
        Fx.levelUp(level, v.center, false);
        level.playSound(null, v.center, SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1.2f, 1.1f);
        state.setDirty();
    }

    public static void resolveRaidLost(ServerLevel level, VillageData v, NeighbourState state) {
        if (!v.isRaidActive()) return;
        UUID targetSid = v.raid.raidTargetSettlement;
        clearRaidState(level, v);

        Settlement s = targetSid != null
                ? SettlementService.manager(level).byId(targetSid)
                : SettlementService.manager(level).near(level.dimension(), v.center, Balance.VILLAGE_NEIGHBOUR_RADIUS);
        if (s != null) {
            v.addRelation(s.id, Balance.VILLAGE_RAID_REFUSE_RELATION);
            VillageAlliance.checkAllianceBreak(level, v, s, state);
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.village_help_lost",
                    v.displayName(), Balance.VILLAGE_RAID_REFUSE_RELATION).withStyle(ChatFormatting.RED));
        }

        placeTempFireDecor(level, v);
        int losses = 1 + level.getRandom().nextInt(2);
        VillageResidents.loseResidents(level, v, losses, state);
        state.setDirty();
    }

    /** Places temporary fire/ash decor strictly on empty air cells at/adjacent to {@code meta.fire_spots} inside the village box. */
    private static void placeTempFireDecor(ServerLevel level, VillageData v) {
        Blueprint bp = BlueprintLibrary.village(v.kind.id());
        JsonObject meta = BlueprintLibrary.villageMeta(v.kind.id());
        if (bp == null || meta == null) return;
        JsonArray spots = meta.getAsJsonArray("fire_spots");
        if (spots == null || spots.isEmpty()) return;

        // G3 review: never force-load a far village just for decor; unloaded spots are skipped
        if (!level.isLoaded(v.center)) return;
        AABB box = v.worldBox();
        long day = SettlementService.day(level);
        v.extra.fireDecorUntilDay = day + 2;

        int placed = 0;
        for (JsonElement el : spots) {
            if (placed >= 4) break;
            BlockPos p = VillageResidents.worldPos(bp, v, el.getAsJsonArray());
            BlockPos target = findSafeAirInBox(level, p, box);
            if (target == null) continue;
            // G3 review: real fire spread through the wooden houses and the forest around; a lit campfire smokes and burns
            // nothing (and is removed again by tickFireDecorCleanup)
            BlockState decor = Blocks.CAMPFIRE.defaultBlockState();
            level.setBlock(target, decor, 3);
            v.extra.fireDecor.add(target.immutable());
            placed++;
        }
    }

    private static @Nullable BlockPos findSafeAirInBox(ServerLevel level, BlockPos base, AABB box) {
        BlockPos[] candidates = {base, base.north(), base.south(), base.east(), base.west()};
        for (BlockPos c : candidates) {
            if (!box.contains(c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5)) continue;
            if (!level.isLoaded(c) || !level.getBlockState(c).isAir()) continue;
            if (level.getBlockState(c.below()).isAir()) continue;
            return c;
        }
        return null;
    }

    public static void tickFireDecorCleanup(ServerLevel level, VillageData v, NeighbourState state) {
        if (v.extra.fireDecor.isEmpty()) return;
        if (SettlementService.day(level) < v.extra.fireDecorUntilDay) return;
        List<BlockPos> remaining = new ArrayList<>();
        for (BlockPos p : v.extra.fireDecor) {
            if (!level.isLoaded(p)) {
                remaining.add(p);
                continue;
            }
            BlockState st = level.getBlockState(p);
            if (st.is(Blocks.FIRE) || st.is(Blocks.CAMPFIRE)) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        v.extra.fireDecor.clear();
        v.extra.fireDecor.addAll(remaining);
        state.setDirty();
    }

    private static void clearRaidState(ServerLevel level, VillageData v) {
        if (v.raid.messengerId != null && level.getEntity(v.raid.messengerId) instanceof SettlerEntity m) {
            m.setRequestBadge(0);
            m.discard();
        }
        v.setRaidActive(false);
        v.setRaidSpawned(false);
        v.setRaidAccepted(false);
        v.raid.messengerId = null;
        v.raid.raidTargetSettlement = null;
        v.raid.raiderIds.clear();
        v.raid.raidStartTick = -1;
        v.raid.raidEndTick = -1;
        clearWaypoints(level, v);
    }

    public static void clearWaypoints(ServerLevel level, VillageData v) {
        Payloads.QuestWaypointSync clear = new Payloads.QuestWaypointSync(WAYPOINT_PREFIX + v.id, null, Component.empty());
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            io.github.operagtx.hearthholm.network.Net.send(sp, clear);
        }
    }

    public static void syncJoinWaypoint(ServerPlayer sp, NeighbourState state) {
        ServerLevel sl = sp.level();
        if (!sl.dimension().equals(Level.OVERWORLD)) return;
        for (VillageData v : state.all()) {
            if (!v.isBuilt() || v.isRuins() || !v.isRaidActive()) continue;
            Settlement s = v.raid.raidTargetSettlement != null
                    ? SettlementService.manager(sl).byId(v.raid.raidTargetSettlement)
                    : null;
            if (s == null || SettlementService.canManage(sp, s)) {
                io.github.operagtx.hearthholm.network.Net.send(sp, new Payloads.QuestWaypointSync(WAYPOINT_PREFIX + v.id, v.center.above(5), v.displayName()));
                return;
            }
        }
    }

    private static boolean isAnyPlayerNear(ServerLevel level, BlockPos pos, int radius) {
        double rSq = (double) radius * radius;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level() == level && sp.blockPosition().distSqr(pos) <= rSq) return true;
        }
        return false;
    }

    private static @Nullable ServerPlayer findManagedPlayerNear(ServerLevel level, BlockPos pos, Settlement s, int radius) {
        double rSq = (double) radius * radius;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level() == level && SettlementService.canManage(sp, s) && sp.blockPosition().distSqr(pos) <= rSq) {
                return sp;
            }
        }
        return null;
    }

    private static void sayMessengerBubble(SettlerEntity s, String pool, String villageName) {
        int idx = BubbleLines.pickIndex(pool, s.getRandom(), -1);
        if (idx >= 0) {
            Component line = BubbleLines.line(pool, idx, villageName, "");
            if (line != null) s.showBubble(line, 100);
        }
    }
}
