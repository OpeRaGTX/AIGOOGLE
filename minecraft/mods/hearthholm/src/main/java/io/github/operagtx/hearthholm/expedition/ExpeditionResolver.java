package io.github.operagtx.hearthholm.expedition;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Deterministic simulation of off-world expeditions: computes party power, success chance,
 * narrative events, loot table rolls, experience, injuries, and rare casualty checks strictly
 * from the expedition seed so save/reload never alters an outcome.
 */
public final class ExpeditionResolver {
    private ExpeditionResolver() {}

    public record MemberInput(UUID uuid, String name, Identifier profession, int level, int power) {}

    public record Resolution(
            boolean success,
            int totalPower,
            int successChance,
            List<Component> events,
            List<ItemStack> loot,
            int xpEach,
            Map<UUID, Integer> finalHpPercent,
            @Nullable UUID fallenId,
            @Nullable String fallenName,
            @Nullable String unlockedBlueprintId
    ) {}

    public static int equipAndStatBonus(SettlerEntity e) {
        int weapon = weaponBonus(e.getMainHandItem(), e.getOffhandItem());
        int armor = armorBonus(e);
        int stats = e.profile().stat(Stat.STRENGTH)
                + e.profile().stat(Stat.ENDURANCE)
                + e.profile().stat(Stat.PERCEPTION);
        return weapon + armor + stats;
    }

    public static int powerFor(Identifier profId, int level, int equipAndStats, Destinations.Destination dest) {
        boolean combat = Professions.get(profId).isCombat();
        int roleCoeff = combat ? 15 : (dest.favors(profId) ? 13 : 10);
        return Math.max(1, Math.max(1, level) * roleCoeff + equipAndStats);
    }

    public static int memberPower(SettlerEntity e, Destinations.Destination dest) {
        return powerFor(e.professionId(), e.effectiveLevel(e.professionId()), equipAndStatBonus(e), dest);
    }

    public static int successChance(int totalPower, Destinations.Destination dest) {
        int delta = Math.round((totalPower - dest.recommendedPower()) * 0.8f);
        return Mth.clamp(50 + delta, Balance.EXPEDITION_MIN_CHANCE, Balance.EXPEDITION_MAX_CHANCE);
    }

    private static int weaponBonus(ItemStack main, ItemStack off) {
        int score = 0;
        if (!main.isEmpty()) {
            String path = BuiltInRegistries.ITEM.getKey(main.getItem()).getPath();
            boolean combatWeapon = path.contains("sword") || path.contains("axe") || path.contains("bow")
                    || path.contains("crossbow") || path.contains("spear") || path.contains("trident") || path.contains("mace");
            int base = combatWeapon ? 3 : 1;
            if (path.contains("netherite")) base += 10;
            else if (path.contains("diamond") || path.contains("obsidian")) base += 8;
            else if (path.contains("iron")) base += 4;
            else if (path.contains("stone") || path.contains("copper")) base += 2;
            if (main.isEnchanted()) base += 3;
            score += base;
        }
        if (off.is(Items.SHIELD)) score += 4 + (off.isEnchanted() ? 2 : 0);
        return score;
    }

