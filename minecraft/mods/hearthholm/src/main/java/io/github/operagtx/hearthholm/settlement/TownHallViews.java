package io.github.operagtx.hearthholm.settlement;

import io.github.operagtx.hearthholm.block.TownHallDeskBlock;
import io.github.operagtx.hearthholm.block.TownHallDeskBlockEntity;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Mint;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.MerchantArchetype;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;
import java.util.*;
import static io.github.operagtx.hearthholm.settlement.SettlementService.*;

/** Wave S1 (pure move out of SettlementService): building the town hall view (the Views.Settlement snapshot with the defence figures and the next-steps hints) that openTownHall sends to the client. */
public final class TownHallViews {
    private TownHallViews() {}

    static Views.Settlement view(ServerLevel level, Settlement s) {
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        List<Views.Resident> people = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            int flags = (r.family.stage() & 3) | (r.family.partner() != null ? 4 : 0) | (r.family.retired() ? 8 : 0);
            Component status = r.expeditionId != null
                    ? io.github.operagtx.hearthholm.expedition.Expeditions.awayStatus(level, s, r)
                    : r.status;
            people.add(new Views.Resident(r.uuid, r.profile, r.profession, r.mood, r.food, status, r.bed != null,
                    r.level, r.hp, r.maxHp, r.hasRequest, flags));
        }
        List<Views.Building> buildings = new ArrayList<>();
        for (BuildingRecord b : s.buildings) {
            buildings.add(new Views.Building(b.roles(), b.anchor(), b.beds().size(), b.containers().size(), b.comfort(), b.problem(), b.features()));
        }
        SettlementTier tier = s.tier();
        SettlementTier next = s.nextTier();
        return new Views.Settlement(s.center, s.displayName(), tier.key(), s.renown, next == null ? -1 : next.renown(),
                next == null ? "" : next.key(), s.residents.size(), s.popCap(), s.housingBeds().size(), s.freeBeds(),
                Storage.totalNutrition(storage), s.hireCost(), s.radius(), s.hallValid(), s.warehouseValid(),
                people, buildings, List.copyOf(s.candidates), hints(s, storage), defenseStats(level, s),
                Storage.count(storage, st -> st.is(ModItems.HEARTH_MARK)), Mint.describe(),
                Festival.daysUntil(level, s), Festival.cost(s), Map.copyOf(s.quests),
                List.copyOf(s.fallen), List.copyOf(s.chronicle), s.hasHeroMemorial(), s.dedicatedMemorialCount(),
                TierGoals.compute(s), Heating.readiness(level, s), io.github.operagtx.hearthholm.quest.StoryUi.view(level, s),
                io.github.operagtx.hearthholm.town.road.Roads.overviewSummary(level, s),
                List.copyOf(s.ballads),
                s.decrees.stream().map(io.github.operagtx.hearthholm.town.council.Decree::line).toList(),
                io.github.operagtx.hearthholm.town.council.CouncilBuild.proposalLine(level, s),
                io.github.operagtx.hearthholm.town.council.CouncilTrade.budgetMarks(s));
    }

    /** Saved stats plus the wave C defence figures the town hall shows (not saved). */
    static Map<String, Integer> defenseStats(ServerLevel level, Settlement s) {
        Map<String, Integer> out = new LinkedHashMap<>(s.stats);
        var r = s.raid;
        out.put("d.raid_eta", io.github.operagtx.hearthholm.threat.Threats.raidEta(level, s));
        out.put("d.raid_last", r.lastResult);
        out.put("d.raid_last_day", (int) Math.max(-1, r.lastDay));
        out.put("d.raid_won", r.won);
        out.put("d.raid_lost", r.lost);
        out.put("d.raid_strength", r.phase != io.github.operagtx.hearthholm.threat.RaidState.NONE ? r.strength
                : io.github.operagtx.hearthholm.threat.Threats.strength(level, s));
        out.put("d.raid_alive", io.github.operagtx.hearthholm.threat.Threats.alive(level, s));
        out.put("d.rift_open", s.rift.open() ? 1 : 0);
        out.put("d.rift_hp", s.rift.hp);
        out.put("d.rift_days", s.rift.nextDay < 0 ? -1 : (int) Math.max(0, s.rift.nextDay - day(level)));
        out.put("d.rift_closed", s.rift.closed);
        out.put("d.alarm", s.alarm ? 1 : 0);
        out.put("d.bells", s.bells.size());
        out.put("d.gates", s.gates.size());
        out.put("d.trophy", s.trophyInHall ? 1 : 0);
        out.put("d.outposts", io.github.operagtx.hearthholm.world.fort.FortManager.outpostCount(level, s.id));
        out.put("d.great_works", io.github.operagtx.hearthholm.town.GreatWorks.standingCount(level.getServer(), s));   // wave G4
        out.put("p1.trails", s.paveTrails ? 1 : 0);   // wave P1
        out.put("council.off", s.councilOff);         // wave S1
        out.put("t1.closed_beds", TerritoryMask.countClosedBeds(s));
        int guards = 0;
        for (ResidentRecord rr : s.residents) if (Professions.get(rr.profession).isCombat()) guards++;
        out.put("d.defenders", guards);

        long now = level.getGameTime();
        boolean fair = s.fairActive(now);
        boolean here = s.civic.caravanHere(now);
        int cState = fair ? 3 : here ? 2 : (s.tier().index() >= 1 ? 1 : 0);
        out.put("c.state", cState);
        if (fair) {
            out.put("c.mins", (int) Math.max(1L, (s.fair.endTick - now + 1199L) / 1200L));
            out.put("c.arch", MerchantArchetype.current(s).ordinal());
        } else if (here) {
            out.put("c.mins", (int) Math.max(1L, (s.civic.caravanEnd - now + 1199L) / 1200L));
            out.put("c.arch", MerchantArchetype.current(s).ordinal());
        } else {
            long nextDay = s.civic.lastCaravan < 0 ? 0L : Math.max(0L, s.civic.lastCaravan + Caravan.PERIOD - day(level));
            out.put("c.days", (int) nextDay);
            out.put("c.arch", MerchantArchetype.previewNext(s).ordinal());
        }
        out.put("s.on", io.github.operagtx.hearthholm.core.Balance.SEASONS_ENABLED != 0 ? 1 : 0);
        out.put("s.season", Seasons.season(level).ordinal());
        out.put("s.day", Seasons.dayOfSeason(level));
        out.put("s.len", Seasons.lengthDays());
        out.put("s.year", Seasons.year(level));

        int families = 0, children = 0;
        for (ResidentRecord rr : s.residents) {
            if (rr.family.stage() == io.github.operagtx.hearthholm.social.FamilyData.STAGE_CHILD) children++;
            UUID pid = rr.family.partner();
            if (pid != null && rr.uuid.compareTo(pid) < 0 && s.resident(pid) != null) families++;
        }
        out.put("f.families", families);
        long today = day(level);
        int fDays = io.github.operagtx.hearthholm.town.Festivals.daysUntil(level, today);   // wave F1: seasonal festival line of the Overview
        out.put("fest.days", fDays);
        out.put("fest.type", fDays < 0 ? -1 : io.github.operagtx.hearthholm.town.Festivals.typeOn(today + fDays).ordinal());
        out.put("fest.ok", io.github.operagtx.hearthholm.town.Festivals.eligible(s) ? 1 : 0);
        out.put("fest.phase", s.festival.day == today ? s.festival.phase : 0);
        out.put("fest.contest", io.github.operagtx.hearthholm.town.Festivals.contestOpen(level, s) ? 1 : 0);
        out.put("f.children", children);
        for (String p : s.doubleShift) out.put("shift." + p, 1);   // wave W5: professions on a double shift
        var feast = io.github.operagtx.hearthholm.town.Feasts.active(s, today);   // wave W6: the big feast that still works
        out.put("feast.kind", feast == null ? 0 : feast.ordinal());
        out.put("feast.left", feast == null ? 0 : (int) (s.stats.getOrDefault("feast_until", 0) - today + 1));
        out.put("shift.min", Math.max(1, s.residents.size()) * io.github.operagtx.hearthholm.core.Balance.DOUBLE_SHIFT_MIN_FOOD_PER_RESIDENT);
        return out;
    }

    static List<Component> hints(Settlement s, List<Container> storage) {
        List<Component> out = new ArrayList<>();
        if (!s.hallValid()) out.add(Component.translatable("hint.hearthholm.build_hall"));
        if (s.housingBeds().isEmpty()) out.add(Component.translatable("hint.hearthholm.build_house"));
        if (!s.warehouseValid()) out.add(Component.translatable("hint.hearthholm.build_warehouse"));
        if (s.residents.isEmpty()) out.add(Component.translatable("hint.hearthholm.hire_first"));
        if (s.residents.stream().anyMatch(r -> r.profession.equals(Professions.UNEMPLOYED_ID)))
            out.add(Component.translatable("hint.hearthholm.assign_jobs"));
        if (!s.residents.isEmpty() && s.sites.isEmpty()) out.add(Component.translatable("hint.hearthholm.place_markers"));
        if (s.warehouseValid() && Storage.totalNutrition(storage) < 20) out.add(Component.translatable("hint.hearthholm.stock_food"));
        for (Workshop w : Workshop.values()) {
            if (CraftPlanner.hasCrafter(s, w) && CraftPlanner.workshop(s, w) == null)
                out.add(Component.translatable("hint.hearthholm.build_workshop", w.label()));
        }
        SettlementTier next = s.nextTier();
        if (next != null && out.size() < 4) {
            out.add(Component.translatable("hint.hearthholm.next_tier", next.label(), next.renown()));
            List<String> unlocks = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.unlockedAt(next.index());
            if (!unlocks.isEmpty() && out.size() < 5) {
                net.minecraft.network.chat.MutableComponent names = Component.empty();
                for (int i = 0; i < unlocks.size(); i++)
                    names.append(i == 0 ? Component.empty() : Component.literal(", ")).append(Component.translatable("blueprint.hearthholm." + unlocks.get(i)));
                out.add(Component.translatable("hint.hearthholm.tier_unlocks", next.label(), names));
            }
        }
        return out;
    }
}
