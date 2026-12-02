package io.github.operagtx.hearthholm.town.port;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.HarborState;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/**
 * Wave T4: a fisher takes a boat out from the harbour. He walks to the mooring post, "sails" (hidden and unhurt at the
 * post for {@link Balance#HARBOR_TRIP_TICKS} / work speed) and comes back with {@link Balance#HARBOR_TRIP_ROLLS} rolls of
 * the fishing table at extra luck. An interrupted trip ends at once: the fisher is visible again, with no catch.
 */
public final class SeaTrip implements Task {
    private static final Set<net.minecraft.world.item.Item> JUNK = Set.of(Items.LILY_PAD, Items.BOWL, Items.LEATHER, Items.LEATHER_BOOTS,
            Items.ROTTEN_FLESH, Items.STICK, Items.STRING, Items.POTION, Items.BONE, Items.INK_SAC, Items.TRIPWIRE_HOOK, Items.BAMBOO);

    private final BlockPos post;
    private final MoveTo walk;
    private boolean sailing;
    private int ticks, duration;

    public SeaTrip(ServerLevel level, BlockPos post) {
        this.post = post.immutable();
        this.walk = MoveTo.block(Harbor.standNear(level, post), 1.5);
    }

    public boolean sailing() {
        return sailing;
    }

    @Override
    public Status tick(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel level)) return Status.FAILED;
        if (!sailing) {
            Status w = walk.tick(s);
            if (w == Status.FAILED) return Status.FAILED;
            if (w != Status.DONE) {
                s.setStatus("sea_to_pier");
                return Status.RUNNING;
            }
            if (!Harbor.canSail(level, st, s)) return Status.DONE;   // the last boat left while he walked
            setSail(level, st, s);
            return Status.RUNNING;
        }
        s.getNavigation().stop();
        if (!Harbor.stands(st) || !Harbor.postHere(level, st.harbor.post)) {
            land(level, st, s, false);
            return Status.DONE;
        }
        if (++ticks < duration) return Status.RUNNING;
        land(level, st, s, true);
        return Status.DONE;
    }

    private void setSail(ServerLevel level, Settlement st, SettlerEntity s) {
        HarborState h = st.harbor;
        h.atSea.add(s.getUUID());
        h.lastTrip.put(s.getUUID(), SettlementService.day(level));
        SettlementService.markDirty(s);
        sailing = true;
        ticks = 0;
        duration = Math.max(200, (int) (Balance.HARBOR_TRIP_TICKS / Math.max(0.25f, s.workSpeed())));
        s.getNavigation().stop();
        s.setAtSea(true);
        s.setStatus("sea_fishing");
        splash(level, s);
    }

    /** Back on the pier; {@code catchIt} rolls the sea catch. */
    private void land(ServerLevel level, Settlement st, SettlerEntity s, boolean catchIt) {
        st.harbor.atSea.remove(s.getUUID());
        sailing = false;
        s.setAtSea(false);
        splash(level, s);
        if (!catchIt) return;
        ItemStack rod = s.getMainHandItem();
        boolean winter = Seasons.season(level) == Seasons.Season.WINTER;
        int fish = 0;
        LootTable table = level.getServer().reloadableRegistries().getLootTable(BuiltInLootTables.FISHING);
        Vec3 at = Vec3.atCenterOf(post);
        for (int roll = 0; roll < Balance.HARBOR_TRIP_ROLLS; roll++) {
            if (winter && s.getRandom().nextInt(100) >= Balance.WINTER_FISH_CATCH_PERCENT) continue;
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, at)
                    .withParameter(LootContextParams.TOOL, rod.isEmpty() ? new ItemStack(Items.FISHING_ROD) : rod)
                    .withLuck(s.luck() + Balance.HARBOR_TRIP_LUCK)
                    .create(LootContextParamSets.FISHING);
            for (ItemStack loot : table.getRandomItems(params)) {
                if (JUNK.contains(loot.getItem())) continue;
                if (loot.is(ItemTags.FISHES)) fish += loot.getCount();
                s.store(loot);
            }
        }
        if (fish > 0) {
            st.count("fish", fish);
            st.count("sea_fish", fish);
            if (st.stats.getOrDefault("fish", 0) / 4 > (st.stats.getOrDefault("fish", 0) - fish) / 4) st.addRenown(1);
        }
        st.count("sea_trips", 1);
        SettlementService.markDirty(s);
        if (rod.isDamageableItem()) rod.hurtAndBreak(2, s, EquipmentSlot.MAINHAND);
        s.gainXp(Balance.HARBOR_TRIP_XP);
        s.setStatus("sea_back", fish);
    }

    private static void splash(ServerLevel level, SettlerEntity s) {
        level.sendParticles(ParticleTypes.SPLASH, s.getX(), s.getY() + 0.2, s.getZ(), 16, 0.6, 0.1, 0.6, 0.2);
        level.playSound(null, s.blockPosition(), SoundEvents.BOAT_PADDLE_WATER, SoundSource.NEUTRAL, 0.8f, 1.0f);
    }

    @Override
    public void stop(SettlerEntity s) {
        walk.stop(s);
        if (sailing && s.level() instanceof ServerLevel level && s.settlement() != null) land(level, s.settlement(), s, false);
    }
}
