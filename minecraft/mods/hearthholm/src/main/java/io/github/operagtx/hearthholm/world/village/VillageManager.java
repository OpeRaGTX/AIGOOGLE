package io.github.operagtx.hearthholm.world.village;

import com.mojang.brigadier.CommandDispatcher;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.BubbleLines;
import io.github.operagtx.hearthholm.world.fort.FortStorage;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** Wave G3: coordinator for regional village generation, resident spawning, elder UI, calls for help, and Town Hall Overview. */
public final class VillageManager {
    private static final Set<Long> PENDING_QUEUE = new LinkedHashSet<>();
    /** Long.MIN_VALUE = nothing built yet this session (never subtract it: now - MIN_VALUE overflows and blocked every build). */
    private static long lastBuildTick = Long.MIN_VALUE;

    private VillageManager() {}

    public static void init() {
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> VillagePlacer.onChunkLoad(level, chunk, PENDING_QUEUE));
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, env) -> registerCommands(dispatcher));
    }

    public static void reset() {
        PENDING_QUEUE.clear();
        lastBuildTick = Long.MIN_VALUE;
        VillagePlacer.reset();
    }

    private static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("hearthholm")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("villages").executes(ctx -> listVillages(ctx.getSource()))));
    }

    private static int listVillages(CommandSourceStack src) {
        NeighbourState state = NeighbourState.get(src.getServer());
        int shown = 0;
        for (VillageData v : state.all()) {
            if (v.isDropped()) continue;
            shown++;
            if (shown > 25) continue;
            String status = v.isRuins() ? "RUINS" : v.isRaidActive() ? "UNDER_ATTACK" : v.isBuilt() ? "BUILT" : "PENDING";
            src.sendSuccess(() -> Component.literal("- " + v.displayName().getString() + " (" + v.kind.id() + ") ["
                    + status + "] at " + v.center.getX() + ", " + v.center.getY() + ", " + v.center.getZ()), false);
        }
        final int total = shown;
        src.sendSuccess(() -> Component.literal("Total active/pending villages: " + total), false);
        return shown;
    }

    /** Once-per-second tick called from {@code SettlementEvents}. */
    public static void tick(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;
        NeighbourState state = NeighbourState.get(server);
        long now = overworld.getGameTime();

        if (!PENDING_QUEUE.isEmpty() && (lastBuildTick == Long.MIN_VALUE || now < lastBuildTick || now - lastBuildTick >= Balance.VILLAGE_BUILD_INTERVAL_TICKS)) {
            Iterator<Long> it = PENDING_QUEUE.iterator();
            while (it.hasNext()) {
                long key = it.next();
                VillageData v = state.byRegion(key);
                if (v == null || v.isBuilt() || v.isDropped()) {
                    it.remove();
                    continue;
                }
                if (VillagePlacer.tryBuildPending(overworld, v, state)) {
                    it.remove();
                    lastBuildTick = now;
                    break;
                }
                if (v.isDropped()) {
                    it.remove();
                }
            }
        }

        long day = SettlementService.day(overworld);
        for (VillageData v : List.copyOf(state.all())) {
            if (!v.isBuilt() || v.isDropped()) continue;

            if (!v.isResidentsSpawned() && !v.isRuins() && isPlayerNear(overworld, v.center, Balance.VILLAGE_SPAWN_RADIUS)) {
                VillageResidents.spawnResidents(overworld, v, state);
            }
            VillageAid.tickFireDecorCleanup(overworld, v, state);
            if (v.isRuins()) continue;

            VillageRequests.tickRequestExpiry(overworld, v, state);
            VillageFeasts.tick(overworld, v, day, state);
            if (v.isRaidActive()) {
                VillageAid.tickVillageRaid(overworld, v, state);
            } else {
                maybeStartPeriodicCallForHelp(overworld, v, day, state);
            }
        }
    }

    private static void maybeStartPeriodicCallForHelp(ServerLevel level, VillageData v, long day, NeighbourState state) {
        if (v.raid.nextRaidDay < 0) {
            int span = Math.max(1, Balance.VILLAGE_RAID_MAX_DAYS - Balance.VILLAGE_RAID_MIN_DAYS + 1);
            v.raid.nextRaidDay = day + Balance.VILLAGE_RAID_MIN_DAYS + level.getRandom().nextInt(span);
            state.setDirty();
            return;
        }
        boolean fortNear = FortStorage.get(level.getServer()).nearestThreatFort(v.center, Balance.VILLAGE_FORT_PRESSURE_RADIUS) != null;
        long triggerDay = fortNear ? Math.max(0, v.raid.nextRaidDay - 3) : v.raid.nextRaidDay;
        if (day < triggerDay) return;

        Settlement target = nearestNeighbourSettlement(level, v.center);
        if (target == null || target.residents.isEmpty()) return;
        // G3 review: the messenger only runs while someone who manages the town is at home; otherwise the plea would
        // never be heard (the messenger's chunk does not tick) and the village would fall without a word. Wait instead.
        if (!managerAtHome(level, target)) return;
        VillageAid.triggerCallForHelp(level, v, target, state);
    }

    /** Handles right-clicking any foreign village NPC (elder, messenger, resident, or allied fighter). */
    public static void onInteract(ServerPlayer player, SettlerEntity e) {
        ServerLevel level = player.level();
        if (VillageResidents.isMessenger(e)) {
            VillageAid.openMessengerDialog(player, e);
            return;
        }
        UUID vid = VillageResidents.villageIdOf(e);
        if (vid == null) return;
        NeighbourState state = NeighbourState.get(level.getServer());
        VillageData v = state.byId(vid);
        if (v == null) return;

        if (VillageResidents.isGuest(e)) {
            showSimpleBubble(e, "village_ambient", v.displayName().getString());
            return;
        }
        if (VillageResidents.isAlly(e)) {
            showSimpleBubble(e, "village_ally_arrive", v.displayName().getString());
            return;
        }
        if (VillageResidents.isElder(e) || e.getUUID().equals(v.elderId)) {
            Settlement s = managedSettlementNear(level, player, v.center);
            ServerPlayNetworking.send(player, new Payloads.OpenVillageElder(buildElderView(player, level, v, e, s, state)));
            return;
        }
        Settlement s = managedSettlementNear(level, player, v.center);
        int rel = s != null ? v.relation(s.id) : Balance.VILLAGE_RELATION_START;
        String pool = rel < 0 ? "village_cold" : "village_ambient";
        showSimpleBubble(e, pool, v.displayName().getString());
    }

    public static void handleElderAction(ServerPlayer player, Payloads.VillageElderAction a) {
        ServerLevel level = player.level();
        if (!(level.getEntity(a.entityId()) instanceof SettlerEntity elder) || !elder.isAlive()) return;
        if (player.distanceToSqr(elder) > 16.0 * 16.0) return;
        UUID vid = VillageResidents.villageIdOf(elder);
        if (vid == null) return;
        NeighbourState state = NeighbourState.get(level.getServer());
        VillageData v = state.byId(vid);
        if (v == null) return;
        if (!VillageResidents.isElder(elder) && !elder.getUUID().equals(v.elderId)) return;   // G3 review: only the elder trades

        Settlement s = managedSettlementNear(level, player, v.center);
        switch (a.action()) {
            case Payloads.VillageElderAction.TRADE -> VillageTrade.executeTrade(player, level, v, s, a.arg(), state);
            case Payloads.VillageElderAction.FULFILL_REQUEST -> VillageRequests.fulfill(player, level, v, s, state);
            case Payloads.VillageElderAction.HIRE_SPECIALIST -> VillageExchange.recruitForMarks(player, level, v, s, state);
            case Payloads.VillageElderAction.SWAP_RESIDENT -> VillageExchange.swapResident(player, level, v, s, a.residentId(), state);
            case Payloads.VillageElderAction.SEND_RESIDENT -> VillageExchange.sendResident(player, level, v, s, a.residentId(), state);
            case Payloads.VillageElderAction.FORM_ALLIANCE -> VillageAlliance.formAlliance(player, level, v, s, state);
            default -> {}
        }

        // Refresh elder UI after every action
        ServerPlayNetworking.send(player, new Payloads.OpenVillageElder(buildElderView(player, level, v, elder, s, state)));
    }

    public static Views.VillageElder buildElderView(ServerPlayer player, ServerLevel level, VillageData v,
                                                     SettlerEntity elder, @Nullable Settlement s, NeighbourState state) {
        VillageRequests.ensureActiveRequest(level, v, state);
        List<Views.VillageOffer> offers = new ArrayList<>();
        for (VillageTrade.TradeLine line : VillageTrade.offersFor(level, v, s, state)) {
            offers.add(new Views.VillageOffer(line.index(), line.buyFromVillage(), line.stack(),
                    line.marks(), line.stockLeft(), line.maxStock()));
        }

        ItemStack reqStack = VillageRequests.requestStack(v);
        int reqHave = reqStack.isEmpty() ? 0 : VillageTrade.countPlainItem(player.getInventory(), reqStack.getItem());
        int reqDaysLeft = reqStack.isEmpty() ? 0 : (int) Math.max(0L, v.extra.reqDeadlineDay - SettlementService.day(level));

        List<Views.VillageResidentOption> myResidents = new ArrayList<>();
        if (s != null) {
            for (ResidentRecord rr : s.residents) {
                if (VillageExchange.validateMovableResident(s, rr.uuid) == null) continue;
                myResidents.add(new Views.VillageResidentOption(rr.uuid, rr.profile.name(), rr.profession, rr.level));
            }
        }

        int rel = s != null ? v.relation(s.id) : Balance.VILLAGE_RELATION_START;
        boolean ally = s != null && v.isAlly(s.id);
        int playerMarks = VillageTrade.countPlainItem(player.getInventory(), ModItems.HEARTH_MARK);
        boolean tradeBlocked = VillageTrade.isTradeBlocked(v, s);
        boolean canEx = VillageExchange.canExchange(level, v, s);
        boolean seasonUsed = v.extra.exchangeSeasonKey == VillageExchange.currentSeasonKey(level);

        return new Views.VillageElder(
                elder.getId(), elder.getName(), elder.lookBits(),
                v.displayName(), v.kind.label(),
                rel, ally, v.isRuins(), s != null,
                s == null ? Component.empty() : s.displayName(),
                playerMarks, tradeBlocked, offers,
                reqStack, reqHave, Math.max(0, v.extra.reqMarks), v.extra.reqScroll, reqDaysLeft,
                VillageExchange.specialistProfessionFor(v.kind).id(),
                canEx, seasonUsed, Balance.VILLAGE_EXCHANGE_MARKS, Balance.VILLAGE_ALLIANCE_GIFT_MARKS,
                myResidents
        );
    }

    /** Formats up to 3 nearest neighbour villages within 1200 blocks for Town Hall Overview. */
    public static Component overviewSummary(ServerLevel level, Settlement s) {
        if (!level.dimension().equals(Level.OVERWORLD)) {
            return Component.translatable("gui.hearthholm.neighbours_none");
        }
        NeighbourState state = NeighbourState.get(level.getServer());
        List<VillageData> list = state.neighboursOf(s.center, Balance.VILLAGE_NEIGHBOUR_RADIUS);
        if (list.isEmpty()) {
            return Component.translatable("gui.hearthholm.neighbours_none");
        }
        MutableComponent combined = Component.empty();
        int shown = Math.min(3, list.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) combined.append(Component.literal(", "));
            VillageData v = list.get(i);
            if (v.isAlly(s.id)) {
                combined.append(Component.translatable("gui.hearthholm.neighbour_ally", v.displayName()));
            } else {
                combined.append(Component.translatable("gui.hearthholm.neighbour_rel", v.displayName(), v.relation(s.id)));
            }
        }
        int extra = list.size() - shown;
        if (extra > 0) {
            return Component.translatable("gui.hearthholm.neighbours_more", combined, extra);
        }
        return combined;
    }

    public static void syncJoinWaypoint(ServerPlayer sp) {
        NeighbourState state = NeighbourState.get(sp.level().getServer());
        VillageAid.syncJoinWaypoint(sp, state);
        VillageFeasts.syncJoinWaypoint(sp, state);
    }

    public static @Nullable Settlement managedSettlementNear(ServerLevel level, ServerPlayer player, BlockPos pos) {
        Settlement best = null;
        double bestDist = Double.MAX_VALUE;
        for (Settlement s : SettlementManager.get(level.getServer()).all()) {
            if (!s.dimension.equals(level.dimension()) || !SettlementService.canManage(player, s)) continue;
            double d = NeighbourState.horizDistSq(s.center, pos);
            if (d < bestDist) {
                bestDist = d;
                best = s;
            }
        }
        return best;
    }

    private static @Nullable Settlement nearestNeighbourSettlement(ServerLevel level, BlockPos pos) {
        return SettlementService.manager(level).near(level.dimension(), pos, Balance.VILLAGE_NEIGHBOUR_RADIUS);
    }

    private static boolean managerAtHome(ServerLevel level, Settlement s) {
        if (!s.dimension.equals(level.dimension()) || !level.isLoaded(s.center)) return false;
        double r = s.radius() + 64.0;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level() == level && SettlementService.canManage(sp, s)
                    && NeighbourState.horizDistSq(sp.blockPosition(), s.center) <= r * r) return true;
        }
        return false;
    }

        private static boolean isPlayerNear(ServerLevel level, BlockPos pos, int radius) {
        double rSq = (double) radius * radius;
        for (ServerPlayer sp : level.getServer().getPlayerList().getPlayers()) {
            if (sp.level() == level && sp.blockPosition().distSqr(pos) <= rSq) return true;
        }
        return false;
    }

    private static void showSimpleBubble(SettlerEntity s, String pool, String villageName) {
        int idx = BubbleLines.pickIndex(pool, s.getRandom(), -1);
        if (idx >= 0) {
            Component line = BubbleLines.line(pool, idx, villageName, "");
            if (line != null) s.showBubble(line, 100);
        }
    }
}
