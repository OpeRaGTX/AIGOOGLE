package io.github.operagtx.hearthholm.quest;

import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.party.Party;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.loot.LootTable;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave N6: the Ash Chieftain's lair of chapter IV. {@link #choose} picks the spot once (chapter III), {@link #build} raises a ruined
 * 17x17 fortress there - only when its chunks are loaded (a pending flag in {@link StoryState#lairBuilt} is checked once per second) -
 * and the rest of this class is the encounter: a war-horn party of {@link Balance#STORY_PARTY_MIN}+ leaders wakes the chieftain, losing
 * or leaving makes the leftovers vanish and arms a retry delay, the chieftain's death ends the story. All spawned entity UUIDs are saved.
 */
public final class AshLair {
    /** Entity tag of everything the encounter spawned (leftovers found after a restart are removed by it). */
    public static final String TAG = "hh_lair";
    public static final int HALF = 8;
    public static final ResourceKey<LootTable> LOOT = ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE, io.github.operagtx.hearthholm.Hearthholm.id("story/ash_lair"));
    private static final Map<UUID, Long> HINTS = new HashMap<>();
    /** Test statistics: "you need a party" hints sent. */
    public static int hints;

    private AshLair() {}

    public static void reset() {
        HINTS.clear();
    }

    // ---- choosing the spot (chapter III, once) ---------------------------------------------------------------------

    /** Standing height (first free block above the ground, trees and water not counted as ground) of the column; the chunk must be loaded. */
    public static int groundY(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        for (int i = 0; i < 24 && y > level.getMinY() + 2; i++) {
            BlockState below = level.getBlockState(new BlockPos(x, y - 1, z));
            if (below.isAir() || below.is(BlockTags.LOGS) || below.is(BlockTags.LEAVES)) y--;
            else break;
        }
        return y;
    }

    /**
     * A dry spot {@link Balance#STORY_LAIR_MIN}..{@link Balance#STORY_LAIR_MAX} blocks from the town hall, outside every settlement's territory.
     * Each tried column generates its chunk once ({@code getChunk}); the first good one wins, after 16 tries the water / biome test is relaxed.
     */
    public static BlockPos choose(ServerLevel level, Settlement s) {
        RandomSource rnd = level.getRandom();
        SettlementManager m = SettlementService.manager(level);
        BlockPos last = s.center;
        for (int attempt = 0; attempt < 24; attempt++) {
            double ang = rnd.nextDouble() * Math.PI * 2;
            int dist = Balance.STORY_LAIR_MIN + rnd.nextInt(Math.max(1, Balance.STORY_LAIR_MAX - Balance.STORY_LAIR_MIN + 1));
            int x = s.center.getX() + (int) Math.round(Math.cos(ang) * dist), z = s.center.getZ() + (int) Math.round(Math.sin(ang) * dist);
            level.getChunk(x >> 4, z >> 4);
            BlockPos p = new BlockPos(x, groundY(level, x, z), z);
            last = p;
            if (m.near(level.dimension(), p, 72) != null) continue;
            if (attempt < 16 && (!level.getFluidState(p.below()).isEmpty() || !level.getFluidState(p).isEmpty()
                    || level.getBiome(p).is(BiomeTags.IS_OCEAN) || level.getBiome(p).is(BiomeTags.IS_RIVER))) continue;
            return p;
        }
        return last;
    }

    // ---- building the ruin ------------------------------------------------------------------------------------------

    /** Builds the lair if every chunk of its footprint is loaded; returns whether it was built. */
    public static boolean buildIfLoaded(ServerLevel level, BlockPos pos) {
        if (!level.hasChunksAt(pos.offset(-HALF - 4, 0, -HALF - 4), pos.offset(HALF + 4, 0, HALF + 4))) return false;
        if (SettlementService.manager(level).near(level.dimension(), pos, HALF + 6) != null) return false;
        build(level, pos);
        return true;
    }

    private static void put(ServerLevel level, BlockPos p, BlockState st) {
        level.setBlock(p, st, 2);
    }

    private static BlockState pick(RandomSource r, Block... blocks) {
        return blocks[r.nextInt(blocks.length)].defaultBlockState();
    }

    /** {@code c} = the standing level of the courtyard (the first free block above the ground at the centre). No Silk-Touch-only blocks. */
    public static void build(ServerLevel level, BlockPos c) {
        RandomSource r = RandomSource.create(c.asLong());
        int base = c.getY();
        BlockPos o = new BlockPos(c.getX(), base, c.getZ());
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int dx = -HALF; dx <= HALF; dx++) {
            for (int dz = -HALF; dz <= HALF; dz++) {
                for (int dy = 0; dy <= 9; dy++) put(level, o.offset(dx, dy, dz), air);
                put(level, o.offset(dx, -1, dz), pick(r, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS,
                        Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, Blocks.BLACKSTONE, Blocks.BLACKSTONE, Blocks.POLISHED_BASALT, Blocks.COBBLED_DEEPSLATE));
                for (int k = 2; k <= 16; k++) {   // a foundation down to the real ground
                    BlockPos q = o.offset(dx, -k, dz);
                    BlockState cur = level.getBlockState(q);
                    if (cur.isAir() || !cur.getFluidState().isEmpty() || cur.canBeReplaced() || cur.is(BlockTags.LEAVES) || cur.is(BlockTags.LOGS))
                        put(level, q, r.nextInt(3) == 0 ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.COBBLED_DEEPSLATE.defaultBlockState());
                    else break;
                }
            }
        }
        // ash-grey ground and rubble around the walls
        for (int dx = -HALF - 3; dx <= HALF + 3; dx++) {
            for (int dz = -HALF - 3; dz <= HALF + 3; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) <= HALF) continue;
                BlockPos g = o.offset(dx, -1, dz);
                if (level.getBlockState(g).isSolid() && r.nextInt(3) != 0) put(level, g, pick(r, Blocks.COARSE_DIRT, Blocks.GRAVEL, Blocks.BASALT, Blocks.BLACKSTONE));
                if (level.getBlockState(g.above()).isAir() && level.getBlockState(g).isSolid() && r.nextInt(14) == 0)
                    put(level, g.above(), pick(r, Blocks.COBBLED_DEEPSLATE_SLAB, Blocks.BLACKSTONE_SLAB, Blocks.COBBLED_DEEPSLATE));
            }
        }
        // broken outer wall (2..4 high with gaps), the gate gap in the south, stub towers in the corners
        for (int dx = -HALF; dx <= HALF; dx++) {
            for (int dz = -HALF; dz <= HALF; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != HALF) continue;
                boolean tower = Math.abs(dx) >= 6 && Math.abs(dz) >= 6;
                int h = tower ? 4 + r.nextInt(3) : (r.nextInt(5) == 0 ? r.nextInt(2) : 2 + r.nextInt(3));
                if (dz == HALF && Math.abs(dx) <= 1) h = 0;
                if (dz == HALF && Math.abs(dx) == 2) h = 5;
                for (int dy = 0; dy < h; dy++) {
                    if (dy >= 2 && !tower && r.nextInt(12) == 0) continue;
                    put(level, o.offset(dx, dy, dz), dz == HALF && Math.abs(dx) == 2 ? Blocks.BASALT.defaultBlockState()
                            : pick(r, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, Blocks.BLACKSTONE, Blocks.COBBLED_DEEPSLATE));
                }
            }
        }
        for (int sx : new int[]{-2, 2}) put(level, o.offset(sx, 5, HALF), ModBlocks.RIFT_LANTERN.defaultBlockState());   // lanterns on the gate posts
        for (int dz = HALF + 1; dz <= HALF + 4; dz++)
            for (int dx = -1; dx <= 1; dx++)
                if (level.getBlockState(o.offset(dx, -1, dz)).isSolid()) put(level, o.offset(dx, -1, dz), r.nextBoolean() ? Blocks.GRAVEL.defaultBlockState() : Blocks.COARSE_DIRT.defaultBlockState());
        // fire pits: a netherrack bed with fire in a ring of stone
        for (int[] pit : new int[][]{{-4, 3}, {4, 3}, {6, -2}}) {
            for (int dx = -1; dx <= 1; dx++)
                for (int dz = -1; dz <= 1; dz++)
                    put(level, o.offset(pit[0] + dx, 0, pit[1] + dz), dx == 0 && dz == 0 ? Blocks.FIRE.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState());
            put(level, o.offset(pit[0], -1, pit[1]), Blocks.NETHERRACK.defaultBlockState());
        }
        // the throne: a dais with steps, a high back, the chieftain's banner and two rift lanterns
        BlockState dais = Blocks.POLISHED_BLACKSTONE.defaultBlockState();
        for (int dx = -2; dx <= 2; dx++)
            for (int dz = -7; dz <= -5; dz++) put(level, o.offset(dx, 0, dz), dais);
        BlockState step = Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH);
        for (int dx = -2; dx <= 2; dx++) put(level, o.offset(dx, 0, -4), step);
        for (int dy = 1; dy <= 3; dy++) put(level, o.offset(0, dy, -7), Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
        put(level, o.offset(0, 1, -6), ModBlocks.CHIEFTAIN_BANNER.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH));
        for (int sx : new int[]{-3, 3}) {
            put(level, o.offset(sx, 0, -6), Blocks.BASALT.defaultBlockState());
            put(level, o.offset(sx, 1, -6), Blocks.BASALT.defaultBlockState());
            put(level, o.offset(sx, 2, -6), ModBlocks.RIFT_LANTERN.defaultBlockState());
        }
        BlockPos chest = o.offset(-5, 0, -7);
        put(level, chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        if (level.getBlockEntity(chest) instanceof RandomizableContainerBlockEntity be) {
            be.setLootTable(LOOT);
            be.setLootTableSeed(r.nextLong());
        }
        level.sendParticles(ParticleTypes.LARGE_SMOKE, c.getX() + 0.5, base + 3, c.getZ() + 0.5, 40, 5, 2, 5, 0.02);
        io.github.operagtx.hearthholm.Hearthholm.LOG.info("Ash lair built at {}", c);
    }

    // ---- chapter IV: the encounter ---------------------------------------------------------------------------------

    /** Per-second tick of chapter IV (stage 1 and up): build when loaded, wake the chieftain, watch the fight. */
    static void tick(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        if (st.lairPos == null || (!st.lairBuilt && SettlementService.manager(level).near(level.dimension(), st.lairPos, HALF + 6) != null)) {
            st.lairPos = choose(level, s);
            StoryChain.dirty(level);
        }
        if (!st.lairBuilt && buildIfLoaded(level, st.lairPos)) {
            st.lairBuilt = true;
            StoryChain.dirty(level);
        }
        switch (st.stage) {
            case StoryChain.S_ACTIVE -> approach(level, s);
            case StoryChain.S_ENCOUNTER -> fight(level, s);
            case StoryChain.S_LOSING -> losing(level, s);
            default -> {}
        }
    }

    private static int partyNear(ServerLevel level, ServerPlayer p, BlockPos lair) {
        int n = 0;
        for (SettlerEntity e : Party.members(level.getServer(), p.getUUID())) {
            if (e.level() == level && e.distanceToSqr(lair.getX() + 0.5, lair.getY(), lair.getZ() + 0.5) < 48 * 48) n++;
        }
        return n;
    }

    private static void approach(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        BlockPos lair = st.lairPos;
        long now = level.getGameTime();
        if (!st.lairBuilt || now < st.retryAfter) return;
        double r2 = (double) Balance.STORY_ENGAGE_RANGE * Balance.STORY_ENGAGE_RANGE;
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator() || !p.isAlive() || p.distanceToSqr(lair.getX() + 0.5, lair.getY(), lair.getZ() + 0.5) > r2 || !SettlementService.canManage(p, s)) continue;
            int party = partyNear(level, p, lair);
            if (party >= Balance.STORY_PARTY_MIN) {
                startEncounter(level, s, p);
                return;
            }
            Long last = HINTS.get(s.id);
            if (last == null || now - last >= Balance.STORY_HINT_TICKS) {
                HINTS.put(s.id, now);
                hints++;
                p.sendOverlayMessage(Component.translatable("story.hearthholm.msg.need_party", Balance.STORY_PARTY_MIN, party).withStyle(ChatFormatting.GOLD));
            }
        }
    }

    private static @Nullable Entity spawnAt(ServerLevel level, EntityType<?> type, BlockPos p) {
        Entity e = type.spawn(level, p, EntitySpawnReason.EVENT);
        if (e == null) return null;
        e.addTag(TAG);
        if (e instanceof AshbornEntity a) a.setPersistenceRequired();
        return e;
    }

    private static void startEncounter(ServerLevel level, Settlement s, ServerPlayer leader) {
        StoryState st = s.story;
        BlockPos o = st.lairPos;
        st.spawned.clear();
        Entity chief = spawnAt(level, ModEntities.ASH_CHIEFTAIN, o.offset(0, 0, -3));
        if (chief == null) return;
        st.spawned.add(chief.getUUID());
        EntityType<?>[] guards = {ModEntities.ASH_RAIDER, ModEntities.ASH_ARCHER, ModEntities.ASH_BRUTE, ModEntities.ASH_RAIDER, ModEntities.ASH_ARCHER, ModEntities.ASH_ARSONIST};
        int[][] at = {{-3, -2}, {3, -2}, {-6, 0}, {6, 1}, {-1, 6}, {1, 6}};
        for (int i = 0; i < Math.min(Balance.STORY_GUARDS, at.length); i++) {
            Entity e = spawnAt(level, guards[i % guards.length], o.offset(at[i][0], 0, at[i][1]));
            if (e != null) st.spawned.add(e.getUUID());
        }
        st.chieftainAlive = true;
        st.leader = leader.getUUID();
        st.stage = StoryChain.S_ENCOUNTER;
        level.playSound(null, o, ModSounds.BOSS_ROAR, SoundSource.HOSTILE, 4f, 0.8f);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, o.getX() + 0.5, o.getY() + 2, o.getZ() + 0.5, 40, 3, 1, 3, 0.05);
        StoryUi.msg(level, s, "story.hearthholm.msg.encounter");
        StoryChain.dirty(level);
    }

    private static void fight(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        BlockPos lair = st.lairPos;
        ServerPlayer leader = st.leader == null ? null : level.getServer().getPlayerList().getPlayer(st.leader);
        Entity chief = st.spawned.isEmpty() ? null : level.getEntity(st.spawned.getFirst());
        boolean lost = chief == null && level.hasChunksAt(lair.offset(-4, 0, -4), lair.offset(4, 0, 4));
        double far = (double) Balance.STORY_LEAVE_RANGE * Balance.STORY_LEAVE_RANGE;
        if (leader == null || !leader.isAlive() || leader.level() != level
                || leader.distanceToSqr(lair.getX() + 0.5, lair.getY(), lair.getZ() + 0.5) > far) lost = true;
        else if (Party.members(level.getServer(), leader.getUUID()).isEmpty()) lost = true;
        if (!lost) return;
        long now = level.getGameTime();
        st.stage = StoryChain.S_LOSING;
        st.timer = now + Balance.STORY_DESPAWN_TICKS;
        st.retryAfter = now + Balance.STORY_RETRY_TICKS;
        StoryUi.msg(level, s, "story.hearthholm.msg.defeat");
        StoryChain.dirty(level);
    }

    private static void losing(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        if (level.getGameTime() < st.timer) return;
        despawn(level, s);
        st.stage = StoryChain.S_ACTIVE;
        st.chieftainAlive = false;
        st.leader = null;
        StoryChain.dirty(level);
    }

    /** Removes what the encounter spawned and is loaded; the list is cleared, leftovers in unloaded chunks vanish when they load (tag). */
    private static void despawn(ServerLevel level, Settlement s) {
        for (UUID id : s.story.spawned) {
            Entity e = level.getEntity(id);
            if (e == null) continue;
            level.sendParticles(ParticleTypes.LARGE_SMOKE, e.getX(), e.getY() + 1, e.getZ(), 10, 0.3, 0.6, 0.3, 0.02);
            e.discard();
        }
        s.story.spawned.clear();
    }

    /** The chieftain is dead: the story is won. */
    static void onChieftainDied(ServerLevel level, Settlement s, @Nullable Entity killer) {
        StoryState st = s.story;
        st.chieftainAlive = false;
        st.leader = null;
        st.timer = level.getGameTime() + Balance.STORY_DESPAWN_TICKS;
        st.pauseUntilDay = SettlementService.day(level) + Balance.STORY_RAID_PAUSE_DAYS;
        ServerPlayer actor = killer instanceof ServerPlayer sp ? sp : StoryChain.firstManager(level, s);
        StoryChain.complete(level, s, actor);
    }

    /** After the finale: the surviving guards vanish a minute later. */
    static void tickCleanup(ServerLevel level, Settlement s) {
        StoryState st = s.story;
        if (st.spawned.isEmpty() || level.getGameTime() < st.timer) return;
        despawn(level, s);
        StoryChain.dirty(level);
    }
}
