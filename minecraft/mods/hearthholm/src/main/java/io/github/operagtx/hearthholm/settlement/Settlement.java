package io.github.operagtx.hearthholm.settlement;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.block.WarehouseLedgerBlock;
import io.github.operagtx.hearthholm.block.WorkshopBlock;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.threat.RiftState;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** One player settlement. Mutable; persisted by {@link SettlementManager}. */
public final class Settlement {
    public record SiteRecord(BlockPos pos, Identifier type) {
        public static final Codec<SiteRecord> CODEC = RecordCodecBuilder.create(i -> i.group(
                BlockPos.CODEC.fieldOf("pos").forGetter(SiteRecord::pos),
                Identifier.CODEC.fieldOf("type").forGetter(SiteRecord::type)
        ).apply(i, SiteRecord::new));
    }

    /** "Keep {@code amount} of {@code id} in the warehouse" (order board). Ids keep unknown items harmless. */
    public record Order(Identifier id, int amount) {
        public static final Codec<Order> CODEC = RecordCodecBuilder.create(i -> i.group(
                Identifier.CODEC.fieldOf("item").forGetter(Order::id),
                Codec.INT.fieldOf("amount").forGetter(Order::amount)
        ).apply(i, Order::new));

        public Order(Item item, int amount) {
            this(BuiltInRegistries.ITEM.getKey(item), amount);
        }

        public Item item() {
            return BuiltInRegistries.ITEM.getValue(id);
        }
    }

