package io.github.operagtx.hearthholm.core;

/**
 * Wave F: every tunable number of the game economy in one place (see DESIGN.md "Баланс" for the reasoning).
 * Plain constants on purpose: change them here and rebuild. Raid timing lives in {@code ThreatConfig} (config file).
 */
public final class Balance {
    // R7
    public static int PERK_LEVEL_1 = 3, PERK_LEVEL_2 = 5, PERK_COST_1 = 25, PERK_COST_2 = 100;
    public static int NET_RANGE = 8, NET_CATCH_TICKS = 1200, NET_SLOTS = 9, TREASURE_PERCENT = 15;
    public static int FARM_GROWTH_PERCENT = 20, FARM_BOUNTY_PERCENT = 10;
    public static int HUNT_RANGE_PERCENT = 150, HUNT_EXTRA_MEAT = 1, BUTCHER_EXTRA = 1;
    public static int DOG_HEALTH = 30, DOG_DAMAGE = 4, DOG_FETCH_RADIUS = 8, DOG_REST_TICKS = 2400;
    public static int THRIFT_PERCENT = 15, DOUBLE_PERCENT = 20, FEAST_REGEN_TICKS = 100;
    public static int BODYGUARD_PERCENT = 25, BODYGUARD_RADIUS = 8, OATH_HEALTH = 4;
    public static int DASH_MIN = 4, DASH_MAX = 10, DASH_DAMAGE = 2, DASH_COOLDOWN_TICKS = 160;
    public static int BANNER_RADIUS = 10, BANNER_PERCENT = 20;
    public static int ARROW_SAVE_PERCENT = 25, ARROW_PICKUP_RADIUS = 16;
    public static int BLAST_EVERY = 3, BLAST_RADIUS_X10 = 25, BLAST_DAMAGE = 5;
    public static int BUILDER_FAST_PERCENT = 25, BUILDER_THRIFT_PERCENT = 10;
    public static int HAULER_SPEED_PERCENT = 20, HAULER_BAG_SLOTS = 9;
    public static int MEDIC_THRESHOLD = 90, MEDIC_PERCENT = 50, LAST_CHANCE_RADIUS = 16, LAST_CHANCE_HEALTH = 6;
    private Balance() {}

    /** Optional override file {@code config/hearthholm.json}: every field below by name; missing keys keep the defaults. */
    public static void load() {
        if (defaults == null) defaults = toJson();   // the code's own defaults, before any file is applied
        java.nio.file.Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("hearthholm.json");
        try {
            if (java.nio.file.Files.exists(file)) {
                var parsed = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8));
                if (parsed.isJsonObject()) {
                    var o = parsed.getAsJsonObject();
                    int ver = o.has("CONFIG_VERSION") ? o.get("CONFIG_VERSION").getAsInt() : 1;
                    if (ver < CONFIG_VERSION) {
                        java.nio.file.Files.move(file, file.resolveSibling("hearthholm.json.v" + ver + ".bak"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        io.github.operagtx.hearthholm.Hearthholm.LOG.info("hearthholm.json is from an older version ({}): kept as a .bak file, the new defaults are used", ver);
                    } else {
                        // wave R4: a value still equal to the default it was written with was never edited by the owner, so a
                        // changed default in a newer mod version wins; only values the owner changed by hand are applied
                        com.google.gson.JsonObject was = o.has("_defaults") && o.get("_defaults").isJsonObject() ? o.getAsJsonObject("_defaults") : null;
                        if (was != null) for (String k : was.keySet()) if (o.has(k) && o.get(k).equals(was.get(k))) o.remove(k);
                        apply(o);
                    }
                }
            }
            java.nio.file.Files.createDirectories(file.getParent());
            com.google.gson.JsonObject out = toJson();
            out.add("_defaults", defaults);
            java.nio.file.Files.writeString(file, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(out), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception ex) {
            io.github.operagtx.hearthholm.Hearthholm.LOG.warn("Cannot read hearthholm.json, using default balance", ex);
        }
    }

    private static com.google.gson.JsonObject defaults;

    /** Current values of every tunable (int or int[] field), keyed by field name. */
    public static com.google.gson.JsonObject toJson() {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("CONFIG_VERSION", CONFIG_VERSION);
        try {
            for (java.lang.reflect.Field f : Balance.class.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) || !java.lang.reflect.Modifier.isPublic(f.getModifiers())) continue;
                if (f.getType() == int.class) o.addProperty(f.getName(), f.getInt(null));
                else if (f.getType() == int[].class) {
                    com.google.gson.JsonArray a = new com.google.gson.JsonArray();
                    for (int v : (int[]) f.get(null)) a.add(v);
                    o.add(f.getName(), a);
                }
            }
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return o;
    }

    /** Applies the known keys of {@code o}; wrong types or array lengths are skipped. Returns the number of values changed. */
    public static int apply(com.google.gson.JsonObject o) {
        int n = 0;
        for (java.lang.reflect.Field f : Balance.class.getDeclaredFields()) {
            if (!java.lang.reflect.Modifier.isStatic(f.getModifiers()) || !java.lang.reflect.Modifier.isPublic(f.getModifiers()) || !o.has(f.getName())) continue;
            try {
                var v = o.get(f.getName());
                if (f.getType() == int.class && v.isJsonPrimitive()) {
                    int nv = v.getAsInt();
                    if (nv != f.getInt(null)) { f.setInt(null, nv); n++; }
                } else if (f.getType() == int[].class && v.isJsonArray()) {
                    int[] cur = (int[]) f.get(null);
                    var a = v.getAsJsonArray();
                    if (a.size() != cur.length) continue;
                    int[] next = new int[cur.length];
                    for (int i = 0; i < next.length; i++) next[i] = a.get(i).getAsInt();
                    if (!java.util.Arrays.equals(cur, next)) { System.arraycopy(next, 0, cur, 0, next.length); n++; }
                }
            } catch (Exception ignored) {
                // malformed entry: keep the default
            }
        }
        return n;
    }

    // ---- settlement growth: renown needed per tier (camp, hamlet, village, town, city), residents and radius per tier
    public static int[] TIER_RENOWN = {0, 60, 300, 1000, 3000};
    public static int[] TIER_POP = {2, 5, 10, 16, 24};
    public static int[] TIER_RADIUS = {40, 56, 72, 88, 104};

    // ---- hiring and festival (paid in nutrition points of food)
    public static int HIRE_BASE = 10, HIRE_PER_RESIDENT = 5;
    public static int FESTIVAL_COST_PER_RESIDENT = 4, FESTIVAL_RENOWN_BASE = 10;

    // ---- raids: strength = base + renown/RENOWN_DIV + stacks/STACKS_DIV + residents/POP_DIV, capped per tier
    public static int RAID_BASE = 3, RAID_RENOWN_DIV = 250, RAID_STACKS_DIV = 10, RAID_POP_DIV = 2;
    public static int[] RAID_CAP_BY_TIER = {3, 5, 8, 14, 24};
    public static int RAID_WIN_RENOWN_BASE = 20, RAID_WIN_RENOWN_PER_STRENGTH = 5, RAID_WIN_MARKS_BASE = 2;

    // ---- caravan prices in hearth marks
    public static int PRICE_SEEDS = 2, PRICE_SEEDS_RARE = 3, PRICE_SAPLING = 5;
    public static int PRICE_BLUEPRINT_BASE = 15, PRICE_BLUEPRINT_PER_TIER = 10, PRICE_RARE_HIRE = 30;
    public static int PRICE_ENCHANTED_BOOK = 50, PRICE_COLLECTOR_EGG = 100;

    // ---- wave N4: caravan archetypes, tiered offer counts, price variance, demand & fair
    public static int[] CARAVAN_OFFERS_BY_TIER = {0, 8, 11, 14, 16};
    public static int CARAVAN_PRICE_VARIANCE_PERCENT = 15;
    public static int CARAVAN_DEMAND_COUNT = 2, CARAVAN_DEMAND_BONUS_PERCENT = 50;
    public static int FAIR_STAY_PERCENT = 200, FAIR_MAX_VENDORS = 3, FAIR_SELL_BONUS_PERCENT = 20, FAIR_RENOWN = 10;
    public static int MOOD_FAIR = 4;
    public static int CARAVAN_MAX_ANIMALS_PER_VISIT = 4;     // wave N7.5: animals the player may buy during one caravan visit

