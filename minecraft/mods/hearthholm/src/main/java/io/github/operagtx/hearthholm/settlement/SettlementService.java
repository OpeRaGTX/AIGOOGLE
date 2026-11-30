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

/**
 * Glue between blocks, players, settlers and settlement data. Every gameplay rule that needs
 * more than one of those lives here, so blocks and entities stay thin.
 */
public final class SettlementService {
    private SettlementService() {}

    public static SettlementManager manager(ServerLevel level) {
        return SettlementManager.get(level.getServer());
    }

    public static void say(ServerPlayer p, String key, Object... args) {
        p.sendSystemMessage(Component.translatable("message.hearthholm." + key, args));
    }

    public static boolean canManage(ServerPlayer p, Settlement s) {
        return p.getUUID().equals(s.owner) || p.isCreative() || isCoOwner(s, p.getUUID());
    }

    /** Wave K1: co-owners may do everything the founder does except remove co-owners and break the town hall. */
    public static boolean isCoOwner(Settlement s, UUID id) {
        for (Civic.CoOwner c : s.civic.coOwners) if (c.id().equals(id)) return true;
        return false;
    }

    public static boolean isFounder(ServerPlayer p, Settlement s) {
        return p.getUUID().equals(s.owner);
    }

    public static Payloads.OwnersView ownersView(ServerPlayer viewer, Settlement s, BlockPos desk) {
        List<Payloads.OwnerEntry> co = new ArrayList<>();
        for (Civic.CoOwner c : s.civic.coOwners) co.add(new Payloads.OwnerEntry(c.id(), c.name()));
        List<Payloads.OwnerEntry> online = new ArrayList<>();
        for (ServerPlayer p : viewer.level().getServer().getPlayerList().getPlayers())
            if (!p.getUUID().equals(s.owner) && !isCoOwner(s, p.getUUID()) && online.size() < 60)
                online.add(new Payloads.OwnerEntry(p.getUUID(), p.getGameProfile().name()));
        return new Payloads.OwnersView(desk, isFounder(viewer, s), s.ownerName, co, online);
    }

    /** Wave K1: server-validated co-owner changes. Adding: any manager, target must be online. Removing: the founder only. */
    private static void handleOwners(ServerPlayer player, ServerLevel level, Settlement s, Payloads.TownHallAction a) {
        UUID target = null;
        try { target = UUID.fromString(a.text()); } catch (IllegalArgumentException ignored) {}
        if (a.action() == Payloads.TownHallAction.ADD_OWNER && target != null) {
            ServerPlayer tp = level.getServer().getPlayerList().getPlayer(target);
            if (tp == null || target.equals(s.owner) || isCoOwner(s, target) || s.civic.coOwners.size() >= 32) return;
            s.civic.coOwners.add(new Civic.CoOwner(target, tp.getGameProfile().name()));
            manager(level).setDirty();
            say(player, "owner_added", tp.getGameProfile().name());
            say(tp, "owner_you_added", s.displayName());
        } else if (a.action() == Payloads.TownHallAction.REMOVE_OWNER && target != null) {
            if (!isFounder(player, s)) { say(player, "owner_founder_only"); return; }
            UUID rm = target;
            if (s.civic.coOwners.removeIf(c -> c.id().equals(rm))) {
                manager(level).setDirty();
                say(player, "owner_removed");
                ServerPlayer tp = level.getServer().getPlayerList().getPlayer(rm);
                if (tp != null) say(tp, "owner_you_removed", s.displayName());
            }
        }
        ServerPlayNetworking.send(player, ownersView(player, s, a.desk()));
    }

    public static void markDirty(SettlerEntity s) {
        if (s.level() instanceof ServerLevel sl) manager(sl).setDirty();
    }

    public static void notifyOwner(SettlerEntity s, Component msg) {
        Settlement st = s.settlement();
        if (st != null && s.level() instanceof ServerLevel sl) notify(sl, st, msg);
    }

    public static void syncForemanTasks(ServerLevel level, Settlement s) {
        if (s == null) return;
        List<BlockPos> tasks = List.copyOf(s.foremanTasks());
        for (ServerPlayer player : level.players()) {
            if (player.distanceToSqr(s.center.getX() + 0.5, s.center.getY(), s.center.getZ() + 0.5) <= 160 * 160
                    || player.getMainHandItem().is(ModItems.FOREMAN_HARDHAT) || player.getOffhandItem().is(ModItems.FOREMAN_HARDHAT)) {
                var state = io.github.operagtx.hearthholm.item.ForemanHardhatItem.getState(player);
                ServerPlayNetworking.send(player, new Payloads.ForemanSync(state.mode, state.firstCorner, tasks));
            }
        }
    }

    /** Wave M1: every message meant for the founder also reaches each co-owner who is online. */
    public static void notify(ServerLevel level, Settlement st, Component msg) {
        Component line = Component.empty().append(Component.literal("[").withStyle(ChatFormatting.DARK_GRAY))
                .append(st.displayName().copy().withStyle(ChatFormatting.GOLD))
                .append(Component.literal("] ").withStyle(ChatFormatting.DARK_GRAY)).append(msg);
        for (ServerPlayer p : onlineManagers(level, st)) p.sendSystemMessage(line);
    }

    /** Wave M1: the founder and all co-owners that are currently online (the audience of village notifications). */
    public static List<ServerPlayer> onlineManagers(ServerLevel level, Settlement st) {
        return onlineManagers(st, level.getServer().getPlayerList()::getPlayer);
    }

    /** The same with an injectable player lookup (the test has one real player; it passes fake ones through here). */
    public static List<ServerPlayer> onlineManagers(Settlement st, java.util.function.Function<UUID, ServerPlayer> lookup) {
        List<ServerPlayer> out = new ArrayList<>(2);
        ServerPlayer founder = lookup.apply(st.owner);
        if (founder != null) out.add(founder);
        for (Civic.CoOwner c : st.civic.coOwners) {
            ServerPlayer p = lookup.apply(c.id());
            if (p != null && !out.contains(p)) out.add(p);
        }
        return out;
    }

    /** Wave M1: founder or co-owner by id only (no creative-mode bypass, unlike {@link #canManage}); these players are never fought by settlers. */
    public static boolean isOwnerOrCoOwner(Settlement s, UUID id) {
        return id.equals(s.owner) || isCoOwner(s, id);
    }

    // ---- town hall desk -------------------------------------------------------------------

    public static void onDeskPlaced(ServerLevel level, BlockPos pos, ServerPlayer player) {
        SettlementManager m = manager(level);
        Settlement near = m.near(level.dimension(), pos, 24);
        if (!(level.getBlockEntity(pos) instanceof TownHallDeskBlockEntity desk)) return;
        if (near != null) {
            if (isOwnerOrCoOwner(near, player.getUUID()) && !near.deskPresent && near.contains(level.dimension(), pos)) {
                // wave N2: the new desk may stand ANYWHERE inside the current radius; the settlement (residents, buildings, storage, sites) moves with it
                boolean moved = !pos.equals(near.center);
                near.center = pos.immutable();
                near.deskPresent = true;
                near.deskGraceUntil = 0;
                desk.setSettlementId(near.id);
                near.rescan(level);
                m.setDirty();
                say(player, moved ? "desk_relocated" : "desk_restored", near.displayName());
                level.playSound(null, pos, ModSounds.BELL, SoundSource.BLOCKS, 2f, 1f);
                return;
            }
            if (isOwnerOrCoOwner(near, player.getUUID()) && !near.deskPresent) {
                say(player, "desk_too_far", near.radius());   // inside the +24 margin but outside the radius
            } else {
                say(player, near.owner.equals(player.getUUID()) ? "already_has_desk" : "too_close", near.displayName());
            }
            level.destroyBlock(pos, true);
            return;
        }
        Settlement s = m.create(player.getUUID(), player.getName().getString(), level.dimension(), pos);
        desk.setSettlementId(s.id);
        s.rescan(level);
        io.github.operagtx.hearthholm.town.Memorials.recordEvent(level, s, ChronicleEntry.KIND_FOUNDED,
                Component.translatable("chronicle.hearthholm.founded", s.displayName()), null);
        level.playSound(null, pos, ModSounds.BELL, SoundSource.BLOCKS, 2f, 1f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 20, 0.6, 0.4, 0.6, 0.1);
        player.sendSystemMessage(Component.translatable("message.hearthholm.founded").withStyle(ChatFormatting.GOLD));
        player.sendSystemMessage(Component.translatable("message.hearthholm.founded_hint").withStyle(ChatFormatting.GRAY));
        giveGuide(player, s);
    }

