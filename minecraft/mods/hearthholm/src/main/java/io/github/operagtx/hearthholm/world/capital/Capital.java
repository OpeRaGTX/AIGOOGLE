package io.github.operagtx.hearthholm.world.capital;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.town.tournament.Tournament;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * SPN2: builds the royal capital (the server spawn) around an origin, a few milliseconds per tick:
 * loads the chunks, stamps the voxel box column by column (the outer ring is bent onto the old landscape),
 * fixes fence/wall/stair shapes, then sets the world spawn, the tournament arena, banners and animals.
 */
public final class Capital {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;
    private static final long BUDGET_NS = 30_000_000L;
    private static @Nullable Job job;

    private Capital() {}

    public static void init() {
        HhEvents.SERVER_TICK_END.register(Capital::tick);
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
        CapitalData data;
        try {
            data = CapitalData.load(BuiltInRegistries.BLOCK);
        } catch (Exception e) {
            Hearthholm.LOG.error("capital load failed", e);
            return "error";
        }
        CapitalState st = CapitalState.get(level.getServer());
        st.origin = origin.immutable();
        st.built = false;
        st.building = true;
        st.changed();
        job = new Job(level, origin.immutable(), data, starter);
        return null;
    }

    // ------------------------------------------------------------------ commands
    private static int build(CommandSourceStack src, boolean force) {
        ServerPlayer p = src.getPlayer();
        if (p == null) return 0;
        CapitalState st = CapitalState.get(src.getServer());
        if (st.built && !force && st.origin != null) {
            src.sendFailure(text("exists", st.origin.toShortString()));
            return 0;
        }
        BlockPos origin = p.blockPosition().below();
        String err = start(src.getServer().overworld(), origin, p.getUUID());
        if (err != null) {
            src.sendFailure(text(err));
            return 0;
        }
        src.sendSuccess(() -> text("started", origin.toShortString()).copy().withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    private static int info(CommandSourceStack src) {
        CapitalState st = CapitalState.get(src.getServer());
        if (job != null) {
            src.sendSuccess(() -> text("progress", job.percent()).copy().withStyle(ChatFormatting.GOLD), false);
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
        job.release();
        job = null;
        CapitalState st = CapitalState.get(src.getServer());
        st.building = false;
        st.changed();
        src.sendSuccess(() -> text("cancelled").copy().withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    private static int tp(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        CapitalState st = CapitalState.get(src.getServer());
        if (p == null || st.origin == null) {
            src.sendFailure(text("none"));
            return 0;
        }
        LevelData.RespawnData r = src.getServer().overworld().getRespawnData();
        BlockPos s = st.built ? r.pos() : st.origin.above();
        p.teleportTo(src.getServer().overworld(), s.getX() + 0.5, s.getY(), s.getZ() + 0.5, java.util.Set.of(), r.yaw(), 0f, false);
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
        if (job == null) {
            CapitalState st = CapitalState.get(server);
            if (st.building && st.origin != null) {   // the server stopped mid-way: start over (placing is idempotent)
                Hearthholm.LOG.info("capital: resuming the build at {}", st.origin);
                start(server.overworld(), st.origin, null);
            }
            return;
        }
        if (job.level.getServer() != server) {   // a stale job from a closed integrated world
            job = null;
            return;
        }
        long until = System.nanoTime() + BUDGET_NS;
        boolean done = job.step(until);
        if (job.starter != null && server.getTickCount() % 20 == 0) {
            ServerPlayer p = server.getPlayerList().getPlayer(job.starter);
            if (p != null) p.sendOverlayMessage(text("progress", job.percent()).copy().withStyle(ChatFormatting.GOLD));
        }
        if (done) {
            Job j = job;
            job = null;
            CapitalState st = CapitalState.get(server);
            st.building = false;
            st.built = true;
            st.changed();
            Hearthholm.LOG.info("capital: built at {} ({} blocks changed)", j.origin, j.changed);
            CapitalGames.refreshHall(server, true);
            server.getPlayerList().broadcastSystemMessage(text("done").copy().withStyle(ChatFormatting.GOLD), false);
        }
    }

    private static final class Job {
        static final int CHUNKS = 0, PLACE = 1, SHAPES = 2, POST = 3;
        final ServerLevel level;
        final BlockPos origin;
        final CapitalData data;
        final @Nullable UUID starter;
        final List<long[]> chunks = new ArrayList<>();   // {cx, cz}
        final LongArrayList shapes = new LongArrayList();
        int phase = CHUNKS, cursor, column;
        long changed;

        Job(ServerLevel level, BlockPos origin, CapitalData data, @Nullable UUID starter) {
            this.level = level;
            this.origin = origin;
            this.data = data;
            this.starter = starter;
            int h = data.half();
            for (int cx = (origin.getX() - h) >> 4; cx <= (origin.getX() + h - 1) >> 4; cx++)
                for (int cz = (origin.getZ() - h) >> 4; cz <= (origin.getZ() + h - 1) >> 4; cz++)
                    chunks.add(new long[]{cx, cz});
            int ocx = origin.getX() >> 4, ocz = origin.getZ() >> 4;
            chunks.sort(Comparator.comparingLong(c -> (c[0] - ocx) * (c[0] - ocx) + (c[1] - ocz) * (c[1] - ocz)));
        }

        int percent() {
            int n = chunks.size();
            return switch (phase) {
                case CHUNKS -> cursor * 10 / Math.max(1, n);
                case PLACE -> 10 + cursor * 80 / Math.max(1, n);
                case SHAPES -> 90 + (int) ((long) cursor * 8 / Math.max(1, shapes.size()));
                default -> 99;
            };
        }

        void release() {
            for (long[] c : chunks) level.setChunkForced((int) c[0], (int) c[1], false);
        }

        boolean step(long until) {
            while (System.nanoTime() < until) {
                switch (phase) {
                    case CHUNKS -> {
                        if (cursor >= chunks.size()) { phase = PLACE; cursor = 0; continue; }
                        long[] c = chunks.get(cursor++);
                        level.setChunkForced((int) c[0], (int) c[1], true);
                    }
                    case PLACE -> {
                        if (cursor >= chunks.size()) { phase = SHAPES; cursor = 0; continue; }
                        long[] c = chunks.get(cursor);
                        LevelChunk chunk = level.getChunk((int) c[0], (int) c[1]);
                        while (column < 256 && System.nanoTime() < until) {
                            placeColumn(chunk, ((int) c[0] << 4) + (column & 15), ((int) c[1] << 4) + (column >> 4));
                            column++;
                        }
                        if (column >= 256) { column = 0; cursor++; }
                    }
                    case SHAPES -> {
                        if (cursor >= shapes.size()) { phase = POST; cursor = 0; continue; }
                        BlockPos p = BlockPos.of(shapes.getLong(cursor++));
                        BlockState s = level.getBlockState(p);
                        BlockState ns = Block.updateFromNeighbourShapes(s, level, p);
                        if (ns != s) level.setBlock(p, ns, FLAGS);
                    }
                    default -> {
                        post();
                        release();
                        return true;
                    }
                }
            }
            return false;
        }

        /** Stamps one world column; the outer ring is moved up or down towards the old ground. */
        void placeColumn(LevelChunk chunk, int wx, int wz) {
            int x = wx - origin.getX(), z = wz - origin.getZ();
            int h = data.half();
            if (x < -h || x >= h || z < -h || z >= h) return;
            int edge = data.edgeDist(x, z);
            boolean ring = edge < data.margin;
            int worldTop = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, wx & 15, wz & 15);
            int dy = 0;
            if (ring) {
                int ground = groundAt(chunk, wx, wz);
                int design = origin.getY() + data.surface(x, z);
                double t = (edge + 1.0) / (data.margin + 1.0);
                double s = t * t * (3 - 2 * t);
                dy = (int) Math.round(ground + (design - ground) * s) - design;
            }
            int base = origin.getY() + dy;
            int bottom = base + data.yBottom, top = bottom + data.h - 1;
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(wx, 0, wz);
            int surf = data.surface(x, z);
            for (int y = data.yBottom; y < data.yBottom + data.h; y++) {
                BlockState s = data.palette[data.at(x, y, z)];
                if (ring && s.is(Blocks.WATER)) s = y >= surf ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.DIRT.defaultBlockState();
                set(p.setY(base + y), s);
            }
            for (int y = top + 1; y <= worldTop; y++) set(p.setY(y), Blocks.AIR.defaultBlockState());
            // nothing hangs in the air: fill the gap under the box down to solid ground
            int min = level.getMinY();
            for (int y = bottom - 1, n = 0; y > min && n < 96; y--, n++) {
                BlockState old = level.getBlockState(p.setY(y));
                if (old.isSolid() && !old.is(BlockTags.LEAVES) && !old.is(BlockTags.LOGS)) break;
                set(p, Blocks.STONE.defaultBlockState());
            }
        }

        /** The natural ground under a column: highest solid block that is not a tree or a plant. */
        int groundAt(LevelChunk chunk, int wx, int wz) {
            int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, wx & 15, wz & 15) - 1;
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(wx, y, wz);
            int min = level.getMinY();
            while (y > min) {
                BlockState s = chunk.getBlockState(p.setY(y));
                if (s.isSolid() && !s.is(BlockTags.LOGS) && !s.is(BlockTags.LEAVES)) break;
                if (!s.getFluidState().isEmpty()) break;
                y--;
            }
            return y;
        }

        void set(BlockPos p, BlockState s) {
            BlockState old = level.getBlockState(p);
            if (old != s) {
                level.setBlock(p, s, FLAGS);
                changed++;
            }
            Block b = s.getBlock();
            if (b instanceof CrossCollisionBlock || b instanceof WallBlock || b instanceof StairBlock || b instanceof FenceGateBlock)
                shapes.add(p.asLong());
        }

        BlockPos world(JsonElement e) {
            JsonArray a = e.getAsJsonArray();
            int x = a.get(0).getAsInt(), y = a.get(1).getAsInt(), z = a.get(2).getAsInt();
            return origin.offset(x, y, z);
        }

        /** Marks that need more than a block state: spawn point, arena, banners, animals. */
        void post() {
            JsonObject m = data.marks;
            JsonObject sp = m.getAsJsonObject("spawn");
            BlockPos spawn = world(sp.get("pos"));
            level.setRespawnData(new LevelData.RespawnData(GlobalPos.of(level.dimension(), spawn), sp.get("yaw").getAsFloat(), 0f));
            JsonObject ar = m.getAsJsonObject("arena");
            if (!Tournament.get(level.getServer()).setArena(level.dimension(), world(ar.get("lo")), world(ar.get("hi")),
                    GlobalPos.of(level.dimension(), world(ar.get("table")))))
                Hearthholm.LOG.warn("capital: a tournament is running, the arena was left as it was");
            var patterns = level.registryAccess().lookupOrThrow(Registries.BANNER_PATTERN);
            for (JsonElement e : m.getAsJsonArray("banners")) {
                JsonObject b = e.getAsJsonObject();
                BlockPos p = world(b.get("pos"));
                boolean blue = "blue".equals(b.get("color").getAsString());
                DyeColor base = blue ? DyeColor.BLUE : DyeColor.YELLOW, mark = blue ? DyeColor.YELLOW : DyeColor.BLUE;
                double ang = Math.toDegrees(Math.atan2(-(p.getX() - origin.getX()), p.getZ() - origin.getZ()));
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
            CapitalFolk.spawnAll(level, origin, m, this::world);   // SPN3
            if (m.has("stable")) CapitalGames.stableHorses(level, world(m.get("stable")));   // SPN4
            for (JsonElement e : m.getAsJsonArray("animals")) {
                JsonObject a = e.getAsJsonObject();
                EntityType<? extends Mob> type = switch (a.get("type").getAsString()) {
                    case "sheep" -> EntityTypes.SHEEP;
                    case "pig" -> EntityTypes.PIG;
                    case "horse" -> EntityTypes.HORSE;
                    case "chicken" -> EntityTypes.CHICKEN;
                    default -> EntityTypes.COW;
                };
                Mob mob = type.create(level, EntitySpawnReason.STRUCTURE);
                if (mob == null) continue;
                BlockPos p = world(a.get("pos"));
                mob.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, level.getRandom().nextFloat() * 360f, 0f);
                mob.setPersistenceRequired();
                level.addFreshEntity(mob);
            }
        }
    }
}