    // ---- wave N7: four seasons, crop growth multipliers, winter heating, hunger & readiness
    public static int SEASONS_ENABLED = 1, SEASON_LENGTH_DAYS = 7, SEASON_START_OFFSET_DAYS = 0;
    public static int[] SEASON_GROWTH_PERCENT = {125, 100, 70, 0};
    public static int SEASON_GREENHOUSE_WINTER_PERCENT = 50;
    public static int HEAT_PER_HOUSE_PER_DAY = 1200, WINTER_FOOD_PER_RESIDENT_DAY = 32;
    public static int WINTER_HUNGER_PERCENT = 115, COLD_HUNGER_PERCENT = 130;
    public static int WINTER_HERD_BREED_PERCENT = 50, WINTER_FISH_CATCH_PERCENT = 70;
    public static int MOOD_WARM_HOME = 3, MOOD_COLD = -6, MOOD_SPRING = 2, MOOD_WINTER_GLOOM = -1;
    // wave N7.5: vanilla winter (snowfall + snow layers) instead of HUD/particles
    public static int WINTER_TEMP_DROP = 80;                       // hundredths of a degree: biome temperature minus 0.80 in winter (only biomes with precipitation)
    public static int WINTER_SNOW_DAY_CHANCE_PERCENT = 60;         // chance per winter day that a snowfall starts when it is not raining
    public static int WINTER_SNOW_MIN_TICKS = 6000, WINTER_SNOW_MAX_TICKS = 12000;
    public static int WINTER_SNOW_COLUMNS_PER_SECOND = 6, WINTER_SNOW_MAX_LAYERS = 2;   // settlement boost on top of vanilla accumulation
    public static int SPRING_MELT_COLUMNS_PER_SECOND = 24, SPRING_MELT_RADIUS = 48;     // per settlement and per player
    public static int SEASON_ANNOUNCE_ENABLED = 1;                 // chat tip + warning one day before winter + join action bar

    // ---- wave N8: families, romance, births, children & elders
    public static int FAMILY_ROMANCE_AFFINITY = 70, FAMILY_ENGAGE_DAYS = 2, FAMILY_BIRTH_CHANCE_PERCENT = 20, FAMILY_MAX_CHILDREN = 3;
    public static int FAMILY_CHILD_DAYS = 10, FAMILY_ELDER_DAYS = 60, FAMILY_ELDER_CHANCE_PERCENT = 10, FAMILY_ELDER_WORK_PERCENT = 80;
    public static int FAMILY_BIRTH_FOOD_PER_RESIDENT_DAY = 24;
    // ---- wave F1: seasonal festivals (day FESTIVAL_DAY of every season; times are ticks of the day, 0 = sunrise)
    public static int FESTIVAL_DAY = 4, FESTIVAL_MIN_TIER = 1, FESTIVAL_MIN_RESIDENTS = 5, FESTIVAL_RENOWN = 10;
    public static int FESTIVAL_ACTIVE_TOD = 6000, FESTIVAL_FEAST_TOD = 12000, FESTIVAL_END_TOD = 14500;   // morning prep -> noon: activity -> dusk: feast -> end
    public static int FESTIVAL_DECOR_CAP = 24, FESTIVAL_DECOR_RADIUS = 5;
    public static int MOOD_FESTIVAL_DAY = 8, MOOD_HEARTH_NIGHT = 14, MOOD_HEARTH_CHILD = 6, MOOD_FESTIVAL_CHAMPION = 10, MOOD_FESTIVAL_GIFT = 6, MOOD_FESTIVAL_FEAST = 4;
    public static int FESTIVAL_ROMANCE_DISCOUNT = 20, FESTIVAL_WEDDING_CHANCE_MULT = 2;   // Sowing day: courtship starts this many affinity points earlier, births twice as likely
    public static int FESTIVAL_RACE_START_TOD = 8000, FESTIVAL_RACE_TICKS = 1800, FESTIVAL_RACE_MARKS = 5, FESTIVAL_RACE_RENOWN = 5;
    public static int FESTIVAL_CONTEST_POINTS_PER_MARK = 8, FESTIVAL_CONTEST_VARIETY_POINTS = 10;
    public static int FESTIVAL_CONTEST_POINTS_PER_RENOWN = 16, FESTIVAL_CONTEST_RENOWN_CAP = 40, FESTIVAL_FARM_POINTS_PER_RENOWN = 40, FESTIVAL_FARM_RENOWN_CAP = 20;
    public static int FESTIVAL_HANDIN_RANGE = 8;

    public static int MOOD_MARRIED = 6, MOOD_COURTING = 3, MOOD_HEARTBROKEN = -6, MOOD_GROWN_UP = 6, MOOD_STORIES = 3, MOOD_WIDOWED = -8, MOOD_LOST_PARENT = -6;

    // ---- wave N9: world expeditions
    public static int EXPEDITION_REFRESH_DAYS = 3, EXPEDITION_MAX_ACTIVE = 2, EXPEDITION_MAX_PARTY = 4;
    public static int EXPEDITION_DEATH_CHANCE_PERCENT = 15, EXPEDITION_MIN_CHANCE = 10, EXPEDITION_MAX_CHANCE = 95;
    public static int EXPEDITION_HP_MIN_PERCENT = 30, EXPEDITION_HP_MAX_PERCENT = 90;
    public static int EXPEDITION_SUCCESS_XP_BASE = 25, EXPEDITION_FAIL_XP_BASE = 12, EXPEDITION_HISTORY_LIMIT = 5;
    public static int MOOD_EXPEDITION_VICTORY = 6, MOOD_EXPEDITION_FAIL = -4;

    // ---- traveling master in tavern (period in days, stay duration in ticks, stat points granted per training = +1 star)
    public static int MASTER_PERIOD_DAYS = 5, MASTER_STAY_TICKS = 18000, MASTER_TRAIN_STAT_BONUS = 2, MASTER_TRAIN_XP = 50;

    // ---- personal settler requests ("!" above a resident -> trait "Devoted" + personal stat & gift)
    public static int PERSONAL_REQUEST_MAX_ACTIVE = 2, PERSONAL_REQUEST_INTERVAL_TICKS = 6000;
    public static int PERSONAL_REQUEST_EXPIRE_TICKS = 48000, PERSONAL_REQUEST_COOLDOWN_TICKS = 24000;
    public static int PERSONAL_REQUEST_BLOCK_RADIUS = 8, PERSONAL_REQUEST_XP = 40, PERSONAL_REQUEST_RENOWN = 10;

    // ---- mentorship (level 5+ veteran teaching a level 1 novice nearby) & fallen heroes cemetery
    public static int MENTOR_MIN_LEVEL = 5, MENTOR_APPRENTICE_MAX_LEVEL = 1, MENTOR_RADIUS = 12, MENTOR_XP_PERCENT = 200;
    public static int FALLEN_COMRADES_DMG_PERCENT = 12, FALLEN_COMRADES_ARMOR = 2, MEMORIAL_RENOWN = 15;
    public static int MEMORIAL_VISIT_MIN_DAYS = 1, MEMORIAL_VISIT_MAX_DAYS = 4, MEMORIAL_VISIT_DURATION_TICKS = 140, MEMORIAL_VISIT_REACH_X10 = 30;

    // ---- wave 8: archer kiting/stealth, cavalry tethering, barracks recovery
    public static int ARCHER_KITE_TRIGGER_X10 = 22, ARCHER_KITE_DISTANCE = 6, ARCHER_STEALTH_LEVEL = 3;
    public static int CAVALRY_TETHER_RADIUS = 24;
    public static int BARRACKS_HUNGRY_HEAL_X100 = 40;

    // ---- bulletin board rewards
    public static int QUEST_BRING_MARKS_BASE = 3, QUEST_BRING_MARKS_DIV = 4;
    public static int QUEST_BRING_RENOWN_BASE = 12, QUEST_BRING_RENOWN_DIV = 2;
    public static int QUEST_KILL_MARKS_BASE = 6, QUEST_KILL_RENOWN_BASE = 20, QUEST_KILL_RENOWN_PER_MOB = 4;

    // ---- mood thoughts: value (and duration in ticks where it is shared by several callers)
    public static int MOOD_FESTIVAL = 12, MOOD_TASTY_MEAL = 8, MOOD_TAVERN_EVENING = 8, MOOD_TAVERN_MEAL = 6;
    public static int MOOD_STREET = 6, MOOD_FRIEND = 5, MOOD_QUARREL = -6, MOOD_KNIGHTED = 10, MOOD_PROUD = 6;
    public static int MOOD_COMRADES = 4, MOOD_PATCHED = 3, MOOD_HELD_LINE = 10, MOOD_RAID_LOSSES = -10, MOOD_PERSONAL_HELPED = 8;
    public static int MOOD_MENTORING = 6, MOOD_MENTORED = 6, MOOD_FOR_THE_FALLEN = 10, MOOD_MEMORIAL_RESPECT = 4;

