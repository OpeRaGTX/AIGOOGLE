package io.github.operagtx.hearthholm.client;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * PERF4: {@code config/hearthholm-client.json} - how much settler detail the client draws.
 * <ul>
 *   <li>{@code detailDistance} (32): past it a settler is drawn without the load in its arms, armour and clothing
 *       layers, the "!" and mentor badges;</li>
 *   <li>{@code bubbleDistance} (24): speech bubbles;</li>
 *   <li>{@code animDistance} (48): past it work poses, gestures and skirt swing stop (plain walking only);</li>
 *   <li>{@code lightMode} (false): halves every distance above and spawns half the butterflies and falling leaves.</li>
 * </ul>
 */
public final class ClientPerf {
    public static boolean lightMode = false;
    public static int detailDistance = 32;
    public static int bubbleDistance = 24;
    public static int animDistance = 48;

    private ClientPerf() {}

    private static double sq(int d) {
        double v = lightMode ? d / 2.0 : d;
        return v * v;
    }

    public static double detailSq() { return sq(detailDistance); }
    public static double bubbleSq() { return sq(bubbleDistance); }
    public static double animSq() { return sq(animDistance); }

    /** Share of the ambient butterflies and leaves still spawned. */
    public static float ambient() { return lightMode ? 0.5f : 1f; }

    public static void load() {
        Path file = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("hearthholm-client.json");
        try {
            if (Files.exists(file)) {
                JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                if (o.has("lightMode")) lightMode = o.get("lightMode").getAsBoolean();
                if (o.has("detailDistance")) detailDistance = Math.max(4, o.get("detailDistance").getAsInt());
                if (o.has("bubbleDistance")) bubbleDistance = Math.max(4, o.get("bubbleDistance").getAsInt());
                if (o.has("animDistance")) animDistance = Math.max(4, o.get("animDistance").getAsInt());
            }
            JsonObject root = new JsonObject();
            root.addProperty("lightMode", lightMode);
            root.addProperty("detailDistance", detailDistance);
            root.addProperty("bubbleDistance", bubbleDistance);
            root.addProperty("animDistance", animDistance);
            Files.createDirectories(file.getParent());
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            Hearthholm.LOG.warn("Cannot read client config, using defaults", ex);
        }
    }
}
