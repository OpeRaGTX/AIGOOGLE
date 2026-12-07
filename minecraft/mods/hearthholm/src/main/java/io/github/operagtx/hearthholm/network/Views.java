package io.github.operagtx.hearthholm.network;

import io.github.operagtx.hearthholm.entity.MoodEntry;
import io.github.operagtx.hearthholm.settlement.ChronicleEntry;
import io.github.operagtx.hearthholm.settlement.FallenHero;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.settlement.TierGoals;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Read-only snapshots sent to the client to draw the screens. */
public final class Views {
    private Views() {}

    private static final StreamCodec<RegistryFriendlyByteBuf, Component> COMP = ComponentSerialization.TRUSTED_STREAM_CODEC;

    public record Resident(UUID id, SettlerProfile profile, Identifier profession, int mood, int food,
                           Component status, boolean bed, int level, int hp, int maxHp, boolean hasRequest, int familyFlags) {
        public Resident(UUID id, SettlerProfile profile, Identifier profession, int mood, int food,
                        Component status, boolean bed, int level, int hp, int maxHp, boolean hasRequest) {
            this(id, profile, profession, mood, food, status, bed, level, hp, maxHp, hasRequest, 1);
        }

        static void write(RegistryFriendlyByteBuf b, Resident r) {
            UUIDUtil.STREAM_CODEC.encode(b, r.id);
            SettlerProfile.STREAM_CODEC.encode(b, r.profile);
            Identifier.STREAM_CODEC.encode(b, r.profession);
            b.writeVarInt(r.mood);
            b.writeVarInt(r.food);
            COMP.encode(b, r.status);
            b.writeBoolean(r.bed);
            b.writeVarInt(r.level);
            b.writeVarInt(r.hp);
            b.writeVarInt(r.maxHp);
            b.writeBoolean(r.hasRequest);
            b.writeVarInt(r.familyFlags);
        }

        static Resident read(RegistryFriendlyByteBuf b) {
            UUID id = UUIDUtil.STREAM_CODEC.decode(b);
            SettlerProfile p = SettlerProfile.STREAM_CODEC.decode(b);
            Identifier prof = Identifier.STREAM_CODEC.decode(b);
            int mood = b.readVarInt(), food = b.readVarInt();
            Component status = COMP.decode(b);
            boolean bed = b.readBoolean();
            int level = b.readVarInt(), hp = b.readVarInt(), maxHp = b.readVarInt();
            boolean hasRequest = b.readBoolean();
            int flags = b.isReadable() ? b.readVarInt() : 1;
            return new Resident(id, p, prof, mood, food, status, bed, level, hp, maxHp, hasRequest, flags);
        }
    }

    public record Building(int roles, BlockPos anchor, int beds, int containers, int comfort, String problem, int features) {}