    // ---- wave I1: builder pace (ticks standing at a block before it is placed, minus a percent bonus per level above 1)
    public static int BUILD_DELAY_TICKS = 26, BUILD_SKILL_PERCENT_PER_LEVEL = 8;
    /** Extended reach (tenths of a block) for builders placing/clearing roofs, chimneys and upper stories without circling the house. */
    public static int BUILDER_REACH_HORIZONTAL_X10 = 75, BUILDER_REACH_VERTICAL_X10 = 105;

    // ---- wave I1: mining (torch spacing in dug steps, vein size cap, break pace and skill bonus, work-time XP)
    public static int MINE_TORCH_EVERY_SPIRAL = 6, MINE_TORCH_EVERY_TUNNEL = 8, MINE_VEIN_CAP = 32;
    /** Wave M2: side branches of a tunnel start every {@code MINE_BRANCH_EVERY} cells and are {@code MINE_BRANCH_LENGTH} long (was 6: he dug too little to the sides). */
    public static int MINE_BRANCH_EVERY = 4, MINE_BRANCH_LENGTH = 12;
    /** Wave G0: the mine bottom of a new or old site without an explicit world Y: this many blocks below the marker. */
    public static int MINE_DEFAULT_DEPTH = 24;
    /** Settlers need this percent of a player's time per block (swings, repositioning), minus a bonus per level above 1. */
    public static int BREAK_PACE_PERCENT = 150, BREAK_SKILL_PERCENT_PER_LEVEL = 4;
    /** XP curve for every profession: cumulative XP for levels 1..5. One point per XP_WORK_TICKS ticks of active work. */
    public static int[] LEVEL_XP = {0, 150, 450, 900, 1425};   // wave L0: levels 1.5x slower than before ({0, 100, 300, 600, 950})
    public static int XP_WORK_TICKS = 110, XP_ACTION_PERCENT = 10;

    // ---- wave K2: the civilian workday, the end-of-shift unload and the miner's pace
    /** The workday starts at sunrise (tick 0 = 06:00, when undead begin to burn) and lasts this percent of the 12000 daylight ticks (75 = until ~15:00). */
    public static int WORKDAY_START_TICK = 0, WORKDAY_DAYLIGHT_PERCENT = 93;   // R4 (owner): 75 -> 93, walking to work ate the day
    /** At the end of the shift a settler keeps this many food items (plus tools, weapons and armour) and deposits everything else. */
    public static int SHIFT_END_KEEP_FOOD = 2;
    /** Wave M1: the miner stays underground for hours, so he keeps more food at shift end; and how many filler stacks' worth of blocks (items) he keeps. */
    public static int SHIFT_END_KEEP_FOOD_MINER = 8, SHIFT_END_KEEP_FILLER_MINER = 64;
    /** The miner needs this percent of the usual time per block at level 1 and reaches the usual pace at {@code MINER_FULL_PACE_LEVEL}. */
    public static int MINER_SLOW_PERCENT_AT_LEVEL1 = 200, MINER_FULL_PACE_LEVEL = 5;
    /** R5 (owner): the miner's ore sense - from ORE_SENSE_LEVEL he feels coal, iron, copper, redstone and lapis within ORE_SENSE_RADIUS blocks,
     *  from ORE_SENSE_RARE_LEVEL also diamond, emerald and gold, and digs a stair tunnel to the vein; a new look around every ORE_SENSE_INTERVAL ticks. */
    public static int ORE_SENSE_LEVEL = 3, ORE_SENSE_RARE_LEVEL = 5, ORE_SENSE_RADIUS = 15, ORE_SENSE_INTERVAL = 100, ORE_SENSE_MAX_STEPS = 40;
    /** R6 (owner): the miner's stone golem - health, blow, cargo slots; it hauls when this few slots are free; teleports to its miner beyond GOLEM_TELEPORT blocks. */
    /** An idle settler further than this from its work site walks back before waiting (no "tending the herd" in the warehouse). */
    public static int IDLE_RETURN_DISTANCE = 10;
    public static int GOLEM_HEALTH = 60, GOLEM_DAMAGE = 7, GOLEM_CARGO_SLOTS = 18, GOLEM_HAUL_FREE_SLOTS = 6, GOLEM_TELEPORT = 20, GOLEM_DEFEND_RADIUS = 10;
    /** R6: a crumbled golem comes back with iron (GOLEM_REPAIR_HP_IRON health per ingot) and stone (GOLEM_REPAIR_HP_STONE); the smith brings GOLEM_REPAIR_IRON + GOLEM_REPAIR_STONE. */
    public static int GOLEM_REPAIR_HP_IRON = 15, GOLEM_REPAIR_HP_STONE = 4, GOLEM_REPAIR_IRON = 2, GOLEM_REPAIR_STONE = 8;
    /** R6 (owner): iron traps - snap damage, bleeding every TRAP_BLEED_TICKS while held; mobs with more max health than TRAP_MAX_HOLD_HEALTH only take the snap. */
    public static int TRAP_SNAP_DAMAGE = 6, TRAP_BLEED_DAMAGE = 1, TRAP_BLEED_TICKS = 40, TRAP_MAX_HOLD_HEALTH = 100;
    /** R6: guards keep up to GUARD_TRAPS_MAX traps set, carry GUARD_TRAPS_CARRY, look again every GUARD_TRAP_COOLDOWN_TICKS; a spot needs GUARD_TRAP_MIN_HEAT sightings;
     *  a trap that caught nothing for GUARD_TRAP_MOVE_DAYS days moves to a busier spot; the smith keeps TRAP_SPARE traps in stock while a guard lives in town. */
    public static int GUARD_TRAPS_MAX = 6, GUARD_TRAPS_CARRY = 3, GUARD_TRAP_COOLDOWN_TICKS = 200, GUARD_TRAP_MIN_HEAT = 3, GUARD_TRAP_MOVE_DAYS = 2, TRAP_SPARE = 2;

    // ---- wave M1: how fast settlers get hungry, percent of the old rate (100 = the pre-M1 1/1800 food per tick; 250 = the settlement eats 2.5x more)
    public static int HUNGER_RATE_PERCENT = 100;   // R3 (owner): back to the original rate
    /** Wave M1: the builder looks for a pickaxe/shovel in chests at most this often (ticks) per tool kind when he holds none. */
    public static int BUILDER_TOOL_RETRY_TICKS = 600;

    // ---- wave L0: the lumberjack's chopping reach (tenths of a block, eye to the trunk base), how long he walks before chopping from where he stands,
    // and how long a tree he could not reach is left alone
    public static int LUMBER_CHOP_REACH_X10 = 62, LUMBER_APPROACH_TICKS = 200, LUMBER_TREE_REST_TICKS = 1200;

    /**
     * Version of the default numbers. A {@code config/hearthholm.json} written by an older version pins every old default and would hide
     * the new ones, so an older file is kept as {@code hearthholm.json.v<N>.bak} and the new defaults are written (wave L0: levels 1.5x slower).
     */
    private static final int CONFIG_VERSION = 4;   // R3: hunger 1x, seed cap 3 stacks; R4: workday 93%, "_defaults" (old files are kept as .bak)

    /** Length of the civilian workday in ticks. */
    public static int workdayTicks() { return 12000 * WORKDAY_DAYLIGHT_PERCENT / 100; }

    /** Whether the time of day {@code t} (0..23999) falls into the civilian workday. */
    public static boolean inWorkday(long t) { return Math.floorMod(t - WORKDAY_START_TICK, 24000L) < workdayTicks(); }

    // ---- wave I2: combat settlers move like a player (blocks/second x10), damage comes from the held weapon
    /** Walking and chasing speed in blocks/second x10 (player: walk 4.3, sprint 5.6). A mob's drive is both its speed and its forward input, so blocks/second = {@code COMBAT_BPS_PER_ATTR_SQ} x attribute squared (measured: 44, e.g. 0.1 gives 0.44 b/s). */
    public static int COMBAT_WALK_BPS_X10 = 43, COMBAT_SPRINT_BPS_X10 = 56, COMBAT_BPS_PER_ATTR_SQ = 44;
    /** Bonus on top of the weapon (bare hand = 1): percent of a point per level above 1 and per Strength point; knights get a flat extra. */
    public static int COMBAT_DMG_PER_LEVEL_PCT = 15, COMBAT_DMG_PER_STRENGTH_PCT = 6, KNIGHT_DMG_BONUS_PCT = 100;
    /** Shortest pause between two blows in ticks (the weapon's own cooldown is 20 / attack speed). */
    public static int ATTACK_INTERVAL_MIN_TICKS = 10;
    /** Re-fetch pause in ticks when a fighter holds no weapon. */
    public static int WEAPON_RETRY_TICKS = 600;

