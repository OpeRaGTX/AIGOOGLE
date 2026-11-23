package io.github.operagtx.hearthholm.social;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Traits;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.Fx;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side lifecycle for personal settler requests ("!" above a resident):
 * occasional small, heartfelt favors tailored to the settler's profession.
 * Helping grants the resident the permanent "Devoted" trait, +1 to a fitting stat,
 * bonus XP, a lasting warm thought, and a small thank-you gift for the player.
 */
public final class PersonalRequests {
    private static final Map<UUID, Long> NEXT_CHECK = new ConcurrentHashMap<>();

    private PersonalRequests() {}

    // ---- Settlement & Entity Ticking ------------------------------------------------------------

    /** Called once per second from {@link io.github.operagtx.hearthholm.settlement.SettlementEvents}. */
    public static void tickSettlement(ServerLevel level, Settlement s) {
        if (s.residents.isEmpty()) return;
        long now = level.getGameTime();

        // 1. Tick all loaded residents with an active personal request
        int activeCount = 0;
        for (ResidentRecord r : s.residents) {
            Entity ent = level.getEntity(r.uuid);
            if (ent instanceof SettlerEntity se && se.isAlive()) {
                if (se.hasPersonalRequest()) {
                    tickSettler(level, s, se, now);
                }
                if (se.hasPersonalRequest()) activeCount++;
            } else if (r.hasRequest) {
                activeCount++;
            }
        }

        // 2. Periodically offer a new personal request to a non-devoted resident (never during emergencies)
        if (s.alarm || s.rift.open() || activeCount >= Balance.PERSONAL_REQUEST_MAX_ACTIVE) return;
        long nextAt = NEXT_CHECK.getOrDefault(s.id, -1L);
        if (nextAt < 0) {
            // First check shortly after settlement load so players experience personal requests naturally
            NEXT_CHECK.put(s.id, now + Math.min(2400, Balance.PERSONAL_REQUEST_INTERVAL_TICKS));
            return;
        }
        if (now < nextAt) return;
        NEXT_CHECK.put(s.id, now + Balance.PERSONAL_REQUEST_INTERVAL_TICKS);

        // Only spawn when daytime / waking hours and at least one manager is online
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (tod >= 12400 && tod < 23200) return;
        if (SettlementService.onlineManagers(level, s).isEmpty()) return;
        if (level.getRandom().nextFloat() > 0.65f) return;

        trySpawnOne(level, s);
    }

    private static void tickSettler(ServerLevel level, Settlement s, SettlerEntity e, long now) {
        PersonalRequest req = e.personalRequest();
        if (req == null) return;
        PersonalRequestCatalog.Spec spec = PersonalRequestCatalog.byId(req.id());
        if (spec == null) {
            e.clearPersonalRequest(0);
            return;
        }

        // Expire unaccepted offers after PERSONAL_REQUEST_EXPIRE_TICKS so requests rotate freshly
        if (req.state() == PersonalRequest.STATE_OFFERED && req.expiresTick() > 0 && now >= req.expiresTick()) {
            e.clearPersonalRequest(now + Balance.PERSONAL_REQUEST_COOLDOWN_TICKS / 2);
            return;
        }

        // Check block-placement objectives automatically once per second
        if (spec.kind() == PersonalRequestCatalog.KIND_PLACE_BLOCK) {
            BlockPos anchor = req.anchorPos().equals(BlockPos.ZERO) ? resolveAnchor(s, e, spec) : req.anchorPos();
            boolean present = hasMatchingBlockNear(level, anchor, spec, Balance.PERSONAL_REQUEST_BLOCK_RADIUS);
            if (present && req.state() != PersonalRequest.STATE_READY) {
                boolean wasAccepted = req.state() == PersonalRequest.STATE_ACCEPTED;
                e.setPersonalRequest(req.withAnchor(anchor).withState(PersonalRequest.STATE_READY));
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, e.getX(), e.getY() + 2.0, e.getZ(), 8, 0.35, 0.3, 0.35, 0.05);
                level.playSound(null, e.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.7f, 1.25f);
                e.showBubble(Component.translatable("request.hearthholm.block_ready_bubble").withStyle(ChatFormatting.GREEN), 130);
                if (wasAccepted) {
                    SettlementService.notify(level, s, Component.translatable("message.hearthholm.personal_request_ready",
                            e.getName()).withStyle(ChatFormatting.GREEN));
                }
                SettlementService.manager(level).setDirty();
            } else if (!present && req.state() == PersonalRequest.STATE_READY) {
                e.setPersonalRequest(req.withState(PersonalRequest.STATE_ACCEPTED));
            }
        }

