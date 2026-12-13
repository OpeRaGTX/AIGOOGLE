package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.world.Seasons;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Run;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * The Herder (Скотовод): tends livestock inside the marked pen zone (or default pen area).
 * - Shears all sheep with ready fleece using shears from pockets or nearby chests.
 * - Culls excess adult animals beyond the configured quota per species.
 * - Breeds animals below the quota using feed fetched from chests near the marker or warehouse.
 * - Sweeps dropped wool, leather, meat, etc. in the pen and deposits them.
 * - Retains tools and feed during shift-end unloads.
 */
public final class HerderJob extends SiteJob {
    /** Unified 6-block reach so herders feed, shear, cull, and pick up eggs cleanly over closed fences. */
    public static final double INTERACT_REACH = 6.0;
    public static final double INTERACT_REACH_SQR = INTERACT_REACH * INTERACT_REACH;
    public static final double PICKUP_REACH = 6.0;
    public static final double PICKUP_REACH_SQR = PICKUP_REACH * PICKUP_REACH;

    private long nextFeedSay;
    private long nextShearSay;
    private long nextShearTick;

    public HerderJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.HERD_ID);
    }

    @Override
    protected String toolKey() {
        return "shears";
    }

    @Override
    protected boolean requiresTool() {
        return false;
    }

    @Override
    public int shiftEndKeep(SettlerEntity s, ItemStack st, int alreadyKept) {
        if (keepsFeed(st)) return Math.max(0, 16 - alreadyKept);
        return 0;
    }

    /** Generous search for chests: up to 8 blocks around the hay bundle, plus anything in the pen zone. */
    @Override
    protected List<BlockPos> dropOffs() {
        List<BlockPos> out = new ArrayList<>();
        WorkSiteBlockEntity w = site();
        Settlement st = settler.settlement();
        if (w != null) {
            out.addAll(chestsNear(w.getBlockPos(), 8));
            if (w.hasZone() && !w.zone().isEmpty()) {
                AABB zb = w.zone().bounds(w.getBlockPos().getY() - 4, w.getBlockPos().getY() + 4);
                if (zb != null) {
                    for (BlockPos p : BlockPos.betweenClosed(
                            BlockPos.containing(zb.minX, zb.minY, zb.minZ),
                            BlockPos.containing(zb.maxX, zb.maxY, zb.maxZ))) {
                        if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, p)
                                && settler.level().getBlockEntity(p) instanceof Container && !out.contains(p)) {
                            out.add(p.immutable());
                        }
                    }
                }
            }
        }
        out.addAll(storage());
        return out;
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        WorkSiteBlockEntity w = claim();
        if (w == null) return hunter(s);   // wave R2: no pen of its own yet - a full-time hunter

        if (pocketsFull()) {
            Task dep = depositTrip(st -> BaseJob.keptGear(s, st) || st.is(Items.SHEARS) || keepsFeed(st));
            return dep == null ? new Wait(100) : dep;
        }

        boolean hasCustomZone = w.hasZone() && !w.zone().isEmpty();
        AABB zb = hasCustomZone ? w.zone().bounds(w.getBlockPos().getY() - 12, w.getBlockPos().getY() + 12)
                                : new AABB(w.getBlockPos()).inflate(16, 8, 16);
        if (zb == null) {
            s.setStatus("need_zone");
            return new Wait(100, Vec3.atCenterOf(w.getBlockPos()));
        }

        Predicate<BlockPos> inPen = p -> hasCustomZone ? w.zone().containsColumn(p.getX(), p.getZ())
                                                       : p.closerThan(w.getBlockPos(), 16.0);

        // 1. Pick up drops in the zone (chicken eggs, wool, feathers, leather, meat...) up to 6 blocks over closed fences
        List<ItemEntity> items = s.level().getEntitiesOfClass(ItemEntity.class, zb,
                e -> e.isAlive() && !e.getItem().isEmpty() && inPen.test(e.blockPosition()));
        if (!items.isEmpty()) {
            // Prioritize chicken eggs first, then nearest livestock drop inside the entire pen zone
            ItemEntity item = Collections.min(items, Comparator
                    .comparingInt((ItemEntity e) -> e.getItem().is(Items.EGG) ? 0 : 1)
                    .thenComparingDouble(e -> e.distanceToSqr(s)));
            if (item.distanceToSqr(s) <= PICKUP_REACH_SQR) {
                pickUpAround(s);
            } else {
                s.setStatus("collecting");
                return new Sequence(new MoveTo(item.position(), 5.2, 0.55).noHop(), new Run(HerderJob::pickUpAround));
            }
        }

        List<Animal> animals = s.level().getEntitiesOfClass(Animal.class, zb,
                a -> a.isAlive() && inPen.test(a.blockPosition()));
        carnivores = animals.stream().anyMatch(a -> matchesType(a, "wolf") || matchesType(a, "cat") || matchesType(a, "fox"));

        // 2. Shearing sheep (highest priority in tending, gated by cooldown)
        long shearNow = s.level().getGameTime();
        if (shearNow >= nextShearTick) {
            for (Animal a : animals) {
                if (a instanceof Sheep sheep && sheep.readyForShearing()) {
                    boolean hasShears = s.getMainHandItem().is(Items.SHEARS) || s.count(st -> st.is(Items.SHEARS)) > 0;
                    if (!hasShears) {
                        Task getShears = fetch(st -> st.is(Items.SHEARS), 1, "fetching_tool");
                        if (getShears != null) return getShears;
                        if (shearNow >= nextShearSay) {
                            nextShearSay = shearNow + 600;
                            io.github.operagtx.hearthholm.social.Social.say(s, "need_shears", 99);
                        }
                        s.setStatus("need_shears");
                        break;
                    }
                    s.setStatus("shearing");
                    s.equipFromPockets(st -> st.is(Items.SHEARS));
                    nextShearTick = shearNow + Balance.HERDER_SHEAR_COOLDOWN_TICKS;
                    return new ShearTask(sheep);
                }
            }
        }

        // 3. Culling excess animals beyond the species quota
        for (String animalType : WorkSiteTypes.HERD_ANIMALS) {
            int limit = w.herdLimit(animalType);
            List<Animal> adults = animals.stream().filter(a -> matchesType(a, animalType) && !a.isBaby()).toList();
            if (adults.size() > limit) {
                List<Animal> candidates = adults.stream().filter(a -> !a.isInLove()).toList();
                Animal toCull = Collections.min(candidates.isEmpty() ? adults : candidates,
                        Comparator.comparingDouble(a -> a.distanceToSqr(s)));
                boolean hasSword = s.getMainHandItem().is(ItemTags.SWORDS) || s.count(st -> st.is(ItemTags.SWORDS)) > 0;
                if (!hasSword) {
                    Task getSword = fetch(st -> st.is(ItemTags.SWORDS), 1, "fetching_tool");
                    if (getSword != null) return getSword;
                }
                s.setStatus("culling");
                s.equipFromPockets(st -> st.is(ItemTags.SWORDS));
                return new CullTask(toCull);
            }
        }

        // 4. Breeding: maintain the breeding stock and produce offspring for continuous food & loot supply
        for (String animalType : WorkSiteTypes.HERD_ANIMALS) {
            int limit = w.herdLimit(animalType);
            if (limit < 2) continue; // 0 or 1 means player does not want active breeding
            List<Animal> ofType = animals.stream().filter(a -> matchesType(a, animalType)).toList();
            long adultCount = ofType.stream().filter(a -> !a.isBaby()).count();
            long babyCount = ofType.size() - adultCount;
            // Breed as long as we have breeding stock (>=2 adults) and offspring backlog does not overwhelm pen
            if (adultCount >= 2 && babyCount < Math.max(4, limit)) {
                List<Animal> breedable = ofType.stream().filter(a -> !a.isBaby() && a.getAge() == 0 && !a.isInLove()).toList();
                if (!breedable.isEmpty()) {
                    Animal sample = breedable.get(0);
                    Predicate<ItemStack> feed = st -> sample.isFood(st);
                    boolean hasFeed = s.count(feed) > 0 || feed.test(s.getMainHandItem());
                    if (hasFeed) {
                        Animal target = Collections.min(breedable, Comparator.comparingDouble(a -> a.distanceToSqr(s)));
                        s.setStatus("breeding");
                        s.equipFromPockets(target::isFood);
                        return new BreedTask(target, breedable);
                    } else {
                        Task f = fetch(feed, 16, "fetching_feed");
                        if (f != null) return f;
                        long now = s.level().getGameTime();
                        if (now >= nextFeedSay) {
                            nextFeedSay = now + 600;
                            io.github.operagtx.hearthholm.social.Social.say(s, "need_feed", 99);
                        }
                        s.setStatus("need_feed");
                        continue;
                    }
                }
            }
        }

        // 5. Eggs, wool and meat stay in the pockets until they are full (above) or the shift ends (ShiftEndActivity)

        // 6. Wave R2: in the second half of the shift the herder goes hunting wild game around the town
        Task hunt = hunt(s, false);
        if (hunt != null) return hunt;

        // 7. Everything is in order: back to the pen (after a trip to the warehouse) and keep an eye on the herd
        s.setStatus("herding");
        return idleAt(s, Vec3.atCenterOf(w.getBlockPos()), 60);
    }

    private long nextHunt;

    private static final List<String> GAME = List.of("cow", "pig", "sheep", "chicken", "rabbit");

    /**
     * Wave R2: after the first half of the workday the herder roams the town's surroundings and hunts wild cows, pigs, sheep,
     * chickens and rabbits. Never inside any herd zone of the town, never babies, named, leashed or tamed animals or pets, never
     * an animal in love. No daily cap and no "last of the herd" rule (wild game respawns): it hunts one animal after another
     * until the shift ends or nothing is left.
     */
    private @Nullable Task hunt(SettlerEntity s, boolean allDay) {
        long t = s.dayTime();
        if (!allDay && Math.floorMod(t - Balance.WORKDAY_START_TICK, 24000L) < Balance.workdayTicks() / 2) return null;
        long now = s.level().getGameTime();
        if (now < nextHunt) return null;
        Settlement st = s.settlement();
        if (st == null || s.freeSlots() < 2) return null;
        Animal prey = prey((ServerLevel) s.level(), s, st);
        if (prey == null) {   // nothing left to hunt around: look again a bit later
            nextHunt = now + Balance.HUNT_COOLDOWN_TICKS;
            return null;
        }
        boolean hasSword = s.getMainHandItem().is(ItemTags.SWORDS) || s.count(x -> x.is(ItemTags.SWORDS)) > 0;
        if (!hasSword) {
            Task getSword = fetch(x -> x.is(ItemTags.SWORDS), 1, "fetching_tool");
            if (getSword != null) return getSword;
        }
        io.github.operagtx.hearthholm.perf.Reservations.reserve(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.ANIMAL,
                io.github.operagtx.hearthholm.perf.Reservations.key(prey), 1200);
        s.setStatus("hunting", prey.getName());
        s.equipFromPockets(x -> x.is(ItemTags.SWORDS));
        if (s.getRandom().nextInt(3) == 0) s.say("hunting");
        return new Sequence(new CullTask(prey,true), new Run(who -> {
            if (!prey.isAlive()) {
                Settlement set = who.settlement();
                if (set != null) set.count("hunted", 1);
            }
        }));
    }

    /**
     * Wave R2: a herder hired before the town has a free herd stake hunts the whole workday: wild game one after another,
     * the catch carried to the warehouse, and between kills it roams the outskirts tracking game.
     */
    private Task hunter(SettlerEntity s) {
        carnivores = false;   // no pen: all the meat goes to the warehouse
        Settlement st = s.settlement();
        if (st == null) return new Wait(100);
        if (pocketsFull() || s.freeSlots() < 2) {
            Task dep = depositTrip(x -> BaseJob.keptGear(s, x) || x.is(ItemTags.SWORDS) || x.is(Items.SHEARS));
            if (dep != null) return dep;
        }
        Task hunt = hunt(s, true);
        if (hunt != null) return hunt;
        // nothing in sight: walk to a random spot of the hunting grounds and look again soon (wave W4: never outside them)
        List<WorkZone> grounds = grounds((ServerLevel) s.level(), st);
        if (grounds.isEmpty()) {
            s.setStatus("hunting_no_grounds");
            return new Wait(100);
        }
        s.setStatus("hunting_roam");
        WorkZone g = grounds.get(s.getRandom().nextInt(grounds.size()));
        int cells = g.cellCount(WorkZone.SURFACE);
        for (int attempt = 0; attempt < 8 && cells > 0; attempt++) {
            int pick = s.getRandom().nextInt(cells);
            int[] at = new int[2];
            int[] k = {0};
            g.forEachCell(WorkZone.SURFACE, (ix, iz) -> { if (k[0]++ == pick) { at[0] = ix; at[1] = iz; } });
            int x = g.blockX(at[0]) + g.cell() / 2, z = g.blockZ(at[1]) + g.cell() / 2;
            if (!s.level().hasChunkAt(new BlockPos(x, st.center.getY(), z))) continue;
            if (foreign((ServerLevel) s.level(), st, x, z)) continue;
            int y = s.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, x, z)) continue;
            return new Sequence(new MoveTo(new Vec3(x + 0.5, y, z + 0.5), 3, 0.6), new Wait(40));
        }
        return new Wait(60);
    }

    /** Wave W4: the town's hunting grounds - the drawn zones of its hunting markers (none drawn: no hunting at all). */
    public static List<WorkZone> grounds(ServerLevel level, Settlement st) {
        List<WorkZone> out = new ArrayList<>();
        for (Settlement.SiteRecord rec : st.sitesOf(WorkSiteTypes.HUNT_ID)) {
            if (!level.isLoaded(rec.pos()) || !(level.getBlockEntity(rec.pos()) instanceof WorkSiteBlockEntity w)) continue;
            if (w.hasZone() && !w.zone().isEmpty()) out.add(w.zone());
        }
        return out;
    }

    private static boolean inGrounds(List<WorkZone> grounds, int x, int z) {
        for (WorkZone g : grounds) {
            int ix = g.cellX(x), iz = g.cellZ(z);
            if (g.inGrid(ix, iz) && g.get(WorkZone.SURFACE, ix, iz)) return true;
        }
        return false;
    }

    /** Wave W4: the spot is another town's land or quarter - a herder never hunts or walks there. */
    private static boolean foreign(ServerLevel level, Settlement st, int x, int z) {
        for (Settlement t : io.github.operagtx.hearthholm.settlement.SettlementService.manager(level).all()) {
            if (t != st && t.dimension.equals(level.dimension()) && t.inLand(x, z)) return true;
        }
        return false;
    }

    /** The nearest wild game animal the herder may take, or null: only inside the drawn hunting grounds, never on another town's land. */
    public static @Nullable Animal prey(ServerLevel level, SettlerEntity s, Settlement st) {
        List<WorkZone> grounds = grounds(level, st);
        if (grounds.isEmpty()) return null;
        List<AABB> pens = pens(level, st);
        Animal best = null;
        double bestD = Double.MAX_VALUE;
        for (WorkZone g : grounds) {
            AABB box = g.bounds(s.getY() - 24, s.getY() + 24);
            if (box == null) continue;
            for (Animal a : level.getEntitiesOfClass(Animal.class, box, a -> game(a, pens))) {
                if (!inGrounds(grounds, a.getBlockX(), a.getBlockZ()) || foreign(level, st, a.getBlockX(), a.getBlockZ())) continue;
                if (!io.github.operagtx.hearthholm.perf.Reservations.free(s, io.github.operagtx.hearthholm.perf.Reservations.Kind.ANIMAL,
                        io.github.operagtx.hearthholm.perf.Reservations.key(a))) continue;   // PERF2: another hunter's quarry
                double d = a.distanceToSqr(s);
                if (d < bestD) { bestD = d; best = a; }
            }
        }
        return best;
    }

    public static boolean huntable(ServerLevel level, Settlement town, Animal animal) {
        return game(animal, pens(level, town)) && inGrounds(grounds(level, town), animal.getBlockX(), animal.getBlockZ())
                && !foreign(level, town, animal.getBlockX(), animal.getBlockZ());
    }

    public static List<AABB> pens(ServerLevel level, Settlement st) {
        List<AABB> pens = new ArrayList<>();
        for (Settlement.SiteRecord rec : st.sitesOf(WorkSiteTypes.HERD_ID)) {
            if (!(level.getBlockEntity(rec.pos()) instanceof WorkSiteBlockEntity w)) continue;
            AABB b = w.hasZone() && !w.zone().isEmpty() ? w.zone().bounds(w.getBlockPos().getY() - 12, w.getBlockPos().getY() + 12) : null;
            pens.add(b != null ? b.inflate(2, 0, 2) : new AABB(w.getBlockPos()).inflate(18, 12, 18));
        }
        return pens;
    }

    private static boolean game(Animal a, List<AABB> pens) {
        if (!a.isAlive() || a.isBaby() || a.isInLove() || a.hasCustomName() || a.isLeashed() || a.isVehicle() || a.isPassenger()) return false;
        if (a instanceof net.minecraft.world.entity.TamableAnimal || a.entityTags().contains(io.github.operagtx.hearthholm.town.cosy.Pets.TAG)) return false;
        if (kind(a) == null) return false;
        for (AABB pen : pens) if (pen.contains(a.position())) return false;
        return true;
    }

    private static @Nullable String kind(Animal a) {
        for (String k : GAME) if (matchesType(a, k)) return k;
        return null;
    }

    public static void pickUpAround(SettlerEntity s) {
        boolean picked = false;
        for (ItemEntity e : s.level().getEntitiesOfClass(ItemEntity.class, s.getBoundingBox().inflate(PICKUP_REACH), ItemEntity::isAlive)) {
            if (e.getItem().isEmpty()) continue;
            ItemStack rest = s.inventory().addItem(e.getItem().copy());
            if (rest.isEmpty()) { e.discard(); picked = true; }
            else { e.setItem(rest); picked = true; }
        }
        if (picked) {
            s.level().playSound(null, s.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.3f, 1.4f);
        }
    }

    public static boolean matchesType(Animal animal, String type) {
        var et = animal.getType();
        return switch (type) {
            case "cow" -> et == EntityTypes.COW || et == EntityTypes.MOOSHROOM;
            case "sheep" -> et == EntityTypes.SHEEP;
            case "pig" -> et == EntityTypes.PIG;
            case "chicken" -> et == EntityTypes.CHICKEN;
            case "rabbit" -> et == EntityTypes.RABBIT;
            case "horse" -> et == EntityTypes.HORSE;
            case "donkey" -> et == EntityTypes.DONKEY || et == EntityTypes.MULE;
            case "llama" -> et == EntityTypes.LLAMA || et == EntityTypes.TRADER_LLAMA;
            case "goat" -> et == EntityTypes.GOAT;
            case "turtle" -> et == EntityTypes.TURTLE;
            case "fox" -> et == EntityTypes.FOX;
            case "panda" -> et == EntityTypes.PANDA;
            case "wolf" -> et == EntityTypes.WOLF;
            case "cat" -> et == EntityTypes.CAT || et == EntityTypes.OCELOT;
            case "strider" -> et == EntityTypes.STRIDER;
            case "hoglin" -> et == EntityTypes.HOGLIN;
            case "sniffer" -> et == EntityTypes.SNIFFER;
            case "armadillo" -> et == EntityTypes.ARMADILLO;
            case "frog" -> et == EntityTypes.FROG;
            case "camel" -> et == EntityTypes.CAMEL;
            case "axolotl" -> et == EntityTypes.AXOLOTL;
            default -> false;
        };
    }

    public static Predicate<ItemStack> feedFilter(String type) {
        return switch (type) {
            case "cow", "sheep", "goat" -> st -> st.is(Items.WHEAT);
            case "pig" -> st -> st.is(Items.CARROT) || st.is(Items.POTATO) || st.is(Items.BEETROOT);
            case "chicken" -> st -> st.is(Items.WHEAT_SEEDS) || st.is(Items.MELON_SEEDS) || st.is(Items.PUMPKIN_SEEDS) || st.is(Items.BEETROOT_SEEDS) || st.is(Items.TORCHFLOWER_SEEDS) || st.is(Items.PITCHER_POD);
            case "rabbit" -> st -> st.is(Items.CARROT) || st.is(Items.GOLDEN_CARROT) || st.is(Items.DANDELION);
            case "horse", "donkey" -> st -> st.is(Items.GOLDEN_APPLE) || st.is(Items.ENCHANTED_GOLDEN_APPLE) || st.is(Items.GOLDEN_CARROT);
            case "llama" -> st -> st.is(Items.HAY_BLOCK);
            case "turtle" -> st -> st.is(Items.SEAGRASS);
            case "fox" -> st -> st.is(Items.SWEET_BERRIES) || st.is(Items.GLOW_BERRIES);
            case "panda" -> st -> st.is(Items.BAMBOO);
            case "wolf" -> st -> st.is(Items.BEEF) || st.is(Items.COOKED_BEEF) || st.is(Items.PORKCHOP) || st.is(Items.COOKED_PORKCHOP) || st.is(Items.CHICKEN) || st.is(Items.COOKED_CHICKEN) || st.is(Items.MUTTON) || st.is(Items.COOKED_MUTTON) || st.is(Items.RABBIT) || st.is(Items.COOKED_RABBIT) || st.is(Items.ROTTEN_FLESH);
            case "cat" -> st -> st.is(Items.COD) || st.is(Items.SALMON);
            case "strider" -> st -> st.is(Items.WARPED_FUNGUS);
            case "hoglin" -> st -> st.is(Items.CRIMSON_FUNGUS);
            case "sniffer" -> st -> st.is(Items.TORCHFLOWER_SEEDS);
            case "armadillo" -> st -> st.is(Items.SPIDER_EYE);
            case "frog" -> st -> st.is(Items.SLIME_BALL);
            case "camel" -> st -> st.is(Items.CACTUS);
            case "axolotl" -> st -> st.is(Items.TROPICAL_FISH_BUCKET);
            default -> st -> false;
        };
    }

    /** Wave R3: are there wolves, cats or foxes in the pen (then meat and fish are feed worth keeping)? */
    private boolean carnivores;

    /** Wave R3: raw or cooked meat and fish - hunting loot, never kept as feed unless carnivores live in the pen. */
    public static boolean meat(ItemStack st) {
        return st.is(ItemTags.MEAT) || st.is(ItemTags.FISHES);
    }

    /** Wave R3: feed the herder keeps in his pockets instead of handing it in (meat only for a pen with carnivores). */
    private boolean keepsFeed(ItemStack st) {
        return isAnyFeed(st) && (carnivores || !meat(st));
    }

    public static boolean isAnyFeed(ItemStack st) {
        if (st.isEmpty()) return false;
        for (String animal : WorkSiteTypes.HERD_ANIMALS) {
            if (feedFilter(animal).test(st)) return true;
        }
        return false;
    }

    // ---- Tasks ---------------------------------------------------------------------------------

    /**
     * Shared approach helper for all herder animal tasks (shearing, culling, breeding).
     * Walks cleanly up to the outside of a closed pen fence within {@link #INTERACT_REACH} blocks
     * without ever opening vanilla fence gates or oscillating.
     */
    private static final class FenceApproach {
        private int repathCooldown;

        void stepToward(SettlerEntity s, Animal target, double speed) {
            if (--repathCooldown > 0 && !s.getNavigation().isDone()) return;
            repathCooldown = 16;
            double moveSpeed = speed * s.moveFactor();
            var approach = SmartRouting.findReachableApproach(s, target.position(), 5);
            if (approach != null) {
                s.getNavigation().moveTo(approach, moveSpeed);
            } else {
                s.getNavigation().moveTo(target, moveSpeed);
            }
        }
    }

    /** Shared helper: shears a sheep over closed pen fences and sweeps nearby wool drops. */
    public static Task shearOverFenceTask(Sheep target) {
        return new ShearTask(target);
    }

    private static class ShearTask implements Task {
        private final Sheep target;
        private final FenceApproach approach = new FenceApproach();
        private int ticks;

        public ShearTask(Sheep target) {
            this.target = target;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive() || !target.readyForShearing()) return Status.DONE;
            s.equipFromPockets(st -> st.is(Items.SHEARS));
            double distSq = s.distanceToSqr(target);
            if (distSq > INTERACT_REACH_SQR) {
                approach.stepToward(s, target, 0.55);
                return ++ticks > 600 ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(target, 30f, 30f);
            shearSheep(s, target);
            pickUpAround(s);
            return Status.DONE;
        }
    }

    /** Shared helper: shears {@code sheep} over fences and wears shears by 1 durability. */
    public static void shearSheep(SettlerEntity s, Sheep target) {
        s.swingArm(InteractionHand.MAIN_HAND);
        ServerLevel sl = (ServerLevel) s.level();
        try {
            var m = target.getClass().getMethod("shear", ServerLevel.class, SoundSource.class, ItemStack.class);
            m.invoke(target, sl, SoundSource.PLAYERS, s.getMainHandItem());
        } catch (Throwable t) {
            try {
                var m2 = target.getClass().getMethod("shear", SoundSource.class);
                m2.invoke(target, SoundSource.PLAYERS);
            } catch (Throwable t2) {
                target.setSheared(true);
                sl.playSound(null, target.blockPosition(), SoundEvents.SHEEP_SHEAR, SoundSource.PLAYERS, 1.0f, 1.0f);
            }
        }
        if (io.github.operagtx.hearthholm.skills.Perks.active(s,"herder_butcher")) s.store(new ItemStack(net.minecraft.world.level.block.Blocks.WOOL.pick(target.getColor())));
        ItemStack tool = s.getMainHandItem();
        if (tool.is(Items.SHEARS)) {
            tool.hurtAndBreak(1, s, EquipmentSlot.MAINHAND);
        }
        s.gainXp(2);
    }

    private static class CullTask implements Task {
        private final Animal target;
        private final FenceApproach approach = new FenceApproach();
        private int ticks;
        private int attackCooldown;

        private final boolean hunt;
        public CullTask(Animal target) { this(target,false); }
        public CullTask(Animal target, boolean hunt) {
            this.hunt = hunt;
            this.target = target;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive()) {
                if (!io.github.operagtx.hearthholm.skills.Hunting.finish(s,target,hunt)) pickUpAround(s);
                s.gainXp(3);
                return Status.DONE;
            }
            if (hunt) {
                // wave W4: game that fled out of the hunting grounds or onto another town's land is let go
                if ((ticks & 15) == 0 && s.settlement() != null && !huntable((ServerLevel) s.level(), s.settlement(), target)) return Status.FAILED;
                io.github.operagtx.hearthholm.skills.Hunting.track(s,target);
            }
            s.equipFromPockets(st -> st.is(ItemTags.SWORDS));
            double distSq = s.distanceToSqr(target);
            if (distSq > INTERACT_REACH_SQR) {
                approach.stepToward(s, target, 0.6);
                return ++ticks > 600 ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(target, 30f, 30f);
            if (--attackCooldown <= 0) {
                attackCooldown = 15;
                s.swingArm(InteractionHand.MAIN_HAND);
                s.doHurtTarget((ServerLevel) s.level(), target);
            }
            if (!target.isAlive()) {
                if (!io.github.operagtx.hearthholm.skills.Hunting.finish(s,target,hunt)) pickUpAround(s);
                s.gainXp(3);
                return Status.DONE;
            }
            return ++ticks > 600 ? Status.FAILED : Status.RUNNING;
        }
    }

    /**
     * Holds the species' favorite feed, lures nearby breedable animals toward the fence just like a
     * player holding food, approaches the outside of the pen, and feeds over closed fences up to 6 blocks away.
     */
    private static class BreedTask implements Task {
        private final Animal target;
        private final List<Animal> lureGroup;
        private final FenceApproach approach = new FenceApproach();
        private int ticks;

        public BreedTask(Animal target, List<Animal> lureGroup) {
            this.target = target;
            this.lureGroup = lureGroup;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive() || target.isInLove() || target.isBaby()) return Status.DONE;
            s.equipFromPockets(target::isFood);

            // Lure target & nearby breedable animals of the same species toward the fence while holding their food!
            if (target.isFood(s.getMainHandItem()) && ticks % 8 == 0) {
                for (Animal a : lureGroup) {
                    if (a.isAlive() && !a.isBaby() && !a.isInLove() && a.getAge() == 0 && a.distanceToSqr(s) <= 196.0) {
                        a.getLookControl().setLookAt(s, 30f, 30f);
                        a.getNavigation().moveTo(s, 1.15);
                    }
                }
            }

            double distSq = s.distanceToSqr(target);
            if (distSq > INTERACT_REACH_SQR) {
                approach.stepToward(s, target, 0.58);
                return ++ticks > 500 ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(target, 30f, 30f);

            // Wave N7: winter reduces breeding success to 50% (without wasting feed)
            if (s.level() instanceof ServerLevel sl && Seasons.season(sl) == Seasons.Season.WINTER
                    && s.getRandom().nextInt(100) >= Balance.WINTER_HERD_BREED_PERCENT) {
                return Status.DONE;
            }

            // Strict check: consume an item that the animal ACTUALLY eats in classic Minecraft
            ItemStack hand = s.getMainHandItem();
            ItemStack eaten = ItemStack.EMPTY;
            if (target.isFood(hand)) {
                eaten = hand.split(1);
                if (hand.isEmpty()) s.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            } else {
                eaten = s.takeFirst(target::isFood, 1);
            }

            // If no valid food for this animal was consumed, do NOT trigger love/breeding!
            if (eaten.isEmpty() || !target.isFood(eaten)) {
                return Status.FAILED;
            }

            s.swingArm(InteractionHand.MAIN_HAND);
            target.setInLove(null);
            target.level().broadcastEntityEvent(target, (byte) 18);
            target.playSound(SoundEvents.GENERIC_EAT.value(), 1.0f, 1.0f);
            s.gainXp(2);
            return Status.DONE;
        }
    }
}
