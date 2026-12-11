package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.ConstructionScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock;
import io.github.operagtx.hearthholm.expedition.ExpeditionRewards;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.RoomScanner;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.social.Families;
import io.github.operagtx.hearthholm.town.BuildingBonuses;
import io.github.operagtx.hearthholm.world.Seasons;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlock;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave N5: the 13 new village buildings and their bonuses (HH_FAST_N5=1).
 * (1) static: every id parses, the 17 old indexes did not move, tiers, rare plans (locked at tier 2, unlocked by the scroll list), survival-friendly palette
 * (no Silk-Touch-only blocks, no fence gates, wooden doors, no lantern under a top slab or in the air), size and cost;
 * (2) the builder settler builds the woodshed from a construction stake end to end;
 * (3) functional: every building pasted near the town: its room is a real room, the workstation / furnace / bed / cradle signature is found, workshops
 *     and markers register as the builder would, bonuses: chapel thought at dusk, school credit and growth, bathhouse thought, library XP, greenhouse shelter;
 * (4) a far showcase of all 13 with screenshots from the front, from above and from inside ({@code hh_n5_*.png}).
 */
final class WaveN5Test {
    private static final List<String> FAILS = new ArrayList<>();
    private static final List<String> OLD = List.of("small_house", "family_house", "warehouse", "town_hall", "workshop", "watchtower", "palisade_segment", "barracks",
            "tavern", "market_stall", "farmhouse", "wall_section", "cottage", "townhouse", "fisher_hut", "l_house", "bee_farm");
    private static final List<String> NEW = List.of("woodshed", "bakery", "smithy", "carpenter_shop", "herbalist_hut", "greenhouse", "mason_yard", "stable",
            "chapel", "school", "bathhouse", "library", "manor");
    private static final Map<String, Integer> TIER = Map.ofEntries(Map.entry("woodshed", 0), Map.entry("bakery", 1), Map.entry("smithy", 1),
            Map.entry("carpenter_shop", 1), Map.entry("herbalist_hut", 1), Map.entry("greenhouse", 2), Map.entry("mason_yard", 2), Map.entry("stable", 2),
            Map.entry("chapel", 2), Map.entry("school", 2), Map.entry("bathhouse", 3), Map.entry("library", 3), Map.entry("manor", 3));
    private static final List<String> RARE = List.of("bathhouse", "library", "manor");
    private static final Set<Block> SILK_ONLY = Set.of(Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE,
            Blocks.FARMLAND, Blocks.DIRT_PATH, Blocks.BEDROCK, Blocks.SPAWNER);

    private WaveN5Test() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N5 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static int bpIndex(String name) {
        return BlueprintLibrary.ids().indexOf(Hearthholm.id(name));
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
    }

    private record Built(Blueprint bp, BlockPos stake, int ok, int total, String firstMiss) {}

