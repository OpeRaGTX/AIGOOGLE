package io.github.operagtx.hearthholm.town.port;

import io.github.operagtx.hearthholm.block.HarborPostBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.trader.TraderEntity;
import io.github.operagtx.hearthholm.expedition.Destinations;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.HarborState;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.GreatWorks;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Wave T4: the harbour. A mooring post ({@link HarborPostBlock}) is the heart of a pier: the harbour stands while the
 * post is inside the town, enough of the pier is built around it and there is open water. A standing harbour sends
 * fishers out in boats ({@link SeaTrip}), brings a trading ship every {@link Balance#HARBOR_SHIP_PERIOD} days and puts
 * one sea destination on the expedition board. Boats are not entities: a fisher at sea is hidden at the post.
 */
public final class Harbor {
    /** The trading ship's vendor index in {@link io.github.operagtx.hearthholm.town.Caravan} (-1 is the caravan, 0+ fair vendors). */
    public static final int SHIP_VENDOR = -2;
    public static final String SHIP_ARCHETYPE = "sea";
    public static final List<String> SEA_DESTINATIONS = List.of("pearl_shoals", "shipwreck", "smugglers_isle");

    private Harbor() {}

    /** The pier blueprint. */
    public static net.minecraft.resources.Identifier id() {
        return io.github.operagtx.hearthholm.Hearthholm.id("harbor");
    }

    // ---- the pier ----------------------------------------------------------------------------------------------

    public static void onPostPlaced(ServerLevel level, BlockPos pos) {
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null) return;
        HarborState h = s.harbor;
        // one harbour per town: a second post never takes over from a pier that stands
        if (h.post != null && !h.post.equals(pos) && h.stands && level.isLoaded(h.post)
                && level.getBlockState(h.post).getBlock() instanceof HarborPostBlock) return;
        h.post = pos.immutable();
        SettlementService.manager(level).setDirty();
        check(level, s);
    }

    public static boolean postHere(ServerLevel level, @Nullable BlockPos post) {
        return post != null && level.isLoaded(post) && level.getBlockState(post).getBlock() instanceof HarborPostBlock;
    }

    /** Built blocks of the pier around the post (natural ground, water and air do not count). */
    public static int builtBlocks(ServerLevel level, BlockPos post) {
        int n = 0, r = Balance.HARBOR_REACH;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = -1; y <= 1; y++) {
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (GreatWorks.isBuilt(level.getBlockState(m.set(post.getX() + x, post.getY() + y, post.getZ() + z)))) n++;
                }
            }
        }
        return n;
    }

    /** {water columns, deep columns} around the post: the top water source 1..6 below the post in each column (one solid layer - the deck - is looked through). */
    public static int[] water(ServerLevel level, BlockPos post) {
        int water = 0, deep = 0, r = Balance.HARBOR_WATER_RADIUS;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = -r; x <= r; x++) {
            for (int z = -r; z <= r; z++) {
                if (x * x + z * z > r * r) continue;
                for (int dy = 1; dy <= 6; dy++) {
                    m.set(post.getX() + x, post.getY() - dy, post.getZ() + z);
                    if (!level.isLoaded(m)) break;
                    FluidState f = level.getFluidState(m);
                    if (f.is(FluidTags.WATER) && f.isSource()) {
                        water++;
                        if (level.getFluidState(m.move(Direction.DOWN)).is(FluidTags.WATER)) deep++;
                        break;
                    }
                    if (!level.getBlockState(m).isAir() && f.isEmpty() && dy > 1) break;   // ground, not open water
                }
            }
        }
        return new int[]{water, deep};
    }

    /** Re-checks the pier; announces it the first time it stands, and a lost one. */
    public static void check(ServerLevel level, Settlement s) {
        HarborState h = s.harbor;
        if (h.post == null) {
            if (h.stands) lose(level, s);
            return;
        }
        if (!level.isLoaded(h.post)) return;
        if (!postHere(level, h.post)) {
            h.post = null;
            SettlementService.manager(level).setDirty();
            if (h.stands) lose(level, s);
            return;
        }
        boolean inside = s.contains(level.dimension(), h.post);
        boolean built = builtBlocks(level, h.post) >= Balance.HARBOR_MIN_BLOCKS;
        int[] w = water(level, h.post);
        boolean wet = w[0] >= Balance.HARBOR_MIN_WATER && w[1] >= Balance.HARBOR_MIN_DEEP;
        boolean up = inside && built && wet;
        if (up && !h.stands) {
            h.stands = true;
            h.waterWarned = false;
            if (h.builtDay < 0) h.builtDay = SettlementService.day(level);
            SettlementService.manager(level).setDirty();
            announce(level, s, h.post);
        } else if (!up && h.stands) {
            lose(level, s);
        } else if (!up && inside && built && !wet && !h.waterWarned) {
            h.waterWarned = true;
            SettlementService.manager(level).setDirty();
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.harbor_no_water",
                    w[0], Balance.HARBOR_MIN_WATER, w[1], Balance.HARBOR_MIN_DEEP).withStyle(ChatFormatting.YELLOW));
        }
    }

    private static void announce(ServerLevel level, Settlement s, BlockPos post) {
        if (s.stats.getOrDefault("harbor_built", 0) == 0) {
            s.stats.put("harbor_built", 1);
            s.addRenown(Balance.HARBOR_RENOWN);
            Memorials.recordEvent(level, s, ChronicleEntry.KIND_HARBOR,
                    Component.translatable("chronicle.hearthholm.harbor_built"), null, s.ownerName, "");
        }
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.harbor_done",
                boats(s), Balance.HARBOR_SHIP_PERIOD).withStyle(ChatFormatting.GOLD));
        Fx.levelUp(level, post, true);
        level.playSound(null, post, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.NEUTRAL, 1.0f, 1.0f);
    }

    private static void lose(ServerLevel level, Settlement s) {
        s.harbor.stands = false;
        SettlementService.manager(level).setDirty();
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.harbor_lost").withStyle(ChatFormatting.RED));
    }

    public static boolean stands(Settlement s) {
        return s.harbor.stands && s.harbor.post != null;
    }

    /** Once a second per loaded settlement. */
    public static void tick(ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        if (now % 600 == 41) check(level, s);
        HarborState h = s.harbor;
        if (h.shipEnd > 0 && now >= h.shipEnd) {
            shipDepart(level, s);
            return;
        }
        if (!stands(s)) {
            if (h.shipHere(now)) shipDepart(level, s);
            return;
        }
        if (h.shipHere(now) || s.residents.isEmpty()) return;
        long day = SettlementService.day(level);
        long next = h.lastShipDay < 0 ? h.builtDay + Balance.HARBOR_SHIP_FIRST : h.lastShipDay + Balance.HARBOR_SHIP_PERIOD;
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (day >= next && tod >= 1000 && tod < 3000) shipArrive(level, s);
    }

    // ---- boats -------------------------------------------------------------------------------------------------

    public static int boats(Settlement s) {
        return s.tier().index() >= 3 ? Balance.HARBOR_BOATS_TOWN : Balance.HARBOR_BOATS;
    }

    public static boolean atSea(Settlement s, UUID settler) {
        return s.harbor.atSea.contains(settler);
    }

    /** A fisher who left the world while at sea (moved town, packed for an expedition, unloaded) gives his boat back. */
    private static void releaseLostBoats(ServerLevel level, HarborState h) {
        h.atSea.removeIf(id -> !(level.getEntity(id) instanceof SettlerEntity e) || !e.atSea());
    }

    /** Whether {@code fisher} may take a boat out now (the harbour stands, a boat is free, morning, no storm, not sailed today). */
    public static boolean canSail(ServerLevel level, Settlement s, SettlerEntity fisher) {
        HarborState h = s.harbor;
        releaseLostBoats(level, h);
        if (!stands(s) || !postHere(level, h.post) || h.atSea.contains(fisher.getUUID())) return false;
        if (h.atSea.size() >= boats(s) || level.isThundering()) return false;
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (tod >= 7000) return false;
        Long last = h.lastTrip.get(fisher.getUUID());
        return last == null || last != SettlementService.day(level);
    }

    // ---- the trading ship --------------------------------------------------------------------------------------

    /** The ship moors at the post (also called by tests). Returns the sea merchant, or null when he could not be placed. */
    public static @Nullable TraderEntity shipArrive(ServerLevel level, Settlement s) {
        HarborState h = s.harbor;
        if (h.post == null) return null;
        TraderEntity trader = ModEntities.TRADER.create(level, EntitySpawnReason.EVENT);
        if (trader == null) return null;
        BlockPos stand = standNear(level, h.post);
        trader.setPos(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        trader.setShip(s.id, h.post);
        level.addFreshEntity(trader);
        long now = level.getGameTime();
        h.shipTrader = trader.getUUID();
        h.shipEnd = now + Balance.HARBOR_SHIP_STAY;
        h.lastShipDay = SettlementService.day(level);
        h.shipSeed = level.getRandom().nextInt();
        s.caravanBought.keySet().removeIf(k -> k.startsWith("s:"));
        s.count("ships", 1);
        if (s.stats.getOrDefault("ships", 0) == 1) {
            Memorials.recordEvent(level, s, ChronicleEntry.KIND_HARBOR,
                    Component.translatable("chronicle.hearthholm.harbor_first_ship"), null, s.ownerName, "");
        }
        level.sendParticles(ParticleTypes.SPLASH, stand.getX() + 0.5, stand.getY() + 0.2, stand.getZ() + 0.5, 30, 1.2, 0.1, 1.2, 0.2);
        level.playSound(null, h.post, SoundEvents.BELL_BLOCK, SoundSource.NEUTRAL, 1.0f, 0.8f);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.ship_arrived").withStyle(ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
        return trader;
    }

    public static void shipDepart(ServerLevel level, Settlement s) {
        HarborState h = s.harbor;
        if (h.shipTrader != null) {
            Entity e = level.getEntity(h.shipTrader);
            if (e != null) {
                level.sendParticles(ParticleTypes.SPLASH, e.getX(), e.getY() + 0.2, e.getZ(), 20, 0.8, 0.1, 0.8, 0.2);
                e.discard();
            }
        }
        boolean was = h.shipEnd > 0;
        h.shipTrader = null;
        h.shipEnd = -1;
        SettlementService.manager(level).setDirty();
        if (was) SettlementService.notify(level, s, Component.translatable("message.hearthholm.ship_left").withStyle(ChatFormatting.GRAY));
    }

    /** Days until the next ship (0 = due today), or -1 without a standing harbour. */
    public static long daysToShip(ServerLevel level, Settlement s) {
        HarborState h = s.harbor;
        if (!stands(s)) return -1;
        long next = h.lastShipDay < 0 ? h.builtDay + Balance.HARBOR_SHIP_FIRST : h.lastShipDay + Balance.HARBOR_SHIP_PERIOD;
        return Math.max(0, next - SettlementService.day(level));
    }

    private record SeaGood(Item item, int count, int price, int stock) {}

    private static final List<SeaGood> SEA_GOODS = List.of(
            new SeaGood(Items.PRISMARINE_SHARD, 8, 5, 3),
            new SeaGood(Items.PRISMARINE_CRYSTALS, 8, 6, 2),
            new SeaGood(Items.SPONGE, 1, 10, 2),
            new SeaGood(Items.NAUTILUS_SHELL, 1, 8, 2),
            new SeaGood(Items.SEA_PICKLE, 4, 4, 3),
            new SeaGood(Items.GLOW_INK_SAC, 4, 5, 3),
            new SeaGood(Items.COCOA_BEANS, 8, 4, 3),
            new SeaGood(Items.SUGAR_CANE, 8, 4, 3),
            new SeaGood(Items.CACTUS, 4, 4, 2),
            new SeaGood(Items.TUBE_CORAL_BLOCK, 4, 6, 2),
            new SeaGood(Items.BRAIN_CORAL_BLOCK, 4, 6, 2),
            new SeaGood(Items.FIRE_CORAL_BLOCK, 4, 6, 2),
            new SeaGood(Items.TURTLE_EGG, 1, 16, 1));
    private static final SeaGood HEART = new SeaGood(Items.HEART_OF_THE_SEA, 1, 48, 1);

    /** The ship's offers for this visit: deterministic from the visit seed; the heart of the sea only for a town. */
    public static List<CaravanCatalog.Offer> shipOffers(Settlement s) {
        boolean town = s.tier().index() >= 3;
        List<SeaGood> pool = new ArrayList<>(SEA_GOODS);
        Random r = new Random(s.harbor.shipSeed * 6364136223846793005L + 1442695040888963407L);
        Collections.shuffle(pool, r);
        int n = Math.min(pool.size(), town ? Balance.HARBOR_SHIP_OFFERS_TOWN : Balance.HARBOR_SHIP_OFFERS);
        List<SeaGood> picked = new ArrayList<>(pool.subList(0, n));
        if (town) picked.set(n - 1, HEART);
        List<CaravanCatalog.Offer> out = new ArrayList<>(picked.size());
        for (SeaGood g : picked) out.add(new CaravanCatalog.Offer("item", new ItemStack(g.item(), g.count()), g.price(), g.stock(), ""));
        return out;
    }

    // ---- sea expeditions ---------------------------------------------------------------------------------------

    /** The sea destination on this board (rotates with the board seed). */
    public static String seaDestination(Settlement s) {
        long seed = s.expeditionDestSeed;
        return SEA_DESTINATIONS.get(Math.floorMod((int) (seed ^ (seed >>> 32)), SEA_DESTINATIONS.size()));
    }

    public static boolean offersDestination(Settlement s, String id) {
        return stands(s) && seaDestination(s).equals(id);
    }

    /** Puts the sea destination into the first slot of the board while the harbour stands. */
    public static void decorateBoard(Settlement s, List<String> board) {
        if (!stands(s)) return;
        for (String id : board) if (SEA_DESTINATIONS.contains(id)) return;
        String sea = seaDestination(s);
        if (board.isEmpty()) board.add(sea);
        else board.set(0, sea);
    }

    public static boolean isSea(Destinations.Destination d) {
        return SEA_DESTINATIONS.contains(d.id());
    }

    // ---- the post ----------------------------------------------------------------------------------------------

    /** A standing spot next to the post (solid floor, two free blocks), or the block above the post. */
    public static BlockPos standNear(ServerLevel level, BlockPos post) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : BlockPos.betweenClosed(post.offset(-2, -1, -2), post.offset(2, 1, 2))) {
            if (p.equals(post)) continue;
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty() || !level.getFluidState(p).isEmpty()) continue;
            if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) continue;
            if (!level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) continue;
            double d = p.distSqr(post);
            if (d < bestDist) { bestDist = d; best = p.immutable(); }
        }
        return best != null ? best : post.above();
    }

    /** Using the post: the harbour summary in chat. */
    public static void describe(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null) {
            SettlementService.say(player, "harbor_outside");
            return;
        }
        HarborState h = s.harbor;
        if (h.post != null && !h.post.equals(pos) && stands(s)) {
            SettlementService.say(player, "harbor_other_post", h.post.getX(), h.post.getY(), h.post.getZ());
            return;
        }
        if (h.post == null || !h.post.equals(pos)) onPostPlaced(level, pos);
        else check(level, s);
        if (stands(s)) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.harbor_status_ok", h.atSea.size(), boats(s))
                    .withStyle(ChatFormatting.GREEN));
            long now = level.getGameTime();
            if (h.shipHere(now)) SettlementService.say(player, "harbor_ship_here");
            else SettlementService.say(player, "harbor_ship_in", daysToShip(level, s));
        } else {
            int[] w = water(level, pos);
            player.sendSystemMessage(Component.translatable("message.hearthholm.harbor_status_no",
                    builtBlocks(level, pos), Balance.HARBOR_MIN_BLOCKS, w[0], Balance.HARBOR_MIN_WATER, w[1], Balance.HARBOR_MIN_DEEP)
                    .withStyle(ChatFormatting.YELLOW));
        }
    }
}
