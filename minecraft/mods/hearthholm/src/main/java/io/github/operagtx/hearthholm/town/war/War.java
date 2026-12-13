package io.github.operagtx.hearthholm.town.war;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.BuiltStructure;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.diplomacy.Diplomacy;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import io.github.operagtx.hearthholm.world.village.VillageData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave WAR1: the rules of player raids (docs/design/WAR1.md). Who may raid whom (newcomer protection, shield, truce,
 * one campaign at a time), the army limit (barracks places), provisions, dispatch with the defender's warning, tribute
 * and truce, the pair relations, the town honor and the "Traitor" mark. The march (WAR2) and the assault (WAR3) build
 * on {@link WarState.Campaign}.
 */
public final class War {
    public static final int VILLAGE_GRUDGE_DAYS = 20;   // WAR3: a looted village refuses to trade
    public static final int HONOR_START = 50, HONOR_LOW = 30;
    public static final int NEWBIE_DAYS = 20, SHIELD_DAYS = 3, TRAITOR_DAYS = 30;
    public static final int FOOD_PER_SOLDIER = 3;
    public static final int REL_RAID = -40, REL_RAID_WON = -20, REL_TRIBUTE = -20;
    public static final int HONOR_WEAK = -5, HONOR_BETRAYAL = -30, HONOR_DEFENCE = 3, HONOR_ALLY_AID = 3, HONOR_TRIBUTE = -2;
    public static final int TRUCE_MIN = 15, TRUCE_MAX = 20, TRIBUTE_MAX = 640;
    /** Barracks blueprints and their places. */
    public static final Map<String, Integer> BARRACKS = Map.of("barracks", 4, "barracks_2", 8, "barracks_3", 12);

    private War() {}

    // ---- facts -------------------------------------------------------------------------------------------------

    /** The day a town was founded. Old saves: an established town counts as old enough, a fresh camp as founded today. */
    public static long foundedDay(Settlement s, long day) {
        Integer d = s.stats.get("founded_day");
        if (d != null && d >= 0) return d;
        long v = (d == null && (s.residents.size() >= 4 || s.tier().index() >= 1)) ? day - NEWBIE_DAYS - 1 : day;
        s.stats.put("founded_day", (int) Math.max(0, v));
        return Math.max(0, v);
    }

    public static int barracksPlaces(Settlement s) {
        int n = 0;
        for (BuiltStructure b : s.builtStructures) n += BARRACKS.getOrDefault(b.blueprintId.getPath(), 0);
        return n;
    }

    public static int honor(MinecraftServer server, UUID town) {
        WarState.Town t = WarState.get(server).towns.get(town);
        return t == null ? HONOR_START : t.honor;
    }

    public static void addHonor(MinecraftServer server, UUID town, int delta) {
        WarState st = WarState.get(server);
        WarState.Town t = st.town(town);
        t.honor = Math.max(0, Math.min(100, t.honor + delta));
        st.setDirty();
    }

    public static boolean isTraitor(MinecraftServer server, UUID town) {
        WarState.Town t = WarState.get(server).towns.get(town);
        return t != null && t.traitorUntil >= day(server);
    }

    public static boolean shielded(MinecraftServer server, UUID town) {
        WarState.Town t = WarState.get(server).towns.get(town);
        return t != null && t.shieldUntil >= day(server);
    }

    public static int relation(MinecraftServer server, UUID a, UUID b) {
        return WarState.get(server).relations.getOrDefault(WarState.pairKey(a, b), 0);
    }

    public static void addRelation(MinecraftServer server, UUID a, UUID b, int delta) {
        if (a.equals(b) || delta == 0) return;
        WarState st = WarState.get(server);
        String k = WarState.pairKey(a, b);
        int v = Math.max(-100, Math.min(100, st.relations.getOrDefault(k, 0) + delta));
        if (v == 0) st.relations.remove(k); else st.relations.put(k, v);
        st.setDirty();
    }

    /** Low honor makes traders and caravans 20% dearer for that town. */
    public static float priceFactor(MinecraftServer server, @Nullable UUID town) {
        return town != null && honor(server, town) < HONOR_LOW ? 1.2f : 1f;
    }