    // ---- wave I2: archers (draw time, arrow stocks, bonus per level in percent of a point of arrow base damage)
    public static int ARCHER_DRAW_TICKS = 20, ARCHER_DMG_PER_LEVEL_PCT = 5, ARROWS_LOW = 12, ARROWS_FETCH = 48;

    // ---- wave L1: combat roles (percent). Health relative to the guard, speed relative to the I2 walking/chasing speed, how far a call for help is heard
    public static int ROLE_HP_GUARD = 100, ROLE_HP_WARRIOR = 90, ROLE_HP_ARCHER = 81;
    public static int ROLE_SPEED_GUARD = 80, ROLE_SPEED_WARRIOR = 100, ROLE_SPEED_ARCHER = 100;
    public static int DISTRESS_RADIUS_GUARD = 64, DISTRESS_RADIUS_OTHER = 20;
    /** A shield in the off hand turns a blow from the front into this percent of its damage; each block wears the shield by the damage taken. */
    public static int SHIELD_BLOCK_PERCENT = 35;
    /** Promotion price in hearth marks (guard to knight, archer to crossbowman, warrior to cavalryman) and the level it needs. */
    public static int PROMOTE_MARKS = 25, PROMOTE_LEVEL = 5;
    /** The crossbowman reloads for this many ticks and his bolt hits for this much more than a bow arrow (base damage points). */
    public static int CROSSBOW_DRAW_TICKS = 30, CROSSBOW_EXTRA_DAMAGE_X10 = 20;

    // ---- wave L1: the cavalryman's charge (speed factor x10 on the horse's own speed, spear reach from the horse's centre x10, blocks to ride past before turning,
    // ticks the pass may last, pause between rams, extra damage per ram x10, horse ram horizontal knockback impulse x100, vertical lift x100, minimum horse speed attribute x100)
    public static int CAVALRY_CHARGE_SPEED_X10 = 15, CAVALRY_REACH_X10 = 29, CAVALRY_TURN_DISTANCE = 9, CAVALRY_PASS_TICKS = 75, CAVALRY_BLOW_PAUSE_TICKS = 20, CAVALRY_CHARGE_BONUS_X10 = 30;
    public static int CAVALRY_RAM_KNOCKBACK_X100 = 36, CAVALRY_RAM_LIFT_X100 = 26, CAVALRY_MIN_SPEED_X100 = 24;

    // ---- wave N2: ticks a settlement stays fully active after its town hall desk was removed (36000 = 30 minutes) - place the desk anywhere inside the radius to move the hall
    public static int DESK_GRACE_TICKS = 36000;

    // ---- wave I2: loot carried home (extra search radius around the post, ticks a drop stays claimable)
    public static int LOOT_EXTRA_RADIUS = 4, LOOT_CLAIM_TICKS = 6000;

    // ---- wave N3: the miner works at any depth with the player far away (his own chunk ticket) and defends himself, weaker than a guard
    // tickets: simultaneous miner tickets per settlement, ticket radius (3 = his chunk and the 8 around it simulate), ticks the ticket outlives the end of the shift while he walks home, miner range around the marker
    public static int MINER_TICKETS_MAX = 3, MINER_TICKET_RADIUS = 3, MINER_TICKET_GRACE_TICKS = 1200, MINER_TICKET_RANGE = 160;
    // defence: a mob this close (blocks) starts the fight-or-flee decision (creepers and other brutes from further away), mobs that make him run when further than the first but within the second,
    // how far from where the fight began he may chase, most mobs he takes on, health percent he needs to fight, his damage and attack speed in percent of a guard's blow
    public static int MINER_THREAT_RANGE = 6, MINER_BRUTE_RANGE = 9, MINER_WARY_RANGE = 12, MINER_LEASH = 10, MINER_FIGHT_MAX_MOBS = 2, MINER_FIGHT_MIN_HP_PERCENT = 50;
    public static int MINER_FIGHT_DAMAGE_PERCENT = 70, MINER_FIGHT_SPEED_PERCENT = 80;
    /** Light level (block + sky) at or below which monsters spawn: the miner hangs an extra torch there; pause between gear look-ups (sword, armour) in ticks. */
    public static int MINER_TORCH_LIGHT = 7, MINER_GEAR_RETRY_TICKS = 1200;

    // ---- wave N5: building bonuses (town/BuildingBonuses). Cache refresh in ticks (an in-game hour), chance in percent that an idle stroll goes to such a building
    public static int BONUS_REFRESH_TICKS = 1000, BONUS_STROLL_PERCENT = 35;
    /** Chapel: reach in blocks around the memorial stone, candles the room needs, dusk window (day time ticks) and the mood of the thought "prayed" (once a day). */
    public static int CHAPEL_RADIUS = 8, CHAPEL_CANDLES_MIN = 2, CHAPEL_DUSK_START = 10500, CHAPEL_DUSK_END = 12600, MOOD_PRAYED = 5;
    /** School: reach around the lectern, seconds of a day a child must spend there, growth credit per school day in percent of a day (elder teaching adds the extra). */
    public static int SCHOOL_RADIUS = 8, SCHOOL_MIN_SECONDS = 20, SCHOOL_GROWTH_PERCENT = 20, SCHOOL_ELDER_EXTRA_PERCENT = 10;
    /** Bathhouse: water source blocks the room needs, reach around the pool, mood of the thought "clean" (once a day). */
    public static int BATH_WATER_MIN = 4, BATH_RADIUS = 6, MOOD_CLEAN = 6;
    /** Library: bookshelves the room needs, how far from it a resident's bed may stand, extra profession XP in percent. */
    public static int LIBRARY_SHELVES_MIN = 12, LIBRARY_RADIUS = 24, LIBRARY_XP_PERCENT = 10;
    /** Woodshed: a chest outside the warehouse with at least this many firewood piles within this many blocks is a fuel store (its logs and coal heat the houses in winter). */
    public static int WOODSHED_PILES_MIN = 3, WOODSHED_RADIUS = 5;