    /** Hands the guide book to the founder, once per settlement (persisted flag). Returns whether it was given now. */
    public static boolean giveGuide(ServerPlayer player, Settlement s) {
        if (s.civic.guideGiven) return false;
        s.civic.guideGiven = true;
        ItemStack book = new ItemStack(ModItems.FOUNDERS_CHRONICLE);
        if (!player.getInventory().add(book)) player.spawnAtLocation((ServerLevel) player.level(), book);
        player.sendSystemMessage(Component.translatable("message.hearthholm.guide_given").withStyle(ChatFormatting.GOLD));
        manager((ServerLevel) player.level()).setDirty();
        return true;
    }

    public static void onDeskRemoved(ServerLevel level, BlockPos pos, UUID id) {
        Settlement s = manager(level).byId(id);
        if (s == null || !s.center.equals(pos)) return;
        s.deskPresent = false;
        // wave N2: the settlement stays fully active (the hall record is kept) while the owners find a new building for the hall
        s.deskGraceUntil = level.getGameTime() + Math.max(1, io.github.operagtx.hearthholm.core.Balance.DESK_GRACE_TICKS);
        manager(level).setDirty();
        notify(level, s, Component.translatable("message.hearthholm.desk_removed_grace", graceMinutes(), s.radius()).withStyle(ChatFormatting.RED));
    }

    private static long graceMinutes() {
        return Math.max(1, io.github.operagtx.hearthholm.core.Balance.DESK_GRACE_TICKS / 1200);
    }

    /**
     * Wave N2, once a second per settlement: counts the town hall relocation grace period down on the owners' action bar and, when it runs out
     * without a new desk, falls back to the old behaviour (the hall stops counting) with a chat message.
     */
    public static void tickDeskGrace(ServerLevel level, Settlement s) {
        if (s.deskPresent || s.deskGraceUntil <= 0) return;
        long left = s.deskGraceUntil - level.getGameTime();
        if (left <= 0) {
            s.deskGraceUntil = 0;
            s.buildings.removeIf(b -> b.is(BuildingRecord.HALL));
            manager(level).setDirty();
            notify(level, s, Component.translatable("message.hearthholm.desk_grace_over").withStyle(ChatFormatting.RED));
            return;
        }
        long secs = left / 20;
        Component bar = Component.translatable("message.hearthholm.desk_grace_bar", s.radius(), String.format("%d:%02d", secs / 60, secs % 60))
                .withStyle(ChatFormatting.GOLD);
        for (ServerPlayer p : onlineManagers(level, s)) p.sendOverlayMessage(bar);
    }

    /** Called by a builder finishing a town hall blueprint: the desk moves into the new hall. */
    public static void relocateDesk(ServerLevel level, SettlerEntity builder, BlockPos to, BlockState state) {
        Settlement s = builder.settlement();
        if (s == null) return;
        if (s.deskPresent && level.isLoaded(s.center) && level.getBlockEntity(s.center) instanceof TownHallDeskBlockEntity old) {
            old.relocating = true;
            level.removeBlock(s.center, false);
        }
        level.setBlock(to, state, 3);
        if (level.getBlockEntity(to) instanceof TownHallDeskBlockEntity desk) desk.setSettlementId(s.id);
        s.center = to.immutable();
        s.deskPresent = true;
        manager(level).setDirty();
        notify(level, s, Component.translatable("message.hearthholm.desk_moved").withStyle(ChatFormatting.GREEN));
    }

