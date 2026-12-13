package io.github.operagtx.hearthholm.blueprint;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Blueprints shipped in {@code data/hearthholm/blueprints/} (listed in {@code index.json}) plus
 * any registered through the API. Order is stable: construction stakes store an index, so new
 * blueprints must be appended to the index, never inserted.
 */
public final class BlueprintLibrary {
    private static final List<Identifier> IDS = new ArrayList<>();
    private static final Map<Identifier, JsonObject> RAW = new HashMap<>();
    private static final Map<Identifier, Blueprint> PARSED = new HashMap<>();

    private BlueprintLibrary() {}

    public static void bootstrap() {
        JsonObject index = read("/data/hearthholm/blueprints/index.json");
        if (index == null) return;
        for (JsonElement e : index.getAsJsonArray("blueprints")) {
            String name = e.getAsString();
            JsonObject json = read("/data/hearthholm/blueprints/" + name + ".json");
            if (json == null) {
                Hearthholm.LOG.warn("Missing blueprint {}", name);
                continue;
            }
            Identifier id = Hearthholm.id(name);
            IDS.add(id);
            RAW.put(id, json);
        }
    }

    /**
     * Wave G2: a fort layout from {@code data/hearthholm/blueprints/forts/<name>.json} (not in the builder list).
     * Its markers (chests, banner, cage, spawn spots) are in {@code forts/<name>.meta.json}: see {@link #fortMeta}.
     */
    public static synchronized @Nullable Blueprint fort(String name) {
        Identifier id = Hearthholm.id("forts/" + name);
        if (!RAW.containsKey(id) && !PARSED.containsKey(id)) {
            JsonObject json = read("/data/hearthholm/blueprints/forts/" + name + ".json");
            if (json == null) return null;
            RAW.put(id, json);
        }
        return get(id);
    }

    /** Wave G3: a neighbour village layout from {@code blueprints/villages/<name>.json} (markers: {@link #villageMeta}). */
    public static synchronized @Nullable Blueprint village(String name) {
        Identifier id = Hearthholm.id("villages/" + name);
        if (!RAW.containsKey(id) && !PARSED.containsKey(id)) {
            JsonObject json = read("/data/hearthholm/blueprints/villages/" + name + ".json");
            if (json == null) return null;
            RAW.put(id, json);
        }
        return get(id);
    }

    /** Wave G3: the marker file of a village layout (same x, layer, z frame as the blueprint), or null. */
    public static @Nullable JsonObject villageMeta(String name) {
        return read("/data/hearthholm/blueprints/villages/" + name + ".meta.json");
    }

    /** Wave G2: the marker file of a fort layout (same x, layer, z frame as the blueprint), or null. */
    public static @Nullable JsonObject fortMeta(String name) {
        return read("/data/hearthholm/blueprints/forts/" + name + ".meta.json");
    }

    private static @Nullable JsonObject read(String path) {
        try (InputStream in = BlueprintLibrary.class.getResourceAsStream(path)) {
            if (in == null) return null;
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception ex) {
            Hearthholm.LOG.error("Cannot read {}", path, ex);
            return null;
        }
    }

    /** Wave E: settlement tier index (camp 0, hamlet 1, village 2, town 3) that unlocks a blueprint; unlisted ones are free. The watchtower needs a village (wave F; already built towers are unaffected). */
    private static final Map<String, Integer> TIER = Map.ofEntries(
            Map.entry("workshop", 1), Map.entry("farmhouse", 1), Map.entry("tavern", 2), Map.entry("market_stall", 2),
            Map.entry("barracks", 2), Map.entry("barracks_2", 3), Map.entry("infirmary", 1), Map.entry("infirmary_2", 2), Map.entry("barracks_3", 3), Map.entry("wall_section", 3), Map.entry("watchtower", 2),
            // wave N5: the village buildings. Camp: woodshed (listed as 0 for the docs); hamlet: the four workshops; village: greenhouse, mason's yard, stable, chapel, school;
            // wave S1: bathhouse, library, manor are scroll-only (see SCROLL_ONLY): no tier opens them, only an expedition scroll, the chapter II reward or the story finale; the 3 stays as the display tier
            Map.entry("woodshed", 0), Map.entry("bakery", 1), Map.entry("smithy", 1), Map.entry("carpenter_shop", 1), Map.entry("herbalist_hut", 1),
            Map.entry("greenhouse", 2), Map.entry("mason_yard", 2), Map.entry("stable", 2), Map.entry("chapel", 2), Map.entry("school", 2),
            Map.entry("bathhouse", 3), Map.entry("library", 3), Map.entry("manor", 3),
            // wave G4: the great buildings (the founder's monument a village may raise, the rest need a town)
            Map.entry("founder_monument", 2), Map.entry("cathedral", 3), Map.entry("lighthouse", 3), Map.entry("great_forge", 3),
            Map.entry("theatre", 3),   // wave B2
            Map.entry("harbor", 1),    // wave T4: the pier with its mooring post
            Map.entry("union_monument", 2),   // wave V1: shared Union Stone monument
            Map.entry("pen_farm", 0));   // wave U1: eight pens, the herder works over the fence