    // ---- wave N6: story chain "Ash over Hearthholm" (quest/StoryChain). Renown / marks rewards, counts, timers (ticks, 24000 = one in-game day) and the lair
    public static int STORY_RENOWN_CH1 = 30, STORY_MARKS_CH1 = 10, STORY_RENOWN_CH2 = 50, STORY_MARKS_CH2 = 12, STORY_RENOWN_CH3 = 50;
    public static int STORY_RENOWN_FINALE = 150, STORY_MARKS_FINALE = 40, STORY_RAID_PAUSE_DAYS = 5;
    /** Chapter I: Ashborn killed near the settlement (an alternative to repelling one raid), sigils to hand in, chance in percent that an Ashborn drops a sigil (every PITY-th Ashborn in a row without a drop is guaranteed to drop one, so chapter I cannot stall on bad luck). */
    public static int STORY_KILLS = 6, STORY_SIGILS = 3, STORY_SIGIL_DROP_PERCENT = 30, STORY_SIGIL_PITY = 3;
    /** Chapter II: rifts to close; fallback timers: no raid after N days (chapter I) / no rift after N days (chapter II) makes the story spawn one; herbalist study time in ticks. */
    public static int STORY_RIFTS = 2, STORY_RAID_FALLBACK_DAYS = 3, STORY_RIFT_FALLBACK_DAYS = 2, STORY_STUDY_TICKS = 24000;
    /** Chapter III/IV: distance of the lair from the town hall (blocks), expedition duration is set in expedition/Destinations. */
    public static int STORY_LAIR_MIN = 280, STORY_LAIR_MAX = 420;
    /** Chapter IV: war-horn party size the chieftain waits for, trigger / give-up distance (blocks), retry delay after a lost fight and despawn delay of the leftovers (ticks), Ashborn around the throne. */
    public static int STORY_PARTY_MIN = 3, STORY_ENGAGE_RANGE = 24, STORY_LEAVE_RANGE = 64, STORY_RETRY_TICKS = 24000, STORY_DESPAWN_TICKS = 1200, STORY_GUARDS = 6;
    /** Minimum pause (ticks) between two "you need a party" hints and the length of the lair-map particle trail in ticks. */
    public static int STORY_HINT_TICKS = 600, STORY_TRAIL_TICKS = 200;
    // ---- wave S1: farmer seed flood. Per seed type: what the farmer keeps for sowing (pocket + farm chest) and how many the warehouse may hold.
    // Food crops have far higher caps (owner decision): carrots and potatoes 20 stacks (1280) each, wheat (the crop item, not the seeds) 30 stacks (1920).
    // Above a cap the farmer composts the surplus seeds (composter by the farm) or leaves it lying where it fell; bone meal is used on young crops at most once per interval (ticks).
    public static int FARMER_SEED_RESERVE = 64, SEED_STORAGE_CAP = 192, ROOT_CROP_STORAGE_CAP = 1280, WHEAT_STORAGE_CAP = 1920, FARMER_BONEMEAL_INTERVAL_TICKS = 400;
    /** Wave S1: pollination of the apiary. Every interval (ticks) each active hive (at most MAX_HIVES per apiary) grows CROPS_PER_HIVE young crops within RADIUS blocks by ONE growth step (before: every 100 ticks, 8 hives, 3 crops, a bone-meal jump of 2-5 steps). */
    public static int APIARY_POLLINATION_INTERVAL_TICKS = 200, APIARY_CROPS_PER_HIVE = 3, APIARY_MAX_HIVES = 6, APIARY_POLLINATION_RADIUS = 10;   // wave U1 (was 600 / 1 / 3)
    /** Wave U1: a pollinated farmer harvest gives this much more produce and keeps only the one seed to replant; renown every N such harvests. */
    public static int POLLINATED_BONUS = 1, POLLINATED_RENOWN_EVERY = 24;
    /** Wave U1 evening lights: residents light home candles/lamps from ON, the lamplighter round starts at ROUND; all go out after OFF..OFF_END. */
    public static int LIGHTS_ON_TIME = 11500, LIGHTS_OFF_TIME = 0, LIGHTS_OFF_END = 1500, LIGHTS_FALLBACK_TIME = 13500,
            LIGHTS_HOME_REACH = 4, LIGHTS_PER_TRIP = 6, LIGHTS_ROUND_MAX = 24, LIGHTS_SCAN_TICKS = 1200;
    /** Wave U1 pets. */
    public static int PET_MIN_DAYS = 2, PET_MAX_TOWN = 8, PET_CHANCE_PCT = 25, PET_CAT_PCT = 60, PET_HOME_RADIUS = 8,
            PET_GUARD_RADIUS = 6, PET_GRIEF_DAYS = 5, PET_MOOD = 3, PET_RAID_RADIUS = 16, PET_RETREAT_HP_PCT = 35,
            PET_RETURN_HP_PCT = 70, PET_HEAL_AMOUNT = 4, PET_HEAL_TICKS = 100, PET_NAMES = 12;
    /** Wave U1 housewarming. */
    /** Sleeping towns: 1 = a town whose founder and co-owners are all offline is on pause (see settlement/Dormancy). */
    public static int DORMANT_TOWNS = 1;
    /** HOUSEWARMING_TIME: after the R4 workday (ends at 11160); 10800 found every guest still at work. */
    public static int HOUSEWARMING_TIME = 11200, HOUSEWARMING_WINDOW = 1000, HOUSEWARMING_GUESTS = 4, HOUSEWARMING_TICKS = 1200,
            HOUSEWARMING_HOST_MOOD = 6, HOUSEWARMING_GUEST_MOOD = 3, HOUSEWARMING_CHRONICLE = 5, HOUSEWARMING_EARLY_RENOWN = 2;
    /** Wave R1 furnaces: search box around the smithy anvil / forest stake, how often they are checked, when the output is worth a walk,
     *  how much is fetched per trip; the slow on-the-spot fallback (forge fire, charcoal pit) without any furnace. */
    public static int KILN_RADIUS = 8, KILN_DY = 3, KILN_SCAN_TICKS = 100, KILN_COLLECT_PILE = 8, KILN_FETCH_MAX = 64,
            KILN_PIT_TICKS = 160, KILN_PIT_BATCH = 8;
    /** Wave R1: warehouse reserves the furnaces never burn as fuel (saplings for replanting, sticks for torches and arrows). */
    public static int KILN_KEEP_SAPLINGS = 16, KILN_KEEP_STICKS = 32;
    /** Wave R1 carpenter-tanner: leather armour kept for fighters without armour (pieces of each kind, at most), saddles for cavalry. */
    public static int TANNER_ARMOR_MAX = 4;
    /** Wave R1 archer fletching: the town arrow stock the archers keep up (warehouse + their own quivers), sets fetched per trip, ticks per set. */
    public static int FLETCH_TOWN_ARROWS = 64, FLETCH_SETS = 8, FLETCH_TICKS = 60;
    /** Wave R2 "With me!" miner: torch below this block light (underground only), how far it looks for ore/loot, how far from the
     *  player it may work, and the health share at which it walks home. */
    public static int COMPANION_TORCH_LIGHT = 3, COMPANION_REACH = 6, COMPANION_LEASH = 10, COMPANION_HOME_HP_PCT = 35;
    /** Wave S1: the beekeeper rescans the hive / chest blocks of his zone (up to 30 x 30 x 15) at most this often (ticks); cached positions are re-checked on every call. */
    public static int BEEKEEPER_SCAN_TICKS = 200;
    /** Wave S1: 0 = the winter crop stop / seasonal growth multipliers apply only inside a settlement's territory, 1 = everywhere in the world (as in N7). */
    public static int SEASONS_WORLDWIDE_CROPS = 0;

    // ---- wave C1: wool -> cloth -> warm clothing (weaver & tailor)
    public static int WEAVER_WOOL_PER_BATCH = 3, WEAVER_CLOTH_PER_BATCH = 2, WEAVER_STOCK_CAP = 128;
    public static int TAILOR_COAT_CLOTH = 5, TAILOR_COAT_LEATHER = 1, TAILOR_HAT_CLOTH = 3, TAILOR_STOCK_SPARE = 2;
    public static int CLOTHING_MAX_DURABILITY = 14, CLOTHING_WEAR_PER_DAY = 1;
    public static int WINTER_UNDRESSED_WORK_PERCENT = 60, WINTER_UNDRESSED_EARLY_HOME_TICKS = 2400;
    public static int HERDER_SHEAR_COOLDOWN_TICKS = 40;
    // ---- wave R2: herder hunts wild game in the second half of the shift; guard lights the town
    public static int HUNT_COOLDOWN_TICKS = 200, HUNT_EXTRA_RADIUS = 48;
    public static int GUARD_TORCHES_PER_ROUND = 3, GUARD_TORCH_COOLDOWN_TICKS = 400, GUARD_TORCH_SCAN = 12;
    public static int CARAVAN_COAT_PRICE = 24;

    // ---- wave G1: shard gear
    public static int SHARD_PICK_ORE_SENSE_CHANCE_PERCENT = 10;
    public static int SHARD_PICK_ORE_SENSE_COOLDOWN_TICKS = 200;
    public static int SHARD_PICK_ORE_SENSE_RADIUS = 6;
    public static int SHARD_PICK_ORE_SENSE_DURATION_TICKS = 60;
    public static int SHARD_AXE_MAX_LOGS = 64;
    public static int SHARD_AXE_MIN_NATURAL_LEAVES = 3;
    public static int SHARD_SWORD_ASHBORN_BONUS_PERCENT = 50;
    public static int SHARD_SWORD_HEAL_AMOUNT = 2;
    public static int SHARD_SWORD_HEAL_COOLDOWN_TICKS = 20;
    public static int SHARD_SWORD_DASH_COOLDOWN_TICKS = 400;
    /** G1.3: a settler with a shard sword dashes at its target between these distances (blocks x10). */
    public static int SHARD_SETTLER_DASH_MIN_X10 = 35, SHARD_SETTLER_DASH_MAX_X10 = 90;
    public static int SHARD_SWORD_DASH_IMPULSE_X100 = 165;
    public static int SHARD_HELMET_NV_MAX_Y = 50;
    public static int SHARD_HELMET_NV_DURATION_TICKS = 220;
    public static int SHARD_HELMET_NV_INTERVAL_TICKS = 100;
    public static int SHARD_CHEST_FIRE_REDUCTION_PERCENT = 40;
    public static int SHARD_LEGGINGS_SPEED_PERCENT = 10;
    public static int SHARD_BOOTS_FALL_REDUCTION_PERCENT = 50;
    public static int SHARD_FULL_SET_WAVE_HP_PERCENT = 30;
    public static int SHARD_FULL_SET_WAVE_RADIUS = 4;
    public static int SHARD_FULL_SET_WAVE_DAMAGE = 4;
    public static int SHARD_FULL_SET_WAVE_COOLDOWN_TICKS = 1200;

