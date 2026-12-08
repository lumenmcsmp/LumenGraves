package dev.lumenmc.graves;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

/** config/lumengraves.json. Read when the server starts. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static Config INSTANCE = new Config();
    /** Ten years: a bigger value would overflow the expiry time. */
    static final double MAX_HOURS = 87_600;

    static final double DEFAULT_HOURS = 12.0;
    private static final double OLD_DEFAULT_HOURS = 6.0;
    private static final int VERSION = 1;

    /** Set by the mod. A file without it was written by 0.2.3 or older. */
    public int configVersion = VERSION;
    /** Master switch. Off = vanilla death drops. */
    public boolean enabled = true;
    /** Hours a grave keeps the items before they drop on the ground. */
    public double hours = DEFAULT_HOURS;
    /** Graves per player (0 = unlimited). Past the limit the oldest grave drops its items. */
    public int maxGraves = 5;
    /** Tell the player where the grave is when they respawn, and when a grave expires. */
    public boolean notify = true;
    /** How many blocks around the death spot to look for a free place when it is occupied. */
    public int searchRadius = 3;
    /** How many blocks above the death spot to look (void and lava deaths). */
    public int searchUp = 32;
    /** Recovering a grave wears the worn backpack again when the player has none on (needs LumenBackpacks). Otherwise it goes to the inventory. */
    public boolean reequipBackpack = true;
    /** Items dropped by a grave (expired or broken) never despawn. */
    public boolean dropsNeverDespawn = true;

    /** Keeps values in a usable range. */
    public Config sanitize() {
        if (!(hours > 0) || Double.isInfinite(hours)) hours = DEFAULT_HOURS;
        hours = Math.min(hours, MAX_HOURS); // expires = now + millis must not overflow a long
        if (maxGraves < 0) maxGraves = 0;
        searchRadius = Math.max(0, Math.min(searchRadius, 16));
        searchUp = Math.max(0, Math.min(searchUp, 256));
        return this;
    }

    public long durationMillis() {
        return (long) (hours * 3_600_000L);
    }

    public static void reload() {
        INSTANCE = load(FabricLoader.getInstance().getConfigDir().resolve("lumengraves.json"));
    }

    /**
     * One-time upgrade: up to 0.2.3 the mod wrote its default (hours 6.0) into the file, so a file without
     * {@code configVersion} that still says 6.0 is taken as never edited and moves to the new default.
     * Any other value is kept, and so is a 6.0 set after the upgrade.
     */
    private static Config parse(String json) {
        JsonObject o = GSON.fromJson(json, JsonObject.class);
        if (o == null) return null;
        Config c = GSON.fromJson(o, Config.class);
        if (!o.has("configVersion") && c.hours == OLD_DEFAULT_HOURS) c.hours = DEFAULT_HOURS;
        c.configVersion = VERSION;
        return c;
    }

    /** Reads the file (defaults if missing). A file that cannot be parsed is left untouched (never overwritten) and defaults are used. */
    static Config load(Path path) {
        Config c = null;
        boolean broken = false;
        try {
            if (Files.exists(path)) c = parse(Files.readString(path));
        } catch (Exception e) {
            broken = true;
            System.err.println("[LumenGraves] bad config " + path.getFileName() + ", using defaults and leaving the file as it is: " + e);
        }
        if (c == null) c = new Config();
        c.sanitize();
        if (!broken) {
            try {
                Files.createDirectories(path.getParent());
                Files.writeString(path, GSON.toJson(c));
            } catch (Exception e) {
                System.err.println("[LumenGraves] could not save config: " + e);
            }
        }
        return c;
    }
}
