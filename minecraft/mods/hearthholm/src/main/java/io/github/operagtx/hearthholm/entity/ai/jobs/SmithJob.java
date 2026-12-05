package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.ContainerTrip;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.enchantment.Repairable;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * The smith crafts like any crafter, and first looks after the settlers' tools and combat armor:
 * any worn item (60% or less left) is mended on the spot with its repair material from the warehouse
 * (each unit restores a quarter, like an anvil).
 */
public final class SmithJob extends CrafterJob {
    private static final EquipmentSlot[] REPAIR_SLOTS = {
            EquipmentSlot.MAINHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private long nextScan;
    private @Nullable UUID patient;
    private @Nullable EquipmentSlot patientSlot;

    public SmithJob(SettlerEntity settler) {
        super(settler, Workshop.SMITHY);
    }

    private static boolean worn(ItemStack item) {
        return item.isDamageableItem() && item.get(DataComponents.REPAIRABLE) != null
                && item.getDamageValue() >= item.getMaxDamage() * 0.4;
    }

    private static @Nullable EquipmentSlot firstWornSlot(SettlerEntity e) {
        for (EquipmentSlot slot : REPAIR_SLOTS) {
            if (slot != EquipmentSlot.MAINHAND && !e.isCombatant()) continue;
            if (worn(e.getItemBySlot(slot))) return slot;
        }
        return null;
    }

    /** Wave R1: what the smith smelts on its own - raw ore and ore blocks brought up by the miner. */
    public static boolean ore(ItemStack s) {
        return s.is(Items.RAW_IRON) || s.is(Items.RAW_COPPER) || s.is(Items.RAW_GOLD) || s.is(ItemTags.IRON_ORES)
                || s.is(ItemTags.COPPER_ORES) || s.is(ItemTags.GOLD_ORES) || s.is(Items.ANCIENT_DEBRIS);
    }

    private static final KilnWork.Spec ORE_KILNS = new KilnWork.Spec(Balance.KILN_RADIUS, Balance.KILN_DY, true, SmithJob::ore, "smelted");

    /** Coal first, then spare saplings and sticks; logs and planks stay for the builder and the carpenter. */
    static List<KilnWork.FuelSource> smithFuel() {
        return List.of(new KilnWork.FuelSource(s -> s.is(Items.CHARCOAL), 0), new KilnWork.FuelSource(s -> s.is(Items.COAL), 0),
                new KilnWork.FuelSource(s -> s.is(ItemTags.SAPLINGS), Balance.KILN_KEEP_SAPLINGS),
                new KilnWork.FuelSource(s -> s.is(Items.STICK), Balance.KILN_KEEP_STICKS));
    }

    private final KilnWork kilns = new KilnWork();

    /** Wave R1: the ore furnaces around the anvil; {@code pit} smelts at the anvil itself when there is no furnace (slowly). */
    private @Nullable Task smelt(Settlement st, boolean pit) {
        BlockPos station = station(io.github.operagtx.hearthholm.crafting.CraftPlanner.workshop(st, kind));
        if (station == null) return null;
        ServerLevel level = (ServerLevel) settler.level();
        int want = 0;
        if (kilns.scanDue(level.getGameTime())) {
            want = Storage.count(Storage.resolve(level, st.storagePositions()), SmithJob::ore);
            if (want > 0 && orderSmelts(level, st)) want = 0;   // an order is smelting this ore right now at the anvil: it goes first
        }
        return kilns.next(this, settler, st, station, ORE_KILNS, want, smithFuel(), pit);
    }

    /** An open order the smith can fill now by smelting (ingots ordered on the board): the ore stays for it. */
    private boolean orderSmelts(ServerLevel level, Settlement st) {
        var shop = io.github.operagtx.hearthholm.crafting.CraftPlanner.workshop(st, kind);
        var v = io.github.operagtx.hearthholm.crafting.CraftPlanner.choose(level, st, kind, shop);
        return v != null && v.plan() != null && v.plan().option().cooking();
    }

    @Override
    protected @Nullable Task duty(Settlement st) {
        Task golem = golemDuty(st);
        if (golem != null) return golem;
        Task repair = repairDuty(st);
        if (repair != null) return repair;
        return smelt(st, true);
    }

    private long nextGolemScan;

    /**
     * R6: a crumbled (or badly hurt) stone golem of the town: the smith brings iron and stone and mends it on the spot,
     * the golem gets up again and goes back to its miner.
     */
    private @Nullable Task golemDuty(Settlement st) {
        ServerLevel level = (ServerLevel) settler.level();
        long now = level.getGameTime();
        if (now < nextGolemScan) return null;
        nextGolemScan = now + 200;
        io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity golem = null;
        for (var g : level.getEntitiesOfClass(io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity.class, settler.getBoundingBox().inflate(96),
                g -> g.needsRepair() && st.contains(level.dimension(), g.blockPosition()))) {
            if (golem == null || g.isDormant() && !golem.isDormant()) golem = g;
        }
        if (golem == null) return townGolemDuty(st, level);
        Predicate<ItemStack> stone = s -> s.is(net.minecraft.tags.ItemTags.STONE_CRAFTING_MATERIALS);
        if (settler.count(s -> s.is(Items.IRON_INGOT)) < Balance.GOLEM_REPAIR_IRON) {
            Task f = fetch(s -> s.is(Items.IRON_INGOT), Balance.GOLEM_REPAIR_IRON, "fetching_golem_repair");
            if (f != null) { nextGolemScan = now; return f; }
            if (settler.count(s -> s.is(Items.IRON_INGOT)) == 0) return null;   // no iron in town: nothing to mend with
        }
        if (settler.count(stone) < Balance.GOLEM_REPAIR_STONE) {
            Task f = fetch(stone, Balance.GOLEM_REPAIR_STONE, "fetching_golem_repair");
            if (f != null) { nextGolemScan = now; return f; }
        }
        final var g = golem;
        settler.setStatus("repairing_golem");
        return new io.github.operagtx.hearthholm.entity.ai.tasks.Sequence(MoveTo.block(g.blockPosition(), 2.0),
                new io.github.operagtx.hearthholm.entity.ai.tasks.Wait(40, g.position().add(0, 0.8, 0)),
                new io.github.operagtx.hearthholm.entity.ai.tasks.Run(who -> {
                    if (!g.isAlive() || who.distanceToSqr(g) > 9) return;
                    int hp = 0;
                    for (int i = 0; i < Balance.GOLEM_REPAIR_IRON && who.takeItem(Items.IRON_INGOT, 1); i++) hp += Balance.GOLEM_REPAIR_HP_IRON;
                    for (int i = 0; i < Balance.GOLEM_REPAIR_STONE; i++) {
                        ItemStack unit = who.takeFirst(stone, 1);
                        if (unit.isEmpty()) break;
                        hp += Balance.GOLEM_REPAIR_HP_STONE;
                    }
                    if (hp <= 0) return;
                    who.swingArm(InteractionHand.MAIN_HAND);
                    who.level().playSound(null, g.blockPosition(), ModSounds.HAMMER, SoundSource.NEUTRAL, 0.8f, 0.9f);
                    g.repair(hp);
                    who.gainXp(3);
                    Settlement s2 = who.settlement();
                    if (s2 != null) s2.count("golem_repaired", 1);
                }));
    }

    /**
     * G1: a crumbled or badly hurt town golem (or a pet golem inside the town): the smith brings its repair kit (iron for
     * stone and giant golems, amethyst for the rift golem, logs for the wooden one, bone meal for the flower golem).
     */
    private @Nullable Task townGolemDuty(Settlement st, ServerLevel level) {
        io.github.operagtx.hearthholm.entity.golem.TownGolemEntity golem = null;
        for (var g : level.getEntitiesOfClass(io.github.operagtx.hearthholm.entity.golem.TownGolemEntity.class, settler.getBoundingBox().inflate(96),
                g -> g.needsRepair() && st.contains(level.dimension(), g.blockPosition()))) {
            if (golem == null || g.isDormant() && !golem.isDormant()) golem = g;
        }
        if (golem == null) return null;
        var kind = golem.kind();
        Predicate<ItemStack> kit = kind::isKitItem;
        int need = kind.townRepairKit().getCount();
        if (settler.count(kit) < need) {
            Task f = fetch(kit, need, "fetching_golem_repair");
            if (f != null) { nextGolemScan = level.getGameTime(); return f; }
            if (settler.count(kit) == 0) return null;
        }
        final var g = golem;
        settler.setStatus("repairing_golem");
        return new io.github.operagtx.hearthholm.entity.ai.tasks.Sequence(MoveTo.block(g.blockPosition(), 2.0 + g.getBbWidth()),
                new io.github.operagtx.hearthholm.entity.ai.tasks.Wait(40, g.position().add(0, 0.8, 0)),
                new io.github.operagtx.hearthholm.entity.ai.tasks.Run(who -> {
                    if (!g.isAlive() || who.distanceToSqr(g) > (3 + g.getBbWidth()) * (3 + g.getBbWidth())) return;
                    int hp = 0;
                    for (int i = 0; i < need; i++) {
                        ItemStack unit = who.takeFirst(kit, 1);
                        if (unit.isEmpty()) break;
                        hp += Math.max(1, kind.repairValue(unit));
                    }
                    if (hp <= 0) return;
                    who.swingArm(InteractionHand.MAIN_HAND);
                    who.level().playSound(null, g.blockPosition(), ModSounds.HAMMER, SoundSource.NEUTRAL, 0.8f, 0.9f);
                    g.repair(hp);
                    who.gainXp(3);
                    Settlement s2 = who.settlement();
                    if (s2 != null) s2.count("golem_repaired", 1);
                }));
    }

    private @Nullable Task repairDuty(Settlement st) {
        ServerLevel level = (ServerLevel) settler.level();
        if (patient != null && patientSlot != null) {
            UUID id = patient;
            EquipmentSlot slot = patientSlot;
            patient = null;
            patientSlot = null;
            if (level.getEntity(id) instanceof SettlerEntity e && worn(e.getItemBySlot(slot))) {
                Repairable rep = e.getItemBySlot(slot).get(DataComponents.REPAIRABLE);
                Predicate<ItemStack> material = s -> rep != null && rep.isValidRepairItem(s);
                if (settler.count(material) > 0) return new Mend(e, slot);
            }
        }
        long now = level.getGameTime();
        if (now < nextScan) return null;
        nextScan = now + 600;
        for (SettlerEntity e : level.getEntitiesOfClass(SettlerEntity.class, settler.getBoundingBox().inflate(64),
                x -> x != settler && st.id.equals(x.settlementId()))) {
            EquipmentSlot slot = firstWornSlot(e);
            if (slot == null) continue;
            ItemStack gear = e.getItemBySlot(slot);
            Repairable rep = gear.get(DataComponents.REPAIRABLE);
            if (rep == null) continue;
            Predicate<ItemStack> material = rep::isValidRepairItem;
            BlockPos chest = findWith(storage(), material);
            if (chest == null) continue;
            int units = Math.min(4, (gear.getDamageValue() * 4 + gear.getMaxDamage() - 1) / gear.getMaxDamage());
            patient = e.getUUID();
            patientSlot = slot;
            settler.setStatus("fetching_repair", gear.getHoverName(), e.getName());
            return new ContainerTrip(chest, (s, c) -> s.store(Storage.take(List.of(c), material, units)));
        }
        return null;
    }

    /** Walks up to the settler and hammers the worn tool or armor back into shape. */
    private final class Mend implements Task {
        private final SettlerEntity target;
        private final EquipmentSlot slot;
        private MoveTo walk;
        private int ticks;

        Mend(SettlerEntity target, EquipmentSlot slot) {
            this.target = target;
            this.slot = slot;
        }

        @Override
        public Status tick(SettlerEntity s) {
            if (!target.isAlive()) return Status.FAILED;
            if (s.distanceToSqr(target) > 2.5 * 2.5) {
                if (walk == null || ticks++ % 40 == 0) walk = MoveTo.block(target.blockPosition(), 1.8);
                Status st = walk.tick(s);
                return st == Status.FAILED ? Status.FAILED : Status.RUNNING;
            }
            s.getNavigation().stop();
            target.getNavigation().stop();
            s.getLookControl().setLookAt(target);
            ItemStack gear = target.getItemBySlot(slot);
            settler.setStatus("repairing", gear.getHoverName(), target.getName());
            ServerLevel level = (ServerLevel) s.level();
            ticks++;
            if (ticks % 8 == 1) {
                s.swingArm(InteractionHand.MAIN_HAND);
                level.playSound(null, target.blockPosition(), ModSounds.HAMMER, SoundSource.NEUTRAL, 0.7f, 1.1f);
                level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1, target.getZ(), 4, 0.2, 0.2, 0.2, 0.05);
                io.github.operagtx.hearthholm.town.Fx.forge(level, target.position().add(0, 1, 0));
            }
            if (ticks < 60) return Status.RUNNING;
            gear = target.getItemBySlot(slot);
            Repairable rep = gear.get(DataComponents.REPAIRABLE);
            if (rep == null) return Status.FAILED;
            int quarter = Math.max(1, gear.getMaxDamage() / 4);
            while (gear.getDamageValue() > 0) {
                ItemStack unit = s.takeFirst(rep::isValidRepairItem, 1);
                if (unit.isEmpty()) break;
                gear.setDamageValue(Math.max(0, gear.getDamageValue() - quarter));
            }
            s.gainXp(3);
            Settlement st = s.settlement();
            if (st != null) {
                st.count("repaired", 1);
                SettlementService.markDirty(s);
            }
            return Status.DONE;
        }

        @Override
        public void stop(SettlerEntity s) {
            if (walk != null) walk.stop(s);
        }
    }
}
