package io.github.operagtx.hearthholm.town.war;

import io.github.operagtx.hearthholm.entity.vehicle.WarCartEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.UUID;

/**
 * Wave WAR3: the war cart of a campaign. Taken from the warehouse at dispatch (the carpenter makes it), it follows
 * the army at the tail of the formation, is stored with the soldiers on a virtual march, and at home its cargo goes
 * to the warehouse and the cart goes back to the warehouse as an item.
 */
public final class WarCarts {
    private WarCarts() {}

    /** Takes a cart item from the warehouse; false if there is none. */
    static boolean takeItem(ServerLevel level, Settlement s) {
        return !Storage.take(Storage.resolve(level, s.storagePositions()), st -> st.is(ModItems.WAR_CART), 1).isEmpty();
    }

    static void spawn(ServerLevel level, WarState.Campaign c, Vec3 at) {
        WarCartEntity cart = ModEntities.WAR_CART.create(level, EntitySpawnReason.EVENT);
        if (cart == null) return;
        cart.bind(c.id, c.attacker);
        BlockPos p = Armies.ground(level, BlockPos.containing(at));
        cart.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(cart);
        c.extra.putString("cart_id", cart.getUUID().toString());
    }

    public static @Nullable WarCartEntity of(ServerLevel level, WarState.Campaign c) {
        UUID id = WarState.uuid(c.extra.getStringOr("cart_id", ""));
        return id != null && level.getEntity(id) instanceof WarCartEntity w && w.isAlive() ? w : null;
    }

    static void follow(ServerLevel level, WarState.Campaign c, Vec3 slot, double speed, boolean hold) {
        WarCartEntity cart = of(level, c);
        if (cart == null) return;
        if (Armies.flat(cart.position(), slot) > 28) {   // fell behind (or sits in a chunk that does not tick): catch up
            BlockPos p = Armies.ground(level, BlockPos.containing(slot));
            cart.getNavigation().stop();
            cart.teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
        }
        Armies.setGoal(cart, slot, speed, hold);
    }

    static void virtualize(ServerLevel level, WarState.Campaign c) {
        WarCartEntity cart = of(level, c);
        if (cart == null) return;
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        cart.saveWithoutId(out);
        c.extra.put("cart_data", out.buildResult());
        Armies.forget(cart.getUUID());
        cart.discard();
    }

    static void materialize(ServerLevel level, WarState.Campaign c, Vec3 at) {
        if (!c.extra.contains("cart_data")) return;
        CompoundTag data = c.extra.getCompoundOrEmpty("cart_data");
        c.extra.remove("cart_data");
        WarCartEntity cart = ModEntities.WAR_CART.create(level, EntitySpawnReason.LOAD);
        if (cart == null) return;
        cart.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), data));
        BlockPos p = Armies.ground(level, BlockPos.containing(at));
        cart.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f);
        level.addFreshEntity(cart);
        c.extra.putString("cart_id", cart.getUUID().toString());
    }

    /** Home again (or the campaign ends): the cargo and the cart go to the warehouse. Returns the items moved. */
    static int unload(ServerLevel level, Settlement home, WarState.Campaign c) {
        WarCartEntity cart = of(level, c);
        if (cart == null) return 0;
        int n = 0;
        for (ItemStack st : cart.cargo().removeAllItems()) {
            n += st.getCount();
            War.deliver(level.getServer(), home, War.unmark(st));
        }
        War.deliver(level.getServer(), home, new ItemStack(ModItems.WAR_CART));
        Armies.forget(cart.getUUID());
        cart.discard();
        c.extra.remove("cart_id");
        return n;
    }

    /** The army is gone: the cart is smashed and its cargo spills on the field. */
    static void abandon(ServerLevel level, WarState.Campaign c) {
        WarCartEntity cart = of(level, c);
        if (cart != null) cart.hurtServer(level, level.damageSources().genericKill(), 1000f);
    }
}