    /** Wave N7 + C1: winter food, heating fuel & warm clothing readiness summary shown in Town Hall Goals. */
    public record WinterReadiness(boolean visible, int foodHave, int foodNeed, int fuelHave, int fuelNeed,
                                  int clothingHave, int clothingNeed) {
        public static final WinterReadiness HIDDEN = new WinterReadiness(false, 0, 0, 0, 0, 0, 0);

        public WinterReadiness(boolean visible, int foodHave, int foodNeed, int fuelHave, int fuelNeed) {
            this(visible, foodHave, foodNeed, fuelHave, fuelNeed, 0, 0);
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, WinterReadiness> CODEC = StreamCodec.of(
                WinterReadiness::write, WinterReadiness::read);

        static void write(RegistryFriendlyByteBuf b, WinterReadiness w) {
            b.writeBoolean(w.visible);
            b.writeVarInt(w.foodHave);
            b.writeVarInt(w.foodNeed);
            b.writeVarInt(w.fuelHave);
            b.writeVarInt(w.fuelNeed);
            b.writeVarInt(w.clothingHave);
            b.writeVarInt(w.clothingNeed);
        }

        static WinterReadiness read(RegistryFriendlyByteBuf b) {
            boolean visible = b.readBoolean();
            int foodHave = b.readVarInt(), foodNeed = b.readVarInt();
            int fuelHave = b.readVarInt(), fuelNeed = b.readVarInt();
            int clothingHave = b.isReadable() ? b.readVarInt() : 0;
            int clothingNeed = b.isReadable() ? b.readVarInt() : 0;
            return new WinterReadiness(visible, foodHave, foodNeed, fuelHave, fuelNeed, clothingHave, clothingNeed);
        }
    }

    public record Settlement(BlockPos desk, Component name, String tier, int renown, int nextRenown, String nextTier,
                             int residents, int cap, int beds, int freeBeds, int food, int hireCost, int radius,
                             boolean hall, boolean warehouse, List<Resident> people, List<Building> buildings,
                             List<SettlerProfile> candidates, List<Component> hints, Map<String, Integer> stats,
                             int marks, Component mintInfo, int festivalDays, int festivalCost, Map<String, String> quests,
                             List<FallenHero> fallen, List<ChronicleEntry> chronicle, boolean heroMoraleActive, int memorialCount,
                             TierGoals.Goals goals, WinterReadiness winter, io.github.operagtx.hearthholm.quest.StoryView story,
                             Component neighboursSummary, List<io.github.operagtx.hearthholm.town.bard.Ballad> ballads,
                             List<Component> decrees, Component councilProposal, int councilBudget) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Settlement> CODEC = StreamCodec.of(Settlement::write, Settlement::read);

        private static int defaultBudget() {
            int[] arr = io.github.operagtx.hearthholm.core.Balance.COUNCIL_TRADE_BUDGETS;
            return arr.length == 0 ? 0 : arr[Math.max(0, Math.min(arr.length - 1,
                    io.github.operagtx.hearthholm.core.Balance.COUNCIL_TRADE_BUDGET_DEFAULT_INDEX))];
        }

        public Settlement(BlockPos desk, Component name, String tier, int renown, int nextRenown, String nextTier,
                          int residents, int cap, int beds, int freeBeds, int food, int hireCost, int radius,
                          boolean hall, boolean warehouse, List<Resident> people, List<Building> buildings,
                          List<SettlerProfile> cands, List<Component> hints, Map<String, Integer> stats,
                          int marks, Component mintInfo, int festivalDays, int festivalCost, Map<String, String> quests,
                          List<FallenHero> fallen, List<ChronicleEntry> chronicle, boolean heroMoraleActive, int memorialCount,
                          TierGoals.Goals goals) {
            this(desk, name, tier, renown, nextRenown, nextTier, residents, cap, beds, freeBeds, food, hireCost, radius,
                    hall, warehouse, people, buildings, cands, hints, stats, marks, mintInfo, festivalDays, festivalCost,
                    quests, fallen, chronicle, heroMoraleActive, memorialCount, goals, WinterReadiness.HIDDEN,
                    io.github.operagtx.hearthholm.quest.StoryView.NONE, Component.empty(), List.of(), List.of(), Component.empty(), defaultBudget());
        }

        public Settlement(BlockPos desk, Component name, String tier, int renown, int nextRenown, String nextTier,
                          int residents, int cap, int beds, int freeBeds, int food, int hireCost, int radius,
                          boolean hall, boolean warehouse, List<Resident> people, List<Building> buildings,
                          List<SettlerProfile> cands, List<Component> hints, Map<String, Integer> stats,
                          int marks, Component mintInfo, int festivalDays, int festivalCost, Map<String, String> quests,
                          List<FallenHero> fallen, List<ChronicleEntry> chronicle, boolean heroMoraleActive, int memorialCount,
                          TierGoals.Goals goals, WinterReadiness winter, io.github.operagtx.hearthholm.quest.StoryView story) {
            this(desk, name, tier, renown, nextRenown, nextTier, residents, cap, beds, freeBeds, food, hireCost, radius,
                    hall, warehouse, people, buildings, cands, hints, stats, marks, mintInfo, festivalDays, festivalCost,
                    quests, fallen, chronicle, heroMoraleActive, memorialCount, goals, winter, story, Component.empty(), List.of(), List.of(), Component.empty(), defaultBudget());
        }

        public Settlement(BlockPos desk, Component name, String tier, int renown, int nextRenown, String nextTier,
                          int residents, int cap, int beds, int freeBeds, int food, int hireCost, int radius,
                          boolean hall, boolean warehouse, List<Resident> people, List<Building> buildings,
                          List<SettlerProfile> cands, List<Component> hints, Map<String, Integer> stats,
                          int marks, Component mintInfo, int festivalDays, int festivalCost, Map<String, String> quests,
                          List<FallenHero> fallen, List<ChronicleEntry> chronicle, boolean heroMoraleActive, int memorialCount,
                          TierGoals.Goals goals, WinterReadiness winter, io.github.operagtx.hearthholm.quest.StoryView story,
                          Component neighboursSummary) {
            this(desk, name, tier, renown, nextRenown, nextTier, residents, cap, beds, freeBeds, food, hireCost, radius,
                    hall, warehouse, people, buildings, cands, hints, stats, marks, mintInfo, festivalDays, festivalCost,
                    quests, fallen, chronicle, heroMoraleActive, memorialCount, goals, winter, story, neighboursSummary, List.of(), List.of(), Component.empty(), defaultBudget());
        }

        public Settlement(BlockPos desk, Component name, String tier, int renown, int nextRenown, String nextTier,
                          int residents, int cap, int beds, int freeBeds, int food, int hireCost, int radius,
                          boolean hall, boolean warehouse, List<Resident> people, List<Building> buildings,
                          List<SettlerProfile> cands, List<Component> hints, Map<String, Integer> stats,
                          int marks, Component mintInfo, int festivalDays, int festivalCost, Map<String, String> quests,
                          List<FallenHero> fallen, List<ChronicleEntry> chronicle, boolean heroMoraleActive, int memorialCount,
                          TierGoals.Goals goals, WinterReadiness winter, io.github.operagtx.hearthholm.quest.StoryView story,
                          Component neighboursSummary, List<io.github.operagtx.hearthholm.town.bard.Ballad> ballads,
                          List<Component> decrees, Component councilProposal) {
            this(desk, name, tier, renown, nextRenown, nextTier, residents, cap, beds, freeBeds, food, hireCost, radius,
                    hall, warehouse, people, buildings, cands, hints, stats, marks, mintInfo, festivalDays, festivalCost,
                    quests, fallen, chronicle, heroMoraleActive, memorialCount, goals, winter, story, neighboursSummary, ballads, decrees, councilProposal, defaultBudget());
        }

        static void write(RegistryFriendlyByteBuf b, Settlement v) {
            b.writeBlockPos(v.desk);
            COMP.encode(b, v.name);
            b.writeUtf(v.tier);
            b.writeVarInt(v.renown);
            b.writeVarInt(v.nextRenown);
            b.writeUtf(v.nextTier);
            b.writeVarInt(v.residents);
            b.writeVarInt(v.cap);
            b.writeVarInt(v.beds);
            b.writeVarInt(v.freeBeds);
            b.writeVarInt(v.food);
            b.writeVarInt(v.hireCost);
            b.writeVarInt(v.radius);
            b.writeBoolean(v.hall);
            b.writeBoolean(v.warehouse);
            b.writeVarInt(v.people.size());
            for (Resident r : v.people) Resident.write(b, r);
            b.writeVarInt(v.buildings.size());
            for (Building x : v.buildings) {
                b.writeVarInt(x.roles);
                b.writeBlockPos(x.anchor);
                b.writeVarInt(x.beds);
                b.writeVarInt(x.containers);
                b.writeVarInt(x.comfort);
                b.writeUtf(x.problem);
                b.writeVarInt(x.features);
            }
            b.writeVarInt(v.candidates.size());
            for (SettlerProfile p : v.candidates) SettlerProfile.STREAM_CODEC.encode(b, p);
            b.writeVarInt(v.hints.size());
            for (Component c : v.hints) COMP.encode(b, c);
            b.writeVarInt(v.stats.size());
            v.stats.forEach((k, n) -> { b.writeUtf(k); b.writeVarInt(n); });
            b.writeVarInt(v.marks);
            COMP.encode(b, v.mintInfo);
            b.writeVarInt(v.festivalDays + 1);
            b.writeVarInt(v.festivalCost);
            b.writeVarInt(v.quests.size());
            v.quests.forEach((k, s) -> { b.writeUtf(k); b.writeUtf(s); });
            b.writeVarInt(v.fallen.size());
            for (FallenHero h : v.fallen) FallenHero.STREAM_CODEC.encode(b, h);
            b.writeVarInt(v.chronicle.size());
            for (ChronicleEntry c : v.chronicle) ChronicleEntry.STREAM_CODEC.encode(b, c);
            b.writeBoolean(v.heroMoraleActive);
            b.writeVarInt(v.memorialCount);
            TierGoals.Goals.CODEC.encode(b, v.goals);   // wave N1
            WinterReadiness.CODEC.encode(b, v.winter);   // wave N7
            io.github.operagtx.hearthholm.quest.StoryView.CODEC.encode(b, v.story);   // wave N6
            COMP.encode(b, v.neighboursSummary);   // wave G3
            b.writeVarInt(v.ballads.size());   // wave B1, last so older readers stop before it
            for (var bl : v.ballads) io.github.operagtx.hearthholm.town.bard.Ballad.STREAM_CODEC.encode(b, bl);
            b.writeVarInt(v.decrees.size());   // wave S1: the council's decrees
            for (Component c : v.decrees) COMP.encode(b, c);
            COMP.encode(b, v.councilProposal);   // wave S2: waiting council proposal summary
            b.writeVarInt(v.councilBudget);      // wave S4: caravan spending budget in marks
        }

        static Settlement read(RegistryFriendlyByteBuf b) {
            BlockPos desk = b.readBlockPos();
            Component name = COMP.decode(b);
            String tier = b.readUtf();
            int renown = b.readVarInt(), next = b.readVarInt();
            String nextTier = b.readUtf();
            int residents = b.readVarInt(), cap = b.readVarInt(), beds = b.readVarInt(), free = b.readVarInt();
            int food = b.readVarInt(), cost = b.readVarInt(), radius = b.readVarInt();
            boolean hall = b.readBoolean(), wh = b.readBoolean();
            List<Resident> people = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) people.add(Resident.read(b));
            List<Building> buildings = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--)
                buildings.add(new Building(b.readVarInt(), b.readBlockPos(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readUtf(), b.readVarInt()));
            List<SettlerProfile> cands = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) cands.add(SettlerProfile.STREAM_CODEC.decode(b));
            List<Component> hints = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) hints.add(COMP.decode(b));
            Map<String, Integer> stats = new LinkedHashMap<>();
            for (int i = b.readVarInt(); i > 0; i--) stats.put(b.readUtf(), b.readVarInt());
            int marks = b.readVarInt();
            Component mint = COMP.decode(b);
            int festDays = b.readVarInt() - 1, festCost = b.readVarInt();
            Map<String, String> quests = new LinkedHashMap<>();
            for (int i = b.readVarInt(); i > 0; i--) quests.put(b.readUtf(), b.readUtf());
            List<FallenHero> fallen = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) fallen.add(FallenHero.STREAM_CODEC.decode(b));
            List<ChronicleEntry> chronicle = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) chronicle.add(ChronicleEntry.STREAM_CODEC.decode(b));
            boolean heroMorale = b.readBoolean();
            int memCount = b.readVarInt();
            TierGoals.Goals goals = b.isReadable() ? TierGoals.Goals.CODEC.decode(b) : TierGoals.Goals.NONE;
            WinterReadiness winter = b.isReadable() ? WinterReadiness.CODEC.decode(b) : WinterReadiness.HIDDEN;
            io.github.operagtx.hearthholm.quest.StoryView story = b.isReadable() ? io.github.operagtx.hearthholm.quest.StoryView.CODEC.decode(b) : io.github.operagtx.hearthholm.quest.StoryView.NONE;
            Component neighbours = b.isReadable() ? COMP.decode(b) : Component.empty();
            List<io.github.operagtx.hearthholm.town.bard.Ballad> ballads = new ArrayList<>();
            if (b.isReadable()) {
                for (int i = b.readVarInt(); i > 0; i--) {
                    ballads.add(io.github.operagtx.hearthholm.town.bard.Ballad.STREAM_CODEC.decode(b));
                }
            }
            List<Component> decrees = new ArrayList<>();
            if (b.isReadable()) {
                for (int i = b.readVarInt(); i > 0; i--) {
                    decrees.add(COMP.decode(b));
                }
            }
            Component proposal = b.isReadable() ? COMP.decode(b) : Component.empty();
            int councilBudget = b.isReadable() ? b.readVarInt() : defaultBudget();
            return new Settlement(desk, name, tier, renown, next, nextTier, residents, cap, beds, free, food, cost, radius,
                    hall, wh, people, buildings, cands, hints, stats, marks, mint, festDays, festCost, quests,
                    fallen, chronicle, heroMorale, memCount, goals, winter, story, neighbours, ballads, decrees, proposal, councilBudget);
        }
    }

    /** Wave N8: family links and life stage shown in {@code SettlerScreen}. */
    public record FamilyInfo(int stage, int ageDays, int growDaysLeft, boolean retired, boolean canRetire,
                             Component partner, List<Component> parents, List<Component> children) {
        public static final FamilyInfo EMPTY = new FamilyInfo(1, 0, 0, false, false, Component.empty(), List.of(), List.of());
        public static final StreamCodec<RegistryFriendlyByteBuf, FamilyInfo> CODEC = StreamCodec.of(FamilyInfo::write, FamilyInfo::read);

        static void write(RegistryFriendlyByteBuf b, FamilyInfo f) {
            b.writeVarInt(f.stage);
            b.writeVarInt(f.ageDays);
            b.writeVarInt(f.growDaysLeft);
            b.writeBoolean(f.retired);
            b.writeBoolean(f.canRetire);
            COMP.encode(b, f.partner);
            b.writeVarInt(f.parents.size());
            for (Component p : f.parents) COMP.encode(b, p);
            b.writeVarInt(f.children.size());
            for (Component c : f.children) COMP.encode(b, c);
        }

        static FamilyInfo read(RegistryFriendlyByteBuf b) {
            int stage = b.readVarInt();
            int age = b.readVarInt();
            int left = b.readVarInt();
            boolean retired = b.readBoolean();
            boolean canRetire = b.readBoolean();
            Component partner = COMP.decode(b);
            int np = b.readVarInt();
            List<Component> parents = new ArrayList<>(np);
            for (int i = 0; i < np; i++) parents.add(COMP.decode(b));
            int nc = b.readVarInt();
            List<Component> children = new ArrayList<>(nc);
            for (int i = 0; i < nc; i++) children.add(COMP.decode(b));
            return new FamilyInfo(stage, age, left, retired, canRetire, partner, parents, children);
        }
    }

    public record Settler(int entityId, SettlerProfile profile, Identifier profession, int food, int mood,
                          List<MoodEntry> moods, Component status, int level, int xp, int nextXp,
                          List<ItemStack> inventory, List<ItemStack> equipment, boolean bed, Component settlement,
                          Component friend, int friendValue, Component rival, int rivalValue, boolean promotable,
                          int hp, int maxHp, int shift, boolean onDuty, boolean fighter, boolean hasRequest,
                          int mentorState, Component mentorPartner, boolean fallenMorale, FamilyInfo family,
                          Component apprentice, int companion, List<String> perks, int effectiveLevel) {
        /** Wave R2: {@code companion} 0 = no "With me!" button, 1 = may join the player, 2 = is with this player now. */
        public Settler(int entityId, SettlerProfile profile, Identifier profession, int food, int mood,
                       List<MoodEntry> moods, Component status, int level, int xp, int nextXp,
                       List<ItemStack> inventory, List<ItemStack> equipment, boolean bed, Component settlement,
                       Component friend, int friendValue, Component rival, int rivalValue, boolean promotable,
                       int hp, int maxHp, int shift, boolean onDuty, boolean fighter, boolean hasRequest,
                       int mentorState, Component mentorPartner, boolean fallenMorale, FamilyInfo family, Component apprentice) {
            this(entityId, profile, profession, food, mood, moods, status, level, xp, nextXp, inventory, equipment, bed,
                    settlement, friend, friendValue, rival, rivalValue, promotable, hp, maxHp, shift, onDuty, fighter,
                    hasRequest, mentorState, mentorPartner, fallenMorale, family, apprentice, 0, List.of(), level);
        }

        public Settler(int entityId, SettlerProfile profile, Identifier profession, int food, int mood,
                       List<MoodEntry> moods, Component status, int level, int xp, int nextXp,
                       List<ItemStack> inventory, List<ItemStack> equipment, boolean bed, Component settlement,
                       Component friend, int friendValue, Component rival, int rivalValue, boolean promotable,
                       int hp, int maxHp, int shift, boolean onDuty, boolean fighter, boolean hasRequest,
                       int mentorState, Component mentorPartner, boolean fallenMorale) {
            this(entityId, profile, profession, food, mood, moods, status, level, xp, nextXp, inventory, equipment, bed,
                    settlement, friend, friendValue, rival, rivalValue, promotable, hp, maxHp, shift, onDuty, fighter,
                    hasRequest, mentorState, mentorPartner, fallenMorale, FamilyInfo.EMPTY, Component.empty(), 0, List.of(), level);
        }

        public Settler(int entityId, SettlerProfile profile, Identifier profession, int food, int mood,
                       List<MoodEntry> moods, Component status, int level, int xp, int nextXp,
                       List<ItemStack> inventory, List<ItemStack> equipment, boolean bed, Component settlement,
                       Component friend, int friendValue, Component rival, int rivalValue, boolean promotable,
                       int hp, int maxHp, int shift, boolean onDuty, boolean fighter, boolean hasRequest,
                       int mentorState, Component mentorPartner, boolean fallenMorale, FamilyInfo family) {
            this(entityId, profile, profession, food, mood, moods, status, level, xp, nextXp, inventory, equipment, bed,
                    settlement, friend, friendValue, rival, rivalValue, promotable, hp, maxHp, shift, onDuty, fighter,
                    hasRequest, mentorState, mentorPartner, fallenMorale, family, Component.empty(), 0, List.of(), level);
        }

        public static final StreamCodec<RegistryFriendlyByteBuf, Settler> CODEC = StreamCodec.of(Settler::write, Settler::read);

        static void write(RegistryFriendlyByteBuf b, Settler v) {
            b.writeVarInt(v.entityId);
            SettlerProfile.STREAM_CODEC.encode(b, v.profile);
            Identifier.STREAM_CODEC.encode(b, v.profession);
            b.writeVarInt(v.food);
            b.writeVarInt(v.mood);
            b.writeVarInt(v.moods.size());
            for (MoodEntry m : v.moods) MoodEntry.STREAM_CODEC.encode(b, m);
            COMP.encode(b, v.status);
            b.writeVarInt(v.level);
            b.writeVarInt(v.xp);
            b.writeVarInt(v.nextXp);
            ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(b, v.inventory);
            ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(b, v.equipment);
            b.writeBoolean(v.bed);
            COMP.encode(b, v.settlement);
            COMP.encode(b, v.friend);
            b.writeVarInt(v.friendValue);
            COMP.encode(b, v.rival);
            b.writeVarInt(v.rivalValue);
            b.writeBoolean(v.promotable);
            b.writeVarInt(v.hp);
            b.writeVarInt(v.maxHp);
            b.writeVarInt(v.shift);
            b.writeBoolean(v.onDuty);
            b.writeBoolean(v.fighter);
            b.writeBoolean(v.hasRequest);
            b.writeVarInt(v.mentorState);
            COMP.encode(b, v.mentorPartner);
            b.writeBoolean(v.fallenMorale);
            FamilyInfo.CODEC.encode(b, v.family);
            COMP.encode(b, v.apprentice);
            b.writeVarInt(v.companion);
            b.writeVarInt(v.perks.size());
            for (String id : v.perks) b.writeUtf(id);
            b.writeVarInt(v.effectiveLevel);
        }

        private static List<String> readPerks(RegistryFriendlyByteBuf b) {
            List<String> perks = new ArrayList<>();
            for (int n = b.readVarInt(); n > 0; n--) perks.add(b.readUtf());
            return perks;
        }

        static Settler read(RegistryFriendlyByteBuf b) {
            int id = b.readVarInt();
            SettlerProfile p = SettlerProfile.STREAM_CODEC.decode(b);
            Identifier prof = Identifier.STREAM_CODEC.decode(b);
            int food = b.readVarInt(), mood = b.readVarInt();
            List<MoodEntry> moods = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) moods.add(MoodEntry.STREAM_CODEC.decode(b));
            Component status = COMP.decode(b);
            int level = b.readVarInt(), xp = b.readVarInt(), next = b.readVarInt();
            List<ItemStack> inv = ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(b);
            List<ItemStack> eq = ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(b);
            return new Settler(id, p, prof, food, mood, moods, status, level, xp, next, inv, eq, b.readBoolean(), COMP.decode(b),
                    COMP.decode(b), b.readVarInt(), COMP.decode(b), b.readVarInt(), b.readBoolean(), b.readVarInt(), b.readVarInt(),
                    b.readVarInt(), b.readBoolean(), b.readBoolean(), b.readBoolean(),
                    b.readVarInt(), COMP.decode(b), b.readBoolean(),
                    b.isReadable() ? FamilyInfo.CODEC.decode(b) : FamilyInfo.EMPTY,
                    b.isReadable() ? COMP.decode(b) : Component.empty(),
                    b.isReadable() ? b.readVarInt() : 0,
                    b.isReadable() ? readPerks(b) : List.of(),
                    b.isReadable() ? b.readVarInt() : level);
        }
    }

    public record WorkSite(BlockPos pos, Identifier type, Map<String, Integer> values, Component status,
                           Component worker, int progress, int total) {
        public static final StreamCodec<RegistryFriendlyByteBuf, WorkSite> CODEC = StreamCodec.of(WorkSite::write, WorkSite::read);

        static void write(RegistryFriendlyByteBuf b, WorkSite v) {
            b.writeBlockPos(v.pos);
            Identifier.STREAM_CODEC.encode(b, v.type);
            b.writeVarInt(v.values.size());
            v.values.forEach((k, n) -> { b.writeUtf(k); b.writeVarInt(n); });
            COMP.encode(b, v.status);
            COMP.encode(b, v.worker);
            b.writeVarInt(v.progress);
            b.writeVarInt(v.total);
        }

        static WorkSite read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            Identifier type = Identifier.STREAM_CODEC.decode(b);
            Map<String, Integer> values = new LinkedHashMap<>();
            for (int i = b.readVarInt(); i > 0; i--) values.put(b.readUtf(), b.readVarInt());
            return new WorkSite(pos, type, values, COMP.decode(b), COMP.decode(b), b.readVarInt(), b.readVarInt());
        }
    }

    /** One order-board line: target, stock and why it is (not) being made. */
    public record OrderLine(Identifier item, int target, int stock, Component status, int color) {}

    /** Per workshop kind: is there a valid workshop, how many crafters. */
    public record ShopInfo(String kind, boolean workshop, boolean furnace, int crafters) {}

    public record Orders(BlockPos board, Component name, List<OrderLine> lines, List<ShopInfo> shops) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Orders> CODEC = StreamCodec.of(Orders::write, Orders::read);

        static void write(RegistryFriendlyByteBuf b, Orders v) {
            b.writeBlockPos(v.board);
            COMP.encode(b, v.name);
            b.writeVarInt(v.lines.size());
            for (OrderLine l : v.lines) {
                Identifier.STREAM_CODEC.encode(b, l.item);
                b.writeVarInt(l.target);
                b.writeVarInt(l.stock);
                COMP.encode(b, l.status);
                b.writeInt(l.color);
            }
            b.writeVarInt(v.shops.size());
            for (ShopInfo s : v.shops) {
                b.writeUtf(s.kind);
                b.writeBoolean(s.workshop);
                b.writeBoolean(s.furnace);
                b.writeVarInt(s.crafters);
            }
        }

        static Orders read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            Component name = COMP.decode(b);
            List<OrderLine> lines = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--)
                lines.add(new OrderLine(Identifier.STREAM_CODEC.decode(b), b.readVarInt(), b.readVarInt(), COMP.decode(b), b.readInt()));
            List<ShopInfo> shops = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) shops.add(new ShopInfo(b.readUtf(), b.readBoolean(), b.readBoolean(), b.readVarInt()));
            return new Orders(pos, name, lines, shops);
        }
    }

    // ---- wave E+: trader caravan and bulletin board ----------------------------------------------

    /** Something the trader sells: a stack (or icon), price in Hearth Marks, display label, remaining &amp; max stock. */
    public record TradeOffer(ItemStack stack, int price, Component label, int remaining, int maxStock) {
        public boolean soldOut() { return remaining <= 0; }
    }

    /** A surplus the trader buys: item, total spare (warehouse + player), items per batch, marks paid per batch, and whether it is in high demand. */
    public record SellLine(ItemStack stack, int spare, int batchSize, int marksPerBatch, boolean demanded) {
        public SellLine(ItemStack stack, int spare, int batchSize, int marksPerBatch) {
            this(stack, spare, batchSize, marksPerBatch, false);
        }

        /** Legacy helper for 1-mark-per-N-items callers. */
        public int perMark() { return batchSize; }
    }

    public record Trade(BlockPos pos, Component trader, int marks, List<TradeOffer> offers, List<SellLine> sells,
                        int vendorIndex, boolean fairActive) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Trade> CODEC = StreamCodec.of(Trade::write, Trade::read);

        public Trade(BlockPos pos, Component trader, int marks, List<TradeOffer> offers, List<SellLine> sells) {
            this(pos, trader, marks, offers, sells, -1, false);
        }

        static void write(RegistryFriendlyByteBuf b, Trade v) {
            b.writeBlockPos(v.pos);
            COMP.encode(b, v.trader);
            b.writeVarInt(v.marks);
            b.writeVarInt(v.offers.size());
            for (TradeOffer o : v.offers) {
                ItemStack.OPTIONAL_STREAM_CODEC.encode(b, o.stack);
                b.writeVarInt(o.price);
                COMP.encode(b, o.label);
                b.writeVarInt(o.remaining);
                b.writeVarInt(o.maxStock);
            }
            b.writeVarInt(v.sells.size());
            for (SellLine l : v.sells) {
                ItemStack.OPTIONAL_STREAM_CODEC.encode(b, l.stack);
                b.writeVarInt(l.spare);
                b.writeVarInt(l.batchSize);
                b.writeVarInt(l.marksPerBatch);
                b.writeBoolean(l.demanded);
            }
            b.writeVarInt(v.vendorIndex);
            b.writeBoolean(v.fairActive);
        }

        static Trade read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            Component trader = COMP.decode(b);
            int marks = b.readVarInt();
            List<TradeOffer> offers = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--)
                offers.add(new TradeOffer(ItemStack.OPTIONAL_STREAM_CODEC.decode(b), b.readVarInt(), COMP.decode(b), b.readVarInt(), b.readVarInt()));
            List<SellLine> sells = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--)
                sells.add(new SellLine(ItemStack.OPTIONAL_STREAM_CODEC.decode(b), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readBoolean()));
            int vendorIdx = b.readVarInt();
            boolean fair = b.readBoolean();
            return new Trade(pos, trader, marks, offers, sells, vendorIdx, fair);
        }
    }

    // ---- Traveling Master in Tavern ------------------------------------------------------------

    /** One settlement resident selectable for +1 star training by the Traveling Master. */
    public record TrainCandidate(UUID id, Component name, Identifier profession, int currentAptitude, int boostedAptitude) {}

    /** Snapshot sent to open/refresh the Traveling Master's tavern dialog screen. */
    public record MasterDialog(int entityId, String archetypeId, Component masterName, Component roleTitle,
                               int look, Identifier outfitProfession, int stage,
                               Component speech, ItemStack treatPreview,
                               ItemStack errandItem, int errandNeed, int errandHave, Component errandDesc,
                               List<ItemStack> giftPreview, Component giftSummary,
                               Component trainSummary, List<TrainCandidate> candidates) {
        public static final StreamCodec<RegistryFriendlyByteBuf, MasterDialog> CODEC = StreamCodec.of(MasterDialog::write, MasterDialog::read);

        static void write(RegistryFriendlyByteBuf b, MasterDialog v) {
            b.writeVarInt(v.entityId);
            b.writeUtf(v.archetypeId, 32);
            COMP.encode(b, v.masterName);
            COMP.encode(b, v.roleTitle);
            b.writeInt(v.look);
            Identifier.STREAM_CODEC.encode(b, v.outfitProfession);
            b.writeVarInt(v.stage);
            COMP.encode(b, v.speech);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, v.treatPreview);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, v.errandItem);
            b.writeVarInt(v.errandNeed);
            b.writeVarInt(v.errandHave);
            COMP.encode(b, v.errandDesc);
            ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(b, v.giftPreview);
            COMP.encode(b, v.giftSummary);
            COMP.encode(b, v.trainSummary);
            b.writeVarInt(v.candidates.size());
            for (TrainCandidate c : v.candidates) {
                UUIDUtil.STREAM_CODEC.encode(b, c.id);
                COMP.encode(b, c.name);
                Identifier.STREAM_CODEC.encode(b, c.profession);
                b.writeVarInt(c.currentAptitude);
                b.writeVarInt(c.boostedAptitude);
            }
        }

        static MasterDialog read(RegistryFriendlyByteBuf b) {
            int eid = b.readVarInt();
            String arch = b.readUtf(32);
            Component name = COMP.decode(b);
            Component role = COMP.decode(b);
            int look = b.readInt();
            Identifier outfit = Identifier.STREAM_CODEC.decode(b);
            int stage = b.readVarInt();
            Component speech = COMP.decode(b);
            ItemStack treat = ItemStack.OPTIONAL_STREAM_CODEC.decode(b);
            ItemStack errItem = ItemStack.OPTIONAL_STREAM_CODEC.decode(b);
            int errNeed = b.readVarInt();
            int errHave = b.readVarInt();
            Component errDesc = COMP.decode(b);
            List<ItemStack> gifts = ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(b);
            Component giftSum = COMP.decode(b);
            Component trainSum = COMP.decode(b);
            List<TrainCandidate> cands = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) {
                cands.add(new TrainCandidate(UUIDUtil.STREAM_CODEC.decode(b), COMP.decode(b),
                        Identifier.STREAM_CODEC.decode(b), b.readVarInt(), b.readVarInt()));
            }
            return new MasterDialog(eid, arch, name, role, look, outfit, stage, speech, treat,
                    errItem, errNeed, errHave, errDesc, gifts, giftSum, trainSum, cands);
        }
    }

    public record QuestLine(int id, ItemStack icon, Component text, int progress, int count, boolean done, boolean claimed,
                            boolean canDeliver, Component reward) {}

    public record Board(BlockPos pos, Component name, List<QuestLine> quests) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Board> CODEC = StreamCodec.of(Board::write, Board::read);

        static void write(RegistryFriendlyByteBuf b, Board v) {
            b.writeBlockPos(v.pos);
            COMP.encode(b, v.name);
            b.writeVarInt(v.quests.size());
            for (QuestLine q : v.quests) {
                b.writeVarInt(q.id);
                ItemStack.OPTIONAL_STREAM_CODEC.encode(b, q.icon);
                COMP.encode(b, q.text);
                b.writeVarInt(q.progress);
                b.writeVarInt(q.count);
                b.writeBoolean(q.done);
                b.writeBoolean(q.claimed);
                b.writeBoolean(q.canDeliver);
                COMP.encode(b, q.reward);
            }
        }

        static Board read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            Component name = COMP.decode(b);
            List<QuestLine> out = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--)
                out.add(new QuestLine(b.readVarInt(), ItemStack.OPTIONAL_STREAM_CODEC.decode(b), COMP.decode(b), b.readVarInt(), b.readVarInt(),
                        b.readBoolean(), b.readBoolean(), b.readBoolean(), COMP.decode(b)));
            return new Board(pos, name, out);
        }
    }

    /** One project in the settlement's Build Queue (max 3). */
    public record QueuedBuild(UUID id, Identifier blueprintId, BlockPos origin, int facing,
                              int progress, int total, boolean active,
                              Component worker, Component status, int[] stock, boolean council) {
        public QueuedBuild(UUID id, Identifier blueprintId, BlockPos origin, int facing,
                           int progress, int total, boolean active,
                           Component worker, Component status, int[] stock) {
            this(id, blueprintId, origin, facing, progress, total, active, worker, status, stock, false);
        }
    }

    /** Construction Hammer / Construction Stake unified menu: Blueprints catalog + Build Queue (max 3). */
    public record ConstructionMenu(Component settlementName, int tierIndex, List<String> unlocked,
                                   List<int[]> blueprintStocks, List<QueuedBuild> queue,
                                   boolean openQueueTab, @org.jetbrains.annotations.Nullable BlockPos stakePos) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ConstructionMenu> CODEC =
                StreamCodec.of(ConstructionMenu::write, ConstructionMenu::read);

        static void write(RegistryFriendlyByteBuf b, ConstructionMenu v) {
            COMP.encode(b, v.settlementName);
            b.writeVarInt(v.tierIndex);
            b.writeVarInt(v.unlocked.size());
            for (String u : v.unlocked) b.writeUtf(u, 64);
            b.writeVarInt(v.blueprintStocks.size());
            for (int[] arr : v.blueprintStocks) {
                b.writeVarInt(arr.length);
                for (int x : arr) b.writeVarInt(x);
            }
            b.writeVarInt(v.queue.size());
            for (QueuedBuild q : v.queue) {
                b.writeUUID(q.id);
                Identifier.STREAM_CODEC.encode(b, q.blueprintId);
                b.writeBlockPos(q.origin);
                b.writeVarInt(q.facing);
                b.writeVarInt(q.progress);
                b.writeVarInt(q.total);
                b.writeBoolean(q.active);
                COMP.encode(b, q.worker);
                COMP.encode(b, q.status);
                b.writeVarInt(q.stock.length);
                for (int x : q.stock) b.writeVarInt(x);
                b.writeBoolean(q.council);
            }
            b.writeBoolean(v.openQueueTab);
            b.writeBoolean(v.stakePos != null);
            if (v.stakePos != null) b.writeBlockPos(v.stakePos);
        }

        static ConstructionMenu read(RegistryFriendlyByteBuf b) {
            Component name = COMP.decode(b);
            int tier = b.readVarInt();
            List<String> unlocked = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) unlocked.add(b.readUtf(64));
            List<int[]> bpStocks = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) {
                int len = b.readVarInt();
                int[] arr = new int[len];
                for (int k = 0; k < len; k++) arr[k] = b.readVarInt();
                bpStocks.add(arr);
            }
            List<QueuedBuild> queue = new ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) {
                UUID id = b.readUUID();
                Identifier bpId = Identifier.STREAM_CODEC.decode(b);
                BlockPos orig = b.readBlockPos();
                int facing = b.readVarInt(), prog = b.readVarInt(), tot = b.readVarInt();
                boolean act = b.readBoolean();
                Component worker = COMP.decode(b), status = COMP.decode(b);
                int slen = b.readVarInt();
                int[] st = new int[slen];
                for (int k = 0; k < slen; k++) st[k] = b.readVarInt();
                boolean council = b.readBoolean();
                queue.add(new QueuedBuild(id, bpId, orig, facing, prog, tot, act, worker, status, st, council));
            }
            boolean openQ = b.readBoolean();
            BlockPos stake = b.readBoolean() ? b.readBlockPos() : null;
            return new ConstructionMenu(name, tier, unlocked, bpStocks, queue, openQ, stake);
        }
    }

    // ---- Personal Settler Requests ("!") -------------------------------------------------------

    /** Snapshot sent to open the heartfelt personal request dialog for a resident. */
    public record PersonalRequest(
            int entityId,
            String requestId,
            int state,
            int kind,
            Component settlerName,
            Identifier profession,
            int look,
            boolean devoted,
            Component title,
            Component speech,
            Component taskDesc,
            ItemStack iconStack,
            int needCount,
            int haveCount,
            boolean blockReady,
            BlockPos anchorPos,
            ItemStack rewardGift,
            Component rewardStat,
            int rewardXp,
            int rewardRenown
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, PersonalRequest> CODEC =
                StreamCodec.of(PersonalRequest::write, PersonalRequest::read);

        public boolean canComplete() {
            return kind == io.github.operagtx.hearthholm.social.PersonalRequestCatalog.KIND_PLACE_BLOCK
                    ? blockReady
                    : haveCount >= needCount;
        }

        static void write(RegistryFriendlyByteBuf b, PersonalRequest v) {
            b.writeVarInt(v.entityId);
            b.writeUtf(v.requestId, 64);
            b.writeVarInt(v.state);
            b.writeVarInt(v.kind);
            COMP.encode(b, v.settlerName);
            Identifier.STREAM_CODEC.encode(b, v.profession);
            b.writeInt(v.look);
            b.writeBoolean(v.devoted);
            COMP.encode(b, v.title);
            COMP.encode(b, v.speech);
            COMP.encode(b, v.taskDesc);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, v.iconStack);
            b.writeVarInt(v.needCount);
            b.writeVarInt(v.haveCount);
            b.writeBoolean(v.blockReady);
            b.writeBlockPos(v.anchorPos);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, v.rewardGift);
            COMP.encode(b, v.rewardStat);
            b.writeVarInt(v.rewardXp);
            b.writeVarInt(v.rewardRenown);
        }

        static PersonalRequest read(RegistryFriendlyByteBuf b) {
            return new PersonalRequest(
                    b.readVarInt(),
                    b.readUtf(64),
                    b.readVarInt(),
                    b.readVarInt(),
                    COMP.decode(b),
                    Identifier.STREAM_CODEC.decode(b),
                    b.readInt(),
                    b.readBoolean(),
                    COMP.decode(b),
                    COMP.decode(b),
                    COMP.decode(b),
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(b),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readBoolean(),
                    b.readBlockPos(),
                    ItemStack.OPTIONAL_STREAM_CODEC.decode(b),
                    COMP.decode(b),
                    b.readVarInt(),
                    b.readVarInt()
            );
        }
    }

    // ---- Wave 7: Memorial Stone Dedication Screen ----------------------------------------------

    public record Memorial(BlockPos pos, boolean dedicated, @org.jetbrains.annotations.Nullable FallenHero current,
                           List<FallenHero> recentThree, boolean heroMoraleActive) {
        public static final StreamCodec<RegistryFriendlyByteBuf, Memorial> CODEC =
                StreamCodec.of(Memorial::write, Memorial::read);

        static void write(RegistryFriendlyByteBuf b, Memorial v) {
            b.writeBlockPos(v.pos);
            b.writeBoolean(v.dedicated);
            b.writeBoolean(v.current != null);
            if (v.current != null) FallenHero.STREAM_CODEC.encode(b, v.current);
            b.writeVarInt(v.recentThree.size());
            for (FallenHero h : v.recentThree) FallenHero.STREAM_CODEC.encode(b, h);
            b.writeBoolean(v.heroMoraleActive);
        }

        static Memorial read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            boolean ded = b.readBoolean();
            FallenHero cur = b.readBoolean() ? FallenHero.STREAM_CODEC.decode(b) : null;
            int n = b.readVarInt();
            List<FallenHero> recent = new ArrayList<>(n);
            for (int i = 0; i < n; i++) recent.add(FallenHero.STREAM_CODEC.decode(b));
            boolean morale = b.readBoolean();
            return new Memorial(pos, ded, cur, recent, morale);
        }
    }

    // ---- Wave N9: Expedition Table Screen -------------------------------------------------------

    public record ExpeditionDest(
            String id,
            int danger,
            int durationDays,
            int recommendedPower,
            int minTier,
            int color,
            boolean unlocked
    ) {
        static void write(RegistryFriendlyByteBuf b, ExpeditionDest d) {
            b.writeUtf(d.id, 64);
            b.writeVarInt(d.danger);
            b.writeVarInt(d.durationDays);
            b.writeVarInt(d.recommendedPower);
            b.writeVarInt(d.minTier);
            b.writeInt(d.color);
            b.writeBoolean(d.unlocked);
        }

        static ExpeditionDest read(RegistryFriendlyByteBuf b) {
            return new ExpeditionDest(b.readUtf(64), b.readVarInt(), b.readVarInt(), b.readVarInt(),
                    b.readVarInt(), b.readInt(), b.readBoolean());
        }
    }

    public record ExpeditionCandidate(
            UUID uuid,
            SettlerProfile profile,
            Identifier profession,
            int level,
            int equipAndStats,
            int hp,
            int maxHp
    ) {
        static void write(RegistryFriendlyByteBuf b, ExpeditionCandidate c) {
            UUIDUtil.STREAM_CODEC.encode(b, c.uuid);
            SettlerProfile.STREAM_CODEC.encode(b, c.profile);
            Identifier.STREAM_CODEC.encode(b, c.profession);
            b.writeVarInt(c.level);
            b.writeVarInt(c.equipAndStats);
            b.writeVarInt(c.hp);
            b.writeVarInt(c.maxHp);
        }

        static ExpeditionCandidate read(RegistryFriendlyByteBuf b) {
            return new ExpeditionCandidate(
                    UUIDUtil.STREAM_CODEC.decode(b),
                    SettlerProfile.STREAM_CODEC.decode(b),
                    Identifier.STREAM_CODEC.decode(b),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readVarInt(),
                    b.readVarInt());
        }
    }

    public record ActiveExpedition(
            UUID id,
            String destination,
            int state,
            long remainingTicks,
            long totalTicks,
            List<String> memberNames
    ) {
        static void write(RegistryFriendlyByteBuf b, ActiveExpedition e) {
            UUIDUtil.STREAM_CODEC.encode(b, e.id);
            b.writeUtf(e.destination, 64);
            b.writeVarInt(e.state);
            b.writeVarLong(e.remainingTicks);
            b.writeVarLong(e.totalTicks);
            b.writeVarInt(e.memberNames.size());
            for (String s : e.memberNames) b.writeUtf(s, 64);
        }

        static ActiveExpedition read(RegistryFriendlyByteBuf b) {
            UUID id = UUIDUtil.STREAM_CODEC.decode(b);
            String dest = b.readUtf(64);
            int st = b.readVarInt();
            long rem = b.readVarLong();
            long tot = b.readVarLong();
            int n = b.readVarInt();
            List<String> names = new ArrayList<>(n);
            for (int i = 0; i < n; i++) names.add(b.readUtf(64));
            return new ActiveExpedition(id, dest, st, rem, tot, names);
        }
    }

    public record ExpeditionBoard(
            BlockPos tablePos,
            Component settlementName,
            int settlementTier,
            int maxActive,
            int refreshDaysLeft,
            List<ExpeditionDest> destinations,
            List<ExpeditionCandidate> candidates,
            List<ActiveExpedition> active,
            List<io.github.operagtx.hearthholm.expedition.Expedition.HistoryEntry> history
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ExpeditionBoard> CODEC =
                StreamCodec.of(ExpeditionBoard::write, ExpeditionBoard::read);

        static void write(RegistryFriendlyByteBuf b, ExpeditionBoard v) {
            b.writeBlockPos(v.tablePos);
            COMP.encode(b, v.settlementName);
            b.writeVarInt(v.settlementTier);
            b.writeVarInt(v.maxActive);
            b.writeVarInt(v.refreshDaysLeft);
            b.writeVarInt(v.destinations.size());
            for (ExpeditionDest d : v.destinations) ExpeditionDest.write(b, d);
            b.writeVarInt(v.candidates.size());
            for (ExpeditionCandidate c : v.candidates) ExpeditionCandidate.write(b, c);
            b.writeVarInt(v.active.size());
            for (ActiveExpedition a : v.active) ActiveExpedition.write(b, a);
            b.writeVarInt(v.history.size());
            for (var h : v.history) io.github.operagtx.hearthholm.expedition.Expedition.HistoryEntry.STREAM_CODEC.encode(b, h);
        }

        static ExpeditionBoard read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            Component name = COMP.decode(b);
            int tier = b.readVarInt();
            int maxAct = b.readVarInt();
            int ref = b.readVarInt();
            int dn = b.readVarInt();
            List<ExpeditionDest> dests = new ArrayList<>(dn);
            for (int i = 0; i < dn; i++) dests.add(ExpeditionDest.read(b));
            int cn = b.readVarInt();
            List<ExpeditionCandidate> cands = new ArrayList<>(cn);
            for (int i = 0; i < cn; i++) cands.add(ExpeditionCandidate.read(b));
            int an = b.readVarInt();
            List<ActiveExpedition> act = new ArrayList<>(an);
            for (int i = 0; i < an; i++) act.add(ActiveExpedition.read(b));
            int hn = b.readVarInt();
            List<io.github.operagtx.hearthholm.expedition.Expedition.HistoryEntry> hist = new ArrayList<>(hn);
            for (int i = 0; i < hn; i++) hist.add(io.github.operagtx.hearthholm.expedition.Expedition.HistoryEntry.STREAM_CODEC.decode(b));
            return new ExpeditionBoard(pos, name, tier, maxAct, ref, dests, cands, act, hist);
        }
    }

    // ---- Wave G3: Neighbour Villages & Elder/Messenger Screens ---------------------------------

    public record VillageOffer(int index, boolean buyFromVillage, ItemStack stack, int marks, int stockLeft, int maxStock) {
        static void write(RegistryFriendlyByteBuf b, VillageOffer o) {
            b.writeVarInt(o.index);
            b.writeBoolean(o.buyFromVillage);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, o.stack);
            b.writeVarInt(o.marks);
            b.writeVarInt(o.stockLeft);
            b.writeVarInt(o.maxStock);
        }

        static VillageOffer read(RegistryFriendlyByteBuf b) {
            return new VillageOffer(
                    b.readVarInt(), b.readBoolean(), ItemStack.OPTIONAL_STREAM_CODEC.decode(b),
                    b.readVarInt(), b.readVarInt(), b.readVarInt());
        }
    }

    public record VillageResidentOption(UUID id, Component name, Identifier profession, int level) {
        static void write(RegistryFriendlyByteBuf b, VillageResidentOption r) {
            UUIDUtil.STREAM_CODEC.encode(b, r.id);
            COMP.encode(b, r.name);
            Identifier.STREAM_CODEC.encode(b, r.profession);
            b.writeVarInt(r.level);
        }

        static VillageResidentOption read(RegistryFriendlyByteBuf b) {
            return new VillageResidentOption(UUIDUtil.STREAM_CODEC.decode(b), COMP.decode(b),
                    Identifier.STREAM_CODEC.decode(b), b.readVarInt());
        }
    }

    public record VillageElder(
            int entityId,
            Component elderName,
            int elderLook,
            Component villageName,
            Component kindLabel,
            int relation,
            boolean ally,
            boolean ruins,
            boolean hasSettlement,
            Component settlementName,
            int playerMarks,
            boolean tradeBlocked,
            List<VillageOffer> offers,
            ItemStack reqItem,
            int reqHave,
            int reqMarks,
            boolean reqScroll,
            int reqDaysLeft,
            Identifier specialistProf,
            boolean canExchange,
            boolean exchangeSeasonUsed,
            int exchangeMarks,
            int allianceGiftMarks,
            List<VillageResidentOption> myResidents
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, VillageElder> CODEC =
                StreamCodec.of(VillageElder::write, VillageElder::read);

        static void write(RegistryFriendlyByteBuf b, VillageElder v) {
            b.writeVarInt(v.entityId);
            COMP.encode(b, v.elderName);
            b.writeInt(v.elderLook);
            COMP.encode(b, v.villageName);
            COMP.encode(b, v.kindLabel);
            b.writeVarInt(v.relation);
            b.writeBoolean(v.ally);
            b.writeBoolean(v.ruins);
            b.writeBoolean(v.hasSettlement);
            COMP.encode(b, v.settlementName);
            b.writeVarInt(v.playerMarks);
            b.writeBoolean(v.tradeBlocked);
            b.writeVarInt(v.offers.size());
            for (VillageOffer o : v.offers) VillageOffer.write(b, o);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, v.reqItem);
            b.writeVarInt(v.reqHave);
            b.writeVarInt(v.reqMarks);
            b.writeBoolean(v.reqScroll);
            b.writeVarInt(v.reqDaysLeft);
            Identifier.STREAM_CODEC.encode(b, v.specialistProf);
            b.writeBoolean(v.canExchange);
            b.writeBoolean(v.exchangeSeasonUsed);
            b.writeVarInt(v.exchangeMarks);
            b.writeVarInt(v.allianceGiftMarks);
            b.writeVarInt(v.myResidents.size());
            for (VillageResidentOption r : v.myResidents) VillageResidentOption.write(b, r);
        }

        static VillageElder read(RegistryFriendlyByteBuf b) {
            int eid = b.readVarInt();
            Component en = COMP.decode(b);
            int look = b.readInt();
            Component vn = COMP.decode(b);
            Component kl = COMP.decode(b);
            int rel = b.readVarInt();
            boolean ally = b.readBoolean();
            boolean ruins = b.readBoolean();
            boolean hasSt = b.readBoolean();
            Component stName = COMP.decode(b);
            int marks = b.readVarInt();
            boolean blocked = b.readBoolean();
            int on = b.readVarInt();
            List<VillageOffer> offers = new ArrayList<>(on);
            for (int i = 0; i < on; i++) offers.add(VillageOffer.read(b));
            ItemStack req = ItemStack.OPTIONAL_STREAM_CODEC.decode(b);
            int rHave = b.readVarInt(), rMarks = b.readVarInt();
            boolean rScroll = b.readBoolean();
            int rDays = b.readVarInt();
            Identifier sp = Identifier.STREAM_CODEC.decode(b);
            boolean canEx = b.readBoolean(), exUsed = b.readBoolean();
            int exMarks = b.readVarInt(), allyGift = b.readVarInt();
            int rn = b.readVarInt();
            List<VillageResidentOption> res = new ArrayList<>(rn);
            for (int i = 0; i < rn; i++) res.add(VillageResidentOption.read(b));
            return new VillageElder(eid, en, look, vn, kl, rel, ally, ruins, hasSt, stName, marks, blocked,
                    offers, req, rHave, rMarks, rScroll, rDays, sp, canEx, exUsed, exMarks, allyGift, res);
        }
    }

    public record VillageMessenger(
            int entityId,
            Component messengerName,
            int messengerLook,
            Component villageName,
            Component kindLabel,
            int distanceBlocks,
            int hoursLeft,
            boolean alreadyAccepted
    ) {
        public static final StreamCodec<RegistryFriendlyByteBuf, VillageMessenger> CODEC =
                StreamCodec.of(VillageMessenger::write, VillageMessenger::read);

        static void write(RegistryFriendlyByteBuf b, VillageMessenger v) {
            b.writeVarInt(v.entityId);
            COMP.encode(b, v.messengerName);
            b.writeInt(v.messengerLook);
            COMP.encode(b, v.villageName);
            COMP.encode(b, v.kindLabel);
            b.writeVarInt(v.distanceBlocks);
            b.writeVarInt(v.hoursLeft);
            b.writeBoolean(v.alreadyAccepted);
        }

        static VillageMessenger read(RegistryFriendlyByteBuf b) {
            return new VillageMessenger(
                    b.readVarInt(), COMP.decode(b), b.readInt(), COMP.decode(b), COMP.decode(b),
                    b.readVarInt(), b.readVarInt(), b.readBoolean());
        }
    }

    /** Wave W1: the research table screen - finished research, the queue, the head's progress and warehouse counts per cost key. */
    public record LabView(BlockPos table, List<String> done, List<String> queue, float progress, boolean paid,
                          boolean hasEngineer, Component engineer, List<String> stockKeys, List<Integer> stockCounts) {
        public static final StreamCodec<RegistryFriendlyByteBuf, LabView> CODEC = StreamCodec.of(LabView::write, LabView::read);

        static void write(RegistryFriendlyByteBuf b, LabView v) {
            b.writeBlockPos(v.table);
            b.writeVarInt(v.done.size());
            for (String s : v.done) b.writeUtf(s);
            b.writeVarInt(v.queue.size());
            for (String s : v.queue) b.writeUtf(s);
            b.writeFloat(v.progress);
            b.writeBoolean(v.paid);
            b.writeBoolean(v.hasEngineer);
            COMP.encode(b, v.engineer);
            b.writeVarInt(v.stockKeys.size());
            for (int i = 0; i < v.stockKeys.size(); i++) {
                b.writeUtf(v.stockKeys.get(i));
                b.writeVarInt(v.stockCounts.get(i));
            }
        }

        static LabView read(RegistryFriendlyByteBuf b) {
            BlockPos table = b.readBlockPos();
            List<String> done = new java.util.ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) done.add(b.readUtf());
            List<String> queue = new java.util.ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) queue.add(b.readUtf());
            float progress = b.readFloat();
            boolean paid = b.readBoolean();
            boolean hasEngineer = b.readBoolean();
            Component engineer = COMP.decode(b);
            List<String> keys = new java.util.ArrayList<>();
            List<Integer> counts = new java.util.ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) { keys.add(b.readUtf()); counts.add(b.readVarInt()); }
            return new LabView(table, done, queue, progress, paid, hasEngineer, engineer, keys, counts);
        }

        public int stock(String key) {
            int i = stockKeys.indexOf(key);
            return i < 0 ? 0 : stockCounts.get(i);
        }
    }
}
