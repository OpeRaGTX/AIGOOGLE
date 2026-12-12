package io.github.operagtx.hearthholm.town.war;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Wave WAR3: the rules of a town under assault.
 * <ul>
 *   <li>Civilians are never hurt: no player or raider can damage a non-military resident of a town under assault.</li>
 *   <li>A hungry soldier (on a campaign, food below 4) deals a quarter less damage.</li>
 *   <li>Inside a town under assault only doors, palisade gates and palisade may be broken (written down for repair),
 *   and only ladders may be placed (creative mode is exempt).</li>
 *   <li>Everything of a fallen fighter drops (equipment too), lasts 10 minutes and is marked as a battlefield drop.</li>
 * </ul>
 */
public final class WarRules {
    public static final float HUNGRY_FOOD = 4f, HUNGRY_FACTOR = 0.75f;
    public static final int DROP_LIFESPAN = 12000;

    private WarRules() {}

    public static void register() {
        HhEvents.ALLOW_DAMAGE.register(WarRules::allowDamage);
        HhEvents.BREAK_BEFORE.register(WarRules::allowBreak);
    }

    static boolean allowDamage(LivingEntity victim, net.minecraft.world.damagesource.DamageSource src, float amount) {
        if (!(victim instanceof SettlerEntity s) || !(victim.level() instanceof ServerLevel sl)) return true;
        if (s.isCombatant() && !s.isChild()) return true;
        Entity by = src.getEntity();
        boolean raider = by instanceof Player || by instanceof SettlerEntity e && e.onCampaign();
        return !raider || Assault.against(sl.getServer(), s.settlementId()) == null;
    }

    /** A quarter less damage from a hungry soldier. */
    public static float scaleDamage(LivingEntity victim, net.minecraft.world.damagesource.DamageSource src, float amount) {
        if (src.getEntity() instanceof SettlerEntity e && e.onCampaign() && e.food() < HUNGRY_FOOD) return amount * HUNGRY_FACTOR;
        return amount;
    }

    private static @Nullable Settlement besieged(Level level, BlockPos pos) {
        if (!(level instanceof ServerLevel sl)) return null;
        Settlement s = SettlementService.manager(sl).at(sl.dimension(), pos);
        return s != null && Assault.against(sl.getServer(), s.id) != null ? s : null;
    }

    /** Whether a player may break this block here (no side effects). */
    public static boolean mayBreak(Level level, @Nullable Player player, BlockPos pos, BlockState state) {
        if (player == null || player.isCreative() || player.isSpectator()) return true;
        return besieged(level, pos) == null || Assault.breakable(state);
    }

    static boolean allowBreak(Level level, Player player, BlockPos pos, BlockState state, net.minecraft.world.level.block.entity.@Nullable BlockEntity be) {
        if (!mayBreak(level, player, pos, state)) {
            if (player instanceof ServerPlayer sp) sp.sendSystemMessage(Component.translatable("message.hearthholm.war_no_break").withStyle(ChatFormatting.RED), true);
            return false;
        }
        Settlement s = player == null || player.isCreative() ? null : besieged(level, pos);
        if (s != null) Repairs.record(((ServerLevel) level).getServer(), s.id, (ServerLevel) level, pos);
        return true;
    }

    /** Only ladders go up in a town under assault. */
    public static boolean allowPlace(@Nullable Entity who, Level level, BlockPos pos, BlockState placed) {
        if (!(who instanceof Player p) || p.isCreative() || p.isSpectator()) return true;
        if (placed.getBlock() instanceof LadderBlock) return true;
        if (besieged(level, pos) == null) return true;
        if (p instanceof ServerPlayer sp) sp.sendSystemMessage(Component.translatable("message.hearthholm.war_no_place").withStyle(ChatFormatting.RED), true);
        return false;
    }

    /** The war a fallen fighter belongs to (its campaign, or the assault on its town), or null. */
    public static @Nullable UUID warOf(ServerLevel level, SettlerEntity e) {
        if (e.campaignId() != null) return e.campaignId();
        return Assault.onDefenderDeath(level, e);
    }

    /** A battlefield drop: 10 minutes on the ground, collected by the side holding the field. */
    public static void markDrop(@Nullable ItemEntity it, UUID campaign) {
        if (it == null) return;
        it.addTag(Assault.DROP_TAG + campaign);
        it.lifespan = DROP_LIFESPAN;
    }
}