    public static boolean villageRefusesTrade(MinecraftServer server, UUID village, @Nullable UUID town) {
        if (town == null) return false;
        Long until = WarState.get(server).grudges.get(village + "|" + town);
        return until != null && until >= day(server);
    }

    public static long day(MinecraftServer server) {
        return SettlementService.day(server.overworld());
    }

    public static @Nullable VillageData village(MinecraftServer server, UUID id) {
        for (VillageData v : NeighbourState.get(server).all()) if (v.id.equals(id)) return v;
        return null;
    }

    public static @Nullable WarState.Campaign activeFrom(MinecraftServer server, UUID town) {
        for (WarState.Campaign c : WarState.get(server).campaigns) if (c.active() && c.attacker.equals(town)) return c;
        return null;
    }

    public static @Nullable WarState.Campaign activeOn(MinecraftServer server, UUID target) {
        for (WarState.Campaign c : WarState.get(server).campaigns) if (c.active() && c.target.equals(target)) return c;
        return null;
    }

    public static boolean inCampaign(MinecraftServer server, UUID settler) {
        for (WarState.Campaign c : WarState.get(server).campaigns) if (c.active() && c.soldiers.contains(settler)) return true;
        return false;
    }

    /** Military residents at home who may march: combat job, grown up, here, not in a party or another campaign. */
    public static List<SettlerEntity> soldiers(ServerLevel level, Settlement s) {
        List<SettlerEntity> out = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (r.isAway() || !Professions.get(r.profession).isCombat()) continue;
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive() || e.isChild() || e.inParty()) continue;
            if (io.github.operagtx.hearthholm.town.infirmary.Infirmary.wounded(e)) continue;   // INF1: in the infirmary
            if (inCampaign(level.getServer(), e.getUUID())) continue;
            out.add(e);
        }
        return out;
    }

    public static int foodAvailable(ServerLevel level, Settlement s) {
        return Storage.count(Storage.resolve(level, s.storagePositions()), Storage::isFood);
    }

    public static int marksAvailable(ServerLevel level, Settlement s) {
        return Storage.count(Storage.resolve(level, s.storagePositions()), st -> st.is(ModItems.HEARTH_MARK));
    }

    /** A target: a player town or an NPC village. */
    public record Target(UUID id, boolean village, Component name, BlockPos pos, int residents, int tier, String owner) {}

    public static @Nullable Target target(MinecraftServer server, UUID id, boolean village) {
        if (village) {
            VillageData v = village(server, id);
            if (v == null || !v.isBuilt() || v.isRuins() || v.center == null) return null;
            return new Target(v.id, true, v.displayName(), v.center, v.residentIds.size(), -1, "");
        }
        Settlement s = SettlementManager.get(server).byId(id);
        if (s == null) return null;
        return new Target(s.id, false, s.displayName(), s.center, s.residents.size(), s.tier().index(), s.ownerName);
    }

    public static List<Target> targets(MinecraftServer server, Settlement from) {
        List<Target> out = new ArrayList<>();
        for (Settlement s : SettlementManager.get(server).all()) {
            if (s.id.equals(from.id) || !s.dimension.equals(from.dimension)) continue;
            out.add(new Target(s.id, false, s.displayName(), s.center, s.residents.size(), s.tier().index(), s.ownerName));
        }
        if (from.dimension.equals(Level.OVERWORLD)) {
            for (VillageData v : NeighbourState.get(server).all()) {
                if (!v.isBuilt() || v.isRuins() || v.center == null) continue;
                out.add(new Target(v.id, true, v.displayName(), v.center, v.residentIds.size(), -1, ""));
            }
        }
        out.sort(Comparator.comparingDouble(t -> t.pos().distSqr(from.center)));
        return out;
    }

    /** Why {@code attacker} may not send an army to the target now, as a "gui.hearthholm.war_block_*" suffix, or null. */
    public static @Nullable String blockReason(MinecraftServer server, Settlement attacker, UUID targetId, boolean village) {
        long day = day(server);
        if (io.github.operagtx.hearthholm.town.kingdom.GreatRift.active(server)) return "rift";   // EVT2: no war while the Great Rift is open
        if (targetId.equals(attacker.id)) return "self";
        if (activeFrom(server, attacker.id) != null) return "busy";
        if (activeOn(server, targetId) != null) return "taken";
        if (shielded(server, targetId)) return "shield";
        for (WarState.Truce t : WarState.get(server).truces) {
            if (t.attacker().equals(attacker.id) && t.defender().equals(targetId) && t.untilDay() >= day) return "truce";
        }
        if (!village) {
            Settlement d = SettlementManager.get(server).byId(targetId);
            if (d == null) return "gone";
            if (d.owner.equals(attacker.owner)) return "own";
            if (!d.dimension.equals(attacker.dimension)) return "far";
            if (day - foundedDay(d, day) < NEWBIE_DAYS) return "newbie";
        } else if (target(server, targetId, true) == null) return "gone";
        if (barracksPlaces(attacker) <= 0) return "barracks";
        return null;
    }

    public static boolean isBetrayal(MinecraftServer server, Settlement attacker, UUID targetId, boolean village) {
        if (village) {
            VillageData v = village(server, targetId);
            return v != null && v.isAlly(attacker.id);
        }
        return Diplomacy.level(server, attacker.id, targetId) >= Diplomacy.FRIENDS;
    }

    // ---- dispatch ----------------------------------------------------------------------------------------------

    /** Sends the chosen soldiers. Returns the campaign, or null after telling the player why not. */
    public static @Nullable WarState.Campaign dispatch(ServerPlayer player, Settlement s, UUID targetId, boolean village,
                                                      List<UUID> chosen, boolean cart, int tribute, int truceDays) {
        ServerLevel level = player.level();
        MinecraftServer server = level.getServer();
        if (!SettlementService.canManage(player, s)) { SettlementService.say(player, "not_owner", s.ownerName); return null; }
        String block = blockReason(server, s, targetId, village);
        if (block != null) { deny(player, Component.translatable("gui.hearthholm.war_block_" + block)); return null; }
        Target t = target(server, targetId, village);
        if (t == null) return null;
        int places = barracksPlaces(s);
        List<SettlerEntity> pool = soldiers(level, s);
        List<SettlerEntity> army = new ArrayList<>();
        for (SettlerEntity e : pool) if (chosen.contains(e.getUUID()) && army.size() < places) army.add(e);
        if (army.isEmpty()) { deny(player, Component.translatable("message.hearthholm.war_no_soldiers")); return null; }
        int need = army.size() * FOOD_PER_SOLDIER;
        List<Container> store = Storage.resolve(level, s.storagePositions());
        if (Storage.count(store, Storage::isFood) < need) {
            deny(player, Component.translatable("message.hearthholm.war_no_food", need));
            return null;
        }
        for (SettlerEntity e : army) {   // provisions: each soldier packs his rations
            ItemStack food = Storage.take(store, Storage::isFood, FOOD_PER_SOLDIER);
            ItemStack rest = e.inventory().addItem(food);
            if (!rest.isEmpty()) Storage.insert(store, rest);
        }
        if (cart && !WarCarts.takeItem(level, s)) cart = false;   // WAR3: the carpenter's cart, if the warehouse has one
        tribute = Math.max(0, Math.min(TRIBUTE_MAX, tribute));
        truceDays = Math.max(TRUCE_MIN, Math.min(TRUCE_MAX, truceDays));
        long now = level.getGameTime();
        double dist = Math.sqrt(s.center.distSqr(t.pos()));
        double bps = marchSpeed(army);
        long eta = now + Math.max(200L, Math.round(dist / bps * 20.0));
        List<UUID> ids = new ArrayList<>();
        for (SettlerEntity e : army) ids.add(e.getUUID());
        WarState st = WarState.get(server);
        WarState.Campaign c = new WarState.Campaign(UUID.randomUUID(), s.id, player.getUUID(), t.id(), village, ids, cart,
                tribute, truceDays, now, eta, s.center, t.pos(), s.displayName().getString(), t.name().getString());
        st.campaigns.add(c);
        Armies.start(level, c, army, bps);   // WAR2: the soldiers march out
        st.setDirty();
        giveBanner(player);

        long day = day(server);
        boolean betrayal = isBetrayal(server, s, t.id(), village);
        boolean targetTraitor = !village && isTraitor(server, t.id());
        addRelation(server, s.id, t.id(), REL_RAID);
        if (betrayal) betray(server, level, s, t);
        else if (!targetTraitor && t.residents() * 2 <= s.residents.size()) addHonor(server, s.id, HONOR_WEAK);
        long etaSec = (eta - now) / 20;
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.war_sent",
                army.size(), t.name(), etaSec / 60, etaSec % 60).withStyle(ChatFormatting.GOLD));
        if (!village) warnDefender(server, c);
        else {
            VillageData v = village(server, t.id());
            if (v != null) v.addRelation(s.id, REL_RAID);
        }
        return c;
    }

    /** Blocks per second of the march: the slowest soldier sets the pace (settler base speed 0.5 = 3 blocks/s). */
    public static double marchSpeed(List<SettlerEntity> army) {
        double slow = Double.MAX_VALUE;
        for (SettlerEntity e : army) slow = Math.min(slow, e.getAttributeBaseValue(Attributes.MOVEMENT_SPEED));
        if (slow == Double.MAX_VALUE) slow = 0.5;
        return Math.max(1.0, 3.0 * slow / 0.5);
    }

    private static void betray(MinecraftServer server, ServerLevel level, Settlement s, Target t) {
        WarState st = WarState.get(server);
        WarState.Town w = st.town(s.id);
        w.traitorUntil = day(server) + TRAITOR_DAYS;
        w.honor = Math.max(0, w.honor + HONOR_BETRAYAL);
        st.setDirty();
        if (t.village()) {
            VillageData v = village(server, t.id());
            if (v != null) v.allies.remove(s.id);
            NeighbourState.get(server).setDirty();
        } else {
            Settlement d = SettlementManager.get(server).byId(t.id());
            for (int i = 0; d != null && i < 3 && Diplomacy.level(server, s.id, d.id) > Diplomacy.STRANGERS; i++) {
                Diplomacy.stepDown(null, level, s, d);
            }
            DiplomacyState.get(server).setDirty();
        }
        Component line = Component.translatable("message.hearthholm.war_traitor", s.displayName(), t.name(), TRAITOR_DAYS)
                .withStyle(ChatFormatting.DARK_RED);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) p.sendSystemMessage(line);
    }

    private static void warnDefender(MinecraftServer server, WarState.Campaign c) {
        Settlement d = SettlementManager.get(server).byId(c.target);
        if (d == null) return;
        ServerLevel dl = server.getLevel(d.dimension);
        if (dl == null) return;
        for (ServerPlayer p : SettlementService.onlineManagers(dl, d)) {
            p.sendSystemMessage(warning(server, c));
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 0.6f, 1f);
        }
    }

    /** "Town X sends 6 soldiers (with a cart) against you, arriving in 4 min. Tribute demanded: 40 marks [Pay]". */
    public static Component warning(MinecraftServer server, WarState.Campaign c) {
        long left = Math.max(0, c.etaTick - server.overworld().getGameTime()) / 20;
        MutableComponent m = Component.translatable(c.cart ? "message.hearthholm.war_incoming_cart" : "message.hearthholm.war_incoming",
                c.attackerName, c.soldiers.size(), left / 60, left % 60).withStyle(ChatFormatting.RED);
        if (c.tribute <= 0) return m.append(" ").append(Component.translatable("message.hearthholm.war_no_tribute").withStyle(ChatFormatting.DARK_RED));
        return m.append(" ").append(Component.translatable("message.hearthholm.war_tribute", c.tribute, c.truceDays).withStyle(ChatFormatting.GOLD))
                .append(" ").append(Component.translatable("gui.hearthholm.war_pay_link").withStyle(st -> st.withColor(ChatFormatting.GREEN)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.RunCommand("/hhwar pay " + c.id))
                        .withHoverEvent(new HoverEvent.ShowText(Component.translatable("gui.hearthholm.war_pay_hover", c.tribute)))));
    }

    // ---- tribute -----------------------------------------------------------------------------------------------

    /** The defender pays the demanded marks from the warehouse: the army turns home, a truce starts. */
    public static boolean payTribute(ServerPlayer player, UUID campaignId) {
        MinecraftServer server = player.level().getServer();
        WarState st = WarState.get(server);
        WarState.Campaign c = st.campaign(campaignId);
        if (c == null || c.state != WarState.Campaign.MARCHING || c.village || c.tribute <= 0) {
            deny(player, Component.translatable("message.hearthholm.war_pay_late"));
            return false;
        }
        SettlementManager mgr = SettlementManager.get(server);
        Settlement d = mgr.byId(c.target), a = mgr.byId(c.attacker);
        if (d == null || !SettlementService.canManage(player, d)) { deny(player, Component.translatable("message.hearthholm.embassy_not_yours")); return false; }
        ServerLevel dl = server.getLevel(d.dimension);
        if (dl == null) return false;
        List<Container> store = Storage.resolve(dl, d.storagePositions());
        if (Storage.count(store, x -> x.is(ModItems.HEARTH_MARK)) < c.tribute) {
            deny(player, Component.translatable("message.hearthholm.war_pay_poor", c.tribute));
            return false;
        }
        int left = c.tribute;
        while (left > 0) {
            ItemStack got = Storage.take(store, x -> x.is(ModItems.HEARTH_MARK), Math.min(64, left));
            if (got.isEmpty()) break;
            left -= got.getCount();
            deliver(server, a, got);
        }
        long day = day(server);
        st.truces.removeIf(t -> t.attacker().equals(c.attacker) && t.defender().equals(c.target));
        st.truces.add(new WarState.Truce(c.attacker, c.target, day + c.truceDays));
        c.outcome = WarState.Campaign.OUT_PAID;
        c.state = WarState.Campaign.RETURNING;   // WAR2 walks the soldiers home; with nobody away it ends at once
        st.setDirty();
        addRelation(server, c.attacker, c.target, REL_TRIBUTE);
        addHonor(server, c.target, HONOR_TRIBUTE);
        SettlementService.notify(dl, d, Component.translatable("message.hearthholm.war_paid_def", c.tribute, c.attackerName, c.truceDays)
                .withStyle(ChatFormatting.YELLOW));
        if (a != null) {
            ServerLevel al = server.getLevel(a.dimension);
            if (al != null) SettlementService.notify(al, a, Component.translatable("message.hearthholm.war_paid_att", c.targetName, c.tribute, c.truceDays)
                    .withStyle(ChatFormatting.GOLD));
        }
        return true;
    }

    /** Goods for a town: into its warehouse, the rest dropped at its hall. */
    public static void deliver(MinecraftServer server, @Nullable Settlement s, ItemStack stack) {
        if (s == null || stack.isEmpty()) return;
        ServerLevel l = server.getLevel(s.dimension);
        if (l == null) return;
        ItemStack rest = Storage.insert(Storage.resolve(l, s.storagePositions()), stack);
        if (!rest.isEmpty()) {
            BlockPos p = s.center.above();
            l.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(l, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, rest));
        }
    }

    /** End of a campaign (WAR2/WAR3): records, shield for the target, the relation for a won raid. */
    public static void finish(MinecraftServer server, WarState.Campaign c, int outcome) {
        WarState st = WarState.get(server);
        if (outcome == WarState.Campaign.OUT_LOST || outcome == WarState.Campaign.OUT_RECALLED) {   // WAR3: the defenders hold the field
            Settlement home = SettlementManager.get(server).byId(c.attacker);
            ServerLevel tl = home == null ? null : server.getLevel(home.dimension);
            if (tl != null && c.extra.contains("a_t0")) { Assault.collectDrops(tl, c, false); Assault.removeGuards(tl, c); }
        }
        disband(server, c);
        c.state = WarState.Campaign.DONE;
        if (c.outcome == WarState.Campaign.OUT_NONE || outcome != WarState.Campaign.OUT_RECALLED) c.outcome = outcome;
        long day = day(server);
        if (outcome == WarState.Campaign.OUT_WON || outcome == WarState.Campaign.OUT_LOST) {
            if (!c.village) st.town(c.target).shieldUntil = day + SHIELD_DAYS;
            if (c.extra.contains("a_t0")) io.github.operagtx.hearthholm.town.kingdom.KingdomSeason.result(server,c,outcome == WarState.Campaign.OUT_WON);
            WarState.Town a = st.town(c.attacker);
            if (outcome == WarState.Campaign.OUT_WON) {
                a.raidsWon++;
                addRelation(server, c.attacker, c.target, REL_RAID_WON);
                if (!c.village) st.town(c.target).defencesLost++;
            } else {
                a.raidsLost++;
                if (!c.village) { st.town(c.target).defencesWon++; addHonor(server, c.target, HONOR_DEFENCE); }
            }
        }
        st.setDirty();
    }

    /** The soldiers of an ending campaign go back to town life (stored ones reappear at home). */
    private static void disband(MinecraftServer server, WarState.Campaign c) {
        Settlement home = SettlementManager.get(server).byId(c.attacker);
        ServerLevel level = home == null ? null : server.getLevel(home.dimension);
        if (level != null && Armies.virtual(c)) {
            c.state = WarState.Campaign.RETURNING;
            Armies.materializeAtHome(level, home, c);
        }
        if (level != null) {
            WarCarts.unload(level, home, c);   // WAR3: the cart (and what it carries) goes back to the warehouse
            for (UUID u : c.soldiers) {
                if (level.getEntity(u) instanceof SettlerEntity e && e.onCampaign()) e.joinCampaign(null);
                ResidentRecord rr = home.resident(u);
                if (rr != null && rr.expeditionId == null) rr.awayUntil = 0L;
            }
        }
        Armies.releaseChunks(server, c);
    }

    public static boolean atWar(MinecraftServer server, UUID town) {
        for (WarState.Campaign c : WarState.get(server).campaigns) if (c.active() && (c.attacker.equals(town) || c.target.equals(town))) return true;
        return false;
    }

    /** The campaign of a town the player manages, if any. */
    public static @Nullable WarState.Campaign campaignOf(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        for (Settlement s : SettlementManager.get(server).all()) {
            if (!SettlementService.canManage(player, s) || player.isCreative() && !s.owner.equals(player.getUUID())) continue;
            WarState.Campaign c = activeFrom(server, s.id);
            if (c != null) return c;
        }
        return null;
    }

    public static boolean recall(ServerPlayer player, UUID campaignId) {
        MinecraftServer server = player.level().getServer();
        WarState.Campaign c = WarState.get(server).campaign(campaignId);
        Settlement a = c == null ? null : SettlementManager.get(server).byId(c.attacker);
        if (c == null || a == null || !SettlementService.canManage(player, a)) return false;
        if (!Armies.recall(server, c)) return false;
        player.sendSystemMessage(Component.translatable("message.hearthholm.war_recalled", c.targetName).withStyle(ChatFormatting.GOLD));
        return true;
    }

    /** Loot carried by a soldier is marked (custom data), so its own kit (arrows, salves, rations) never goes to the warehouse. */
    public static final String LOOT_KEY = "hearthholm_loot";

    public static ItemStack markLoot(ItemStack st) {
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, st, t -> t.putBoolean(LOOT_KEY, true));
        return st;
    }

    public static boolean isLoot(ItemStack st) {
        var cd = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return cd != null && cd.copyTag().getBooleanOr(LOOT_KEY, false);
    }

    public static ItemStack unmark(ItemStack st) {
        if (!isLoot(st)) return st;
        net.minecraft.world.item.component.CustomData.update(net.minecraft.core.component.DataComponents.CUSTOM_DATA, st, t -> t.remove(LOOT_KEY));
        var cd = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (cd != null && cd.copyTag().isEmpty()) st.remove(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return st;
    }

    /** Home again: the loot in a soldier's pockets goes to the warehouse (the rest is dropped at the hall). Returns items moved. */
    public static int depositLoot(ServerLevel level, Settlement home, SettlerEntity e) {
        int n = 0;
        for (int i = 0; i < e.inventory().getContainerSize(); i++) {
            ItemStack st = e.inventory().getItem(i);
            if (st.isEmpty() || !isLoot(st)) continue;
            n += st.getCount();
            deliver(level.getServer(), home, unmark(st.copy()));
            e.inventory().setItem(i, ItemStack.EMPTY);
        }
        e.inventory().setChanged();
        return n;
    }

    public static void giveBanner(ServerPlayer p) {
        for (ItemStack st : p.getInventory().getNonEquipmentItems()) if (st.is(ModItems.CAMPAIGN_BANNER)) return;
        ItemStack b = new ItemStack(ModItems.CAMPAIGN_BANNER);
        if (!p.getInventory().add(b)) p.spawnAtLocation(p.level(), b);
    }

    // ---- client sync (HUD line and map markers) -------------------------------------------------------------

    private static final Map<UUID, Integer> SENT = new HashMap<>();

    private static void syncClients(MinecraftServer server, WarState st) {
        SettlementManager mgr = SettlementManager.get(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            net.minecraft.nbt.ListTag l = new net.minecraft.nbt.ListTag();
            for (WarState.Campaign c : st.campaigns) {
                if (!c.active()) continue;
                Settlement a = mgr.byId(c.attacker), d = c.village ? null : mgr.byId(c.target);
                boolean mine = a != null && (p.getUUID().equals(a.owner) || SettlementService.isCoOwner(a, p.getUUID()));
                boolean theirs = d != null && (p.getUUID().equals(d.owner) || SettlementService.isCoOwner(d, p.getUUID()));
                if (!mine && !theirs) continue;
                net.minecraft.world.phys.Vec3 pos = Armies.pos(c);
                net.minecraft.nbt.CompoundTag x = new net.minecraft.nbt.CompoundTag();
                x.putInt("x", (int) pos.x);
                x.putInt("z", (int) pos.z);
                x.putInt("tx", c.targetPos.getX());
                x.putInt("tz", c.targetPos.getZ());
                x.putInt("n", c.soldiers.size());
                x.putInt("eta", (int) Math.max(0, (c.etaTick - server.overworld().getGameTime()) / 20));
                x.putInt("state", c.state);
                x.putBoolean("enemy", !mine);
                x.putString("name", mine ? c.targetName : c.attackerName);
                l.add(x);
            }
            int h = l.isEmpty() ? 0 : l.hashCode();
            Integer was = SENT.get(p.getUUID());
            if (was != null && was == h) continue;
            if (was == null && h == 0) { SENT.put(p.getUUID(), 0); continue; }
            SENT.put(p.getUUID(), h);
            net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag();
            t.putString("mode", "hud");
            t.put("armies", l);
            io.github.operagtx.hearthholm.network.Net.send(p, new io.github.operagtx.hearthholm.network.Payloads.WarView(t));
        }
    }

    // ---- ticking -----------------------------------------------------------------------------------------------

    public static void tick(MinecraftServer server) {
        Armies.tick(server);   // WAR2: the march (every 10 ticks)
        if (server.getTickCount() % 20 != 0) return;
        WarState st = WarState.get(server);
        long day = day(server);
        // new towns get their founding day the first second they exist
        for (Settlement s : SettlementManager.get(server).all()) {
            Integer d = s.stats.get("founded_day");
            if (d != null && d < 0) s.stats.put("founded_day", (int) day);
        }
        syncClients(server, st);
        if (server.getTickCount() % 100 == 0) Repairs.tick(server);   // WAR3: builders put broken doors back
        if (st.lastDay != day) {
            st.lastDay = day;
            daily(server, st, day);
        }
    }

    private static void daily(MinecraftServer server, WarState st, long day) {
        st.relations.replaceAll((k, v) -> v > 0 ? v - 1 : v < 0 ? v + 1 : 0);
        st.relations.values().removeIf(v -> v == 0);
        st.truces.removeIf(t -> t.untilDay() < day);
        st.grudges.values().removeIf(v -> v < day);
        st.campaigns.removeIf(c -> c.state == WarState.Campaign.DONE && server.overworld().getGameTime() - c.dispatchTick > 24000L * 10);
        st.setDirty();
    }

    public static void onPlayerJoin(ServerPlayer sp) {
        MinecraftServer server = sp.level().getServer();
        SENT.remove(sp.getUUID());   // WAR2: a fresh client gets the army list again
        SettlementManager mgr = SettlementManager.get(server);
        for (WarState.Campaign c : WarState.get(server).campaigns) {
            if (c.state != WarState.Campaign.MARCHING || c.village) continue;
            Settlement d = mgr.byId(c.target);
            if (d != null && (sp.getUUID().equals(d.owner) || SettlementService.isCoOwner(d, sp.getUUID()))) sp.sendSystemMessage(warning(server, c));
        }
    }

    private static void deny(ServerPlayer p, Component c) {
        p.sendSystemMessage(c.copy().withStyle(ChatFormatting.RED));
    }
}
