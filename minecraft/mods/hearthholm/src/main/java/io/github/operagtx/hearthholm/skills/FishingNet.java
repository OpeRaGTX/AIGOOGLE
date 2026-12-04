package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.*;
import io.github.operagtx.hearthholm.registry.*;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.*;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

public final class FishingNet extends BlockEntity {
    public final SimpleContainer catchBox = new SimpleContainer(Math.max(1,Balance.NET_SLOTS));
    private UUID owner;
    private int elapsed;
    public FishingNet(BlockPos p, BlockState s) { super(ModBlockEntities.FISHING_NET,p,s); }
    public static ResourceKey<LootTable> rod(SettlerEntity e) {
        if (!Perks.active(e,"fisher_treasure")) return BuiltInLootTables.FISHING;
        int roll = e.getRandom().nextInt(100);
        return roll < Balance.TREASURE_PERCENT ? BuiltInLootTables.FISHING_TREASURE :
                roll < Balance.TREASURE_PERCENT + 5 ? BuiltInLootTables.FISHING_JUNK : BuiltInLootTables.FISHING_FISH;
    }
    public static void tick(Level l, BlockPos p, BlockState s, FishingNet net) {
        if (!(l instanceof ServerLevel level) || !s.getValue(FishingNetBlock.WATER)) return;
        if (++net.elapsed < Balance.NET_CATCH_TICKS) return;
        net.elapsed = 0;
        var params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(p))
                .withParameter(LootContextParams.TOOL,new ItemStack(Items.FISHING_ROD)).create(LootContextParamSets.FISHING);
        for (var stack : level.getServer().reloadableRegistries().getLootTable(BuiltInLootTables.FISHING_FISH).getRandomItems(params))
            net.catchBox.addItem(stack);
        net.sync(level);
    }
    private void sync(ServerLevel level) {
        level.setBlock(worldPosition,getBlockState().setValue(FishingNetBlock.FULL,!catchBox.isEmpty()),3);
        setChanged();
    }
    public static Task work(SettlerEntity e, ServerLevel level, BlockPos water, BlockPos stand) {
        if (!Perks.active(e,"fisher_net")) return null;
        BlockPos p = e.skillState.net;
        if (p != null && !level.hasChunkAt(p)) return null;
        if (p != null && level.getBlockEntity(p) instanceof FishingNet net && e.getUUID().equals(net.owner)) {
            int count = net.catchBox.getItems().stream().mapToInt(ItemStack::getCount).sum();
            if (count == 0 || count < 3 && !e.shiftEndsWithin(600)) return null;
            e.setStatus("emptying_net");
            return new Sequence(MoveTo.block(p,2.8), new Run(who -> {
                if (level.getBlockEntity(p) != net || !Perks.active(who,"fisher_net")) return;
                for (var item : net.catchBox.removeAllItems()) who.store(item);
                net.sync(level);
            }));
        }
        long day = SettlementService.day(level);
        if (p != null) { e.skillState.net = null; e.skillState.replaceNet = day+1; }
        if (day < e.skillState.replaceNet) return null;
        BlockPos target = null;
        int r = Balance.NET_RANGE;
        for (BlockPos at : BlockPos.betweenClosed(water.offset(-r,-1,-r),water.offset(r,1,r))) {
            if (at.distSqr(water) > r*r || !level.hasChunkAt(at)) continue;
            if (level.getBlockEntity(at) instanceof FishingNet net && net.owner == null) { target = at.immutable(); break; }
            if (FishingNetBlock.site(level,at) && (target == null || at.distSqr(stand) < target.distSqr(stand))) target = at.immutable();
        }
        if (target == null) return null;
        BlockPos dest = target;
        e.setStatus("setting_net");
        return new Sequence(MoveTo.block(dest,2.8), new Run(who -> {
            if (!Perks.active(who,"fisher_net")) return;
            if (FishingNetBlock.site(level,dest)) level.setBlock(dest,ModBlocks.FISHING_NET.defaultBlockState(),3);
            if (level.getBlockEntity(dest) instanceof FishingNet net && net.owner == null) {
                net.owner = who.getUUID(); net.setChanged(); who.skillState.net = dest;
            }
        }));
    }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel server) Containers.dropContents(server,worldPosition,catchBox);
        super.preRemoveSideEffects(pos,state);
    }
    @Override protected void saveAdditional(ValueOutput out) {
        super.saveAdditional(out);
        if (owner != null) out.store("Owner",UUIDUtil.CODEC,owner);
        out.putInt("Elapsed", elapsed);
        catchBox.storeAsItemList(out.list("Catch",ItemStack.CODEC));
    }
    @Override protected void loadAdditional(ValueInput in) {
        super.loadAdditional(in);
        owner = in.read("Owner",UUIDUtil.CODEC).orElse(null);
        elapsed = in.getIntOr("Elapsed",0);
        catchBox.fromItemList(in.listOrEmpty("Catch",ItemStack.CODEC));
    }
}