    /** Wave S1: the rare plans that NO settlement tier opens: only a scroll (expedition reward), the chapter II reward or the story finale puts them into {@code civic.unlocked}. */
    private static final java.util.Set<String> SCROLL_ONLY = java.util.Set.of("bathhouse", "library", "manor");

    public static boolean isScrollOnly(Identifier id) {
        return SCROLL_ONLY.contains(id.getPath());
    }

    /** Wave W3: plans opened only by a laboratory research (the research puts the plan into {@code civic.unlocked}). */
    private static final Map<String, String> RESEARCH_ONLY = Map.of("ballista_tower", "ballista_tower");

    public static @org.jetbrains.annotations.Nullable String researchFor(Identifier id) {
        return RESEARCH_ONLY.get(id.getPath());
    }

    public static int requiredTier(Identifier id) {
        return TIER.getOrDefault(id.getPath(), 0);
    }

    /** What a locked plan needs, for messages: the tier name, or "a plan scroll" for the scroll-only plans. */
    public static net.minecraft.network.chat.Component requirementLabel(Identifier id) {
        String tech = researchFor(id);
        if (tech != null) return net.minecraft.network.chat.Component.translatable("gui.hearthholm.research_requirement",
                net.minecraft.network.chat.Component.translatable("lab.hearthholm.tech." + tech));
        return isScrollOnly(id) ? net.minecraft.network.chat.Component.translatable("gui.hearthholm.scroll_requirement")
                : io.github.operagtx.hearthholm.settlement.SettlementTier.TIERS.get(requiredTier(id)).label();
    }

    /** Blueprints a tier unlocks (file names), for hints (scroll-only plans are never listed: the tier does not open them). */
    public static List<String> unlockedAt(int tier) {
        List<String> out = new ArrayList<>();
        for (Identifier id : IDS) if (requiredTier(id) == tier && !isScrollOnly(id) && researchFor(id) == null) out.add(id.getPath());
        return out;
    }

    public static boolean isUnlocked(Identifier id, int tierIndex, java.util.Collection<String> bought) {
        if (bought.contains(id.getPath())) return true;
        return !isScrollOnly(id) && researchFor(id) == null && tierIndex >= requiredTier(id);
    }

    public static synchronized void register(Blueprint bp) {
        if (!IDS.contains(bp.id())) IDS.add(bp.id());
        PARSED.put(bp.id(), bp);
    }

    public static List<Identifier> ids() {
        return Collections.unmodifiableList(IDS);
    }

    public static List<String> labelKeys() {
        List<String> out = new ArrayList<>();
        for (Identifier id : IDS) out.add("blueprint." + id.getNamespace() + "." + id.getPath());
        return out;
    }

    public static List<Blueprint> all() {
        List<Blueprint> out = new ArrayList<>();
        for (Identifier id : IDS) {
            Blueprint b = get(id);
            if (b != null) out.add(b);
        }
        return out;
    }

    public static @Nullable Blueprint byIndex(int index) {
        return index >= 0 && index < IDS.size() ? get(IDS.get(index)) : null;
    }

    public static synchronized @Nullable Blueprint get(Identifier id) {
        Blueprint b = PARSED.get(id);
        if (b != null) return b;
        JsonObject raw = RAW.get(id);
        if (raw == null) return null;
        try {
            b = parse(id, raw);
            PARSED.put(id, b);
            return b;
        } catch (Exception ex) {
            Hearthholm.LOG.error("Bad blueprint {}", id, ex);
            RAW.remove(id);
            return null;
        }
    }

    private static Blueprint parse(Identifier id, JsonObject json) throws Exception {
        Map<Character, BlockState> palette = new HashMap<>();
        palette.put('.', Blocks.AIR.defaultBlockState());
        palette.put(' ', Blocks.AIR.defaultBlockState());
        for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("palette").entrySet()) {
            String value = e.getValue().getAsString();
            BlockState state = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, value, false).blockState();
            palette.put(e.getKey().charAt(0), state);
        }
        JsonArray layers = json.getAsJsonArray("layers");
        int height = layers.size();
        int depth = layers.get(0).getAsJsonArray().size();
        int width = layers.get(0).getAsJsonArray().get(0).getAsString().length();
        BlockState[] cells = new BlockState[width * height * depth];
        for (int y = 0; y < height; y++) {
            JsonArray rows = layers.get(y).getAsJsonArray();
            for (int z = 0; z < depth; z++) {
                String row = rows.get(z).getAsString();
                for (int x = 0; x < width; x++) {
                    char c = x < row.length() ? row.charAt(x) : '~';
                    if (c == '~') continue;
                    BlockState s = palette.get(c);
                    if (s == null) throw new IllegalArgumentException("Unknown palette char '" + c + "' in " + id);
                    cells[(y * depth + z) * width + x] = s;
                }
            }
        }
        return new Blueprint(id, width, height, depth, cells);
    }
}
