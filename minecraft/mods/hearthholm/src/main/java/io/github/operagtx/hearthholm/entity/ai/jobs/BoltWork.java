package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.entity.vehicle.Ballistas;
import io.github.operagtx.hearthholm.entity.vehicle.Bolts;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Predicate;

/**
 * Wave W3: the archers' work with the ballista's special bolts and towers.
 * <ul>
 *   <li>after the "Special bolts" research they take a few of each bolt from the warehouse for the ballista;</li>
 *   <li>between rounds they fletch bolts from warehouse materials while the town holds fewer than
 *   {@link Balance#BOLT_TOWN_TARGET} of a kind (the same recipes as the workbench);</li>
 *   <li>an empty ballista mount on a tower gets a new ballista from the warehouse.</li>
 * </ul>
 */
final class BoltWork {
    private BoltWork() {}

    /** One ingredient of a bolt recipe (per four bolts). */
    record Ing(Predicate<ItemStack> match, int count) {}

    static List<Ing> recipe(Bolts.Kind k) {
        Ing arrows = new Ing(st -> st.is(Items.ARROW), 4);
        return switch (k) {
            case INCENDIARY -> List.of(arrows, new Ing(st -> st.is(ItemTags.COALS), 1), new Ing(st -> st.is(Items.STRING), 1));
            case EXPLOSIVE -> List.of(arrows, new Ing(st -> st.is(Items.GUNPOWDER), 2), new Ing(st -> st.is(Items.STRING), 1));
            case CHAIN -> List.of(arrows, new Ing(st -> st.is(Items.IRON_INGOT), 1), new Ing(st -> st.is(Items.FLINT), 1));
            case ARROW -> List.of();
        };
    }

    private static final Bolts.Kind[] SPECIAL = {Bolts.Kind.INCENDIARY, Bolts.Kind.EXPLOSIVE, Bolts.Kind.CHAIN};

    /** Takes a few of each special bolt the archer is short of. */
    static @Nullable Task fetch(ArcherJob job, SettlerEntity s) {
        if (!Bolts.researched(s.settlement())) return null;
        for (Bolts.Kind k : SPECIAL) {
            if (s.count(st -> st.is(k.item())) >= Balance.BOLT_FETCH / 2) continue;
            BlockPos p = job.findWith(job.dropOffs(), st -> st.is(k.item()));
            if (p == null) continue;
            s.setStatus("fetching_bolts");
            return new ContainerTrip(p, (who, c) -> {
                for (Bolts.Kind kk : SPECIAL) {
                    int want = Balance.BOLT_FETCH - who.count(st -> st.is(kk.item()));
                    if (want > 0) who.store(Storage.take(List.of(c), st -> st.is(kk.item()), want));
                }
            });
        }
        return null;
    }

    /** The kind the town is shortest of and the warehouse has materials for, with the materials trip; null when none. */
    static @Nullable Task fletch(ArcherJob job, SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null || !Bolts.researched(st) || !(s.level() instanceof ServerLevel level) || s.freeSlots() < 3) return null;
        var storage = Storage.resolve(level, st.storagePositions());
        int arrows = Storage.count(storage, x -> x.is(Items.ARROW));
        for (Bolts.Kind k : SPECIAL) {
            int have = Storage.count(storage, x -> x.is(k.item())) + s.count(x -> x.is(k.item()));
            if (have >= Balance.BOLT_TOWN_TARGET) continue;
            int sets = Math.min(2, (Balance.BOLT_TOWN_TARGET - have + 3) / 4);
            // keep enough plain arrows for the archers themselves
            sets = Math.min(sets, Math.max(0, (arrows - Balance.ARROWS_FETCH) / 4));
            for (Ing ing : recipe(k)) sets = Math.min(sets, Storage.count(storage, ing.match()) / ing.count());
            if (sets <= 0) continue;
            BlockPos chest = job.findWith(job.storage(), x -> x.is(Items.ARROW));
            if (chest == null) continue;
            final int n = sets;
            s.setStatus("fetching_bolt_parts");
            return new Sequence(new ContainerTrip(chest, (who, c) -> {
                var all = Storage.resolve(level, st.storagePositions());
                for (Ing ing : recipe(k)) {
                    int left = ing.count() * n;
                    while (left > 0) {
                        ItemStack part = Storage.take(all, ing.match(), left);
                        if (part.isEmpty()) break;
                        left -= part.getCount();
                        who.store(part);
                    }
                }
            }), new Fletch(k, n));
        }
        return null;
    }

    /** Brings a ballista from the warehouse to an empty mount on a ballista tower. */
    static @Nullable Task rearm(ArcherJob job, SettlerEntity s) {
        BlockPos mount = Ballistas.emptyMount(s);
        if (mount == null) return null;
        if (s.has(ModItems.BALLISTA)) {
            s.setStatus("rearming_ballista");
            return Ballistas.rearm(mount);
        }
        BlockPos chest = job.findWith(job.dropOffs(), st -> st.is(ModItems.BALLISTA));
        if (chest == null) return null;
        s.setStatus("rearming_ballista");
        return new Sequence(new ContainerTrip(chest, (who, c) -> who.store(Storage.take(List.of(c), st -> st.is(ModItems.BALLISTA), 1))),
                Ballistas.rearm(mount));
    }

    /** Sits and makes {@code sets} x 4 bolts of {@code kind} from the materials in the pockets. */
    static final class Fletch implements Task {
        private final Bolts.Kind kind;
        private final int sets;
        private int ticks, done;

        Fletch(Bolts.Kind kind, int sets) {
            this.kind = kind;
            this.sets = sets;
        }

        @Override
        public Status tick(SettlerEntity s) {
            s.getNavigation().stop();
            if (!(s.level() instanceof ServerLevel level)) return Status.FAILED;
            s.setStatus("fletching_bolts", done, sets);
            ticks++;
            if (ticks % 10 == 1) s.swingArm(InteractionHand.MAIN_HAND);
            if (ticks % 20 == 1) level.playSound(null, s.blockPosition(), SoundEvents.VILLAGER_WORK_FLETCHER, SoundSource.NEUTRAL, 0.6f, 0.8f);
            if (ticks < Balance.FLETCH_TICKS * 2) return Status.RUNNING;
            ticks = 0;
            for (Ing ing : recipe(kind)) if (s.count(ing.match()) < ing.count()) return done > 0 ? Status.DONE : Status.FAILED;
            for (Ing ing : recipe(kind)) {
                int left = ing.count();
                while (left > 0) {
                    ItemStack part = s.takeFirst(ing.match(), left);
                    if (part.isEmpty()) break;
                    left -= part.getCount();
                }
            }
            s.store(new ItemStack(kind.item(), 4));
            s.gainXp(1);
            done++;
            level.sendParticles(kind == Bolts.Kind.INCENDIARY ? ParticleTypes.FLAME : ParticleTypes.CRIT,
                    s.getX(), s.getY() + 1.1, s.getZ(), 4, 0.25, 0.15, 0.25, 0.02);
            return done >= sets ? Status.DONE : Status.RUNNING;
        }
    }

    static boolean anyAmmo(SettlerEntity s) {
        return s.count(Bolts::isAmmo) > 0;
    }
}
