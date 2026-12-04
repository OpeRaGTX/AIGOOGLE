package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.worksite.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.gamerules.GameRules;
import java.util.List;
import java.util.Map;

public final class FieldSkills {
    private FieldSkills() {}
    private static final Map<Block,Item> PRODUCE = Map.of(Blocks.WHEAT,Items.WHEAT,Blocks.CARROTS,Items.CARROT,
            Blocks.POTATOES,Items.POTATO,Blocks.BEETROOTS,Items.BEETROOT,Blocks.MELON,Items.MELON_SLICE,
            Blocks.PUMPKIN,Items.PUMPKIN,Blocks.SWEET_BERRY_BUSH,Items.SWEET_BERRIES);
    public static boolean ripe(SettlerEntity e, net.minecraft.world.level.block.state.BlockState state) {
        return Perks.active(e,"farmer_bounty") && (state.is(Blocks.MELON) || state.is(Blocks.PUMPKIN)
                || state.is(Blocks.SWEET_BERRY_BUSH) && state.getValue(SweetBerryBushBlock.AGE) == 3);
    }
    public static boolean harvestFruit(SettlerEntity e,ServerLevel level,BlockPos pos,net.minecraft.world.level.block.state.BlockState state) {
        if (!ripe(e,state)) return false;
        if (state.is(Blocks.SWEET_BERRY_BUSH)) {
            e.store(new ItemStack(Items.SWEET_BERRIES,2 + e.getRandom().nextInt(2)));
            level.setBlock(pos,state.setValue(SweetBerryBushBlock.AGE,1),3);
        } else {
            for (var item : Block.getDrops(state,level,pos,null,e,e.getMainHandItem())) e.store(item);
            level.destroyBlock(pos,false,e);
        }
        bounty(e,state.getBlock());
        e.gainXp(1);
        return true;
    }
    public static void bounty(SettlerEntity e,Block crop) {
        Item item = PRODUCE.get(crop);
        if (item != null && Perks.active(e,"farmer_bounty") && e.getRandom().nextInt(100)<Balance.FARM_BOUNTY_PERCENT)
            e.store(new ItemStack(item));
    }

    public static void pulse(SettlerEntity e,ServerLevel level) {
        if (!Perks.active(e,"farmer_growth") || e.settlement() == null) return;
        double chance = Balance.FARM_GROWTH_PERCENT * (double)level.getGameRules().get(GameRules.RANDOM_TICK_SPEED)/4096;
        if (chance <= 0) return;
        for (var rec : e.settlement().sitesOf(WorkSiteTypes.FARM_ID)) {
            if (!level.hasChunkAt(rec.pos()) || !(level.getBlockEntity(rec.pos()) instanceof WorkSiteBlockEntity w)
                    || !e.getUUID().equals(w.workerId())) continue;
            var c = w.getBlockPos();
            int r = w.option("radius");
            var bounds = w.hasZone() ? w.zone().bounds(c.getY()-4,c.getY()+5) : new net.minecraft.world.phys.AABB(c).inflate(r,4,r);
            if (bounds == null) continue;
            for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(bounds.minX,bounds.minY,bounds.minZ),
                    BlockPos.containing(bounds.maxX-0.001,bounds.maxY-0.001,bounds.maxZ-0.001))) {
                if (!level.hasChunkAt(p) || w.hasZone() && !w.zone().containsColumn(p.getX(),p.getZ())) continue;
                var state = level.getBlockState(p);
                var crop = state.getBlock();
                if (!(crop instanceof CropBlock || crop instanceof StemBlock || crop == Blocks.SWEET_BERRY_BUSH
                        || crop == Blocks.SUGAR_CANE || crop == Blocks.COCOA) || !state.isRandomlyTicking()) continue;
                for (double n = chance; n > 0; n--) if (n >= 1 || e.getRandom().nextDouble() < n)
                    level.getBlockState(p).randomTick(level,p,e.getRandom());
            }
        }
    }
}
