package io.github.operagtx.hearthholm.town.council;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.Threats;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;

import java.util.*;

/**
 * Wave S4: council area {@link Council.Area#DEFENSE} ("Оборона").
 * Assigns non-manual unemployed residents to empty patrol posts during council sessions, and during active
 * raids arms eligible civilians with warehouse swords/axes as temporary militia when raiders outnumber defenders.
 */
public final class CouncilDefense {
    private CouncilDefense() {}

    public static boolean isMilitia(Settlement st, UUID id) {
        for (MilitiaRecord r : st.militia) {
            if (r.id().equals(id)) return true;
        }
        return false;
    }

    /** Assigns at most one non-manual unemployed citizen to an empty patrol post per council session. */
    public static void fillGuardPosts(ServerLevel level, Settlement st) {
        int posts = st.sitesOf(WorkSiteTypes.PATROL_ID).size();
        if (posts <= 0) return;

        int guards = 0;
        for (ResidentRecord r : st.residents) {
            if (r.profession.equals(Professions.GUARD.id()) && !isMilitia(st, r.uuid)) guards++;
        }
        if (posts - guards <= 0) return;

        long today = SettlementService.day(level);
        SettlerEntity best = null;
        int bestApt = -1;
        for (SettlerEntity e : Council.idle(level, st)) {
            if (People.isManual(st, e.getUUID(), today) || isMilitia(st, e.getUUID())) continue;
            int apt = Professions.GUARD.aptitude(e.profile());
            if (best == null || apt > bestApt
                    || (apt == bestApt && e.getUUID().compareTo(best.getUUID()) < 0)) {
                best = e;
                bestApt = apt;
            }
        }
        if (best == null) return;

        best.setProfession(Professions.GUARD);
        Council.decree(level, st, Council.Area.DEFENSE,
                Component.translatable("council.hearthholm.guard_post", best.getName()), false);
    }

