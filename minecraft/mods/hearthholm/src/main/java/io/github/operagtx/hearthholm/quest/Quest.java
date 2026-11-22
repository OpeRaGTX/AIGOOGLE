package io.github.operagtx.hearthholm.quest;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

public record Quest(
        String id,
        Component title,
        Component description,
        Component reward,
        int requiredMinerLevel,
        boolean requiresSmith,
        int requiredGuardsOrWarriors
) {
    public Quest(String id, Component title, Component description, Component reward, int requiredMinerLevel, boolean requiresSmith) {
        this(id, title, description, reward, requiredMinerLevel, requiresSmith, 0);
    }

    public record ReqStatus(Component label, boolean met) {}

    public List<ReqStatus> checkClient(List<Views.Resident> people) {
        List<ReqStatus> list = new ArrayList<>();
        int maxMiner = 0;
        boolean hasSmith = false;
        int guardsOrWarriors = 0;
        for (Views.Resident r : people) {
            if (r.profession().equals(Professions.MINER.id())) {
                maxMiner = Math.max(maxMiner, r.level());
            }
            if (r.profession().equals(Professions.SMITH.id())) {
                hasSmith = true;
            }
            if (r.profession().equals(Professions.GUARD.id()) || r.profession().equals(Professions.WARRIOR.id())) {
                guardsOrWarriors++;
            }
        }
        if (requiredMinerLevel > 0) {
            list.add(new ReqStatus(Component.translatable("quest.hearthholm.req.miner_level", requiredMinerLevel, maxMiner), maxMiner >= requiredMinerLevel));
        }
        if (requiresSmith) {
            list.add(new ReqStatus(Component.translatable("quest.hearthholm.req.smith"), hasSmith));
        }
        if (requiredGuardsOrWarriors > 0) {
            list.add(new ReqStatus(Component.translatable("quest.hearthholm.req.guards_or_warriors", requiredGuardsOrWarriors, guardsOrWarriors), guardsOrWarriors >= requiredGuardsOrWarriors));
        }
        return list;
    }

    public boolean isClientEligible(List<Views.Resident> people) {
        for (ReqStatus s : checkClient(people)) {
            if (!s.met()) return false;
        }
        return true;
    }

    public boolean isServerEligible(List<ResidentRecord> residents) {
        int maxMiner = 0;
        boolean hasSmith = false;
        int guardsOrWarriors = 0;
        for (ResidentRecord r : residents) {
            if (r.profession.equals(Professions.MINER.id())) {
                maxMiner = Math.max(maxMiner, r.level);
            }
            if (r.profession.equals(Professions.SMITH.id())) {
                hasSmith = true;
            }
            if (r.profession.equals(Professions.GUARD.id()) || r.profession.equals(Professions.WARRIOR.id())) {
                guardsOrWarriors++;
            }
        }
        if (requiredMinerLevel > 0 && maxMiner < requiredMinerLevel) return false;
        if (requiresSmith && !hasSmith) return false;
        return requiredGuardsOrWarriors <= 0 || guardsOrWarriors >= requiredGuardsOrWarriors;
    }
}
