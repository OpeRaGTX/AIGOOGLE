package io.github.operagtx.treecapitator;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import static net.minecraft.world.level.block.state.properties.BlockStateProperties.*;

record Tree(Block wood, Set<BlockPos> logs, Map<BlockPos, Block> crown) {
    private static final int MAX_LOGS = 512, MAX_CROWN = 3072;
    private static final Direction[] SIDES = Direction.values();

    static boolean isTrunk(BlockState s) {
        return !s.hasBlockEntity() && (s.is(BlockTags.OVERWORLD_NATURAL_LOGS)
            || s.is(Blocks.CRIMSON_STEM) || s.is(Blocks.WARPED_STEM) || s.is(Blocks.MUSHROOM_STEM));
    }

    static Tree find(ServerLevel level, BlockPos cut, BlockState original) {
        return new Scan(level, cut, original).find();
    }

    private static final class Scan {
        final ServerLevel level;
        final BlockPos cut;
        final BlockState original;
        final Block wood;
        final boolean nether;
        final Set<BlockPos> logs = new LinkedHashSet<>();
        final Map<BlockPos, Block> crown = new LinkedHashMap<>();

        Scan(ServerLevel level, BlockPos cut, BlockState original) {
            this.level = level;
            this.cut = cut;
            this.original = original;
            wood = original.getBlock();
            nether = wood == Blocks.CRIMSON_STEM || wood == Blocks.WARPED_STEM;
        }

        // The event arrives after vanilla removed the first block. Reconstruct it only for discovery.
        BlockState at(BlockPos p) {
            if (p.equals(cut)) return original;
            return level.hasChunkAt(p) ? level.getBlockState(p) : Blocks.AIR.defaultBlockState();
        }

        boolean grounded(BlockPos p) {
            BlockState floor = at(p.below());
            if (nether) return floor.is(BlockTags.SUPPORTS_CRIMSON_FUNGUS) || floor.is(Blocks.NETHERRACK);
            if (wood == Blocks.MANGROVE_LOG && (floor.is(Blocks.MANGROVE_ROOTS)
                    || floor.is(Blocks.MUDDY_MANGROVE_ROOTS) || floor.is(Blocks.CLAY))) {
                // Roots also rise beside the main trunk, immediately below diagonal branches.
                for (BlockPos q : BlockPos.betweenClosed(p.offset(-1,-1,-1),p.offset(1,-1,1)))
                    if (at(q).is(wood)) return false;
                return true;
            }
            return floor.is(BlockTags.SUBSTRATE_OVERWORLD) || floor.is(Blocks.FARMLAND);
        }

        Tree find() {
            // A diagonal step is a real branch in acacias, cherries and large jungle trees.
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            List<BlockPos> roots = new ArrayList<>();
            logs.add(cut);
            queue.add(cut);
            while (!queue.isEmpty()) {
                BlockPos p = queue.remove();
                if (grounded(p)) roots.add(p);
                for (BlockPos q : neighbours(p)) {
                    if (logs.contains(q) || !at(q).is(wood)) continue;
                    if (logs.size() >= MAX_LOGS || horizontal(q, cut) > 16
                            || Math.abs(q.getY()-cut.getY()) > 64) return null;
                    logs.add(q.immutable());
                    queue.add(q.immutable());
                }
            }
            if (roots.isEmpty()) return null;
            BlockPos base = roots.getFirst();
            if (roots.size() > 1) separateTrunks(base, roots);
            if (logs.size() < 2 || !logs.contains(cut)) return null;
            if (nether || wood == Blocks.MUSHROOM_STEM) cap(base);
            else {
                leaves();
                if (wood == Blocks.MANGROVE_LOG || crown.containsValue(Blocks.AZALEA_LEAVES)
                        || crown.containsValue(Blocks.FLOWERING_AZALEA_LEAVES)) sparseLeaves();
            }
            if (crown.size() < 3 || crown.size() > MAX_CROWN) return null;
            int highest = logs.stream().mapToInt(BlockPos::getY).max().orElseThrow();
            if (crown.keySet().stream().noneMatch(p -> p.getY() >= highest)) return null;
            if (wood == Blocks.MANGROVE_LOG) roots(base);
            attachments();
            if (crown.size() > MAX_CROWN) return null;
            return new Tree(wood, logs, crown);
        }