    /** Runs once a second from {@link Council#tick}: releases finished militia or raises temporary militia during raids. */
    public static void tickMilitia(ServerLevel level, Settlement st) {
        if (!st.militia.isEmpty()) {
            if (!Council.on(st, Council.Area.DEFENSE)) {
                releaseAll(level, st, false);
                return;
            }
            if (st.raid.phase == RaidState.NONE) {
                releaseAll(level, st, st.raid.lastResult == RaidState.RESULT_WON);
                return;
            }
        }

        if (!Council.on(st, Council.Area.DEFENSE) || st.raid.phase != RaidState.ACTIVE) return;

        int raiders = Threats.alive(level, st);
        int fighters = 0;
        for (ResidentRecord r : st.residents) {
            if (r.isAway()) continue;
            if (level.getEntity(r.uuid) instanceof SettlerEntity e && e.isAlive() && e.isCombatant()) {
                fighters++;
            }
        }
        int ratio = Math.max(1, Balance.COUNCIL_MILITIA_RATIO);
        if (raiders <= fighters * ratio) return;

        int needed = (raiders + ratio - 1) / ratio - fighters;
        int room = Math.max(0, Balance.COUNCIL_MILITIA_MAX - st.militia.size());
        int want = Math.min(needed, room);
        if (want <= 0) return;

        List<SettlerEntity> candidates = new ArrayList<>();
        for (ResidentRecord r : st.residents) {
            if (r.isAway() || isMilitia(st, r.uuid)) continue;
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e)) continue;
            if (!e.isAlive() || e.isChild() || e.isRetired() || e.isLeaving() || !e.hasArrived() || e.inParty()) continue;
            if (e.isCombatant()) continue;
            if (e.profession() == Professions.BARD || e.profession() == Professions.HEALER) continue;
            if (e.getHealth() * 100f < e.getMaxHealth() * Balance.COUNCIL_MILITIA_MIN_HP_PERCENT) continue;
            if (!st.contains(level.dimension(), e.blockPosition())) continue;
            candidates.add(e);
        }
        if (candidates.isEmpty()) return;

        candidates.sort(Comparator.comparingInt((SettlerEntity e) -> -Professions.GUARD.aptitude(e.profile()))
                .thenComparingInt(e -> -e.effectiveLevel(e.professionId()))
                .thenComparing(SettlerEntity::getUUID));

        List<Container> storage = Storage.resolve(level, st.storagePositions());
        int called = 0;
        for (SettlerEntity e : candidates) {
            if (called >= want) break;
            ItemStack weapon = takeBestWeapon(storage);
            if (weapon.isEmpty()) break;

            Identifier oldProf = e.professionId();
            ItemStack oldHand = e.getMainHandItem();
            if (!oldHand.isEmpty()) {
                ItemStack rest = e.inventory().addItem(oldHand.copy());
                if (!rest.isEmpty()) {
                    rest = Storage.insert(storage, rest);
                    if (!rest.isEmpty()) dropAtCenter(level, st, rest);
                }
            }
            e.setItemSlot(EquipmentSlot.MAINHAND, weapon);
            Identifier weaponId = BuiltInRegistries.ITEM.getKey(weapon.getItem());
            st.militia.add(new MilitiaRecord(e.getUUID(), oldProf, weaponId));
            e.setProfession(Professions.GUARD);
            e.setStatus("militia");
            e.syncRecord();
            called++;
        }

        if (called > 0) {
            Council.decree(level, st, Council.Area.DEFENSE,
                    Component.translatable("council.hearthholm.militia_call", called), true);
        }
    }

    /** Restores surviving militia to their saved professions and returns issued weapons to the warehouse. */
    public static void releaseAll(ServerLevel level, Settlement st, boolean won) {
        if (st.militia.isEmpty()) return;
        List<Container> storage = Storage.resolve(level, st.storagePositions());
        int returned = 0;
        boolean dirty = false;

        Iterator<MilitiaRecord> it = st.militia.iterator();
        while (it.hasNext()) {
            MilitiaRecord rec = it.next();
            ResidentRecord rr = st.resident(rec.id());
            if (rr == null || rr.isAway()) {
                it.remove();
                dirty = true;
                continue;
            }
            if (!(level.getEntity(rec.id()) instanceof SettlerEntity e)) {
                // Keep entry if chunk is temporarily unloaded so profession restores when the entity loads
                continue;
            }
            it.remove();
            dirty = true;
            if (!e.isAlive() || e.isLeaving()) continue;

            e.setProfession(Professions.get(rec.profession()));
            ItemStack weapon = takeMilitiaWeapon(e, rec.weapon());
            if (!weapon.isEmpty()) {
                ItemStack rem = Storage.insert(storage, weapon);
                if (!rem.isEmpty()) dropAtCenter(level, st, rem);
            }
            if (won) {
                e.addThought("militia_served", 4, 24000L);
            }
            e.setStatus("idle");
            e.syncRecord();
            returned++;
        }

        if (dirty) SettlementService.manager(level).setDirty();
        if (returned > 0) {
            Council.decree(level, st, Council.Area.DEFENSE,
                    Component.translatable("council.hearthholm.militia_release", returned), false);
        }
    }

    private static ItemStack takeBestWeapon(List<Container> storage) {
        Container bestContainer = null;
        int bestSlot = -1;
        int bestCat = 0;
        long bestDmg = -1;
        int bestDur = -1;

        for (Container c : storage) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (st.isEmpty() || io.github.operagtx.hearthholm.crafting.Masterpieces.is(st)) continue;
                int cat = st.is(ItemTags.SWORDS) ? 2 : st.is(ItemTags.AXES) ? 1 : 0;
                if (cat == 0) continue;
                long dmg = weaponDamageScore(st);
                int dur = Math.max(0, st.getMaxDamage() - st.getDamageValue());
                if (cat > bestCat || (cat == bestCat && (dmg > bestDmg || (dmg == bestDmg && dur > bestDur)))) {
                    bestContainer = c;
                    bestSlot = i;
                    bestCat = cat;
                    bestDmg = dmg;
                    bestDur = dur;
                }
            }
        }
        if (bestContainer == null || bestSlot < 0) return ItemStack.EMPTY;
        ItemStack weapon = bestContainer.removeItem(bestSlot, 1);
        bestContainer.setChanged();
        return weapon;
    }

    private static long weaponDamageScore(ItemStack st) {
        ItemAttributeModifiers mods = st.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        double dmg = 0.0;
        for (ItemAttributeModifiers.Entry entry : mods.modifiers()) {
            if (entry.attribute().equals(Attributes.ATTACK_DAMAGE)) {
                dmg += entry.modifier().amount();
            }
        }
        return Math.round(dmg * 1000.0) + st.getMaxDamage();
    }

    private static ItemStack takeMilitiaWeapon(SettlerEntity e, Identifier weaponId) {
        ItemStack main = e.getMainHandItem();
        if (matchesWeapon(main, weaponId)) {
            ItemStack out = main.split(1);
            if (main.isEmpty()) e.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            return out;
        }
        ItemStack off = e.getOffhandItem();
        if (matchesWeapon(off, weaponId)) {
            ItemStack out = off.split(1);
            if (off.isEmpty()) e.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY);
            return out;
        }
        for (int i = 0; i < e.inventory().getContainerSize(); i++) {
            ItemStack st = e.inventory().getItem(i);
            if (matchesWeapon(st, weaponId)) {
                ItemStack out = st.split(1);
                e.inventory().setChanged();
                return out;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean matchesWeapon(ItemStack st, Identifier weaponId) {
        return !st.isEmpty() && BuiltInRegistries.ITEM.getKey(st.getItem()).equals(weaponId);
    }

    private static void dropAtCenter(ServerLevel level, Settlement st, ItemStack stack) {
        if (stack.isEmpty()) return;
        level.addFreshEntity(new ItemEntity(level, st.center.getX() + 0.5, st.center.getY() + 1.0, st.center.getZ() + 0.5, stack));
    }
}
