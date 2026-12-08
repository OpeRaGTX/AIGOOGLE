package io.github.operagtx.hearthholm.town.lab;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.CraftPlanner;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Wave W1: the research table's screen, its actions and what happens when a research or an assembly is finished. */
public final class Lab {
    private Lab() {}

    public static boolean has(@Nullable Settlement s, LabTech.Tech t) {
        return s != null && s.lab.has(t);
    }

    /** Work ticks the head of the queue needs (before the engineer's work speed). */
    public static int ticksFor(String entry) {
        if (entry.startsWith("c:")) {
            LabTech.Craft c = LabTech.Craft.byId(entry.substring(2));
            return c == LabTech.Craft.PLANE ? Balance.LAB_PLANE_TICKS : Balance.LAB_CRAFT_TICKS;
        }
        return Balance.LAB_RESEARCH_TICKS;
    }

    /** The research table of the settlement's laboratory, nearest to {@code near}. */
    public static @Nullable BlockPos table(Settlement st, BlockPos near) {
        BuildingRecord shop = CraftPlanner.workshop(st, Workshop.LABORATORY);
        if (shop == null) return null;
        BlockPos best = null;
        for (BlockPos p : shop.stations()) if (best == null || p.distSqr(near) < best.distSqr(near)) best = p;
        return best;
    }

    /** First cost line the warehouse cannot cover, or null when everything is there. */
    public static LabTech.@Nullable Cost missing(List<Container> stock, List<LabTech.Cost> costs) {
        for (LabTech.Cost c : costs) if (Storage.count(stock, c.match()) < c.count()) return c;
        return null;
    }

    /** Takes every cost line from the warehouse; false (and nothing taken) when something is short. */
    public static boolean pay(List<Container> stock, List<LabTech.Cost> costs) {
        if (missing(stock, costs) != null) return false;
        for (LabTech.Cost c : costs) {
            int left = c.count();
            while (left > 0) {
                ItemStack part = Storage.take(stock, c.match(), left);
                if (part.isEmpty()) break;
                left -= part.getCount();
            }
        }
        return true;
    }

    /** Called by the engineer's job when the head entry has all its work ticks. */
    public static void finish(ServerLevel level, Settlement st, BlockPos table, @Nullable Component engineer) {
        String head = st.lab.head();
        if (head == null) return;
        long day = SettlementService.day(level.getServer().overworld()) + 1;
        Component who = engineer == null ? Component.translatable("gui.hearthholm.nobody") : engineer;
        if (head.startsWith("t:")) {
            LabTech.Tech t = LabTech.Tech.byId(head.substring(2));
            st.lab.popHead();
            if (t == null) return;
            st.lab.done.add(t.id);
            if (t == LabTech.Tech.BALLISTA_TOWER) st.civic.unlocked.add("ballista_tower");   // W3: the tower plan
            io.github.operagtx.hearthholm.threat.SamuraiWar.onResearch(level, st, t);   // W8: the theft is discovered
            st.addChronicle(new ChronicleEntry(day, ChronicleEntry.KIND_RESEARCH,
                    Component.translatable("chronicle.hearthholm.research", who, t.label()), null));
            SettlementService.notify(level, st, Component.translatable("message.hearthholm.lab_research_done", who, t.label())
                    .withStyle(ChatFormatting.AQUA));
        } else {
            LabTech.Craft c = LabTech.Craft.byId(head.substring(2));
            st.lab.popHead();
            if (c == null) return;
            st.lab.built++;
            ItemStack out = new ItemStack(c.result());
            List<Container> stock = Storage.resolve(level, st.storagePositions());
            ItemStack left = Storage.insert(stock, out);
            if (!left.isEmpty()) {
                ItemEntity drop = new ItemEntity(level, table.getX() + 0.5, table.getY() + 1.1, table.getZ() + 0.5, left);
                drop.setDefaultPickUpDelay();
                level.addFreshEntity(drop);
            }
            SettlementService.notify(level, st, Component.translatable(left.isEmpty() ? "message.hearthholm.lab_built_warehouse"
                    : "message.hearthholm.lab_built_table", who, c.label()).withStyle(ChatFormatting.AQUA));
            if (c == LabTech.Craft.PLANE) st.addChronicle(new ChronicleEntry(day, ChronicleEntry.KIND_RESEARCH,
                    Component.translatable("chronicle.hearthholm.plane_built", who), null));
        }
        level.playSound(null, table, net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP, net.minecraft.sounds.SoundSource.BLOCKS, 0.8f, 1.2f);
        SettlementService.manager(level).setDirty();
    }

    // ---- screen ----

    public static void open(ServerPlayer player, Settlement s, BlockPos table) {
        ServerPlayNetworking.send(player, new Payloads.OpenLab(view(player.level(), s, table)));
    }

