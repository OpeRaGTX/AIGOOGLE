package io.github.operagtx.hearthholm.town.war;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.operagtx.hearthholm.block.WarTableBlock;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Net;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.diplomacy.Diplomacy;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Wave WAR1: the server side of the war table screen and of the "Chronicle of Towns" ledger. Views travel as one
 * compound tag ({@link Payloads.WarView}); actions come back as {@link Payloads.WarAction}.
 */
public final class WarTable {
    private WarTable() {}

    public static void open(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        if (!(level.getBlockState(pos).getBlock() instanceof WarTableBlock)) return;
        if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 12 * 12) return;
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null) { SettlementService.say(player, "war_table_outside"); return; }
        if (!SettlementService.canManage(player, s)) { SettlementService.say(player, "not_owner", s.ownerName); return; }
        Net.send(player, new Payloads.WarView(tableView(level, s, pos)));
    }

    public static CompoundTag tableView(ServerLevel level, Settlement s, BlockPos pos) {
        MinecraftServer server = level.getServer();
        long day = War.day(server);
        long now = level.getGameTime();
        WarState st = WarState.get(server);
        CompoundTag t = new CompoundTag();
        t.putString("mode", "table");
        t.putLong("pos", pos.asLong());
        comp(t, "town", s.displayName());
        t.putInt("honor", War.honor(server, s.id));
        WarState.Town me = st.towns.get(s.id);
        t.putInt("traitor", me != null && me.traitorUntil >= day ? (int) Math.max(1, me.traitorUntil - day) : 0);
        t.putInt("places", War.barracksPlaces(s));
        t.putInt("food", War.foodAvailable(level, s));
        t.putInt("food_per", War.FOOD_PER_SOLDIER);
        t.putInt("marks", War.marksAvailable(level, s));
        t.putInt("carts", io.github.operagtx.hearthholm.settlement.Storage.count(io.github.operagtx.hearthholm.settlement.Storage.resolve(level, s.storagePositions()),
                x -> x.is(io.github.operagtx.hearthholm.registry.ModItems.WAR_CART)));   // WAR3
        ListTag sol = new ListTag();
        for (SettlerEntity e : War.soldiers(level, s)) {
            CompoundTag c = new CompoundTag();
            c.putString("id", e.getUUID().toString());
            comp(c, "name", e.profile().name());
            c.putString("prof", e.professionId().toString());
            c.putInt("look", e.profile().appearance());
            c.putInt("lvl", e.effectiveLevel(e.professionId()));
            c.putInt("hp", Math.round(e.getHealth()));
            c.putInt("max", Math.round(e.getMaxHealth()));
            c.putDouble("spd", e.getAttributeBaseValue(Attributes.MOVEMENT_SPEED));
            sol.add(c);
        }
        t.put("soldiers", sol);
        ListTag tg = new ListTag();
        for (War.Target x : War.targets(server, s)) {
            CompoundTag c = target(server, s, x, day);
            String block = War.blockReason(server, s, x.id(), x.village());
            c.putString("block", block == null ? "" : block);
            c.putBoolean("betray", War.isBetrayal(server, s, x.id(), x.village()));
            c.putBoolean("weak", x.residents() * 2 <= s.residents.size());
            c.putInt("rel", War.relation(server, s.id, x.id()));
            c.putInt("diplo", x.village() ? 0 : Diplomacy.level(server, s.id, x.id()));
            c.putInt("dist", (int) Math.sqrt(s.center.distSqr(x.pos())));
            tg.add(c);
            if (tg.size() >= 64) break;
        }
        t.put("targets", tg);
        ListTag in = new ListTag(), out = new ListTag();
        for (WarState.Campaign c : st.campaigns) {
            if (!c.active()) continue;
            if (c.target.equals(s.id)) in.add(campaign(c, now));
            if (c.attacker.equals(s.id)) out.add(campaign(c, now));
        }
        t.put("incoming", in);
        t.put("outgoing", out);
        return t;
    }

    private static CompoundTag target(MinecraftServer server, Settlement from, War.Target x, long day) {
        CompoundTag c = new CompoundTag();
        c.putString("id", x.id().toString());
        c.putBoolean("vil", x.village());
        comp(c, "name", x.name());
        c.putString("owner", x.owner());
        c.putInt("x", x.pos().getX());
        c.putInt("y", x.pos().getY());
        c.putInt("z", x.pos().getZ());
        c.putInt("res", x.residents());
        c.putInt("tier", x.tier());
        WarState.Town w = WarState.get(server).towns.get(x.id());
        c.putInt("honor", x.village() ? -1 : War.honor(server, x.id()));
        c.putBoolean("traitor", w != null && w.traitorUntil >= day);
        c.putInt("shield", w != null && w.shieldUntil >= day ? (int) Math.max(1, w.shieldUntil - day) : 0);
        if (!x.village()) {
            Settlement d = SettlementManager.get(server).byId(x.id());
            long age = d == null ? 99 : day - War.foundedDay(d, day);
            c.putInt("newbie", age < War.NEWBIE_DAYS ? (int) (War.NEWBIE_DAYS - age) : 0);
            if (w != null) { c.putInt("rw", w.raidsWon); c.putInt("dw", w.defencesWon); }
        }
        return c;
    }

    private static CompoundTag campaign(WarState.Campaign c, long now) {
        CompoundTag x = new CompoundTag();
        x.putString("id", c.id.toString());
        x.putString("att", c.attackerName);
        x.putString("tgt", c.targetName);
        x.putInt("n", c.soldiers.size());
        x.putBoolean("cart", c.cart);
        x.putInt("trib", c.tribute);
        x.putInt("truce", c.truceDays);
        x.putInt("state", c.state);
        x.putInt("eta", (int) Math.max(0, (c.etaTick - now) / 20));
        return x;
    }

    /** The ledger: every town of the server with its hall, honor, people, tier and marks, then the NPC villages. */
    public static CompoundTag ledgerView(MinecraftServer server, ServerPlayer viewer) {
        long day = War.day(server);
        CompoundTag t = new CompoundTag();
        t.putString("mode", "ledger");
        ListTag rows = new ListTag();
        Settlement mine = null;
        for (Settlement s : SettlementManager.get(server).all()) if (s.owner.equals(viewer.getUUID())) { mine = s; break; }
        List<War.Target> all = new ArrayList<>();
        for (Settlement s : SettlementManager.get(server).all())
            all.add(new War.Target(s.id, false, s.displayName(), s.center, s.residents.size(), s.tier().index(), s.ownerName));
        all.sort((a, b) -> Integer.compare(War.honor(server, b.id()), War.honor(server, a.id())));
        for (io.github.operagtx.hearthholm.world.village.VillageData v : io.github.operagtx.hearthholm.world.village.NeighbourState.get(server).all()) {
            War.Target vt = War.target(server, v.id, true);
            if (vt != null) all.add(vt);
        }
        for (War.Target x : all) {
            CompoundTag c = target(server, null, x, day);
            var town = SettlementManager.get(server).byId(x.id());
            if (town != null) {
                var season = io.github.operagtx.hearthholm.town.kingdom.KingdomSeason.get(server);
                c.putLong("season", season.score(server,town).points());
                c.putInt("titles", season.titles(x.id()));
            }
            c.putBoolean("mine", mine != null && mine.id.equals(x.id()));
            if (mine != null && !mine.id.equals(x.id())) c.putInt("rel", War.relation(server, mine.id, x.id()));
            rows.add(c);
            if (rows.size() >= 200) break;
        }
        t.put("rows", rows);
        return t;
    }

    public static void openLedger(ServerPlayer player) {
        Net.send(player, new Payloads.WarView(ledgerView(player.level().getServer(), player)));
    }

    // ---- actions -----------------------------------------------------------------------------------------------

    public static void handle(ServerPlayer player, CompoundTag a) {
        ServerLevel level = player.level();
        String act = a.getStringOr("act", "");
        if (act.equals("ledger")) { openLedger(player); return; }
        if (act.equals("pay")) {
            UUID id = WarState.uuid(a.getStringOr("id", ""));
            if (id != null) War.payTribute(player, id);
        }
        BlockPos pos = BlockPos.of(a.getLongOr("pos", 0));
        if (!(level.getBlockState(pos).getBlock() instanceof WarTableBlock)) return;
        if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 12 * 12) return;
        Settlement s = SettlementService.manager(level).at(level.dimension(), pos);
        if (s == null || !SettlementService.canManage(player, s)) return;
        if (act.equals("recall")) {
            UUID id = WarState.uuid(a.getStringOr("id", ""));
            if (id != null) War.recall(player, id);
        }
        if (act.equals("dispatch")) {
            UUID target = WarState.uuid(a.getStringOr("target", ""));
            if (target == null) return;
            List<UUID> ids = new ArrayList<>();
            for (Tag e : a.getListOrEmpty("soldiers")) if (e instanceof CompoundTag c) { UUID u = WarState.uuid(c.getStringOr("u", "")); if (u != null) ids.add(u); }
            War.dispatch(player, s, target, a.getBooleanOr("vil", false), ids, a.getBooleanOr("cart", false), a.getIntOr("tribute", 0), a.getIntOr("truce", War.TRUCE_MIN));
        }
        Net.send(player, new Payloads.WarView(tableView(level, s, pos)));
    }

    public static void registerCommands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("hhwar")
                .then(Commands.literal("pay").then(Commands.argument("id", StringArgumentType.word()).executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    UUID id = WarState.uuid(StringArgumentType.getString(ctx, "id"));
                    return id != null && War.payTribute(p, id) ? 1 : 0;
                })))
                .then(Commands.literal("recall").then(Commands.argument("id", StringArgumentType.word()).executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    UUID id = WarState.uuid(StringArgumentType.getString(ctx, "id"));
                    return id != null && War.recall(p, id) ? 1 : 0;
                })))
                .then(Commands.literal("ledger").executes(ctx -> { openLedger(ctx.getSource().getPlayerOrException()); return 1; })));
    }

    static void comp(CompoundTag t, String key, Component c) {
        t.store(key, ComponentSerialization.CODEC, NbtOps.INSTANCE, c);
    }
}