    // ---- wave G2: ash forts in the world
    public static int FORT_REGION_CHUNKS = 40;
    public static int FORT_CHANCE_CAMP = 55;
    public static int FORT_CHANCE_FORT = 35;
    public static int FORT_CHANCE_WARCAMP = 10;
    public static int FORT_WARCAMP_MIN_SPAWN_DIST = 1500;
    public static int FORT_MIN_SETTLEMENT_DIST = 192;
    public static int FORT_MIN_SPAWN_DIST = 128;
    public static int FORT_MAX_HEIGHT_SPREAD = 6;
    public static int FORT_BUILD_INTERVAL_TICKS = 100;
    public static int FORT_SPAWN_RANGE = 48;
    public static int FORT_CAPTAIN_HP = 60;
    public static int FORT_CLEAR_MAX_LEFT = 2;
    /** G2.3: chunks this far around a fort must have their entities loaded before missing garrison members count as dead. */
    public static int FORT_GARRISON_LEASH_MARGIN = 20;
    public static int FORT_RESPAWN_DAYS = 3;
    public static int FORT_CLEAR_RENOWN = 25;
    public static int FORT_RAID_LINK_RADIUS = 400;
    public static int FORT_RAID_BONUS_RAIDER = 1;
    public static int FORT_OUTPOST_EFFECT_RADIUS = 600;
    public static int FORT_OUTPOST_RAID_REDUCE_PERCENT = 25;
    public static int FORT_OUTPOST_TRIBUTE_DAYS = 7;
    public static int FORT_OUTPOST_SHARDS_MIN = 2;
    public static int FORT_OUTPOST_SHARDS_MAX = 4;
    public static int FORT_RETAKE_PERIOD_DAYS = 10;
    public static int FORT_RETAKE_CHANCE_PERCENT = 30;
    public static int FORT_CARAVAN_RUMOUR_CHANCE_PERCENT = 50;
    public static int FORT_MAP_PRICE = 14;
    public static int FORT_MAP_TRAIL_TICKS = 100;
    public static int FORT_CAPTAIN_SCROLL_PERCENT = 15;
    public static int FORT_WARCAMP_SCROLL_PERCENT = 35;

    // ---- wave G3: neighbour villages across the world
    public static int VILLAGE_REGION_CHUNKS = 48;
    public static int VILLAGE_REGION_CHANCE_PERCENT = 35;
    public static int VILLAGE_MIN_SETTLEMENT_DIST = 256;
    public static int VILLAGE_MIN_FORT_DIST = 160;
    public static int VILLAGE_MIN_VILLAGE_DIST = 600;
    public static int VILLAGE_MIN_SPAWN_DIST = 200;
    public static int VILLAGE_MAX_HEIGHT_SPREAD = 4;
    public static int VILLAGE_BUILD_INTERVAL_TICKS = 40;
    public static int VILLAGE_NEIGHBOUR_RADIUS = 1200;
    public static int VILLAGE_SPAWN_RADIUS = 96;
    public static int VILLAGE_RELATION_START = 10;
    public static int VILLAGE_TRADE_MIN_RELATION = -40;
    public static int VILLAGE_EXCHANGE_MIN_RELATION = 30;
    public static int VILLAGE_ALLIANCE_MIN_RELATION = 60;
    public static int VILLAGE_ALLIANCE_BREAK_RELATION = 40;
    public static int VILLAGE_EXCHANGE_MARKS = 20;
    public static int VILLAGE_ALLIANCE_GIFT_MARKS = 25;
    public static int VILLAGE_REQUEST_DAYS = 5;
    public static int VILLAGE_RAID_MIN_DAYS = 8;
    public static int VILLAGE_RAID_MAX_DAYS = 14;
    public static int VILLAGE_FORT_PRESSURE_RADIUS = 500;
    public static int VILLAGE_RAID_HOLD_TICKS = 36000;
    public static int VILLAGE_RAID_WIN_RELATION = 25;
    public static int VILLAGE_RAID_REFUSE_RELATION = -20;
    public static int VILLAGE_RAID_WIN_RENOWN = 15;
    public static int VILLAGE_RAID_WIN_MARKS = 15;
    public static int VILLAGE_SEND_RESIDENT_RELATION = 15;

    // ---- wave G4: great buildings (cathedral, lighthouse, great forge, founder's monument)
    public static int GREAT_WORK_RENOWN = 60;
    public static int GREAT_CATHEDRAL_MOOD = 6, GREAT_CATHEDRAL_RENOWN = 3;
    public static int GREAT_LIGHTHOUSE_WARNING_PERCENT = 100, GREAT_LIGHTHOUSE_RAID_PERCENT = 20;
    public static int GREAT_FORGE_REPAIR_PERCENT = 25;
    public static int GREAT_MONUMENT_MOOD = 4, GREAT_MONUMENT_RENOWN = 5;

    // ---- wave P1: craftsmen spare time & sapling caps
    public static int TRAIL_HEAT = 24;
    public static int SHARPEN_DAMAGE_X10 = 10;
    public static int SHARPEN_TICKS = 24000;
    public static int LUNCH_MOOD = 3;
    public static int GOODS_CAP = 16;
    /** Trade goods one workshop makes per in-game day at most (each mints 1 mark, sells for 2). */
    public static int GOODS_PER_DAY = 6;
    public static int SAPLING_STORAGE_CAP = 32;
    public static int GOODS_MIN_PLANKS = 64;
    public static int GOODS_MIN_STONE = 64;
    public static int GOODS_MIN_IRON = 32;
    public static int GOODS_MIN_WOOL = 16;
    public static int GOODS_MIN_CLOTH = 8;

    // ---- wave B1: enemy damage log repair, bard & town gazette
    public static int DAMAGE_LOG_CAP = 2048;
    public static int REPAIR_DELAY_TICKS = 200;
    public static int BALLAD_MOOD = 3;
    public static int BALLAD_RENOWN = 5;
    public static int GAZETTE_READ_PERCENT = 25;
    public static int GAZETTE_MOOD = 1;

    // ---- wave B2: city districts (past the top tier, founded from the town hall's Goals tab) and the theatre
    /** Each district: +residents, +territory radius (until DISTRICT_RADIUS_MAX), and needs this much more renown than the one before. */
    public static int DISTRICT_POP = 6, DISTRICT_RADIUS = 8, DISTRICT_RADIUS_MAX = 168, DISTRICT_RENOWN_STEP = 1000;
    /** Server-wide ceiling for residents per settlement (0 = no ceiling: districts can be founded forever). */
    public static int POP_HARD_CAP = 0;
    /** A play every THEATRE_PERIOD_DAYS evenings (12000..), audience mood and renown, minimum seats near the stage. */
    public static int THEATRE_PERIOD_DAYS = 3, THEATRE_MOOD = 4, THEATRE_STAR_MOOD = 6, THEATRE_RENOWN = 8, THEATRE_SEATS_MIN = 6;
    /** Ticks between two lines of a play (10 lines). */
    public static int THEATRE_LINE_TICKS = 160;

    // ---- wave S1: the town council (town/council/Council)
    /** Meals per resident the cook keeps; spare tools per trade (half the workers, at most this); torches in stock. */
    public static int COUNCIL_MEALS_PER_RESIDENT = 3, COUNCIL_SPARE_TOOLS_MAX = 4, COUNCIL_TORCHES = 16;
    /** Food (nutrition points) per resident: below this food jobs go first; kept back after paying for a newcomer. */
    public static int COUNCIL_FOOD_SHORT_PER_RESIDENT = 10, COUNCIL_FOOD_RESERVE_PER_RESIDENT = 12;

    // ---- wave S2: autonomous town council building proposals and plot search
    public static int COUNCIL_BUILD_NOTICE_TICKS = 24000, COUNCIL_FREE_BEDS_MIN = 2, COUNCIL_STORAGE_FULL_PERCENT = 85;
    public static int COUNCIL_PLOT_CHECKS = 300, COUNCIL_PLOT_MAX_STEP = 1, COUNCIL_BUILD_MATERIALS_PERCENT = 60, COUNCIL_REJECT_DAYS = 7;

