package io.github.operagtx.hearthholm.world.capital;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.Land;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.tournament.Tournament;
import io.github.operagtx.hearthholm.world.fort.FortStorage;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.entity.BannerBlockEntity;
import net.minecraft.world.level.block.entity.BannerPatternLayers;
import net.minecraft.world.level.block.entity.BannerPatterns;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.RotationSegment;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * SPN2: builds the royal capital (the server spawn) around an origin, a few milliseconds per tick:
 * loads the chunks, stamps the voxel box column by column (the outer ring is bent onto the old landscape),
 * fixes fence/wall/stair shapes, then sets the world spawn, the tournament arena, banners and animals.
 */
public final class Capital {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;
    // World mutations stay on the server thread. A rolling set of loading-only tickets (no simulation or
    // persistence) replaces forcing every chunk in the capital and accidentally unforcing other owners' chunks.
    private static final TicketType SITE = new TicketType(120L, TicketType.FLAG_LOADING);
    private static final long BUDGET_NS = 4_000_000L;
    private static final int WINDOW = 3, MAX_COLUMNS = 128, MAX_SHAPES = 512, MAX_DETAILS = 4, MAX_PARTS = 4;
    private static @Nullable Job job;

    private Capital() {}

    public static void init() {
        CapitalActors.init();
        CapitalArrival.init();
        HhEvents.SERVER_TICK_END.register(Capital::tick);
        HhEvents.SERVER_STOPPED.register(server -> {
            if (job != null && job.level.getServer() == server) job = null;
        });
        HhEvents.COMMANDS.register((d, ctx, env) -> d.register(Commands.literal("hearthholm")
                .then(Commands.literal("spawn").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("build").executes(c -> build(c.getSource(), false))
                                .then(Commands.literal("force").executes(c -> build(c.getSource(), true))))
                        .then(Commands.literal("info").executes(c -> info(c.getSource())))
                        .then(Commands.literal("cancel").executes(c -> cancel(c.getSource())))
                        .then(Commands.literal("tp").executes(c -> tp(c.getSource())))
                        .then(Commands.literal("protect")
                                .then(Commands.literal("on").executes(c -> protect(c.getSource(), true)))
                                .then(Commands.literal("off").executes(c -> protect(c.getSource(), false)))))));
    }

    static Component text(String key, Object... args) {
        return Component.translatable("gui.hearthholm.spawn." + key, args);
    }

    public static boolean building() { return job != null; }

    /** Progress 0..100 of the running build, -1 when none. */
    public static int progress() { return job == null ? -1 : job.percent(); }

    /** Starts building with {@code origin} = the ground block under the plaza centre. */
    public static @Nullable String start(ServerLevel level, BlockPos origin, @Nullable UUID starter) {
        if (job != null) return "busy";
        if (level.dimension() != Level.OVERWORLD) return "overworld";
        if (Tournament.get(level.getServer()).phase != Tournament.IDLE) return "tournament_busy";
        int half = CapitalData.WIDTH / 2;
        if (!level.getWorldBorder().isWithinBounds(origin.offset(-half, 0, -half))
                || !level.getWorldBorder().isWithinBounds(origin.offset(half - 1, 0, half - 1))) return "bounds";
        CapitalState st = CapitalState.get(level.getServer());
        try {
            CapitalData data = CapitalData.load(BuiltInRegistries.BLOCK);
            // A shallow superflat world is fine: the underground foundation is clipped, never the skyline.
            if (origin.getY() <= level.getMinY() || origin.getY() + data.yBottom + data.h - 1 > level.getMaxY())
                return "bounds";
            job = new Job(level, new CapitalMap(origin, data.marks), data, starter, st.attempt + 1);
        } catch (Exception e) {
            Hearthholm.LOG.error("capital load failed", e);
            return "error";
        }
        st.begin(origin);
        CapitalGames.reset();
        return null;
    }

    // ------------------------------------------------------------------ commands
    private static int build(CommandSourceStack src, boolean force) {
        ServerPlayer p = src.getPlayer();
        if (p == null || p.level().dimension() != Level.OVERWORLD) {
            src.sendFailure(text("overworld"));
            return 0;
        }
        CapitalState st = CapitalState.get(src.getServer());
        if (job != null || st.building) {
            src.sendFailure(text("busy"));
            return 0;
        }
        if (st.legacyInterrupted && !force) {
            src.sendFailure(text("interrupted", st.origin == null ? "?" : st.origin.toShortString()));
            return 0;
        }
        if (st.built && !force && st.origin != null) {
            src.sendFailure(text("exists", st.origin.toShortString()));
            return 0;
        }
        BlockPos at = p.blockPosition().below();
        BlockPos previous = st.origin;
        // Operators often run "tp" to the south gate and immediately rebuild. Reuse the saved
        // plaza centre and Y inside the old site instead of accidentally shifting it by a street.
        boolean relocate = false;
        if (force && previous != null && (st.built || st.legacyInterrupted)) {
            int dx = at.getX() - previous.getX(), dz = at.getZ() - previous.getZ();
            int half = CapitalData.WIDTH / 2;
            if (dx >= -half && dx < half && dz >= -half && dz < half) {
                at = previous;
            } else if (Math.abs(dx) < CapitalData.WIDTH && Math.abs(dz) < CapitalData.WIDTH) {
                src.sendFailure(text("overlap", previous.toShortString()));
                return 0;
            } else {
                relocate = true;
            }
        }
        BlockPos origin = at;
        if (!origin.equals(previous) || !st.built && !st.legacyInterrupted) {
            BlockPos conflict = conflict(src.getServer(), origin);
            if (conflict != null) {
                src.sendFailure(text("occupied", conflict.toShortString()));
                return 0;
            }
        }
        String err = start(src.getServer().overworld(), origin, p.getUUID());
        if (err != null) {
            src.sendFailure(text(err));
            return 0;
        }
        if (relocate) src.sendSuccess(() -> text("moving", previous.toShortString()).copy().withStyle(ChatFormatting.YELLOW), true);
        src.sendSuccess(() -> text("started", origin.toShortString()).copy().withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    /** Refuse a new site on top of registered settlements. No block scans or chunk loads; a legacy
     * in-place replacement remains possible even if an older mod generated something inside its bounds. */
    private static @Nullable BlockPos conflict(MinecraftServer server, BlockPos at) {
        int r = CapitalData.WIDTH / 2;
        int x = at.getX() - r, z = at.getZ() - r, maxX = at.getX() + r, maxZ = at.getZ() + r;
        for (var town : SettlementManager.get(server).all()) {
            if (town.dimension.equals(Level.OVERWORLD) && town.center != null
                    && Land.intersects(town, x, z, maxX - 1, maxZ - 1)) return town.center;
        }
        var footprint = new AABB(x, server.overworld().getMinY(), z, maxX, server.overworld().getMaxY() + 1, maxZ);
        for (var fort : FortStorage.get(server).all()) {
            if (fort.isBuilt() && !fort.isDropped() && (!fort.isCleared() || fort.isCaptured())
                    && footprint.intersects(fort.worldBox())) return fort.center;
        }
        for (var village : NeighbourState.get(server).all()) {
            if (village.isBuilt() && !village.isDropped() && !village.isRuins()
                    && footprint.intersects(village.worldBox())) return village.center;
        }
        return null;
    }

    private static int info(CommandSourceStack src) {
        CapitalState st = CapitalState.get(src.getServer());
        if (job != null) {
            src.sendSuccess(() -> text("progress", job.percent()).copy().withStyle(ChatFormatting.GOLD), false);
        } else if (st.legacyInterrupted) {
            src.sendSuccess(() -> text("interrupted", st.origin == null ? "?" : st.origin.toShortString())
                    .copy().withStyle(ChatFormatting.YELLOW), false);
        } else if (st.origin == null || !st.built) {
            src.sendSuccess(() -> text("none").copy().withStyle(ChatFormatting.GRAY), false);
        } else {
            src.sendSuccess(() -> text("info", st.origin.toShortString(), text(st.protect ? "on" : "off")).copy().withStyle(ChatFormatting.GOLD), false);
        }
        return 1;
    }

    private static int cancel(CommandSourceStack src) {
        if (job == null) {
            src.sendFailure(text("none_running"));
            return 0;
        }
        finish(job, false);
        src.sendSuccess(() -> text("cancelled").copy().withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    private static int tp(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        CapitalState st = CapitalState.get(src.getServer());
        if (st.building) {
            src.sendFailure(text("busy"));
            return 0;
        }
        CapitalMap map = st.map();
        if (p == null || map == null) {
            src.sendFailure(text("none"));
            return 0;
        }
        BlockPos s = map.spawn;
        p.resetFallDistance();
        p.teleportTo(src.getServer().overworld(), s.getX() + 0.5, s.getY(), s.getZ() + 0.5, java.util.Set.of(), map.yaw, 0f, false);
        return 1;
    }

    private static int protect(CommandSourceStack src, boolean on) {
        CapitalState st = CapitalState.get(src.getServer());
        st.protect = on;
        st.changed();
        src.sendSuccess(() -> text(on ? "protect_on" : "protect_off").copy().withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    // ------------------------------------------------------------------ the job
    private static void tick(MinecraftServer server) {
        Job j = job;
        if (j == null) {
            CapitalState st = CapitalState.get(server);
            if (st.building && st.pending != null) {
                Hearthholm.LOG.info("capital: resuming the build at {}", st.pending);
                String error = start(server.overworld(), st.pending, null);
                if (error != null) {
                    Hearthholm.LOG.error("capital: cannot resume at {}: {}", st.pending, error);
                    st.finish(null); // no failed retry loop every tick
                }
            }
            return;
        }
        if (j.level.getServer() != server) { job = null; return; }
        boolean done;
        try {
            done = j.step(System.nanoTime() + BUDGET_NS);
        } catch (RuntimeException e) {
            Hearthholm.LOG.error("capital: stopped at {} ({}%)", j.map.origin, j.percent(), e);
            finish(j, false);
            if (j.starter != null) {
                ServerPlayer p = server.getPlayerList().getPlayer(j.starter);
                if (p != null) p.sendSystemMessage(text("stopped").copy().withStyle(ChatFormatting.RED));
            }
            return;
        }
        if (done) {
            finish(j, true);
            Hearthholm.LOG.info("capital: built at {} ({} blocks changed)", j.map.origin, j.changed);
            CapitalGames.refreshHall(server, true);
            server.getPlayerList().broadcastSystemMessage(text("done").copy().withStyle(ChatFormatting.GOLD), false);
        } else if (j.starter != null && server.getTickCount() % 20 == 0) {
            ServerPlayer p = server.getPlayerList().getPlayer(j.starter);
            if (p != null) p.sendOverlayMessage(text("progress", j.percent()).copy().withStyle(ChatFormatting.GOLD));
        }
    }

    private static void finish(Job j, boolean success) {
        j.release();
        job = null;
        CapitalState st = CapitalState.get(j.level.getServer());
        BlockPos previous = st.origin;
        st.finish(success ? j.map : null);
        CapitalActors.retireLoaded(j.level, j.map.origin, st);
        if (success && !j.map.origin.equals(previous)) CapitalActors.retireLoaded(j.level, previous, st);
    }

    private static final class Part {
        final ChunkPos pos;
        final LongArrayList shapes = new LongArrayList();
        final List<Runnable> details = new ArrayList<>();

        Part(int x, int z) { pos = new ChunkPos(x, z); }
    }

    private static final class Job {
        final ServerLevel level;
        final CapitalMap map;
        final BlockPos treasury;
        final @Nullable GlobalPos previousTreasury;
        final boolean bindTreasury;
        final CapitalData data;
        final @Nullable UUID starter;
        final List<Part> parts = new ArrayList<>();
        final BlockPos.MutableBlockPos point = new BlockPos.MutableBlockPos();
        int cursor, requested, column, shape, detail, waitTicks, ticks;
        boolean detailing;
        long changed;

        Job(ServerLevel level, CapitalMap map, CapitalData data, @Nullable UUID starter, int generation) {
            this.level = level;
            this.map = map;
            this.data = data;
            this.starter = starter;
            BlockPos origin = map.origin;
            int h = data.half();
            int left = (origin.getX() - h) >> 4, right = (origin.getX() + h - 1) >> 4;
            int north = (origin.getZ() - h) >> 4, south = (origin.getZ() + h - 1) >> 4;
            Map<ChunkPos, Part> lookup = new HashMap<>();
            // A snake keeps the next chunk beside this one even when we turn at the end of a row.
            for (int z = north; z <= south; z++) {
                for (int n = 0; n <= right - left; n++) {
                    int x = (z - north) % 2 == 0 ? left + n : right - n;
                    Part part = new Part(x, z);
                    parts.add(part);
                    lookup.put(part.pos, part);
                }
            }
            treasury = origin.offset(data.treasury);
            previousTreasury = StateTreasury.get(level.getServer()).block();
            CapitalState state = CapitalState.get(level.getServer());
            // V1 marks didn't include the treasury; the shipped 0.2.0 palette places it at -21,1,53.
            BlockPos oldBank = state.generation == 0 ? new BlockPos(-21, 1, 53) : data.treasury;
            bindTreasury = previousTreasury == null || previousTreasury.dimension() == level.dimension()
                    && (previousTreasury.pos().equals(treasury) || state.origin != null && (state.built || state.legacyInterrupted)
                    && previousTreasury.pos().equals(state.origin.offset(oldBank)));
            lookup.get(ChunkPos.containing(treasury)).details.add(() -> {
                if (!level.getBlockState(treasury).is(bindTreasury ? ModBlocks.STATE_TREASURY : ModBlocks.COUNTER))
                    throw new IllegalStateException("capital treasury missing at " + treasury);
            });
            BlockPos table = map.table.subtract(origin);
            if (!data.palette[data.at(table.getX(), table.getY(), table.getZ())].is(ModBlocks.TOURNAMENT_TABLE))
                throw new IllegalArgumentException("capital plan is missing its tournament table");
            lookup.get(ChunkPos.containing(map.table)).details.add(() -> {
                if (!level.getBlockState(map.table).is(ModBlocks.TOURNAMENT_TABLE))
                    throw new IllegalStateException("capital tournament table missing at " + map.table);
            });
            for (JsonElement e : data.marks.getAsJsonArray("banners")) {
                JsonObject b = e.getAsJsonObject();
                BlockPos p = map.world(b.get("pos"));
                boolean blue = "blue".equals(b.get("color").getAsString());
                lookup.get(ChunkPos.containing(p)).details.add(() -> banner(p, blue));
            }
            CapitalFolk.plan(level, map, generation, (p, task) -> lookup.get(ChunkPos.containing(p)).details.add(task));
            lookup.get(ChunkPos.containing(map.stable)).details.add(() -> CapitalGames.stableHorses(level, map.stable, generation));
            for (JsonElement e : data.marks.getAsJsonArray("animals")) {
                JsonObject a = e.getAsJsonObject();
                BlockPos p = map.world(a.get("pos"));
                EntityType<? extends Mob> type = switch (a.get("type").getAsString()) {
                    case "sheep" -> EntityTypes.SHEEP;
                    case "pig" -> EntityTypes.PIG;
                    case "horse" -> EntityTypes.HORSE;
                    case "chicken" -> EntityTypes.CHICKEN;
                    default -> EntityTypes.COW;
                };
                lookup.get(ChunkPos.containing(p)).details.add(() -> stock(type, p, generation));
            }
        }

        int percent() {
            return detailing ? Math.min(99, 80 + cursor * 20 / parts.size()) : cursor * 80 / parts.size();
        }

        void release() {
            for (int i = cursor; i < requested; i++)
                level.getChunkSource().removeTicketWithRadius(SITE, parts.get(i).pos, 1);
        }

        /** Never synchronously generate a chunk on the command thread. The one-chunk apron covers both
         * reads of the untouched outer landscape and neighbour-shape calculations across chunk seams. */
        @Nullable LevelChunk ready(ChunkPos cp) {
            var source = level.getChunkSource();
            for (int z = cp.z() - 1; z <= cp.z() + 1; z++)
                for (int x = cp.x() - 1; x <= cp.x() + 1; x++)
                    if (source.getChunkNow(x, z) == null) return null;
            return source.getChunkNow(cp.x(), cp.z());
        }

        boolean step(long until) {
            int columns = 0, shapes = 0, details = 0, processed = 0;
            var source = level.getChunkSource();
            if (++ticks % 20 == 0)
                for (int i = cursor; i < requested; i++) source.addTicketWithRadius(SITE, parts.get(i).pos, 1);
            while (processed < MAX_PARTS && System.nanoTime() < until) {
                if (cursor == parts.size()) {
                    if (detailing) {
                        StateTreasury bank = StateTreasury.get(level.getServer());
                        if (bindTreasury && bank.block() != null && !bank.block().equals(previousTreasury))
                            throw new IllegalStateException("state treasury changed during construction");
                        if (!Tournament.get(level.getServer()).setArena(level.dimension(), map.arenaLo, map.arenaHi,
                                GlobalPos.of(level.dimension(), map.table)))
                            throw new IllegalStateException("cannot move active tournament");
                        // Rebind only the bank's location. Its balance, appointees and records stay in
                        // the same SavedData, even when the old city was in a different region.
                        if (bindTreasury) {
                            if (bank.block() != null) bank.remove(bank.block());
                            bank.place(GlobalPos.of(level.dimension(), treasury));
                        }
                        level.setRespawnData(new LevelData.RespawnData(GlobalPos.of(level.dimension(), map.spawn), map.yaw, 0f));
                        return true;
                    }
                    Collections.reverse(parts); // already-warm chunks first
                    cursor = requested = 0;
                    detailing = true;
                }
                while (requested < parts.size() && requested < cursor + WINDOW)
                    source.addTicketWithRadius(SITE, parts.get(requested++).pos, 1);
                Part part = parts.get(cursor);
                LevelChunk chunk = ready(part.pos);
                if (chunk == null) {
                    if (++waitTicks > 6000) throw new IllegalStateException("chunk not ready: " + part.pos);
                    return false;
                }
                waitTicks = 0;
                if (!detailing) {
                    while (column < 256) {
                        if (columns++ >= MAX_COLUMNS || System.nanoTime() >= until) return false;
                        placeColumn(part, chunk, (part.pos.x() << 4) + (column & 15), (part.pos.z() << 4) + (column >> 4));
                        column++;
                    }
                } else {
                    while (shape < part.shapes.size()) {
                        if (shapes++ >= MAX_SHAPES || System.nanoTime() >= until) return false;
                        BlockPos p = BlockPos.of(part.shapes.getLong(shape++));
                        BlockState s = chunk.getBlockState(p);
                        BlockState ns = Block.updateFromNeighbourShapes(s, level, p);
                        if (ns != s) level.setBlock(p, ns, FLAGS);
                    }
                    while (detail < part.details.size()) {
                        if (details++ >= MAX_DETAILS || System.nanoTime() >= until) return false;
                        part.details.get(detail++).run();
                    }
                }
                source.removeTicketWithRadius(SITE, part.pos, 1);
                cursor++;
                processed++;
                column = shape = detail = 0;
            }
            return false;
        }

        /** The frame is blended against ground sampled just OUTSIDE the site, not old roofs or a
         * previously blended slope. Rebuilding the same site thus cannot ratchet the riverbank upwards. */
        int borderBase(int wx, int wz, int x, int z, int edge, int surf) {
            if (edge >= data.margin) return map.origin.getY();
            int half = data.half();
            int dx = x < 0 ? x + half : half - 1 - x;
            int dz = z < 0 ? z + half : half - 1 - z;
            int xWeight = Math.max(0, data.margin - dx), zWeight = Math.max(0, data.margin - dz);
            int gx = xWeight == 0 ? 0 : groundAt(wx + (x < 0 ? -dx - 1 : dx + 1), wz);
            int gz = zWeight == 0 ? 0 : groundAt(wx, wz + (z < 0 ? -dz - 1 : dz + 1));
            double ground = (gx * xWeight + gz * zWeight) / (double) (xWeight + zWeight);
            double t = (edge + 1.0) / (data.margin + 1.0);
            double smooth = t * t * (3 - 2 * t);
            int design = map.origin.getY() + surf;
            return (int) Math.round(ground + (design - ground) * smooth) - surf;
        }

        int groundAt(int wx, int wz) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(wx >> 4, wz >> 4);
            if (chunk == null) throw new IllegalStateException("missing capital border chunk");
            // ChunkAccess#getHeight returns the actual top voxel, not the first air block as Level#getHeight does.
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx & 15, wz & 15);
            point.set(wx, y, wz);
            while (y > level.getMinY()) {
                BlockState s = chunk.getBlockState(point.setY(y));
                if (!s.getFluidState().isEmpty() || s.isSolid() && !s.is(BlockTags.LOGS) && !s.is(BlockTags.LEAVES)) break;
                y--;
            }
            return Math.max(level.getMinY() + 1, y);
        }

        void placeColumn(Part part, LevelChunk chunk, int wx, int wz) {
            int x = wx - map.origin.getX(), z = wz - map.origin.getZ(), half = data.half();
            if (x < -half || x >= half || z < -half || z >= half) return;
            int edge = data.edgeDist(x, z), surf = data.surface(x, z);
            int base = borderBase(wx, wz, x, z, edge, surf);
            int min = level.getMinY() + 1, bottom = base + data.yBottom;
            int offset = ((x + half) * data.d + z + half) * data.h;
            int highest = data.h - 1;
            while (highest > 0 && data.voxels[offset + highest] == 0) highest--;
            int worldTop = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx & 15, wz & 15);
            // Visit all old blocks (including former roofs above the new skyline), but skip the large
            // air-on-air tail in most columns. Use direct chunk reads; actual writes still go through Level.
            int top = Math.min(level.getMaxY(), Math.max(worldTop, bottom + highest));
            point.set(wx, 0, wz);
            int floor = Math.max(min, Math.min(bottom, map.origin.getY() + data.yBottom));
            for (int y = floor; y <= top; y++) {
                int i = y - bottom;
                BlockState state = i < 0 ? Blocks.STONE.defaultBlockState()
                        : i > highest ? Blocks.AIR.defaultBlockState() : data.palette[data.voxels[offset + i]];
                if (edge < data.margin && state.is(Blocks.WATER))
                    state = y >= base + surf ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.DIRT.defaultBlockState();
                point.setY(y);
                if (!bindTreasury && point.equals(treasury)) state = ModBlocks.COUNTER.defaultBlockState();
                BlockState old = chunk.getBlockState(point);
                if (old != state && !old.is(Blocks.BEDROCK)) {
                    // Both global singleton blocks reject a second instance while the old one is
                    // registered. Register their new positions only once, on successful completion.
                    int flags = point.equals(map.table) || point.equals(treasury) ? FLAGS | Block.UPDATE_SKIP_ON_PLACE : FLAGS;
                    if (level.setBlock(point, state, flags)) changed++;
                }
                Block b = state.getBlock();
                if (b instanceof CrossCollisionBlock || b instanceof WallBlock || b instanceof StairBlock || b instanceof FenceGateBlock)
                    part.shapes.add(point.asLong());
            }
            // Fill gaps below the foundation, including a site that spans sea and dry land.
            for (int y = floor - 1; y >= min; y--) {
                BlockState old = chunk.getBlockState(point.setY(y));
                if (old.isSolid() && !old.is(BlockTags.LEAVES) && !old.is(BlockTags.LOGS)) break;
                if (level.setBlock(point, Blocks.STONE.defaultBlockState(), FLAGS)) changed++;
            }
        }

        void banner(BlockPos p, boolean blue) {
            var patterns = level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
            DyeColor mark = blue ? DyeColor.YELLOW : DyeColor.BLUE;
            double ang = Math.toDegrees(Math.atan2(-(p.getX() - map.origin.getX()), p.getZ() - map.origin.getZ()));
            BlockState s = (blue ? Blocks.BANNER.blue() : Blocks.BANNER.yellow()).defaultBlockState()
                    .setValue(BlockStateProperties.ROTATION_16, RotationSegment.convertToSegment((float) ang));
            level.setBlock(p, s, FLAGS);
            if (level.getBlockEntity(p) instanceof BannerBlockEntity be) {
                List<BannerPatternLayers.Layer> layers = new ArrayList<>();
                patterns.get(BannerPatterns.FLOWER).ifPresent(h -> layers.add(new BannerPatternLayers.Layer(h, mark)));
                patterns.get(BannerPatterns.CURLY_BORDER).ifPresent(h -> layers.add(new BannerPatternLayers.Layer(h, mark)));
                ItemStack st = new ItemStack(blue ? Items.BANNER.blue() : Items.BANNER.yellow());
                st.set(DataComponents.BANNER_PATTERNS, new BannerPatternLayers(List.copyOf(layers)));
                be.applyComponentsFromItemStack(st);
                be.setChanged();
                level.sendBlockUpdated(p, s, s, Block.UPDATE_CLIENTS);
            }
        }

        void stock(EntityType<? extends Mob> type, BlockPos p, int generation) {
            Mob mob = type.create(level, EntitySpawnReason.STRUCTURE);
            if (mob == null) return;
            mob.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, level.getRandom().nextFloat() * 360f, 0f);
            mob.setPersistenceRequired();
            mob.addTag(CapitalActors.STOCK);
            CapitalActors.add(level, mob, generation);
        }
    }
}
