package io.github.operagtx.hearthholm.world.fort;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.block.FortDecorBlock;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/** Wave G2: fort capture as settlement outpost, banner swap, weekly shard tribute, and Ashborn retake raids. */
public final class FortOutpost {
    private FortOutpost() {}

    /** Handles right-clicking the fort's ash war banner to claim it as a settlement outpost. */
    public static InteractionResult onBannerUse(ServerPlayer player, ServerLevel level, BlockPos pos) {
        BlockState st = level.getBlockState(pos);
        if (!st.is(ModBlocks.ASH_WAR_BANNER)) return InteractionResult.PASS;

        FortStorage storage = FortStorage.get(level.getServer());
        FortData fort = storage.atBanner(pos);
        if (fort == null) {
            FortData near = storage.nearestUncleared(pos, 32);
            if (near == null || !near.isBuilt() || near.bannerPos.distSqr(pos) > 32 * 32) {
                return InteractionResult.PASS;
            }
            fort = near;
        }
        if (fort.isCaptured()) return InteractionResult.PASS;

        if (!fort.isCleared()) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.fort_need_clear").withStyle(ChatFormatting.RED));
            return InteractionResult.FAIL;
        }

        Settlement s = nearestManaged(level, player, pos);
        if (s == null) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.fort_no_settlement").withStyle(ChatFormatting.RED));
            return InteractionResult.FAIL;
        }

        Direction bannerFacing = st.hasProperty(HorizontalBlock.FACING) ? st.getValue(HorizontalBlock.FACING) : Direction.SOUTH;
        BlockState swapped = ModBlocks.HEARTH_BANNER.defaultBlockState().setValue(HorizontalBlock.FACING, bannerFacing);
        level.setBlock(pos, swapped, 3);

        long day = SettlementService.day(level);
        fort.bannerPos = pos.immutable();
        fort.setCaptured(true);
        fort.setUnderRetake(false);
        fort.ownerSettlement = s.id;
        fort.lastTributeDay = day;
        fort.lastRetakeCheckDay = day;
        if (fort.kind.hasRift() && !fort.isRiftClosed()) {
            FortGarrison.closeWarcampRift(level, fort);
        }
        storage.setDirty();

        Fx.levelUp(level, pos, false);
        level.playSound(null, pos, ModSounds.BELL, SoundSource.BLOCKS, 1.4f, 1.1f);
        level.playSound(null, pos, SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1.0f, 1.0f);

        Component fortName = fort.kind.label();
        Memorials.recordEvent(level, s, ChronicleEntry.KIND_FORT,
                Component.translatable("chronicle.hearthholm.fort_captured", fortName), null,
                s.ownerName, fortName.getString());
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.fort_captured",
                fortName, s.displayName()).withStyle(ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
        return InteractionResult.SUCCESS;
    }

    /** Once-per-second tick for captured outposts: weekly shard tribute and periodic retake attempts. */
    public static void tickOutpost(ServerLevel level, FortData fort, FortStorage storage) {
        if (!fort.isCaptured() || fort.isDropped()) return;
        Settlement s = SettlementService.manager(level).byId(fort.ownerSettlement);
        if (s == null || !s.dimension.equals(level.dimension())) {
            fort.setCaptured(false);
            fort.ownerSettlement = null;
            storage.setDirty();
            return;
        }

        long day = SettlementService.day(level);
        if (day >= fort.lastTributeDay + Balance.FORT_OUTPOST_TRIBUTE_DAYS && level.isLoaded(fort.center)) {
            deliverTribute(level, fort, storage);
        }

        if (fort.isUnderRetake()) {
            // G2.3 (review): with the entities not loaded yet an empty list is not a won defence
            if (!level.isLoaded(fort.center) || !FortGarrison.garrisonChunksLoaded(level, fort)) {
                if (level.getGameTime() >= fort.retakeEndTick) {
                    loseOutpost(level, fort, s, storage);
                }
                return;
            }
            String tag = FortGarrison.TAG_RETAKE + fort.id;
            List<AshbornEntity> attackers = level.getEntitiesOfClass(AshbornEntity.class, fort.worldBox().inflate(48),
                    x -> x.isAlive() && x.entityTags().contains(tag));
            if (attackers.isEmpty()) {
                fort.setUnderRetake(false);
                storage.setDirty();
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.fort_retake_won",
                        fort.kind.label()).withStyle(ChatFormatting.GREEN));
            } else if (level.getGameTime() >= fort.retakeEndTick) {
                for (AshbornEntity a : attackers) a.discard();
                loseOutpost(level, fort, s, storage);
            }
        } else if (day >= fort.lastRetakeCheckDay + Balance.FORT_RETAKE_PERIOD_DAYS && level.isLoaded(fort.center)) {
            fort.lastRetakeCheckDay = day;
            if (level.getRandom().nextInt(100) < Balance.FORT_RETAKE_CHANCE_PERCENT) {
                startRetakeRaid(level, fort, s, storage);
            } else {
                storage.setDirty();
            }
        }
    }

    /** Puts 2..4 rift shards into the outpost's first loaded chest; returns true if added. */
    public static boolean deliverTribute(ServerLevel level, FortData fort, FortStorage storage) {
        Blueprint bp = BlueprintLibrary.fort(fort.kind.id());
        JsonObject meta = BlueprintLibrary.fortMeta(fort.kind.id());
        if (bp == null || meta == null) return false;
        JsonArray chests = meta.getAsJsonArray("chests");
        if (chests == null) return false;

        int min = Math.max(1, Balance.FORT_OUTPOST_SHARDS_MIN);
        int max = Math.max(min, Balance.FORT_OUTPOST_SHARDS_MAX);
        int amount = min + level.getRandom().nextInt(max - min + 1);
        ItemStack tribute = new ItemStack(ModItems.RIFT_SHARD, amount);

        for (JsonElement el : chests) {
            JsonArray p = el.getAsJsonObject().getAsJsonArray("pos");
            BlockPos chestPos = bp.toWorld(fort.stake, fort.facing, p.get(0).getAsInt(), p.get(1).getAsInt(), p.get(2).getAsInt());
            if (!(level.getBlockEntity(chestPos) instanceof RandomizableContainerBlockEntity be)) continue;
            if (insertStack(be, tribute)) {
                be.setChanged();
                fort.lastTributeDay = SettlementService.day(level);
                storage.setDirty();
                return true;
            }
        }
        return false;
    }

    private static boolean insertStack(RandomizableContainerBlockEntity be, ItemStack stack) {
        ItemStack copy = stack.copy();
        for (int i = 0; i < be.getContainerSize() && !copy.isEmpty(); i++) {
            ItemStack cur = be.getItem(i);
            if (!cur.isEmpty() && ItemStack.isSameItemSameComponents(cur, copy) && cur.getCount() < cur.getMaxStackSize()) {
                int add = Math.min(copy.getCount(), cur.getMaxStackSize() - cur.getCount());
                cur.grow(add);
                copy.shrink(add);
            }
        }
        for (int i = 0; i < be.getContainerSize() && !copy.isEmpty(); i++) {
            if (be.getItem(i).isEmpty()) {
                be.setItem(i, copy.copy());
                copy.setCount(0);
            }
        }
        return copy.getCount() < stack.getCount();
    }

    private static void startRetakeRaid(ServerLevel level, FortData fort, Settlement s, FortStorage storage) {
        RandomSource rnd = level.getRandom();
        String tag = FortGarrison.TAG_RETAKE + fort.id;
        int raiders = 3 + rnd.nextInt(2);
        for (int i = 0; i < raiders + 1; i++) {
            int ox = rnd.nextInt(13) - 6, oz = rnd.nextInt(13) - 6;
            BlockPos spawnAt = fort.center.offset(ox, 0, oz);
            EntityType<? extends AshbornEntity> type = i == raiders ? ModEntities.ASH_ARCHER : ModEntities.ASH_RAIDER;
            AshbornEntity e = type.spawn(level, spawnAt, EntitySpawnReason.EVENT);
            if (e != null) {
                e.setPersistenceRequired();
                e.addTag(tag);
                e.setHomeTo(fort.bannerPos, 16);
            }
        }
        fort.setUnderRetake(true);
        fort.retakeEndTick = level.getGameTime() + 24000L;
        storage.setDirty();
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.fort_retake_start",
                fort.kind.label()).withStyle(ChatFormatting.RED));
    }

    public static void onRetakeRaiderDied(ServerLevel level, FortData fort, UUID deadId, FortStorage storage) {
        if (!fort.isUnderRetake()) return;
        String tag = FortGarrison.TAG_RETAKE + fort.id;
        List<AshbornEntity> alive = level.getEntitiesOfClass(AshbornEntity.class, fort.worldBox().inflate(48),
                x -> !x.getUUID().equals(deadId) && x.isAlive() && x.entityTags().contains(tag));
        if (!alive.isEmpty()) return;
        fort.setUnderRetake(false);
        storage.setDirty();
        Settlement s = SettlementService.manager(level).byId(fort.ownerSettlement);
        if (s != null) {
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.fort_retake_won",
                    fort.kind.label()).withStyle(ChatFormatting.GREEN));
        }
    }

    private static void loseOutpost(ServerLevel level, FortData fort, Settlement s, FortStorage storage) {
        if (level.isLoaded(fort.bannerPos) && level.getBlockState(fort.bannerPos).getBlock() instanceof FortDecorBlock) {
            BlockState cur = level.getBlockState(fort.bannerPos);
            Direction facing = cur.hasProperty(HorizontalBlock.FACING) ? cur.getValue(HorizontalBlock.FACING) : Direction.SOUTH;
            level.setBlock(fort.bannerPos, ModBlocks.ASH_WAR_BANNER.defaultBlockState().setValue(HorizontalBlock.FACING, facing), 3);
        }
        fort.setCaptured(false);
        fort.setUnderRetake(false);
        fort.setCleared(false);
        fort.setGarrisonSpawned(false);
        fort.setCaptainDead(!fort.kind.hasCaptain());
        fort.ownerSettlement = null;
        fort.retakeEndTick = -1;
        fort.garrisonIds.clear();
        storage.setDirty();
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.fort_retake_lost",
                fort.kind.label()).withStyle(ChatFormatting.DARK_RED));
    }

    private static @Nullable Settlement nearestManaged(ServerLevel level, ServerPlayer player, BlockPos from) {
        Settlement best = null;
        double bestDist = Double.MAX_VALUE;
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (!s.dimension.equals(level.dimension()) || !SettlementService.canManage(player, s)) continue;
            double d = s.center.distSqr(from);
            if (d < bestDist) {
                bestDist = d;
                best = s;
            }
        }
        return best;
    }
}
