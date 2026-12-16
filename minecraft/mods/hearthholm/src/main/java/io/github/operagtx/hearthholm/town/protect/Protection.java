package io.github.operagtx.hearthholm.town.protect;

import io.github.operagtx.hearthholm.block.*;
import io.github.operagtx.hearthholm.settlement.Civic;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState;
import io.github.operagtx.hearthholm.town.diplomacy.Diplomacy;
import io.github.operagtx.hearthholm.world.capital.CapitalGames;
import io.github.operagtx.hearthholm.world.capital.CapitalGuard;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import io.github.operagtx.hearthholm.world.village.VillageData;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.minecraft.util.TriState;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * PROT1: the land of a player town (and of an NPC village) outside a raid.
 * <ul>
 *   <li>Founder and co-owners: everything.</li>
 *   <li>Guests ({@link Guests}): build and break, use everything but the warehouse chests, the warehouse ledger and the
 *       war table.</li>
 *   <li>Players of a town in union ({@code Diplomacy.UNION}) with this one, or allied with the NPC village: as strangers,
 *       plus crafting tables, anvils and beds.</li>
 *   <li>Strangers: walk, open doors, gates and trapdoors, talk and trade (settlers, traders, the market stall, the trading
 *       post, boards, seats, the memorial, the town hall desk). They cannot break, place, open containers or work
 *       blocks, use the war table, hit or handle the town's animals, item frames and armour stands, pour or fill buckets,
 *       or use items that change blocks (flint and steel, fire charges, axes, shovels, hoes, bone meal, spawn eggs).</li>
 * </ul>
 * Not protected: anything while the town is under assault ({@code WarRules} governs then), an NPC village during its
 * raid or in ruins, creative and spectator players, fake players of machines. Explosions and fire act as in vanilla.
 */
public final class Protection {
    public enum Role { FREE, OWNER, GUEST, ALLY, STRANGER }

    /** Whose land a position is and what this player is there. */
    public record Land(Role role, Component name, @Nullable Settlement town) {}

    private static final Land FREE = new Land(Role.FREE, Component.empty(), null);
    private static final Map<UUID, Long> LAST_SAY = new HashMap<>();

    private Protection() {}