        static int horizontal(BlockPos a, BlockPos b) {
            return Math.max(Math.abs(a.getX()-b.getX()), Math.abs(a.getZ()-b.getZ()));
        }

        static Iterable<BlockPos> neighbours(BlockPos p) {
            return BlockPos.betweenClosed(p.offset(-1,-1,-1), p.offset(1,1,1));
        }

        // Divide interlocking branches by distance along the wood to each rooted trunk.
        // Seed entire upright columns, including all columns of a 2x2 trunk.
        void separateTrunks(BlockPos base, List<BlockPos> roots) {
            boolean thick = nether || wood == Blocks.SPRUCE_LOG || wood == Blocks.JUNGLE_LOG
                || wood == Blocks.DARK_OAK_LOG || wood == Blocks.PALE_OAK_LOG;
            Map<BlockPos, Boolean> owner = new HashMap<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            for (BlockPos root : roots) {
                boolean ours = root.equals(base) || (thick && horizontal(root,base) <= (nether ? 2 : 1)
                    && Math.abs(root.getY()-base.getY()) <= 1);
                for (BlockPos p = root; logs.contains(p); p = p.above()) {
                    owner.put(p, ours);
                    queue.add(p);
                }
            }
            while (!queue.isEmpty()) {
                BlockPos p = queue.remove();
                for (BlockPos q : neighbours(p)) {
                    if (!logs.contains(q) || owner.containsKey(q)) continue;
                    owner.put(q.immutable(), owner.get(p));
                    queue.add(q.immutable());
                }
            }
            logs.removeIf(p -> !Boolean.TRUE.equals(owner.get(p)));
        }

        void leaves() {
            // Follow vanilla leaf distance in six directions. A smaller stored distance
            // belongs to another tree. Break ties in favour of a surviving trunk.
            Map<BlockPos, Integer> dist = new HashMap<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>(logs);
            ArrayDeque<BlockPos> other = new ArrayDeque<>();
            Map<BlockPos, Integer> support = new HashMap<>();
            while (!queue.isEmpty() && crown.size() <= MAX_CROWN) {
                BlockPos p = queue.remove();
                int next = dist.getOrDefault(p, 0) + 1;
                for (Direction dir : SIDES) {
                    BlockPos q = p.relative(dir);
                    if (logs.contains(q) || crown.containsKey(q)) continue;
                    BlockState s = at(q);
                    if (s.is(BlockTags.LOGS) && dist.containsKey(p)) {
                        if (support.put(p,1) == null) other.add(p);
                    } else if (next <= 6 && s.is(BlockTags.LEAVES) && !s.getValueOrElse(PERSISTENT,false)
                            && next <= s.getValueOrElse(DISTANCE,7)) {
                        crown.put(q, s.getBlock());
                        dist.put(q, next);
                        queue.add(q);
                    }
                }
            }
            while (!other.isEmpty()) {
                BlockPos p = other.remove();
                int d = support.get(p);
                if (d <= dist.get(p)) crown.remove(p);
                for (Direction dir : SIDES) {
                    BlockPos q = p.relative(dir);
                    if (dist.containsKey(q) && support.putIfAbsent(q,d+1) == null) other.add(q);
                }
            }
        }

