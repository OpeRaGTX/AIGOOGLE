package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Walks the patrol posts like a guard, with a bow. Arrows are consumed per shot; below {@code Balance.ARROWS_LOW} the archer
 * restocks from a chest next to the post or the warehouse. Without arrows (and none to fetch) it shows "Needs arrows" and
 * fights in melee.
 */
public class ArcherJob extends GuardJob {
    private long nextArrowTrip, nextArrowSay, nextBoltCheck, nextRearmCheck, nextBoltFletch;

    public ArcherJob(SettlerEntity settler) {
        super(settler);
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        long now = s.level().getGameTime();
        // W1: keep manning the ballista while there are arrows; get off it before any errand on foot
        if (s.getVehicle() instanceof io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity) {
            if (BoltWork.anyAmmo(s)) {
                Task stay = io.github.operagtx.hearthholm.entity.vehicle.Ballistas.man(s);
                if (stay != null) return stay;
            }
            s.stopRiding();
        }
        if (s.count(st -> st.is(Items.ARROW)) < Balance.ARROWS_LOW && now >= nextArrowTrip) {
            BlockPos p = findWith(dropOffs(), st -> st.is(Items.ARROW));
            if (p != null) {
                nextArrowTrip = now + 200;
                s.setStatus("fetching_arrows");
                return new ContainerTrip(p, (who, c) -> who.store(Storage.take(List.of(c), st -> st.is(Items.ARROW), Balance.ARROWS_FETCH)));
            }
            nextArrowTrip = now + 400;
        }
        if (now >= nextBoltCheck) {   // W3: special bolts and empty ballista mounts
            nextBoltCheck = now + 200;
            Task bolts = BoltWork.fetch(this, s);
            if (bolts != null) return bolts;
        }
        Task fletch = fletch(s, now);
        if (fletch != null) return fletch;
        Task ballista = io.github.operagtx.hearthholm.entity.vehicle.Ballistas.man(s);   // W1
        if (ballista != null) return ballista;
        if (now >= nextRearmCheck) {
            nextRearmCheck = now + 200;
            Task rearm = BoltWork.rearm(this, s);
            if (rearm != null) return rearm;
        }
        if (now >= nextBoltFletch) {
            nextBoltFletch = now + 600;
            Task bf = BoltWork.fletch(this, s);
            if (bf != null) return bf;
        }
        Task t = super.next(s);
        if (s.needsArrows()) {
            s.setStatus("needs_arrows");
            s.addThought("no_arrows", -3, 2400);
            if (now >= nextArrowSay) {
                nextArrowSay = now + 600;
                Social.say(s, "need_arrows", 99);
            }
        }
        return t;
    }

    /** W3: the special bolts stay in the quiver (a few of each) and a ballista on its way to a mount is not unloaded. */
    @Override
    public int shiftEndKeep(SettlerEntity settler, net.minecraft.world.item.ItemStack stack, int keptSoFar) {
        if (io.github.operagtx.hearthholm.entity.vehicle.Bolts.isSpecial(stack)) return Math.max(0, Balance.BOLT_FETCH - keptSoFar);
        return super.shiftEndKeep(settler, stack, keptSoFar);
    }

    private long nextFletchCheck;

    private static boolean flint(net.minecraft.world.item.ItemStack st) { return st.is(Items.FLINT); }
    private static boolean stick(net.minecraft.world.item.ItemStack st) { return st.is(Items.STICK); }
    private static boolean feather(net.minecraft.world.item.ItemStack st) { return st.is(Items.FEATHER); }

