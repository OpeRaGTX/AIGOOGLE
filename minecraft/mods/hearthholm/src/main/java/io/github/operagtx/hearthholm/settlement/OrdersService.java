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

/** Wave S1 (pure move out of SettlementService): workshops, the order board and the tavern keg (opening the screens, building their views, handling the C2S order actions). SettlementService keeps the public methods as delegates. */
public final class OrdersService {
    private OrdersService() {}

    public static void onWorkshopPlaced(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player) {
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null) {
            if (player != null) say(player, "outside");
            return;
        }
        if (!s.workshops.contains(pos)) s.workshops.add(pos.immutable());
        for (Component c : s.rescan(level)) SettlementService.notify(level, s, c);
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
        if (kind == Workshop.LABORATORY) {   // wave W1: the research table opens the lab screen
            io.github.operagtx.hearthholm.town.lab.Lab.open(player, s, pos);
            return;
        }
        if (kind == Workshop.THEATRE) {   // wave B2: seats, the next play, what is missing
            io.github.operagtx.hearthholm.town.theatre.TheatreShow.describe(player, s);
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
            for (Component c : s.rescan(level)) SettlementService.notify(level, s, c);
            manager(level).setDirty();
        }
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenOrders(ordersView(level, s, pos)));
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
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenOrders(ordersView(level, s, a.board())));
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

    public static void openTavern(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        Settlement s = manager(level).at(level.dimension(), pos);
        if (s == null) { say(player, "outside"); return; }
        if (!canManage(player, s)) { say(player, "not_owner", s.ownerName); return; }
        if (level.getGameTime() - s.lastScan > 100) {
            for (Component c : s.rescan(level)) SettlementService.notify(level, s, c);
            manager(level).setDirty();
        }
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenTavern(tavernView(level, s, pos)));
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
        io.github.operagtx.hearthholm.network.Net.send(player, new Payloads.OpenTavern(tavernView(level, s, a.keg())));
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
}
