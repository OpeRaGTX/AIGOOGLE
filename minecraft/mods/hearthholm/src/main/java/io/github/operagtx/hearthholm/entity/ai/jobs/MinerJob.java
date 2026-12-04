package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.*;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinePlanner.Kind;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinePlanner.Plan;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinePlanner.Step;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Digs the layout from {@link MinePlanner}: seals lava and water with filler blocks, fills
 * holes in the floor, lights the way with torches, places ladders in ladder shafts and hauls
 * the loot to the chest standing next to the marker.
 */
public final class MinerJob extends SiteJob {
    private static final Set<Item> FILLER = Set.of(Items.COBBLESTONE, Items.COBBLED_DEEPSLATE, Items.DIRT, Items.STONE,
            Items.DEEPSLATE, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.TUFF, Items.NETHERRACK, Items.BLACKSTONE,
            Items.COARSE_DIRT, Items.SANDSTONE, Items.CALCITE);
    private static final Set<Item> PRECIOUS = Set.of(Items.DIAMOND, Items.EMERALD, Items.ANCIENT_DEBRIS, Items.RAW_GOLD, Items.LAPIS_LAZULI);
    private long nextFetch;
    // wave J3: protected places of a drawn plan (rebuilt every few seconds), whether the current step is a ladder shaft one
    private io.github.operagtx.hearthholm.zone.MineGuard guard = io.github.operagtx.hearthholm.zone.MineGuard.none();
    private long guardAt = -1000;
    private boolean ladderPhase;
    private long nextRecheck;
    private long nextShovelCheck = -1000;
    private final long[] nextToolTryByKind = new long[ToolKit.Kind.values().length];
    private final java.util.ArrayDeque<BlockPos> vein = new java.util.ArrayDeque<>();
    private final java.util.Map<BlockPos, Integer> veinTries = new java.util.HashMap<>();
    private final java.util.Map<BlockPos, Integer> foremanTries = new java.util.HashMap<>();

    private boolean hasPickaxe(SettlerEntity s) {
        if (s.getMainHandItem().is(net.minecraft.tags.ItemTags.PICKAXES)) return true;
        for (int i = 0; i < s.inventory().getContainerSize(); i++) {
            if (s.inventory().getItem(i).is(net.minecraft.tags.ItemTags.PICKAXES)) return true;
        }
        return false;
    }

    private boolean hasShovel(SettlerEntity s) {
        if (s.getMainHandItem().is(net.minecraft.tags.ItemTags.SHOVELS)) return true;
        for (int i = 0; i < s.inventory().getContainerSize(); i++) {
            if (s.inventory().getItem(i).is(net.minecraft.tags.ItemTags.SHOVELS)) return true;
        }
        return false;
    }

