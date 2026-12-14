package io.github.operagtx.hearthholm.settlement;

import static io.github.operagtx.hearthholm.settlement.TownHallViews.*;
import static io.github.operagtx.hearthholm.settlement.QuestService.*;
import static io.github.operagtx.hearthholm.settlement.OrdersService.*;
import static io.github.operagtx.hearthholm.settlement.ConstructionService.*;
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
        List<Payloads.OwnerEntry> guests = new ArrayList<>();   // PROT1
        io.github.operagtx.hearthholm.town.protect.Guests.get(viewer.level().getServer()).of(s.id)
                .forEach((id, name) -> { if (guests.size() < 64) guests.add(new Payloads.OwnerEntry(id, name)); });
        return new Payloads.OwnersView(desk, isFounder(viewer, s), s.ownerName, co, online, guests);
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
        } else if (a.action() == Payloads.TownHallAction.ADD_GUEST && target != null) {   // PROT1
            ServerPlayer tp = level.getServer().getPlayerList().getPlayer(target);
            if (tp == null || target.equals(s.owner) || isCoOwner(s, target)) return;
            if (io.github.operagtx.hearthholm.town.protect.Guests.get(level.getServer()).add(s.id, target, tp.getGameProfile().name())) {
                player.sendSystemMessage(Component.translatable("command.hearthholm.guest.added", tp.getGameProfile().name(), s.displayName()).withStyle(ChatFormatting.GREEN));
                tp.sendSystemMessage(Component.translatable("command.hearthholm.guest.you_added", s.displayName()).withStyle(ChatFormatting.GREEN));
            }
        } else if (a.action() == Payloads.TownHallAction.REMOVE_GUEST && target != null) {
            io.github.operagtx.hearthholm.town.protect.Guests.get(level.getServer()).remove(s.id, target);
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
        io.github.operagtx.hearthholm.network.Net.send(player, ownersView(player, s, a.desk()));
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
                io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.ForemanSync(state.mode, state.firstCorner, tasks));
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
                if (io.github.operagtx.hearthholm.town.kingdom.SeasonRewards.gildedFor(level.getServer(), near))   // SEA1: the champion's desk keeps its gold
                    io.github.operagtx.hearthholm.town.kingdom.SeasonRewards.gild(level.getServer(), near, true);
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
        int maxTowns = io.github.operagtx.hearthholm.perf.ServerConfig.maxTownsPerPlayer;   // PERF1: towns one player may found
        if (maxTowns > 0 && m.all().stream().filter(t -> player.getUUID().equals(t.owner)).count() >= maxTowns) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.town_limit", maxTowns).withStyle(ChatFormatting.RED));
            level.destroyBlock(pos, true);
            return;
        }
        Settlement s = m.create(player.getUUID(), player.getName().getString(), level.dimension(), pos);
        desk.setSettlementId(s.id);
        s.rescan(level);
        io.github.operagtx.hearthholm.town.Memorials.recordEvent(level, s, ChronicleEntry.KIND_FOUNDED,
                Component.translatable("chronicle.hearthholm.founded", s.displayName()), null,
                s.ownerName, "");
        level.playSound(null, pos, ModSounds.BELL, SoundSource.BLOCKS, 2f, 1f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 20, 0.6, 0.4, 0.6, 0.1);
        player.sendSystemMessage(Component.translatable("message.hearthholm.founded").withStyle(ChatFormatting.GOLD));
        player.sendSystemMessage(Component.translatable("message.hearthholm.founded_hint").withStyle(ChatFormatting.GRAY));
        giveGuide(player, s);
        io.github.operagtx.hearthholm.town.path.FounderPath.did(player, io.github.operagtx.hearthholm.town.path.FounderPath.FOUND);
    }

    /** Hands the guide book to the founder, once per settlement (persisted flag). Returns whether it was given now. */
    public static boolean giveGuide(ServerPlayer player, Settlement s) {
        if (s.civic.guideGiven) return false;
        s.civic.guideGiven = true;
        manager((ServerLevel) player.level()).setDirty();
        return io.github.operagtx.hearthholm.town.path.FounderPath.giveBook(player);   // NEW1: one book per player, first login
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
            if (io.github.operagtx.hearthholm.town.Festivals.contestOpen(level, s)) {   // wave F1: a visitor hands the crops in at the desk during the Harvest fair
                io.github.operagtx.hearthholm.town.Festivals.handIn(player, level, s, pos);
                return;
            }
            say(player, "not_owner", s.ownerName);
            return;
        }
        giveGuide(player, s);   // old saves: the founder gets the book retroactively at the desk
        if (level.getGameTime() - s.lastScan > 100) {
            for (Component c : s.rescan(level)) notify(level, s, c);
            manager(level).setDirty();
        }
        s.ensureCandidates(day(level), level.getRandom());
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenTownHall(view(level, s)));
    }

    public static long day(ServerLevel level) {
        return Math.floorDiv(level.getOverworldClockTime(), 24000L);
    }

    public static void handleTownHall(ServerPlayer player, Payloads.TownHallAction a) {
        ServerLevel level = player.level();
        if (player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(a.desk())) > 100) return;
        Settlement s = deskSettlement(level, a.desk());
        if (s != null && a.action() == Payloads.TownHallAction.FEST_HANDIN) {   // wave F1: anybody near the desk may hand crops in; validated inside
            io.github.operagtx.hearthholm.town.Festivals.handIn(player, level, s, a.desk());
            if (canManage(player, s)) io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenTownHall(view(level, s)));   // refresh the open screen; a visitor gets only the chat line
            return;
        }
        if (s == null || !canManage(player, s)) return;
        if (a.action() >= Payloads.TownHallAction.OWNERS && a.action() <= Payloads.TownHallAction.REMOVE_OWNER
                || a.action() == Payloads.TownHallAction.ADD_GUEST || a.action() == Payloads.TownHallAction.REMOVE_GUEST) { handleOwners(player, level, s, a); return; }
        if (a.action() == Payloads.TownHallAction.START_QUEST) {
            startStoryQuest(player, level, s, a.text());
            return;
        }
        if (a.action() == Payloads.TownHallAction.STORY) {   // wave N6: validated inside (desk within 8 blocks, canManage)
            io.github.operagtx.hearthholm.quest.StoryUi.handleAction(player, level, s, a.desk(), a.arg());
            io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenTownHall(view(level, s)));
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
            case Payloads.TownHallAction.TOGGLE_TRAILS -> s.paveTrails = !s.paveTrails;
            case Payloads.TownHallAction.DOUBLE_SHIFT -> io.github.operagtx.hearthholm.town.Provisions.toggleShift(level, s, player, a.text());
            case Payloads.TownHallAction.COUNCIL_TOGGLE -> io.github.operagtx.hearthholm.town.council.Council.toggle(level, s, a.arg());
            case Payloads.TownHallAction.COUNCIL_BUILD -> io.github.operagtx.hearthholm.town.council.CouncilBuild.handleAction(level, s, a.arg());
            case Payloads.TownHallAction.COUNCIL_BUDGET -> io.github.operagtx.hearthholm.town.council.CouncilTrade.handleBudgetAction(level, s, a.arg());
            case Payloads.TownHallAction.FOUND_DISTRICT -> io.github.operagtx.hearthholm.town.Districts.found(player, level, s);
            case Payloads.TownHallAction.TAKE_BALLAD -> io.github.operagtx.hearthholm.town.bard.Songbook.handleTakeBook(player, s, a.arg());
            case Payloads.TownHallAction.FESTIVAL -> {
                if (Festival.active(level, s)) say(player, "festival_running");
                else {   // wave W6: arg = the feast kind chosen at the town hall
                    var kind = io.github.operagtx.hearthholm.town.Feasts.Kind.of(a.arg());
                    if (!io.github.operagtx.hearthholm.town.Feasts.start(level, s, kind, player))
                        say(player, "festival_denied", io.github.operagtx.hearthholm.town.Feasts.cost(s, kind));
                }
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
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenTownHall(view(level, s)));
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

    /** Spawns and registers a hired candidate into the settlement without charging food (caller pays first). */
    public static @Nullable SettlerEntity spawnHire(ServerLevel level, Settlement s, int index) {
        if (index < 0 || index >= s.candidates.size()) return null;
        if (s.residents.size() >= s.popCap() || s.freeBeds() <= 0) return null;
        SettlerProfile profile = s.candidates.remove(index);
        SettlerEntity e = ModEntities.SETTLER.create(level, EntitySpawnReason.MOB_SUMMONED);
        if (e == null) return null;
        e.setup(profile, s.id);
        BlockPos spawn = arrivalSpot(level, s);
        e.snapTo(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, level.getRandom().nextFloat() * 360f, 0f);
        level.addFreshEntity(e);
        s.residents.add(new ResidentRecord(e.getUUID(), profile));
        s.assignBeds();
        manager(level).setDirty();
        level.playSound(null, s.center, SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 1f, 1f);
        level.playSound(null, s.center, ModSounds.BELL, SoundSource.NEUTRAL, 1.2f, 1.3f);
        return e;
    }

    private static void hire(ServerPlayer player, ServerLevel level, Settlement s, int index) {
        if (index < 0 || index >= s.candidates.size()) return;
        if (s.residents.size() >= s.popCap()) { say(player, "pop_cap", s.popCap()); return; }
        if (s.freeBeds() <= 0) { say(player, "no_free_bed"); return; }
        int cost = s.hireCost();
        if (!pay(player, level, s, cost)) { say(player, "not_enough_food", cost); return; }
        SettlerEntity e = spawnHire(level, s, index);
        if (e == null) return;
        SettlerProfile profile = e.profile();
        if (profile.legendary()) player.sendSystemMessage(Component.translatable("message.hearthholm.legend_hired", profile.fullName(), s.displayName()).withStyle(ChatFormatting.GOLD));
        player.sendSystemMessage(Component.translatable("message.hearthholm.hired", profile.name()).withStyle(ChatFormatting.GREEN));
        io.github.operagtx.hearthholm.town.path.FounderPath.did(player, io.github.operagtx.hearthholm.town.path.FounderPath.HIRE);
    }

    public static BlockPos arrivalSpot(ServerLevel level, Settlement s) {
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

    public static void onWorkshopPlaced(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) { OrdersService.onWorkshopPlaced(level, pos, player); }

    public static void describeWorkshop(ServerPlayer player, BlockPos pos) { OrdersService.describeWorkshop(player, pos); }

    public static void openOrders(ServerPlayer player, BlockPos pos) { OrdersService.openOrders(player, pos); }

    public static Views.Orders ordersView(ServerLevel level, Settlement s, BlockPos board) { return OrdersService.ordersView(level, s, board); }

    public static void handleOrders(ServerPlayer player, Payloads.OrderAction a) { OrdersService.handleOrders(player, a); }

    public static void setOrder(Settlement s, Item item, int amount) { OrdersService.setOrder(s, item, amount); }

    // ---- tavern keg menu ------------------------------------------------------------------

    public static void openTavern(ServerPlayer player, BlockPos pos) { OrdersService.openTavern(player, pos); }

    public static Views.Orders tavernView(ServerLevel level, Settlement s, BlockPos keg) { return OrdersService.tavernView(level, s, keg); }

    public static void handleTavernOrder(ServerPlayer player, Payloads.TavernOrderAction a) { OrdersService.handleTavernOrder(player, a); }

    public static void setTavernOrder(Settlement s, Item item, int amount) { OrdersService.setTavernOrder(s, item, amount); }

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
            io.github.operagtx.hearthholm.town.path.FounderPath.did(player, io.github.operagtx.hearthholm.town.path.FounderPath.STAKE);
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
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenWorkSite(siteView(player.level(), w, s)));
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
            if (!w.type().id().equals(WorkSiteTypes.CONSTRUCTION_ID) && TerritoryMask.closed(s, w.getBlockPos())) {
                values.put("_closed", 1);
                status = Component.translatable("gui.hearthholm.territory_closed_site");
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
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenWorkSite(siteView(level, w, s)));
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

    public static @Nullable Settlement findManagedSettlement(ServerPlayer player, @Nullable BlockPos hintPos) { return ConstructionService.findManagedSettlement(player, hintPos); }

    public static void openConstructionMenu(ServerPlayer player, boolean openQueueTab, @Nullable BlockPos stakePos) { ConstructionService.openConstructionMenu(player, openQueueTab, stakePos); }

    public static Views.ConstructionMenu constructionMenuView(ServerLevel level, Settlement s, boolean openQueueTab, @Nullable BlockPos stakePos) { return ConstructionService.constructionMenuView(level, s, openQueueTab, stakePos); }

    public static void handleEnqueueBuild(ServerPlayer player, Payloads.EnqueueBuild req) { ConstructionService.handleEnqueueBuild(player, req); }

    public static void handleBuildQueueAction(ServerPlayer player, Payloads.BuildQueueAction a) { ConstructionService.handleBuildQueueAction(player, a); }

    public static void finishQueuedConstruction(ServerLevel level, Settlement s, io.github.operagtx.hearthholm.blueprint.BuildProject proj, Blueprint bp, SettlerEntity builder) { ConstructionService.finishQueuedConstruction(level, s, proj, bp, builder); }

    public static void syncBuildQueue(ServerLevel level, Settlement s) { ConstructionService.syncBuildQueue(level, s); }

    public static boolean blueprintOpen(Settlement s, int index) { return ConstructionService.blueprintOpen(s, index); }

    public static void finishConstruction(ServerLevel level, WorkSiteBlockEntity w, Blueprint bp, SettlerEntity builder) { ConstructionService.finishConstruction(level, w, bp, builder); }

    // ---- settlers -------------------------------------------------------------------------

    public static void interactSettler(ServerPlayer player, SettlerEntity e, InteractionHand hand) {
        Settlement s = e.settlement();
        if (s == null) {
            if (io.github.operagtx.hearthholm.world.capital.CapitalFolk.is(e)) {   // SPN3
                io.github.operagtx.hearthholm.world.capital.CapitalFolk.onInteract(player, e);
                return;
            }
            if (io.github.operagtx.hearthholm.town.diplomacy.Aid.isHelper(e)
                    || io.github.operagtx.hearthholm.town.diplomacy.NeighbourFeasts.isGuest(e)) {
                return;
            }
            if (io.github.operagtx.hearthholm.world.village.VillageResidents.isForeign(e)) {
                io.github.operagtx.hearthholm.world.village.VillageManager.onInteract(player, e);
            } else {
                io.github.operagtx.hearthholm.world.fort.FortPrisoners.onInteract(player, e);
            }
            return;
        }
        if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return; }
        if (player.getItemInHand(hand).is(io.github.operagtx.hearthholm.registry.ModItems.GOLEM_HEART)) {   // R6: raise the miner's stone golem
            io.github.operagtx.hearthholm.entity.golem.StoneGolems.useHeart(player, e, hand);
            return;
        }
        if (player.isShiftKeyDown()) {   // wave J1: Shift+RMB = the inventory of the settler (items are put in there by hand or Shift-click)
            openInventory(player, e);
            return;
        }
        if ("dialog_pending".equals(s.questState("masters_pickaxe")) && e.professionId().equals(Professions.MINER.id())) {
            Component title = Component.translatable("quest.hearthholm.masters_pickaxe.title");
            Component speaker = Component.translatable("quest.hearthholm.speaker.miner", e.getName());
            io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenQuestDialog(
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

    public static void startStoryQuest(ServerPlayer player, ServerLevel level, Settlement s, String questId) { QuestService.startStoryQuest(player, level, s, questId); }

    public static void handleQuestAction(ServerPlayer player, Payloads.QuestAction a) { QuestService.handleQuestAction(player, a); }

    public static void completeMastersPickaxeQuest(ServerLevel level, Settlement s, SettlerEntity miner) { QuestService.completeMastersPickaxeQuest(level, s, miner); }

    /** Wave J1: opens the settler inventory menu; refused for strangers and from afar. */
    public static boolean openInventory(ServerPlayer player, SettlerEntity e) {
        Settlement s = e.settlement();
        if (s == null || !e.isAlive() || e.isLeaving()) return false;
        if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return false; }
        if (player.distanceToSqr(e) > io.github.operagtx.hearthholm.menu.SettlerMenu.REACH * io.github.operagtx.hearthholm.menu.SettlerMenu.REACH) return false;
        return new io.github.operagtx.hearthholm.menu.SettlerMenuProvider(e).open(player);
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
                familyInfo(player.level(), s, e),
                io.github.operagtx.hearthholm.town.council.People.apprenticeLabel(s, e),
                player.getUUID().equals(e.partyOwner()) ? 2 : io.github.operagtx.hearthholm.party.Party.canCompanion(e) && !e.inParty() ? 1 : 0,
                List.copyOf(e.perks), e.effectiveLevel(prof));
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenSettler(v));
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
                    if (p == Professions.BARD && io.github.operagtx.hearthholm.town.bard.BardPerformance.isUniqueProfessionTaken(s, e)) {
                        say(player, "bard_limit");
                        break;
                    }
                    e.setProfession(p);
                    io.github.operagtx.hearthholm.town.council.People.markManual(s, e.getUUID(), day(player.level()));
                    manager(player.level()).setDirty();
                    say(player, "profession_set", e.getName(), p.label());
                }
            }
            case Payloads.SettlerAction.BUY_PERK -> io.github.operagtx.hearthholm.skills.PerkShop.buy(player, e, a.arg());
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
            case Payloads.SettlerAction.COMPANION -> {   // wave R2: "With me!"
                String key = io.github.operagtx.hearthholm.party.Party.companion(player, e);
                say(player, key, e.getName(), io.github.operagtx.hearthholm.party.Party.MAX);
                if (!key.equals("companion_cannot") && !key.equals("companion_full") && !key.equals("companion_taken")) {
                    player.closeContainer();
                    return;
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
        e.setProfession(Professions.get(pr.to()));
        e.setHealth(e.getMaxHealth());
        e.addThought("knighted", io.github.operagtx.hearthholm.core.Balance.MOOD_KNIGHTED, 48000);
        if (pr.needsArmor()) e.say("knighted");
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.TOTEM_OF_UNDYING, e.getX(), e.getY() + 1.2, e.getZ(), 30, 0.4, 0.6, 0.4, 0.3);
        io.github.operagtx.hearthholm.town.Fx.sparks(level, e.getX(), e.getY() + 1.4, e.getZ(), 24, 0.5);   // wave L3
        level.playSound(null, e.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.8f, 0.8f);
        s.stats.merge("promotions", 1, Integer::sum);
        s.addRenown(10);
        player.sendSystemMessage(Component.translatable("message.hearthholm.promoted_level", e.getName(), e.profession().label()).withStyle(ChatFormatting.GREEN));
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
                io.github.operagtx.hearthholm.network.Net.send(sp, sync);
            }
        }
    }
}
