package io.github.operagtx.hearthholm.town.war;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.OrdersService;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;

import java.util.UUID;

/**
 * Wave WAR3: doors, palisade gates and palisade broken in an assault are written down; once the assault is over a
 * builder of the town puts them back one by one, taking the block from the warehouse. A missing block goes on the
 * order board, so the carpenter makes it.
 */
public final class Repairs {
    private Repairs() {}

    /** Writes down the block at {@code pos} (the lower half of a door) before it is broken. */
    public static void record(MinecraftServer server, java.util.UUID town, ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (st.hasProperty(DoorBlock.HALF) && st.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER) { pos = pos.below(); st = level.getBlockState(pos); }
        if (st.isAir()) return;
        if (st.hasProperty(DoorBlock.OPEN)) st = st.setValue(DoorBlock.OPEN, false);
        WarState ws = WarState.get(server);
        ListTag l = ws.repairs.getListOrEmpty(town.toString()).copy();
        for (Tag t : l) if (t instanceof CompoundTag x && x.getLongOr("pos", 0) == pos.asLong()) return;
        CompoundTag x = new CompoundTag();
        x.putLong("pos", pos.asLong());
        x.put("state", NbtUtils.writeBlockState(st));
        // the warehouse may stop being one while its door is out: remember where its chests stand
        Settlement s = SettlementManager.get(server).byId(town);
        if (s != null) x.putLongArray("chests", s.storagePositions().stream().mapToLong(BlockPos::asLong).toArray());
        l.add(x);
        ws.repairs.put(town.toString(), l);
        ws.setDirty();
    }

    public static int pending(MinecraftServer server, UUID town) {
        return WarState.get(server).repairs.getListOrEmpty(town.toString()).size();
    }

    /** Every 5 s: each town with broken blocks and no assault going on repairs one block, if it has a builder. */
    static void tick(MinecraftServer server) {
        WarState ws = WarState.get(server);
        for (String key : java.util.List.copyOf(ws.repairs.keySet())) {
            UUID id = WarState.uuid(key);
            Settlement s = id == null ? null : SettlementManager.get(server).byId(id);
            ListTag l = ws.repairs.getListOrEmpty(key);
            if (s == null || l.isEmpty()) { ws.repairs.remove(key); ws.setDirty(); continue; }
            if (Assault.against(server, id) != null) continue;
            ServerLevel level = server.getLevel(s.dimension);
            if (level == null) continue;
            SettlerEntity builder = builder(level, s);
            if (builder == null) continue;
            ListTag left = l.copy();
            java.util.LinkedHashSet<BlockPos> chests = new java.util.LinkedHashSet<>(s.storagePositions());
            for (Tag t : left) if (t instanceof CompoundTag x) for (long p : x.getLongArray("chests").orElse(new long[0])) chests.add(BlockPos.of(p));
            var stores = Storage.resolve(level, new java.util.ArrayList<>(chests));
            for (int i = 0; i < left.size(); i++) {
                if (!(left.get(i) instanceof CompoundTag x)) continue;
                BlockPos pos = BlockPos.of(x.getLongOr("pos", 0));
                if (!level.isLoaded(pos)) continue;
                BlockState want = NbtUtils.readBlockState(level.holderLookup(net.minecraft.core.registries.Registries.BLOCK), x.getCompoundOrEmpty("state"));
                if (want.isAir() || level.getBlockState(pos).is(want.getBlock())) { left.remove(i); break; }
                if (!level.getBlockState(pos).canBeReplaced()) { left.remove(i); break; }   // something else stands there now
                Item item = want.getBlock().asItem();
                ItemStack got = Storage.take(stores, st -> st.is(item), 1);
                if (got.isEmpty()) {
                    order(s, item);
                    continue;
                }
                place(level, pos, want);
                builder.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
                builder.say("war_repair");
                left.remove(i);
                if (left.isEmpty()) s.rescan(level);   // the warehouse (or hall) counts as a building again
                if (left.isEmpty()) SettlementService.notify(level, s, Component.translatable("message.hearthholm.war_repaired").withStyle(ChatFormatting.GREEN));
                break;
            }
            if (left.isEmpty()) ws.repairs.remove(key);
            else ws.repairs.put(key, left);
            ws.setDirty();
        }
    }

    private static void order(Settlement s, Item item) {
        for (Settlement.Order o : s.orders) if (o.item() == item) return;
        OrdersService.setOrder(s, item, 1);
    }

    static void place(ServerLevel level, BlockPos pos, BlockState want) {
        level.setBlock(pos, want, Block.UPDATE_ALL);
        if (want.hasProperty(DoorBlock.HALF))
            level.setBlock(pos.above(), want.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_ALL);
        level.playSound(null, pos, want.getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1f, 1f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 6, 0.4, 0.4, 0.4, 0.0);
    }

    private static SettlerEntity builder(ServerLevel level, Settlement s) {
        int r = s.radius() + 16;
        for (SettlerEntity e : level.getEntitiesOfClass(SettlerEntity.class, new AABB(s.center).inflate(r, 48, r)))
            if (e.isAlive() && s.id.equals(e.settlementId()) && e.profession() == Professions.BUILDER) return e;
        return null;
    }
}