    // ---- wave S3: town council people care (child apprentices & worker retraining)
    public static int COUNCIL_MANUAL_DAYS = 3, COUNCIL_RETRAIN_KEEP_LEVEL = 4, COUNCIL_RETRAIN_WAIT_TICKS = 12000;
    public static int COUNCIL_RETRAIN_PER_SESSION = 2, COUNCIL_FAMILY_APTITUDE_MIN = 4;
    public static int COUNCIL_APPRENTICE_WATCH_PERCENT = 35, COUNCIL_APPRENTICE_WATCH_TICKS = 600;
    public static int COUNCIL_APPRENTICE_WATCH_XP = 15, COUNCIL_APPRENTICE_MAX_LEVEL = 2;

    // ---- wave S4: town council defence, trade and events
    public static int COUNCIL_MILITIA_RATIO = 2, COUNCIL_MILITIA_MAX = 4, COUNCIL_MILITIA_MIN_HP_PERCENT = 70;
    public static int COUNCIL_TRADE_KEEP_MULT = 3, COUNCIL_TRADE_SELL_BATCHES = 6, COUNCIL_TRADE_MARK_RESERVE = 20;
    public static int[] COUNCIL_TRADE_BUDGETS = {0, 10, 25, 50};
    public static int COUNCIL_TRADE_BUDGET_DEFAULT_INDEX = 1;
    public static int COUNCIL_FEAST_GAP_DAYS = 3, COUNCIL_FEAST_MOOD = 20, COUNCIL_FEAST_FOOD_MULT = 3;
    public static int COUNCIL_EXPEDITION_GAP_DAYS = 3, COUNCIL_EXPEDITION_MIN_IDLE = 2;
    public static int COUNCIL_EXPEDITION_MAX_DANGER = 2, COUNCIL_EXPEDITION_MIN_CHANCE = 85;

    // ---- wave T1: territory map closed zones
    public static int TERRITORY_CELL = 4, TERRITORY_MASK_CELLS = 84, TERRITORY_EDIT_REACH = 16;
    /** Wave W4: a quarter bought with two boundary stakes - marks per this many new blocks, the longest side, how far from the hall, how long the first stake waits. */
    public static int QUARTER_BLOCKS_PER_MARK = 64, QUARTER_MAX_SIDE = 128, QUARTER_MAX_DISTANCE = 512, QUARTER_PENDING_TICKS = 12000;
    /** Wave W4: the herder's hunting grounds - 64 x 64 cells of 2 x 2 blocks around the hunting marker. */
    public static int HUNT_ZONE_SIZE = 64, HUNT_ZONE_CELL = 2;

    // ---- wave T2: master craftsmen's masterpieces and town hall treasury
    public static int MASTERPIECE_CHANCE_PERMILLE = 20, MASTERPIECE_MIN_MOOD = 0;
    public static int MASTERPIECE_MASTER_GAP_DAYS = 5, MASTERPIECE_TOWN_GAP_DAYS = 1;
    public static int MASTERPIECE_TREASURY_MAX = 18, MASTERPIECE_EXHIBIT_MAX = 3;
    public static int MASTERPIECE_WEAPON_DAMAGE = 2, MASTERPIECE_ARMOR = 1, MASTERPIECE_TOUGHNESS = 1;
    public static int MASTERPIECE_DURABILITY_MULT = 2, MASTERPIECE_TOOL_DURABILITY_MULT = 3, MASTERPIECE_TOOL_SPEED_PCT = 25;
    public static int MASTERPIECE_FOOD_REGEN_SECONDS = 20, MASTERPIECE_FOOD_ABSORB_SECONDS = 120;
    public static int MASTERPIECE_RENOWN = 3, MASTERPIECE_EXHIBIT_RENOWN = 1, MASTERPIECE_EXHIBIT_MOOD = 2;
    public static int MASTERPIECE_MADE_MOOD = 6, MASTERPIECE_MADE_DAYS = 3, MASTERPIECE_GIFT_MOOD = 8, MASTERPIECE_GIFT_DAYS = 4;
    /** Base sell prices indexed by category: {WEAPON, ARMOR, TOOL, FOOD, DECOR}. */
    public static int[] MASTERPIECE_PRICE = {60, 50, 40, 20, 30};
    public static int MASTERPIECE_FAIR_PRICE_PCT = 150, MASTERPIECE_REACH = 16;

    // ---- wave T3: roads between player's towns, convoys, migration, inter-town & village alliances
    public static int ROAD_MAX_DISTANCE = 2000, ROAD_MAX_PER_TOWN = 4, ROAD_REACH = 16;
    public static int ROAD_COST_STONE_PER_100 = 16, ROAD_COST_MARKS_PER_100 = 4;
    public static int ROAD_PATH_WIDTH = 2, ROAD_PATH_BLOCKS_PER_TASK = 24;
    public static int ROAD_CONVOY_GAP_DAYS = 2, ROAD_CONVOY_STACKS = 6, ROAD_CONVOY_BLOCKS_PER_DAY = 1500;
    public static int ROAD_CONVOY_FOOD_RESERVE_PCT = 150, ROAD_CONVOY_CHRONICLE_EVERY = 10;
    public static int ROAD_MIGRATE_GAP_DAYS = 3, ROAD_MOVE_MOOD = 4, ROAD_MOVE_DAYS = 2;
    public static int ROAD_WEDDING_GAP_DAYS = 7, ROAD_WEDDING_CHANCE_PCT = 30;
    public static int VILLAGE_GUESTS = 2, VILLAGE_GUEST_MOOD = 3, VILLAGE_GUEST_FRIENDSHIP = 5;
    public static int VILLAGE_FEAST_GAP_DAYS = 14, VILLAGE_FEAST_REACH = 48, VILLAGE_FEAST_FRIENDSHIP = 10;
    public static int VILLAGE_FEAST_GIFT_MARKS = 8, VILLAGE_FEAST_SCROLL_PCT = 25;
    public static int VILLAGE_WEDDING_CHANCE_PCT = 15, VILLAGE_WEDDING_MIN_FRIENDSHIP = 60;
    // ---- wave T4: harbour, fishing boats, the trading ship, sea expeditions
    public static int HARBOR_MIN_BLOCKS = 80, HARBOR_REACH = 6, HARBOR_RENOWN = 15;
    public static int HARBOR_WATER_RADIUS = 10, HARBOR_MIN_WATER = 60, HARBOR_MIN_DEEP = 10;
    public static int HARBOR_BOATS = 2, HARBOR_BOATS_TOWN = 3;
    public static int HARBOR_TRIP_TICKS = 2400, HARBOR_TRIP_ROLLS = 5, HARBOR_TRIP_LUCK = 2, HARBOR_TRIP_XP = 6;
    public static int HARBOR_SHIP_PERIOD = 9, HARBOR_SHIP_FIRST = 3, HARBOR_SHIP_STAY = 24000;
    public static int HARBOR_SHIP_OFFERS = 6, HARBOR_SHIP_OFFERS_TOWN = 8;

    // ---- wave V1: peaceful multiplayer "Neighbours"
    public static int V1_REACH = 16, V1_PROPOSAL_DAYS = 7, V1_COOLDOWN_DAYS = 3;
    public static int V1_POINTS_MAX = 100, V1_FRIENDS_POINTS = 20, V1_ALLY_POINTS = 50;
    public static int V1_POINTS_TRADE = 2, V1_POINTS_PARCEL = 3, V1_POINTS_WEDDING = 10;
    public static int V1_POINTS_STUDY = 5, V1_POINTS_AID = 15, V1_POINTS_FEAST = 5;
    public static int V1_TRADE_GAP_DAYS = 2, V1_TREATY_PRICE_PCT = 150;
    public static int V1_PARCEL_STACKS = 9, V1_PARCEL_MAX_MARKS = 64, V1_PARCEL_EXTRA_DAYS = 1;
    public static int V1_LOT_MAX_PRICE = 999;
    public static int V1_STUDY_MASTER_LEVEL = 4, V1_STUDY_DAYS = 3, V1_STUDY_FEE = 6;
    public static int V1_STUDY_XP = 120, V1_STUDY_MASTER_XP = 20;
    public static int V1_AID_FIGHTERS = 3, V1_AID_RETURN_DAYS = 1, V1_AID_XP = 40, V1_AID_TROPHY_PCT = 30;
    public static int V1_FEAST_GUESTS = 3, V1_FEAST_MOOD = 3, V1_FEAST_GIFT_MARKS = 6, V1_CONTEST_RENOWN = 10;
    public static int V1_UNION_MAX_DIST = 64, V1_UNION_MIN_BLOCKS = 120, V1_UNION_RENOWN = 25, V1_UNION_DISCOUNT = 10;

