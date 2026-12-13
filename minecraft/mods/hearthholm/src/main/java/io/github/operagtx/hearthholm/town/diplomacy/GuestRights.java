package io.github.operagtx.hearthholm.town.diplomacy;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.MarketStallBlock;
import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.block.TradingPostBlock;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.trader.TraderEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave V1: per-settlement guest permissions for visiting players (does not affect settlers, councils, or raids).
 */
public final class GuestRights {
    public static final int DOORS = 1;
    public static final int TRADE = 2;
    public static final int CHESTS = 4;
    public static final int BUILD = 8;
    public static final int ANIMALS = 16;
    public static final int ALL_BITS = DOORS | TRADE | CHESTS | BUILD | ANIMALS;
    public static final int[] BITS = {DOORS, TRADE, CHESTS, BUILD, ANIMALS};

    public static final int DEFAULT_FRIENDS = DOORS | TRADE;
    public static final int DEFAULT_OTHERS = DOORS | TRADE;   // PROT1: strangers walk through doors and gates by default

    public record Mask(int friends, int others) {
        public static final Mask DEFAULT = new Mask(DEFAULT_FRIENDS, DEFAULT_OTHERS);

        public static final Codec<Mask> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.optionalFieldOf("friends", DEFAULT_FRIENDS).forGetter(Mask::friends),
                Codec.INT.optionalFieldOf("others", DEFAULT_OTHERS).forGetter(Mask::others)
        ).apply(i, (f, o) -> new Mask(f & ALL_BITS, o & ALL_BITS)));

        public boolean has(boolean friend, int bit) {
            int mask = friend ? friends : others;
            return (mask & bit) != 0;
        }

        public Mask withToggled(boolean friend, int bit) {
            if ((bit & ALL_BITS) == 0 || Integer.bitCount(bit) != 1) return this;
            return friend ? new Mask(friends ^ bit, others) : new Mask(friends, others ^ bit);
        }
    }

    private static final long DENY_COOLDOWN_TICKS = 40L;
    private static final Map<UUID, Long> LAST_DENY = new HashMap<>();

    private GuestRights() {}

    public static void reset() {
        LAST_DENY.clear();
    }

    private static boolean canManage(Player player, Settlement town) {
        return player instanceof ServerPlayer sp && SettlementService.canManage(sp, town);
    }

    public static boolean allowed(ServerLevel level, Player player, Settlement town, int bit) {
        if (player.isCreative() || canManage(player, town)) return true;
        if (io.github.operagtx.hearthholm.town.protect.Guests.get(level.getServer()).is(town.id, player.getUUID())) return true;   // PROT1 guests (warehouse checked by Protection)
        boolean friend = Diplomacy.isFriendWith(level.getServer(), town, player.getUUID());
        return town.guestRights.has(friend, bit);
    }

    private static void deny(Player player, String key) {
        if (!(player instanceof ServerPlayer sp)) return;
        long now = sp.level().getGameTime();
        Long last = LAST_DENY.get(sp.getUUID());
        if (last != null && now - last < DENY_COOLDOWN_TICKS) return;
        LAST_DENY.put(sp.getUUID(), now);
        sp.sendOverlayMessage(Component.translatable("message.hearthholm." + key).withStyle(ChatFormatting.RED));
    }

    private static void denyBit(Player player, int bit) {
        deny(player, "guest_denied_" + bit);
    }

    public static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide() || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        if (player.isCreative()) return InteractionResult.PASS;
        BlockPos pos = hit.getBlockPos();
        Settlement town = SettlementManager.get(sl.getServer()).at(sl.dimension(), pos);
        if (town == null || canManage(player, town)) return InteractionResult.PASS;

        BlockState state = sl.getBlockState(pos);
        var block = state.getBlock();
        // V1 review: sneaking with empty hands still uses the block in vanilla, so it must not skip the checks
        boolean usesBlock = !player.isSecondaryUseActive()
                || (player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty());
        if (usesBlock) {
            if (block instanceof DoorBlock || block instanceof TrapDoorBlock
                    || block instanceof FenceGateBlock || block instanceof PalisadeGateBlock
                    || block instanceof io.github.operagtx.hearthholm.block.LampPostBlock || block instanceof io.github.operagtx.hearthholm.block.LitLanternBlock) {   // wave U1: lamps
                if (!allowed(sl, player, town, DOORS)) {
                    denyBit(player, DOORS);
                    return InteractionResult.FAIL;
                }
                return InteractionResult.PASS;
            }
            if (block instanceof MarketStallBlock || block instanceof TradingPostBlock) {
                if (!allowed(sl, player, town, TRADE)) {
                    denyBit(player, TRADE);
                    return InteractionResult.FAIL;
                }
                return InteractionResult.PASS;
            }
            if (sl.getBlockEntity(pos) instanceof Container) {
                if (!allowed(sl, player, town, CHESTS)) {
                    denyBit(player, CHESTS);
                    return InteractionResult.FAIL;
                }
                return InteractionResult.PASS;
            }
        }
        if (player.getItemInHand(hand).getItem() instanceof BlockItem) {
            if (!allowed(sl, player, town, BUILD)) {
                denyBit(player, BUILD);
                return InteractionResult.FAIL;
            }
        }
        return InteractionResult.PASS;
    }

    public static boolean onBreakBlock(Level level, Player player, BlockPos pos) {
        if (level.isClientSide() || !(level instanceof ServerLevel sl)) return true;
        if (player.isCreative()) return true;
        Settlement town = SettlementManager.get(sl.getServer()).at(sl.dimension(), pos);
        if (town == null || canManage(player, town)) return true;
        if (!allowed(sl, player, town, BUILD)) {
            denyBit(player, BUILD);
            return false;
        }
        return true;
    }

    public static InteractionResult onAttackEntity(Player player, Level level, InteractionHand hand, Entity entity,
                                                   @Nullable EntityHitResult hit) {
        if (level.isClientSide() || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        if (entity instanceof SettlerEntity se && isForeignResidentOrHelper(sl, player, se)) {
            deny(player, "guest_denied_resident");
            return InteractionResult.FAIL;
        }
        if (player.isCreative()) return InteractionResult.PASS;
        if (entity instanceof Animal) {
            Settlement town = SettlementManager.get(sl.getServer()).at(sl.dimension(), entity.blockPosition());
            if (town != null && !canManage(player, town) && !allowed(sl, player, town, ANIMALS)) {
                denyBit(player, ANIMALS);
                return InteractionResult.FAIL;
            }
        }
        return InteractionResult.PASS;
    }

    public static InteractionResult onUseEntity(Player player, Level level, InteractionHand hand, Entity entity,
                                                @Nullable EntityHitResult hit) {
        if (level.isClientSide() || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        if (player.isCreative()) return InteractionResult.PASS;
        Settlement town = SettlementManager.get(sl.getServer()).at(sl.dimension(), entity.blockPosition());
        if (town == null || canManage(player, town)) return InteractionResult.PASS;

        if (entity instanceof TraderEntity) {
            if (!allowed(sl, player, town, TRADE)) {
                denyBit(player, TRADE);
                return InteractionResult.FAIL;
            }
        } else if (entity instanceof Animal) {
            if (!allowed(sl, player, town, ANIMALS)) {
                denyBit(player, ANIMALS);
                return InteractionResult.FAIL;
            }
        }
        return InteractionResult.PASS;
    }

    /** Peaceful V1: players cannot hurt residents or allied helpers of another town via arrows or stray blows either. */
    public static boolean blocksResidentDamage(SettlerEntity victim, DamageSource source) {
        if (!(victim.level() instanceof ServerLevel sl)) return false;
        Entity attacker = source.getEntity();
        if (!(attacker instanceof Player p)) return false;
        return isForeignResidentOrHelper(sl, p, victim);
    }

    private static boolean isForeignResidentOrHelper(ServerLevel level, Player player, SettlerEntity se) {
        Settlement home = se.settlement();
        if (home != null) {
            return !canManage(player, home);
        }
        if (Aid.isHelper(se)) {
            UUID fromId = Aid.fromTownOf(se);
            Settlement from = fromId == null ? null : SettlementManager.get(level.getServer()).byId(fromId);
            return from == null || !canManage(player, from);
        }
        return false;
    }
}
