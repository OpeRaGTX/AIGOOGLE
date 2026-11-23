package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.master.TavernMasterEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.registry.ModSounds;
import io.github.operagtx.hearthholm.settlement.*;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Traveling Master in the Tavern: every {@link Balance#MASTER_PERIOD_DAYS} in-game days, a rare guest
 * (Weaponsmith, Alchemist, Architect — easily extensible via {@link #ARCHETYPES}) arrives at the edge of
 * a settlement with a valid Tavern, walks inside and sits down, asks to be treated to fine tavern food,
 * offers a themed mini-errand, and rewards completion with either a masterwork gift OR mentoring any
 * chosen settlement resident (+1 full aptitude star &amp; XP) before walking gracefully back out of town.
 */
public final class TavernMasters {
    public record Errand(Item item, int count, String key) {}

    public record Archetype(String id, int lookBits, Identifier outfitProfession, ItemStack heldProp,
                            List<Stat> trainedStats, List<Errand> errands, int bonusRenown) {
        public Component displayName() { return Component.translatable("master.hearthholm." + id + ".name"); }
        public Component roleTitle() { return Component.translatable("master.hearthholm." + id + ".role"); }
    }

    /** Extensible registry of Traveling Master archetypes. Adding a new master takes one entry + lang keys. */
    public static final List<Archetype> ARCHETYPES = List.of(
            new Archetype(
                    "weaponsmith",
                    new Appearance(2, 6, 7, 1, 2, 1, 3, false, 5, 0, true).pack(),
                    Professions.SMITH.id(),
                    new ItemStack(Items.IRON_SWORD),
                    List.of(Stat.STRENGTH, Stat.ENDURANCE),
                    List.of(
                            new Errand(Items.IRON_INGOT, 8, "iron"),
                            new Errand(Items.COAL, 12, "coal"),
                            new Errand(Items.LEATHER, 6, "leather")
                    ),
                    10
            ),
            new Archetype(
                    "alchemist",
                    new Appearance(1, 4, 6, 3, 0, 7, 5, true, 2, 4, true).pack(),
                    Professions.HEALER.id(),
                    new ItemStack(Items.GLASS_BOTTLE),
                    List.of(Stat.WITS, Stat.PERCEPTION),
                    List.of(
                            new Errand(Items.HONEYCOMB, 4, "honeycomb"),
                            new Errand(Items.GLOWSTONE_DUST, 6, "glowstone"),
                            new Errand(Items.REDSTONE, 8, "redstone")
                    ),
                    10
            ),
            new Archetype(
                    "architect",
                    new Appearance(3, 1, 2, 2, 3, 2, 4, false, 6, 2, true).pack(),
                    Professions.MASON.id(),
                    new ItemStack(Items.SPYGLASS),
                    List.of(Stat.DEXTERITY, Stat.WITS),
                    List.of(
                            new Errand(Items.STONE_BRICKS, 16, "stone_bricks"),
                            new Errand(Items.GLASS, 8, "glass"),
                            new Errand(Items.LANTERN, 4, "lantern")
                    ),
                    20
            )
    );

    private TavernMasters() {}

    public static Archetype byId(String id) {
        for (Archetype a : ARCHETYPES) if (a.id().equals(id)) return a;
        return ARCHETYPES.getFirst();
    }

    /** Ordered list of qualifying "best tavern meals" accepted to treat a Traveling Master (Hearthholm delicacies first!). */
    public static List<Item> fineMeals() {
        List<Item> out = new ArrayList<>();
        for (String key : new String[]{
                "honey_pie", "meat_pie", "meat_stew", "mead", "ale", "cider", "fish_pie",
                "berry_pie", "apple_pie", "smoked_fish", "fried_fish", "honey_bun",
                "cheese_wedge", "sausage", "roast_vegetables", "herbal_tea", "rye_loaf", "porridge", "fish_soup"
        }) {
            Item it = ModItems.food(key);
            if (it != null) out.add(it);
        }
        out.add(Items.GOLDEN_CARROT);
        out.add(Items.GOLDEN_APPLE);
        out.add(Items.PUMPKIN_PIE);
        out.add(Items.CAKE);
        out.add(Items.COOKED_BEEF);
        out.add(Items.COOKED_PORKCHOP);
        out.add(Items.COOKED_MUTTON);
        return out;
    }

    public static ItemStack findBestTreat(ServerPlayer player) {
        Inventory inv = player.getInventory();
        for (Item meal : fineMeals()) {
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack st = inv.getItem(i);
                if (!st.isEmpty() && st.is(meal)) return new ItemStack(meal, 1);
            }
        }
        return ItemStack.EMPTY;
    }

    public static Errand errandFor(Archetype arch, int seed) {
        return arch.errands().get(Math.floorMod(seed, arch.errands().size()));
    }

    public static List<ItemStack> buildGifts(ServerLevel level, Archetype arch, int seed) {
        return switch (arch.id()) {
            case "weaponsmith" -> List.of(
                    CaravanCatalog.makeEnchantedItem(level, Items.IRON_SWORD, Enchantments.SHARPNESS, 3, Enchantments.UNBREAKING, 2),
                    new ItemStack(ModItems.HEARTH_MARK, 12)
            );
            case "alchemist" -> {
                var bookKey = (seed & 1) == 0 ? Enchantments.FORTUNE : Enchantments.LOOTING;
                List<ItemStack> list = new ArrayList<>();
                list.add(new ItemStack(ModItems.HEALING_SALVE, 6));
                Item mead = ModItems.food("mead");
                if (mead != null) list.add(new ItemStack(mead, 3));
                list.add(CaravanCatalog.makeEnchantedBook(level, bookKey, 2));
                yield list;
            }
            default -> List.of(
                    CaravanCatalog.makeEnchantedItem(level, Items.IRON_PICKAXE, Enchantments.EFFICIENCY, 3, Enchantments.UNBREAKING, 2),
                    new ItemStack(Items.STONE_BRICKS, 16),
                    new ItemStack(Items.LANTERN, 6)
            );
        };
    }

    // ---- Settlement Tick, Arrival & Departure ---------------------------------------------------

    /** Called once per second from {@link SettlementEvents}. */
    public static void tick(ServerLevel level, Settlement s) {
        MasterVisit mv = s.masterVisit;
        long now = level.getGameTime();

        // Check if active master should start walking out of the village
        if (mv.hasActiveEntity()) {
            Entity e = level.getEntity(mv.entityId);
            if (!(e instanceof TavernMasterEntity master) || !master.isAlive()) {
                // Only clear if chunks around tavern are loaded (so unloaded chunks don't prematurely wipe him)
                BlockPos keg = Tavern.keg(s);
                if (keg != null && level.isLoaded(keg) && mv.masterEnd > 0 && now >= mv.masterEnd) {
                    mv.clearActive();
                    SettlementService.manager(level).setDirty();
                }
                return;
            }
            if (!mv.departing && mv.masterEnd > 0 && now >= mv.masterEnd) {
                mv.departing = true;
                master.beginDeparture();
                SettlementService.manager(level).setDirty();
            }
            return;
        }

        // Only visit settlements that have a valid Tavern and at least one resident
        BlockPos keg = Tavern.keg(s);
        if (keg == null || s.residents.isEmpty()) return;

        long day = SettlementService.day(level);
        if (mv.lastMasterDay == -1) {
            // Schedule first visit after ~2 days once a tavern is built (then every MASTER_PERIOD_DAYS)
            mv.lastMasterDay = day - Math.max(0, Balance.MASTER_PERIOD_DAYS - 2);
            SettlementService.manager(level).setDirty();
            return;
        }
        long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
        if (day >= mv.lastMasterDay + Balance.MASTER_PERIOD_DAYS && tod >= 8500 && tod < 12000) {
            arrive(level, s, null);
        }
    }

    /** Spawns a Traveling Master at the settlement edge walking toward the tavern. */
    public static @Nullable TavernMasterEntity arrive(ServerLevel level, Settlement s, @Nullable String forceArchetypeId) {
        BlockPos keg = Tavern.keg(s);
        if (keg == null) return null;

        // Clean up any leftover old master
        if (s.masterVisit.entityId != null && level.getEntity(s.masterVisit.entityId) instanceof TavernMasterEntity old) {
            if (old.isPassenger()) old.stopRiding();
            old.discard();
        }

        Archetype arch = forceArchetypeId != null
                ? byId(forceArchetypeId)
                : ARCHETYPES.get(level.getRandom().nextInt(ARCHETYPES.size()));
        BlockPos edge = findVillageEdge(level, s, keg);

        TavernMasterEntity master = ModEntities.TAVERN_MASTER.create(level, EntitySpawnReason.EVENT);
        if (master == null) return null;
        master.setPos(edge.getX() + 0.5, edge.getY(), edge.getZ() + 0.5);
        master.configureVisit(s.id, arch, keg, edge);
        level.addFreshEntity(master);

        MasterVisit mv = s.masterVisit;
        mv.entityId = master.getUUID();
        mv.archetypeId = arch.id();
        mv.visitSeed = level.getRandom().nextInt();
        mv.stage = MasterVisit.STAGE_GREET;
        mv.departing = false;
        mv.lastMasterDay = SettlementService.day(level);
        mv.masterEnd = level.getGameTime() + Balance.MASTER_STAY_TICKS;
        s.count("master_visits", 1);

        level.playSound(null, keg, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.NEUTRAL, 1.0f, 1.15f);
        SettlementService.notify(level, s, Component.translatable("message.hearthholm.master_arrived",
                arch.roleTitle(), arch.displayName()).withStyle(ChatFormatting.GOLD));
        SettlementService.manager(level).setDirty();
        return master;
    }

    /** Called by {@link TavernMasterEntity} once he reaches the village edge and leaves cleanly. */
    public static void finishDeparture(ServerLevel level, TavernMasterEntity master) {
        level.sendParticles(ParticleTypes.POOF, master.getX(), master.getY() + 1.0, master.getZ(), 10, 0.3, 0.5, 0.3, 0.02);
        Settlement st = master.settlementId() == null ? null : SettlementService.manager(level).byId(master.settlementId());
        if (st != null && master.getUUID().equals(st.masterVisit.entityId)) {
            st.masterVisit.clearActive();
            SettlementService.notify(level, st, Component.translatable("message.hearthholm.master_left").withStyle(ChatFormatting.GRAY));
            SettlementService.manager(level).setDirty();
        }
        if (master.isPassenger()) master.stopRiding();
        master.discard();
    }

    private static BlockPos findVillageEdge(ServerLevel level, Settlement s, BlockPos keg) {
        int dist = Math.min(26, Math.max(16, s.radius() / 2));
        for (int i = 0; i < 16; i++) {
            double ang = i * (Math.PI * 2.0 / 16.0) + 0.35;
            int x = keg.getX() + (int) Math.round(Math.cos(ang) * dist);
            int z = keg.getZ() + (int) Math.round(Math.sin(ang) * dist);
            if (!level.isLoaded(new BlockPos(x, keg.getY(), z))) continue;
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos cand = new BlockPos(x, y, z);
            if (Math.abs(y - keg.getY()) <= 5 && level.getFluidState(cand.below()).isEmpty()
                    && level.getBlockState(cand.below()).isFaceSturdy(level, cand.below(), net.minecraft.core.Direction.UP)) {
                return cand;
            }
        }
        return keg.offset(12, 0, 0);
    }

    // ---- Dialog & Interactions ------------------------------------------------------------------

    public static void interact(ServerPlayer player, TavernMasterEntity master) {
        ServerLevel level = player.level();
        Settlement s = master.settlementId() == null ? null : SettlementService.manager(level).byId(master.settlementId());
        if (s == null || !master.getUUID().equals(s.masterVisit.entityId)) return;
        if (!SettlementService.canManage(player, s)) {
            SettlementService.say(player, "not_owner", s.ownerName);
            return;
        }
        if (master.phase() == TavernMasterEntity.PHASE_DEPARTING) {
            player.sendSystemMessage(Component.translatable("master.hearthholm.farewell_walking").withStyle(ChatFormatting.GOLD));
            return;
        }
        sendDialog(player, level, s, master);
    }

    public static void sendDialog(ServerPlayer player, ServerLevel level, Settlement s, TavernMasterEntity master) {
        MasterVisit mv = s.masterVisit;
        Archetype arch = byId(mv.archetypeId);
        Errand err = errandFor(arch, mv.visitSeed);
        ItemStack treat = findBestTreat(player);
        int have = countItem(player, err.item());
        List<ItemStack> gifts = buildGifts(level, arch, mv.visitSeed);

        String stageKey = switch (mv.stage) {
            case MasterVisit.STAGE_GREET -> "greet";
            case MasterVisit.STAGE_ERRAND -> "errand";
            case MasterVisit.STAGE_REWARD -> "reward";
            default -> "farewell";
        };
        Component speech = Component.translatable("master.hearthholm." + arch.id() + "." + stageKey);
        Component errandDesc = Component.translatable("master.hearthholm." + arch.id() + ".task." + err.key(),
                err.count(), new ItemStack(err.item()).getHoverName());
        Component giftSummary = Component.translatable("master.hearthholm." + arch.id() + ".gift_summary");
        Component trainSummary = Component.translatable("master.hearthholm." + arch.id() + ".train_summary");

        List<Views.TrainCandidate> cands = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            Profession prof = Professions.get(r.profession);
            int curApt = prof.aptitude(r.profile);
            List<Integer> simStats = new ArrayList<>();
            for (Stat st : Stat.values()) {
                int v = r.profile.stat(st);
                if (arch.trainedStats().contains(st)) v = Math.min(10, v + Balance.MASTER_TRAIN_STAT_BONUS);
                simStats.add(v);
            }
            int nextApt = prof.aptitude(r.profile.withStats(simStats));
            cands.add(new Views.TrainCandidate(r.uuid, r.profile.listName(), r.profession, curApt, nextApt));
        }

        Views.MasterDialog view = new Views.MasterDialog(
                master.getId(), arch.id(), arch.displayName(), arch.roleTitle(),
                master.lookBits(), arch.outfitProfession(), mv.stage,
                speech, treat, new ItemStack(err.item(), err.count()), err.count(), have, errandDesc,
                gifts, giftSummary, trainSummary, cands);
        ServerPlayNetworking.send(player, new Payloads.OpenMasterDialog(view));
    }

    public static void handleAction(ServerPlayer player, Payloads.MasterAction action) {
        ServerLevel level = player.level();
        Entity e = level.getEntity(action.entityId());
        if (!(e instanceof TavernMasterEntity master) || !master.isAlive()) return;
        if (player.distanceToSqr(master) > 20 * 20) return;
        Settlement s = master.settlementId() == null ? null : SettlementService.manager(level).byId(master.settlementId());
        if (s == null || !SettlementService.canManage(player, s) || !master.getUUID().equals(s.masterVisit.entityId)) return;

        MasterVisit mv = s.masterVisit;
        Archetype arch = byId(mv.archetypeId);
        Errand err = errandFor(arch, mv.visitSeed);

        switch (action.action()) {
            case Payloads.MasterAction.TREAT -> {
                if (mv.stage != MasterVisit.STAGE_GREET) break;
                ItemStack treat = findBestTreat(player);
                if (treat.isEmpty()) break;
                if (takeItem(player, treat.getItem(), 1) < 1) break;
                mv.stage = MasterVisit.STAGE_ERRAND;
                level.playSound(null, master.blockPosition(), SoundEvents.GENERIC_EAT.value(), SoundSource.NEUTRAL, 0.9f, 1.0f);
                level.sendParticles(ParticleTypes.HEART, master.getX(), master.getY() + 1.8, master.getZ(), 6, 0.35, 0.3, 0.35, 0.02);
                master.showBubble(Component.translatable("master.hearthholm.bubble.treated"), 120);
                SettlementService.manager(level).setDirty();
            }
            case Payloads.MasterAction.DELIVER -> {
                if (mv.stage != MasterVisit.STAGE_ERRAND) break;
                if (countItem(player, err.item()) < err.count()) break;
                takeItem(player, err.item(), err.count());
                mv.stage = MasterVisit.STAGE_REWARD;
                level.playSound(null, master.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.9f, 1.15f);
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, master.getX(), master.getY() + 1.6, master.getZ(), 10, 0.4, 0.4, 0.4, 0.05);
                master.showBubble(Component.translatable("master.hearthholm.bubble.errand_done"), 120);
                SettlementService.manager(level).setDirty();
            }
            case Payloads.MasterAction.CLAIM_GIFT -> {
                if (mv.stage != MasterVisit.STAGE_REWARD) break;
                List<ItemStack> gifts = buildGifts(level, arch, mv.visitSeed);
                for (ItemStack g : gifts) {
                    ItemStack copy = g.copy();
                    if (!player.getInventory().add(copy) && !copy.isEmpty()) {
                        level.addFreshEntity(new ItemEntity(level, player.getX(), player.getY() + 0.5, player.getZ(), copy));
                    }
                }
                if (arch.bonusRenown() > 0) s.addRenown(arch.bonusRenown());
                mv.stage = MasterVisit.STAGE_FAREWELL;
                s.count("master_helped", 1);
                Memorials.recordEvent(level, s, ChronicleEntry.KIND_MASTER,
                        Component.translatable("chronicle.hearthholm.master_visit", arch.displayName()), null);
                level.playSound(null, master.blockPosition(), ModSounds.QUEST_DONE, SoundSource.NEUTRAL, 1.0f, 1.0f);
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, master.getX(), master.getY() + 1.4, master.getZ(), 18, 0.5, 0.5, 0.5, 0.15);
                master.showBubble(Component.translatable("master.hearthholm.bubble.farewell"), 140);
                master.scheduleDeparture(level.getGameTime(), 100);
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.master_gift_claimed", arch.displayName()).withStyle(ChatFormatting.GREEN));
                SettlementService.manager(level).setDirty();
            }
            case Payloads.MasterAction.TRAIN_SETTLER -> {
                if (mv.stage != MasterVisit.STAGE_REWARD || action.settlerId() == null) break;
                ResidentRecord targetRec = s.resident(action.settlerId());
                if (targetRec == null) break;
                Entity live = level.getEntity(action.settlerId());
                if (live instanceof SettlerEntity se && se.isAlive()) {
                    se.applyMasterTraining(arch.trainedStats(), Balance.MASTER_TRAIN_STAT_BONUS, Balance.MASTER_TRAIN_XP);
                } else {
                    // Offline/unloaded resident fallback: update ResidentRecord profile directly
                    List<Integer> updated = new ArrayList<>();
                    for (Stat st : Stat.values()) {
                        int val = targetRec.profile.stat(st);
                        if (arch.trainedStats().contains(st)) val = Math.min(10, val + Balance.MASTER_TRAIN_STAT_BONUS);
                        updated.add(val);
                    }
                    targetRec.profile = targetRec.profile.withStats(updated);
                }
                s.addRenown(15);
                mv.stage = MasterVisit.STAGE_FAREWELL;
                s.count("master_helped", 1);
                Memorials.recordEvent(level, s, ChronicleEntry.KIND_MASTER,
                        Component.translatable("chronicle.hearthholm.master_visit", arch.displayName()), null);
                level.playSound(null, master.blockPosition(), ModSounds.LEVEL_UP, SoundSource.NEUTRAL, 1.0f, 1.05f);
                level.sendParticles(ParticleTypes.ENCHANT, master.getX(), master.getY() + 1.5, master.getZ(), 24, 0.5, 0.6, 0.5, 0.25);
                master.showBubble(Component.translatable("master.hearthholm.bubble.trained", targetRec.profile.name()), 140);
                master.scheduleDeparture(level.getGameTime(), 100);
                SettlementService.notify(level, s, Component.translatable("message.hearthholm.master_trained_settler",
                        arch.displayName(), targetRec.profile.name()).withStyle(ChatFormatting.GOLD));
                SettlementService.manager(level).setDirty();
            }
        }
        sendDialog(player, level, s, master);
    }

    private static int countItem(ServerPlayer player, Item item) {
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
}
