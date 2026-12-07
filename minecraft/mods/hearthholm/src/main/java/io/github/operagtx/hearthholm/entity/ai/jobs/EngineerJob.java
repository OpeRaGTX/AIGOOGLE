package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.lab.Lab;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Wave W1: the scientist-engineer. Works through the laboratory queue: for the head entry it first walks to the warehouse
 * and takes the whole price (nothing is taken while anything is short), then works at the research table until the entry
 * has {@link Lab#ticksFor} work ticks - about one work day for a research. Progress is kept in the settlement, so a night
 * or a restart only pauses it.
 */
public final class EngineerJob extends BaseJob {
    /** Work ticks granted per {@link Study} session before the job looks around again. */
    static final int SESSION_TICKS = 400;
    private long nextMissingSay;

    public EngineerJob(SettlerEntity settler) {
        super(settler);
    }

    @Override
    public @Nullable Task next(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel level)) return new Wait(100);
        BlockPos table = Lab.table(st, s.blockPosition());
        if (table == null) {
            s.setStatus("need_workshop", Workshop.LABORATORY.label());
            return new Wait(200);
        }
        String head = st.lab.head();
        if (head == null) {
            s.setStatus("engineer_idle");
            return new Sequence(MoveTo.block(table, 2.5).noHop(), new Wait(160, Vec3.atCenterOf(table)));
        }
        List<LabTech.Cost> costs = LabTech.costsOf(head);
        if (costs == null) { st.lab.popHead(); return new Wait(20); }
        if (!st.lab.paid) {
            List<Container> stock = Storage.resolve(level, st.storagePositions());
            LabTech.Cost short_ = Lab.missing(stock, costs);
            if (short_ != null) {
                int have = Storage.count(stock, short_.match());
                s.setStatus("lab_missing", short_.label(), have, short_.count());
                if (level.getGameTime() >= nextMissingSay) {
                    nextMissingSay = level.getGameTime() + 2400;
                    io.github.operagtx.hearthholm.social.Social.say(s, "lab_missing", 3);
                }
                return new Sequence(MoveTo.block(table, 2.5).noHop(), new Wait(200, Vec3.atCenterOf(table)));
            }
            BlockPos chest = findWith(storage(), costs.getFirst().match());
            if (chest == null) return new Wait(100);
            s.setStatus("lab_fetching", LabTech.labelOf(head));
            return new ContainerTrip(chest, (who, c) -> {
                if (!head.equals(st.lab.head()) || st.lab.paid) return;
                if (Lab.pay(Storage.resolve(level, st.storagePositions()), costs)) {
                    st.lab.paid = true;
                    st.lab.progress = 0;
                    SettlementService.manager(level).setDirty();
                }
            });
        }
        s.setStatus(head.startsWith("t:") ? "lab_research" : "lab_assemble", LabTech.labelOf(head),
                Math.min(99, st.lab.progress * 100 / Math.max(1, Lab.ticksFor(head))));
        return new Sequence(MoveTo.block(table, 1.8), new Study(table, head));
    }

    /** Stands at the table and spends work ticks on the head entry: quill and hammer sounds, enchant glyphs. */
    private static final class Study implements Task {
        private final BlockPos table;
        private final String entry;
        private int ticks;
        private float carry;

        Study(BlockPos table, String entry) { this.table = table; this.entry = entry; }

        @Override
        public Status tick(SettlerEntity s) {
            Settlement st = s.settlement();
            if (st == null || !(s.level() instanceof ServerLevel sl) || !entry.equals(st.lab.head()) || !st.lab.paid) return Status.DONE;
            if (s.position().distanceToSqr(Vec3.atCenterOf(table)) > 9) return Status.FAILED;
            s.getNavigation().stop();
            Vec3 top = Vec3.atCenterOf(table).add(0, 0.6, 0);
            s.getLookControl().setLookAt(top.x, top.y, top.z);
            ticks++;
            if (ticks % 12 == 1) s.swingArm(InteractionHand.MAIN_HAND);
            if (ticks % 15 == 3) sl.sendParticles(ParticleTypes.ENCHANT, top.x, top.y + 0.3, top.z, 4, 0.3, 0.2, 0.3, 0.4);
            if (ticks % 60 == 5) sl.playSound(null, table, entry.startsWith("c:") ? SoundEvents.ANVIL_USE : SoundEvents.VILLAGER_WORK_CARTOGRAPHER,
                    SoundSource.BLOCKS, entry.startsWith("c:") ? 0.25f : 0.6f, 0.9f + sl.getRandom().nextFloat() * 0.2f);
            if (ticks % 110 == 0) s.gainXp(1);
            carry += Math.max(0.25f, s.workSpeed());
            int add = (int) carry;
            carry -= add;
            st.lab.progress += add;
            if (st.lab.progress >= Lab.ticksFor(entry)) {
                Lab.finish(sl, st, table, s.getName());
                s.gainXp(Balance.LAB_FINISH_XP);
                return Status.DONE;
            }
            if (ticks % 200 == 0) {
                SettlementService.manager(sl).setDirty();
                s.setStatus(entry.startsWith("t:") ? "lab_research" : "lab_assemble", LabTech.labelOf(entry),
                        Math.min(99, st.lab.progress * 100 / Math.max(1, Lab.ticksFor(entry))));
            }
            return ticks >= SESSION_TICKS ? Status.DONE : Status.RUNNING;
        }
    }
}