    private static int armorBonus(SettlerEntity e) {
        int sum = 0;
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack st = e.getItemBySlot(slot);
            if (st.isEmpty()) continue;
            String path = BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
            int base = 2;
            if (path.contains("netherite")) base = 7;
            else if (path.contains("diamond")) base = 6;
            else if (path.contains("iron")) base = 4;
            else if (path.contains("chainmail") || path.contains("golden")) base = 3;
            if (st.isEnchanted()) base += 1;
            sum += base;
        }
        return sum;
    }

    /** Full live resolution with MC 26.3 loot tables from the server reloadable registries. */
    public static Resolution resolve(ServerLevel level, Settlement s, Expedition exp, Destinations.Destination dest) {
        List<MemberInput> inputs = new ArrayList<>(exp.members().size());
        for (Expedition.StoredMember m : exp.members()) {
            inputs.add(new MemberInput(m.uuid(), m.name(), m.profession(), m.level(), m.power()));
        }
        var key = ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE, dest.lootTable());
        LootTable table = level.getServer().reloadableRegistries().getLootTable(key);
        return resolveDeterministic(exp.seed(), level, s, dest, inputs, table);
    }

    /** Pure seed-deterministic resolution (directly testable without entity spawn). */
    public static Resolution resolveDeterministic(
            long seed,
            @Nullable ServerLevel level,
            @Nullable Settlement s,
            Destinations.Destination dest,
            List<MemberInput> members,
            @Nullable LootTable lootTable
    ) {
        RandomSource rng = RandomSource.create(seed);
        int totalPower = 0;
        for (MemberInput m : members) totalPower += m.power();
        int chance = successChance(totalPower, dest);
        boolean success = rng.nextInt(100) < chance;

        int eventCount = 3 + rng.nextInt(3);   // 3..5 events
        List<Component> events = new ArrayList<>(eventCount);
        Map<UUID, Integer> hpPct = new LinkedHashMap<>();
        for (MemberInput m : members) hpPct.put(m.uuid(), success ? 90 : 75);

        int lootRolls = success ? 1 : 0;
        List<String> templates = dest.eventTemplates();
        for (int idx = 0; idx < eventCount; idx++) {
            String kind = templates.get(rng.nextInt(templates.size()));
            MemberInput actor = members.get(rng.nextInt(members.size()));
            boolean good;
            if ("rest".equals(kind)) {
                good = true;
            } else {
                int roll = rng.nextInt(100);
                good = roll < (success ? Math.min(88, chance + 12) : Math.max(25, chance - 18));
            }
            events.add(Component.translatable(
                    "expedition.hearthholm.event." + kind + "." + (good ? "good" : "bad"),
                    actor.name(), dest.title()));
            if (good) {
                lootRolls += 1 + rng.nextInt(3);   // 1..3 rolls on good event
                hpPct.computeIfPresent(actor.uuid(), (k, v) -> Math.min(Balance.EXPEDITION_HP_MAX_PERCENT, v + 8));
            } else {
                int dmg = 12 + rng.nextInt(18);
                hpPct.computeIfPresent(actor.uuid(), (k, v) ->
                        Mth.clamp(v - dmg, Balance.EXPEDITION_HP_MIN_PERCENT, Balance.EXPEDITION_HP_MAX_PERCENT));
            }
        }
        // Final injury variation across party (keeps returned HP strictly within 30..90%)
        for (MemberInput m : members) {
            int swing = rng.nextInt(15);
            hpPct.computeIfPresent(m.uuid(), (k, v) ->
                    Mth.clamp(v - (success ? swing / 2 : 10 + swing),
                            Balance.EXPEDITION_HP_MIN_PERCENT, Balance.EXPEDITION_HP_MAX_PERCENT));
        }

        if (!success) {
            lootRolls = Math.max(0, lootRolls / 3);
        }

        List<ItemStack> loot = new ArrayList<>();
        if (lootTable != null && level != null && lootRolls > 0) {
            LootParams params = new LootParams.Builder(level).create(LootContextParamSets.EMPTY);
            for (int r = 0; r < lootRolls; r++) {
                long rollSeed = seed ^ (0x9E3779B97F4A7C15L * (r + 1));
                for (ItemStack st : lootTable.getRandomItems(params, rollSeed)) {
                    mergeLoot(loot, st);
                }
            }
        }

        String unlockedBp = null;
        if (success && s != null && rng.nextInt(100) < 35) {
            ExpeditionRewards.BonusReward bonus = ExpeditionRewards.rollBonus(s, dest.danger(), rng);
            if (bonus.unlockedBlueprintId() != null) {
                unlockedBp = bonus.unlockedBlueprintId();
            } else {
                ItemStack marks = bonus.marksStack();
                if (!marks.isEmpty()) mergeLoot(loot, marks);
            }
        }

        int xpEach = success
                ? Balance.EXPEDITION_SUCCESS_XP_BASE + dest.danger() * 10
                : Balance.EXPEDITION_FAIL_XP_BASE + dest.danger() * 4;

        UUID fallenId = null;
        String fallenName = null;
        if (!success && dest.danger() >= 4 && !members.isEmpty()) {
            for (MemberInput m : members) {
                if (rng.nextInt(100) < Balance.EXPEDITION_DEATH_CHANCE_PERCENT) {
                    fallenId = m.uuid();
                    fallenName = m.name();
                    break;
                }
            }
        }

        return new Resolution(success, totalPower, chance, List.copyOf(events),
                List.copyOf(loot), xpEach, Map.copyOf(hpPct), fallenId, fallenName, unlockedBp);
    }

    private static void mergeLoot(List<ItemStack> out, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack rem = stack.copy();
        for (ItemStack existing : out) {
            if (!ItemStack.isSameItemSameComponents(existing, rem)) continue;
            int room = existing.getMaxStackSize() - existing.getCount();
            if (room > 0) {
                int move = Math.min(room, rem.getCount());
                existing.grow(move);
                rem.shrink(move);
                if (rem.isEmpty()) return;
            }
        }
        if (!rem.isEmpty()) out.add(rem);
    }
}
