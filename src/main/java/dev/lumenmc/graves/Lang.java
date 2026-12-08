package dev.lumenmc.graves;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Texts for a server-only mod: vanilla clients have no lang file for them, so the server picks English or Spanish from the language the
 * player's client reports (any es_* is Spanish) and sends plain text.
 */
public final class Lang {
    private static final Map<String, Map<String, String>> FILES = new HashMap<>();

    private Lang() {}

    /** The lang file to use for a client language code such as "es_ar", "es_es" or "en_us". */
    public static String fileFor(String clientLanguage) {
        return clientLanguage != null && clientLanguage.toLowerCase(Locale.ROOT).startsWith("es") ? "es_ar" : "en_us";
    }

    public static String tr(String clientLanguage, String key, Object... args) {
        String file = fileFor(clientLanguage);
        String text = load(file).get(key);
        if (text == null) text = load("en_us").getOrDefault(key, key);
        return args.length == 0 ? text : String.format(Locale.ROOT, text, args);
    }

    static synchronized Map<String, String> load(String file) {
        return FILES.computeIfAbsent(file, f -> {
            Map<String, String> out = new HashMap<>();
            try (InputStream in = Lang.class.getResourceAsStream("/assets/" + LumenGraves.MODID + "/lang/" + f + ".json")) {
                if (in != null) {
                    JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                    o.entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsString()));
                }
            } catch (Exception e) {
                System.err.println("[LumenGraves] could not read lang file " + f + ": " + e);
            }
            return out;
        });
    }
}
