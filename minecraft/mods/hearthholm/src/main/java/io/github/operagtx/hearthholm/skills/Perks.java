package io.github.operagtx.hearthholm.skills;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import java.util.*;

public final class Perks {
    private Perks() {}
    public static final Codec<Set<String>> CODEC = Codec.STRING.listOf().xmap(Set::copyOf, List::copyOf);
    private static final Map<String, List<String>> TABLE = Map.ofEntries(
            Map.entry("fisher", List.of("fisher_net", "fisher_treasure")),
            Map.entry("farmer", List.of("farmer_growth", "farmer_bounty")),
            Map.entry("herder", List.of("herder_hunter", "herder_butcher")),
            Map.entry("carpenter", List.of("carpenter_thrift", "carpenter_double")),
            Map.entry("mason", List.of("mason_thrift", "mason_stonecutter")),
            Map.entry("smith", List.of("smith_temper", "smith_armorer")),
            Map.entry("cook", List.of("cook_hearty", "cook_feast")),
            Map.entry("guard", List.of("guard_bodyguard")),
            Map.entry("knight", List.of("knight_oath")),
            Map.entry("warrior", List.of("warrior_dash")),
            Map.entry("cavalryman", List.of("cavalryman_banner")),
            Map.entry("archer", List.of("archer_arrows")),
            Map.entry("crossbowman", List.of("crossbowman_blast")),
            Map.entry("builder", List.of("builder_fast", "builder_thrift")),
            Map.entry("hauler", List.of("hauler_legs", "hauler_bag")),
            Map.entry("healer", List.of("healer_medic", "healer_last_chance")));

    public static List<String> forProfession(Identifier trade) {
        return TABLE.getOrDefault(trade.getPath(), List.of());
    }

    public static Identifier source(Identifier rank) {
        if (rank.equals(Professions.KNIGHT_ID)) return Professions.GUARD.id();
        if (rank.equals(Professions.CROSSBOWMAN_ID)) return Professions.ARCHER.id();
        if (rank.equals(Professions.CAVALRYMAN_ID)) return Professions.WARRIOR.id();
        return rank;
    }

    public static boolean owned(SettlerEntity e, String id) { return e.perks.contains(id); }

    public static boolean active(SettlerEntity e, String id) {
        if (!owned(e, id) || e.isRetired() || !e.isAdult()) return false;
        var trade = e.professionId();
        if (forProfession(trade).contains(id)) return true;
        return forProfession(source(trade)).contains(id) && !(id.equals("warrior_dash") && e.isPassenger());
    }

    public static int tierOf(String id) {
        var row = TABLE.get(id.substring(0, id.indexOf('_')));
        return row.indexOf(id) == 0 ? Balance.PERK_LEVEL_1 : Balance.PERK_LEVEL_2;
    }

    public static int cost(String id) {
        return tierOf(id) == Balance.PERK_LEVEL_1 ? Balance.PERK_COST_1 : Balance.PERK_COST_2;
    }

    public static Component label(String id) { return Component.translatable("perk.hearthholm." + id); }
}