    public static Views.LabView view(ServerLevel level, Settlement s, BlockPos table) {
        List<Container> stock = Storage.resolve(level, s.storagePositions());
        List<String> keys = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        java.util.function.Consumer<List<LabTech.Cost>> add = costs -> {
            for (LabTech.Cost c : costs) if (!keys.contains(c.key())) { keys.add(c.key()); counts.add(Storage.count(stock, c.match())); }
        };
        for (LabTech.Tech t : LabTech.Tech.values()) add.accept(t.costs());
        for (LabTech.Craft c : LabTech.Craft.values()) add.accept(c.costs());
        Component engineer = Component.empty();
        boolean hasEngineer = false;
        for (ResidentRecord r : s.residents) if (r.profession.equals(Workshop.LABORATORY.profession())) { engineer = r.profile.name(); hasEngineer = true; break; }
        String head = s.lab.head();
        float frac = head == null ? 0f : Math.min(1f, s.lab.progress / (float) ticksFor(head));
        return new Views.LabView(table, List.copyOf(s.lab.done), List.copyOf(s.lab.queue), frac, s.lab.paid, hasEngineer, engineer, keys, counts);
    }

    public static void handle(ServerPlayer player, Payloads.LabAction a) {
        ServerLevel level = player.level();
        Settlement s = SettlementService.manager(level).at(level.dimension(), a.table());
        if (s == null || player.distanceToSqr(a.table().getX() + 0.5, a.table().getY(), a.table().getZ() + 0.5) > 64) return;
        if (!SettlementService.canManage(player, s)) { SettlementService.say(player, "not_owner", s.ownerName); return; }
        LabState lab = s.lab;
        switch (a.action()) {
            case Payloads.LabAction.RESEARCH -> {
                LabTech.Tech t = LabTech.Tech.byId(a.arg());
                if (t == null || !lab.queueable(t)) return;
                if (lab.queue.size() >= LabState.MAX_QUEUE) { SettlementService.say(player, "lab_queue_full"); return; }
                lab.queue.add("t:" + t.id);
            }
            case Payloads.LabAction.ASSEMBLE -> {
                LabTech.Craft c = LabTech.Craft.byId(a.arg());
                if (c == null || !lab.has(c.needs)) return;
                if (lab.queue.size() >= LabState.MAX_QUEUE) { SettlementService.say(player, "lab_queue_full"); return; }
                lab.queue.add("c:" + c.id);
            }
            case Payloads.LabAction.CANCEL -> cancel(level, s, a.table(), a.index());
            default -> { return; }
        }
        SettlementService.manager(level).setDirty();
        open(player, s, a.table());
    }

    /** Removes a queue entry (and queued research that needed it); a paid head gives its resources back. */
    static void cancel(ServerLevel level, Settlement s, BlockPos table, int index) {
        LabState lab = s.lab;
        if (index < 0 || index >= lab.queue.size()) return;
        String entry = lab.queue.get(index);
        if (index == 0 && lab.paid) {
            List<LabTech.Cost> costs = LabTech.costsOf(entry);
            if (costs != null) refund(level, s, table, costs);
        }
        if (index == 0) lab.popHead(); else lab.queue.remove(index);
        if (entry.startsWith("t:")) {
            boolean changed = true;
            while (changed) {
                changed = false;
                for (int i = lab.queue.size() - 1; i >= 0; i--) {
                    String e = lab.queue.get(i);
                    if (!e.startsWith("t:")) continue;
                    LabTech.Tech t = LabTech.Tech.byId(e.substring(2));
                    if (t != null && !withoutSelf(lab, e).queueable(t)) {
                        if (i == 0 && lab.paid) { List<LabTech.Cost> c = LabTech.costsOf(e); if (c != null) refund(level, s, table, c); lab.popHead(); }
                        else lab.queue.remove(i);
                        changed = true;
                    }
                }
            }
        }
    }

    private static LabState withoutSelf(LabState lab, String entry) {
        LabState copy = new LabState();
        copy.done.addAll(lab.done);
        copy.queue.addAll(lab.queue);
        copy.queue.remove(entry);
        return copy;
    }

    private static void refund(ServerLevel level, Settlement s, BlockPos table, List<LabTech.Cost> costs) {
        List<Container> stock = Storage.resolve(level, s.storagePositions());
        for (LabTech.Cost c : costs) {
            int left = c.count();
            ItemStack proto = c.iconStack();
            while (left > 0) {
                int n = Math.min(left, proto.getMaxStackSize());
                ItemStack rest = Storage.insert(stock, proto.copyWithCount(n));
                if (!rest.isEmpty()) {
                    ItemEntity drop = new ItemEntity(level, table.getX() + 0.5, table.getY() + 1.1, table.getZ() + 0.5, rest);
                    level.addFreshEntity(drop);
                }
                left -= n;
            }
        }
    }
}