    private static final java.util.List<net.minecraft.tags.TagKey<Block>> ORE_TAGS = java.util.stream.Stream.of(
            "c:ores", "minecraft:coal_ores", "minecraft:iron_ores", "minecraft:copper_ores", "minecraft:gold_ores",
            "minecraft:diamond_ores", "minecraft:emerald_ores", "minecraft:lapis_ores", "minecraft:redstone_ores")
            .map(n -> net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.Identifier.parse(n)))
            .toList();

    /** Any ore: the common {@code c:ores} tag plus the vanilla ore tags. */
    public static boolean isOre(BlockState st) {
        for (var tag : ORE_TAGS) if (st.is(tag)) return true;
        return st.is(Blocks.ANCIENT_DEBRIS);
    }

    /** The next ore of the vein the miner can get at (an open face or within arm's reach), or null when none is left. */
    private @Nullable BlockPos nextVeinCell(ServerLevel level) {
        for (int n = vein.size(); n > 0; n--) {
            BlockPos p = vein.poll();
            if (!isOre(level.getBlockState(p))) continue;
            boolean open = settler.canReach(p);
            for (Direction d : Direction.values()) {
                BlockState nb = level.getBlockState(p.relative(d));
                if (nb.getCollisionShape(level, p.relative(d)).isEmpty() && nb.getFluidState().isEmpty()) open = true;
            }
            if (guard.blocked(p)) continue;   // wave J3: never mine under the marker, the hall, the warehouse or a house
            if (!open) { vein.addLast(p); continue; }
            if (veinTries.merge(p, 1, Integer::sum) > 3) continue;
            vein.addFirst(p);
            return p;
        }
        vein.clear();   // what is left is buried behind rock: leave it
        veinTries.clear();
        return null;
    }

    /** After a cell was dug: ore touching it starts a flood fill over the connected ore (capped), queued nearest first. */
    private void findVein(ServerLevel level, BlockPos origin) {
        java.util.ArrayDeque<BlockPos> q = new java.util.ArrayDeque<>();
        java.util.Set<BlockPos> seen = new java.util.HashSet<>(vein);
        for (Direction d : Direction.values()) {
            BlockPos n = origin.relative(d);
            if (isOre(level.getBlockState(n)) && seen.add(n)) q.add(n);
        }
        int added = 0;
        while (!q.isEmpty() && added < Balance.MINE_VEIN_CAP) {
            BlockPos p = q.poll();
            vein.add(p);
            added++;
            for (BlockPos n : BlockPos.betweenClosed(p.offset(-1, -1, -1), p.offset(1, 1, 1))) {
                if (!seen.contains(n) && isOre(level.getBlockState(n))) {
                    BlockPos im = n.immutable();
                    seen.add(im);
                    q.add(im);
                }
            }
        }
    }

    public MinerJob(SettlerEntity settler) {
        super(settler, WorkSiteTypes.MINE_ID);
    }

    public static boolean isFiller(ItemStack s) {
        return FILLER.contains(s.getItem());
    }

    @Override
    protected boolean requiresTool() { return true; }

    /** Wave M1: his work supplies stay in his pockets through the night: torches, ladders and a stack of filler blocks (pickaxes are gear, kept anyway). */
    @Override
    public int shiftEndKeep(SettlerEntity s, ItemStack st, int keptSoFar) {
        if (ToolKit.Kind.PICKAXE.matches(st) || ToolKit.Kind.SHOVEL.matches(st) || ToolKit.Kind.AXE.matches(st)) return st.getCount();
        if (st.is(Items.TORCH) || st.is(Items.LADDER)) return st.getCount();
        if (MinerGear.isSword(st) || st.is(Items.SHIELD)) return st.getCount();   // wave N3: his sword (and shield) stay with him through the night
        if (isFiller(st)) return Math.max(0, Balance.SHIFT_END_KEEP_FILLER_MINER - keptSoFar);
        return 0;
    }

    /** Wave M1: he keeps 8 food (everybody else 2). */
    @Override
    public int shiftEndFood() { return Balance.SHIFT_END_KEEP_FOOD_MINER; }

    @Override
    protected String toolKey() { return "pickaxe"; }

    /** Wave N3: the mine marker he works at (null when he has none or its chunk is not loaded). */
    public @Nullable WorkSiteBlockEntity currentSite() { return site(); }

    /**
     * Wave N3: the way out of the mine when he runs from a fight: up the ladder shaft when he is down in one, then to the marker (the mine entrance).
     * Null without a marker: the escape goal then just runs away from the threat.
     */
    public @Nullable Task escapeTask(SettlerEntity s) {
        WorkSiteBlockEntity w = site();
        if (w == null) return null;
        Plan plan = MinePlanner.plan(w);
        Task toMarker = new MoveTo(Vec3.atBottomCenterOf(w.getBlockPos()), 2.5, 1.3).noHop();
        if (plan.ladderAt(w.progress()) && s.getY() < plan.topY() - 1.5) return new Sequence(new Climb(plan, plan.topY(), w), toMarker);
        return toMarker;
    }

    private long nextLightCheck;

    /**
     * Wave N3: where monsters could spawn (light 7 or less) and he carries torches, he hangs one at his feet (a wall torch where there is a wall).
     * Not in the ladder column, not on protected places; a standing torch counts as done for a planned torch cell.
     */
    private @Nullable Task extraTorch(ServerLevel level, Plan plan) {
        long now = level.getGameTime();
        if (now < nextLightCheck) return null;
        nextLightCheck = now + 40;
        if (!settler.has(Items.TORCH)) return null;
        BlockPos at = settler.blockPosition();
        if (level.canSeeSky(at) || !level.getBlockState(at).isAir() || level.getMaxLocalRawBrightness(at) > Balance.MINER_TORCH_LIGHT) return null;
        if (guard.blocked(at)) return null;
        if (plan.mode() == MinePlanner.LADDER && at.getX() == plan.shaft().getX() && at.getZ() == plan.shaft().getZ()) return null;
        Direction face = wallFacing(level, at);
        BlockState torch = face != null ? Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, face) : Blocks.TORCH.defaultBlockState();
        if (!torch.canSurvive(level, at)) return null;
        settler.setStatus("placing_torch");
        return new PlaceBlock(at, torch, Items.TORCH, null);
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        WorkSiteBlockEntity w = claim();
        if (w == null) return new Wait(100);
        Plan plan = MinePlanner.plan(w);
        ServerLevel lvl = (ServerLevel) s.level();
        boolean drawn = MinePlanner.drawn(w);
        if (drawn && lvl.getGameTime() - guardAt > 100) {
            guardAt = lvl.getGameTime();
            guard = io.github.operagtx.hearthholm.zone.MineGuard.of(lvl, w, s.settlement());
        } else if (!drawn) guard = io.github.operagtx.hearthholm.zone.MineGuard.none();
        ladderPhase = plan.ladderAt(w.progress());

        // Miner must always have a pickaxe
        if (!hasPickaxe(s)) {
            BlockPos pickaxeChest = ToolKit.findBestChest(s, dropOffs(), st -> st.is(net.minecraft.tags.ItemTags.PICKAXES));
            if (pickaxeChest != null) {
                s.setStatus("fetching_tool");
                Task fetchPickaxe = new ContainerTrip(pickaxeChest, (st, c) -> {
                    if (ToolKit.takeBest(st, c, it -> it.is(net.minecraft.tags.ItemTags.PICKAXES))) {
                        ToolKit.equipBestFromPockets(st, ToolKit.Kind.PICKAXE);
                    }
                });
                return surface(plan, fetchPickaxe, w);
            } else {
                complainNoTool();
                return new Wait(100);
            }
        }

        // Shovel: miner always wants to take a shovel with him if one is in storage (no free shovels at start)
        if (s.settlement() != null && s.settlement().isQuestActive("masters_pickaxe") && !s.hasItem(io.github.operagtx.hearthholm.registry.ModItems.OBSIDIAN_PICKAXE)) {
            BlockPos obsChest = findWith(dropOffs(), st -> st.is(io.github.operagtx.hearthholm.registry.ModItems.OBSIDIAN_PICKAXE));
            if (obsChest != null) {
                s.setStatus("fetching_tool");
                Task fetchObsidian = new ContainerTrip(obsChest, (st, c) -> {
                    ItemStack tool = Storage.take(List.of(c), it -> it.is(io.github.operagtx.hearthholm.registry.ModItems.OBSIDIAN_PICKAXE), 1);
                    if (!tool.isEmpty()) {
                        ItemStack old = st.getMainHandItem();
                        st.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, tool);
                        if (!old.isEmpty()) st.store(old);
                        Settlement set = st.settlement();
                        if (set != null && set.isQuestActive("masters_pickaxe")) {
                            SettlementService.completeMastersPickaxeQuest((ServerLevel) st.level(), set, st);
                        }
                    }
                });
                return surface(plan, fetchObsidian, w);
            }
        }
        if (!hasShovel(s) && lvl.getGameTime() - nextShovelCheck > 120) {
            nextShovelCheck = lvl.getGameTime();
            BlockPos shovelChest = ToolKit.findBestChest(s, dropOffs(), st -> st.is(net.minecraft.tags.ItemTags.SHOVELS));
            if (shovelChest != null) {
                s.setStatus("fetching_tool");
                Task fetchShovel = new ContainerTrip(shovelChest, (st, c) -> {
                    ToolKit.takeBest(st, c, it -> it.is(net.minecraft.tags.ItemTags.SHOVELS));
                });
                return surface(plan, fetchShovel, w);
            }
        }

        // wave N3: a sword and armour from the storage for the cave mobs
        Task gear = pocketsFull() ? null : MinerGear.trip(this, s);   // full pockets: unloading comes first (a fetched sword would not even fit)
        if (gear != null) return surface(plan, gear, w);

        if (pocketsFull()) {
            int[] keptFiller = {0};
            Predicate<ItemStack> keep = st -> Storage.isFood(st) || st.is(Items.TORCH) || st.is(Items.LADDER)
                    || (isFiller(st) && keptFiller[0]++ == 0);
            Task dep = depositTrip(keep);
            return dep == null ? new Wait(200) : surface(plan, dep, w);
        }

        ServerLevel level = (ServerLevel) s.level();
        Task lamp = extraTorch(level, plan);
        if (lamp != null) return lamp;
        // Priority: clearing designated blocks from the Foreman's Hardhat (Каска прораба)
        Settlement settlement = s.settlement();
        if (settlement != null && settlement.hasForemanTasks()) {
            BlockPos foremanCell = settlement.nextForemanTask(s.blockPosition(), level);
            if (foremanCell != null) {
                Task toolTrip = ToolKit.ensureToolForBlock(s, level.getBlockState(foremanCell), this, nextToolTryByKind);
                if (toolTrip != null) return surface(plan, toolTrip, w);
                s.setStatus("foreman_clearing", settlement.foremanTasks().size());
                Task breakTask = new Task() {
                    private final BreakBlock inner = new BreakBlock(foremanCell, drops -> {
                        settlement.removeForemanTask(foremanCell);
                        foremanTries.remove(foremanCell);
                        onMined(drops);
                        SettlementService.syncForemanTasks(level, settlement);
                    });

                    @Override
                    public Status tick(SettlerEntity settler) {
                        Status st = inner.tick(settler);
                        if (st == Status.FAILED) {
                            int tries = foremanTries.merge(foremanCell, 1, Integer::sum);
                            if (tries >= 3) {
                                settlement.removeForemanTask(foremanCell);
                                foremanTries.remove(foremanCell);
                                SettlementService.syncForemanTasks(level, settlement);
                            }
                        }
                        return st;
                    }

                    @Override
                    public void stop(SettlerEntity settler) {
                        inner.stop(settler);
                    }
                };
                return surface(plan, breakTask, w);
            }
        }

        // wave I1: an ore was found, so mine the whole connected vein before going on with the plan
        BlockPos veinCell = nextVeinCell(level);
        if (veinCell != null) {
            if (!seal(level, plan, veinCell)) return needFiller(plan, w);
            Task toolTrip = ToolKit.ensureToolForBlock(s, level.getBlockState(veinCell), this, nextToolTryByKind);
            if (toolTrip != null) return surface(plan, toolTrip, w);
            s.setStatus("mining_vein", vein.size());
            return wrap(plan, new BreakBlock(veinCell, drops -> { vein.remove(veinCell); onMined(drops); }), veinCell, w);
        }
        int i = w.progress();
        int skipMax = drawn ? 2500 : 96;
        for (int skip = 0; skip < skipMax && i < plan.steps().size(); skip++) {
            Step st = plan.steps().get(i);
            if (!done(level, st, w, drawn && (plan.autoFrom() < 0 || i < plan.autoFrom()))) break;
            i++;
        }
        w.setProgress(i);
        if (i >= plan.steps().size()) {
            // wave J3: a finished drawn plan is checked again now and then (sand and gravel that fell into a tunnel, blocks put back)
            if (drawn && level.getGameTime() >= nextRecheck) {
                nextRecheck = level.getGameTime() + 200;
                for (int k = 0; k < plan.steps().size(); k++) {
                    if (!done(level, plan.steps().get(k), w, plan.autoFrom() < 0 || k < plan.autoFrom())) { w.setProgress(k); break; }
                }
                if (w.progress() < plan.steps().size()) return new Wait(1);
            }
            s.setStatus("mine_done");
            return new Wait(200);
        }
        Step step = plan.steps().get(i);
        s.setStatus("mining", i * 100 / plan.steps().size());
        return switch (step.kind()) {
            case DIG -> {
                if (!seal(level, plan, step.pos())) yield needFiller(plan, w);
                Task toolTrip = ToolKit.ensureToolForBlock(s, level.getBlockState(step.pos()), this, nextToolTryByKind);
                if (toolTrip != null) yield surface(plan, toolTrip, w);
                Task dig = wrap(plan, new BreakBlock(step.pos(), drops -> { onMined(drops); findVein(level, step.pos()); }), step.pos(), w);
                // wave J3: sand or gravel right above falls into the hole: give it a moment to land, it is dug again by the next check
                if (drawn && level.getBlockState(step.pos().above()).getBlock() instanceof net.minecraft.world.level.block.Fallable) yield new Sequence(dig, new Wait(30));
                yield dig;
            }
            case FLOOR -> {
                ItemStack filler = firstFiller();
                if (filler.isEmpty()) yield needFiller(plan, w);
                BlockState state = Block.byItem(filler.getItem()).defaultBlockState();
                yield wrap(plan, new PlaceBlock(step.pos(), state, filler.getItem(), null), step.pos(), w);
            }
            case TORCH -> {
                Direction face = step.dir() == Direction.UP ? wallFacing(level, step.pos()) : step.dir();   // wave J3: drawn plans pick the wall at placement
                if (face == null) {
                    w.setProgress(i + 1);
                    yield new Wait(1);
                }
                BlockState torch = Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, face);
                if (!s.has(Items.TORCH)) {   // wave I1: torches come from storage
                    Task f = fetchLimited(st -> st.is(Items.TORCH), 24, "fetching_torches");
                    if (f != null) yield surface(plan, f, w);
                }
                if (!s.has(Items.TORCH) || !torch.canSurvive(level, step.pos())) {
                    w.setProgress(i + 1);
                    yield new Wait(1);
                }
                yield wrap(plan, new PlaceBlock(step.pos(), torch, Items.TORCH, null), step.pos(), w);
            }
            case LADDER -> {
                if (!s.has(Items.LADDER)) {
                    Task f = fetchLimited(st -> st.is(Items.LADDER), 32, "fetching_ladders");
                    if (f != null) yield surface(plan, f, w);
                    s.setStatus("need_ladders");
                    yield new Wait(200);
                }
                BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, step.dir());
                if (!ladder.canSurvive(level, step.pos())) {
                    w.setProgress(i + 1);
                    yield new Wait(1);
                }
                yield wrap(plan, new PlaceBlock(step.pos(), ladder, Items.LADDER, null), step.pos(), w);
            }
        };
    }

    /** The wall direction a torch at {@code pos} can hang on (it faces away from the wall), or null when there is no wall. */
    private static @Nullable Direction wallFacing(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos).isAir()) return null;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos wall = pos.relative(d.getOpposite());
            if (level.getBlockState(wall).isFaceSturdy(level, wall, d)) return d;
        }
        return null;
    }

    private boolean done(ServerLevel level, Step st, WorkSiteBlockEntity w, boolean drawnStep) {
        if (st.pos().getY() <= level.getMinY()) return true;
        BlockState state = level.getBlockState(st.pos());
        if (drawnStep) {
            // wave J3: protected places and unbreakable blocks are left alone; floors only where the hole is embedded in solid ground
            if (guard.blocked(st.pos())) return true;
            if (st.kind() == Kind.DIG && state.getDestroySpeed(level, st.pos()) < 0) return true;
            if (st.kind() == Kind.FLOOR) {
                boolean embedded = !level.getBlockState(st.pos().below()).getCollisionShape(level, st.pos().below()).isEmpty();
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos n = st.pos().relative(d);
                    if (!level.getBlockState(n).getCollisionShape(level, n).isEmpty()) embedded = true;
                }
                if (!embedded || !state.getFluidState().isEmpty()) return true;
            }
        }
        return switch (st.kind()) {
            case DIG -> state.getCollisionShape(level, st.pos()).isEmpty() && state.getFluidState().isEmpty();
            case FLOOR -> state.isFaceSturdy(level, st.pos(), Direction.UP) || state.is(Blocks.LADDER);
            case TORCH -> !w.flag("torches") || state.getBlock() instanceof WallTorchBlock || state.getBlock() instanceof TorchBlock || (st.dir() == Direction.UP && !state.isAir());
            case LADDER -> state.is(Blocks.LADDER);
        };
    }

    /** Replaces fluids next to a cell that will be opened. False when filler is missing. */
    private boolean seal(ServerLevel level, Plan plan, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (plan.dug().contains(n) || level.getFluidState(n).isEmpty()) continue;
            ItemStack filler = firstFiller();
            if (filler.isEmpty()) return false;
            BlockState st = Block.byItem(filler.getItem()).defaultBlockState();
            settler.takeItem(filler.getItem(), 1);
            level.setBlock(n, st, 3);
            level.playSound(null, n, st.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 0.7f, 1f);
        }
        return true;
    }

    private ItemStack firstFiller() {
        for (ItemStack st : settler.inventory().getItems()) if (isFiller(st)) return st;
        return ItemStack.EMPTY;
    }

    private Task needFiller(Plan plan, WorkSiteBlockEntity w) {
        Task f = fetchLimited(MinerJob::isFiller, 64, "fetching_filler");
        if (f != null) return surface(plan, f, w);
        settler.setStatus("need_filler");
        return new Wait(200);
    }

    private @Nullable Task fetchLimited(Predicate<ItemStack> filter, int count, String status) {
        long now = settler.level().getGameTime();
        if (now < nextFetch) return null;
        nextFetch = now + 600;
        return fetch(filter, count, status);
    }

    /** Wave R4: waste rock the miner leaves in the mine (beyond one stack of filler for floors and sealing water). */
    private static final Set<Item> WASTE = Set.of(Items.DIRT, Items.COARSE_DIRT, Items.GRAVEL, Items.ANDESITE, Items.DIORITE, Items.GRANITE,
            Items.TUFF, Items.CALCITE, Items.NETHERRACK, Items.DRIPSTONE_BLOCK, Items.POINTED_DRIPSTONE, Items.SMOOTH_BASALT);

    private void dropWaste(List<ItemStack> drops) {
        WorkSiteBlockEntity w = site();
        if (w == null || w.flag("waste")) return;   // the owner wants every block carried out
        for (ItemStack d : drops) {
            if (!WASTE.contains(d.getItem())) continue;
            int filler = settler.count(MinerJob::isFiller);
            int extra = Math.min(d.getCount(), filler - Balance.SHIFT_END_KEEP_FILLER_MINER);
            if (extra > 0) settler.takeItem(d.getItem(), extra);
        }
    }

    /** Wave R4: with a hauler in town the miner unloads into a chest right by the mine stake; the hauler carries it on. */
    @Override
    protected @Nullable BlockPos nearDropOff(ItemStack sample) {
        WorkSiteBlockEntity w = site();
        Settlement st = settler.settlement();
        if (w == null || st == null || st.residents.stream().noneMatch(r -> r.profession.equals(io.github.operagtx.hearthholm.core.Professions.HAULER.id()))) return null;
        java.util.Set<BlockPos> warehouse = new java.util.HashSet<>(st.storagePositions());
        for (BlockPos p : chestsNear(w.getBlockPos())) {
            if (!warehouse.contains(p) && !io.github.operagtx.hearthholm.settlement.ChestRole.PARCEL.id().equals(st.chestRole(p)) && settler.level().getBlockEntity(p) instanceof net.minecraft.world.Container c
                    && Storage.freeCapacityFor(c, sample) > 0) return p;
        }
        return null;
    }

    private void onMined(List<ItemStack> drops) {
        dropWaste(drops);
        settler.gainXp(1);
        Settlement st = settler.settlement();
        if (st != null) {
            st.count("mined", 1);
            if (st.stats.getOrDefault("mined", 0) % 25 == 0) st.addRenown(1);
            SettlementService.markDirty(settler);
        }
        for (ItemStack d : drops) {
            if (PRECIOUS.contains(d.getItem())) {
                SettlementService.notifyOwner(settler, Component.translatable("message.hearthholm.found_precious",
                        settler.getName(), d.getHoverName()).withStyle(ChatFormatting.AQUA));
                break;
            }
        }
    }

    // ---- ladder-shaft travel --------------------------------------------------------------

    /** In ladder mines, climbs the shaft before tasks that are at another depth. */
    private Task wrap(Plan plan, Task task, BlockPos target, WorkSiteBlockEntity w) {
        if (!ladderPhase) return task;
        boolean inColumn = target.getX() == plan.shaft().getX() && target.getZ() == plan.shaft().getZ();
        int standY = inColumn ? target.getY() + 1 : plan.bottomY();
        standY = Math.min(standY, plan.topY());
        if (settler.getY() > standY + 1.5) return new Sequence(new Climb(plan, standY, w), task);
        if (settler.getY() < standY - 1.5) return new Sequence(new Climb(plan, standY, w), task);
        return task;
    }

    /** Wraps tasks that happen at the surface (chests). */
    private Task surface(Plan plan, Task task, WorkSiteBlockEntity w) {
        if (ladderPhase && settler.getY() < plan.topY() - 1.5) {
            return new Sequence(new Climb(plan, plan.topY(), w), task);
        }
        return task;
    }

    /** Moves straight up or down the ladder column. */
    private static final class Climb implements Task {
        private final Plan plan;
        private final int targetY;
        private final BlockPos exit;
        private MoveTo enter;
        private int ticks;

        Climb(Plan plan, int targetY, WorkSiteBlockEntity w) {
            this.plan = plan;
            this.targetY = targetY;
            this.exit = w.getBlockPos().relative(w.facing());
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (++ticks > 900) return s.hopNear(plan.shaft().atY(targetY)) ? Status.DONE : Status.FAILED;
            double cx = plan.shaft().getX() + 0.5, cz = plan.shaft().getZ() + 0.5;
            double dxz = Math.hypot(s.getX() - cx, s.getZ() - cz);
            if (dxz > 0.45) {
                if (s.getY() >= plan.topY() - 0.5) {
                    if (enter == null) enter = new MoveTo(new Vec3(cx, plan.topY(), cz), 0.4, 0.5);
                    Status st = enter.tick(s);
                    if (st == Status.FAILED) return Status.FAILED;
                    if (st == Status.RUNNING) return Status.RUNNING;
                }
                s.setDeltaMovement((cx - s.getX()) * 0.3, s.getDeltaMovement().y, (cz - s.getZ()) * 0.3);
                return Status.RUNNING;
            }
            s.getNavigation().stop();
            double dy = targetY - s.getY();
            if (dy > 0.1) {
                s.setDeltaMovement((cx - s.getX()) * 0.3, 0.2, (cz - s.getZ()) * 0.3);
                if (targetY >= plan.topY() && s.getY() >= plan.topY() - 0.3) {
                    s.teleportTo(exit.getX() + 0.5, exit.getY(), exit.getZ() + 0.5);
                    return Status.DONE;
                }
                return Status.RUNNING;
            }
            if (dy < -0.1) {
                s.setDeltaMovement((cx - s.getX()) * 0.3, Math.max(-0.15, s.getDeltaMovement().y), (cz - s.getZ()) * 0.3);
                return Status.RUNNING;
            }
            return s.onGround() || s.onClimbable() ? Status.DONE : Status.RUNNING;
        }
    }
}
