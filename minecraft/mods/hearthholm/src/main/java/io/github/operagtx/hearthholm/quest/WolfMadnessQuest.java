package io.github.operagtx.hearthholm.quest;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Traits;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.town.Fx;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Story Quest: "Волчье безумие" (Wolf Madness).
 * A wanderer is stranded high in an oak tree ~100 blocks from town, surrounded by 6-8 aggressive wolves.
 * Player rallies troops via War Horn, cleans out the wolves, speaks to the grateful wanderer,
 * and escorts them back into settlement borders where they join with 4x 5-star professions & lifelong gratitude.
 */
public final class WolfMadnessQuest {
    private WolfMadnessQuest() {}

    public static void start(ServerLevel level, Settlement s, ServerPlayer player) {
        RandomSource rnd = level.getRandom();
        double angle = rnd.nextDouble() * Math.PI * 2;
        int dist = 95 + rnd.nextInt(15); // ~100 blocks away
        int ax = s.center.getX() + (int) (Math.cos(angle) * dist);
        int az = s.center.getZ() + (int) (Math.sin(angle) * dist);

        level.getChunk(ax >> 4, az >> 4);
        int ay = level.getHeight(Heightmap.Types.MOTION_BLOCKING, ax, az);
        BlockPos trunkBase = new BlockPos(ax, ay, az);

        // Ensure tree exists
        buildOakTree(level, trunkBase);

        // Spawn independent crouched wanderer on tree foliage
        SettlerProfile baseProfile = SettlerProfile.random(rnd, false);
        SettlerEntity wanderer = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (wanderer == null) return;
        wanderer.setup(baseProfile, null); // Independent neutral NPC
        BlockPos perchPos = trunkBase.above(5);
        wanderer.snapTo(perchPos.getX() + 0.5, perchPos.getY(), perchPos.getZ() + 0.5, rnd.nextFloat() * 360f, 0f);
        wanderer.setShiftKeyDown(true);
        wanderer.setPose(net.minecraft.world.entity.Pose.CROUCHING);
        wanderer.getNavigation().stop();
        level.addFreshEntity(wanderer);

        // Spawn pack of 6-8 wolves
        int wolfCount = 6 + rnd.nextInt(3);
        List<UUID> wolves = new ArrayList<>();
        for (int i = 0; i < wolfCount; i++) {
            double wa = (i * Math.PI * 2) / wolfCount;
            int wx = trunkBase.getX() + (int) (Math.cos(wa) * (3.5 + rnd.nextDouble() * 2));
            int wz = trunkBase.getZ() + (int) (Math.sin(wa) * (3.5 + rnd.nextDouble() * 2));
            int wy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx, wz);
            Wolf wolf = net.minecraft.world.entity.EntityTypes.WOLF.create(level, EntitySpawnReason.MOB_SUMMONED);
            if (wolf != null) {
                wolf.snapTo(wx + 0.5, wy, wz + 0.5, rnd.nextFloat() * 360f, 0f);
                level.addFreshEntity(wolf);
                wolves.add(wolf.getUUID());
            }
        }

        // Persist quest data in settlement
        s.setQuestState(StoryQuests.WOLF_MADNESS_ID, "active");
        s.quests.put("wolf_madness:phase", "ambush");
        s.quests.put("wolf_madness:pos", trunkBase.getX() + "," + trunkBase.getY() + "," + trunkBase.getZ());
        s.quests.put("wolf_madness:wanderer", wanderer.getUUID().toString());
        s.quests.put("wolf_madness:wolves", wolves.stream().map(UUID::toString).collect(Collectors.joining(",")));
        SettlementService.manager(level).setDirty();

        // Sync waypoint to player
        ServerPlayNetworking.send(player, new Payloads.QuestWaypointSync(
                StoryQuests.WOLF_MADNESS_ID,
                perchPos,
                Component.translatable("quest.hearthholm.wolf_madness.title")
        ));

