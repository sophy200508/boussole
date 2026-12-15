package fr.boussole.famille;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Limites horaires 0.3.0 : règles (ScreenTimeRules) et addition du temps d’usage (UsageTally).
 * Java pur : aucun environnement Android, aucun réseau. Ne remplace pas les essais sur appareil réel.
 */
public final class ScreenTimeJvmTest {
    private static int passed;
    private static final String YOUTUBE = "com.google.android.youtube", GAME = "com.example.game", SCHOOL = "com.example.school";
    private static final String BASE = "{\"enabled\":true,\"timezone\":\"Europe/Paris\",\"dailyMinutes\":[120,120,120,120,120,180,0],"
            + "\"allowedRanges\":[[{\"start\":960,\"end\":1140}],[],[],[{\"start\":480,\"end\":720},{\"start\":960,\"end\":1200}],[],[],[]],"
            + "\"appLimits\":[{\"packageName\":\"com.google.android.youtube\",\"minutes\":30}],"
            + "\"alwaysAllowed\":[\"com.example.school\"],\"pauseUntil\":0}";
    private static final long MINUTE = 60000L, HOUR = 3600000L;

    interface Check { void run() throws Exception; }
    interface Change { void apply(JSONObject raw) throws Exception; }

    private static void check(String name, Check test) throws Exception { test.run(); passed++; System.out.println("PASS " + name); }
    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Mismatch: expected " + expected + " but was " + actual);
    }
    private static void truth(boolean value) { if (!value) throw new AssertionError("Expected true"); }
    private static void rejects(String name, Change change) throws Exception {
        check("rejects " + name, () -> {
            boolean rejected = false;
            try { JSONObject raw = base(); change.apply(raw); ScreenTimeRules.parse(raw); }
            catch (IllegalArgumentException expected) { rejected = true; }
            if (!rejected) throw new AssertionError("Accepted invalid input");
        });
    }

    private static JSONObject base() throws Exception { return new JSONObject(BASE); }
    private static ScreenTimeRules rules(Change change) throws Exception { JSONObject raw = base(); change.apply(raw); return ScreenTimeRules.parse(raw); }
    private static ScreenTimeRules rules() throws Exception { return ScreenTimeRules.parse(base()); }
    private static long at(String zone, int year, int month, int day, int hour, int minute) {
        return ZonedDateTime.of(year, month, day, hour, minute, 0, 0, ZoneId.of(zone)).toInstant().toEpochMilli();
    }
    /** Jeudi 19 novembre 2026 (jour 3) à Paris : plages 08:00–12:00 et 16:00–20:00, 120 minutes par jour. */
    private static long thursday(int hour, int minute) { return at("Europe/Paris", 2026, 11, 19, hour, minute); }
    /** Dimanche 22 novembre 2026 (jour 6) : 0 minute, aucune plage. */
    private static long sunday(int hour, int minute) { return at("Europe/Paris", 2026, 11, 22, hour, minute); }
    private static JSONArray unlimitedDays() { return new JSONArray(new int[]{1440, 1440, 1440, 1440, 1440, 1440, 1440}); }

    public static void main(String[] ignored) throws Exception {
        // --- Analyse et forme canonique ---
        check("valid block parses and keeps its canonical form", () -> {
            ScreenTimeRules parsed = rules();
            equal(BASE, parsed.canonical());
            equal(BASE, ScreenTimeRules.parse(new JSONObject(parsed.canonical())).canonical());
            truth(parsed.enabled);
            equal("Europe/Paris", parsed.timezone);
            equal(0L, parsed.pauseUntil);
        });
        check("canonical form sorts applications whatever the received order", () -> {
            ScreenTimeRules first = rules(raw -> {
                raw.put("appLimits", new JSONArray("[{\"packageName\":\"org.zeta.app\",\"minutes\":10},{\"packageName\":\"com.alpha.app\",\"minutes\":20}]"));
                raw.put("alwaysAllowed", new JSONArray("[\"org.school.b\",\"com.school.a\"]"));
            });
            ScreenTimeRules second = rules(raw -> {
                raw.put("appLimits", new JSONArray("[{\"minutes\":20,\"packageName\":\"com.alpha.app\"},{\"minutes\":10,\"packageName\":\"org.zeta.app\"}]"));
                raw.put("alwaysAllowed", new JSONArray("[\"com.school.a\",\"org.school.b\"]"));
            });
            equal(first.canonical(), second.canonical());
            truth(first.canonical().indexOf("com.alpha.app") < first.canonical().indexOf("org.zeta.app"));
        });
        check("accessors expose days, ranges and applications without sharing internal state", () -> {
            ScreenTimeRules parsed = rules();
            equal(120, parsed.dailyLimitOn(0)); equal(180, parsed.dailyLimitOn(5)); equal(0, parsed.dailyLimitOn(6));
            equal(2, parsed.rangesOn(3).length); equal(480, parsed.rangesOn(3)[0][0]); equal(1200, parsed.rangesOn(3)[1][1]);
            equal(0, parsed.rangesOn(1).length);
            parsed.rangesOn(3)[0][0] = 0;
            equal(480, parsed.rangesOn(3)[0][0]);
            equal(30, parsed.appLimit(YOUTUBE)); equal(-1, parsed.appLimit(GAME)); equal(-1, parsed.appLimit(null));
            truth(parsed.isAlwaysAllowed(SCHOOL)); truth(!parsed.isAlwaysAllowed(GAME)); truth(!parsed.isAlwaysAllowed(null));
            boolean readOnly = false;
            try { parsed.appLimits().put(GAME, 5); } catch (UnsupportedOperationException expected) { readOnly = true; }
            truth(readOnly);
            readOnly = false;
            try { parsed.alwaysAllowed().add(GAME); } catch (UnsupportedOperationException expected) { readOnly = true; }
            truth(readOnly);
        });
        check("package names are validated strictly", () -> {
            truth(ScreenTimeRules.validPackage("com.example.app")); truth(ScreenTimeRules.validPackage("a.b_1"));
            truth(!ScreenTimeRules.validPackage("app")); truth(!ScreenTimeRules.validPackage("1com.example"));
            truth(!ScreenTimeRules.validPackage("com.example.")); truth(!ScreenTimeRules.validPackage("com example.app"));
            truth(!ScreenTimeRules.validPackage(null));
        });
        check("null block is rejected", () -> {
            boolean rejected = false;
            try { ScreenTimeRules.parse(null); } catch (IllegalArgumentException expected) { rejected = true; }
            truth(rejected);
        });
        rejects("enabled given as a string", raw -> raw.put("enabled", "true"));
        rejects("missing key", raw -> raw.remove("pauseUntil"));
        rejects("unknown extra key", raw -> raw.put("locationEnabled", true));
        rejects("key replaced by an unknown one", raw -> { raw.remove("alwaysAllowed"); raw.put("neverAllowed", new JSONArray()); });
        rejects("eight days", raw -> raw.put("dailyMinutes", new JSONArray(new int[]{1, 2, 3, 4, 5, 6, 7, 8})));
        rejects("six days", raw -> raw.put("dailyMinutes", new JSONArray(new int[]{1, 2, 3, 4, 5, 6})));
        rejects("daily minutes above 1440", raw -> raw.getJSONArray("dailyMinutes").put(2, 1441));
        rejects("negative daily minutes", raw -> raw.getJSONArray("dailyMinutes").put(2, -1));
        rejects("decimal daily minutes", raw -> raw.getJSONArray("dailyMinutes").put(2, 30.5));
        rejects("daily minutes given as a string", raw -> raw.getJSONArray("dailyMinutes").put(2, "30"));
        rejects("daily minutes given as a boolean", raw -> raw.getJSONArray("dailyMinutes").put(2, true));
        rejects("six days of ranges", raw -> raw.getJSONArray("allowedRanges").remove(6));
        rejects("range ending before it starts", raw -> raw.getJSONArray("allowedRanges").put(1, new JSONArray("[{\"start\":600,\"end\":540}]")));
        rejects("empty range", raw -> raw.getJSONArray("allowedRanges").put(1, new JSONArray("[{\"start\":600,\"end\":600}]")));
        rejects("range ending after midnight", raw -> raw.getJSONArray("allowedRanges").put(1, new JSONArray("[{\"start\":1380,\"end\":1441}]")));
        rejects("more than four ranges in a day", raw -> raw.getJSONArray("allowedRanges").put(1, new JSONArray(
                "[{\"start\":0,\"end\":10},{\"start\":20,\"end\":30},{\"start\":40,\"end\":50},{\"start\":60,\"end\":70},{\"start\":80,\"end\":90}]")));
        rejects("range with an extra field", raw -> raw.getJSONArray("allowedRanges").put(1, new JSONArray("[{\"start\":0,\"end\":10,\"label\":\"x\"}]")));
        rejects("range without end", raw -> raw.getJSONArray("allowedRanges").put(1, new JSONArray("[{\"start\":0,\"until\":10}]")));
        rejects("day of ranges that is not a list", raw -> raw.getJSONArray("allowedRanges").put(1, "08:00-12:00"));
        rejects("duplicate application limit", raw -> raw.put("appLimits", new JSONArray(
                "[{\"packageName\":\"com.example.game\",\"minutes\":10},{\"packageName\":\"com.example.game\",\"minutes\":20}]")));
        rejects("application limit of zero minute", raw -> raw.put("appLimits", new JSONArray("[{\"packageName\":\"com.example.game\",\"minutes\":0}]")));
        rejects("application limit with an invalid package name", raw -> raw.put("appLimits", new JSONArray("[{\"packageName\":\"game\",\"minutes\":10}]")));
        rejects("application limit with an extra field", raw -> raw.put("appLimits", new JSONArray("[{\"packageName\":\"com.example.game\",\"minutes\":10,\"x\":1}]")));
        rejects("more than fifty application limits", raw -> {
            JSONArray many = new JSONArray();
            for (int i = 0; i < 51; i++) many.put(new JSONObject().put("packageName", "com.example.app" + i).put("minutes", 10));
            raw.put("appLimits", many);
        });
        rejects("duplicate always-allowed application", raw -> raw.put("alwaysAllowed", new JSONArray("[\"com.example.school\",\"com.example.school\"]")));
        rejects("application both limited and always allowed", raw -> raw.put("alwaysAllowed", new JSONArray("[\"com.google.android.youtube\"]")));
        rejects("always-allowed entry that is not a string", raw -> raw.put("alwaysAllowed", new JSONArray("[42]")));
        rejects("empty time zone", raw -> raw.put("timezone", ""));
        rejects("malformed time zone", raw -> raw.put("timezone", "Europe/Paris; x"));
        rejects("time zone given as an offset", raw -> raw.put("timezone", "+01:00"));
        rejects("well-formed but unknown time zone", raw -> raw.put("timezone", "Mars/Olympus"));
        rejects("negative pause", raw -> raw.put("pauseUntil", -1));
        rejects("pause beyond the accepted bound", raw -> raw.put("pauseUntil", ScreenTimeRules.MAX_PAUSE_UNTIL + 1));
        rejects("pause given as a string", raw -> raw.put("pauseUntil", "0"));

        // --- Jours, fuseaux et changement d’heure ---
        check("Monday is day 0 and Sunday day 6 in the rule time zone", () -> {
            ScreenTimeRules parsed = rules();
            equal(0, parsed.dayIndex(at("Europe/Paris", 2026, 11, 16, 12, 0)));
            equal(3, parsed.dayIndex(thursday(12, 0)));
            equal(6, parsed.dayIndex(sunday(12, 0)));
            equal(600, parsed.minuteOfDay(thursday(10, 0)));
            equal("2026-11-19", parsed.dateKey(thursday(23, 59)));
            equal(120, parsed.dailyLimit(thursday(10, 0)));
            equal(0, parsed.dailyLimit(sunday(10, 0)));
        });
        check("the same instant falls on different days depending on the parent time zone", () -> {
            long instant = at("UTC", 2026, 11, 19, 23, 30);
            ScreenTimeRules paris = rules(), newYork = rules(raw -> raw.put("timezone", "America/New_York"));
            equal(4, paris.dayIndex(instant)); equal(30, paris.minuteOfDay(instant)); equal("2026-11-20", paris.dateKey(instant));
            equal(3, newYork.dayIndex(instant)); equal(18 * 60 + 30, newYork.minuteOfDay(instant)); equal("2026-11-19", newYork.dateKey(instant));
            equal(at("Europe/Paris", 2026, 11, 20, 0, 0), paris.dayStart(instant));
            equal(at("America/New_York", 2026, 11, 19, 0, 0), newYork.dayStart(instant));
        });
        check("day start follows daylight-saving changes (23 h and 25 h days)", () -> {
            ScreenTimeRules parsed = rules();
            long spring = at("Europe/Paris", 2026, 3, 29, 12, 0), autumn = at("Europe/Paris", 2026, 10, 25, 12, 0);
            equal(11 * HOUR, spring - parsed.dayStart(spring));
            equal(13 * HOUR, autumn - parsed.dayStart(autumn));
            equal(720, parsed.minuteOfDay(spring)); equal(720, parsed.minuteOfDay(autumn));
            equal(6, parsed.dayIndex(spring)); equal(6, parsed.dayIndex(autumn));
        });
        check("UTC is accepted as a time zone", () -> equal(0, rules(raw -> raw.put("timezone", "UTC")).minuteOfDay(at("UTC", 2026, 11, 19, 0, 0))));

        // --- Décision ---
        check("inside an allowed range with time left: nothing is paused", () -> {
            ScreenTimeRules parsed = rules();
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, thursday(10, 0), true, 0, 0));
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, thursday(17, 0), true, 10 * MINUTE, 10 * MINUTE));
        });
        check("outside the allowed ranges: schedule pause, bounds are start-inclusive and end-exclusive", () -> {
            ScreenTimeRules parsed = rules();
            equal(ScreenTimeRules.SCHEDULE, parsed.decide(GAME, thursday(7, 59), true, 0, 0));
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, thursday(8, 0), true, 0, 0));
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, thursday(11, 59), true, 0, 0));
            equal(ScreenTimeRules.SCHEDULE, parsed.decide(GAME, thursday(12, 0), true, 0, 0));
            equal(ScreenTimeRules.SCHEDULE, parsed.decide(GAME, thursday(13, 0), false, 0, 0));
            equal(ScreenTimeRules.SCHEDULE, parsed.decide(GAME, thursday(20, 0), true, 0, 0));
            truth(parsed.inAllowedRange(thursday(16, 0))); truth(!parsed.inAllowedRange(thursday(15, 59)));
        });
        check("a day without range has no schedule restriction", () -> {
            ScreenTimeRules parsed = rules();
            long tuesday = at("Europe/Paris", 2026, 11, 17, 3, 0);
            truth(parsed.inAllowedRange(tuesday));
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, tuesday, true, 0, 0));
        });
        check("always-allowed applications are never paused", () -> {
            ScreenTimeRules parsed = rules(raw -> raw.put("pauseUntil", thursday(23, 0)));
            equal(ScreenTimeRules.NONE, parsed.decide(SCHOOL, thursday(13, 0), true, 10 * HOUR, 10 * HOUR));
            equal(ScreenTimeRules.NONE, parsed.decide(SCHOOL, sunday(13, 0), false, 0, 0));
            equal(ScreenTimeRules.NONE, parsed.decide(null, thursday(13, 0), true, 0, 0));
        });
        check("temporary pause applies even when limits are disabled, and ends by itself", () -> {
            long end = thursday(18, 0);
            ScreenTimeRules parsed = rules(raw -> { raw.put("enabled", false); raw.put("pauseUntil", end); });
            truth(parsed.pauseActive(end - 1)); truth(!parsed.pauseActive(end)); truth(!parsed.pauseActive(end + 1));
            truth(parsed.inForce(end - 1)); truth(!parsed.inForce(end));
            equal(ScreenTimeRules.PAUSE, parsed.decide(GAME, end - 1, false, 0, 0));
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, end, true, 10 * HOUR, 10 * HOUR));
        });
        check("pause takes priority over the schedule and the daily duration", () -> {
            ScreenTimeRules parsed = rules(raw -> raw.put("pauseUntil", thursday(23, 0)));
            equal(ScreenTimeRules.PAUSE, parsed.decide(GAME, thursday(13, 0), true, 10 * HOUR, 0));
            equal(ScreenTimeRules.PAUSE, parsed.decide(GAME, thursday(10, 0), true, 0, 0));
        });
        check("disabled limits pause nothing", () -> {
            ScreenTimeRules parsed = rules(raw -> raw.put("enabled", false));
            truth(!parsed.inForce(thursday(13, 0)));
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, thursday(13, 0), true, 10 * HOUR, 10 * HOUR));
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, sunday(13, 0), true, 10 * HOUR, 10 * HOUR));
        });
        check("daily duration pauses exactly at the threshold", () -> {
            ScreenTimeRules parsed = rules();
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, thursday(10, 0), true, 120 * MINUTE - 1, 0));
            equal(ScreenTimeRules.DAILY, parsed.decide(GAME, thursday(10, 0), true, 120 * MINUTE, 0));
            equal(ScreenTimeRules.DAILY, parsed.decide(YOUTUBE, thursday(10, 0), true, 121 * MINUTE, 40 * MINUTE));
        });
        check("an unknown duration never pauses an application", () -> {
            ScreenTimeRules parsed = rules();
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, thursday(10, 0), false, 10 * HOUR, 10 * HOUR));
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, thursday(10, 0), false, 10 * HOUR, 10 * HOUR));
        });
        check("a day set to 0 minute pauses without needing any usage measure", () -> {
            ScreenTimeRules parsed = rules();
            equal(ScreenTimeRules.DAILY, parsed.decide(GAME, sunday(10, 0), false, 0, 0));
            equal(ScreenTimeRules.DAILY, parsed.decide(GAME, sunday(10, 0), true, 0, 0));
        });
        check("application duration pauses only that application, at the threshold", () -> {
            ScreenTimeRules parsed = rules();
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, thursday(10, 0), true, 30 * MINUTE, 30 * MINUTE - 1));
            equal(ScreenTimeRules.APP_LIMIT, parsed.decide(YOUTUBE, thursday(10, 0), true, 30 * MINUTE, 30 * MINUTE));
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, thursday(10, 0), true, 30 * MINUTE, 30 * MINUTE));
        });
        check("1440 minutes means no limit, for the day and for an application", () -> {
            ScreenTimeRules parsed = rules(raw -> {
                raw.put("dailyMinutes", unlimitedDays());
                raw.put("appLimits", new JSONArray("[{\"packageName\":\"com.google.android.youtube\",\"minutes\":1440}]"));
            });
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, thursday(10, 0), true, 24 * HOUR, 24 * HOUR));
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, thursday(10, 0), true, 24 * HOUR, 24 * HOUR));
        });
        check("usage access is required only by rules that count time", () -> {
            truth(rules().needsUsage());
            truth(!rules(raw -> raw.put("enabled", false)).needsUsage());
            truth(!rules(raw -> { raw.put("dailyMinutes", unlimitedDays()); raw.put("appLimits", new JSONArray()); }).needsUsage());
            truth(!rules(raw -> { raw.put("dailyMinutes", new JSONArray(new int[]{0, 1440, 0, 1440, 0, 1440, 0})); raw.put("appLimits", new JSONArray()); }).needsUsage());
            truth(rules(raw -> raw.put("dailyMinutes", unlimitedDays())).needsUsage());
            truth(rules(raw -> { raw.put("dailyMinutes", new JSONArray(new int[]{1440, 1440, 1439, 1440, 1440, 1440, 1440})); raw.put("appLimits", new JSONArray()); }).needsUsage());
        });
        check("the default state (nothing received) limits nothing", () -> {
            ScreenTimeRules off = ScreenTimeRules.OFF;
            truth(!off.enabled); truth(!off.inForce(thursday(10, 0))); truth(!off.needsUsage());
            equal(ScreenTimeRules.NONE, off.decide(GAME, thursday(3, 0), true, 24 * HOUR, 24 * HOUR));
            equal(off.canonical(), ScreenTimeRules.parse(new JSONObject(off.canonical())).canonical());
        });

        // --- Addition du temps d’usage ---
        // Version 0.4.3 : comme sur un appareil réel, chaque pause d’un changement d’application est suivie de l’arrêt
        // (STOPPED) ; une pause sans arrêt signifie désormais une fenêtre restée visible (tests « 0.4.3 »).
        final long day = rules().dayStart(thursday(10, 0));
        final UsageTally.Counted all = name -> true;
        check("a simple foreground interval is counted", () -> {
            UsageTally tally = new UsageTally(day);
            equal(day, tally.dayStart());
            tally.add(GAME, "Main", UsageTally.RESUMED, day + HOUR);
            tally.add(GAME, "Main", UsageTally.PAUSED, day + HOUR + 30 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + HOUR + 30 * MINUTE + 500);
            equal(30 * MINUTE, tally.app(GAME, day + 2 * HOUR, true));
            equal(30 * MINUTE, tally.total(all, day + 2 * HOUR, true));
            equal(0L, tally.app(YOUTUBE, day + 2 * HOUR, true)); equal(0L, tally.app(null, day + 2 * HOUR, true));
        });
        check("an application opened before midnight is counted from midnight only", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.RESUMED, day - 10 * MINUTE);
            tally.add(GAME, "Main", UsageTally.PAUSED, day + 20 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + 20 * MINUTE + 500);
            equal(20 * MINUTE, tally.app(GAME, day + HOUR, true));
        });
        check("an interval entirely before midnight is not counted", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.RESUMED, day - 30 * MINUTE);
            tally.add(GAME, "Main", UsageTally.PAUSED, day - 10 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, day - 10 * MINUTE + 500);
            equal(0L, tally.total(all, day + HOUR, true));
        });
        check("a first event that closes an unseen interval is credited from midnight", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.PAUSED, day + 15 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + 15 * MINUTE + 500);
            equal(15 * MINUTE, tally.app(GAME, day + HOUR, true));
        });
        check("a later orphan pause is not credited", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(null, null, UsageTally.SCREEN_NON_INTERACTIVE, day + 5 * MINUTE);
            tally.add(GAME, "Main", UsageTally.PAUSED, day + 15 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + 15 * MINUTE + 500);
            equal(0L, tally.app(GAME, day + HOUR, true));
        });
        check("event types that carry no interval information are ignored", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", 7, day + MINUTE);
            tally.add(GAME, "Main", UsageTally.PAUSED, day + 15 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + 15 * MINUTE + 500);
            equal(15 * MINUTE, tally.app(GAME, day + HOUR, true));
        });
        check("screen off, lock screen and shutdown close the current interval", () -> {
            int[] closing = {UsageTally.SCREEN_NON_INTERACTIVE, UsageTally.KEYGUARD_SHOWN, UsageTally.SHUTDOWN};
            for (int type : closing) {
                UsageTally tally = new UsageTally(day);
                tally.add(GAME, "Main", UsageTally.RESUMED, day + HOUR);
                tally.add(null, null, type, day + HOUR + 10 * MINUTE);
                tally.add(GAME, "Main", UsageTally.PAUSED, day + 2 * HOUR);
                tally.add(GAME, "Main", UsageTally.STOPPED, day + 2 * HOUR + 500);
                equal(10 * MINUTE, tally.app(GAME, day + 3 * HOUR, true));
            }
        });
        check("after an abrupt restart the open interval is dropped, not guessed", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.RESUMED, day + HOUR);
            tally.add(null, null, UsageTally.STARTUP, day + 6 * HOUR);
            equal(0L, tally.app(GAME, day + 7 * HOUR, true));
            tally.add(GAME, "Main", UsageTally.RESUMED, day + 7 * HOUR);
            tally.add(GAME, "Main", UsageTally.PAUSED, day + 7 * HOUR + 5 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + 7 * HOUR + 5 * MINUTE + 500);
            equal(5 * MINUTE, tally.app(GAME, day + 8 * HOUR, true));
        });
        check("the interval in progress is added only while the screen is on", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.RESUMED, day + 10 * MINUTE);
            equal(15 * MINUTE, tally.app(GAME, day + 25 * MINUTE, true));
            equal(0L, tally.app(GAME, day + 25 * MINUTE, false));
            equal(15 * MINUTE, tally.total(all, day + 25 * MINUTE, true));
            equal(0L, tally.total(all, day + 25 * MINUTE, false));
            equal(0L, tally.app(GAME, day + 5 * MINUTE, true));
        });
        check("switching applications closes the previous one, late pauses are ignored", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.RESUMED, day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, day + 10 * MINUTE);
            tally.add(GAME, "Main", UsageTally.PAUSED, day + 10 * MINUTE + 50);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + 10 * MINUTE + 50 + 500);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, day + 30 * MINUTE);
            tally.add(YOUTUBE, "Watch", UsageTally.STOPPED, day + 30 * MINUTE + 500);
            equal(10 * MINUTE, tally.app(GAME, day + HOUR, true));
            equal(20 * MINUTE, tally.app(YOUTUBE, day + HOUR, true));
            equal(30 * MINUTE, tally.total(all, day + HOUR, true));
        });
        check("moving between screens of the same application keeps one continuous interval", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Menu", UsageTally.RESUMED, day);
            tally.add(GAME, "Level", UsageTally.RESUMED, day + 5 * MINUTE);
            tally.add(GAME, "Menu", UsageTally.PAUSED, day + 5 * MINUTE + 80);
            tally.add(GAME, "Menu", UsageTally.STOPPED, day + 5 * MINUTE + 80 + 500);
            equal(12 * MINUTE, tally.app(GAME, day + 12 * MINUTE, true));
            tally.add(GAME, "Level", UsageTally.PAUSED, day + 20 * MINUTE);
            tally.add(GAME, "Level", UsageTally.STOPPED, day + 20 * MINUTE + 500);
            equal(20 * MINUTE, tally.app(GAME, day + HOUR, true));
        });
        check("the daily total only adds the applications retained by the filter", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.RESUMED, day);
            tally.add(SCHOOL, "Main", UsageTally.RESUMED, day + 10 * MINUTE);
            tally.add(SCHOOL, "Main", UsageTally.PAUSED, day + 50 * MINUTE);
            tally.add(SCHOOL, "Main", UsageTally.STOPPED, day + 50 * MINUTE + 500);
            tally.add(SCHOOL, "Main", UsageTally.RESUMED, day + HOUR);
            UsageTally.Counted limited = name -> !SCHOOL.equals(name);
            equal(10 * MINUTE, tally.total(limited, day + 2 * HOUR, true));
            equal(40 * MINUTE + HOUR + 10 * MINUTE, tally.total(all, day + 2 * HOUR, true));
        });
        check("0.4.1: the application currently open is known, and cleared when the screen goes off", () -> {
            UsageTally tally = new UsageTally(day);
            truth(tally.current() == null);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, day + HOUR);
            equal(YOUTUBE, tally.current());
            tally.add(YOUTUBE, "Player", UsageTally.RESUMED, day + HOUR + MINUTE);
            equal(YOUTUBE, tally.current());
            tally.add("com.example.other", "Panel", 7, day + HOUR + 2 * MINUTE);
            equal(YOUTUBE, tally.current());
            tally.add(GAME, "Main", UsageTally.RESUMED, day + 2 * HOUR);
            equal(GAME, tally.current());
            tally.add(GAME, "Main", UsageTally.PAUSED, day + 3 * HOUR);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + 3 * HOUR + 500);
            truth(tally.current() == null);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, day + 4 * HOUR);
            tally.add(null, null, UsageTally.SCREEN_NON_INTERACTIVE, day + 5 * HOUR);
            truth(tally.current() == null);
        });

        check("counted time feeds the decision: daily duration then application duration", () -> {
            ScreenTimeRules parsed = rules();
            UsageTally tally = new UsageTally(day);
            long start = thursday(8, 0);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            long now = start + 29 * MINUTE;
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, now, true, tally.total(all, now, true), tally.app(YOUTUBE, now, true)));
            now = start + 30 * MINUTE;
            equal(ScreenTimeRules.APP_LIMIT, parsed.decide(YOUTUBE, now, true, tally.total(all, now, true), tally.app(YOUTUBE, now, true)));
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, now, true, tally.total(all, now, true), tally.app(GAME, now, true)));
            tally.add(GAME, "Main", UsageTally.RESUMED, now);
            now = start + 119 * MINUTE;
            equal(ScreenTimeRules.NONE, parsed.decide(GAME, now, true, tally.total(all, now, true), tally.app(GAME, now, true)));
            now = start + 120 * MINUTE;
            equal(ScreenTimeRules.DAILY, parsed.decide(GAME, now, true, tally.total(all, now, true), tally.app(GAME, now, true)));
        });

        // --- 0.4.2 : indication de fenêtre, relecture avec chevauchement, journal des vérifications ---
        final String LAUNCHER = "com.sec.android.app.launcher";
        final UsageTally.Counted noLauncher = name -> !LAUNCHER.equals(name);
        check("0.4.2: a video whose opening Android missed is counted from the window hint", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, day + HOUR);
            tally.hint(YOUTUBE, day + HOUR + MINUTE);
            equal(10 * MINUTE, tally.total(noLauncher, day + HOUR + 11 * MINUTE, true));
            equal(10 * MINUTE, tally.app(YOUTUBE, day + HOUR + 11 * MINUTE, true));
            equal(0L, tally.total(noLauncher, day + HOUR + 11 * MINUTE, false));
            equal(0L, tally.app(YOUTUBE, day + HOUR + 11 * MINUTE, false));
        });
        check("0.4.2: the hint never adds time to an application Android already declares open", () -> {
            UsageTally tally = new UsageTally(day);
            tally.hint(YOUTUBE, day + HOUR);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, day + HOUR + 2000);
            equal(10 * MINUTE - 2000, tally.total(noLauncher, day + HOUR + 10 * MINUTE, true));
            equal(10 * MINUTE - 2000, tally.app(YOUTUBE, day + HOUR + 10 * MINUTE, true));
        });
        check("0.4.2: the hint is not added to the daily total while another counted application is declared open", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.RESUMED, day + HOUR);
            tally.hint(YOUTUBE, day + HOUR + 10 * MINUTE);
            equal(20 * MINUTE, tally.total(noLauncher, day + HOUR + 20 * MINUTE, true));
            equal(10 * MINUTE, tally.app(YOUTUBE, day + HOUR + 20 * MINUTE, true));
        });
        check("0.4.2: a later opening of another application cancels the hint, an earlier one does not", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, day + HOUR);
            tally.hint(YOUTUBE, day + HOUR + MINUTE);
            tally.add(GAME, "Main", UsageTally.RESUMED, day + HOUR + 5 * MINUTE);
            truth(tally.hint() == null);
            equal(5 * MINUTE, tally.total(noLauncher, day + HOUR + 10 * MINUTE, true));
            equal(0L, tally.app(YOUTUBE, day + HOUR + 10 * MINUTE, true));
            UsageTally earlier = new UsageTally(day);
            earlier.hint(YOUTUBE, day + HOUR + MINUTE);
            earlier.add(LAUNCHER, "Home", UsageTally.RESUMED, day + HOUR);
            equal(YOUTUBE, earlier.hint());
        });
        check("0.4.2: hinted time stops on the lock screen and restarts from the latest event", () -> {
            UsageTally tally = new UsageTally(day);
            tally.hint(YOUTUBE, day + HOUR);
            tally.add(null, null, UsageTally.SCREEN_NON_INTERACTIVE, day + HOUR + 5 * MINUTE);
            tally.add(null, null, UsageTally.KEYGUARD_SHOWN, day + HOUR + 5 * MINUTE);
            tally.add(null, null, UsageTally.SCREEN_INTERACTIVE, day + HOUR + 20 * MINUTE);
            equal(0L, tally.total(noLauncher, day + HOUR + 21 * MINUTE, true));
            tally.add(null, null, UsageTally.KEYGUARD_HIDDEN, day + HOUR + 22 * MINUTE);
            equal(3 * MINUTE, tally.total(noLauncher, day + HOUR + 25 * MINUTE, true));
            equal(YOUTUBE, tally.hint());
        });
        check("0.4.2: screen and unlock events do not count as a first event of the day", () -> {
            UsageTally tally = new UsageTally(day);
            tally.add(null, null, UsageTally.SCREEN_INTERACTIVE, day + 5 * MINUTE);
            tally.add(null, null, UsageTally.KEYGUARD_HIDDEN, day + 6 * MINUTE);
            tally.add(GAME, "Main", UsageTally.PAUSED, day + 15 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, day + 15 * MINUTE + 500);
            equal(15 * MINUTE, tally.app(GAME, day + HOUR, true));
        });
        check("0.4.2: a hint from before midnight counts from midnight only, and can be withdrawn", () -> {
            UsageTally tally = new UsageTally(day);
            tally.hint(YOUTUBE, day - HOUR);
            equal(10 * MINUTE, tally.total(noLauncher, day + 10 * MINUTE, true));
            tally.hint(null, day + 10 * MINUTE);
            equal(0L, tally.total(noLauncher, day + 20 * MINUTE, true));
        });
        check("0.4.2: limits are reached during a video whose opening Android missed (0.4.1 counted nothing)", () -> {
            ScreenTimeRules parsed = rules();
            long start = thursday(8, 0);
            UsageTally tally = new UsageTally(day);
            tally.add(GAME, "Main", UsageTally.RESUMED, start);
            tally.add(GAME, "Main", UsageTally.PAUSED, start + 100 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, start + 100 * MINUTE + 500);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 100 * MINUTE);
            tally.hint(YOUTUBE, start + 101 * MINUTE);
            long now = start + 120 * MINUTE;
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, now, true, tally.total(noLauncher, now, true), tally.app(YOUTUBE, now, true)));
            now = start + 121 * MINUTE;
            equal(ScreenTimeRules.DAILY, parsed.decide(YOUTUBE, now, true, tally.total(noLauncher, now, true), tally.app(YOUTUBE, now, true)));
            UsageTally before = new UsageTally(day);
            before.add(GAME, "Main", UsageTally.RESUMED, start);
            before.add(GAME, "Main", UsageTally.PAUSED, start + 100 * MINUTE);
            before.add(GAME, "Main", UsageTally.STOPPED, start + 100 * MINUTE + 500);
            before.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 100 * MINUTE);
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, now, true, before.total(noLauncher, now, true), before.app(YOUTUBE, now, true)));
            UsageTally app = new UsageTally(day);
            app.add(LAUNCHER, "Home", UsageTally.RESUMED, start);
            app.hint(YOUTUBE, start + MINUTE);
            now = start + 30 * MINUTE;
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, now, true, app.total(noLauncher, now, true), app.app(YOUTUBE, now, true)));
            now = start + 31 * MINUTE;
            equal(ScreenTimeRules.APP_LIMIT, parsed.decide(YOUTUBE, now, true, app.total(noLauncher, now, true), app.app(YOUTUBE, now, true)));
        });
        check("0.4.2: re-read events are skipped, a late earlier event asks for a full re-read", () -> {
            UsageFeed feed = new UsageFeed();
            long t = day + HOUR, keep = t - UsageFeed.OVERLAP_MS;
            equal(UsageFeed.NEW, feed.accept(GAME, "Main", UsageTally.RESUMED, t, keep, true));
            equal(UsageFeed.NEW, feed.accept(GAME, "Main", UsageTally.PAUSED, t + 5000, keep, true));
            equal(UsageFeed.SEEN, feed.accept(GAME, "Main", UsageTally.RESUMED, t, keep, true));
            equal(UsageFeed.SEEN, feed.accept(GAME, "Main", UsageTally.PAUSED, t + 5000, keep, true));
            equal(UsageFeed.NEW, feed.accept(GAME, "Other", UsageTally.RESUMED, t + 5000, keep, true));
            equal(UsageFeed.NEW, feed.accept(YOUTUBE, "Watch", UsageTally.RESUMED, t + 6000, keep, true));
            equal(UsageFeed.LATE, feed.accept(YOUTUBE, "Watch", UsageTally.RESUMED, t + 3000, keep, true));
            equal(UsageFeed.NEW, feed.accept(YOUTUBE, "Watch", UsageTally.RESUMED, t + 3000, keep, false));
            equal(UsageFeed.SEEN, feed.accept(YOUTUBE, "Watch", UsageTally.RESUMED, t + 3000, keep, true));
            feed.forget(t + 4000);
            equal(3, feed.remembered());
            equal(UsageFeed.NEW, feed.accept(LAUNCHER, "Home", UsageTally.RESUMED, t - 2 * UsageFeed.OVERLAP_MS, t, false));
            equal(3, feed.remembered());
        });
        check("0.4.2/0.7.2: the check log keeps the ten latest checks, newest first, and skips unreadable lines", () -> {
            String stored = "";
            for (int i = 0; i < 12; i++) stored = CheckLog.push(stored, CheckLog.record(true, day + i * MINUTE, YOUTUBE, YOUTUBE, 46 + i, ScreenTimeRules.NONE));
            equal(CheckLog.KEEP, stored.split("\n").length);
            stored = CheckLog.push(stored, "ligne abîmée");
            stored = CheckLog.push(stored, CheckLog.record(true, day + HOUR + 65000, YOUTUBE, LAUNCHER, 56, ScreenTimeRules.DAILY));
            stored = CheckLog.push(stored, CheckLog.record(false, day + 2 * HOUR, "x\ty", null, -1, ScreenTimeRules.SCHEDULE));
            equal(CheckLog.KEEP, stored.split("\n").length);
            ZoneId utc = ZoneId.of("UTC");
            CheckLog.Labels labels = name -> YOUTUBE.equals(name) ? "YouTube" : LAUNCHER.equals(name) ? "Accueil" : name;
            java.util.List<String> lines = CheckLog.describe(stored, utc, labels);
            equal(CheckLog.KEEP - 1, lines.size());
            java.time.format.DateTimeFormatter clock = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss").withZone(utc);
            equal(clock.format(java.time.Instant.ofEpochMilli(day + 2 * HOUR)) + " · ouverture · x y · arrêt demandé (hors horaires)", lines.get(0));
            equal(clock.format(java.time.Instant.ofEpochMilli(day + HOUR + 65000)) + " · automatique · YouTube (Android : Accueil) · 56 min comptées · arrêt demandé (durée du jour atteinte)", lines.get(1));
            truth(lines.get(2).endsWith(" · automatique · YouTube (Android : idem) · 57 min comptées · rien à arrêter"));
            truth(CheckLog.describe("", utc, labels).isEmpty());
            truth(CheckLog.describe(CheckLog.record(true, day, null, null, 65, ScreenTimeRules.NONE), utc, labels).get(0)
                    .endsWith(" · automatique · aucune application (Android : inconnue) · 1 h 05 comptées · rien à arrêter"));
            equal("arrêt demandé (durée de l’application atteinte)", CheckLog.decision(ScreenTimeRules.APP_LIMIT));
        });

        // --- Version 0.4.3 : fenêtre flottante (image dans l’image) ---
        check("0.4.3: an application paused but not stopped is counted as floating once it lasts ten seconds", () -> {
            long start = day + HOUR;
            UsageTally tally = new UsageTally(day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 50 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 50 * MINUTE);
            long early = start + 50 * MINUTE + 12000; // arrêt retardé d’une dizaine de secondes : pas encore une fenêtre flottante
            truth(tally.floating(early) == null);
            equal(50 * MINUTE, tally.total(noLauncher, early, true));
            long now = start + 55 * MINUTE;
            equal(YOUTUBE, tally.floating(now));
            equal(55 * MINUTE, tally.total(noLauncher, now, true));
            equal(55 * MINUTE, tally.app(YOUTUBE, now, true));
            equal(50 * MINUTE, tally.app(YOUTUBE, now, false));
            tally.add(YOUTUBE, "Watch", UsageTally.STOPPED, start + 60 * MINUTE);
            truth(tally.floating(start + 70 * MINUTE) == null);
            equal(60 * MINUTE, tally.total(noLauncher, start + 70 * MINUTE, true));
            equal(60 * MINUTE, tally.app(YOUTUBE, start + 70 * MINUTE, false));
        });
        check("0.4.3: an ordinary switch (stopped within a second) adds nothing", () -> {
            long start = day + HOUR;
            UsageTally tally = new UsageTally(day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 10 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 10 * MINUTE);
            tally.add(YOUTUBE, "Watch", UsageTally.STOPPED, start + 10 * MINUTE + 800);
            truth(tally.floating(start + 20 * MINUTE) == null);
            equal(10 * MINUTE, tally.total(noLauncher, start + 20 * MINUTE, true));
            equal(10 * MINUTE, tally.app(YOUTUBE, start + 20 * MINUTE, true));
        });
        check("0.4.3: the floating window back to full screen becomes the open application, without double count", () -> {
            long start = day + HOUR;
            UsageTally tally = new UsageTally(day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 10 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 10 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.PAUSED, start + 20 * MINUTE);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start + 20 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.STOPPED, start + 20 * MINUTE + 500);
            long now = start + 30 * MINUTE;
            truth(tally.floating(now) == null);
            equal(YOUTUBE, tally.current());
            equal(30 * MINUTE, tally.total(noLauncher, now, true));
            equal(30 * MINUTE, tally.app(YOUTUBE, now, true));
        });
        check("0.4.3: floating time stops while the screen is off or locked and resumes after unlocking", () -> {
            long start = day + HOUR;
            UsageTally tally = new UsageTally(day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 10 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 10 * MINUTE);
            tally.add(null, null, UsageTally.SCREEN_NON_INTERACTIVE, start + 12 * MINUTE);
            tally.add(null, null, UsageTally.KEYGUARD_SHOWN, start + 12 * MINUTE);
            truth(tally.floating(start + 20 * MINUTE) == null);
            equal(12 * MINUTE, tally.total(noLauncher, start + 20 * MINUTE, true));
            tally.add(null, null, UsageTally.SCREEN_INTERACTIVE, start + 30 * MINUTE);
            truth(tally.floating(start + 30 * MINUTE + 1000) == null);
            tally.add(null, null, UsageTally.KEYGUARD_HIDDEN, start + 31 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 31 * MINUTE);
            long now = start + 35 * MINUTE;
            equal(YOUTUBE, tally.floating(now));
            equal(16 * MINUTE, tally.total(noLauncher, now, true));
            equal(16 * MINUTE, tally.app(YOUTUBE, now, true));
        });
        check("0.4.3: time spent in another counted application while a window floats counts once in the day", () -> {
            long start = day + HOUR;
            UsageTally tally = new UsageTally(day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 10 * MINUTE);
            tally.add(GAME, "Main", UsageTally.RESUMED, start + 10 * MINUTE);
            equal(20 * MINUTE, tally.total(noLauncher, start + 20 * MINUTE, true));
            equal(20 * MINUTE, tally.app(YOUTUBE, start + 20 * MINUTE, true));
            equal(10 * MINUTE, tally.app(GAME, start + 20 * MINUTE, true));
            tally.add(GAME, "Main", UsageTally.PAUSED, start + 20 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 20 * MINUTE);
            tally.add(GAME, "Main", UsageTally.STOPPED, start + 20 * MINUTE + 500);
            equal(YOUTUBE, tally.floating(start + 30 * MINUTE));
            equal(30 * MINUTE, tally.total(noLauncher, start + 30 * MINUTE, true));
            equal(30 * MINUTE, tally.app(YOUTUBE, start + 30 * MINUTE, true));
            tally.add(YOUTUBE, "Watch", UsageTally.STOPPED, start + 40 * MINUTE);
            equal(40 * MINUTE, tally.total(noLauncher, start + 50 * MINUTE, true));
            equal(40 * MINUTE, tally.app(YOUTUBE, start + 50 * MINUTE, true));
            equal(10 * MINUTE, tally.app(GAME, start + 50 * MINUTE, true));
        });
        check("0.4.3: a second paused application waits, and takes over only if the first window closes before it stops", () -> {
            long start = day + HOUR;
            UsageTally tally = new UsageTally(day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 10 * MINUTE);
            tally.add(GAME, "Main", UsageTally.RESUMED, start + 10 * MINUTE);
            tally.add(GAME, "Main", UsageTally.PAUSED, start + 20 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 20 * MINUTE);
            equal(YOUTUBE, tally.floating(start + 20 * MINUTE + 500));
            tally.add(YOUTUBE, "Watch", UsageTally.STOPPED, start + 20 * MINUTE + 1000);
            long now = start + 30 * MINUTE;
            equal(GAME, tally.floating(now));
            equal(30 * MINUTE, tally.total(noLauncher, now, true));
            equal(20 * MINUTE - 1000, tally.app(GAME, now, true));
        });
        check("0.4.3: shutdown keeps the floating time, startup forgets the window; before midnight counts from midnight", () -> {
            long start = day + HOUR;
            UsageTally tally = new UsageTally(day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 10 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 10 * MINUTE);
            tally.add(null, null, UsageTally.SHUTDOWN, start + 15 * MINUTE);
            tally.add(null, null, UsageTally.STARTUP, start + 20 * MINUTE);
            truth(tally.floating(start + 30 * MINUTE) == null);
            equal(15 * MINUTE, tally.app(YOUTUBE, start + 30 * MINUTE, true));
            UsageTally night = new UsageTally(day);
            night.add(YOUTUBE, "Watch", UsageTally.RESUMED, day - 2 * HOUR);
            night.add(YOUTUBE, "Watch", UsageTally.PAUSED, day - HOUR);
            night.add(LAUNCHER, "Home", UsageTally.RESUMED, day - HOUR);
            equal(YOUTUBE, night.floating(day + 10 * MINUTE));
            equal(10 * MINUTE, night.total(noLauncher, day + 10 * MINUTE, true));
        });
        check("0.4.3: the application limit is reached while the video floats (with an immediate stop, 0.4.2 counting)", () -> {
            ScreenTimeRules parsed = rules();
            long start = thursday(8, 0);
            UsageTally tally = new UsageTally(day);
            tally.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            tally.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 25 * MINUTE);
            tally.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 25 * MINUTE);
            long now = start + 29 * MINUTE;
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, now, true, tally.total(noLauncher, now, true), tally.app(YOUTUBE, now, true)));
            now = start + 31 * MINUTE;
            equal(YOUTUBE, tally.floating(now));
            equal(ScreenTimeRules.APP_LIMIT, parsed.decide(YOUTUBE, now, true, tally.total(noLauncher, now, true), tally.app(YOUTUBE, now, true)));
            // Ce que la 0.4.2 retenait dans ce cas : la mise en pause terminait le compte, comme un arrêt immédiat.
            UsageTally before = new UsageTally(day);
            before.add(YOUTUBE, "Watch", UsageTally.RESUMED, start);
            before.add(YOUTUBE, "Watch", UsageTally.PAUSED, start + 25 * MINUTE);
            before.add(LAUNCHER, "Home", UsageTally.RESUMED, start + 25 * MINUTE);
            before.add(YOUTUBE, "Watch", UsageTally.STOPPED, start + 25 * MINUTE + 500);
            equal(ScreenTimeRules.NONE, parsed.decide(YOUTUBE, now, true, before.total(noLauncher, now, true), before.app(YOUTUBE, now, true)));
        });
        check("0.4.3: floating-window lines are kept in the check log with what was done, older lines still readable", () -> {
            ZoneId utc = ZoneId.of("UTC");
            CheckLog.Labels labels = name -> YOUTUBE.equals(name) ? "YouTube" : LAUNCHER.equals(name) ? "Accueil" : name;
            java.time.format.DateTimeFormatter clock = java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss").withZone(utc);
            String stored = CheckLog.push("", CheckLog.record(true, day + HOUR, LAUNCHER, LAUNCHER, 30, ScreenTimeRules.NONE));
            stored = CheckLog.push(stored, CheckLog.floating(day + HOUR + 30000, YOUTUBE, CheckLog.FLOAT_PAUSED, 31, ScreenTimeRules.APP_LIMIT));
            stored = CheckLog.push(stored, CheckLog.floating(day + HOUR + 60000, YOUTUBE, CheckLog.FLOAT_IDLE, 31, ScreenTimeRules.APP_LIMIT));
            stored = CheckLog.push(stored, CheckLog.floating(day + HOUR + 90000, YOUTUBE, CheckLog.FLOAT_CLOSED, 32, ScreenTimeRules.DAILY));
            java.util.List<String> lines = CheckLog.describe(stored, utc, labels);
            equal(4, lines.size());
            equal(clock.format(java.time.Instant.ofEpochMilli(day + HOUR + 90000))
                    + " · fenêtre flottante · YouTube · 32 min comptées · arrêt demandé (durée du jour atteinte) · relecture : fenêtre ramenée puis fermée", lines.get(0));
            truth(lines.get(1).endsWith(" · fenêtre flottante · YouTube · 31 min comptées · arrêt demandé (durée de l’application atteinte) · aucune lecture en cours, une relecture fermera la fenêtre"));
            truth(lines.get(2).endsWith(" · fenêtre flottante · YouTube · 31 min comptées · arrêt demandé (durée de l’application atteinte) · lecture mise en pause"));
            truth(lines.get(3).endsWith(" · automatique · Accueil (Android : idem) · 30 min comptées · rien à arrêter"));
        });

        // --- Version 0.4.4 : avertissement dix minutes avant l’arrêt ---
        check("0.4.4: the end of the allowed range is announced, with the time left", () -> {
            ScreenTimeRules parsed = rules();
            ScreenTimeRules.Upcoming next = parsed.upcoming(GAME, thursday(11, 45), true, 0, 0);
            equal(ScreenTimeRules.SCHEDULE, next.reason); equal(thursday(12, 0), next.at); equal(15 * MINUTE, next.millis); equal("plage-720", next.tag);
            truth(!TimeWarning.due(next));
            next = parsed.upcoming(GAME, thursday(11, 50) + 30000, true, 0, 0);
            truth(TimeWarning.due(next)); equal(10, TimeWarning.minutes(next.millis));
            equal(ScreenTimeRules.SCHEDULE, parsed.upcoming(GAME, thursday(19, 55), true, 0, 0).reason);
            equal(thursday(20, 0), parsed.upcoming(GAME, thursday(19, 55), true, 0, 0).at);
        });
        check("0.4.4: the daily duration and the application duration are announced, the soonest first", () -> {
            ScreenTimeRules parsed = rules();
            ScreenTimeRules.Upcoming next = parsed.upcoming(GAME, thursday(10, 0), true, 115 * MINUTE, 0);
            equal(ScreenTimeRules.DAILY, next.reason); equal(5 * MINUTE, next.millis); equal("jour", next.tag);
            next = parsed.upcoming(YOUTUBE, thursday(10, 0), true, 100 * MINUTE, 25 * MINUTE);
            equal(ScreenTimeRules.APP_LIMIT, next.reason); equal(5 * MINUTE, next.millis); equal("app-" + YOUTUBE, next.tag);
            next = parsed.upcoming(YOUTUBE, thursday(10, 0), true, 112 * MINUTE, 20 * MINUTE);
            equal(ScreenTimeRules.DAILY, next.reason); equal(8 * MINUTE, next.millis);
            // Sans limite propre, l’application suit la durée du jour.
            equal(ScreenTimeRules.DAILY, parsed.upcoming(GAME, thursday(10, 0), true, 100 * MINUTE, 99 * MINUTE).reason);
        });
        check("0.4.4: at the same time, the end of the range wins as in decide", () -> {
            ScreenTimeRules.Upcoming next = rules().upcoming(GAME, thursday(11, 50), true, 110 * MINUTE, 0);
            equal(ScreenTimeRules.SCHEDULE, next.reason); equal(thursday(12, 0), next.at);
        });
        check("0.4.4: nothing is announced when the application is already stopped, always allowed or not limited", () -> {
            ScreenTimeRules parsed = rules();
            truth(parsed.upcoming(GAME, thursday(12, 0), true, 0, 0) == null);
            truth(parsed.upcoming(GAME, thursday(10, 0), true, 120 * MINUTE, 0) == null);
            truth(parsed.upcoming(SCHOOL, thursday(11, 55), true, 0, 0) == null);
            truth(parsed.upcoming(null, thursday(11, 55), true, 0, 0) == null);
            truth(rules(raw -> raw.put("enabled", false)).upcoming(GAME, thursday(11, 55), true, 0, 0) == null);
            truth(rules(raw -> raw.put("pauseUntil", thursday(23, 0))).upcoming(GAME, thursday(11, 55), true, 0, 0) == null);
            truth(rules(raw -> raw.put("dailyMinutes", unlimitedDays()).put("allowedRanges", new JSONArray("[[],[],[],[],[],[],[]]")))
                    .upcoming(YOUTUBE, thursday(10, 0), true, 0, 0) != null); // limite de YouTube toujours là
            truth(rules(raw -> raw.put("dailyMinutes", unlimitedDays()).put("allowedRanges", new JSONArray("[[],[],[],[],[],[],[]]")))
                    .upcoming(GAME, thursday(10, 0), true, 0, 0) == null);
        });
        check("0.4.4: an unknown duration announces only the end of the range", () -> {
            ScreenTimeRules.Upcoming next = rules().upcoming(YOUTUBE, thursday(10, 0), false, 115 * MINUTE, 29 * MINUTE);
            equal(ScreenTimeRules.SCHEDULE, next.reason); equal(thursday(12, 0), next.at);
            truth(rules().upcoming(GAME, at("Europe/Paris", 2026, 11, 17, 10, 0), false, 0, 0) == null);
        });
        check("0.4.4: midnight is announced when the next day is at 0 minute or starts outside the ranges", () -> {
            // Samedi 21 novembre (180 min, aucune plage) ; dimanche à 0 minute.
            ScreenTimeRules.Upcoming next = rules().upcoming(GAME, at("Europe/Paris", 2026, 11, 21, 23, 55), true, 0, 0);
            equal(ScreenTimeRules.DAILY, next.reason); equal("minuit", next.tag); equal(5 * MINUTE, next.millis);
            // Mercredi 18 novembre sans plage ; jeudi commence à 08:00.
            next = rules().upcoming(GAME, at("Europe/Paris", 2026, 11, 18, 23, 52), true, 0, 0);
            equal(ScreenTimeRules.SCHEDULE, next.reason); equal("minuit", next.tag); equal(8 * MINUTE, next.millis);
            // Vendredi 20 novembre → samedi sans plage et 180 min : la durée restante repart à minuit, rien à annoncer.
            truth(rules().upcoming(GAME, at("Europe/Paris", 2026, 11, 20, 23, 55), true, 0, 0) == null);
            truth(rules().upcoming(GAME, at("Europe/Paris", 2026, 11, 20, 23, 55), true, 119 * MINUTE, 0).reason == ScreenTimeRules.DAILY);
        });
        check("0.4.4: back-to-back ranges are one block, and a range reaching midnight continues into the next day", () -> {
            JSONArray ranges = new JSONArray("[[],[{\"start\":600,\"end\":720},{\"start\":720,\"end\":780}],[],[],[],[],[]]");
            ScreenTimeRules joined = rules(raw -> raw.put("allowedRanges", ranges));
            ScreenTimeRules.Upcoming next = joined.upcoming(GAME, at("Europe/Paris", 2026, 11, 17, 11, 55), false, 0, 0);
            equal(ScreenTimeRules.SCHEDULE, next.reason); equal(at("Europe/Paris", 2026, 11, 17, 13, 0), next.at); equal("plage-780", next.tag);
            JSONArray late = new JSONArray("[[],[{\"start\":1320,\"end\":1440}],[{\"start\":0,\"end\":60}],[],[],[],[]]");
            truth(rules(raw -> raw.put("allowedRanges", late)).upcoming(GAME, at("Europe/Paris", 2026, 11, 17, 23, 55), false, 0, 0) == null);
            JSONArray stop = new JSONArray("[[],[{\"start\":1320,\"end\":1440}],[{\"start\":60,\"end\":120}],[],[],[],[]]");
            next = rules(raw -> raw.put("allowedRanges", stop)).upcoming(GAME, at("Europe/Paris", 2026, 11, 17, 23, 55), false, 0, 0);
            equal(ScreenTimeRules.SCHEDULE, next.reason); equal("minuit", next.tag);
        });
        check("0.4.4: the warning is due at ten minutes or less, minutes rounded up", () -> {
            ScreenTimeRules parsed = rules();
            truth(TimeWarning.due(parsed.upcoming(GAME, thursday(11, 50), true, 0, 0)));
            truth(!TimeWarning.due(parsed.upcoming(GAME, thursday(11, 50) - 1, true, 0, 0)));
            truth(!TimeWarning.due(null));
            equal(1, TimeWarning.minutes(1)); equal(1, TimeWarning.minutes(MINUTE)); equal(2, TimeWarning.minutes(MINUTE + 1));
            equal("Boussole · plus que 10 min", TimeWarning.title(parsed.upcoming(GAME, thursday(11, 50), true, 0, 0)));
        });
        check("0.4.4: one warning per planned stop and per day, older days forgotten", () -> {
            ScreenTimeRules parsed = rules();
            ScreenTimeRules.Upcoming range = parsed.upcoming(GAME, thursday(11, 52), true, 0, 0);
            ScreenTimeRules.Upcoming daily = parsed.upcoming(GAME, thursday(10, 0), true, 115 * MINUTE, 0);
            String key = TimeWarning.key("2026-11-19", range);
            equal("2026-11-19|plage-720", key);
            String stored = TimeWarning.remember("2026-11-18|jour\n2026-11-19|jour", key, "2026-11-19");
            truth(TimeWarning.already(stored, key));
            truth(TimeWarning.already(stored, TimeWarning.key("2026-11-19", daily)));
            truth(!stored.contains("2026-11-18"));
            truth(!TimeWarning.already(stored, TimeWarning.key("2026-11-19", parsed.upcoming(GAME, thursday(19, 52), true, 0, 0))));
            truth(!TimeWarning.already("", key)); truth(!TimeWarning.already(null, key));
            equal(stored, TimeWarning.remember(stored, key, "2026-11-19"));
            String many = "";
            for (int i = 0; i < 30; i++) many = TimeWarning.remember(many, "2026-11-19|app-com.example.a" + i, "2026-11-19");
            equal(TimeWarning.KEEP, many.split("\n").length);
        });
        check("0.7.2: pause-screen lines say whether the screen was shown, closed or showed granted time, and retries", () -> {
            ZoneId utc = ZoneId.of("UTC");
            CheckLog.Labels labels = name -> YOUTUBE.equals(name) ? "YouTube" : name;
            String stored = CheckLog.push("", CheckLog.screen(day, YOUTUBE, CheckLog.SCREEN_SHOWN, 14, ScreenTimeRules.DAILY));
            stored = CheckLog.push(stored, CheckLog.screen(day + 1000, YOUTUBE, CheckLog.SCREEN_RETRY, -1, ScreenTimeRules.NONE));
            stored = CheckLog.push(stored, CheckLog.screen(day + 2000, YOUTUBE, CheckLog.SCREEN_CLOSED, 14, ScreenTimeRules.NONE));
            stored = CheckLog.push(stored, CheckLog.screen(day + 3000, "x	y", CheckLog.SCREEN_GRANTED, 15, ScreenTimeRules.NONE));
            java.util.List<String> lines = CheckLog.describe(stored, utc, labels);
            equal(4, lines.size());
            truth(lines.get(3).endsWith(" · écran de pause · YouTube · affiché (durée du jour atteinte) · 14 min comptées"));
            truth(lines.get(2).endsWith(" · nouvel arrêt · YouTube revenue aussitôt"));
            truth(lines.get(1).endsWith(" · écran de pause · YouTube · refermé, plus rien à arrêter · 14 min comptées"));
            truth(lines.get(0).endsWith(" · écran de pause · x y · temps en plus accordé affiché · 15 min comptées"));
            equal(10, CheckLog.KEEP);
        });
        check("0.4.4: the warning text names the application, the time left and the stop time", () -> {
            ScreenTimeRules parsed = rules();
            ZoneId paris = ZoneId.of("Europe/Paris");
            String text = TimeWarning.text(parsed.upcoming(GAME, thursday(11, 52), true, 0, 0), "Jeu", paris);
            equal("La plage horaire autorisée se termine à 12:00 (dans 8 min). Ensuite, les applications limitées, dont Jeu, seront mises en pause.", text);
            text = TimeWarning.text(parsed.upcoming(YOUTUBE, thursday(10, 0), true, 100 * MINUTE, 25 * MINUTE), "YouTube", paris);
            equal("Il reste environ 5 min d’utilisation de YouTube aujourd’hui. Ensuite, YouTube sera mis en pause (limite fixée par le parent).", text);
            text = TimeWarning.text(parsed.upcoming(GAME, thursday(10, 0), true, 111 * MINUTE, 0), "Jeu", paris);
            equal("Il reste environ 9 min de temps d’écran aujourd’hui. Ensuite, les applications limitées, dont Jeu, seront mises en pause.", text);
            truth(TimeWarning.text(parsed.upcoming(GAME, at("Europe/Paris", 2026, 11, 21, 23, 55), true, 0, 0), "Jeu", paris)
                    .startsWith("À minuit (dans 5 min), les applications limitées seront mises en pause : aucun temps d’écran"));
            truth(TimeWarning.text(parsed.upcoming(GAME, at("Europe/Paris", 2026, 11, 18, 23, 52), true, 0, 0), "Jeu", paris)
                    .startsWith("À minuit (dans 8 min), les applications limitées seront mises en pause jusqu’à la prochaine plage"));
        });
        check("0.4.4: warning lines are kept in the check log with how the child was told", () -> {
            ZoneId utc = ZoneId.of("UTC");
            CheckLog.Labels labels = name -> YOUTUBE.equals(name) ? "YouTube" : name;
            String stored = CheckLog.push("", CheckLog.warning(day + HOUR, YOUTUBE, CheckLog.NOTICE_FULL, 10, ScreenTimeRules.APP_LIMIT));
            stored = CheckLog.push(stored, CheckLog.warning(day + 2 * HOUR, YOUTUBE, CheckLog.NOTICE_TOAST, 4, ScreenTimeRules.SCHEDULE));
            stored = CheckLog.push(stored, CheckLog.record(true, day + 3 * HOUR, YOUTUBE, YOUTUBE, 50, ScreenTimeRules.NONE));
            java.util.List<String> lines = CheckLog.describe(stored, utc, labels);
            equal(3, lines.size());
            truth(lines.get(0).endsWith(" · automatique · YouTube (Android : idem) · 50 min comptées · rien à arrêter"));
            truth(lines.get(1).endsWith(" · avertissement · YouTube · arrêt prévu dans 4 min (fin de la plage horaire) · message affiché (notifications non autorisées)"));
            truth(lines.get(2).endsWith(" · avertissement · YouTube · arrêt prévu dans 10 min (durée de l’application) · notification et message affichés"));
        });

        System.out.println("RESULT " + passed + " passed, 0 failed (pure-Java only; no Android runtime, no network)");
    }
}