    private static final Codec<BlockPos> BLOCK_POS_STRING_CODEC = Codec.STRING.xmap(
            str -> {
                String[] p = str.split(",");
                return new BlockPos(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()), Integer.parseInt(p[2].trim()));
            },
            pos -> pos.getX() + "," + pos.getY() + "," + pos.getZ()
    );

    /** Fields added after the first release (kept in a second map codec: a record codec holds 16 fields). */
    private record Extra(List<BlockPos> workshops, List<Order> orders, int marksMinted, long lastFestival, long festivalStart, long festivalEnd,
                         RaidState raid, RiftState rift, boolean alarm, List<BlockPos> bells, List<BlockPos> gates, List<BlockPos> trophies, Civic civic,
                         List<BlockPos> foremanTasks, Map<String, String> quests, Map<BlockPos, String> chestRoles) {
        static final MapCodec<Extra> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                BlockPos.CODEC.listOf().optionalFieldOf("workshops", List.of()).forGetter(Extra::workshops),
                Order.CODEC.listOf().optionalFieldOf("orders", List.of()).forGetter(Extra::orders),
                Codec.INT.optionalFieldOf("marks_minted", 0).forGetter(Extra::marksMinted),
                Codec.LONG.optionalFieldOf("last_festival", -1L).forGetter(Extra::lastFestival),
                Codec.LONG.optionalFieldOf("festival_start", -1L).forGetter(Extra::festivalStart),
                Codec.LONG.optionalFieldOf("festival_end", -1L).forGetter(Extra::festivalEnd),
                RaidState.CODEC.optionalFieldOf("raid").forGetter(e -> java.util.Optional.of(e.raid())),
                RiftState.CODEC.optionalFieldOf("rift").forGetter(e -> java.util.Optional.of(e.rift())),
                Codec.BOOL.optionalFieldOf("alarm", false).forGetter(Extra::alarm),
                BlockPos.CODEC.listOf().optionalFieldOf("bells", List.of()).forGetter(Extra::bells),
                BlockPos.CODEC.listOf().optionalFieldOf("gates", List.of()).forGetter(Extra::gates),
                BlockPos.CODEC.listOf().optionalFieldOf("trophies", List.of()).forGetter(Extra::trophies),
                Civic.CODEC.optionalFieldOf("civic").forGetter(e -> java.util.Optional.of(e.civic())),
                BlockPos.CODEC.listOf().optionalFieldOf("foreman_tasks", List.of()).forGetter(Extra::foremanTasks),
                Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("quests", Map.of()).forGetter(Extra::quests),
                Codec.unboundedMap(BLOCK_POS_STRING_CODEC, Codec.STRING).optionalFieldOf("chest_roles", Map.of()).forGetter(Extra::chestRoles)
        ).apply(i, (w, o, m, lf, fs, fe, raid, rift, alarm, bells, gates, trophies, civic, foremanTasks, quests, chestRoles) -> new Extra(w, o, m, lf, fs, fe,
                raid.orElseGet(RaidState::new), rift.orElseGet(RiftState::new), alarm, bells, gates, trophies,
                civic.orElseGet(Civic::new), foremanTasks, quests, chestRoles)));
    }

    private static final MapCodec<Settlement> BASE_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(s -> s.id),
            Codec.STRING.optionalFieldOf("name", "").forGetter(s -> s.name),
            UUIDUtil.CODEC.fieldOf("owner").forGetter(s -> s.owner),
            Codec.STRING.optionalFieldOf("owner_name", "").forGetter(s -> s.ownerName),
            Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(s -> s.dimension),
            BlockPos.CODEC.fieldOf("center").forGetter(s -> s.center),
            Codec.BOOL.optionalFieldOf("desk_present", true).forGetter(s -> s.deskPresent),
            Codec.INT.optionalFieldOf("renown", 0).forGetter(s -> s.renown),
            ResidentRecord.CODEC.listOf().optionalFieldOf("residents", List.of()).forGetter(s -> s.residents),
            BuildingRecord.CODEC.listOf().optionalFieldOf("buildings", List.of()).forGetter(s -> s.buildings),
            BlockPos.CODEC.listOf().optionalFieldOf("ledgers", List.of()).forGetter(s -> s.ledgers),
            SiteRecord.CODEC.listOf().optionalFieldOf("sites", List.of()).forGetter(s -> s.sites),
            SettlerProfile.CODEC.listOf().optionalFieldOf("candidates", List.of()).forGetter(s -> s.candidates),
            Codec.LONG.optionalFieldOf("candidates_day", -1L).forGetter(s -> s.candidatesDay),
            Codec.LONG.listOf().optionalFieldOf("awarded", List.of()).forGetter(s -> List.copyOf(s.awarded)),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("stats", Map.of()).forGetter(s -> s.stats)
    ).apply(i, (id, name, owner, ownerName, dim, center, desk, renown, residents, buildings, ledgers, sites,
                candidates, cday, awarded, stats) -> {
        Settlement s = new Settlement(id, owner, dim, center);
        s.name = name;
        s.ownerName = ownerName;
        s.deskPresent = desk;
        s.renown = renown;
        s.residents.addAll(residents);
        s.buildings.addAll(buildings);
        s.ledgers.addAll(ledgers);
        s.sites.addAll(sites);
        s.candidates.addAll(candidates);
        s.candidatesDay = cday;
        s.awarded.addAll(awarded);
        s.stats.putAll(stats);
        return s;
    }));

    /** Additional persistent fields (third map codec, fully backwards-compatible with existing saves). */
    private record Extra2(List<Order> tavernOrders, List<io.github.operagtx.hearthholm.blueprint.BuildProject> buildQueue,
                          Map<String, Integer> caravanBought, MasterVisit masterVisit,
                          List<FallenHero> fallen, List<ChronicleEntry> chronicle, List<BlockPos> memorials,
                          long nextMemorialVisitTick, long deskGraceUntil) {
        static final MapCodec<Extra2> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Order.CODEC.listOf().optionalFieldOf("tavern_orders", List.of()).forGetter(Extra2::tavernOrders),
                io.github.operagtx.hearthholm.blueprint.BuildProject.CODEC.listOf().optionalFieldOf("build_queue", List.of()).forGetter(Extra2::buildQueue),
                Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("caravan_bought", Map.of()).forGetter(Extra2::caravanBought),
                MasterVisit.CODEC.optionalFieldOf("master_visit").forGetter(e -> Optional.of(e.masterVisit())),
                FallenHero.CODEC.listOf().optionalFieldOf("fallen", List.of()).forGetter(Extra2::fallen),
                ChronicleEntry.CODEC.listOf().optionalFieldOf("chronicle", List.of()).forGetter(Extra2::chronicle),
                BlockPos.CODEC.listOf().optionalFieldOf("memorials", List.of()).forGetter(Extra2::memorials),
                Codec.LONG.optionalFieldOf("next_memorial_visit", 0L).forGetter(Extra2::nextMemorialVisitTick),
                Codec.LONG.optionalFieldOf("desk_grace_until", 0L).forGetter(Extra2::deskGraceUntil)   // wave N2: end of the town hall relocation grace period (game time, 0 = none)
        ).apply(i, (t, b, cb, mv, f, ch, mem, nextVis, grace) -> new Extra2(t, b, cb, mv.orElseGet(MasterVisit::new), f, ch, mem, nextVis, grace)));
    }

    /** Wave N4+: third extension map codec so BASE/Extra/Extra2 stay under DFU's 16-field limit. */
    private record Extra3(
            FairState fair,
            List<io.github.operagtx.hearthholm.expedition.Expedition> expeditions,
            List<String> expeditionDestinations,
            long expeditionDestSeed,
            long expeditionDestDay,
            List<io.github.operagtx.hearthholm.expedition.Expedition.HistoryEntry> expeditionHistory,
            List<UUID> pendingWidowed,
            List<UUID> pendingFamily,
            io.github.operagtx.hearthholm.quest.StoryState story,
            FestivalState festival
    ) {
        static final MapCodec<Extra3> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                FairState.CODEC.optionalFieldOf("fair").forGetter(e -> Optional.of(e.fair())),
                io.github.operagtx.hearthholm.expedition.Expedition.CODEC.listOf().optionalFieldOf("expeditions", List.of()).forGetter(Extra3::expeditions),
                Codec.STRING.listOf().optionalFieldOf("exp_destinations", List.of()).forGetter(Extra3::expeditionDestinations),
                Codec.LONG.optionalFieldOf("exp_dest_seed", 0L).forGetter(Extra3::expeditionDestSeed),
                Codec.LONG.optionalFieldOf("exp_dest_day", -1L).forGetter(Extra3::expeditionDestDay),
                io.github.operagtx.hearthholm.expedition.Expedition.HistoryEntry.CODEC.listOf().optionalFieldOf("exp_history", List.of()).forGetter(Extra3::expeditionHistory),
                UUIDUtil.CODEC.listOf().optionalFieldOf("pending_widowed", List.of()).forGetter(Extra3::pendingWidowed),
                UUIDUtil.CODEC.listOf().optionalFieldOf("pending_family", List.of()).forGetter(Extra3::pendingFamily),
                io.github.operagtx.hearthholm.quest.StoryState.CODEC.optionalFieldOf("story").forGetter(e -> Optional.of(e.story())),   // wave N6: old saves have none = not started
                FestivalState.CODEC.optionalFieldOf("festival").forGetter(e -> Optional.of(e.festival()))   // wave F1: old saves have none = idle
        ).apply(i, (fair, exps, dests, dSeed, dDay, hist, widowed, famFix, story, fest) ->
                new Extra3(fair.orElseGet(FairState::new), exps, dests, dSeed, dDay, hist, widowed, famFix,
                        story.orElseGet(io.github.operagtx.hearthholm.quest.StoryState::new), fest.orElseGet(FestivalState::new))));
    }

    /** Wave P1: fourth extension map codec (finished buildings registry and trail paving toggle). */
    private record Extra4(List<BuiltStructure> builtStructures, boolean paveTrails) {
        static final MapCodec<Extra4> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                BuiltStructure.CODEC.listOf().optionalFieldOf("built_structures", List.of()).forGetter(Extra4::builtStructures),
                Codec.BOOL.optionalFieldOf("pave_trails", true).forGetter(Extra4::paveTrails)
        ).apply(i, Extra4::new));
    }

    /** Wave B1: fifth extension map codec (enemy damage log, bard songbook, town gazette). */
    private record Extra5(List<io.github.operagtx.hearthholm.world.damage.DamageEntry> damageLog,
                          List<io.github.operagtx.hearthholm.town.bard.Ballad> ballads,
                          List<io.github.operagtx.hearthholm.town.gazette.GazetteIssue> gazetteIssues,
                          List<BlockPos> noticeBoards,
                          long lastGazetteDay,
                          long lastBalladDay) {
        static final MapCodec<Extra5> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                io.github.operagtx.hearthholm.world.damage.DamageEntry.CODEC.listOf().optionalFieldOf("damage_log", List.of()).forGetter(Extra5::damageLog),
                io.github.operagtx.hearthholm.town.bard.Ballad.CODEC.listOf().optionalFieldOf("ballads", List.of()).forGetter(Extra5::ballads),
                io.github.operagtx.hearthholm.town.gazette.GazetteIssue.CODEC.listOf().optionalFieldOf("gazette_issues", List.of()).forGetter(Extra5::gazetteIssues),
                BlockPos.CODEC.listOf().optionalFieldOf("notice_boards", List.of()).forGetter(Extra5::noticeBoards),
                Codec.LONG.optionalFieldOf("last_gazette_day", -1L).forGetter(Extra5::lastGazetteDay),
                Codec.LONG.optionalFieldOf("last_ballad_day", -1L).forGetter(Extra5::lastBalladDay)
        ).apply(i, Extra5::new));
    }

    /**
     * Wave W4: markers for a field missing from an older save. A codec default is ONE shared object, so handing it to every
     * settlement would make all towns share one closed zone / harbour / lab / land; the decoder swaps each for a fresh one.
     */
    private static final TerritoryMask NO_CLOSED_ZONE = new TerritoryMask();
    private static final HarborState NO_HARBOR = new HarborState();
    private static final io.github.operagtx.hearthholm.town.lab.LabState NO_LAB = new io.github.operagtx.hearthholm.town.lab.LabState();
    private static final Land NO_LAND = new Land();

    private static <T> T fresh(T decoded, T marker, java.util.function.Supplier<T> make) {
        return decoded == marker ? make.get() : decoded;
    }

    /** Wave B2/S1/S2/S3/S4/T1/T2/T3: sixth extension (districts, theatre, council, decrees, plots, apprentices, militia, closed zone, treasury, roads). */
    private record Extra6(int districts, long theatreLastDay, int theatrePlay, int councilOff,
                          List<io.github.operagtx.hearthholm.town.council.Decree> decrees,
                          List<io.github.operagtx.hearthholm.town.council.RejectedPlot> rejectedPlots,
                          Map<UUID, Identifier> apprentices,
                          List<io.github.operagtx.hearthholm.town.council.MilitiaRecord> militia,
                          TerritoryMask closedZone,
                          List<MasterpieceRecord> masterpieces,
                          long lastMasterpieceDay,
                          Map<UUID, Long> masterLastDay,
                          List<RoadLink> roads,
                          List<ConvoyRecord> convoys,
                          List<ConvoyRecord.ConvoyLog> convoyLog,
                          HarborState harbor) {
        static final MapCodec<Extra6> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                Codec.INT.optionalFieldOf("districts", 0).forGetter(Extra6::districts),
                Codec.LONG.optionalFieldOf("theatre_last_day", -1L).forGetter(Extra6::theatreLastDay),
                Codec.INT.optionalFieldOf("theatre_play", 0).forGetter(Extra6::theatrePlay),
                Codec.INT.optionalFieldOf("council_off", 0).forGetter(Extra6::councilOff),
                io.github.operagtx.hearthholm.town.council.Decree.CODEC.listOf().optionalFieldOf("decrees", List.of()).forGetter(Extra6::decrees),
                io.github.operagtx.hearthholm.town.council.RejectedPlot.CODEC.listOf().optionalFieldOf("rejected_plots", List.of()).forGetter(Extra6::rejectedPlots),
                Codec.unboundedMap(UUIDUtil.STRING_CODEC, Identifier.CODEC).optionalFieldOf("apprentices", Map.of()).forGetter(Extra6::apprentices),
                io.github.operagtx.hearthholm.town.council.MilitiaRecord.CODEC.listOf().optionalFieldOf("militia", List.of()).forGetter(Extra6::militia),
                TerritoryMask.CODEC.optionalFieldOf("closed_zone", NO_CLOSED_ZONE).forGetter(Extra6::closedZone),
                MasterpieceRecord.CODEC.listOf().optionalFieldOf("masterpieces", List.of()).forGetter(Extra6::masterpieces),
                Codec.LONG.optionalFieldOf("last_masterpiece_day", -1000L).forGetter(Extra6::lastMasterpieceDay),
                Codec.unboundedMap(UUIDUtil.STRING_CODEC, Codec.LONG).optionalFieldOf("master_last_day", Map.of()).forGetter(Extra6::masterLastDay),
                RoadLink.CODEC.listOf().optionalFieldOf("roads", List.of()).forGetter(Extra6::roads),
                ConvoyRecord.CODEC.listOf().optionalFieldOf("convoys", List.of()).forGetter(Extra6::convoys),
                ConvoyRecord.ConvoyLog.CODEC.listOf().optionalFieldOf("convoy_log", List.of()).forGetter(Extra6::convoyLog),
                HarborState.CODEC.optionalFieldOf("harbor", NO_HARBOR).forGetter(Extra6::harbor)   // wave T4
        ).apply(i, Extra6::new));
    }

    private record Extra7(io.github.operagtx.hearthholm.town.diplomacy.GuestRights.Mask guestRights,
                          List<io.github.operagtx.hearthholm.town.cosy.PetRecord> pets, List<BlockPos> housewarmed,
                          boolean housewarmInit, Map<String, Long> petGrief,
                          io.github.operagtx.hearthholm.town.lab.LabState lab, Land land, List<String> doubleShift) {
        static final MapCodec<Extra7> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
                io.github.operagtx.hearthholm.town.diplomacy.GuestRights.Mask.CODEC
                        .optionalFieldOf("guest_rights", io.github.operagtx.hearthholm.town.diplomacy.GuestRights.Mask.DEFAULT)
                        .forGetter(Extra7::guestRights),
                io.github.operagtx.hearthholm.town.cosy.PetRecord.CODEC.listOf().optionalFieldOf("pets", List.of()).forGetter(Extra7::pets),   // wave U1
                BlockPos.CODEC.listOf().optionalFieldOf("housewarmed", List.of()).forGetter(Extra7::housewarmed),
                Codec.BOOL.optionalFieldOf("housewarm_init", false).forGetter(Extra7::housewarmInit),
                Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("pet_grief", Map.of()).forGetter(Extra7::petGrief),
                io.github.operagtx.hearthholm.town.lab.LabState.CODEC.optionalFieldOf("lab", NO_LAB).forGetter(Extra7::lab),   // wave W1
                Land.CODEC.optionalFieldOf("land", NO_LAND).forGetter(Extra7::land),   // wave W4
                Codec.STRING.listOf().optionalFieldOf("double_shift", List.of()).forGetter(Extra7::doubleShift)   // wave W5
        ).apply(i, Extra7::new));
    }

    public static final Codec<Settlement> CODEC = Codec.mapPair(Codec.mapPair(Codec.mapPair(Codec.mapPair(
            Codec.mapPair(Codec.mapPair(Codec.mapPair(BASE_CODEC, Extra.CODEC), Extra2.CODEC), Extra3.CODEC), Extra4.CODEC),
            Extra5.CODEC), Extra6.CODEC), Extra7.CODEC).xmap(outerTop -> {
        var top = outerTop.getFirst();
        var root = top.getFirst();
        var e4 = root.getFirst();
        var e3 = e4.getFirst();
        var outer = e3.getFirst();
        var p = outer.getFirst();
        Settlement s = p.getFirst();
        s.workshops.addAll(p.getSecond().workshops());
        s.orders.addAll(p.getSecond().orders());
        s.marksMinted = p.getSecond().marksMinted();
        s.lastFestival = p.getSecond().lastFestival();
        s.festivalStart = p.getSecond().festivalStart();
        s.festivalEnd = p.getSecond().festivalEnd();
        s.raid = p.getSecond().raid();
        s.rift = p.getSecond().rift();
        s.alarm = p.getSecond().alarm();
        s.bells.addAll(p.getSecond().bells());
        s.gates.addAll(p.getSecond().gates());
        s.trophies.addAll(p.getSecond().trophies());
        s.civic = p.getSecond().civic();
        s.foremanTasks.addAll(p.getSecond().foremanTasks());
        s.quests.putAll(p.getSecond().quests());
        s.chestRoles.putAll(p.getSecond().chestRoles());
        s.tavernOrders.addAll(outer.getSecond().tavernOrders());
        s.buildQueue.addAll(outer.getSecond().buildQueue());
        s.caravanBought.putAll(outer.getSecond().caravanBought());
        s.masterVisit = outer.getSecond().masterVisit();
        s.fallen.addAll(outer.getSecond().fallen());
        s.chronicle.addAll(outer.getSecond().chronicle());
        s.memorials.addAll(outer.getSecond().memorials());
        s.nextMemorialVisitTick = outer.getSecond().nextMemorialVisitTick();
        s.deskGraceUntil = outer.getSecond().deskGraceUntil();
        s.fair = e3.getSecond().fair();
        s.expeditions.addAll(e3.getSecond().expeditions());
        s.expeditionDestinations.addAll(e3.getSecond().expeditionDestinations());
        s.expeditionDestSeed = e3.getSecond().expeditionDestSeed();
        s.expeditionDestDay = e3.getSecond().expeditionDestDay();
        s.expeditionHistory.addAll(e3.getSecond().expeditionHistory());
        s.pendingWidowed.addAll(e3.getSecond().pendingWidowed());
        s.pendingFamily.addAll(e3.getSecond().pendingFamily());
        s.story = e3.getSecond().story();
        s.festival = e3.getSecond().festival();
        s.builtStructures.addAll(e4.getSecond().builtStructures());
        s.paveTrails = e4.getSecond().paveTrails();
        s.damageLog.addAll(root.getSecond().damageLog());
        s.ballads.addAll(root.getSecond().ballads());
        s.gazetteIssues.addAll(root.getSecond().gazetteIssues());
        s.noticeBoards.addAll(root.getSecond().noticeBoards());
        s.lastGazetteDay = root.getSecond().lastGazetteDay();
        s.lastBalladDay = root.getSecond().lastBalladDay();
        s.districts = Math.max(0, top.getSecond().districts());
        s.theatreLastDay = top.getSecond().theatreLastDay();
        s.theatrePlay = top.getSecond().theatrePlay();
        s.councilOff = top.getSecond().councilOff();
        s.decrees.addAll(top.getSecond().decrees());
        s.rejectedPlots.addAll(top.getSecond().rejectedPlots());
        s.apprentices.putAll(top.getSecond().apprentices());
        s.militia.addAll(top.getSecond().militia());
        s.closedZone = fresh(top.getSecond().closedZone(), NO_CLOSED_ZONE, TerritoryMask::new);
        s.masterpieces.addAll(top.getSecond().masterpieces());
        s.lastMasterpieceDay = top.getSecond().lastMasterpieceDay();
        s.masterLastDay.putAll(top.getSecond().masterLastDay());
        s.roads.addAll(top.getSecond().roads());
        s.convoys.addAll(top.getSecond().convoys());
        s.convoyLog.addAll(top.getSecond().convoyLog());
        s.harbor = fresh(top.getSecond().harbor(), NO_HARBOR, HarborState::new);
        s.guestRights = outerTop.getSecond().guestRights();
        s.pets.addAll(outerTop.getSecond().pets());   // wave U1
        s.housewarmed.addAll(outerTop.getSecond().housewarmed());
        s.housewarmInit = outerTop.getSecond().housewarmInit();
        s.petGrief.putAll(outerTop.getSecond().petGrief());
        s.lab = fresh(outerTop.getSecond().lab(), NO_LAB, io.github.operagtx.hearthholm.town.lab.LabState::new);   // wave W1
        s.land = fresh(outerTop.getSecond().land(), NO_LAND, Land::new);   // wave W4
        s.doubleShift.addAll(outerTop.getSecond().doubleShift());   // wave W5
        return s;
    }, s -> Pair.of(Pair.of(Pair.of(Pair.of(Pair.of(Pair.of(Pair.of(s, new Extra(List.copyOf(s.workshops), List.copyOf(s.orders), s.marksMinted,
            s.lastFestival, s.festivalStart, s.festivalEnd, s.raid, s.rift, s.alarm, List.copyOf(s.bells),
            List.copyOf(s.gates), List.copyOf(s.trophies), s.civic, List.copyOf(s.foremanTasks), Map.copyOf(s.quests), Map.copyOf(s.chestRoles))),
            new Extra2(List.copyOf(s.tavernOrders), List.copyOf(s.buildQueue), Map.copyOf(s.caravanBought), s.masterVisit,
                    List.copyOf(s.fallen), List.copyOf(s.chronicle), List.copyOf(s.memorials), s.nextMemorialVisitTick, s.deskGraceUntil)),
            new Extra3(s.fair, List.copyOf(s.expeditions), List.copyOf(s.expeditionDestinations), s.expeditionDestSeed,
                    s.expeditionDestDay, List.copyOf(s.expeditionHistory), List.copyOf(s.pendingWidowed), List.copyOf(s.pendingFamily), s.story, s.festival)),
            new Extra4(List.copyOf(s.builtStructures), s.paveTrails)),
            new Extra5(List.copyOf(s.damageLog), List.copyOf(s.ballads), List.copyOf(s.gazetteIssues),
                    List.copyOf(s.noticeBoards), s.lastGazetteDay, s.lastBalladDay)),
            new Extra6(s.districts, s.theatreLastDay, s.theatrePlay, s.councilOff, List.copyOf(s.decrees),
                    List.copyOf(s.rejectedPlots), Map.copyOf(s.apprentices), List.copyOf(s.militia), s.closedZone,
                    List.copyOf(s.masterpieces), s.lastMasterpieceDay, Map.copyOf(s.masterLastDay),
                    List.copyOf(s.roads), List.copyOf(s.convoys), List.copyOf(s.convoyLog), s.harbor)),
            new Extra7(s.guestRights, List.copyOf(s.pets), List.copyOf(s.housewarmed), s.housewarmInit, Map.copyOf(s.petGrief), s.lab, s.land, List.copyOf(s.doubleShift)))).codec();

    public final UUID id;
    public final UUID owner;
    public final ResourceKey<Level> dimension;
    public String name = "";
    public String ownerName = "";
    public BlockPos center;
    public boolean deskPresent = true;
    /** Wave N2: game time until which a settlement whose town hall desk was removed stays fully active (0 = no grace running). */
    public long deskGraceUntil;
    public int renown;
    public final List<ResidentRecord> residents = new ArrayList<>();
    public final List<BuildingRecord> buildings = new ArrayList<>();
    public final List<BlockPos> ledgers = new ArrayList<>();
    public final List<SiteRecord> sites = new ArrayList<>();
    public final List<SettlerProfile> candidates = new ArrayList<>();
    public long candidatesDay = -1;
    public final Set<Long> awarded = new HashSet<>();
    public final Map<String, Integer> stats = new HashMap<>();
    /** Wave N7.5: residents whose partner died while they were unloaded or away; applied (partner cleared, "widowed" thought) when they next load. */
    public final List<UUID> pendingWidowed = new ArrayList<>();
    /** Wave N7.5: residents whose record family was corrected while they were unloaded; the record wins over their stale entity NBT on load. */
    public final List<UUID> pendingFamily = new ArrayList<>();
    public final List<BlockPos> workshops = new ArrayList<>();
    public final List<Order> orders = new ArrayList<>();
    /** Tavern Keg menu stock orders (Honey Pie, Mead, Ale, etc.) brewed/baked by the Innkeeper. */
    public final List<Order> tavernOrders = new ArrayList<>();
    /** Ordered construction queue created with the Construction Hammer (max BuildProject.MAX_QUEUE = 3). */
    public final List<io.github.operagtx.hearthholm.blueprint.BuildProject> buildQueue = new ArrayList<>();
    /** Per-offer purchase counts for the active caravan visit (key = offer slot index string). */
    public final Map<String, Integer> caravanBought = new HashMap<>();
    /** Active / historical state of the Traveling Master visiting the settlement's tavern. */
    public MasterVisit masterVisit = new MasterVisit();
    /** Wave N4: active Market Fair state (persisted in Extra3). */
    public FairState fair = new FairState();
    /** Wave F1: the seasonal festival of the current day (persisted in Extra3, optional field {@code festival}). */
    public FestivalState festival = new FestivalState();
    /** Wave N6: the main story chain (persisted in Extra3, optional field {@code story}). */
    public io.github.operagtx.hearthholm.quest.StoryState story = new io.github.operagtx.hearthholm.quest.StoryState();
    /** Wave N9: active world expeditions and board rotation state (persisted in Extra3). */
    public final List<io.github.operagtx.hearthholm.expedition.Expedition> expeditions = new ArrayList<>();
    public final List<String> expeditionDestinations = new ArrayList<>();
    public long expeditionDestSeed;
    public long expeditionDestDay = -1L;
    public final List<io.github.operagtx.hearthholm.expedition.Expedition.HistoryEntry> expeditionHistory = new ArrayList<>();
    /** Deceased residents (newest first) for the Town Hall Chronicle and Memorial Stone selection. */
    public final List<FallenHero> fallen = new ArrayList<>();
    /** Historical entries shown in the Town Hall Chronicle tab (newest first). */
    public final List<ChronicleEntry> chronicle = new ArrayList<>();
    /** Positions of placed Memorial Stones inside this settlement. */
    public final List<BlockPos> memorials = new ArrayList<>();
    /** Overworld game tick when a random resident will next visit a Memorial Stone (irregular multi-day schedule). */
    public long nextMemorialVisitTick;
    /** Last resident sent to honor a monument (avoids sending the exact same resident twice in a row). */
    public transient @Nullable UUID lastMemorialVisitor;
    /** Wave P1: finished blueprints (persisted in Extra4) + trail paving toggle & transient heat map. */
    public final List<BuiltStructure> builtStructures = new ArrayList<>();
    public boolean paveTrails = true;
    public transient final Map<BlockPos, Integer> trailHeat = new HashMap<>();
    public transient long lastTrailDecayDay = -1;
    /** Wave B1: enemy damage journal, bard songbook, town gazette issues & notice boards (persisted in Extra5). */
    public final List<io.github.operagtx.hearthholm.world.damage.DamageEntry> damageLog = new ArrayList<>();
    public final List<io.github.operagtx.hearthholm.town.bard.Ballad> ballads = new ArrayList<>();
    public final List<io.github.operagtx.hearthholm.town.gazette.GazetteIssue> gazetteIssues = new ArrayList<>();
    public final List<BlockPos> noticeBoards = new ArrayList<>();
    public long lastGazetteDay = -1L;
    public long lastBalladDay = -1L;
    /** Wave B2: districts founded beyond the top tier (each adds residents and territory), the theatre's last show day and next play. */
    public int districts = 0;
    public long theatreLastDay = -1L;
    public int theatrePlay = 0;
    /** Wave S1: council areas switched off (bitmask of Council.Area) and recent decrees; live council stock targets are transient. */
    public int councilOff = 0;
    public final List<io.github.operagtx.hearthholm.town.council.Decree> decrees = new ArrayList<>();
    public final List<io.github.operagtx.hearthholm.town.council.RejectedPlot> rejectedPlots = new ArrayList<>();
    public final Map<UUID, Identifier> apprentices = new HashMap<>();
    public final List<io.github.operagtx.hearthholm.town.council.MilitiaRecord> militia = new ArrayList<>();
    public final Map<net.minecraft.world.item.Item, Integer> councilStock = new HashMap<>();
    /** Wave T1: closed territory cells painted on the Town Hall map (persisted in Extra6). */
    public TerritoryMask closedZone = new TerritoryMask();
    /** Wave T2: Town Hall treasury masterpieces and cooldowns (persisted in Extra6). */
    public final List<MasterpieceRecord> masterpieces = new ArrayList<>();
    public long lastMasterpieceDay = -1000L;
    public final Map<UUID, Long> masterLastDay = new HashMap<>();
    /** Wave T3: inter-town roads, incoming convoys, and recent convoy log (persisted in Extra6). */
    public final List<RoadLink> roads = new ArrayList<>();
    /** Wave T4: the harbour (mooring post, pier, trading ship, boats at sea). */
    public HarborState harbor = new HarborState();
    /** Wave W1: the engineer's research and assembly queue. */
    public io.github.operagtx.hearthholm.town.lab.LabState lab = new io.github.operagtx.hearthholm.town.lab.LabState();
    /** Wave W5: professions on a double shift (profession id paths; Extra7). */
    public final java.util.Set<String> doubleShift = new java.util.LinkedHashSet<>();
    /** Wave W4: the town hall's painted land and the quarters bought with boundary stakes (Extra7). */
    public Land land = new Land();
    /** Wave V1: per-settlement guest permissions (persisted in Extra7). */
    public io.github.operagtx.hearthholm.town.diplomacy.GuestRights.Mask guestRights = io.github.operagtx.hearthholm.town.diplomacy.GuestRights.Mask.DEFAULT;
    /** Wave U1: family pets (Extra7). */
    public final List<io.github.operagtx.hearthholm.town.cosy.PetRecord> pets = new ArrayList<>();
    /** Wave U1: house anchors that already had their housewarming (Extra7); housewarmInit marks old saves' houses once, silently. */
    public final Set<BlockPos> housewarmed = new HashSet<>();
    public boolean housewarmInit;
    /** Wave U1: house anchor (asLong as text) -> day until which the family grieves and takes no new pet (Extra7). */
    public final Map<String, Long> petGrief = new HashMap<>();
    public final List<ConvoyRecord> convoys = new ArrayList<>();
    public final List<ConvoyRecord.ConvoyLog> convoyLog = new ArrayList<>();

    public @Nullable RoadLink roadTo(UUID other) {
        for (RoadLink r : roads) if (r.other().equals(other)) return r;
        return null;
    }

    public boolean replaceRoad(RoadLink updated) {
        for (int i = 0; i < roads.size(); i++) {
            if (roads.get(i).other().equals(updated.other())) {
                roads.set(i, updated);
                return true;
            }
        }
        return false;
    }

    public void recordConvoyLog(ConvoyRecord.ConvoyLog entry) {
        convoyLog.add(0, entry);
        while (convoyLog.size() > ConvoyRecord.ConvoyLog.MAX_LOGS) {
            convoyLog.removeLast();
        }
    }

    public @Nullable FallenHero fallenById(UUID heroId) {
        for (FallenHero h : fallen) if (h.id().equals(heroId)) return h;
        return null;
    }

    public boolean replaceFallen(FallenHero updated) {
        for (int i = 0; i < fallen.size(); i++) {
            if (fallen.get(i).id().equals(updated.id())) {
                fallen.set(i, updated);
                return true;
            }
        }
        return false;
    }

    /** True when at least one defender has an active Memorial Stone granting "For Fallen Comrades" morale. */
    public boolean hasHeroMemorial() {
        for (FallenHero h : fallen) {
            if (h.defender() && h.memorialPos() != null) return true;
        }
        return false;
    }

    public int dedicatedMemorialCount() {
        int n = 0;
        for (FallenHero h : fallen) {
            if (h.memorialPos() != null) n++;
        }
        return n;
    }

    public void addChronicle(ChronicleEntry entry) {
        chronicle.add(0, entry);
        while (chronicle.size() > ChronicleEntry.MAX_ENTRIES) {
            chronicle.remove(chronicle.size() - 1);
        }
    }

    public @Nullable io.github.operagtx.hearthholm.blueprint.BuildProject projectById(UUID projectId) {
        for (var p : buildQueue) if (p.id.equals(projectId)) return p;
        return null;
    }
    public int marksMinted;
    /** Harvest festival: day of the last one (-1 = none yet), game time it started and ends (end -1 = not running). */
    public long lastFestival = -1, festivalStart = -1, festivalEnd = -1;
    /** Wave C threats: raid and rift bookkeeping, the alarm and the defence blocks (bells, gates, trophy banners). */
    public RaidState raid = new RaidState();
    public RiftState rift = new RiftState();
    public boolean alarm;
    public final List<BlockPos> bells = new ArrayList<>();
    public final List<BlockPos> gates = new ArrayList<>();
    public final List<BlockPos> trophies = new ArrayList<>();
    /** Wave E: decor, market, quests, caravan, fire markers. */
    public Civic civic = new Civic();
    /** Foreman's Hardhat clearing tasks for miners. */
    public final Set<BlockPos> foremanTasks = new LinkedHashSet<>();
    /** Quest tracking: quest id -> state ("dialog_pending", "active", "completed"). */
    public final Map<String, String> quests = new HashMap<>();
    /** Role assigned to chest positions: BlockPos -> roleId ("mining", "wood", "food", etc.). */
    public final Map<BlockPos, String> chestRoles = new HashMap<>();

    public String chestRole(BlockPos pos) {
        return chestRoles.getOrDefault(pos, "all");
    }

    public void setChestRole(BlockPos pos, String role) {
        if (role == null || role.isEmpty() || "all".equalsIgnoreCase(role)) {
            chestRoles.remove(pos);
        } else {
            chestRoles.put(pos, role.toLowerCase());
        }
    }

    public Map<BlockPos, String> chestRoles() {
        return Collections.unmodifiableMap(chestRoles);
    }

    /**
     * Warehouse container positions ordered by priority for inserting the given item stack:
     * 1. Containers explicitly tagged for a matching role (e.g. food in food chest, ores in mining chest)
     * 2. General unassigned containers ("all")
     * 3. Fallback: all other containers (so items are never lost or dropped when a chest fills up)
     */
    public List<BlockPos> storagePositionsFor(ItemStack stack) {
        List<BlockPos> all = storagePositions();
        if (all.isEmpty() || stack.isEmpty()) return all;
        List<BlockPos> matching = new ArrayList<>();
        List<BlockPos> general = new ArrayList<>();
        List<BlockPos> fallback = new ArrayList<>();
        for (BlockPos p : all) {
            String roleId = chestRole(p);
            ChestRole r = ChestRole.byId(roleId);
            if (r != ChestRole.ALL && r.accepts(stack)) {
                matching.add(p);
            } else if (r == ChestRole.ALL) {
                general.add(p);
            } else {
                fallback.add(p);
            }
        }
        List<BlockPos> result = new ArrayList<>(all.size());
        result.addAll(matching);
        result.addAll(general);
        result.addAll(fallback);
        return result;
    }

    public String questState(String id) {
        return quests.getOrDefault(id, "");
    }

    public void setQuestState(String id, String state) {
        if (state == null || state.isEmpty()) quests.remove(id);
        else quests.put(id, state);
    }

    public boolean isQuestActive(String id) {
        String st = quests.get(id);
        return "active".equals(st) || "dialog_pending".equals(st);
    }

    public boolean isQuestCompleted(String id) {
        return "completed".equals(quests.get(id));
    }

    public Set<BlockPos> foremanTasks() { return foremanTasks; }
    public boolean hasForemanTasks() { return !foremanTasks.isEmpty(); }
    public void addForemanTasks(Collection<BlockPos> positions) { foremanTasks.addAll(positions); }
    public boolean removeForemanTask(BlockPos pos) { return foremanTasks.remove(pos); }
    public void clearForemanTasks() { foremanTasks.clear(); }

    public @Nullable BlockPos nextForemanTask(BlockPos near, Level level) {
        if (foremanTasks.isEmpty()) return null;
        foremanTasks.removeIf(p -> level.getBlockState(p).isAir() || (level.getBlockState(p).getCollisionShape(level, p).isEmpty() && !level.getBlockState(p).getFluidState().isEmpty()));
        if (foremanTasks.isEmpty()) return null;

        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : foremanTasks) {
            double d = p.distSqr(near);
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }
    /** Not saved: a chieftain's banner stands inside the town hall (checked on every room scan). */
    public boolean trophyInHall;
    /** Not saved: the open spot by the town hall where the festival is held. */
    public @Nullable BlockPos square;
    /** Not saved: which crafter is making which item right now (order board status). */
    public final Map<Item, String> crafting = new HashMap<>();
    /** Not saved: game time of the last room scan. */
    public long lastScan = -100000;

    public Settlement(UUID id, UUID owner, ResourceKey<Level> dimension, BlockPos center) {
        this.id = id;
        this.owner = owner;
        this.dimension = dimension;
        this.center = center;
    }

    public Component displayName() {
        return name.isBlank() ? Component.translatable("settlement.hearthholm.default_name") : Component.literal(name);
    }

    // ---- growth ---------------------------------------------------------------------------

    /** The one growth rule (also explained row by row by {@link TierGoals}): enough renown and, from hamlet on, a valid town hall and warehouse. */
    public boolean meetsTier(SettlementTier t) {
        return renown >= t.renown() && (!t.needsBuildings() || (hallValid() && warehouseValid()));
    }

    public SettlementTier tier() {
        // wave W4 (perf): the hall and warehouse checks once, not once per tier - radius() asks for the tier very often
        boolean built = hallValid() && warehouseValid();
        SettlementTier best = SettlementTier.TIERS.getFirst();
        for (SettlementTier t : SettlementTier.TIERS) {
            if (renown >= t.renown() && (!t.needsBuildings() || built)) best = t;
        }
        return best;
    }

    public @Nullable SettlementTier nextTier() {
        int i = SettlementTier.TIERS.indexOf(tier());
        return i + 1 < SettlementTier.TIERS.size() ? SettlementTier.TIERS.get(i + 1) : null;
    }

    /** Wave B2: past the top tier every founded district widens the territory (up to a ceiling) and raises the resident cap. */
    public int radius() {
        SettlementTier t = tier();   // once: tier() checks the buildings
        int base = t.radius();
        if (districts <= 0 || t != SettlementTier.TIERS.getLast()) return base;
        return Math.max(base, Math.min(io.github.operagtx.hearthholm.core.Balance.DISTRICT_RADIUS_MAX,
                base + districts * io.github.operagtx.hearthholm.core.Balance.DISTRICT_RADIUS));
    }

    public int popCap() {
        int cap = tier().popCap();
        if (districts > 0 && nextTier() == null) cap += districts * io.github.operagtx.hearthholm.core.Balance.DISTRICT_POP;
        int hard = io.github.operagtx.hearthholm.core.Balance.POP_HARD_CAP;
        if (hard > 0) cap = Math.min(cap, hard);
        return Math.min(cap, io.github.operagtx.hearthholm.perf.ServerConfig.maxResidentsPerTown);   // PERF1: the server's limit
    }

    public boolean contains(ResourceKey<Level> dim, BlockPos pos) {
        if (!dim.equals(dimension)) return false;
        return Math.abs(pos.getY() - center.getY()) <= 128 && Land.in(this, pos.getX(), pos.getZ());   // wave W4: painted land + quarters
    }

    /** Wave W4: whether column (x, z) is this town's land (no dimension or height check). */
    public boolean inLand(int x, int z) {
        return Land.in(this, x, z);
    }

    public void addRenown(int amount) {
        renown = Math.max(0, renown + amount);
    }

    public void count(String stat, int amount) {
        stats.merge(stat, amount, Integer::sum);
    }

    public boolean festivalActive(long gameTime) {
        return festivalEnd > gameTime;
    }

    public boolean fairActive(long gameTime) {
        return fair.active && fair.endTick > gameTime;
    }

    public int hireCost() {
        return io.github.operagtx.hearthholm.core.Balance.HIRE_BASE + io.github.operagtx.hearthholm.core.Balance.HIRE_PER_RESIDENT * residents.size();
    }

    // ---- buildings ------------------------------------------------------------------------

    /** True while the desk is missing but the relocation grace period still runs (the hall counts as working). */
    public boolean deskGraceActive(long now) {
        return !deskPresent && deskGraceUntil > 0 && now < deskGraceUntil;
    }

    public boolean hallValid() {
        for (int i = 0, n = buildings.size(); i < n; i++) { BuildingRecord b = buildings.get(i); if (b.is(BuildingRecord.HALL) && b.valid()) return true; }
        return false;
    }

    public boolean warehouseValid() {
        for (int i = 0, n = buildings.size(); i < n; i++) { BuildingRecord b = buildings.get(i); if (b.is(BuildingRecord.WAREHOUSE) && b.valid()) return true; }
        return false;
    }

    public List<BlockPos> storagePositions() {
        List<BlockPos> out = new ArrayList<>();
        for (BuildingRecord b : buildings) {
            if (!b.is(BuildingRecord.WAREHOUSE) || !b.valid()) continue;
            for (BlockPos p : b.containers()) {
                if (!TerritoryMask.closed(this, p) && !ChestRole.PARCEL.id().equals(chestRole(p))) out.add(p);
            }
        }
        return out;
    }

    public List<BlockPos> housingBeds() {
        List<BlockPos> out = new ArrayList<>();
        for (BuildingRecord b : buildings) {
            if (!b.is(BuildingRecord.HOUSING) || !b.valid()) continue;
            for (BlockPos p : b.beds())
                if (!TerritoryMask.closed(this, p) && !io.github.operagtx.hearthholm.town.infirmary.Infirmary.inInfirmary(this, p)) out.add(p);   // INF1: cots are not homes
        }
        return out;
    }

    public List<BlockPos> housingCradles() {
        List<BlockPos> out = new ArrayList<>();
        for (BuildingRecord b : buildings) {
            if (!b.is(BuildingRecord.HOUSING) || !b.valid()) continue;
            for (BlockPos p : b.cradles()) if (!TerritoryMask.closed(this, p)) out.add(p);
        }
        return out;
    }

    public int freeBeds() {
        List<BlockPos> adultBeds = housingBeds();
        int used = 0;
        for (ResidentRecord r : residents) if (r.bed != null && adultBeds.contains(r.bed)) used++;
        return Math.max(0, adultBeds.size() - used);
    }

    public int freeCradles() {
        List<BlockPos> cradles = housingCradles();
        int used = 0;
        for (ResidentRecord r : residents) if (r.bed != null && cradles.contains(r.bed)) used++;
        return Math.max(0, cradles.size() - used);
    }

    public @Nullable BuildingRecord buildingWithBed(BlockPos bed) {
        for (BuildingRecord b : buildings) if (b.beds().contains(bed) || b.cradles().contains(bed)) return b;
        return null;
    }

    /**
     * Discovers any unregistered {@link io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity}
     * inside loaded chunks of this settlement (e.g. markers placed by builders in blueprints or in older saves).
     * O(block entities in loaded settlement chunks) — fast and safe to run on rescan or on-demand site lookup.
     */
    public boolean discoverWorkSites(ServerLevel level) {
        boolean foundAny = false;
        for (net.minecraft.world.level.ChunkPos cp : Land.chunks(this)) {   // wave W4: the land and every quarter
            LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x(), cp.z());
            if (chunk != null && discoverChunkWorkSites(level, chunk)) foundAny = true;
        }
        return foundAny;
    }

    private boolean discoverChunkWorkSites(ServerLevel level, LevelChunk chunk) {
        boolean added = false;
        for (var be : chunk.getBlockEntities().values()) {
            if (!(be instanceof io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity w)) continue;
            BlockPos wp = w.getBlockPos();
            if (!contains(level.dimension(), wp)) continue;
            if (sites.stream().noneMatch(sr -> sr.pos().equals(wp))) {
                sites.add(new SiteRecord(wp.immutable(), w.type().id()));
                w.setSettlementId(id);
                added = true;
            } else if (!id.equals(w.settlementId())) {
                w.setSettlementId(id);
            }
        }
        // Wave C1 / B1: also discover unregistered WorkshopBlocks and NoticeBoardBlocks in loaded sections
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection sec = sections[i];
            if (sec.hasOnlyAir() || !sec.maybeHas(st -> st.getBlock() instanceof WorkshopBlock
                    || st.getBlock() instanceof io.github.operagtx.hearthholm.block.NoticeBoardBlock)) continue;
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        Block b = sec.getBlockState(x, y, z).getBlock();
                        BlockPos wp = new BlockPos(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z);
                        if (!contains(level.dimension(), wp)) continue;
                        if (b instanceof WorkshopBlock && !workshops.contains(wp)) {
                            workshops.add(wp.immutable());
                            added = true;
                        } else if (b instanceof io.github.operagtx.hearthholm.block.NoticeBoardBlock && !noticeBoards.contains(wp)) {
                            noticeBoards.add(wp.immutable());
                            added = true;
                        }
                    }
                }
            }
        }
        return added;
    }

    /** Re-detects every room of the settlement. Returns new building messages for the owner. */
    public List<Component> rescan(ServerLevel level) {
        lastScan = level.getGameTime();
        List<Component> news = new ArrayList<>();
        List<RoomScanner.Room> rooms = new ArrayList<>();
        List<int[]> roles = new ArrayList<>();
        List<BlockPos> anchors = new ArrayList<>();

        if ((deskPresent || deskGraceActive(level.getGameTime())) && level.isLoaded(center)) {
            rooms.add(RoomScanner.scan(level, center));
            roles.add(new int[]{BuildingRecord.HALL});
            anchors.add(center);
        }
        ledgers.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof WarehouseLedgerBlock));
        for (BlockPos ledger : ledgers) {
            int idx = roomIndex(rooms, ledger);
            if (idx >= 0) {
                roles.get(idx)[0] |= BuildingRecord.WAREHOUSE;
            } else if (level.isLoaded(ledger)) {
                rooms.add(RoomScanner.scan(level, ledger));
                roles.add(new int[]{BuildingRecord.WAREHOUSE});
                anchors.add(ledger);
            }
        }
        List<List<BlockPos>> stations = new ArrayList<>();
        for (int k = 0; k < rooms.size(); k++) stations.add(new ArrayList<>());
        workshops.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof WorkshopBlock));
        for (BlockPos ws : workshops) {
            if (!level.isLoaded(ws) || !(level.getBlockState(ws).getBlock() instanceof WorkshopBlock wb)) continue;
            int idx = roomIndex(rooms, ws);
            if (idx < 0) {
                rooms.add(RoomScanner.scan(level, ws));
                roles.add(new int[]{0});
                anchors.add(ws);
                stations.add(new ArrayList<>());
                idx = rooms.size() - 1;
            }
            roles.get(idx)[0] |= wb.kind().role();
            stations.get(idx).add(ws);
        }
        for (net.minecraft.world.level.ChunkPos cp : Land.chunks(this)) {   // wave W4: the land and every quarter
                LevelChunk chunk = level.getChunkSource().getChunkNow(cp.x(), cp.z());
                if (chunk == null) continue;
                for (BlockPos p : bedHeads(chunk)) {
                    if (!contains(level.dimension(), p) || roomIndex(rooms, p) >= 0) continue;
                    rooms.add(RoomScanner.scan(level, p));
                    roles.add(new int[]{BuildingRecord.HOUSING});
                    anchors.add(p);
                    stations.add(List.of());
                }
                discoverChunkWorkSites(level, chunk);
            }
        sites.removeIf(sr -> level.isLoaded(sr.pos())
                && !(level.getBlockEntity(sr.pos()) instanceof io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity));

        civic.decor.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.DecorBlock));
        civic.markets.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.MarketStallBlock));
        civic.boards.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.BulletinBoardBlock));
        trophies.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.ChieftainBannerBlock));
        trophyInHall = deskPresent && !rooms.isEmpty() && trophies.stream().anyMatch(p -> rooms.getFirst().contains(p));
        bells.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.AlarmBellBlock));
        gates.removeIf(p -> level.isLoaded(p) && !(level.getBlockState(p).getBlock() instanceof io.github.operagtx.hearthholm.block.PalisadeGateBlock));
        buildings.clear();
        for (int i = 0; i < rooms.size(); i++) {
            RoomScanner.Room room = rooms.get(i);
            int role = roles.get(i)[0];
            if (!room.beds().isEmpty() || !room.cradles().isEmpty()) role |= BuildingRecord.HOUSING;
            String problem = room.problem();
            if (problem.isEmpty() && (role & BuildingRecord.WAREHOUSE) != 0 && room.containers().isEmpty()) problem = "no_containers";
            BuildingRecord rec = new BuildingRecord(role, anchors.get(i), room.beds(), room.containers(),
                    room.comfort(), room.interior().size(), problem, List.copyOf(stations.get(i)),
                    room.furnace() ? BuildingRecord.FURNACE : 0, room.cradles());
            buildings.add(rec);
            if (rec.valid()) {
                int baseRole = role & ~BuildingRecord.WORKSHOPS;
                long key = anchors.get(i).asLong() * 31 + baseRole;
                if (baseRole != 0 && awarded.add(key)) {
                    int reward = (rec.is(BuildingRecord.HALL) ? 40 : 0) + (rec.is(BuildingRecord.WAREHOUSE) ? 30 : 0)
                            + (rec.is(BuildingRecord.HOUSING) ? 10 + 5 * rec.beds().size() : 0);
                    addRenown(reward);
                    news.add(Component.translatable("message.hearthholm.building_found", BuildingRecord.title(baseRole), reward));
                }
                for (Workshop w : Workshop.values()) {
                    if (!rec.is(w.role()) || !awarded.add(anchors.get(i).asLong() * 31 + 1000 + w.role())) continue;
                    addRenown(15);
                    news.add(Component.translatable("message.hearthholm.building_found", w.label(), 15));
                }
            }
        }
        assignBeds();
        if (!news.isEmpty()) io.github.operagtx.hearthholm.town.BuildingBonuses.invalidate(id);   // wave N5
        return news;
    }

    /** Bed heads (and baby cradles) in a chunk; sections whose palette has neither are skipped cheaply. */
    private static List<BlockPos> bedHeads(LevelChunk chunk) {
        List<BlockPos> out = new ArrayList<>();
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection sec = sections[i];
            if (sec.hasOnlyAir() || !sec.maybeHas(st -> st.getBlock() instanceof BedBlock
                    || st.getBlock() instanceof io.github.operagtx.hearthholm.block.CradleBlock)) continue;
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int y = 0; y < 16; y++)
                for (int z = 0; z < 16; z++)
                    for (int x = 0; x < 16; x++) {
                        BlockState st = sec.getBlockState(x, y, z);
                        if ((st.getBlock() instanceof BedBlock && st.getValue(BedBlock.PART) == BedPart.HEAD)
                                || st.getBlock() instanceof io.github.operagtx.hearthholm.block.CradleBlock) {
                            out.add(new BlockPos(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z));
                        }
                    }
        }
        return out;
    }

    private static int roomIndex(List<RoomScanner.Room> rooms, BlockPos pos) {
        for (int i = 0; i < rooms.size(); i++) if (rooms.get(i).contains(pos)) return i;
        return -1;
    }

    public void assignBeds() {
        List<BlockPos> beds = housingBeds();
        List<BlockPos> cradles = housingCradles();
        Set<BlockPos> used = new HashSet<>();
        for (ResidentRecord r : residents) {
            boolean ok = r.bed != null && (r.family.isChild()
                    ? (cradles.contains(r.bed) || beds.contains(r.bed))
                    : beds.contains(r.bed));
            if (!ok || !used.add(r.bed)) r.bed = null;
        }
        // Wave N8: married couples share a valid housing building when one with >= 2 beds is available.
        for (ResidentRecord a : residents) {
            UUID pid = a.family.partner();
            if (pid == null || a.uuid.compareTo(pid) >= 0) continue;
            ResidentRecord b = resident(pid);
            if (b == null || a.family.isChild() || b.family.isChild()) continue;
            BuildingRecord homeA = a.bed == null ? null : buildingWithBed(a.bed);
            BuildingRecord homeB = b.bed == null ? null : buildingWithBed(b.bed);
            if (homeA != null && homeA == homeB && homeA.beds().contains(a.bed) && homeA.beds().contains(b.bed)) continue;

            BuildingRecord target = chooseCoupleHouse(a, b, beds, used);
            if (target != null) {
                if (a.bed != null && !target.beds().contains(a.bed)) { used.remove(a.bed); a.bed = null; }
                if (b.bed != null && !target.beds().contains(b.bed)) { used.remove(b.bed); b.bed = null; }
                if (a.bed == null) {
                    BlockPos spot = pickCoupleBed(target, beds, used);
                    if (spot != null && used.add(spot)) a.bed = spot;
                }
                if (b.bed == null) {
                    BlockPos spot = pickCoupleBed(target, beds, used);
                    if (spot != null && used.add(spot)) b.bed = spot;
                }
            }
        }
        cradles.sort(Comparator.comparingDouble(b -> b.distSqr(center)));
        beds.sort(Comparator.comparingDouble(b -> b.distSqr(center)));
        for (ResidentRecord r : residents) {
            if (!r.family.isChild() || r.bed != null) continue;
            BlockPos spot = findChildBed(r, cradles, beds, used);
            if (spot != null && used.add(spot)) r.bed = spot;
        }
        for (ResidentRecord r : residents) {
            if (r.family.isChild() || r.bed != null) continue;
            for (BlockPos b : beds) {
                if (used.add(b)) { r.bed = b; break; }
            }
        }
    }

    private @Nullable BuildingRecord chooseCoupleHouse(ResidentRecord a, ResidentRecord b, List<BlockPos> allBeds, Set<BlockPos> used) {
        BuildingRecord homeA = a.bed == null ? null : buildingWithBed(a.bed);
        BuildingRecord homeB = b.bed == null ? null : buildingWithBed(b.bed);
        BuildingRecord best = null;
        int bestScore = -1;
        for (BuildingRecord br : buildings) {
            if (!br.valid() || !br.is(BuildingRecord.HOUSING)) continue;
            int openBeds = 0;
            for (BlockPos p : br.beds()) if (!TerritoryMask.closed(this, p)) openBeds++;
            if (openBeds < 2) continue;
            int need = ((a.bed != null && !TerritoryMask.closed(this, a.bed) && br.beds().contains(a.bed)) ? 0 : 1)
                    + ((b.bed != null && !TerritoryMask.closed(this, b.bed) && br.beds().contains(b.bed)) ? 0 : 1);
            int directFree = 0;
            int displaceable = 0;
            for (BlockPos p : br.beds()) {
                if (TerritoryMask.closed(this, p)) continue;
                if (!used.contains(p)) { directFree++; continue; }
                ResidentRecord occ = occupantOfBed(p);
                if (occ != null && occ != a && occ != b && occ.family.partner() == null && !occ.family.isChild()) {
                    displaceable++;
                }
            }
            int spareOutside = 0;
            for (BlockPos p : allBeds) {
                if (br.beds().contains(p) || TerritoryMask.closed(this, p)) continue;
                boolean pUsed = used.contains(p) && !p.equals(a.bed) && !p.equals(b.bed);
                if (!pUsed) spareOutside++;
            }
            int cap = directFree + Math.min(displaceable, spareOutside);
            if (cap < need) continue;
            int score = (br == homeA || br == homeB ? 10 : 0) + (directFree >= need ? 5 : 0)
                    + (!br.is(BuildingRecord.HALL) ? 4 : 0);
            if (score > bestScore) { bestScore = score; best = br; }
        }
        return best;
    }

    private @Nullable ResidentRecord occupantOfBed(BlockPos pos) {
        for (ResidentRecord r : residents) if (pos.equals(r.bed)) return r;
        return null;
    }

    private @Nullable BlockPos pickCoupleBed(BuildingRecord target, List<BlockPos> allBeds, Set<BlockPos> used) {
        for (BlockPos p : target.beds()) {
            if (!TerritoryMask.closed(this, p) && !used.contains(p)) return p;
        }
        BlockPos spare = null;
        for (BlockPos p : allBeds) {
            if (!target.beds().contains(p) && !TerritoryMask.closed(this, p) && !used.contains(p)) { spare = p; break; }
        }
        if (spare == null) return null;
        for (BlockPos p : target.beds()) {
            if (TerritoryMask.closed(this, p)) continue;
            ResidentRecord occ = occupantOfBed(p);
            if (occ != null && occ.family.partner() == null && !occ.family.isChild() && !occ.isAway()) {
                occ.bed = spare;
                used.add(spare);
                used.remove(p);
                return p;
            }
        }
        return null;
    }

    private @Nullable BlockPos findChildBed(ResidentRecord child, List<BlockPos> cradles, List<BlockPos> beds, Set<BlockPos> used) {
        List<BuildingRecord> parentHomes = new ArrayList<>();
        for (UUID pid : child.family.parents()) {
            ResidentRecord pr = resident(pid);
            if (pr != null && pr.bed != null) {
                BuildingRecord h = buildingWithBed(pr.bed);
                if (h != null && !parentHomes.contains(h)) parentHomes.add(h);
            }
        }
        for (BuildingRecord h : parentHomes) {
            for (BlockPos c : h.cradles()) if (!TerritoryMask.closed(this, c) && !used.contains(c)) return c;
        }
        for (BuildingRecord h : parentHomes) {
            for (BlockPos b : h.beds()) if (!TerritoryMask.closed(this, b) && !used.contains(b)) return b;
        }
        for (BlockPos c : cradles) if (!TerritoryMask.closed(this, c) && !used.contains(c)) return c;
        for (BlockPos b : beds) if (!TerritoryMask.closed(this, b) && !used.contains(b)) return b;
        return null;
    }

    // ---- residents and hiring -------------------------------------------------------------

    public @Nullable ResidentRecord resident(UUID uuid) {
        for (ResidentRecord r : residents) if (r.uuid.equals(uuid)) return r;
        return null;
    }

    public void removeResident(UUID uuid) {
        residents.removeIf(r -> r.uuid.equals(uuid));
        pendingWidowed.remove(uuid);
        pendingFamily.remove(uuid);
    }

    public void ensureCandidates(long day, RandomSource random) {
        if (candidatesDay == day && !candidates.isEmpty()) return;
        candidates.clear();
        for (int i = 0; i < 3; i++) candidates.add(SettlerProfile.random(random));
        candidatesDay = day;
    }

    public List<SiteRecord> sitesOf(Identifier type) {
        List<SiteRecord> out = new ArrayList<>();
        for (SiteRecord s : sites) if (s.type().equals(type)) out.add(s);
        return out;
    }
}