    /**
     * Wave R1: between rounds the archer fletches arrows (flint + stick + feather = 4 arrows) while the town holds fewer than
     * {@link Balance#FLETCH_TOWN_ARROWS} (warehouse plus its own quiver). Materials come from the warehouse, a few sets at a time.
     */
    private @Nullable Task fletch(SettlerEntity s, long now) {
        int sets = Math.min(s.count(ArcherJob::flint), Math.min(s.count(ArcherJob::stick), s.count(ArcherJob::feather)));
        if (sets > 0) {
            s.setStatus("fletching", 0, sets);
            return new Fletch(sets);
        }
        if (now < nextFletchCheck) return null;
        nextFletchCheck = now + 600;
        io.github.operagtx.hearthholm.settlement.Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof net.minecraft.server.level.ServerLevel level) || s.freeSlots() < 3) return null;
        var storage = Storage.resolve(level, st.storagePositions());
        int arrows = Storage.count(storage, x -> x.is(Items.ARROW)) + s.count(x -> x.is(Items.ARROW));
        if (arrows >= Balance.FLETCH_TOWN_ARROWS) return null;
        int want = Math.min(Balance.FLETCH_SETS, (Balance.FLETCH_TOWN_ARROWS - arrows + 3) / 4);
        int can = Math.min(Storage.count(storage, ArcherJob::flint), Math.min(Storage.count(storage, ArcherJob::feather),
                Math.max(0, Storage.count(storage, ArcherJob::stick) - Balance.KILN_KEEP_STICKS / 2)));
        int n = Math.min(want, can);
        if (n <= 0) return null;
        BlockPos chest = findWith(storage(), ArcherJob::feather);
        if (chest == null) return null;
        s.setStatus("fetching_fletching");
        return new ContainerTrip(chest, (who, c) -> {
            var all = Storage.resolve(level, st.storagePositions());
            for (java.util.function.Predicate<net.minecraft.world.item.ItemStack> p : List.<java.util.function.Predicate<net.minecraft.world.item.ItemStack>>of(ArcherJob::flint, ArcherJob::stick, ArcherJob::feather)) {
                int left = n;
                while (left > 0) {
                    net.minecraft.world.item.ItemStack part = Storage.take(all, p, left);
                    if (part.isEmpty()) break;
                    left -= part.getCount();
                    who.store(part);
                }
            }
        });
    }

    /** Sits with the materials and fletches set after set: whittling sound, arm swings, a few crit sparks. */
    private static final class Fletch implements Task {
        private final int sets;
        private int ticks, done;

        Fletch(int sets) { this.sets = sets; }

        @Override
        public Status tick(SettlerEntity s) {
            s.getNavigation().stop();
            if (!(s.level() instanceof net.minecraft.server.level.ServerLevel level)) return Status.FAILED;
            ticks++;
            if (ticks % 10 == 1) s.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
            if (ticks % 20 == 1) level.playSound(null, s.blockPosition(), net.minecraft.sounds.SoundEvents.VILLAGER_WORK_FLETCHER,
                    net.minecraft.sounds.SoundSource.NEUTRAL, 0.6f, 0.9f + level.getRandom().nextFloat() * 0.2f);
            if (ticks < Balance.FLETCH_TICKS) return Status.RUNNING;
            ticks = 0;
            if (!s.takeItem(Items.FLINT, 1)) return done > 0 ? Status.DONE : Status.FAILED;
            if (!s.takeItem(Items.STICK, 1)) { s.store(new net.minecraft.world.item.ItemStack(Items.FLINT)); return done > 0 ? Status.DONE : Status.FAILED; }
            if (!s.takeItem(Items.FEATHER, 1)) {
                s.store(new net.minecraft.world.item.ItemStack(Items.FLINT));
                s.store(new net.minecraft.world.item.ItemStack(Items.STICK));
                return done > 0 ? Status.DONE : Status.FAILED;
            }
            s.store(new net.minecraft.world.item.ItemStack(Items.ARROW, 4));
            s.gainXp(1);
            done++;
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.CRIT, s.getX(), s.getY() + 1.1, s.getZ(), 4, 0.25, 0.15, 0.25, 0.05);
            io.github.operagtx.hearthholm.settlement.Settlement st = s.settlement();
            if (st != null) st.count("fletched", 4);
            s.setStatus("fletching", done, sets);
            return done >= sets ? Status.DONE : Status.RUNNING;
        }
    }
}
