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

/** Wave S1 (pure move out of SettlementService): the Construction Hammer menu, the build queue (enqueue / pause / remove, C2S handlers, sync) and finishing a construction. SettlementService keeps the public methods as delegates. */
public final class ConstructionService {
    private ConstructionService() {}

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
                    Math.min(p.progress, total), total, p.active, worker, status, stock, p.council));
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
                    else if (p.council && p.startAt > 0L) io.github.operagtx.hearthholm.town.council.CouncilBuild.onQueueStarted(level, s, p);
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
                    if (p.council) io.github.operagtx.hearthholm.town.council.CouncilBuild.onQueueRemoved(level, s, p);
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
        io.github.operagtx.hearthholm.entity.ai.spare.RepairBuildings.recordFinished(s, bp.id(), pos, proj.facing);
        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 0.9f);
        level.sendParticles(ParticleTypes.HAPPY_VILLAGER, pos.getX() + 0.5, pos.getY() + 1, pos.getZ() + 0.5, 25, 2, 1, 2, 0.1);
        io.github.operagtx.hearthholm.town.Fx.sparks(level, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 30, 2);
        s.addRenown(20);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.construction_done", builder.getName(), bp.label()).withStyle(ChatFormatting.GREEN));
        for (Component c : s.rescan(level)) SettlementService.notify(level, s, c);
        manager(level).setDirty();
        syncBuildQueue(level, s);
    }

    public static void syncBuildQueue(ServerLevel level, Settlement s) {
        List<Payloads.QueuedGhost> ghosts = new ArrayList<>();
        for (var p : s.buildQueue) {
            ghosts.add(new Payloads.QueuedGhost(p.blueprintId, p.origin, p.facing.get2DDataValue(), p.active, p.council));
        }
        Payloads.BuildQueueSync pkt = new Payloads.BuildQueueSync(ghosts);
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level().dimension().equals(level.dimension())) {
                ServerPlayNetworking.send(sp, pkt);
            }
        }
    }

    static Component itemNames(List<Item> items) {
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        int n = 0;
        for (Item it : items) {
            if (n++ >= 8) { out.append(Component.literal(", ...")); break; }
            out.append(n == 1 ? Component.empty() : Component.literal(", ")).append(new ItemStack(it).getHoverName());
        }
        return out;
    }

    /** Wave S1: "plan X needs tier Y", or "plan X opens only with a plan scroll" for the scroll-only plans. */
    static Component blueprintLockedMessage(@Nullable Blueprint bp) {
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
            io.github.operagtx.hearthholm.entity.ai.spare.RepairBuildings.recordFinished(s, bp.id(), pos, w.facing());
            io.github.operagtx.hearthholm.town.cosy.PenFarm.onFinished(level, s, bp, pos, w.facing());   // wave U1
            s.addRenown(20);
            SettlementService.notify(level, s, Component.translatable("message.hearthholm.construction_done", builder.getName(), bp.label()).withStyle(ChatFormatting.GREEN));
            for (Component c : s.rescan(level)) SettlementService.notify(level, s, c);
            manager(level).setDirty();
        }
    }
}
