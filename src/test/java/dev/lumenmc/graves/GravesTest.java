package dev.lumenmc.graves;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class GravesTest {
    @Test
    void spanishVariantsGetSpanishAndEverythingElseEnglish() {
        assertEquals("es_ar", Lang.fileFor("es_mx"));
        assertEquals("en_us", Lang.fileFor("fr_fr"));
        assertEquals("en_us", Lang.fileFor(null));
    }

    @Test
    void bothLangFilesHaveTheSameKeysAndPlaceholders() {
        var en = Lang.load("en_us");
        var es = Lang.load("es_ar");
        assertFalse(en.isEmpty());
        assertEquals(en.keySet(), es.keySet());
        Pattern ph = Pattern.compile("%\\d\\$s");
        for (String k : en.keySet()) {
            assertEquals(placeholders(ph, en.get(k)), placeholders(ph, es.get(k)), "placeholders in " + k);
        }
    }

    private static List<String> placeholders(Pattern p, String s) {
        Matcher m = p.matcher(s);
        List<String> out = new java.util.ArrayList<>();
        while (m.find()) out.add(m.group());
        out.sort(null);
        return out;
    }

    @Test
    void messagesAreFormattedInTheClientLanguage() {
        assertTrue(Lang.tr("es_ar", "lumengraves.opened", 3).contains("recuperaste 3"));
        assertTrue(Lang.tr("en_us", "lumengraves.opened", 3).contains("3 stacks"));
    }

    @Test
    void configSanitizeFixesBadValues() {
        Config c = new Config();
        c.hours = -2; c.maxGraves = -1; c.searchRadius = 99; c.searchUp = -5;
        c.sanitize();
        assertEquals(12.0, c.hours);
        assertEquals(0, c.maxGraves);
        assertEquals(16, c.searchRadius);
        assertEquals(0, c.searchUp);
        assertEquals(12 * 3_600_000L, new Config().durationMillis());
    }

    @Test
    void totalExperienceComesFromLevelAndProgress() {
        assertEquals(0, Graves.totalXp(0, 0f, 7));
        assertEquals(352, Graves.totalXp(16, 0f, 42));
        assertEquals(1507, Graves.totalXp(31, 0f, 121));
        assertEquals(1628 + 65, Graves.totalXp(32, 0.5f, 130));
        assertEquals(Integer.MAX_VALUE, Graves.totalXp(1_000_000, 0f, 9));
    }

    @Test
    void offsetsAreNearestFirst() {
        var o = SpotFinder.offsets(3);
        assertEquals(49, o.size());
        assertArrayEquals(new int[]{0, 0}, o.get(0));
        int last = -1;
        for (int[] v : o) {
            int d = v[0] * v[0] + v[1] * v[1];
            assertTrue(d >= last);
            last = d;
        }
        assertEquals(1, SpotFinder.offsets(0).size());
    }

    @Test
    void clampKeepsGravesInsideTheWorld() {
        assertEquals(-64, SpotFinder.clampY(-500, -64, 320));
        assertEquals(319, SpotFinder.clampY(900, -64, 320));
        assertEquals(70, SpotFinder.clampY(70, -64, 320));
    }

    @Test
    void timeAndHoursFormatting() {
        assertEquals("6", Graves.hoursText(6.0));
        assertEquals("1.5", Graves.hoursText(1.5));
        assertEquals("1 h 05 min", Graves.remaining(65 * 60_000L));
        assertEquals("0 h 00 min", Graves.remaining(-5));
    }

    @Test
    void hugeHoursDoNotOverflowTheExpiry() {
        Config c = new Config();
        c.hours = 1e300;
        c.sanitize();
        assertTrue(System.currentTimeMillis() + c.durationMillis() > System.currentTimeMillis());
        c.hours = Double.NaN;
        assertEquals(12.0, c.sanitize().hours);
    }

    @Test
    void untouchedOldDefaultMovesToTwelveHoursOnce(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path f = dir.resolve("lumengraves.json");
        java.nio.file.Files.writeString(f, "{\"hours\": 6.0, \"maxGraves\": 2}");
        Config c = Config.load(f);
        assertEquals(12.0, c.hours);
        assertEquals(2, c.maxGraves, "other values are kept");
        assertTrue(java.nio.file.Files.readString(f).contains("\"hours\": 12.0"), "the applied file says 12");

        java.nio.file.Files.writeString(f, "{\"hours\": 3.0}");
        assertEquals(3.0, Config.load(f).hours, "an edited value is kept");

        java.nio.file.Files.writeString(f, "{\"configVersion\": 1, \"hours\": 6.0}");
        assertEquals(6.0, Config.load(f).hours, "6 set after the upgrade is kept");
    }

    @Test
    void brokenConfigFileIsKeptAndDefaultsAreUsed(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path f = dir.resolve("lumengraves.json");
        String broken = "{ \"hours\": 3, oops";
        java.nio.file.Files.writeString(f, broken);
        Config c = Config.load(f);
        assertEquals(12.0, c.hours);
        assertEquals(broken, java.nio.file.Files.readString(f), "the user's file must not be overwritten");
        java.nio.file.Files.writeString(f, "{\"hours\": 12}");
        assertEquals(12.0, Config.load(f).hours);
        java.nio.file.Files.delete(f);
        Config.load(f);
        assertTrue(java.nio.file.Files.readString(f).contains("maxGraves"), "defaults are written when there is no file");
    }
}