        // RandomSpreadFoliagePlacer can leave isolated, already decaying leaves without a face path.
        void sparseLeaves() {
            for (BlockPos log : logs) {
                for (BlockPos p : BlockPos.betweenClosed(log.offset(-3,-3,-3), log.offset(3,4,3))) {
                    if (crown.containsKey(p)) continue;
                    BlockState s = at(p);
                    boolean matching = wood == Blocks.MANGROVE_LOG ? s.is(Blocks.MANGROVE_LEAVES)
                        : s.is(Blocks.AZALEA_LEAVES) || s.is(Blocks.FLOWERING_AZALEA_LEAVES);
                    if (matching && !s.getValue(PERSISTENT) && s.getValue(DISTANCE) == 7)
                        crown.put(p.immutable(),s.getBlock());
                }
            }
        }

        // Fungal hats have air pockets and no leaf-distance property.
        void cap(BlockPos base) {
            int top = logs.stream().mapToInt(BlockPos::getY).max().orElseThrow()+1;
            int x = base.getX(), z = base.getZ();
            if (nether && logs.size() > top-base.getY()) {
                x = (logs.stream().mapToInt(BlockPos::getX).max().orElseThrow()
                    + logs.stream().mapToInt(BlockPos::getX).min().orElseThrow())/2;
                z = (logs.stream().mapToInt(BlockPos::getZ).max().orElseThrow()
                    + logs.stream().mapToInt(BlockPos::getZ).min().orElseThrow())/2;
            }
            Block hat = wood == Blocks.CRIMSON_STEM ? Blocks.NETHER_WART_BLOCK : Blocks.WARPED_WART_BLOCK;
            int low = Math.max(base.getY(), top - (nether ? 5+(top-base.getY())/3 : 3));
            int radius = nether ? (logs.size() > top-base.getY() ? 4 : 3) : 3;
            for (BlockPos p : BlockPos.betweenClosed(x-radius,low,z-radius,x+radius,top,z+radius)) {
                BlockState s = at(p);
                if (nether ? s.is(hat) || s.is(Blocks.SHROOMLIGHT)
                           : s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.RED_MUSHROOM_BLOCK))
                    crown.put(p.immutable(), s.getBlock());
            }
        }

        void roots(BlockPos base) {
            ArrayDeque<BlockPos> queue = new ArrayDeque<>(logs);
            while (!queue.isEmpty() && crown.size() <= MAX_CROWN) {
                for (BlockPos p : neighbours(queue.remove())) {
                    if (horizontal(base,p)>8 || p.getY()<base.getY()-16 || crown.containsKey(p)) continue;
                    BlockState s = at(p);
                    if (s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MUDDY_MANGROVE_ROOTS)) {
                        crown.put(p.immutable(), s.getBlock());
                        queue.add(p.immutable());
                    }
                }
            }
        }

        void attachments() {
            List<BlockPos> supports = new ArrayList<>(logs);
            supports.addAll(crown.keySet());
            for (BlockPos p : supports) {
                if (crown.size()>MAX_CROWN) return;
                for (Direction dir : Direction.Plane.HORIZONTAL) {
                    BlockPos side = p.relative(dir);
                    BlockState s = at(side);
                    if (s.is(Blocks.COCOA) && s.getValue(HORIZONTAL_FACING) == dir.getOpposite())
                        crown.put(side,s.getBlock());
                    if (s.is(Blocks.VINE) && s.getValue(VineBlock.getPropertyForFace(dir.getOpposite()))) {
                        for (int i=0; i<32 && at(side).is(Blocks.VINE); i++, side=side.below())
                            crown.put(side,Blocks.VINE);
                    }
                }
                BlockPos q = p.below();
                for (int depth=0; depth<32; depth++, q=q.below()) {
                    BlockState s = at(q);
                    if (s.is(Blocks.PALE_HANGING_MOSS) || s.is(Blocks.WEEPING_VINES)
                            || s.is(Blocks.WEEPING_VINES_PLANT) || s.is(Blocks.VINE)
                            || s.is(Blocks.MANGROVE_PROPAGULE) && s.getValueOrElse(HANGING,false))
                        crown.put(q,s.getBlock());
                    else break;
                }
            }
        }
    }
}
