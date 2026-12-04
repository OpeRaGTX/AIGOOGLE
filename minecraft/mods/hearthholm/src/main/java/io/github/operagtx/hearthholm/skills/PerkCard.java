package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.network.Views;
import net.minecraft.network.chat.Component;
import java.util.*;

public record PerkCard(String id, Component label, Component tip, boolean available) {
    public static List<PerkCard> rows(Views.Settler view) {
        List<PerkCard> result = new ArrayList<>();
        var trade = view.profession();
        var own = Perks.forProfession(trade);
        List<String> ids = new ArrayList<>(own);
        if (!Perks.source(trade).equals(trade))
            for (String id : Perks.forProfession(Perks.source(trade))) if (view.perks().contains(id)) ids.add(id);
        for (String id : ids) {
            int tier = Perks.tierOf(id);
            boolean carried = !own.contains(id);
            Component status;
            boolean buy = false;
            if (view.perks().contains(id)) status = text("perk_owned");
            else if (view.level() < tier) status = text("perk_locked", tier);
            else if (!own.getFirst().equals(id) && !view.perks().contains(own.getFirst())) status = text("perk_needs_prev");
            else { status = text("perk_buy", Perks.cost(id)); buy = true; }
            var label = (carried ? text("perk_carried") : text("perk_tier", tier)).copy()
                    .append(" · ").append(Perks.label(id)).append(" · ").append(status);
            result.add(new PerkCard(id, label, label.copy().append("\n").append(Component.translatable("perk.hearthholm." + id + ".desc")),
                    buy && view.family().stage() != 0 && !view.family().retired()));
        }
        if (result.isEmpty()) result.add(new PerkCard("", text("perk_none"), text("perk_none"), false));
        return result;
    }
    private static Component text(String key, Object... args) { return Component.translatable("gui.hearthholm." + key, args); }
}