    public static @Nullable Settlement deskSettlement(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof TownHallDeskBlockEntity desk)) return null;
        return manager(level).byId(desk.settlementId());
    }

    public static void openTownHall(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Settlement s = deskSettlement(level, pos);
        if (s == null) {
            say(player, "desk_inactive");
            return;
        }
        if (!canManage(player, s)) {
            say(player, "not_owner", s.ownerName);
            return;
        }
        giveGuide(player, s);   // old saves: the founder gets the book retroactively at the desk
        if (level.getGameTime() - s.lastScan > 100) {
            for (Component c : s.rescan(level)) notify(level, s, c);
            manager(level).setDirty();
        }
        s.ensureCandidates(day(level), level.getRandom());
        ServerPlayNetworking.send(player, new Payloads.OpenTownHall(view(level, s)));
    }

    public static long day(ServerLevel level) {
        return Math.floorDiv(level.getOverworldClockTime(), 24000L);
    }

    private static Views.Settlement view(ServerLevel level, Settlement s) {
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        List<Views.Resident> people = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            int flags = (r.family.stage() & 3) | (r.family.partner() != null ? 4 : 0) | (r.family.retired() ? 8 : 0);
            Component status = r.isAway()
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
                TierGoals.compute(s), Heating.readiness(level, s), io.github.operagtx.hearthholm.quest.StoryUi.view(level, s));
    }

    /** Saved stats plus the wave C defence figures the town hall shows (not saved). */
    private static Map<String, Integer> defenseStats(ServerLevel level, Settlement s) {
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
        out.put("f.children", children);
        return out;
    }

    private static List<Component> hints(Settlement s, List<Container> storage) {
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

    public static void handleTownHall(ServerPlayer player, Payloads.TownHallAction a) {
        ServerLevel level = player.level();
        if (player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(a.desk())) > 100) return;
        Settlement s = deskSettlement(level, a.desk());
        if (s == null || !canManage(player, s)) return;
        if (a.action() >= Payloads.TownHallAction.OWNERS && a.action() <= Payloads.TownHallAction.REMOVE_OWNER) { handleOwners(player, level, s, a); return; }
        if (a.action() == Payloads.TownHallAction.START_QUEST) {
            startStoryQuest(player, level, s, a.text());
            return;
        }
        if (a.action() == Payloads.TownHallAction.STORY) {   // wave N6: validated inside (desk within 8 blocks, canManage)
            io.github.operagtx.hearthholm.quest.StoryUi.handleAction(player, level, s, a.desk(), a.arg());
            ServerPlayNetworking.send(player, new Payloads.OpenTownHall(view(level, s)));
            return;
        }
        switch (a.action()) {
            case Payloads.TownHallAction.HIRE -> hire(player, level, s, a.arg());
            case Payloads.TownHallAction.REROLL -> {
                if (pay(player, level, s, 4)) {
                    s.candidatesDay = -1;
                    s.ensureCandidates(day(level), level.getRandom());
                } else say(player, "not_enough_food", 4);
            }
            case Payloads.TownHallAction.RESCAN -> {
                List<Component> news = s.rescan(level);
                for (Component c : news) notify(level, s, c);
                say(player, "rescanned", s.buildings.size());
            }
            case Payloads.TownHallAction.MINT -> mint(player, level, s);
            case Payloads.TownHallAction.ALARM -> {
                s.stats.remove("auto_alarm");
                io.github.operagtx.hearthholm.threat.Defense.setAlarm(level, s, !s.alarm, player);
            }
            case Payloads.TownHallAction.FESTIVAL -> {
                if (Festival.active(level, s)) say(player, "festival_running");
                else if (!Festival.start(level, s, true)) say(player, "festival_denied", Festival.cost(s));
            }
            case Payloads.TownHallAction.RENAME -> {
                String name = a.text().strip();
                if (name.length() <= 32) s.name = name;
            }
            case Payloads.TownHallAction.OPEN_RESIDENT -> {
                if (a.arg() >= 0 && a.arg() < s.residents.size()) {
                    ResidentRecord rec = s.residents.get(a.arg());
                    if (rec.isAway()) {
                        say(player, "resident_expedition", rec.profile.listName());
                        return;
                    }
                    UUID id = rec.uuid;
                    if (level.getEntity(id) instanceof SettlerEntity e) {
                        openSettler(player, e);
                        return;
                    }
                    say(player, "resident_far");
                }
            }
            default -> {}
        }
        manager(level).setDirty();
        ServerPlayNetworking.send(player, new Payloads.OpenTownHall(view(level, s)));
    }

    private static int playerNutrition(ServerPlayer p) {
        Inventory inv = p.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) n += Storage.nutrition(inv.getItem(i)) * inv.getItem(i).getCount();
        return n;
    }

    /** Pays food: warehouse first, then the player's own pockets. */
    private static boolean pay(ServerPlayer player, ServerLevel level, Settlement s, int cost) {
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        if (Storage.totalNutrition(storage) + playerNutrition(player) < cost) return false;
        int paid = Storage.consumeNutrition(storage, cost);
        if (paid < cost) Storage.consumeNutrition(List.of(player.getInventory()), cost - paid);
        return true;
    }

    private static void hire(ServerPlayer player, ServerLevel level, Settlement s, int index) {
        if (index < 0 || index >= s.candidates.size()) return;
        if (s.residents.size() >= s.popCap()) { say(player, "pop_cap", s.popCap()); return; }
        if (s.freeBeds() <= 0) { say(player, "no_free_bed"); return; }
        int cost = s.hireCost();
        if (!pay(player, level, s, cost)) { say(player, "not_enough_food", cost); return; }
        SettlerProfile profile = s.candidates.remove(index);
        SettlerEntity e = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (e == null) return;
        e.setup(profile, s.id);
        BlockPos spawn = arrivalSpot(level, s);
        e.snapTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, level.getRandom().nextFloat() * 360f, 0f);
        level.addFreshEntity(e);
        s.residents.add(new ResidentRecord(e.getUUID(), profile));
        s.assignBeds();
        manager(level).setDirty();
        level.playSound(null, s.center, SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1f, 1f);
        level.playSound(null, s.center, ModSounds.BELL, SoundSource.NEUTRAL, 1.2f, 1.3f);
        if (profile.legendary()) player.sendSystemMessage(Component.translatable("message.hearthholm.legend_hired", profile.fullName(), s.displayName()).withStyle(ChatFormatting.GOLD));
        player.sendSystemMessage(Component.translatable("message.hearthholm.hired", profile.name()).withStyle(ChatFormatting.GREEN));
    }

    private static BlockPos arrivalSpot(ServerLevel level, Settlement s) {
        int dist = Math.max(8, Math.min(28, s.radius() - 6));
        for (int i = 0; i < 12; i++) {
            double a = level.getRandom().nextDouble() * Math.PI * 2;
            int x = s.center.getX() + (int) (Math.cos(a) * dist), z = s.center.getZ() + (int) (Math.sin(a) * dist);
            if (!level.isLoaded(new BlockPos(x, s.center.getY(), z))) continue;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos p = new BlockPos(x, y, z);
            if (level.getFluidState(p.below()).isEmpty() && Math.abs(y - s.center.getY()) < 24) return p;
        }
        return s.center.offset(2, 0, 2);
    }

    // ---- mint -----------------------------------------------------------------------------

    private static void mint(ServerPlayer player, ServerLevel level, Settlement s) {
        if (!s.warehouseValid()) { say(player, "mint_no_warehouse"); return; }
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        List<Component> spent = new ArrayList<>();
        int marks = Mint.mint(storage, spent);
        if (marks <= 0) { say(player, "mint_nothing"); return; }
        int left = marks;
        while (left > 0) {
            int n = Math.min(64, left);
            ItemStack rest = Storage.insert(storage, new ItemStack(ModItems.HEARTH_MARK, n));
            if (!rest.isEmpty() && !player.getInventory().add(rest)) player.spawnAtLocation(level, rest);
            left -= n;
        }
        s.marksMinted += marks;
        s.count("marks", marks);
        level.playSound(null, s.center, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1f, 1.2f);
        net.minecraft.network.chat.MutableComponent list = Component.empty();
        for (int i = 0; i < spent.size(); i++) list.append(i == 0 ? Component.empty() : Component.literal(", ")).append(spent.get(i));
        player.sendSystemMessage(Component.translatable("message.hearthholm.minted", marks, list).withStyle(ChatFormatting.GOLD));
    }

    // ---- workshops and orders -------------------------------------------------------------

    public static void onWorkshopPlaced(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null) {
            if (player != null) say(player, "outside");
            return;
        }
        if (!s.workshops.contains(pos)) s.workshops.add(pos.immutable());
        for (Component c : s.rescan(level)) notify(level, s, c);
        manager(level).setDirty();
        if (player != null) describeWorkshop(player, pos);
    }

    public static void describeWorkshop(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null || !(level.getBlockState(pos).getBlock() instanceof io.github.operagtx.hearthholm.block.WorkshopBlock wb)) {
            say(player, "outside");
            return;
        }
        if (!s.workshops.contains(pos)) {
            s.workshops.add(pos.immutable());
            s.rescan(level);
            manager(level).setDirty();
        }
        Workshop kind = wb.kind();
        if (kind == Workshop.TAVERN) {
            if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return; }
            openTavern(player, pos);
            return;
        }
        BuildingRecord b = null;
        for (BuildingRecord r : s.buildings) if (r.stations().contains(pos)) b = r;
        if (b == null) { say(player, "warehouse_unknown"); return; }
        if (!b.valid()) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.workshop_problem", kind.label(),
                    Component.translatable("problem.hearthholm." + b.problem())).withStyle(ChatFormatting.RED));
            return;
        }
        if (kind == Workshop.BARRACKS) {
            int fighters = 0;
            for (ResidentRecord r : s.residents) if (Professions.get(r.profession).isCombat()) fighters++;
            player.sendSystemMessage(Component.translatable("message.hearthholm.barracks_ok", fighters).withStyle(ChatFormatting.GREEN));
            return;
        }
        Component worker = Component.translatable("gui.hearthholm.nobody");
        for (ResidentRecord r : s.residents) if (r.profession.equals(kind.profession())) { worker = r.profile.name(); break; }
        if (!kind.smelts()) {   // wave M1: the furnace hint is only meaningful for workshops that smelt/cook
            player.sendSystemMessage(Component.translatable("message.hearthholm.workshop_ok_plain", kind.label(), worker).withStyle(ChatFormatting.GREEN));
            return;
        }
        boolean heat = CraftPlanner.heat(kind, b);
        player.sendSystemMessage(Component.translatable("message.hearthholm.workshop_ok", kind.label(), worker,
                Component.translatable(heat ? "gui.hearthholm.heat_yes" : "gui.hearthholm.heat_no")).withStyle(ChatFormatting.GREEN));
    }

    public static void openOrders(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null) { say(player, "outside"); return; }
        if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return; }
        if (level.getGameTime() - s.lastScan > 100) {
            for (Component c : s.rescan(level)) notify(level, s, c);
            manager(level).setDirty();
        }
        ServerPlayNetworking.send(player, new Payloads.OpenOrders(ordersView(level, s, pos)));
    }

    public static Views.Orders ordersView(ServerLevel level, Settlement s, BlockPos board) {
        Map<Item, Integer> stock = CraftPlanner.stock(Storage.resolve(level, s.storagePositions()));
        List<Views.OrderLine> lines = new ArrayList<>();
        for (Settlement.Order o : s.orders) {
            Workshop kind = Workshop.forItem(o.item());
            if (kind == null) continue;
            BuildingRecord shop = CraftPlanner.workshop(s, kind);
            CraftPlanner.Verdict v = CraftPlanner.evaluate(level, s, kind, o, stock, shop, CraftPlanner.hasCrafter(s, kind));
            lines.add(new Views.OrderLine(o.id(), o.amount(), v.stock(), v.status(), v.color()));
        }
        List<Views.ShopInfo> shops = new ArrayList<>();
        for (Workshop w : Workshop.values()) {
            BuildingRecord shop = CraftPlanner.workshop(s, w);
            int crafters = 0;
            for (ResidentRecord r : s.residents) if (r.profession.equals(w.profession())) crafters++;
            shops.add(new Views.ShopInfo(w.key(), shop != null, CraftPlanner.heat(w, shop), crafters));
        }
        return new Views.Orders(board, s.displayName(), lines, shops);
    }

    public static void handleOrders(ServerPlayer player, Payloads.OrderAction a) {
        ServerLevel level = player.level();
        if (player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(a.board())) > 100) return;
        Settlement s = manager(level).at(level.dimension(), a.board());
        if (s == null || !canManage(player, s)) return;
        Identifier id = Identifier.tryParse(a.item());
        if (a.amount() >= 0 && id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            Item item = BuiltInRegistries.ITEM.getValue(id);
            if (Workshop.forItem(item) != null) setOrder(s, item, a.amount());
            manager(level).setDirty();
        }
        ServerPlayNetworking.send(player, new Payloads.OpenOrders(ordersView(level, s, a.board())));
    }

    /** Sets (amount &gt; 0) or removes (0) the order for an item, keeping the list order. */
    public static void setOrder(Settlement s, Item item, int amount) {
        amount = Math.max(0, Math.min(999, amount));
        for (int i = 0; i < s.orders.size(); i++) {
            if (s.orders.get(i).item() == item) {
                if (amount == 0) s.orders.remove(i);
                else s.orders.set(i, new Settlement.Order(item, amount));
                return;
            }
        }
        if (amount > 0 && s.orders.size() < 48) s.orders.add(new Settlement.Order(item, amount));
    }

    // ---- tavern keg menu ------------------------------------------------------------------

    public static void openTavern(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null) { say(player, "outside"); return; }
        if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return; }
        if (level.getGameTime() - s.lastScan > 100) {
            for (Component c : s.rescan(level)) notify(level, s, c);
            manager(level).setDirty();
        }
        ServerPlayNetworking.send(player, new Payloads.OpenTavern(tavernView(level, s, pos)));
    }

    public static Views.Orders tavernView(ServerLevel level, Settlement s, BlockPos keg) {
        Map<Item, Integer> stock = CraftPlanner.stock(Storage.resolve(level, s.storagePositions()));
        BuildingRecord shop = CraftPlanner.workshop(s, Workshop.TAVERN);
        boolean hasInnkeeper = CraftPlanner.hasCrafter(s, Workshop.TAVERN);
        List<Views.OrderLine> lines = new ArrayList<>();
        for (Item item : Workshop.TAVERN.catalog()) {
            Identifier id = BuiltInRegistries.ITEM.getKey(item);
            int target = 0;
            for (Settlement.Order o : s.tavernOrders) if (o.item() == item) { target = o.amount(); break; }
            int have = stock.getOrDefault(item, 0);
            if (target > 0) {
                CraftPlanner.Verdict v = CraftPlanner.evaluate(level, s, Workshop.TAVERN,
                        new Settlement.Order(item, target), stock, shop, hasInnkeeper);
                lines.add(new Views.OrderLine(id, target, v.stock(), v.status(), v.color()));
            } else {
                lines.add(new Views.OrderLine(id, 0, have, Component.translatable("gui.hearthholm.tavern_not_ordered"), CraftPlanner.DIM));
            }
        }
        int innkeepers = 0;
        for (ResidentRecord r : s.residents) if (r.profession.equals(Workshop.TAVERN.profession())) innkeepers++;
        List<Views.ShopInfo> shops = List.of(new Views.ShopInfo(Workshop.TAVERN.key(), shop != null, true, innkeepers));
        return new Views.Orders(keg, s.displayName(), lines, shops);
    }

    public static void handleTavernOrder(ServerPlayer player, Payloads.TavernOrderAction a) {
        ServerLevel level = player.level();
        if (player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(a.keg())) > 100) return;
        Settlement s = manager(level).at(level.dimension(), a.keg());
        if (s == null || !canManage(player, s)) return;
        Identifier id = Identifier.tryParse(a.item());
        if (a.amount() >= 0 && id != null && BuiltInRegistries.ITEM.containsKey(id)) {
            Item item = BuiltInRegistries.ITEM.getValue(id);
            if (Workshop.TAVERN.catalog().contains(item)) {
                setTavernOrder(s, item, a.amount());
                manager(level).setDirty();
            }
        }
        ServerPlayNetworking.send(player, new Payloads.OpenTavern(tavernView(level, s, a.keg())));
    }

    public static void setTavernOrder(Settlement s, Item item, int amount) {
        amount = Math.max(0, Math.min(999, amount));
        for (int i = 0; i < s.tavernOrders.size(); i++) {
            if (s.tavernOrders.get(i).item() == item) {
                if (amount == 0) s.tavernOrders.remove(i);
                else s.tavernOrders.set(i, new Settlement.Order(item, amount));
                return;
            }
        }
        if (amount > 0 && s.tavernOrders.size() < 24) s.tavernOrders.add(new Settlement.Order(item, amount));
    }

    // ---- warehouse ledger -----------------------------------------------------------------

    public static void onLedgerPlaced(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null) {
            if (player != null) say(player, "outside");
            return;
        }
        if (!s.ledgers.contains(pos)) s.ledgers.add(pos.immutable());
        for (Component c : s.rescan(level)) notify(level, s, c);
        manager(level).setDirty();
        if (player != null) describeLedger(player, pos);
    }

    public static void describeLedger(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null) { say(player, "outside"); return; }
        BuildingRecord b = null;
        for (BuildingRecord r : s.buildings) if (r.is(BuildingRecord.WAREHOUSE) && r.anchor().equals(pos)) b = r;
        if (b == null) for (BuildingRecord r : s.buildings) if (r.is(BuildingRecord.WAREHOUSE)) b = r;
        if (b == null) { say(player, "warehouse_unknown"); return; }
        if (!b.valid()) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.warehouse_problem",
                    Component.translatable("problem.hearthholm." + b.problem())).withStyle(ChatFormatting.RED));
            return;
        }
        List<Container> c = Storage.resolve(level, b.containers());
        say(player, "warehouse_ok", b.containers().size(), Storage.totalNutrition(c));
    }

    // ---- work sites -----------------------------------------------------------------------

    public static void onWorkSitePlaced(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        if (!(level.getBlockEntity(pos) instanceof WorkSiteBlockEntity w)) return;
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null) {
            if (player != null) say(player, "site_outside");
            return;
        }
        s.sites.removeIf(r -> r.pos().equals(pos));
        s.sites.add(new Settlement.SiteRecord(pos.immutable(), w.type().id()));
        w.setSettlementId(s.id);
        manager(level).setDirty();
        if (player != null) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.site_added", w.type().label()).withStyle(ChatFormatting.GREEN));
            player.sendSystemMessage(w.type().hint().copy().withStyle(ChatFormatting.GRAY));
        }
    }

    public static void onWorkSiteRemoved(ServerLevel level, BlockPos pos, UUID id) {
        Settlement s = manager(level).byId(id);
        if (s != null && s.sites.removeIf(r -> r.pos().equals(pos))) manager(level).setDirty();
    }

    public static void openWorkSite(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        if (!(level.getBlockEntity(pos) instanceof WorkSiteBlockEntity w)) return;
        Settlement s = manager(level).byId(w.settlementId());
        if (s == null) {
            // Auto-register markers placed by builders or older saves when clicked inside a settlement
            s = manager(level).at(level.dimension(), pos);
            if (s != null) {
                onWorkSitePlaced(level, pos, null);
            }
        }
        if (s != null && !canManage(player, s)) { say(player, "not_owner", s.ownerName); return; }
        if (w.type().id().equals(WorkSiteTypes.CONSTRUCTION_ID) && s != null && !s.buildQueue.isEmpty()) {
            openConstructionMenu(player, true, pos);
            return;
        }
        io.github.operagtx.hearthholm.api.ProfessionModules.openSite(player, w, s);   // wave J1: through the profession module (generic screen by default)
    }

    /** The generic work-site option screen (the default {@code SiteScreenOpener}). */
    public static void sendWorkSiteScreen(ServerPlayer player, WorkSiteBlockEntity w, @Nullable Settlement s) {
        ServerPlayNetworking.send(player, new Payloads.OpenWorkSite(siteView(player.level(), w, s)));
    }

    public static Views.WorkSite siteView(ServerLevel level, WorkSiteBlockEntity w, @Nullable Settlement s) {
        Map<String, Integer> values = new LinkedHashMap<>();
        for (var o : w.type().options()) values.put(o.key(), w.option(o.key()));
        Component worker = Component.translatable("gui.hearthholm.nobody");
        Component status = s == null ? Component.translatable("message.hearthholm.site_outside") : Component.empty();
        if (w.workerId() != null && level.getEntity(w.workerId()) instanceof SettlerEntity e) {
            worker = e.getName();
            status = e.status();
        } else if (s != null) {
            Identifier prof = w.type().profession();
            for (ResidentRecord r : s.residents) {
                if (r.profession.equals(prof)) { worker = r.profile.name(); status = r.status; break; }
            }
        }
        if (s != null && (w.type().id().equals(WorkSiteTypes.PATROL_ID) || w.type().id().equals(WorkSiteTypes.TERRITORY_ID))) {
            int on = 0, off = 0;
            for (ResidentRecord r : s.residents) {
                if (!r.profession.equals(w.type().profession()) && !(w.type().id().equals(WorkSiteTypes.PATROL_ID) && Professions.isShooter(r.profession))
                        && !(w.type().id().equals(WorkSiteTypes.TERRITORY_ID) && (r.profession.equals(Professions.KNIGHT_ID) || r.profession.equals(Professions.CAVALRYMAN_ID)))) continue;
                if (level.getEntity(r.uuid) instanceof SettlerEntity g) { if (g.isOnDuty()) on++; else off++; }
            }
            worker = Component.translatable("gui.hearthholm.duty_count", on, off);
            status = Component.translatable("gui.hearthholm.shift_now", Component.translatable("option.hearthholm.shift." + new String[]{"always", "day", "night"}[Math.min(2, w.option("shift"))]));
        }
        int total = 0;
        if (w.type().id().equals(WorkSiteTypes.MINE_ID)) total = io.github.operagtx.hearthholm.entity.ai.jobs.MinePlanner.plan(w).steps().size();
        if (w.type().id().equals(WorkSiteTypes.CONSTRUCTION_ID)) {
            Blueprint bp = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.byIndex(w.option("blueprint"));
            if (bp != null) total = bp.ops(w.getBlockPos(), w.facing()).size();
        }
        if (s != null && w.type().id().equals(WorkSiteTypes.CONSTRUCTION_ID)) {   // wave M2: stock of every blueprint material (check marks on the stake screen)
            Blueprint bp = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.byIndex(w.option("blueprint"));
            if (bp != null) {
                int[] have = io.github.operagtx.hearthholm.crafting.MaterialOrders.stock(level, s, bp, w.getBlockPos());
                for (int i = 0; i < have.length; i++) values.put("_h" + i, Math.min(have[i], 99999));
            }
        }
        if (s != null) {
            values.put("_tier", s.tier().index());
            for (String name : s.civic.unlocked) {
                int idx = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.ids().indexOf(io.github.operagtx.hearthholm.Hearthholm.id(name));
                if (idx >= 0) values.put("_u" + idx, 1);
            }
        }
        return new Views.WorkSite(w.getBlockPos(), w.type().id(), values, status, worker, w.progress(), total);
    }

    public static void handleWorkSite(ServerPlayer player, Payloads.WorkSiteAction a) {
        ServerLevel level = player.level();
        if (player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(a.pos())) > 100) return;
        if (!(level.getBlockEntity(a.pos()) instanceof WorkSiteBlockEntity w)) return;
        Settlement s = manager(level).byId(w.settlementId());
        if (s != null && !canManage(player, s)) return;
        if (Payloads.WorkSiteAction.RESET.equals(a.key())) w.setProgress(0);
        else if (Payloads.WorkSiteAction.ORDER_MISSING.equals(a.key())) orderMissingMaterials(player, level, s, w);
        else if ("blueprint".equals(a.key()) && s != null && w.type().id().equals(WorkSiteTypes.CONSTRUCTION_ID)
                && !blueprintOpen(s, a.value())) {
            Blueprint bp = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.byIndex(a.value());
            player.sendSystemMessage(blueprintLockedMessage(bp));
        } else {
            int before = w.option(a.key());
            w.setOption(a.key(), a.value());
            // wave M2: a new tunnel direction restarts the plan from the top; the finished staircase is recognised as dug and skipped, never dug again
            if ("direction".equals(a.key()) && w.type().id().equals(WorkSiteTypes.MINE_ID) && w.option("direction") != before) w.setProgress(0);
        }
        ServerPlayNetworking.send(player, new Payloads.OpenWorkSite(siteView(level, w, s)));
    }

    /** Wave M2: the stake's "add the missing to the orders" button; tells the player what was ordered and what no workshop can make. */
    private static void orderMissingMaterials(ServerPlayer player, ServerLevel level, @Nullable Settlement s, WorkSiteBlockEntity w) {
        Blueprint bp = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.byIndex(w.option("blueprint"));
        if (s == null || bp == null || !w.type().id().equals(WorkSiteTypes.CONSTRUCTION_ID)) return;
        orderMissingMaterialsFor(player, level, s, bp, w.getBlockPos());
    }

    public static void orderMissingMaterialsFor(ServerPlayer player, ServerLevel level, Settlement s, Blueprint bp, BlockPos anchor) {
        var r = io.github.operagtx.hearthholm.crafting.MaterialOrders.orderMissing(level, s, bp, anchor);
        if (r.ordered().isEmpty() && r.unchanged().isEmpty() && r.refused().isEmpty()) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.order_missing_none").withStyle(ChatFormatting.GREEN));
            return;
        }
        if (!r.ordered().isEmpty()) {
            Component names = itemNames(r.ordered());
            player.sendSystemMessage(Component.translatable("message.hearthholm.order_missing_done", r.ordered().size(), names).withStyle(ChatFormatting.GREEN));
            manager(level).setDirty();
        }
        if (!r.unchanged().isEmpty())
            player.sendSystemMessage(Component.translatable("message.hearthholm.order_missing_already", itemNames(r.unchanged())).withStyle(ChatFormatting.GRAY));
        if (!r.refused().isEmpty()) {
            net.minecraft.network.chat.MutableComponent list = Component.empty();
            int n = 0;
            for (var f : r.refused()) {
                if (n++ >= 6) { list.append(Component.literal(", ...")); break; }
                list.append(n == 1 ? Component.empty() : Component.literal("; ")).append(new ItemStack(f.item()).getHoverName())
                        .append(Component.literal(" (")).append(Component.translatable("message.hearthholm.order_blocker." + f.why().name().toLowerCase(java.util.Locale.ROOT))).append(Component.literal(")"));
            }
            player.sendSystemMessage(Component.translatable("message.hearthholm.order_missing_refused", list).withStyle(ChatFormatting.YELLOW));
        }
    }

    // ---- Construction Hammer & Build Queue ------------------------------------------------

    public static @Nullable Settlement findManagedSettlement(ServerPlayer player, @Nullable BlockPos hintPos) {
        ServerLevel level = player.level();
        BlockPos pos = hintPos != null ? hintPos : player.blockPosition();
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s != null && canManage(player, s)) return s;
        s = manager(level).near(level.dimension(), pos, 96);
        if (s != null && canManage(player, s)) return s;
        for (Settlement cand : manager(level).all()) {
            if (cand.dimension.equals(level.dimension()) && canManage(player, cand)) return cand;
        }
        return null;
    }

    public static void openConstructionMenu(ServerPlayer player, boolean openQueueTab, @Nullable BlockPos stakePos) {
        ServerLevel level = player.level();
        Settlement s = findManagedSettlement(player, stakePos);
        if (s == null) { say(player, "outside"); return; }
        syncBuildQueue(level, s);
        ServerPlayNetworking.send(player, new Payloads.OpenConstructionMenu(constructionMenuView(level, s, openQueueTab, stakePos)));
    }

    public static Views.ConstructionMenu constructionMenuView(ServerLevel level, Settlement s, boolean openQueueTab, @Nullable BlockPos stakePos) {
        List<int[]> bpStocks = new ArrayList<>();
        BlockPos stockAnchor = stakePos != null ? stakePos : s.center;
        for (Identifier id : io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.ids()) {
            Blueprint bp = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.get(id);
            bpStocks.add(bp == null ? new int[0] : io.github.operagtx.hearthholm.crafting.MaterialOrders.stock(level, s, bp, stockAnchor));
        }
        List<Views.QueuedBuild> queue = new ArrayList<>();
        for (io.github.operagtx.hearthholm.blueprint.BuildProject p : s.buildQueue) {
            Blueprint bp = p.blueprint();
            int total = bp == null ? 0 : bp.ops(p.origin, p.facing).size();
            Component worker = Component.translatable("gui.hearthholm.nobody");
            Component status = p.active ? Component.translatable("gui.hearthholm.queue_waiting") : Component.translatable("gui.hearthholm.queue_paused");
            if (p.workerId != null && level.getEntity(p.workerId) instanceof SettlerEntity e) {
                worker = e.getName();
                status = e.status();
            } else if (p.active) {
                for (ResidentRecord r : s.residents) {
                    if (r.profession.equals(Professions.BUILDER.id())) {
                        worker = r.profile.name();
                        break;
                    }
                }
            }
            int[] stock = bp == null ? new int[0] : io.github.operagtx.hearthholm.crafting.MaterialOrders.stock(level, s, bp, p.origin);
            queue.add(new Views.QueuedBuild(p.id, p.blueprintId, p.origin, p.facing.get2DDataValue(),
                    Math.min(p.progress, total), total, p.active, worker, status, stock));
        }
        return new Views.ConstructionMenu(s.displayName(), s.tier().index(), List.copyOf(s.civic.unlocked),
                bpStocks, queue, openQueueTab, stakePos);
    }

    public static void handleEnqueueBuild(ServerPlayer player, Payloads.EnqueueBuild req) {
        ServerLevel level = player.level();
        Settlement s = manager(level).at(level.dimension(), req.origin());
        if (s == null) s = findManagedSettlement(player, req.origin());
        if (s == null) { say(player, "site_outside"); return; }
        if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return; }
        if (!s.contains(level.dimension(), req.origin())) { say(player, "site_outside"); return; }
        if (s.buildQueue.size() >= io.github.operagtx.hearthholm.blueprint.BuildProject.MAX_QUEUE) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.queue_full",
                    io.github.operagtx.hearthholm.blueprint.BuildProject.MAX_QUEUE).withStyle(ChatFormatting.RED));
            level.playSound(null, player.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.7f, 1.0f);
            return;
        }
        Blueprint bp = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.get(req.blueprintId());
        if (bp == null) return;
        if (!io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.isUnlocked(bp.id(), s.tier().index(), s.civic.unlocked)) {
            player.sendSystemMessage(blueprintLockedMessage(bp));
            return;
        }
        net.minecraft.core.Direction facing = net.minecraft.core.Direction.from2DDataValue(req.facing());
        if (!facing.getAxis().isHorizontal()) facing = net.minecraft.core.Direction.SOUTH;
        var project = io.github.operagtx.hearthholm.blueprint.BuildProject.create(bp.id(), req.origin(), facing);
        s.buildQueue.add(project);
        manager(level).setDirty();
        syncBuildQueue(level, s);
        level.playSound(null, req.origin(), SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.6f, 1.25f);
        player.sendSystemMessage(Component.translatable("message.hearthholm.queue_added", bp.label(), s.buildQueue.size(),
                io.github.operagtx.hearthholm.blueprint.BuildProject.MAX_QUEUE).withStyle(ChatFormatting.GREEN));
    }

    public static void handleBuildQueueAction(ServerPlayer player, Payloads.BuildQueueAction a) {
        ServerLevel level = player.level();
        Settlement s = findManagedSettlement(player, a.stakePos());
        if (s == null || !canManage(player, s)) return;
        int idx = -1;
        for (int i = 0; i < s.buildQueue.size(); i++) {
            if (s.buildQueue.get(i).id.equals(a.projectId())) { idx = i; break; }
        }
        if (idx >= 0) {
            var p = s.buildQueue.get(idx);
            switch (a.action()) {
                case Payloads.BuildQueueAction.TOGGLE_ACTIVE -> {
                    p.active = !p.active;
                    if (!p.active) p.workerId = null;
                    manager(level).setDirty();
                    syncBuildQueue(level, s);
                }
                case Payloads.BuildQueueAction.MOVE_UP -> {
                    if (idx > 0) {
                        Collections.swap(s.buildQueue, idx, idx - 1);
                        manager(level).setDirty();
                        syncBuildQueue(level, s);
                    }
                }
                case Payloads.BuildQueueAction.MOVE_DOWN -> {
                    if (idx < s.buildQueue.size() - 1) {
                        Collections.swap(s.buildQueue, idx, idx + 1);
                        manager(level).setDirty();
                        syncBuildQueue(level, s);
                    }
                }
                case Payloads.BuildQueueAction.CANCEL -> {
                    Blueprint bp = p.blueprint();
                    s.buildQueue.remove(idx);
                    manager(level).setDirty();
                    syncBuildQueue(level, s);
                    if (bp != null) {
                        player.sendSystemMessage(Component.translatable("message.hearthholm.queue_cancelled", bp.label()).withStyle(ChatFormatting.YELLOW));
                    }
                }
                case Payloads.BuildQueueAction.ORDER_MISSING -> {
                    Blueprint bp = p.blueprint();
                    if (bp != null) orderMissingMaterialsFor(player, level, s, bp, p.origin);
                }
                default -> {}
            }
        }
        ServerPlayNetworking.send(player, new Payloads.OpenConstructionMenu(constructionMenuView(level, s, true, a.stakePos())));
    }

    public static void finishQueuedConstruction(ServerLevel level, Settlement s, io.github.operagtx.hearthholm.blueprint.BuildProject proj,
                                                Blueprint bp, SettlerEntity builder) {
        BlockPos pos = proj.origin;
        for (Blueprint.BuildOp op : bp.ops(pos, proj.facing))
            if (!op.clear() && op.state().getBlock() instanceof net.minecraft.world.level.block.StairBlock)
                io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock.reshapeStairs(level, op.pos());
        for (Blueprint.BuildOp op : bp.ops(pos, proj.facing))
            if (!op.clear()) io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock.reshape(level, op.pos());
        s.buildQueue.removeIf(p -> p.id.equals(proj.id));
        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 0.9f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 25, 2, 1, 2, 0.1);
        io.github.operagtx.hearthholm.town.Fx.sparks(level, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 30, 2);
        s.addRenown(20);
        notify(level, s, Component.translatable("message.hearthholm.construction_done", builder.getName(), bp.label()).withStyle(ChatFormatting.GREEN));
        for (Component c : s.rescan(level)) notify(level, s, c);
        manager(level).setDirty();
        syncBuildQueue(level, s);
    }

    public static void syncBuildQueue(ServerLevel level, Settlement s) {
        List<Payloads.QueuedGhost> ghosts = new ArrayList<>();
        for (var p : s.buildQueue) {
            ghosts.add(new Payloads.QueuedGhost(p.blueprintId, p.origin, p.facing.get2DDataValue(), p.active));
        }
        Payloads.BuildQueueSync pkt = new Payloads.BuildQueueSync(ghosts);
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level().dimension().equals(level.dimension())) {
                ServerPlayNetworking.send(sp, pkt);
            }
        }
    }

    private static Component itemNames(List<Item> items) {
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        int n = 0;
        for (Item it : items) {
            if (n++ >= 8) { out.append(Component.literal(", ...")); break; }
            out.append(n == 1 ? Component.empty() : Component.literal(", ")).append(new ItemStack(it).getHoverName());
        }
        return out;
    }

    /** Wave S1: "plan X needs tier Y", or "plan X opens only with a plan scroll" for the scroll-only plans. */
    private static Component blueprintLockedMessage(@Nullable Blueprint bp) {
        if (bp == null) return Component.translatable("message.hearthholm.blueprint_locked", "?", "?").withStyle(ChatFormatting.RED);
        if (io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.isScrollOnly(bp.id()))
            return Component.translatable("message.hearthholm.blueprint_scroll_only", bp.label()).withStyle(ChatFormatting.RED);
        return Component.translatable("message.hearthholm.blueprint_locked", bp.label(),
                io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.requirementLabel(bp.id())).withStyle(ChatFormatting.RED);
    }

    /** Whether the settlement may build blueprint {@code index} (tier reached, or bought from a trader). */
    public static boolean blueprintOpen(Settlement s, int index) {
        Blueprint bp = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.byIndex(index);
        return bp == null || io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.isUnlocked(bp.id(), s.tier().index(), s.civic.unlocked);
    }

    public static void finishConstruction(ServerLevel level, WorkSiteBlockEntity w, Blueprint bp, SettlerEntity builder) {
        Settlement s = builder.settlement();
        BlockPos pos = w.getBlockPos();
        w.setWorkerId(null);
        // wave H3: make sure every roof stair of the finished house has its corner shape
        for (Blueprint.BuildOp op : bp.ops(pos, w.facing()))
            if (!op.clear() && op.state().getBlock() instanceof net.minecraft.world.level.block.StairBlock)
                io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock.reshapeStairs(level, op.pos());
        // wave K1: panes, bars, fences and walls of the finished house are connected
        for (Blueprint.BuildOp op : bp.ops(pos, w.facing()))
            if (!op.clear()) io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock.reshape(level, op.pos());
        if (w.option("stake") == 1) {   // the builder carries the stake to the warehouse chest (never dropped as an item)
            level.removeBlock(pos, false);
            ItemStack stake = new ItemStack(ModBlocks.CONSTRUCTION_STAKE);
            int had = builder.count(st -> st.is(ModBlocks.CONSTRUCTION_STAKE.asItem()));
            builder.store(stake.copy());
            if (builder.count(st -> st.is(ModBlocks.CONSTRUCTION_STAKE.asItem())) <= had) net.minecraft.world.level.block.Block.popResource(level, pos, stake);   // pockets full
        } else {   // the stake stays where it stands, ready for the next blueprint
            w.setOption("build", 0);
            w.setProgress(0);
        }
        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 0.9f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 25, 2, 1, 2, 0.1);
        io.github.operagtx.hearthholm.town.Fx.sparks(level, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 30, 2);   // wave L3
        if (s != null) {
            s.addRenown(20);
            notify(level, s, Component.translatable("message.hearthholm.construction_done", builder.getName(), bp.label()).withStyle(ChatFormatting.GREEN));
            for (Component c : s.rescan(level)) notify(level, s, c);
            manager(level).setDirty();
        }
    }

    // ---- settlers -------------------------------------------------------------------------

    public static void interactSettler(ServerPlayer player, SettlerEntity e, InteractionHand hand) {
        Settlement s = e.settlement();
        if (s == null) return;
        if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return; }
        if (player.isShiftKeyDown()) {   // wave J1: Shift+RMB = the inventory of the settler (items are put in there by hand or Shift-click)
            openInventory(player, e);
            return;
        }
        if ("dialog_pending".equals(s.questState("masters_pickaxe")) && e.professionId().equals(Professions.MINER.id())) {
            Component title = Component.translatable("quest.hearthholm.masters_pickaxe.title");
            Component speaker = Component.translatable("quest.hearthholm.speaker.miner", e.getName());
            ServerPlayNetworking.send(player, new Payloads.OpenQuestDialog(
                    e.getId(), "masters_pickaxe", 0, title, speaker, e.profile().appearance(), e.professionId()
            ));
            return;
        }
        if (e.hasPersonalRequest()) {
            io.github.operagtx.hearthholm.social.PersonalRequests.openDialog(player, e);
            return;
        }
        openSettler(player, e);
    }

    public static void startStoryQuest(ServerPlayer player, ServerLevel level, Settlement s, String questId) {
        var q = io.github.operagtx.hearthholm.quest.StoryQuests.get(questId);
        if (q == null) return;
        if (!q.isServerEligible(s.residents)) {
            player.sendSystemMessage(Component.translatable("quest.hearthholm.requirements_not_met").withStyle(ChatFormatting.RED));
            return;
        }
        if (io.github.operagtx.hearthholm.quest.StoryQuests.WOLF_MADNESS_ID.equals(questId)) {
            io.github.operagtx.hearthholm.quest.WolfMadnessQuest.start(level, s, player);
            return;
        }
        s.setQuestState(questId, "dialog_pending");
        manager(level).setDirty();

        SettlerEntity miner = null;
        int maxLvl = -1;
        for (ResidentRecord r : s.residents) {
            if (r.profession.equals(Professions.MINER.id()) && r.level >= 3) {
                if (level.getEntity(r.uuid) instanceof SettlerEntity se && se.isAlive()) {
                    if (r.level > maxLvl) {
                        maxLvl = r.level;
                        miner = se;
                    }
                }
            }
        }
        if (miner != null) {
            miner.approachPlayerForQuest(player, questId);
            notify(level, s, Component.translatable("message.hearthholm.miner_approaching", miner.getName()).withStyle(ChatFormatting.GOLD));
        } else {
            Component title = Component.translatable("quest.hearthholm." + questId + ".title");
            Component speaker = Component.translatable("quest.hearthholm.speaker.foreman");
            ServerPlayNetworking.send(player, new Payloads.OpenQuestDialog(0, questId, 0, title, speaker, 0, Professions.MINER.id()));
        }
    }

    public static void handleQuestAction(ServerPlayer player, Payloads.QuestAction a) {
        ServerLevel level = player.level();
        SettlerEntity settler = level.getEntity(a.entityId()) instanceof SettlerEntity se ? se : null;
        Settlement s = settler != null ? settler.settlement() : null;
        if (s == null) {
            for (Settlement candidate : manager(level).all()) {
                if (candidate.contains(level.dimension(), BlockPos.containing(player.position()))
                        || candidate.isQuestActive(a.questId())
                        || (settler != null && settler.getUUID().toString().equals(candidate.quests.get("wolf_madness:wanderer")))) {
                    s = candidate;
                    break;
                }
            }
        }
        if (s == null) return;

        if (a.action() == Payloads.QuestAction.ACCEPT) {
            if (io.github.operagtx.hearthholm.quest.StoryQuests.WOLF_MADNESS_ID.equals(a.questId())) {
                io.github.operagtx.hearthholm.quest.WolfMadnessQuest.onDialogAccept(player, s, settler);
                return;
            }
            s.setQuestState(a.questId(), "active");
            if (settler != null) {
                settler.clearQuestApproach();
                settler.showBubble(Component.translatable("quest.hearthholm.masters_pickaxe.miner_waiting"), 160);
            }
            Identifier pickaxeId = BuiltInRegistries.ITEM.getKey(ModItems.OBSIDIAN_PICKAXE);
            if (s.orders.stream().noneMatch(o -> o.id().equals(pickaxeId))) {
                s.orders.add(new Settlement.Order(ModItems.OBSIDIAN_PICKAXE, 1));
            }
            notify(level, s, Component.translatable("message.hearthholm.quest_accepted",
                    Component.translatable("quest.hearthholm." + a.questId() + ".title")).withStyle(ChatFormatting.GREEN));
            player.playSound(SoundEvents.PLAYER_LEVELUP, 0.7f, 1.2f);
            manager(level).setDirty();
        } else if (a.action() == Payloads.QuestAction.DETAILS) {
            if (settler != null) {
                Component title = Component.translatableWithFallback("quest.hearthholm." + a.questId() + ".title", "Задание");
                Component speaker = "wolf_madness".equals(a.questId())
                        ? Component.translatableWithFallback("quest.hearthholm.speaker.wanderer", "Путник (" + settler.getName().getString() + ")", settler.getName())
                        : Component.translatableWithFallback("quest.hearthholm.speaker.miner", settler.getName().getString() + " (Шахтёр)", settler.getName());
                ServerPlayNetworking.send(player, new Payloads.OpenQuestDialog(
                        settler.getId(), a.questId(), 1, title, speaker, settler.profile().appearance(), settler.professionId()
                ));
            }
        } else if (a.action() == Payloads.QuestAction.CANCEL) {
            if (settler != null) {
                settler.clearQuestApproach();
                settler.showBubble(Component.literal("..."), 6000);
            }
        }
    }

    public static void completeMastersPickaxeQuest(ServerLevel level, Settlement s, SettlerEntity miner) {
        if (!s.isQuestActive("masters_pickaxe")) return;
        s.setQuestState("masters_pickaxe", "completed");
        s.addRenown(30);
        miner.addThought("masters_tool", 30, 72000L);

        if (!miner.getMainHandItem().is(ModItems.OBSIDIAN_PICKAXE)) {
            for (int i = 0; i < miner.inventory().getContainerSize(); i++) {
                ItemStack st = miner.inventory().getItem(i);
                if (st.is(ModItems.OBSIDIAN_PICKAXE)) {
                    ItemStack old = miner.getMainHandItem();
                    miner.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, st);
                    miner.inventory().setItem(i, old);
                    break;
                }
            }
        }

        miner.showBubble(Component.translatable("quest.hearthholm.masters_pickaxe.miner_complete"), 200);
        notify(level, s, Component.translatable("message.hearthholm.quest_masters_pickaxe_done").withStyle(ChatFormatting.GOLD));
        level.playSound(null, miner.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0f, 1.0f);
        manager(level).setDirty();
    }

    /** Wave J1: opens the settler inventory menu; refused for strangers and from afar. */
    public static boolean openInventory(ServerPlayer player, SettlerEntity e) {
        Settlement s = e.settlement();
        if (s == null || !e.isAlive() || e.isLeaving()) return false;
        if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return false; }
        if (player.distanceToSqr(e) > io.github.operagtx.hearthholm.menu.SettlerMenu.REACH * io.github.operagtx.hearthholm.menu.SettlerMenu.REACH) return false;
        return player.openMenu(new io.github.operagtx.hearthholm.menu.SettlerMenuProvider(e)).isPresent();
    }

    private static Component relationName(@Nullable Settlement s, @Nullable java.util.Map.Entry<UUID, Integer> rel) {
        ResidentRecord r = rel == null || s == null ? null : s.resident(rel.getKey());
        return r == null ? Component.empty() : r.profile.listName();
    }

    private static Component residentNameOr(@Nullable Settlement s, ServerLevel sl, @Nullable UUID id) {
        if (id == null) return Component.empty();
        if (s != null) {
            ResidentRecord rr = s.resident(id);
            if (rr != null) return rr.profile.name();
        }
        if (sl.getEntity(id) instanceof SettlerEntity se) return se.profile().name();
        return Component.literal("?");
    }

    private static Views.FamilyInfo familyInfo(ServerLevel sl, @Nullable Settlement s, SettlerEntity e) {
        var fd = e.family();
        long day = day(sl);
        long born = fd.bornDay() >= 0 ? fd.bornDay() : day;
        int age = (int) Math.max(0L, day - born);
        long stageSince = fd.stageSinceDay() >= 0 ? fd.stageSinceDay() : born;
        int left = e.isChild() ? (int) Math.max(0L, io.github.operagtx.hearthholm.core.Balance.FAMILY_CHILD_DAYS - Math.max(0L, day - stageSince)) : 0;
        boolean canRetire = !e.isChild() && !e.isRetired() && s != null;
        Component partner = residentNameOr(s, sl, fd.partner());
        List<Component> parents = new ArrayList<>();
        for (UUID id : fd.parents()) parents.add(residentNameOr(s, sl, id));
        List<Component> children = new ArrayList<>();
        for (UUID id : fd.children()) children.add(residentNameOr(s, sl, id));
        return new Views.FamilyInfo(e.stage(), age, left, fd.retired(), canRetire, partner, List.copyOf(parents), List.copyOf(children));
    }

    public static void openSettler(ServerPlayer player, SettlerEntity e) {
        Settlement s = e.settlement();
        Identifier prof = e.professionId();
        int lvl = e.level(prof);
        int next = lvl < SettlerEntity.LEVEL_XP.length ? SettlerEntity.LEVEL_XP[lvl] : -1;
        List<ItemStack> equipment = new ArrayList<>();
        for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.MAINHAND, EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            equipment.add(e.getItemBySlot(slot).copy());
        }
        List<ItemStack> inv = new ArrayList<>();
        for (ItemStack st : e.inventory().getItems()) inv.add(st.copy());
        var friend = e.bestRelation(true);
        var rival = e.bestRelation(false);
        Views.Settler v = new Views.Settler(e.getId(), e.profile(), prof, Math.round(e.food()), Math.round(e.mood()),
                e.moodEntries(), e.status(), lvl, e.xp(prof), next, inv, equipment, e.bed() != null,
                s == null ? Component.empty() : s.displayName(),
                relationName(s, friend), friend == null ? 0 : friend.getValue(), relationName(s, rival), rival == null ? 0 : rival.getValue(), canPromote(e),
                Math.round(e.getHealth()), Math.round(e.getMaxHealth()), e.shift(), e.isOnDuty(), e.isCombatant(), e.hasPersonalRequest(),
                e.mentorState(), e.mentorPartnerName(), e.hasFallenComradesMorale(),
                familyInfo(player.level(), s, e));
        ServerPlayNetworking.send(player, new Payloads.OpenSettler(v));
    }

    public static void handleSettler(ServerPlayer player, Payloads.SettlerAction a) {
        if (!(player.level().getEntity(a.entityId()) instanceof SettlerEntity e)) return;
        if (player.distanceToSqr(e) > 32 * 32) return;
        Settlement s = e.settlement();
        if (s == null || !canManage(player, s)) return;
        switch (a.action()) {
            case Payloads.SettlerAction.SET_PROFESSION -> {
                if (e.isChild() || e.isRetired()) {
                    say(player, "cannot_work", e.getName());
                    break;
                }
                Identifier id = Identifier.tryParse(a.arg());
                Profession p = id == null ? null : Professions.REGISTRY.get(id).orElse(null);
                if (p != null && !p.promotionOnly()) {
                    e.setProfession(p);
                    say(player, "profession_set", e.getName(), p.label());
                }
            }
            case Payloads.SettlerAction.PROMOTE -> {
                if (!e.isChild() && !e.isRetired()) promote(player, e, s);
            }
            case Payloads.SettlerAction.INVENTORY -> {
                openInventory(player, e);
                return;
            }
            case Payloads.SettlerAction.OPEN_REQUEST -> {
                io.github.operagtx.hearthholm.social.PersonalRequests.openDialog(player, e);
                return;
            }
            case Payloads.SettlerAction.SET_SHIFT -> {
                if (e.isCombatant()) {
                    try { e.setShift(Math.floorMod(Integer.parseInt(a.arg()), 4)); } catch (NumberFormatException ignored) { /* keep */ }
                }
            }
            case Payloads.SettlerAction.RETIRE -> {
                if (!e.isChild() && !e.isRetired()) {
                    io.github.operagtx.hearthholm.social.Families.retireElder(player.level(), e);
                }
            }
            case Payloads.SettlerAction.DISMISS -> {
                if (e.isChild()) break;
                e.leave(Component.translatable("message.hearthholm.dismissed", e.getName()));
                return;
            }
            default -> {}
        }
        openSettler(player, e);
    }

    private static final Item[] KNIGHT_ARMOR = {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS};

    /** Wave L1: whether a promotion exists for this settler's rank (see {@code combat/Promotions}) and he has the level for it. */
    public static boolean canPromote(SettlerEntity e) {
        return io.github.operagtx.hearthholm.combat.Promotions.of(e.professionId()) != null && e.level(e.professionId()) >= io.github.operagtx.hearthholm.core.Balance.PROMOTE_LEVEL;
    }

    /**
     * Promotion costs hearth marks from the warehouse (Balance.PROMOTE_MARKS, 25); a knight also needs and wears a set of iron armour and gets a shield.
     * Which rank comes next is decided by {@code combat/Promotions}.
     */
    public static boolean promote(ServerPlayer player, SettlerEntity e, Settlement s) {
        var pr = io.github.operagtx.hearthholm.combat.Promotions.of(e.professionId());
        int need = io.github.operagtx.hearthholm.core.Balance.PROMOTE_MARKS;
        if (pr == null || !canPromote(e)) { say(player, "promote_not_ready", e.getName(), io.github.operagtx.hearthholm.core.Balance.PROMOTE_LEVEL); return false; }
        ServerLevel level = player.level();
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        int marks = Storage.count(storage, x -> x.is(io.github.operagtx.hearthholm.registry.ModItems.HEARTH_MARK));
        if (marks < need) { say(player, "promote_need_marks", need, marks); return false; }
        if (pr.needsArmor()) {
            for (Item a : KNIGHT_ARMOR)
                if (Storage.count(storage, x -> x.is(a)) == 0) { say(player, "promote_need_armor", new ItemStack(a).getHoverName()); return false; }
        }
        Storage.take(storage, x -> x.is(io.github.operagtx.hearthholm.registry.ModItems.HEARTH_MARK), need);
        if (pr.needsArmor()) {
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            for (int i = 0; i < 4; i++) {
                Item a = KNIGHT_ARMOR[i];
                ItemStack piece = Storage.take(storage, x -> x.is(a), 1);
                ItemStack old = e.getItemBySlot(slots[i]);
                e.setItemSlot(slots[i], piece);
                if (!old.isEmpty()) {
                    ItemStack rest = Storage.insert(storage, old);
                    if (!rest.isEmpty()) e.store(rest);
                }
            }
            if (e.getOffhandItem().isEmpty()) e.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
        }
        Identifier old = e.professionId();
        e.setXp(pr.to(), Math.max(e.xp(pr.to()), e.xp(old)));
        e.setProfession(Professions.get(pr.to()));
        e.setHealth(e.getMaxHealth());
        e.addThought("knighted", io.github.operagtx.hearthholm.core.Balance.MOOD_KNIGHTED, 48000);
        if (pr.needsArmor()) e.say("knighted");
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING, e.getX(), e.getY() + 1.2, e.getZ(), 30, 0.4, 0.6, 0.4, 0.3);
        io.github.operagtx.hearthholm.town.Fx.sparks(level, e.getX(), e.getY() + 1.4, e.getZ(), 24, 0.5);   // wave L3
        level.playSound(null, e.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.8f, 0.8f);
        s.stats.merge("promotions", 1, Integer::sum);
        s.addRenown(10);
        player.sendSystemMessage(Component.translatable("message.hearthholm.promoted." + pr.key(), e.getName()).withStyle(ChatFormatting.GREEN));
        manager(level).setDirty();
        return true;
    }

    /** A settler was attacked: nearby combatants take on the attacker. */
    public static void callGuards(SettlerEntity victim, LivingEntity attacker) {
        io.github.operagtx.hearthholm.combat.Distress.raise(victim, attacker);   // wave L1: who answers, and from how far, is decided per role
    }

    public static void handleSetChestRole(ServerPlayer player, Payloads.SetChestRole p) {
        ServerLevel level = (ServerLevel) player.level();
        Settlement s = manager(level).at(level.dimension(), p.pos());
        if (s == null || !canManage(player, s)) return;
        if (player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(p.pos())) > 64) return;
        if (!(level.getBlockEntity(p.pos()) instanceof net.minecraft.world.Container)) return;
        s.setChestRole(p.pos().immutable(), ChestRole.byId(p.role()).id());
        manager(level).setDirty();
        syncChestRoles(level, s);
        level.playSound(null, p.pos(), SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.8f, 1.2f);
    }

    public static void syncChestRoles(ServerLevel level, Settlement s) {
        Payloads.ChestRolesSync sync = new Payloads.ChestRolesSync(Map.copyOf(s.chestRoles));
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level().dimension().equals(level.dimension())) {
                ServerPlayNetworking.send(sp, sync);
            }
        }
    }
}