    /** Pastes a blueprint like the builder: clear pass, place pass with chest joining and neighbour reshaping; registers workshops and markers. */
    private static Built paste(ServerLevel l, String name, BlockPos stake, boolean register) {
        Blueprint bp = BlueprintLibrary.get(Hearthholm.id(name));
        if (bp == null) throw new AssertionError("blueprint missing: " + name);
        var ops = bp.ops(stake, Direction.SOUTH);
        for (var op : ops) {
            if (op.clear()) { l.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2); continue; }
            BlockState state = PlaceBlock.joinChest(l, op.pos(), op.state());
            l.setBlock(op.pos(), state, 3);
            if (op.companionPos() != null) l.setBlock(op.companionPos(), op.companionState(), 3);
            PlaceBlock.reshapeAround(l, op.pos());
            if (register) {
                Block b = state.getBlock();
                if (b instanceof WorkSiteBlock) SettlementService.onWorkSitePlaced(l, op.pos(), null);
                else if (b instanceof io.github.operagtx.hearthholm.block.WorkshopBlock) SettlementService.onWorkshopPlaced(l, op.pos(), null);
            }
        }
        int ok = 0, total = 0;
        String miss = "";
        for (var op : ops) {
            if (op.clear() || op.state().isAir()) continue;
            total++;
            BlockState now = l.getBlockState(op.pos());
            if (now.getBlock() == op.state().getBlock()) ok++;
            else if (miss.isEmpty()) miss = op.pos().toShortString() + " wanted " + op.state().getBlock().getDescriptionId() + " got " + now.getBlock().getDescriptionId();
        }
        return new Built(bp, stake, ok, total, miss);
    }

    /** Removes everything a blueprint's box covers (functional checks reuse one spot). */
    private static void erase(ServerLevel l, Blueprint bp, BlockPos stake) {
        for (var op : bp.ops(stake, Direction.SOUTH)) if (!op.clear()) l.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2);
        for (var op : bp.ops(stake, Direction.SOUTH)) if (op.clear()) l.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2);
    }

    private static void flatten(ServerLevel l, BlockPos a, BlockPos b) {
        for (int x = a.getX(); x <= b.getX(); x++)
            for (int z = a.getZ(); z <= b.getZ(); z++) {
                for (int dy = 0; dy <= 18; dy++) l.setBlock(new BlockPos(x, O.getY() + dy, z), Blocks.AIR.defaultBlockState(), 2);
                l.setBlock(new BlockPos(x, O.getY() - 1, z), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                for (int dy = 2; dy <= 4; dy++) l.setBlock(new BlockPos(x, O.getY() - dy, z), Blocks.DIRT.defaultBlockState(), 2);
            }
    }

    private static Settlement town(MinecraftServer s) {
        return SettlementManager.get(s).all().iterator().next();
    }

    /** The author-frame cells of a block type, as world positions. */
    private static List<BlockPos> find(Blueprint bp, BlockPos stake, Block block) {
        List<BlockPos> out = new ArrayList<>();
        for (int y = 0; y < bp.height(); y++)
            for (int z = 0; z < bp.depth(); z++)
                for (int x = 0; x < bp.width(); x++) {
                    BlockState s = bp.at(x, y, z);
                    if (s != null && s.getBlock() == block) out.add(bp.toWorld(stake, Direction.SOUTH, x, y, z));
                }
        return out;
    }

    private static SettlerEntity spawn(ServerLevel l, Settlement st, BlockPos at, boolean female, int seed) {
        SettlerProfile profile = SettlerProfile.random(RandomSource.create(5000 + seed), female);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.MOB_SUMMONED);
        e.setup(profile, st.id);
        e.markArrived();
        e.setNoAi(true);
        e.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        st.residents.add(rec);
        return e;
    }

    // ================================================================ 1. static checks
    private static void staticChecks() {
        var ids = BlueprintLibrary.ids();
        check(ids.size() == OLD.size() + NEW.size(), "expected " + (OLD.size() + NEW.size()) + " blueprints, got " + ids.size());
        for (int i = 0; i < OLD.size(); i++) check(ids.get(i).getPath().equals(OLD.get(i)), "index " + i + " moved: " + ids.get(i));
        for (int i = 0; i < NEW.size(); i++) check(ids.size() > OLD.size() + i && ids.get(OLD.size() + i).getPath().equals(NEW.get(i)), "new plan " + NEW.get(i) + " is not appended in order");
        var lang = net.minecraft.locale.Language.getInstance();
        StringBuilder rep = new StringBuilder();
        int totalBlocks = 0;
        for (String n : NEW) {
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id(n));
            if (bp == null) { fail("blueprint " + n + " does not parse"); continue; }
            check(BlueprintLibrary.requiredTier(bp.id()) == TIER.get(n), n + " tier " + BlueprintLibrary.requiredTier(bp.id()) + " != " + TIER.get(n));
            check(bp.width() <= 13 && bp.depth() <= 11, n + " footprint " + bp.width() + "x" + bp.depth() + " exceeds 13x11");
            check(bp.height() <= 12, n + " height " + bp.height());
            check(lang.has(bp.labelKey()) && lang.has(bp.labelKey() + ".desc"), n + " has no name/description string");
            int n_blocks = 0;
            for (int y = 0; y < bp.height(); y++)
                for (int z = 0; z < bp.depth(); z++)
                    for (int x = 0; x < bp.width(); x++) {
                        BlockState s = bp.at(x, y, z);
                        if (s == null || s.isAir()) continue;
                        n_blocks++;
                        Block b = s.getBlock();
                        if (SILK_ONLY.contains(b)) fail(n + " uses the Silk-Touch-only block " + b.getDescriptionId() + " at " + x + "," + y + "," + z);
                        if (b instanceof FenceGateBlock) fail(n + " has a fence gate at " + x + "," + y + "," + z);
                        if (b instanceof DoorBlock && !s.is(BlockTags.WOODEN_DOORS)) fail(n + " has a non-wooden door at " + x + "," + y + "," + z);
                        if (b instanceof LanternBlock && s.getValue(LanternBlock.HANGING)) {
                            BlockState above = y + 1 < bp.height() ? bp.at(x, y + 1, z) : null;
                            if (above == null || above.isAir()) fail(n + " lantern hangs in the air at " + x + "," + y + "," + z);
                            else if (above.getBlock() instanceof SlabBlock && above.getValue(SlabBlock.TYPE) == SlabType.TOP) fail(n + " lantern under a top slab at " + x + "," + y + "," + z);
                        }
                    }
            totalBlocks += n_blocks;
            rep.append(n).append("=").append(bp.width()).append("x").append(bp.depth()).append("x").append(bp.height()).append("/").append(n_blocks).append(" ");
            boolean hasDoor = false;
            for (int y = 0; y < bp.height() && !hasDoor; y++)
                for (int z = 0; z < bp.depth() && !hasDoor; z++)
                    for (int x = 0; x < bp.width(); x++) { BlockState s = bp.at(x, y, z); if (s != null && s.getBlock() instanceof DoorBlock) { hasDoor = true; break; } }
            if (!n.equals("woodshed")) check(hasDoor, n + " has no door");
            // materials: only things a survival player can get (every item of the list is a real item, flowers collapse into "any flower")
            for (Blueprint.Material m : bp.materialList()) {
                if (Blueprint.isSmallFlower(m.icon()) && m.anyKey() == null) fail(n + " lists a specific flower instead of 'any flower': " + m.icon());
            }
        }
        log("N5 sizes (WxDxH/blocks): " + rep + " total=" + totalBlocks);

        // ---- tiers (wave S1): the rare plans are scroll-only: no tier opens them (not even the town or the city), only the scroll / chapter II reward / story finale (civic.unlocked)
        for (String r : RARE) {
            var id = Hearthholm.id(r);
            check(BlueprintLibrary.isScrollOnly(id), r + " must be scroll-only");
            check(!BlueprintLibrary.isUnlocked(id, 2, List.of()), r + " must be locked at tier 2");
            check(!BlueprintLibrary.isUnlocked(id, 3, List.of()), r + " must stay locked at tier 3 (town): only a scroll opens it");
            check(!BlueprintLibrary.isUnlocked(id, 4, List.of()), r + " must stay locked at tier 4 (city)");
            check(BlueprintLibrary.isUnlocked(id, 2, List.of(r)), r + " must be open after the scroll (civic.unlocked)");
            check(!BlueprintLibrary.unlockedAt(3).contains(r), r + " must not be listed as an unlock of the town tier");
        }
        check(new HashSet<>(ExpeditionRewards.RARE_BLUEPRINT_IDS).equals(new HashSet<>(RARE)), "RARE_BLUEPRINT_IDS = " + ExpeditionRewards.RARE_BLUEPRINT_IDS);
        for (String n : NEW) if (!RARE.contains(n)) check(BlueprintLibrary.isUnlocked(Hearthholm.id(n), TIER.get(n), List.of()), n + " must be open at its tier");
    }

    // ================================================================ 2. the scroll reward on a fresh settlement
    private static void scrollChecks(MinecraftServer server) {
        ServerLevel l = server.overworld();
        Settlement fresh = SettlementManager.get(server).create(UUID.randomUUID(), "N5Scroll", l.dimension(), O.offset(200, 0, 200));
        int scrolls = 0;
        Set<String> got = new HashSet<>();
        for (int i = 0; i < 12; i++) {
            var r = ExpeditionRewards.rollBonus(fresh, 3, RandomSource.create(900 + i));
            if (r.unlockedBlueprintId() != null) { scrolls++; got.add(r.unlockedBlueprintId()); }
        }
        check(scrolls == 12 && RARE.containsAll(got), "a camp settlement must roll rare plan scrolls, got " + scrolls + " " + got);
        fresh.civic.unlocked.addAll(RARE);
        var after = ExpeditionRewards.rollBonus(fresh, 3, RandomSource.create(77));
        check(after.unlockedBlueprintId() == null && after.bonusMarks() > 0, "all rare plans open: the reward is marks, got " + after);
        log("N5 scroll: 12 rolls on a camp = " + scrolls + " scrolls " + got + "; all open = " + after.bonusMarks() + " marks");
        SettlementManager.get(server).remove(fresh.id);
    }

    // ================================================================ run
    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 5000");

        // ---- 1. static + scroll
        sp.getServer().runOnServer(s -> {
            staticChecks();
            scrollChecks(s);
        });

        boolean showcaseOnly = System.getenv("HH_N5_SHOWCASE_ONLY") != null;

        // ---- 2. the builder builds the woodshed from a stake
        if (!showcaseOnly) {
            builderWoodshed(ctx, sp);
            functional(ctx, sp);
            constructionList(ctx, sp, "en_us", "hh_n5_construction_list_en");
            constructionList(ctx, sp, "ru_ru", "hh_n5_construction_list_ru");
            TestKit.setLang(ctx, "en_us");
        }
        showcase(ctx, sp);

        log("N5 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveN5Test failed: " + FAILS);
    }

    // ---------------------------------------------------------------- the builder settler builds a woodshed
    private static void builderWoodshed(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        AtomicBoolean finished = new AtomicBoolean();
        AtomicInteger lastProgress = new AtomicInteger(), total = new AtomicInteger(), lastLogged = new AtomicInteger(-1);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            topUp(s, 3);
            Settlement st = town(s);
            st.alarm = false;
            p.teleportTo(l, STAKE.getX() - 8.5, STAKE.getY() + 5, STAKE.getZ() - 6.5, Set.of(), -45f, 30f, false);
            p.getAbilities().mayfly = true; p.getAbilities().flying = true; p.onUpdateAbilities();
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("woodshed"));
            if (!(l.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity)) {
                l.setBlock(STAKE, ModBlocks.CONSTRUCTION_STAKE.defaultBlockState().setValue(WorkSiteBlock.FACING, Direction.SOUTH), 3);
                SettlementService.onWorkSitePlaced(l, STAKE, p);
            }
            WorkSiteBlockEntity w = (WorkSiteBlockEntity) l.getBlockEntity(STAKE);
            w.setOption("blueprint", bpIndex("woodshed"));
            w.setOption("build", 1);
            total.set(bp.ops(STAKE, w.facing()).size());
            stockBlueprint(l, bp, st.storagePositions().toArray(new BlockPos[0]));
            SettlerEntity builder = null;
            for (SettlerEntity e : settlers(s)) if (e.professionId().getPath().equals("builder")) builder = e;
            if (builder == null) { builder = settlers(s).getFirst(); builder.setProfession(Professions.BUILDER); }
            builder.setNoAi(false);
            builder.teleportTo(STAKE.getX() + 0.5, STAKE.getY(), STAKE.getZ() - 1.5);
            log("N5 builder armed: " + builder.getName().getString() + " blueprint=woodshed ops=" + total.get() + " storage=" + st.storagePositions().size() + " tier=" + st.tier().key());
        });
        for (int round = 0; round < 60 && !finished.get(); round++) {
            ctx.waitTicks(100);
            sp.getServer().runCommand("time set 5000");
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                if (l.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity w) {
                    lastProgress.set(w.progress());
                    if (lastProgress.get() == lastLogged.get() && w.workerId() != null && l.getEntity(w.workerId()) instanceof SettlerEntity b)
                        log("N5 builder status " + b.status().getString() + " progress=" + w.progress() + " pos=" + b.blockPosition().toShortString());
                    lastLogged.set(lastProgress.get());
                    if (!w.flag("build")) finished.set(true);
                } else finished.set(true);
            });
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Blueprint bp = BlueprintLibrary.get(Hearthholm.id("woodshed"));
            int ok = 0, n = 0;
            for (var op : bp.ops(STAKE, Direction.SOUTH)) {
                if (op.clear() || op.state().isAir()) continue;
                n++;
                if (l.getBlockState(op.pos()).getBlock() == op.state().getBlock()) ok++;
                else log("N5 builder mismatch at " + op.pos().toShortString() + " want " + op.state().getBlock() + " got " + l.getBlockState(op.pos()).getBlock());
            }
            log("N5 builder finished the woodshed: finished=" + finished.get() + " progress=" + lastProgress.get() + "/" + total.get() + " blocksOk=" + ok + "/" + n);
            if (!finished.get() || ok < n * 0.97) fail("builder did not finish the woodshed: finished=" + finished.get() + " ok=" + ok + "/" + n + " progress=" + lastProgress.get());
            BlockPos c = bp.toWorld(STAKE, Direction.SOUTH, bp.width() / 2, 2, bp.depth() / 2);
            look(player(s), c.getX() + 9.0, c.getY() + 5.0, c.getZ() - 9.0, c.getX() + 0.5, c.getY() + 1.0, c.getZ() + 0.5);
        });
        ctx.setScreen(() -> null);
        ctx.waitTicks(20);
        sp.getConnection().waitForChunksRender();
        ctx.takeScreenshot("hh_n5_builder_woodshed");
    }

    // ---------------------------------------------------------------- functional checks next to the town
    private static void functional(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final BlockPos[] area = new BlockPos[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.addRenown(4000);
            area[0] = O.offset(10, 0, 30);
            player(s).teleportTo(l, area[0].getX() + 30.5, area[0].getY() + 12, area[0].getZ() + 20.5, Set.of(), 0f, 30f, false);
        });
        ctx.waitTicks(40);
        sp.getConnection().waitForChunksRender();
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            flatten(l, area[0].offset(-4, 0, -4), area[0].offset(96, 0, 80));
            Settlement st = town(s);
            check(st.radius() >= 88, "the settlement must be a town or bigger for the functional area, radius=" + st.radius() + " tier=" + st.tier().key());
        });
        ctx.waitTicks(10);

        // chapel, school, bathhouse, library in a row; the rest below
        final String[] row0 = {"chapel", "school", "bathhouse", "library", "greenhouse"};
        final String[] row1 = {"bakery", "smithy", "carpenter_shop", "herbalist_hut", "mason_yard"};
        final String[] row2 = {"stable", "manor", "woodshed"};
        final Map<String, BlockPos> stakes = new LinkedHashMap<>();
        for (int i = 0; i < row0.length; i++) stakes.put(row0[i], area[0].offset(8 + i * 16, 0, 4));
        for (int i = 0; i < row1.length; i++) stakes.put(row1[i], area[0].offset(8 + i * 16, 0, 24));
        for (int i = 0; i < row2.length; i++) stakes.put(row2[i], area[0].offset(8 + i * 16, 0, 44));

        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            for (var e : stakes.entrySet()) {
                Built b = paste(l, e.getKey(), e.getValue(), true);
                log("N5 pasted " + e.getKey() + " " + b.ok() + "/" + b.total() + (b.firstMiss().isEmpty() ? "" : " first miss: " + b.firstMiss()));
                check(b.ok() >= b.total() * 0.98, e.getKey() + ": " + b.ok() + "/" + b.total() + " blocks survived, e.g. " + b.firstMiss());
            }
            st.rescan(l);
            // ---- workshops are valid buildings with the right role and the furnace flag where needed
            Map<String, Workshop> shops = Map.of("bakery", Workshop.KITCHEN, "smithy", Workshop.SMITHY, "carpenter_shop", Workshop.CARPENTRY,
                    "herbalist_hut", Workshop.HERBALISM, "mason_yard", Workshop.MASONRY);
            for (var e : shops.entrySet()) {
                Blueprint bp = BlueprintLibrary.get(Hearthholm.id(e.getKey()));
                BuildingRecord found = null;
                for (BuildingRecord rec : st.buildings) {
                    for (BlockPos station : rec.stations()) {
                        if (find(bp, stakes.get(e.getKey()), ModBlocks.SMITH_ANVIL).contains(station) || find(bp, stakes.get(e.getKey()), ModBlocks.COOK_STOVE).contains(station)
                                || find(bp, stakes.get(e.getKey()), ModBlocks.CARPENTER_BENCH).contains(station) || find(bp, stakes.get(e.getKey()), ModBlocks.HERBALIST_TABLE).contains(station)
                                || find(bp, stakes.get(e.getKey()), ModBlocks.MASON_TABLE).contains(station)) found = rec;
                    }
                }
                check(found != null, e.getKey() + ": no building record with its workstation");
                if (found == null) continue;
                check(found.is(e.getValue().role()), e.getKey() + ": role " + found.roles() + " lacks " + e.getValue().key());
                check(found.valid(), e.getKey() + ": building problem '" + found.problem() + "'");
                if (e.getValue() == Workshop.SMITHY || e.getValue() == Workshop.MASONRY) check(found.has(BuildingRecord.FURNACE), e.getKey() + ": no furnace in the room");
                log("N5 " + e.getKey() + " is a valid " + e.getValue().key() + " building: roles=" + found.roles() + " features=" + found.features() + " size=" + found.size());
            }
            // ---- the manor: four beds in one housing room
            Blueprint manor = BlueprintLibrary.get(Hearthholm.id("manor"));
            BlockPos manorSeed = manor.toWorld(stakes.get("manor"), Direction.SOUTH, 5, 1, 2);
            RoomScanner.Room mr = RoomScanner.scan(l, manorSeed);
            check(mr.enclosed() && mr.beds().size() == 4, "manor: enclosed=" + mr.enclosed() + " beds=" + mr.beds().size() + " (want 4) problem=" + mr.problem());
            BuildingRecord house = null;
            for (BuildingRecord rec : st.buildings) if (rec.is(BuildingRecord.HOUSING) && rec.beds().containsAll(mr.beds()) && !mr.beds().isEmpty()) house = rec;
            check(house != null && house.valid() && house.beds().size() == 4, "manor is not a valid 4-bed house in the settlement");
            log("N5 manor: beds=" + mr.beds().size() + " comfort=" + (house == null ? -1 : house.comfort()) + " room=" + mr.interior().size() + " cells");
            // ---- school: two cradles in a housing room (nursery)
            Blueprint school = BlueprintLibrary.get(Hearthholm.id("school"));
            RoomScanner.Room sr = RoomScanner.scan(l, school.toWorld(stakes.get("school"), Direction.SOUTH, 5, 1, 2));
            check(sr.enclosed() && sr.cradles().size() == 2, "school room: enclosed=" + sr.enclosed() + " cradles=" + sr.cradles().size());
            // ---- stable and greenhouse markers are registered work sites
            check(st.sites.stream().anyMatch(sr2 -> sr2.type().equals(io.github.operagtx.hearthholm.worksite.WorkSiteTypes.HERD_ID)), "the stable's herd marker is not a settlement site");
            check(st.sites.stream().anyMatch(sr2 -> sr2.type().equals(io.github.operagtx.hearthholm.worksite.WorkSiteTypes.FARM_ID)), "the greenhouse's farm marker is not a settlement site");
            // ---- greenhouse: every planter cell is sheltered; open field next to it is not
            Blueprint gh = BlueprintLibrary.get(Hearthholm.id("greenhouse"));
            int dirt = 0, sheltered = 0;
            for (int y = 0; y < gh.height(); y++) for (int z = 0; z < gh.depth(); z++) for (int x = 0; x < gh.width(); x++) {
                BlockState gs = gh.at(x, y, z);
                if (gs != null && gs.is(Blocks.DIRT)) {
                    dirt++;
                    BlockPos pos = gh.toWorld(stakes.get("greenhouse"), Direction.SOUTH, x, y, z);
                    if (Seasons.isSheltered(l, pos.above())) sheltered++;
                }
            }
            check(dirt >= 12 && sheltered == dirt, "greenhouse: " + sheltered + "/" + dirt + " planter cells are sheltered");
            BlockPos open = stakes.get("greenhouse").offset(-9, 0, 6);
            check(!Seasons.isSheltered(l, open.above()), "open ground next to the greenhouse must not be sheltered");
            log("N5 greenhouse: " + sheltered + "/" + dirt + " planter cells sheltered");
        });
        // winter growth percent: the glass roof gives 50, the open field 0
        sp.getServer().runCommand("time set 532000");
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Blueprint gh = BlueprintLibrary.get(Hearthholm.id("greenhouse"));
            BlockPos inside = gh.toWorld(stakes.get("greenhouse"), Direction.SOUTH, 3, 1, 3);
            BlockPos outside = stakes.get("greenhouse").offset(-9, 1, 6);
            int in = Seasons.cropGrowthPercent(l, inside), out = Seasons.cropGrowthPercent(l, outside);
            log("N5 winter growth: greenhouse " + in + "% open field " + out + "% (season " + Seasons.season(l) + ")");
            check(Seasons.season(l) == Seasons.Season.WINTER, "time 532000 must be winter");
            check(in == Balance.SEASON_GREENHOUSE_WINTER_PERCENT && out == 0, "winter growth: greenhouse " + in + " open " + out);
        });
        sp.getServer().runCommand("time set " + (30L * 24000 + 11500));   // day 30, dusk

        // ---- bonuses
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            var found = BuildingBonuses.refresh(l, st);
            log("N5 bonus buildings found: " + found);
            for (String k : List.of(BuildingBonuses.CHAPEL, BuildingBonuses.SCHOOL, BuildingBonuses.BATHHOUSE, BuildingBonuses.LIBRARY))
                check(found.getOrDefault(k, List.of()).size() == 1, "expected exactly one " + k + ", found " + found.getOrDefault(k, List.of()));
            check(found.keySet().equals(Set.of(BuildingBonuses.CHAPEL, BuildingBonuses.SCHOOL, BuildingBonuses.BATHHOUSE, BuildingBonuses.LIBRARY, BuildingBonuses.WOODSHED)),
                    "no other building may count as a bonus building: " + found.keySet());
            // the anchors lie inside their buildings
            Blueprint chapel = BlueprintLibrary.get(Hearthholm.id("chapel"));
            BlockPos stone = chapel.toWorld(stakes.get("chapel"), Direction.SOUTH, 4, 1, 8);
            check(found.get(BuildingBonuses.CHAPEL).contains(stone), "chapel anchor is not the memorial stone: " + found.get(BuildingBonuses.CHAPEL) + " vs " + stone);

            // chapel: dusk -> prayed once; far away / wrong time -> nothing
            SettlerEntity near = spawn(l, st, stone.offset(0, 0, -3), false, 1);
            near.setFamily(FamilyData.adult(SettlementService.day(l)));
            SettlerEntity far = spawn(l, st, stone.offset(0, 0, -30), true, 2);
            far.setFamily(FamilyData.adult(SettlementService.day(l)));
            BuildingBonuses.applyEffects(l, st, found);
            check(near.hasThought("prayed"), "a resident in the chapel at dusk must pray");
            check(!far.hasThought("prayed"), "a resident far from the chapel must not pray");
            var t = near.thoughts().stream().filter(x -> x.id().equals("prayed")).findFirst().orElse(null);
            check(t != null && t.value() == Balance.MOOD_PRAYED, "prayed mood value " + (t == null ? "missing" : t.value()));
            long expiry = t == null ? 0 : t.expiry();
            BuildingBonuses.applyEffects(l, st, found);
            var t2 = near.thoughts().stream().filter(x -> x.id().equals("prayed")).findFirst().orElse(null);
            check(t2 != null && t2.expiry() == expiry, "the prayer is applied once a day (thought must not be refreshed)");
            near.removeThought("prayed");
            log("N5 chapel: near prayed=" + near.hasThought("prayed") + " (value " + Balance.MOOD_PRAYED + ") far=" + far.hasThought("prayed"));
            near.discard();
            far.discard();
        });
        sp.getServer().runCommand("time set " + (30L * 24000 + 5000));   // noon: no prayer
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            var found = BuildingBonuses.found(st);
            Blueprint chapel = BlueprintLibrary.get(Hearthholm.id("chapel"));
            BlockPos stone = chapel.toWorld(stakes.get("chapel"), Direction.SOUTH, 4, 1, 8);
            SettlerEntity noon = spawn(l, st, stone.offset(0, 0, -3), false, 3);
            BuildingBonuses.applyEffects(l, st, found);
            check(!noon.hasThought("prayed"), "no prayer at noon");
            noon.discard();

            // bathhouse: a resident at the pool gets "clean"; one at the smithy does not
            Blueprint bath = BlueprintLibrary.get(Hearthholm.id("bathhouse"));
            BlockPos pool = bath.toWorld(stakes.get("bathhouse"), Direction.SOUTH, 6, 1, 5);
            SettlerEntity bather = spawn(l, st, pool.offset(0, 0, -2), true, 4);
            SettlerEntity dry = spawn(l, st, stakes.get("smithy").offset(0, 1, 6), false, 5);
            BuildingBonuses.applyEffects(l, st, found);
            check(bather.hasThought("clean"), "a resident in the bathhouse must feel clean");
            check(!dry.hasThought("clean"), "a resident elsewhere must not");
            var ct = bather.thoughts().stream().filter(x -> x.id().equals("clean")).findFirst().orElse(null);
            check(ct != null && ct.value() == Balance.MOOD_CLEAN, "clean mood value " + (ct == null ? "missing" : ct.value()));
            log("N5 bathhouse: bather clean=" + bather.hasThought("clean") + " other=" + dry.hasThought("clean"));
            bather.discard();
            dry.discard();

        });
        sp.getServer().runCommand("time set " + (30L * 24000 + 3000));   // school hours
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            var found = BuildingBonuses.found(st);
            long day = SettlementService.day(l);
            Blueprint school = BlueprintLibrary.get(Hearthholm.id("school"));
            BlockPos lectern = school.toWorld(stakes.get("school"), Direction.SOUTH, 5, 1, 5);
            check(found.get(BuildingBonuses.SCHOOL).contains(lectern), "school anchor must be the lectern " + lectern + ", got " + found.get(BuildingBonuses.SCHOOL));
            FamilyData kid = new FamilyData(null, List.of(), List.of(), day - 9, FamilyData.STAGE_CHILD, day - 9, null, -1L, false);
            SettlerEntity pupil = spawn(l, st, lectern.offset(0, 0, -2), false, 6);
            SettlerEntity truant = spawn(l, st, stakes.get("smithy").offset(0, 1, 6), true, 7);
            for (SettlerEntity c : List.of(pupil, truant)) {
                c.setFamily(kid);
                st.resident(c.getUUID()).family = kid;
            }
            SettlerEntity elder = spawn(l, st, lectern.offset(-1, 0, -2), false, 8);
            elder.setFamily(kid.withStage(FamilyData.STAGE_ELDER, day - 1));
            for (int i = 0; i < Balance.SCHOOL_MIN_SECONDS + 5; i++) BuildingBonuses.applyEffects(l, st, found);
            check(BuildingBonuses.schoolSecondsToday(pupil.getUUID()) >= Balance.SCHOOL_MIN_SECONDS, "pupil seconds = " + BuildingBonuses.schoolSecondsToday(pupil.getUUID()));
            check(BuildingBonuses.schoolSecondsToday(truant.getUUID()) == 0, "a child outside the school collects no school seconds");
            check(elder.isMentoring(), "an elder who teaches in the school counts as a mentor (mentor state)");
            check(elder.hasThought("mentoring") && pupil.hasThought("mentored"), "mentoring/mentored thoughts in the school");
            for (int d = 0; d < 5; d++) {   // five school days (the transient seconds are re-collected before every day is closed)
                if (d > 0) for (int i = 0; i < Balance.SCHOOL_MIN_SECONDS; i++) BuildingBonuses.applyEffects(l, st, found);
                BuildingBonuses.closeSchoolDay(st, pupil.getUUID());
                BuildingBonuses.closeSchoolDay(st, truant.getUUID());
            }
            double bonus = BuildingBonuses.schoolBonusDays(st, pupil.getUUID());
            double expected = 5 * (Balance.SCHOOL_GROWTH_PERCENT + Balance.SCHOOL_ELDER_EXTRA_PERCENT) / 100.0;
            check(Math.abs(bonus - expected) < 1e-9, "school credit " + bonus + " days, expected " + expected);
            check(BuildingBonuses.schoolBonusDays(st, truant.getUUID()) == 0, "truant credit must be 0");
            Families.tickDailyGrowth(l, st, day);   // both children are 9 days old: only the pupil (9 + credit >= 10) grows up
            check(!pupil.isChild(), "the school pupil must have grown up (age 9 + credit " + bonus + ")");
            check(truant.isChild(), "the child without school must still be a child at age 9");
            check(!st.stats.containsKey("school_" + pupil.getUUID()), "the credit is spent when the child grows up");
            log("N5 school: credit after 5 days = " + bonus + " days; age 9 pupil adult=" + !pupil.isChild() + " truant child=" + truant.isChild() + " elder mentoring=" + elder.isMentoring());
            for (SettlerEntity c : List.of(pupil, truant, elder)) c.discard();

            // library: +10% profession XP for a resident whose bed is within 24 blocks
            Blueprint lib = BlueprintLibrary.get(Hearthholm.id("library"));
            BlockPos libAnchor = found.get(BuildingBonuses.LIBRARY).getFirst();
            SettlerEntity scholar = spawn(l, st, libAnchor, true, 9);
            SettlerEntity farmer = spawn(l, st, libAnchor, false, 10);
            for (SettlerEntity e : List.of(scholar, farmer)) {
                e.setFamily(FamilyData.adult(day));
                e.setProfession(Professions.MINER);
            }
            st.resident(scholar.getUUID()).bed = libAnchor.offset(10, 0, 3);
            st.resident(farmer.getUUID()).bed = libAnchor.offset(60, 0, 3);
            int s0 = scholar.xp(Professions.MINER.id()), f0 = farmer.xp(Professions.MINER.id());
            for (int i = 0; i < 10; i++) { scholar.grantExpeditionXp(10); farmer.grantExpeditionXp(10); }
            int ds = scholar.xp(Professions.MINER.id()) - s0, df = farmer.xp(Professions.MINER.id()) - f0;
            check(df == 100, "no library nearby: 100 XP expected, got " + df);
            check(ds == 100 + 100 * Balance.LIBRARY_XP_PERCENT / 100, "library nearby: " + (100 + Balance.LIBRARY_XP_PERCENT) + " XP expected, got " + ds);
            log("N5 library: XP with a library near the bed +" + ds + ", without +" + df + " (anchor " + libAnchor.toShortString() + ")");
            scholar.discard();
            farmer.discard();
        });

        // ---- woodshed: its chests are the settlement's fuel store, a carpenter's chest in a room is not
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            var found = BuildingBonuses.found(st);
            Blueprint shed = BlueprintLibrary.get(Hearthholm.id("woodshed"));
            List<BlockPos> shedChests = find(shed, stakes.get("woodshed"), Blocks.CHEST);
            check(shedChests.size() == 2 && found.getOrDefault(BuildingBonuses.WOODSHED, List.of()).containsAll(shedChests), "woodshed chests not listed: " + found.getOrDefault(BuildingBonuses.WOODSHED, List.of()) + " vs " + shedChests);
            Blueprint carp = BlueprintLibrary.get(Hearthholm.id("carpenter_shop"));
            for (BlockPos c : find(carp, stakes.get("carpenter_shop"), Blocks.CHEST))
                check(!found.getOrDefault(BuildingBonuses.WOODSHED, List.of()).contains(c), "a chest inside the carpenter's shop must not be a fuel store");
            // two woodsheds stand in the area: this pasted one and the one the builder settler built at the stake (2 chests each)
            check(found.getOrDefault(BuildingBonuses.WOODSHED, List.of()).size() == 4, "exactly the chests of the two woodsheds, got " + found.getOrDefault(BuildingBonuses.WOODSHED, List.of()));
            // logs in the shed chest heat the houses before the warehouse is touched
            var chest = (net.minecraft.world.Container) l.getBlockEntity(shedChests.getFirst());
            for (int i = 0; i < 4; i++) chest.setItem(i, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_LOG, 64));
            var fuel = io.github.operagtx.hearthholm.settlement.Heating.fuelStorage(l, st);
            int have = io.github.operagtx.hearthholm.settlement.Heating.warehouseFuel(fuel);
            int shedLogs = 0;
            for (int i = 0; i < chest.getContainerSize(); i++) shedLogs += chest.getItem(i).getCount();
            check(have >= 4 * 64 * 300, "heating fuel must include the 256 logs of the shed: " + have);
            int logsBefore = shedLogs;
            st.stats.put(io.github.operagtx.hearthholm.settlement.Heating.BUFFER, 0);
            var res = io.github.operagtx.hearthholm.settlement.Heating.runDailyHeating(l, st);
            int logsAfter = 0;
            for (int i = 0; i < chest.getContainerSize(); i++) logsAfter += chest.getItem(i).getCount();
            check(res.houses() > 0 && res.heated() == res.houses() && logsAfter < logsBefore, "winter heating must burn the shed's logs: houses=" + res.houses() + " heated=" + res.heated() + " logs " + logsBefore + " -> " + logsAfter);
            log("N5 woodshed fuel: shed chests " + shedChests.size() + ", logs " + logsBefore + " -> " + logsAfter + " after one heating day (" + res.heated() + "/" + res.houses() + " houses heated)");
        });

        // ---- cache behaviour: no per-tick scans (refresh only when stale or dirty)
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            var a = BuildingBonuses.found(st);
            BuildingBonuses.tickSettlement(l, st);
            check(BuildingBonuses.found(st) == a, "tickSettlement must not recompute the cache within the refresh period");
        });
        // leave the area clean for the showcase (and the player in a normal place)
        sp.getServer().runCommand("time set 5000");
    }

    // ---------------------------------------------------------------- the blueprint list of the construction screen shows the new plans (names fit) and their description as a tooltip
    private static void constructionList(ClientGameTestContext ctx, TestSingleplayerContext sp, String lang, String shot) {
        TestKit.setLang(ctx, lang);
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            ServerPlayer p = player(s);
            p.teleportTo(l, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 10f, false);
            SettlementService.openConstructionMenu(p, false, null);
        });
        ctx.waitForScreen(ConstructionScreen.class);
        ctx.waitTicks(10);
        final int row = 4;
        final int[] origin = new int[2];
        ctx.runOnClient(mc -> {
            try {
                var scr = (ConstructionScreen) mc.gui.screen();
                var scroll = ConstructionScreen.class.getDeclaredField("bpScroll");
                scroll.setAccessible(true);
                scroll.setInt(scr, BlueprintLibrary.ids().size() - 9);   // the last nine plans: greenhouse ... manor
                var sel = ConstructionScreen.class.getDeclaredField("selectedBpIdx");
                sel.setAccessible(true);
                sel.setInt(scr, bpIndex("chapel"));
                var left = io.github.operagtx.hearthholm.client.screen.HhScreen.class.getDeclaredField("left");
                var top = io.github.operagtx.hearthholm.client.screen.HhScreen.class.getDeclaredField("top");
                left.setAccessible(true);
                top.setAccessible(true);
                origin[0] = left.getInt(scr);
                origin[1] = top.getInt(scr);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("construction screen not readable: " + e);
            }
        });
        ctx.waitTicks(4);
        double gui = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        ctx.getInput().setCursorPos((origin[0] + 8 + 50) * gui, (origin[1] + 42 + row * 18 + 8) * gui);
        ctx.waitTicks(6);
        ctx.takeScreenshot(shot);
        ctx.setScreen(() -> null);
    }

    // ---------------------------------------------------------------- showcase far away: screenshots
    private record Cam(double cx, double cy, double cz, double tx, double ty, double tz) {}

    private static final Map<String, Cam> INTERIOR = new LinkedHashMap<>();

    static {
        // author-frame (x, y, z) of the camera (feet) and of the look target
        INTERIOR.put("woodshed", new Cam(3, 1, 0.5, 3, 1.4, 5));
        INTERIOR.put("bakery", new Cam(2, 1, 2, 7, 1.2, 4.5));
        INTERIOR.put("smithy", new Cam(3, 1, 2, 8, 1.3, 4));
        INTERIOR.put("carpenter_shop", new Cam(3, 1, 2, 7, 1.3, 5));
        INTERIOR.put("herbalist_hut", new Cam(4, 1, 5, 4, 1.5, 7));
        INTERIOR.put("greenhouse", new Cam(6, 1, 2, 6, 1.5, 7));
        INTERIOR.put("mason_yard", new Cam(4, 1, 5, 6, 1.3, 7));
        INTERIOR.put("stable", new Cam(6, 1, 2, 6, 1.3, 6));
        INTERIOR.put("chapel", new Cam(4, 1, 2, 4, 1.8, 8));
        INTERIOR.put("school", new Cam(5, 1, 2, 5, 1.5, 5));
        INTERIOR.put("bathhouse", new Cam(6, 1, 2, 6, 0.8, 5));
        INTERIOR.put("library", new Cam(6, 1, 2, 6, 1.6, 7));
        INTERIOR.put("manor", new Cam(5, 1, 2, 6, 1.3, 5));
    }

    private static void showcase(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        ctx.setScreen(() -> null);   // hiring settlers earlier opened the town hall screen on the client
        final BlockPos[] area = new BlockPos[1];
        sp.getServer().runCommand("time set 5000");
        sp.getServer().runOnServer(s -> {
            area[0] = O.offset(190, 0, -60);
            player(s).teleportTo(s.overworld(), area[0].getX() + 40.5, area[0].getY() + 30, area[0].getZ() + 30.5, Set.of(), 0f, 40f, false);
        });
        ctx.waitTicks(60);
        sp.getConnection().waitForChunksRender();
        sp.getServer().runOnServer(s -> flatten(s.overworld(), area[0].offset(-6, 0, -8), area[0].offset(106, 0, 66)));
        ctx.waitTicks(20);
        final String[][] rows = {{"woodshed", "bakery", "smithy", "carpenter_shop", "herbalist_hut"}, {"greenhouse", "mason_yard", "stable", "chapel", "school"},
                {"bathhouse", "library", "manor"}};
        final Map<String, BlockPos> stakes = new LinkedHashMap<>();
        for (int r = 0; r < rows.length; r++)
            for (int c = 0; c < rows[r].length; c++) stakes.put(rows[r][c], area[0].offset(8 + c * 22, 0, 2 + r * 26));
        sp.getServer().runOnServer(s -> {
            for (var e : stakes.entrySet()) {
                Built b = paste(s.overworld(), e.getKey(), e.getValue(), false);
                if (b.ok() < b.total() * 0.98) fail("showcase " + e.getKey() + ": " + b.ok() + "/" + b.total() + " " + b.firstMiss());
            }
        });
        ctx.waitTicks(20);
        sp.getConnection().waitForChunksRender();
        ctx.getInput().pressKey(o -> o.keyToggleGui);   // hide the GUI for the shots

        // overview: all 13 in a grid; the whole grid must be inside the view distance, so raise it for these two shots
        final int[] oldDistance = new int[1];
        ctx.runOnClient(mc -> {
            oldDistance[0] = mc.options.renderDistance().get();
            log("N5 render distance " + oldDistance[0] + " -> 10");
            mc.options.renderDistance().set(10);
        });
        ctx.waitTicks(100);
        sp.getServer().runOnServer(s -> {
            BlockPos c = area[0].offset(52, 0, 34);
            look(player(s), c.getX() + 0.5, c.getY() + 68, c.getZ() - 34, c.getX() + 0.5, c.getY(), c.getZ() + 2);
        });
        ctx.waitTicks(260);   // no waitForChunksRender here: it times out with a raised view distance
        sp.getServer().runOnServer(s -> log("N5 cam(top): server pitch=" + player(s).getXRot() + " yaw=" + player(s).getYRot() + " pos=" + player(s).position()));
        ctx.runOnClient(mc -> log("N5 cam(top): client pitch=" + mc.player.getXRot() + " yaw=" + mc.player.getYRot() + " pos=" + mc.player.position()));
        ctx.takeScreenshot("hh_n5_00_grid_top");
        sp.getServer().runOnServer(s -> {
            BlockPos c = area[0].offset(52, 0, 34);
            look(player(s), c.getX() + 0.5, c.getY() + 42, c.getZ() - 48, c.getX() + 0.5, c.getY() + 3, c.getZ() + 12);
        });
        ctx.waitTicks(200);
        ctx.takeScreenshot("hh_n5_00_grid_front");

        ctx.runOnClient(mc -> mc.options.renderDistance().set(oldDistance[0]));
        ctx.waitTicks(20);
        for (String n : NEW) {
            final String id = n;
            // exterior: front 3/4 from the north-east at roof height
            sp.getServer().runOnServer(s -> {
                Blueprint bp = BlueprintLibrary.get(Hearthholm.id(id));
                BlockPos stake = stakes.get(id);
                BlockPos mid = bp.toWorld(stake, Direction.SOUTH, bp.width() / 2, 0, bp.depth() / 2);
                BlockPos front = bp.toWorld(stake, Direction.SOUTH, bp.width() / 2, 0, 0);
                double L = Math.max(bp.width(), bp.depth()), h = bp.height();
                look(player(s), mid.getX() + 0.5 + 0.62 * L, mid.getY() + 2.6 + 0.12 * h, front.getZ() + 0.5 - 0.5 * L - 4, mid.getX() + 0.5 - 0.04 * L, mid.getY() + 0.3 * h, mid.getZ() + 0.5 - 0.15 * bp.depth());
            });
            ctx.waitTicks(14);
            sp.getConnection().waitForChunksRender();
            ctx.takeScreenshot("hh_n5_" + id + "_a");
            // back 3/4 from the south-west
            sp.getServer().runOnServer(s -> {
                Blueprint bp = BlueprintLibrary.get(Hearthholm.id(id));
                BlockPos stake = stakes.get(id);
                BlockPos mid = bp.toWorld(stake, Direction.SOUTH, bp.width() / 2, 0, bp.depth() / 2);
                double L = Math.max(bp.width(), bp.depth()), h = bp.height();
                look(player(s), mid.getX() + 0.5 - 0.7 * L, mid.getY() + 3.2 + 0.12 * h, mid.getZ() + 0.5 + 0.55 * L + 3, mid.getX() + 0.5, mid.getY() + 0.3 * h, mid.getZ() + 0.5);
            });
            ctx.waitTicks(14);
            sp.getConnection().waitForChunksRender();
            ctx.takeScreenshot("hh_n5_" + id + "_b");
            // inside
            sp.getServer().runOnServer(s -> {
                Blueprint bp = BlueprintLibrary.get(Hearthholm.id(id));
                BlockPos stake = stakes.get(id);
                Cam c = INTERIOR.get(id);
                BlockPos cam = bp.toWorld(stake, Direction.SOUTH, (int) Math.floor(c.cx()), (int) c.cy(), (int) Math.floor(c.cz()));
                BlockPos tgt = bp.toWorld(stake, Direction.SOUTH, (int) Math.floor(c.tx()), 1, (int) Math.floor(c.tz()));
                double fx = c.cx() - Math.floor(c.cx()), fz = c.cz() - Math.floor(c.cz());
                look(player(s), cam.getX() + 0.5, cam.getY(), cam.getZ() + 0.5, tgt.getX() + 0.5, tgt.getY() + (c.ty() - 1.0), tgt.getZ() + 0.5);
            });
            ctx.waitTicks(14);
            sp.getConnection().waitForChunksRender();
            ctx.takeScreenshot("hh_n5_" + id + "_i");
        }
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        log("N5 screenshots: hh_n5_00_grid_top hh_n5_00_grid_front hh_n5_<id>_a/_b/_i for " + NEW);
    }
}
