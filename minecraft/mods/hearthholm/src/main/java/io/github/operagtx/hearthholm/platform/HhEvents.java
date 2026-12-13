package io.github.operagtx.hearthholm.platform;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The mod's game hooks, fed by NeoForge events. Handlers keep the shapes the mod used on Fabric
 * (an interaction handler returns {@link InteractionResult#PASS} to let others run; the first other result wins and
 * cancels the vanilla action; an "allow" handler returning {@code false} cancels the damage, death or block break).
 */
public final class HhEvents {
    private HhEvents() {}

    /** A list of listeners. */
    public static final class Hook<T> {
        private final List<T> listeners = new ArrayList<>();
        public void register(T listener) { listeners.add(listener); }
        List<T> all() { return listeners; }
    }

    @FunctionalInterface public interface UseBlock { InteractionResult interact(Player player, Level level, InteractionHand hand, BlockHitResult hit); }
    @FunctionalInterface public interface UseItem { InteractionResult interact(Player player, Level level, InteractionHand hand); }
    @FunctionalInterface public interface AttackBlock { InteractionResult interact(Player player, Level level, InteractionHand hand, BlockPos pos, Direction direction); }
    @FunctionalInterface public interface EntityInteraction { InteractionResult interact(Player player, Level level, InteractionHand hand, Entity entity, @Nullable EntityHitResult hit); }
    @FunctionalInterface public interface BreakBefore { boolean beforeBreak(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity be); }
    @FunctionalInterface public interface BreakAfter { void afterBreak(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity be); }
    @FunctionalInterface public interface AllowDamage { boolean allowDamage(LivingEntity entity, DamageSource source, float amount); }
    @FunctionalInterface public interface AllowDeath { boolean allowDeath(LivingEntity entity, DamageSource source, float amount); }
    @FunctionalInterface public interface AfterDeath { void afterDeath(LivingEntity entity, DamageSource source); }
    @FunctionalInterface public interface AfterDamage { void afterDamage(LivingEntity entity, DamageSource source, float baseDamage, float damageTaken, boolean blocked); }
    @FunctionalInterface public interface EntityInLevel { void on(Entity entity, ServerLevel level); }
    @FunctionalInterface public interface ChunkLoad { void onLoad(ServerLevel level, LevelChunk chunk, boolean generated); }
    @FunctionalInterface public interface Commands_ { void register(CommandDispatcher<CommandSourceStack> dispatcher, CommandBuildContext ctx, Commands.CommandSelection env); }

    public static final Hook<Consumer<MinecraftServer>> SERVER_TICK_END = new Hook<>();
    public static final Hook<Consumer<MinecraftServer>> SERVER_STOPPED = new Hook<>();
    public static final Hook<Consumer<ServerPlayer>> PLAYER_JOIN = new Hook<>();
    public static final Hook<UseBlock> USE_BLOCK = new Hook<>();
    public static final Hook<UseItem> USE_ITEM = new Hook<>();
    public static final Hook<AttackBlock> ATTACK_BLOCK = new Hook<>();
    public static final Hook<EntityInteraction> ATTACK_ENTITY = new Hook<>();
    public static final Hook<EntityInteraction> USE_ENTITY = new Hook<>();
    public static final Hook<BreakBefore> BREAK_BEFORE = new Hook<>();
    public static final Hook<BreakAfter> BREAK_AFTER = new Hook<>();
    public static final Hook<AllowDamage> ALLOW_DAMAGE = new Hook<>();
    public static final Hook<AllowDeath> ALLOW_DEATH = new Hook<>();

    /** Runs the ALLOW_DEATH listeners: false = a listener saved the entity (it set the health itself). */
    public static boolean allowDeath(net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.damagesource.DamageSource source) {
        float amount = 0f;   // NeoForge's death event carries no amount; no handler of the mod reads it
        for (var l : ALLOW_DEATH.all()) if (!l.allowDeath(entity, source, amount)) return false;
        return true;
    }
    public static final Hook<AfterDeath> AFTER_DEATH = new Hook<>();
    public static final Hook<AfterDamage> AFTER_DAMAGE = new Hook<>();
    public static final Hook<EntityInLevel> ENTITY_LOAD = new Hook<>();
    public static final Hook<EntityInLevel> ENTITY_UNLOAD = new Hook<>();
    public static final Hook<ChunkLoad> CHUNK_LOAD = new Hook<>();
    public static final Hook<Commands_> COMMANDS = new Hook<>();

    /** Entities that joined a level this tick: their load hooks run once they are fully in the world. */
    private static final ArrayDeque<Entity> JOINED = new ArrayDeque<>();

    /** Subscribes the dispatchers on the game bus. */
    public static void init(IEventBus game) {
        game.addListener((ServerTickEvent.Post e) -> {
            drainJoined();
            for (var l : SERVER_TICK_END.all()) l.accept(e.getServer());
        });
        game.addListener((ServerStoppedEvent e) -> {
            JOINED.clear();
            for (var l : SERVER_STOPPED.all()) l.accept(e.getServer());
        });
        game.addListener((PlayerEvent.PlayerLoggedInEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer sp) for (var l : PLAYER_JOIN.all()) l.accept(sp);
        });
        game.addListener((PlayerInteractEvent.RightClickBlock e) -> {
            for (var l : USE_BLOCK.all()) {
                InteractionResult r = l.interact(e.getEntity(), e.getLevel(), e.getHand(), e.getHitVec());
                if (r != InteractionResult.PASS) { e.setCanceled(true); e.setCancellationResult(r); return; }
            }
        });
        game.addListener((PlayerInteractEvent.RightClickItem e) -> {
            for (var l : USE_ITEM.all()) {
                InteractionResult r = l.interact(e.getEntity(), e.getLevel(), e.getHand());
                if (r != InteractionResult.PASS) { e.setCanceled(true); e.setCancellationResult(r); return; }
            }
        });
        game.addListener((PlayerInteractEvent.LeftClickBlock e) -> {
            if (e.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
            Direction face = e.getFace() == null ? Direction.UP : e.getFace();
            for (var l : ATTACK_BLOCK.all()) {
                if (l.interact(e.getEntity(), e.getLevel(), e.getHand(), e.getPos(), face) != InteractionResult.PASS) { e.setCanceled(true); return; }
            }
        });
        game.addListener((AttackEntityEvent e) -> {
            Player p = e.getEntity();
            for (var l : ATTACK_ENTITY.all()) {
                if (l.interact(p, p.level(), InteractionHand.MAIN_HAND, e.getTarget(), null) != InteractionResult.PASS) { e.setCanceled(true); return; }
            }
        });
        game.addListener((PlayerInteractEvent.EntityInteract e) -> {
            EntityHitResult hit = new EntityHitResult(e.getTarget(), e.getLocation());
            for (var l : USE_ENTITY.all()) {
                InteractionResult r = l.interact(e.getEntity(), e.getLevel(), e.getHand(), e.getTarget(), hit);
                if (r != InteractionResult.PASS) { e.setCanceled(true); e.setCancellationResult(r); return; }
            }
        });
        game.addListener((net.neoforged.neoforge.event.level.block.BreakBlockEvent e) -> {
            if (!(e.getLevel() instanceof Level level)) return;
            BlockEntity be = level.getBlockEntity(e.getPos());
            for (var l : BREAK_BEFORE.all()) {
                if (!l.beforeBreak(level, e.getPlayer(), e.getPos(), e.getState(), be)) { e.setCanceled(true); return; }
            }
        });
        game.addListener((net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent e) -> {   // WAR3: only ladders in a town under assault
            if (e.getLevel() instanceof Level level && !level.isClientSide()
                    && (!io.github.operagtx.hearthholm.town.war.WarRules.allowPlace(e.getEntity(), level, e.getPos(), e.getPlacedBlock())
                    || e.getEntity() instanceof Player pl && !io.github.operagtx.hearthholm.town.protect.Protection.mayBuild(level, pl, e.getPos(), true))) e.setCanceled(true);   // PROT1
        });
        game.addListener((LivingIncomingDamageEvent e) -> {
            if (e.getEntity().level().isClientSide()) return;
            e.setAmount(io.github.operagtx.hearthholm.town.war.WarRules.scaleDamage(e.getEntity(), e.getSource(), e.getAmount()));   // WAR3: hungry soldiers
            for (var l : ALLOW_DAMAGE.all()) {
                if (!l.allowDamage(e.getEntity(), e.getSource(), e.getAmount())) { e.setCanceled(true); return; }
            }
        });
        game.addListener(EventPriority.HIGH, (LivingDeathEvent e) -> {
            if (e.getEntity().level().isClientSide()) return;
            // settlers ask first thing in their own die() (it records the death before calling super.die, where this event fires)
            if (e.getEntity() instanceof io.github.operagtx.hearthholm.entity.SettlerEntity) return;
            if (!allowDeath(e.getEntity(), e.getSource())) e.setCanceled(true);
        });
        // AFTER_DEATH fires after the drops are in the world, as Fabric's did: LivingEntityDeathMixin calls fireAfterDeath from
        // LivingEntity.die; a player (whose die() is its own) still goes through the death event.
        game.addListener(EventPriority.LOWEST, (LivingDeathEvent e) -> {
            if (e.isCanceled() || e.getEntity().level().isClientSide() || !(e.getEntity() instanceof net.minecraft.server.level.ServerPlayer)) return;
            fireAfterDeath(e.getEntity(), e.getSource());
        });
        game.addListener((LivingDamageEvent.Post e) -> {
            if (e.getEntity().level().isClientSide()) return;
            boolean blocked = e.getBlockedDamage() > 0f;
            for (var l : AFTER_DAMAGE.all()) l.afterDamage(e.getEntity(), e.getSource(), e.getOriginalDamage(), e.getInflictedDamage(), blocked);
        });
        game.addListener((EntityJoinLevelEvent e) -> {
            if (!e.getLevel().isClientSide()) JOINED.add(e.getEntity());
        });
        game.addListener((EntityLeaveLevelEvent e) -> {
            if (e.getLevel() instanceof ServerLevel sl) for (var l : ENTITY_UNLOAD.all()) l.on(e.getEntity(), sl);
        });
        game.addListener((ChunkEvent.Load e) -> {
            if (e.getLevel() instanceof ServerLevel sl && e.getChunk() instanceof LevelChunk chunk)
                for (var l : CHUNK_LOAD.all()) l.onLoad(sl, chunk, e.isNewChunk());
        });
        game.addListener((RegisterCommandsEvent e) -> {
            for (var l : COMMANDS.all()) l.register(e.getDispatcher(), e.getBuildContext(), e.getCommandSelection());
        });
    }

    /** Called by {@code LivingEntityDeathMixin} once a mob died and its loot dropped (and for players by the death event). */
    public static void fireAfterDeath(net.minecraft.world.entity.LivingEntity entity, net.minecraft.world.damagesource.DamageSource source) {
        for (var l : AFTER_DEATH.all()) l.afterDeath(entity, source);
    }

    /** Called by {@code ServerPlayerGameModeMixin} once a player really broke a block. */
    public static void fireBreakAfter(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity be) {
        for (var l : BREAK_AFTER.all()) l.afterBreak(level, player, pos, state, be);
    }

    /** Runs the attack-block handlers like a real left click would (first non-PASS result wins); for tests. */
    public static InteractionResult invokeAttackBlock(Player player, Level level, InteractionHand hand, BlockPos pos, Direction direction) {
        for (var l : ATTACK_BLOCK.all()) {
            InteractionResult r = l.interact(player, level, hand, pos, direction);
            if (r != InteractionResult.PASS) return r;
        }
        return InteractionResult.PASS;
    }

    /** Runs the before-break handlers; {@code false} = the break would be cancelled. For tests. */
    public static boolean invokeBreakBefore(Level level, Player player, BlockPos pos, BlockState state, @Nullable BlockEntity be) {
        for (var l : BREAK_BEFORE.all()) if (!l.beforeBreak(level, player, pos, state, be)) return false;
        return true;
    }

    private static void drainJoined() {
        Entity e;
        while ((e = JOINED.poll()) != null) {
            if (e.isRemoved() || !(e.level() instanceof ServerLevel sl)) continue;
            for (var l : ENTITY_LOAD.all()) {
                l.on(e, sl);
                if (e.isRemoved()) break;
            }
        }
    }
}