        // Subtle warm golden shimmer when a player is nearby (never while sleeping)
        if (!e.isSleeping() && (now / 20 + e.getId()) % 4 == 0 && level.getNearestPlayer(e, 24) != null) {
            if (req.isReady()) {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, e.getX(), e.getY() + 2.3, e.getZ(), 1, 0.2, 0.1, 0.2, 0.01);
            } else {
                Fx.sparks(level, e.getX(), e.getY() + 2.35, e.getZ(), 1, 0.18);
            }
        }
    }

    /** Picks one eligible non-devoted resident in the settlement and assigns a fitting personal request. */
    public static @Nullable SettlerEntity trySpawnOne(ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        int active = 0;
        List<SettlerEntity> eligible = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            Entity ent = level.getEntity(r.uuid);
            if (ent instanceof SettlerEntity se && se.isAlive()) {
                if (se.hasPersonalRequest()) {
                    active++;
                    continue;
                }
                if (se.hasTrait("devoted") || !se.hasArrived() || se.isLeaving() || se.isSleeping() || se.inParty()) continue;
                if (now < se.nextPersonalRequestTick()) continue;
                eligible.add(se);
            } else if (r.hasRequest) {
                active++;
            }
        }
        if (active >= Balance.PERSONAL_REQUEST_MAX_ACTIVE || eligible.isEmpty()) return null;

        RandomSource rnd = level.getRandom();
        Collections.shuffle(eligible, new Random(rnd.nextLong()));
        for (SettlerEntity candidate : eligible) {
            if (assignRandomFor(level, s, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** Assigns a suitable profession-tailored (or universal fallback) personal request to {@code e}. */
    public static boolean assignRandomFor(ServerLevel level, Settlement s, SettlerEntity e) {
        List<PersonalRequestCatalog.Spec> all = PersonalRequestCatalog.candidatesFor(e.professionId());
        List<PersonalRequestCatalog.Spec> specific = new ArrayList<>();
        List<PersonalRequestCatalog.Spec> universal = new ArrayList<>();
        for (var sp : all) {
            if (sp.isUniversal()) universal.add(sp);
            else specific.add(sp);
        }
        Random rnd = new Random(level.getRandom().nextLong());
        Collections.shuffle(specific, rnd);
        Collections.shuffle(universal, rnd);

        List<PersonalRequestCatalog.Spec> ordered = new ArrayList<>(specific.size() + universal.size());
        ordered.addAll(specific);
        ordered.addAll(universal);

        for (PersonalRequestCatalog.Spec spec : ordered) {
            BlockPos anchor = resolveAnchor(s, e, spec);
            if (spec.kind() == PersonalRequestCatalog.KIND_PLACE_BLOCK) {
                if (spec.anchorKind() == PersonalRequestCatalog.AnchorKind.HOME_BED && e.bed() == null) continue;
                // Don't ask the player to place a banner/lantern if one is ALREADY placed right there!
                if (hasMatchingBlockNear(level, anchor, spec, Balance.PERSONAL_REQUEST_BLOCK_RADIUS)) continue;
            }
            assignSpec(level, s, e, spec, anchor);
            return true;
        }
        return false;
    }

    /** Directly assigns a specific personal request id (or random if {@code forceId} is null) to a settler. */
    public static boolean assign(ServerLevel level, Settlement s, SettlerEntity e, @Nullable String forceId) {
        if (forceId == null || forceId.isEmpty()) {
            return assignRandomFor(level, s, e);
        }
        PersonalRequestCatalog.Spec spec = PersonalRequestCatalog.byId(forceId);
        if (spec == null) return false;
        BlockPos anchor = resolveAnchor(s, e, spec);
        assignSpec(level, s, e, spec, anchor);
        return true;
    }

    private static void assignSpec(ServerLevel level, Settlement s, SettlerEntity e, PersonalRequestCatalog.Spec spec, BlockPos anchor) {
        long now = level.getGameTime();
        PersonalRequest req = new PersonalRequest(
                spec.id(),
                PersonalRequest.STATE_OFFERED,
                anchor.immutable(),
                now,
                now + Balance.PERSONAL_REQUEST_EXPIRE_TICKS
        );
        e.setPersonalRequest(req);
        e.showBubble(spec.bubbleHint().copy().withStyle(ChatFormatting.GOLD), 110);
        Fx.sparks(level, e.getX(), e.getY() + 2.2, e.getZ(), 8, 0.35);
        level.playSound(null, e.blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.NEUTRAL, 0.7f, 1.3f);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.personal_request_new",
                e.profession().label(), e.getName()).withStyle(ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
    }

    // ---- Anchor & Block Detection ---------------------------------------------------------------

    public static BlockPos resolveAnchor(Settlement s, SettlerEntity e, PersonalRequestCatalog.Spec spec) {
        if (spec.anchorKind() == PersonalRequestCatalog.AnchorKind.HOME_BED && e.bed() != null) {
            return e.bed().immutable();
        }
        if (spec.anchorKind() == PersonalRequestCatalog.AnchorKind.WORK_SITE) {
            Identifier siteType = PersonalRequestCatalog.resolveSiteType(spec, e.professionId());
            if (siteType != null) {
                BlockPos best = null;
                double bestDist = Double.MAX_VALUE;
                for (Settlement.SiteRecord sr : s.sitesOf(siteType)) {
                    double d = sr.pos().distSqr(e.blockPosition());
                    if (d < bestDist) {
                        bestDist = d;
                        best = sr.pos();
                    }
                }
                if (best != null) return best.immutable();
            }
        }
        return e.blockPosition().immutable();
    }

    /** Scans a box of radius {@code radius} (horizontally) and ±4 vertically around {@code anchor} for a matching block. */
    public static boolean hasMatchingBlockNear(ServerLevel level, BlockPos anchor, PersonalRequestCatalog.Spec spec, int radius) {
        if (!level.isLoaded(anchor)) return false;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int r2 = radius * radius;
        for (int dy = -3; dy <= 5; dy++) {
            int y = anchor.getY() + dy;
            if (y < level.getMinY() || y > level.getMaxY()) continue;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dz * dz > r2) continue;
                    cursor.set(anchor.getX() + dx, y, anchor.getZ() + dz);
                    if (spec.matchesBlock(level.getBlockState(cursor))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ---- Dialog & Player Actions ----------------------------------------------------------------

    public static void openDialog(ServerPlayer player, SettlerEntity e) {
        ServerLevel level = player.level();
        Settlement s = e.settlement();
        PersonalRequest req = e.personalRequest();
        if (s == null || req == null) {
            SettlementService.openSettler(player, e);
            return;
        }
        PersonalRequestCatalog.Spec spec = PersonalRequestCatalog.byId(req.id());
        if (spec == null) {
            e.clearPersonalRequest(0);
            SettlementService.openSettler(player, e);
            return;
        }
        if (!SettlementService.canManage(player, s)) {
            SettlementService.say(player, "not_owner", s.ownerName);
            return;
        }

        // Live-refresh block placement state on open so players never wait even 1 second after placing
        int state = req.state();
        boolean blockReady = false;
        BlockPos anchor = req.anchorPos().equals(BlockPos.ZERO) ? resolveAnchor(s, e, spec) : req.anchorPos();
        int haveCount = 0;
        if (spec.kind() == PersonalRequestCatalog.KIND_PLACE_BLOCK) {
            blockReady = hasMatchingBlockNear(level, anchor, spec, Balance.PERSONAL_REQUEST_BLOCK_RADIUS);
            if (blockReady && state != PersonalRequest.STATE_READY) {
                req = req.withAnchor(anchor).withState(PersonalRequest.STATE_READY);
                e.setPersonalRequest(req);
                state = PersonalRequest.STATE_READY;
            }
        } else {
            haveCount = countItem(player, spec.iconStack().getItem());
        }

        Views.PersonalRequest view = new Views.PersonalRequest(
                e.getId(),
                spec.id(),
                state,
                spec.kind(),
                e.profile().fullName(),
                e.professionId(),
                e.profile().appearance(),
                e.hasTrait("devoted"),
                spec.title(),
                spec.speech(),
                spec.taskDesc(),
                spec.iconStack(),
                spec.count(),
                haveCount,
                blockReady,
                anchor,
                spec.giftStack(),
                spec.rewardStat().label(),
                spec.bonusXp(),
                spec.bonusRenown()
        );
        ServerPlayNetworking.send(player, new Payloads.OpenPersonalRequest(view));
    }

    public static void handleAction(ServerPlayer player, Payloads.PersonalRequestAction action) {
        ServerLevel level = player.level();
        Entity ent = level.getEntity(action.entityId());
        if (!(ent instanceof SettlerEntity e) || !e.isAlive()) return;
        if (player.distanceToSqr(e) > 24 * 24) return;
        Settlement s = e.settlement();
        if (s == null || !SettlementService.canManage(player, s)) return;

        if (action.action() == Payloads.PersonalRequestAction.OPEN_PROFILE) {
            SettlementService.openSettler(player, e);
            return;
        }

        PersonalRequest req = e.personalRequest();
        if (req == null) return;
        PersonalRequestCatalog.Spec spec = PersonalRequestCatalog.byId(req.id());
        if (spec == null) {
            e.clearPersonalRequest(0);
            return;
        }

        switch (action.action()) {
            case Payloads.PersonalRequestAction.ACCEPT -> {
                if (req.state() == PersonalRequest.STATE_OFFERED) {
                    e.setPersonalRequest(req.withState(PersonalRequest.STATE_ACCEPTED));
                    e.showBubble(Component.translatable("request.hearthholm.accepted_bubble").withStyle(ChatFormatting.GOLD), 100);
                    level.playSound(null, e.blockPosition(), SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.8f, 1.1f);
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, e.getX(), e.getY() + 1.9, e.getZ(), 5, 0.3, 0.25, 0.3, 0.02);
                    SettlementService.manager(level).setDirty();
                }
            }
            case Payloads.PersonalRequestAction.DECLINE -> {
                e.clearPersonalRequest(level.getGameTime() + Balance.PERSONAL_REQUEST_COOLDOWN_TICKS);
                e.showBubble(Component.translatable("request.hearthholm.declined_bubble").withStyle(ChatFormatting.GRAY), 90);
                SettlementService.manager(level).setDirty();
            }
            case Payloads.PersonalRequestAction.COMPLETE -> complete(player, level, s, e, req, spec);
            default -> {}
        }
    }

    private static void complete(ServerPlayer player, ServerLevel level, Settlement s, SettlerEntity e,
                                 PersonalRequest req, PersonalRequestCatalog.Spec spec) {
        if (spec.kind() == PersonalRequestCatalog.KIND_BRING_ITEM) {
            Item needed = spec.iconStack().getItem();
            if (countItem(player, needed) < spec.count()) {
                openDialog(player, e);
                return;
            }
            takeItem(player, needed, spec.count());
        } else {
            BlockPos anchor = req.anchorPos().equals(BlockPos.ZERO) ? resolveAnchor(s, e, spec) : req.anchorPos();
            if (!hasMatchingBlockNear(level, anchor, spec, Balance.PERSONAL_REQUEST_BLOCK_RADIUS)) {
                openDialog(player, e);
                return;
            }
        }

        // Reward the settler: permanent "Devoted" trait, +1 stat, bonus XP, warm mood thought!
        e.applyPersonalRequestReward(spec.rewardStat(), spec.bonusXp());
        e.clearPersonalRequest(level.getGameTime() + Balance.PERSONAL_REQUEST_COOLDOWN_TICKS);

        // Give the player a small heartfelt thank-you gift & renown
        ItemStack gift = spec.giftStack();
        if (!gift.isEmpty()) {
            ItemStack copy = gift.copy();
            if (!player.getInventory().add(copy) && !copy.isEmpty()) {
                level.addFreshEntity(new ItemEntity(level, player.getX(), player.getY() + 0.5, player.getZ(), copy));
            }
        }
        if (spec.bonusRenown() > 0) s.addRenown(spec.bonusRenown());
        s.count("personal_requests_done", 1);
        io.github.operagtx.hearthholm.town.Memorials.recordEvent(level, s,
                io.github.operagtx.hearthholm.settlement.ChronicleEntry.KIND_DEVOTED,
                Component.translatable("chronicle.hearthholm.devoted", e.profile().listName(), e.profession().label()),
                e.getUUID());

        // Celebratory audiovisual feedback
        e.showBubble(spec.thanksSpeech().copy().withStyle(ChatFormatting.GOLD), 160);
        Fx.sparks(level, e.getX(), e.getY() + 1.5, e.getZ(), 20, 0.55);
        level.sendParticles(ParticleTypes.HEART, e.getX(), e.getY() + 2.0, e.getZ(), 8, 0.4, 0.35, 0.4, 0.02);
        level.playSound(null, e.blockPosition(), ModSounds.QUEST_DONE, SoundSource.NEUTRAL, 0.9f, 1.1f);
        level.playSound(null, e.blockPosition(), SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 0.8f, 1.05f);

        SettlementService.notify(level, s, Component.translatable("message.hearthholm.personal_request_done",
                e.getName(), spec.rewardStat().label(), gift.getCount(), gift.getHoverName()).withStyle(ChatFormatting.GREEN));
        SettlementService.manager(level).setDirty();
    }

    // ---- Player Inventory Helpers ---------------------------------------------------------------

    public static int countItem(ServerPlayer player, Item item) {
        Inventory inv = player.getInventory();
        int n = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty() && st.is(item)) n += st.getCount();
        }
        return n;
    }

    private static int takeItem(ServerPlayer player, Item item, int amount) {
        Inventory inv = player.getInventory();
        int left = amount;
        for (int i = 0; i < inv.getContainerSize() && left > 0; i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty() || !st.is(item)) continue;
            int take = Math.min(left, st.getCount());
            st.shrink(take);
            left -= take;
        }
        inv.setChanged();
        return amount - left;
    }

    /** Convenience check used by tests and external callers. */
    public static boolean isDevoted(SettlerEntity e) {
        return e.profile().hasTrait(Traits.DEVOTED_ID);
    }
}