    // ---- wave W1: scientist-engineer, ballista, searchlight, crop duster ----
    /** Work ticks at the research table: a research is about one work day, an assembly half of it, the plane a full day. */
    public static int LAB_RESEARCH_TICKS = 9000, LAB_CRAFT_TICKS = 4500, LAB_PLANE_TICKS = 9000, LAB_FINISH_XP = 15;
    /** Ballista: bolt damage, range, reload ticks, how far a shooter walks to a free ballista. */
    public static int BALLISTA_DAMAGE = 14, BALLISTA_RANGE = 56, BALLISTA_RELOAD_TICKS = 50, BALLISTA_SEEK = 48;
    /** W3 special bolts: fire patch radius/lifetime, burn time; blast radius/damage; how many foes a chain bolt pierces after the first. */
    public static double BOLT_FIRE_RADIUS = 2.5, BOLT_BLAST_RADIUS = 3.5;
    public static int BOLT_FIRE_TICKS = 100, BOLT_BURN_SECONDS = 6, BOLT_CHAIN_PIERCE = 2;
    public static float BOLT_BLAST_DAMAGE = 12f;
    /** Archers keep this many of each special bolt in the town (warehouse plus quivers) and fletch more below it. */
    public static int BOLT_TOWN_TARGET = 16, BOLT_FETCH = 8;
    /** W3 blade arts: parry window and cooldown (ticks), riposte multiplier and how long it waits, stun ticks; whirlwind radius. */
    public static int PARRY_WINDOW_TICKS = 8, PARRY_COOLDOWN_TICKS = 20, RIPOSTE_TICKS = 60, PARRY_STUN_TICKS = 20;
    public static float RIPOSTE_MULT = 1.5f, SETTLER_PARRY_CHANCE = 0.25f;
    public static double WHIRLWIND_RADIUS = 3.5;
    /** Searchlight: radius without monster spawns at night, radius where monsters are lit up (glowing). */
    public static int SEARCHLIGHT_SPAWN_RADIUS = 32, SEARCHLIGHT_GLOW_RADIUS = 48;
    /** Crop duster: seconds of flight per coal (a coal block = 9 coal), the tank in seconds, health. */
    public static int PLANE_SECONDS_PER_COAL = 40, PLANE_TANK_SECONDS = 64 * 40, PLANE_HEALTH = 80;

    // ---- wave W5: food at work - heavy labour, rations, double shift, healing broth ----
    /** Hunger during work hours, percent of the base rate, by profession path (others 100). Heavy labour eats up to twice as much. */
    public static String WORK_HUNGER_PERCENT = "miner:200,lumberjack:175,smith:175,builder:160,mason:160,"
            + "farmer:125,hauler:125,carpenter:125,guard:125,warrior:125,knight:125,cavalryman:125";
    /** Double shift: work speed and hunger (percent) during work hours; it stops by itself below this much food per resident. */
    public static int DOUBLE_SHIFT_SPEED_PERCENT = 150, DOUBLE_SHIFT_HUNGER_PERCENT = 200, DOUBLE_SHIFT_MIN_FOOD_PER_RESIDENT = 15;
    /** Party ration in nutrition points packed from the warehouse when the horn or "With me!" calls a settler. */
    public static int RATION_PARTY_POINTS = 30;
    /** On the march (party member outside the town's land): hunger percent; beyond FAR blocks from the hall it is FAR_PERCENT. */
    public static int MARCH_HUNGER_PERCENT = 150, MARCH_FAR_BLOCKS = 256, MARCH_FAR_HUNGER_PERCENT = 200;
    /** A hungry marcher without a ration: mood penalty; weakness and slowness while starving. */
    public static int MARCH_STARVING_MOOD = -8;
    /** Expedition rations: nutrition per member per day away; without the full ration the party's power falls to MIN percent. */
    public static int EXPEDITION_RATION_PER_DAY = 18, EXPEDITION_NO_RATION_POWER_PERCENT = 60;
    /** Convoy drivers' ration per day on the road; without it the convoy needs one more day. */
    public static int CONVOY_RATION_PER_DAY = 12;
    /** Wounded (below 70 % health): the body eats more while it heals. */
    public static int WOUNDED_HUNGER_PERCENT = 150;
    /** Broth at the healer: heal speed percent for broth / other soups and how long it lasts; the mood lift. */
    public static int BROTH_HEAL_PERCENT = 200, SOUP_HEAL_PERCENT = 150, BROTH_TICKS = 1200, BROTH_MOOD = 4;

    // ---- wave W6: feasts by choice, dishes that help, hungry neighbours ----
    /** Feast kinds started at the town hall cost this many regular feasts and last this many days. */
    public static int FEAST_COST_MULT = 3, FEAST_DAYS = 3;
    /** "A feast for all": mood; "Wedding feast": romance and births x WEDDING_MULT; "Labour feast": work speed percent. */
    public static int FEAST_MOOD = 20, FEAST_WEDDING_MOOD = 6, FEAST_WEDDING_MULT = 3, FEAST_WORK_PERCENT = 115;
    /** Hearty stew: heavy trades work faster for a day; field bread: absorption for fighters (amplifier, ticks). */
    public static int HEARTY_WORK_PERCENT = 125, HEARTY_TICKS = 24000, HEARTY_MOOD = 3;
    public static int FIELD_BREAD_ABSORPTION = 1, FIELD_BREAD_TICKS = 12000;
    /** The cook keeps this many of each helping dish per worker who wants it (capped). */
    public static int HELPING_DISH_PER_WORKER = 1, HELPING_DISH_MAX = 8;
    /** Neighbour villages in famine: chance of a famine request (winter / otherwise), its marks and relation. */
    public static int VILLAGE_FAMINE_CHANCE_WINTER = 35, VILLAGE_FAMINE_CHANCE = 15, VILLAGE_FAMINE_MARKS = 24, VILLAGE_FAMINE_RELATION = 25;
    /** A player's town starves below this much food per resident: towns linked by road (or within the radius) hear of it daily. */
    public static int TOWN_FAMINE_FOOD_PER_RESIDENT = 3, TOWN_FAMINE_NEWS_RADIUS = 600;

    // ---- wave W7: the samurai blade ----
    /** Blade stats: durability, attack damage over the bare hand (sword formula), attack speed (vanilla sword -2.4). */
    public static int SAMURAI_BLADE_DURABILITY = 2400;
    public static float SAMURAI_BLADE_DAMAGE = 3.5f, SAMURAI_BLADE_SPEED = -1.8f;
    /** The dash: blocks, cooldown, damage dealt to each foe on its path (x10). */
    public static int SAMURAI_DASH_BLOCKS = 4, SAMURAI_DASH_COOLDOWN_TICKS = 300, SAMURAI_DASH_DAMAGE_X10 = 110;
    /** Settlers dash when the target is this far (x10 blocks) and in sight. */
    public static int SAMURAI_SETTLER_DASH_MIN_X10 = 20, SAMURAI_SETTLER_DASH_MAX_X10 = 45;

    // ---- wave W8: the Samurai nation ----
    /** War is declared when the samurai blade is researched; the first raid comes after FIRST_DAYS, then every RAID_DAYS. */
    public static int SAMURAI_WAR_FIRST_DAYS = 3, SAMURAI_RAID_DAYS = 10;
    /** Raid size: small parties (base + per town tier + per won samurai raid, capped). Every NINJA_EVERY-th is a ninja. */
    public static int SAMURAI_RAID_BASE = 3, SAMURAI_RAID_PER_TIER = 1, SAMURAI_RAID_MAX = 9, SAMURAI_NINJA_EVERY = 3;
    /** Ninja mask: on a melee hit the wearer steps behind the target (cooldown). Suit: two shadow clones (cooldown). */
    public static int NINJA_MASK_COOLDOWN_TICKS = 400, NINJA_SUIT_COOLDOWN_TICKS = 600;
    public static int SHADOW_CLONE_HEALTH = 10, SHADOW_CLONE_DAMAGE = 2, SHADOW_CLONE_LIFE_TICKS = 400;
    /** Drop chances in percent: the worn ninja gear, the blade, and the rare materials. */
    public static int NINJA_GEAR_DROP_PERCENT = 5, SAMURAI_BLADE_DROP_PERCENT = 4, TAMAHAGANE_DROP_PERCENT = 6, SHADOW_SILK_DROP_PERCENT = 6;

    // ---- wave W9: the samurai camp and the shadow arts ----
    /** The dojo appears 220..360 blocks from a town at war; its garrison drops the rare materials more often. */
    public static int DOJO_MIN_DIST = 220, DOJO_MAX_DIST = 360, DOJO_GARRISON = 6, DOJO_MATERIAL_DROP_PERCENT = 15;
}