        // Feedback
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.wolf_quest_start").withStyle(ChatFormatting.GOLD));
        level.playSound(null, player.blockPosition(), ModSounds.WAR_HORN, SoundSource.PLAYERS, 2f, 1f);
    }

    public static void buildOakTree(ServerLevel level, BlockPos base) {
        for (int dy = 0; dy < 5; dy++) {
            level.setBlockAndUpdate(base.above(dy), Blocks.OAK_LOG.defaultBlockState());
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
                for (int dy = 3; dy <= 4; dy++) {
                    BlockPos lp = base.offset(dx, dy, dz);
                    if (level.getBlockState(lp).isAir()) {
                        level.setBlockAndUpdate(lp, Blocks.OAK_LEAVES.defaultBlockState());
                    }
                }
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos lp = base.offset(dx, 5, dz);
                if (level.getBlockState(lp).isAir()) {
                    level.setBlockAndUpdate(lp, Blocks.OAK_LEAVES.defaultBlockState());
                }
            }
        }
    }

    public static void tick(MinecraftServer server) {
        SettlementManager m = SettlementManager.get(server);
        for (Settlement s : m.all()) {
            if (!s.isQuestActive(StoryQuests.WOLF_MADNESS_ID) || io.github.operagtx.hearthholm.settlement.Dormancy.asleep(s)) continue;
            ServerLevel level = server.getLevel(s.dimension);
            if (level == null) continue;

            String phase = s.quests.getOrDefault("wolf_madness:phase", "ambush");
            String wandererStr = s.quests.get("wolf_madness:wanderer");
            if (wandererStr == null) continue;
            UUID wandererUuid;
            try {
                wandererUuid = UUID.fromString(wandererStr);
            } catch (Exception e) {
                continue;
            }
            if (!(level.getEntity(wandererUuid) instanceof SettlerEntity wanderer) || !wanderer.isAlive()) {
                continue;
            }

            BlockPos ambushPos = getAmbushPos(s);

            if ("ambush".equals(phase)) {
                wanderer.setShiftKeyDown(true);
                wanderer.setPose(net.minecraft.world.entity.Pose.CROUCHING);
                wanderer.getNavigation().stop();

                if (ambushPos != null && level.getGameTime() % 10 == 0) {
                    for (int dy = 6; dy <= 22; dy += 2) {
                        level.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME,
                                ambushPos.getX() + 0.5, ambushPos.getY() + dy, ambushPos.getZ() + 0.5, 1, 0.05, 0.05, 0.05, 0.01);
                    }
                }

                List<UUID> wolfUuids = getWolfUuids(s);
                List<Wolf> activeWolves = new ArrayList<>();
                for (UUID wUuid : wolfUuids) {
                    if (level.getEntity(wUuid) instanceof Wolf w && w.isAlive()) {
                        activeWolves.add(w);
                    }
                }

                if (!activeWolves.isEmpty()) {
                    s.quests.put("wolf_madness:wolves", activeWolves.stream().map(w -> w.getUUID().toString()).collect(Collectors.joining(",")));

                    for (Wolf w : activeWolves) {
                        if (w.getTarget() == null || !w.getTarget().isAlive()) {
                            if (level.getNearestPlayer(w, 24) instanceof ServerPlayer nearPlayer) {
                                w.setTarget(nearPlayer);
                            } else {
                                List<SettlerEntity> nearSettlers = level.getEntitiesOfClass(SettlerEntity.class, w.getBoundingBox().inflate(16),
                                        se -> se.isAlive() && se != wanderer && se.profession().isCombat());
                                if (!nearSettlers.isEmpty()) {
                                    w.setTarget(nearSettlers.getFirst());
                                }
                            }
                        }
                    }
                } else {
                    // All wolves slain!
                    s.quests.put("wolf_madness:phase", "rescued");
                    wanderer.setShiftKeyDown(false);
                    wanderer.setPose(net.minecraft.world.entity.Pose.STANDING);

                    // Clear waypoint beacon immediately as ambush is defeated
                    clearWaypoint(level);

                    if (ambushPos != null) {
                        BlockPos landing = findSafeGroundBeside(level, ambushPos);
                        wanderer.teleportTo(landing.getX() + 0.5, landing.getY(), landing.getZ() + 0.5);
                    }

                    if (level.getNearestPlayer(wanderer, 64) instanceof ServerPlayer targetPlayer) {
                        wanderer.approachPlayerForQuest(targetPlayer, StoryQuests.WOLF_MADNESS_ID);
                    }

                    SettlementService.notify(level, s, Component.translatable("message.hearthholm.wolf_quest_all_slain").withStyle(ChatFormatting.GREEN));
                    level.playSound(null, wanderer.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 1.0f, 1.2f);
                    m.setDirty();
                }
            } else if ("following".equals(phase)) {
                ServerPlayer followTarget = wanderer.questPlayerTarget();
                if ((followTarget == null || !followTarget.isAlive()) && level.getNearestPlayer(wanderer, 64) instanceof ServerPlayer near) {
                    followTarget = near;
                }
                if (followTarget != null) {
                    if (wanderer.distanceToSqr(followTarget) > 12.0) {
                        wanderer.getNavigation().moveTo(followTarget, 1.25);
                    }
                }

                if (s.contains(level.dimension(), wanderer.blockPosition())) {
                    complete(level, s, wanderer, followTarget);
                }
            }
        }
    }

    public static void clearWaypoint(ServerLevel level) {
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(p, new Payloads.QuestWaypointSync(
                    StoryQuests.WOLF_MADNESS_ID, null, Component.empty()
            ));
        }
    }

    /** Finds a clear ground spot 2 blocks beside the ambush oak trunk so the wanderer never lands inside tree leaves. */
    private static BlockPos findSafeGroundBeside(ServerLevel level, BlockPos trunk) {
        int[][] offsets = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {2, 2}, {-2, 2}, {2, -2}, {-2, -2}};
        for (int[] o : offsets) {
            int x = trunk.getX() + o[0];
            int z = trunk.getZ() + o[1];
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos cand = new BlockPos(x, y, z);
            if (level.getBlockState(cand).getCollisionShape(level, cand).isEmpty()
                    && level.getBlockState(cand.above()).getCollisionShape(level, cand.above()).isEmpty()
                    && level.getFluidState(cand).isEmpty()) {
                return cand;
            }
        }
        int gy = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, trunk.getX() + 2, trunk.getZ());
        return new BlockPos(trunk.getX() + 2, gy, trunk.getZ());
    }

    public static void onDialogAccept(ServerPlayer player, Settlement s, SettlerEntity wanderer) {
        s.quests.put("wolf_madness:phase", "following");
        if (wanderer != null) {
            wanderer.clearQuestApproach();
            wanderer.showBubble(Component.translatable("quest.hearthholm.wolf_madness.dialog.thank_you"), 180);
        }
        if (player.level() instanceof ServerLevel sl) {
            clearWaypoint(sl);
        }
        player.sendSystemMessage(Component.translatable("message.hearthholm.wolf_quest_following").withStyle(ChatFormatting.GOLD));
        SettlementService.manager(player.level()).setDirty();
    }

    public static void complete(ServerLevel level, Settlement s, SettlerEntity wanderer, @Nullable ServerPlayer player) {
        s.setQuestState(StoryQuests.WOLF_MADNESS_ID, "completed");
        s.quests.remove("wolf_madness:phase");
        s.quests.remove("wolf_madness:pos");
        s.quests.remove("wolf_madness:wolves");
        s.quests.remove("wolf_madness:wanderer");

        // Broadcast removal of waypoint to all players
        clearWaypoint(level);

        // Bless wanderer with 4x 5-star professions and lifelong gratitude
        blessWanderer(wanderer, level.getRandom());

        wanderer.setup(wanderer.profile(), s.id);
        s.residents.add(new ResidentRecord(wanderer.getUUID(), wanderer.profile()));
        s.assignBeds();
        s.addRenown(50);

        Fx.levelUp(level, wanderer.blockPosition(), true);
        level.playSound(null, wanderer.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0f, 1.0f);
        level.playSound(null, wanderer.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1.0f, 1.0f);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.wolf_quest_complete", wanderer.getName()).withStyle(ChatFormatting.GOLD));

        SettlementService.manager(level).setDirty();
    }

    public static void blessWanderer(SettlerEntity wanderer, RandomSource random) {
        SettlerProfile old = wanderer.profile();
        List<Identifier> traits = new ArrayList<>(old.traits());
        Identifier gratitudeId = Traits.LIFELONG_GRATITUDE_ID;
        if (!traits.contains(gratitudeId)) {
            traits.add(gratitudeId);
        }

        // Set all stats to 10 so aptitude is 10/10 -> 5 stars (★★★★★)
        List<Integer> maxStats = List.of(10, 10, 10, 10, 10);

        // Make legendary with title
        SettlerProfile blessed = new SettlerProfile(
                old.nameIndex(),
                old.female(),
                old.appearance(),
                maxStats,
                traits,
                true,
                random.nextInt(SettlerProfile.TITLES)
        );
        wanderer.setup(blessed, wanderer.settlementId());

        // Boost 4 random professions to max level (level 5)
        List<Profession> pool = new ArrayList<>();
        for (Profession p : Professions.REGISTRY.values()) {
            if (p != Professions.UNEMPLOYED && !p.promotionOnly()) {
                pool.add(p);
            }
        }
        java.util.Collections.shuffle(pool, new java.util.Random(random.nextLong()));
        int maxLvlXp = Balance.LEVEL_XP[Balance.LEVEL_XP.length - 1];
        for (int i = 0; i < Math.min(4, pool.size()); i++) {
            Profession p = pool.get(i);
            wanderer.setXp(p.id(), maxLvlXp);
        }

        wanderer.addThought("lifelong_gratitude", 20, 2400000L);
    }

    public static BlockPos getAmbushPos(Settlement s) {
        String str = s.quests.get("wolf_madness:pos");
        if (str == null) return null;
        String[] parts = str.split(",");
        if (parts.length != 3) return null;
        try {
            return new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        } catch (Exception e) {
            return null;
        }
    }

    public static List<UUID> getWolfUuids(Settlement s) {
        String str = s.quests.get("wolf_madness:wolves");
        if (str == null || str.isBlank()) return new ArrayList<>();
        List<UUID> list = new ArrayList<>();
        for (String part : str.split(",")) {
            if (!part.isBlank()) {
                try {
                    list.add(UUID.fromString(part.trim()));
                } catch (Exception ignored) {}
            }
        }
        return list;
    }
}