    public static void register() {
        io.github.operagtx.hearthholm.platform.HhEvents.BREAK_BEFORE.register((level, player, pos, state, be) -> mayBuild(level, player, pos, true));
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, Protection::onUseBlock);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, Protection::onUseItem);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, Protection::onUseEntity);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, Protection::onAttack);
    }

    public static Land land(Level level, @Nullable Player p, BlockPos pos) {
        if (!(level instanceof ServerLevel sl) || p == null || p.isSpectator()) return FREE;
        if (CapitalGuard.protects(sl, pos)) {
            if (p.isCreative() && p instanceof ServerPlayer sp && !(p instanceof FakePlayer)
                    && Commands.LEVEL_GAMEMASTERS.check(sp.permissions())) return FREE;
            return new Land(Role.ALLY, CapitalGuard.name(), null);
        }
        if (p.isCreative() || p instanceof FakePlayer) return FREE;
        var server = sl.getServer();
        Settlement s = SettlementManager.get(server).at(sl.dimension(), pos);
        if (s != null) {
            if (io.github.operagtx.hearthholm.town.war.Assault.against(server, s.id) != null) return FREE;
            UUID id = p.getUUID();
            if (id.equals(s.owner)) return new Land(Role.OWNER, s.displayName(), s);
            for (Civic.CoOwner c : s.civic.coOwners) if (c.id().equals(id)) return new Land(Role.OWNER, s.displayName(), s);
            if (Guests.get(server).is(s.id, id)) return new Land(Role.GUEST, s.displayName(), s);
            DiplomacyState d = DiplomacyState.get(server);
            for (Settlement mine : SettlementManager.get(server).all()) {
                if (mine == s || !manages(mine, id)) continue;
                DiplomacyState.Pact pact = d.pact(mine.id, s.id);
                if (pact != null && pact.level() >= Diplomacy.UNION) return new Land(Role.ALLY, s.displayName(), s);
            }
            return new Land(Role.STRANGER, s.displayName(), s);
        }
        if (sl.dimension() != Level.OVERWORLD) return FREE;
        for (VillageData v : NeighbourState.get(server).all()) {
            if (!v.isBuilt() || v.isRuins() || v.isDropped() || v.isRaidActive()) continue;
            if (!v.worldBox().inflate(4, 8, 4).contains(net.minecraft.world.phys.Vec3.atCenterOf(pos))) continue;
            for (Settlement mine : SettlementManager.get(server).all())
                if (manages(mine, p.getUUID()) && v.isAlly(mine.id)) return new Land(Role.ALLY, v.displayName(), null);
            return new Land(Role.STRANGER, v.displayName(), null);
        }
        return FREE;
    }

    private static boolean manages(Settlement s, UUID id) {
        if (id.equals(s.owner)) return true;
        for (Civic.CoOwner c : s.civic.coOwners) if (c.id().equals(id)) return true;
        return false;
    }

    private static boolean canBuild(Role r) {
        return r == Role.FREE || r == Role.OWNER || r == Role.GUEST;
    }

    /** May this player break (or place) a block here? Tells the player why not. */
    public static boolean mayBuild(Level level, @Nullable Player p, BlockPos pos, boolean say) {
        Land l = land(level, p, pos);
        if (canBuild(l.role) || granted(level, p, l, io.github.operagtx.hearthholm.town.diplomacy.GuestRights.BUILD)) return true;
        if (say) deny(p, l);
        return false;
    }

    /** The town owner's V1 guest rights ({@code GuestRights}) still grant what they grant on top of PROT1. */
    private static boolean granted(Level level, @Nullable Player p, Land l, int bit) {
        return l.town != null && p != null && level instanceof ServerLevel sl
                && io.github.operagtx.hearthholm.town.diplomacy.GuestRights.allowed(sl, p, l.town, bit);
    }

    private static void deny(@Nullable Player p, Land l) {
        if (!(p instanceof ServerPlayer sp)) return;
        long now = sp.level().getGameTime();
        Long last = LAST_SAY.get(sp.getUUID());
        if (last != null && now - last < 40 && now >= last) return;
        LAST_SAY.put(sp.getUUID(), now);
        if (LAST_SAY.size() > 256) LAST_SAY.clear();
        sp.sendSystemMessage(Component.translatable("message.hearthholm.protected", l.name).withStyle(ChatFormatting.RED), true);
    }

    /** Blocks every visitor may use: doors and gates, trade, boards, seats. */
    public static boolean publicBlock(BlockState st) {
        Block b = st.getBlock();
        return b == io.github.operagtx.hearthholm.registry.ModBlocks.SIGNPOST
                || b instanceof DoorBlock || b instanceof FenceGateBlock || b instanceof TrapDoorBlock
                || b instanceof MarketStallBlock || b instanceof TradingPostBlock || b instanceof AuctionTableBlock || b instanceof StateTreasuryBlock || b instanceof BulletinBoardBlock
                || b instanceof NoticeBoardBlock || b instanceof OrderBoardBlock || b instanceof SeatBlock
                || b instanceof MemorialStoneBlock || b instanceof TownHallDeskBlock || b instanceof SettlementBannerBlock
                || b instanceof io.github.operagtx.hearthholm.block.TournamentTableBlock || b instanceof net.minecraft.world.level.block.LecternBlock;
    }

    /** Extra blocks for players of an allied town. */
    public static boolean allyBlock(BlockState st) {
        Block b = st.getBlock();
        return b instanceof CraftingTableBlock || b instanceof AnvilBlock || b instanceof BedBlock;
    }

    /** Items whose use on a block changes the world. */
    public static boolean changesWorld(ItemStack it) {
        Item i = it.getItem();
        return i instanceof BlockItem || i instanceof BucketItem || i instanceof SolidBucketItem || i instanceof FlintAndSteelItem
                || i instanceof FireChargeItem || it.is(net.minecraft.tags.ItemTags.AXES) || it.is(net.minecraft.tags.ItemTags.SHOVELS) || it.is(net.minecraft.tags.ItemTags.HOES)
                || i instanceof BoneMealItem || i instanceof SpawnEggItem || i instanceof ArmorStandItem || i instanceof HangingEntityItem
                || i instanceof MinecartItem || i instanceof BoatItem || i instanceof EndCrystalItem || i instanceof LeadItem;
    }

    /** May this player use the block at {@code pos} (right click)? */
    public static boolean mayUse(Level level, Player p, BlockPos pos, BlockState st) {
        Land l = land(level, p, pos);
        return switch (l.role) {
            case FREE, OWNER -> true;
            case GUEST -> !(st.getBlock() instanceof WarTableBlock) && !(st.getBlock() instanceof WarehouseLedgerBlock)
                    && (l.town == null || !l.town.storagePositions().contains(pos));
            case ALLY -> publicBlock(st) || allyBlock(st) || chestGranted(level, p, pos, l);
            case STRANGER -> publicBlock(st) || chestGranted(level, p, pos, l);
        };
    }

    private static boolean chestGranted(Level level, Player p, BlockPos pos, Land l) {
        return level.getBlockEntity(pos) instanceof net.minecraft.world.Container && granted(level, p, l, io.github.operagtx.hearthholm.town.diplomacy.GuestRights.CHESTS);
    }

    private static void onUseBlock(PlayerInteractEvent.RightClickBlock e) {
        Level level = e.getLevel();
        if (level.isClientSide()) return;
        Player p = e.getEntity();
        BlockPos pos = e.getPos();
        Land l = land(level, p, pos);
        if (l.role == Role.FREE || l.role == Role.OWNER) return;
        BlockState st = level.getBlockState(pos);
        boolean blockOk = mayUse(level, p, pos, st);
        boolean itemOk = canBuild(l.role) || !changesWorld(e.getItemStack()) || granted(level, p, l, io.github.operagtx.hearthholm.town.diplomacy.GuestRights.BUILD);
        if (!blockOk) e.setUseBlock(TriState.FALSE);
        if (!itemOk) e.setUseItem(TriState.FALSE);
        if (!blockOk && interactive(level, pos, st) || !itemOk) deny(p, l);
    }

    /** Whether right-clicking this block would do something (so a refusal deserves a message). */
    private static boolean interactive(Level level, BlockPos pos, BlockState st) {
        return level.getBlockEntity(pos) != null || allyBlock(st) || st.getBlock() instanceof WarTableBlock
                || st.getBlock() instanceof WorkshopBlock || st.getBlock() instanceof io.github.operagtx.hearthholm.worksite.WorkSiteBlock
                || st.getBlock() instanceof AlarmBellBlock || st.getBlock() instanceof ButtonBlock || st.getBlock() instanceof LeverBlock;
    }

    private static void onUseItem(PlayerInteractEvent.RightClickItem e) {
        Level level = e.getLevel();
        if (level.isClientSide()) return;
        Item i = e.getItemStack().getItem();
        if (!(i instanceof BucketItem) && !(i instanceof SolidBucketItem) && !(i instanceof FireChargeItem)) return;
        Player p = e.getEntity();
        HitResult hit = p.pick(p.blockInteractionRange(), 0f, true);
        BlockPos at = hit instanceof BlockHitResult bh ? bh.getBlockPos() : p.blockPosition();
        if (!mayBuild(level, p, at, true) || hit instanceof BlockHitResult bh2 && !mayBuild(level, p, bh2.getBlockPos().relative(bh2.getDirection()), true)) {
            e.setCanceled(true);
            e.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
        }
    }

    /** Town animals, item frames and armour stands are not for strangers to handle; settlers and traders are. */
    private static boolean guarded(Entity t) {
        return t instanceof Animal || t instanceof HangingEntity || t instanceof ArmorStand;
    }

    private static boolean mayTouch(Player p, Entity t) {
        if (!guarded(t)) return true;
        if (t instanceof net.minecraft.world.entity.OwnableEntity o && o.getOwner() == p) return true;   // one's own pet or horse
        Land l = land(t.level(), p, t.blockPosition());
        if (canBuild(l.role) || t instanceof Animal && granted(t.level(), p, l, io.github.operagtx.hearthholm.town.diplomacy.GuestRights.ANIMALS)) return true;
        deny(p, l);
        return false;
    }

    private static void onUseEntity(PlayerInteractEvent.EntityInteract e) {
        if (e.getLevel().isClientSide()) return;
        // Guests may ride the capital's public horses, not handle other livestock or access tack by sneaking.
        if (CapitalGames.isRaceHorse(e.getTarget()) && !e.getEntity().isSecondaryUseActive()
                && e.getItemStack().isEmpty()) return;
        if (mayTouch(e.getEntity(), e.getTarget())) return;
        e.setCanceled(true);
        e.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
    }

    private static void onAttack(AttackEntityEvent e) {
        if (e.getEntity().level().isClientSide() || mayTouch(e.getEntity(), e.getTarget())) return;
        e.setCanceled(true);
    }
}
