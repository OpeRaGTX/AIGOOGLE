package io.github.operagtx.hearthholm.entity.golem;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** G1: making golems from their hearts, the golem screen's orders, and the soft landing of players a wooden golem hurls. */
public final class Golems {
    private Golems() {}

    /** Players in flight after a wooden golem's throw: id -> game time of the throw. No fall damage until they land. */
    private static final Map<UUID, Long> HURLED = new HashMap<>();

    public static void init() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) ->
                !(victim instanceof ServerPlayer p && HURLED.containsKey(p.getUUID()) && (source.is(DamageTypeTags.IS_FALL) || source.is(net.minecraft.world.damagesource.DamageTypes.FLY_INTO_WALL))));
        ServerTickEvents.END_SERVER_TICK.register(Golems::tick);
    }

    /** The last rider hurl (tests and the log): who, from where, the planned distance and launch speed. */
    public record Hurl(UUID player, net.minecraft.world.phys.Vec3 from, double distance, double speed) {}
    public static @Nullable Hurl lastHurl;

    public static void markHurled(ServerPlayer p) {
        HURLED.put(p.getUUID(), p.level().getGameTime());
    }

    public static boolean isHurled(ServerPlayer p) { return HURLED.containsKey(p.getUUID()); }

    private static void tick(MinecraftServer server) {
        if (HURLED.isEmpty()) return;
        for (Iterator<Map.Entry<UUID, Long>> it = HURLED.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) { it.remove(); continue; }
            long flown = p.level().getGameTime() - e.getValue();
            if (flown > 6 && (p.onGround() || p.isInWater() || p.isPassenger() || p.getAbilities().flying) || flown > 1200 || flown < 0) {
                p.resetFallDistance();
                if (flown > 6 && p.onGround()) ((ServerLevel) p.level()).sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.1, p.getZ(), 12, 0.4, 0.05, 0.4, 0.02);
                it.remove();
            } else if (flown % 2 == 0) {
                ((ServerLevel) p.level()).sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.5, p.getZ(), 1, 0.1, 0.1, 0.1, 0.0);
            }
        }
    }

    // ---- hearts ------------------------------------------------------------------------------------------------------

    public static EntityType<? extends TownGolemEntity> typeOf(GolemKind kind) {
        return switch (kind) {
            case PET -> ModEntities.PET_GOLEM;
            case FLOWER -> ModEntities.FLOWER_GOLEM;
            case GIANT -> ModEntities.GIANT_GOLEM;
            case RIFT -> ModEntities.RIFT_GOLEM;
            case WOOD -> ModEntities.WOOD_GOLEM;
        };
    }

    /**
     * A heart used on the ground at {@code at}: the pet stands up anywhere for its master; a town golem only inside a town
     * the player may manage. Returns the golem or null (the player is told why).
     */
    public static @Nullable TownGolemEntity raise(ServerPlayer player, GolemKind kind, BlockPos at, @Nullable ItemStack heart) {
        ServerLevel level = (ServerLevel) player.level();
        Settlement town = null;
        if (kind.townGolem()) {
            town = SettlementService.manager(level).at(level.dimension(), at);
            if (town == null) {
                SettlementService.say(player, "tgolem_need_town");
                return null;
            }
            if (!SettlementService.canManage(player, town)) {
                SettlementService.say(player, "tgolem_not_yours");
                return null;
            }
        }
        TownGolemEntity g = typeOf(kind).create(level, EntitySpawnReason.MOB_SUMMONED);
        if (g == null) return null;
        BlockPos spot = freeSpot(level, g, at);
        if (spot == null) {
            SettlementService.say(player, "tgolem_no_room");
            return null;
        }
        at = spot;
        g.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, player.getYRot() + 180f, 0f);
        g.setup(town, player);
        level.addFreshEntity(g);
        if (heart != null && !player.getAbilities().instabuild) heart.shrink(1);
        level.playSound(null, at, SoundEvents.IRON_GOLEM_REPAIR, SoundSource.NEUTRAL, 1f, kind == GolemKind.FLOWER ? 1.4f : 0.7f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5, 30, 0.6, 0.8, 0.6, 0.1);
        g.say("greet", true);
        SettlementService.say(player, kind == GolemKind.PET ? "pet_golem_made" : "tgolem_made", g.getName());
        return g;
    }

    /** The nearest spot at or around {@code at} where the golem's body fits (a big golem steps aside or onto the floor). */
    static @Nullable BlockPos freeSpot(ServerLevel level, TownGolemEntity g, BlockPos at) {
        for (int dy = 0; dy <= 4; dy++)
            for (int r = 0; r <= 3; r++)
                for (int dx = -r; dx <= r; dx++)
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        BlockPos p = at.offset(dx, dy, dz);
                        g.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f);
                        if (level.noCollision(g) && !level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()) return p;
                    }
        return null;
    }

    // ---- screen ------------------------------------------------------------------------------------------------------

    public static void openScreen(ServerPlayer player, TownGolemEntity golem) {
        ServerPlayNetworking.send(player, new Payloads.OpenGolem(golem.getId()));
    }

    public static void handleAction(ServerPlayer player, Payloads.GolemAction a) {
        if (!(player.level().getEntity(a.entityId()) instanceof TownGolemEntity g) || !g.isAlive() || g.distanceToSqr(player) > 16 * 16) return;
        if (!g.mayCommand(player)) {
            SettlementService.say(player, "tgolem_not_yours");
            return;
        }
        if (g.isDormant()) {
            SettlementService.say(player, "tgolem_dormant", g.getName());
            return;
        }
        switch (a.action()) {
            case Payloads.GolemAction.FOLLOW -> g.order(TownGolemEntity.FOLLOW, player);
            case Payloads.GolemAction.PATROL -> g.order(TownGolemEntity.PATROL, player);
            case Payloads.GolemAction.STAY -> g.order(TownGolemEntity.STAY, player);
            case Payloads.GolemAction.INVENTORY -> { if (g instanceof PetGolemEntity pet) pet.openBag(player); }
            case Payloads.GolemAction.RIDE -> { if (g instanceof WoodGolemEntity w) w.mount(player); }
            default -> {}
        }
    }
}
