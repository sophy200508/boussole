package fr.boussole.famille;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Version 0.4.0 : durée par application et par jour. Teste, sur JVM et sans bouchon Android, la classe de
 * production AppUsageDays et la validation des nouveaux champs du rapport par ReportCrypto.
 */
public final class AppUsageJvmTest {
    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final String A = "com.example.jeu", B = "com.example.video", C = "com.example.inconnue";
    private static final Set<String> KNOWN = new HashSet<>(Arrays.asList(A, B));
    private static final long MINUTE = 60_000L, HOUR = 3_600_000L;
    private static int passed;
    private static int failed;

    public static void main(String[] arguments) {
        long now = at(2026, 11, 23, 15, 0);

        test("window is seven calendar days ending today in the device time zone", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            equal("2026-11-23", days.today());
            equal(at(2026, 11, 17, 0, 0), days.start());
            equal("2026-11-23", AppUsageDays.forZone(at(2026, 11, 23, 0, 0), PARIS).today());
            equal("2026-11-22", AppUsageDays.forZone(at(2026, 11, 23, 0, 0) - 1, PARIS).today());
        });
        test("one session is counted for its application and day", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 23, 10, 0));
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 23, 10, 30));
            List<AppUsageDays.Row> rows = days.rows(now, false, KNOWN);
            equal(1, rows.size());
            equal(A, rows.get(0).packageName); equal("2026-11-23", rows.get(0).day); equal(30 * MINUTE, rows.get(0).foregroundMs);
        });
        test("a session across midnight is split between both days", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 22, 23, 30));
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 23, 0, 45));
            List<AppUsageDays.Row> rows = days.rows(now, false, KNOWN);
            equal(2, rows.size());
            equal("2026-11-23", rows.get(0).day); equal(45 * MINUTE, rows.get(0).foregroundMs);
            equal("2026-11-22", rows.get(1).day); equal(30 * MINUTE, rows.get(1).foregroundMs);
        });
        test("screen off, lock screen and shutdown end the session", () -> {
            for (int type : new int[]{UsageTally.SCREEN_NON_INTERACTIVE, UsageTally.KEYGUARD_SHOWN, UsageTally.SHUTDOWN}) {
                AppUsageDays days = AppUsageDays.forZone(now, PARIS);
                days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 23, 10, 0));
                days.add(null, null, type, at(2026, 11, 23, 10, 10));
                days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 23, 12, 0));
                List<AppUsageDays.Row> rows = days.rows(now, false, KNOWN);
                equal(1, rows.size()); equal(10 * MINUTE, rows.get(0).foregroundMs);
            }
        });
        test("only one application is counted at a time", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 23, 10, 0));
            days.add(B, "Player", UsageTally.RESUMED, at(2026, 11, 23, 10, 5));
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 23, 10, 5) + 800);
            days.add(B, "Player", UsageTally.PAUSED, at(2026, 11, 23, 10, 20));
            List<AppUsageDays.Row> rows = days.rows(now, false, KNOWN);
            equal(2, rows.size());
            equal(B, rows.get(0).packageName); equal(15 * MINUTE, rows.get(0).foregroundMs);
            equal(A, rows.get(1).packageName); equal(5 * MINUTE, rows.get(1).foregroundMs);
        });
        test("moving between screens of one application keeps one session", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 23, 10, 0));
            days.add(A, "Detail", UsageTally.RESUMED, at(2026, 11, 23, 10, 4));
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 23, 10, 4) + 300);
            days.add(A, "Detail", UsageTally.PAUSED, at(2026, 11, 23, 10, 12));
            List<AppUsageDays.Row> rows = days.rows(now, false, KNOWN);
            equal(1, rows.size()); equal(12 * MINUTE, rows.get(0).foregroundMs);
        });
        test("an abrupt restart drops the open session instead of inventing hours", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 23, 8, 0));
            days.add(null, null, UsageTally.STARTUP, at(2026, 11, 23, 13, 0));
            equal(0, days.rows(now, true, KNOWN).size());
        });
        test("a pause whose start is unknown is not counted", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 20, 18, 0));
            equal(0, days.rows(now, false, KNOWN).size());
            equal(1, days.events());
        });
        test("the application on screen is counted up to now only when the screen is on", () -> {
            AppUsageDays on = AppUsageDays.forZone(now, PARIS);
            on.add(A, "Main", UsageTally.RESUMED, now - 10 * MINUTE);
            List<AppUsageDays.Row> rows = on.rows(now, true, KNOWN);
            equal(1, rows.size()); equal(10 * MINUTE, rows.get(0).foregroundMs);
            AppUsageDays off = AppUsageDays.forZone(now, PARIS);
            off.add(A, "Main", UsageTally.RESUMED, now - 10 * MINUTE);
            equal(0, off.rows(now, false, KNOWN).size());
        });
        test("under one minute is dropped and durations are rounded down to the second", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 23, 9, 0));
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 23, 9, 0) + 59_999);
            days.add(B, "Player", UsageTally.RESUMED, at(2026, 11, 23, 9, 10));
            days.add(B, "Player", UsageTally.PAUSED, at(2026, 11, 23, 9, 10) + 61_789);
            List<AppUsageDays.Row> rows = days.rows(now, false, KNOWN);
            equal(1, rows.size()); equal(B, rows.get(0).packageName); equal(61_000L, rows.get(0).foregroundMs);
        });
        test("applications that cannot be named are not listed", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(C, "Main", UsageTally.RESUMED, at(2026, 11, 23, 9, 0));
            days.add(C, "Main", UsageTally.PAUSED, at(2026, 11, 23, 11, 0));
            equal(0, days.rows(now, false, KNOWN).size());
            equal(0, AppUsageDays.forZone(now, PARIS).rows(now, false, null).size());
        });
        test("time before the window and after it is ignored", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 16, 23, 0));
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 17, 0, 30));
            days.add(B, "Player", UsageTally.RESUMED, at(2026, 11, 16, 20, 0));
            days.add(B, "Player", UsageTally.PAUSED, at(2026, 11, 16, 21, 0));
            List<AppUsageDays.Row> rows = days.rows(now, false, KNOWN);
            equal(1, rows.size()); equal("2026-11-17", rows.get(0).day); equal(30 * MINUTE, rows.get(0).foregroundMs);
        });
        test("events out of order never produce negative or huge durations", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 11, 23, 12, 0));
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 11, 23, 11, 0));
            equal(0, days.rows(now, false, KNOWN).size());
        });
        test("at most 50 applications a day, most used first, newest day first", () -> {
            AppUsageDays days = AppUsageDays.forZone(now, PARIS);
            Set<String> known = new HashSet<>();
            long cursor = at(2026, 11, 22, 0, 0);
            for (int i = 0; i < 60; i++) {
                String name = "com.example.app" + i; known.add(name);
                days.add(name, "Main", UsageTally.RESUMED, cursor);
                cursor += MINUTE + i * 10_000L;
                days.add(name, "Main", UsageTally.PAUSED, cursor);
            }
            truth(cursor < at(2026, 11, 23, 0, 0), "Test data must stay within one day");
            days.add("com.example.app0", "Main", UsageTally.RESUMED, at(2026, 11, 23, 9, 0));
            days.add("com.example.app0", "Main", UsageTally.PAUSED, at(2026, 11, 23, 9, 5));
            List<AppUsageDays.Row> rows = days.rows(now, false, known);
            equal(51, rows.size());
            equal("2026-11-23", rows.get(0).day);
            equal("com.example.app59", rows.get(1).packageName); equal(650_000L, rows.get(1).foregroundMs);
            equal("com.example.app10", rows.get(50).packageName); equal(160_000L, rows.get(50).foregroundMs);
            for (int i = 2; i < rows.size(); i++) truth(rows.get(i - 1).foregroundMs >= rows.get(i).foregroundMs, "Not sorted by duration");
        });
        test("a 25-hour day (clock change) never exceeds 24 hours for one application", () -> {
            long later = at(2026, 10, 27, 12, 0);
            AppUsageDays days = AppUsageDays.forZone(later, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, at(2026, 10, 25, 0, 0));
            days.add(A, "Main", UsageTally.PAUSED, at(2026, 10, 26, 0, 0));
            equal(25 * HOUR, at(2026, 10, 26, 0, 0) - at(2026, 10, 25, 0, 0));
            List<AppUsageDays.Row> rows = days.rows(later, false, KNOWN);
            equal(1, rows.size()); equal("2026-10-25", rows.get(0).day); equal(24 * HOUR, rows.get(0).foregroundMs);
        });
        test("rows produced by the device pass the report validation", () -> {
            long real = System.currentTimeMillis();
            AppUsageDays days = AppUsageDays.forZone(real, PARIS);
            days.add(A, "Main", UsageTally.RESUMED, real - 26 * HOUR);
            days.add(A, "Main", UsageTally.PAUSED, real - 23 * HOUR);
            days.add(B, "Player", UsageTally.RESUMED, real - 20 * MINUTE);
            JSONArray apps = new JSONArray();
            for (AppUsageDays.Row row : days.rows(real, true, KNOWN)) apps.put(new JSONObject().put("packageName", row.packageName)
                    .put("label", "Application d’essai").put("day", row.day).put("foregroundMs", row.foregroundMs));
            truth(apps.length() >= 2, "Expected rows");
            JSONObject report = report(real, true);
            report.getJSONObject("usage").put("appsDay", days.today()).put("apps", apps);
            ReportCrypto.validateReport(report);
        });

        test("report with per-application durations is accepted and survives a text round trip", () -> {
            JSONObject report = detailed();
            ReportCrypto.validateReport(report);
            truth(report.similar(ReportCrypto.parseAndValidate(report.toString().getBytes(StandardCharsets.UTF_8))), "Round trip differs");
        });
        test("report of version 0.3.0 without the new fields is still accepted", () -> {
            ReportCrypto.validateReport(report(System.currentTimeMillis(), true));
            ReportCrypto.validateReport(report(System.currentTimeMillis(), false));
        });
        test("the two new fields go together", () -> {
            JSONObject onlyDay = detailed(); onlyDay.getJSONObject("usage").remove("apps");
            rejects(() -> ReportCrypto.validateReport(onlyDay));
            JSONObject onlyApps = detailed(); onlyApps.getJSONObject("usage").remove("appsDay");
            rejects(() -> ReportCrypto.validateReport(onlyApps));
            JSONObject other = detailed(); other.getJSONObject("usage").put("unexpected", true);
            rejects(() -> ReportCrypto.validateReport(other));
        });
        test("an empty list with the day means: nothing used for a minute", () -> {
            JSONObject empty = detailed(); empty.getJSONObject("usage").put("apps", new JSONArray());
            ReportCrypto.validateReport(empty);
        });
        test("without usage access no application duration may be present", () -> {
            JSONObject denied = detailed(); denied.getJSONObject("capabilities").put("usage", false);
            rejects(() -> ReportCrypto.validateReport(denied));
            denied.getJSONObject("usage").put("apps", new JSONArray());
            rejects(() -> ReportCrypto.validateReport(denied));
            denied.getJSONObject("usage").put("youtubeForegroundMs", 0L);
            ReportCrypto.validateReport(denied);
        });
        test("duplicate application-day rows are rejected", () -> {
            JSONObject duplicate = detailed();
            JSONArray apps = duplicate.getJSONObject("usage").getJSONArray("apps");
            apps.put(new JSONObject(apps.getJSONObject(0).toString()).put("foregroundMs", 120_000L));
            rejects(() -> ReportCrypto.validateReport(duplicate));
        });
        test("days outside the seven-day window and impossible dates are rejected", () -> {
            LocalDate today = today(System.currentTimeMillis());
            for (String day : new String[]{today.minusDays(7).toString(), today.plusDays(1).toString(), "2026-02-30", "2026-1-5", "20261123", ""}) {
                JSONObject wrong = detailed(); row(wrong).put("day", day);
                rejects(() -> ReportCrypto.validateReport(wrong));
            }
            JSONObject oldest = detailed(); row(oldest).put("day", today.minusDays(6).toString());
            ReportCrypto.validateReport(oldest);
            for (String day : new String[]{today.minusDays(3).toString(), today.plusDays(3).toString(), "2026-13-01"}) {
                JSONObject far = detailed(); far.getJSONObject("usage").put("appsDay", day).put("apps", new JSONArray());
                rejects(() -> ReportCrypto.validateReport(far));
            }
        });
        test("durations under a minute, over a day or not numeric are rejected", () -> {
            for (Object value : new Object[]{59_999L, 86_400_001L, -1L, "60000", 60000.5, true}) {
                JSONObject wrong = detailed(); row(wrong).put("foregroundMs", value);
                rejects(() -> ReportCrypto.validateReport(wrong));
            }
            JSONObject full = detailed(); row(full).put("foregroundMs", 86_400_000L);
            ReportCrypto.validateReport(full);
        });
        test("invalid package names, empty labels and extra fields in a row are rejected", () -> {
            for (String name : new String[]{"jeu", "com..jeu", "1com.jeu", "com.jeu/x", "com.jeu ", "a." + "b".repeat(160)}) {
                JSONObject wrong = detailed(); row(wrong).put("packageName", name);
                rejects(() -> ReportCrypto.validateReport(wrong));
            }
            for (String label : new String[]{"", "   ", "x".repeat(101), "a\u0007b"}) {
                JSONObject wrong = detailed(); row(wrong).put("label", label);
                rejects(() -> ReportCrypto.validateReport(wrong));
            }
            JSONObject extra = detailed(); row(extra).put("title", "contenu");
            rejects(() -> ReportCrypto.validateReport(extra));
            JSONObject missing = detailed(); row(missing).remove("label");
            rejects(() -> ReportCrypto.validateReport(missing));
        });
        test("350 rows with 1 000 calls and 1 000 SMS are accepted, 351 rows are rejected", () -> {
            long real = System.currentTimeMillis();
            JSONObject large = report(real, true);
            JSONArray calls = new JSONArray(), messages = new JSONArray();
            for (int i = 0; i < 1000; i++) {
                calls.put(new JSONObject().put("id", Integer.toString(i)).put("number", "0123456789").put("at", real - 1000)
                        .put("durationSeconds", 42).put("type", "outgoing"));
                messages.put(new JSONObject().put("id", Integer.toString(i)).put("number", "0123456789").put("at", real - 1000)
                        .put("body", "Bonjour").put("type", "inbox").put("bodyTruncated", false));
            }
            large.put("calls", calls).put("sms", messages);
            large.getJSONObject("capabilities").put("calls", true).put("sms", true);
            JSONArray apps = new JSONArray();
            LocalDate today = today(real);
            for (int day = 0; day < 7; day++) for (int app = 0; app < 50; app++) apps.put(new JSONObject()
                    .put("packageName", "com.example.app" + app).put("label", "Application " + app)
                    .put("day", today.minusDays(day).toString()).put("foregroundMs", 60_000L + app));
            large.getJSONObject("usage").put("appsDay", today.toString()).put("apps", apps);
            ReportCrypto.parseAndValidate(large.toString().getBytes(StandardCharsets.UTF_8));
            apps.put(new JSONObject().put("packageName", "com.example.extra").put("label", "De trop")
                    .put("day", today.toString()).put("foregroundMs", 60_000L));
            rejects(() -> ReportCrypto.validateReport(large));
        });

        System.out.println("RESULT " + passed + " passed; " + failed + " failed");
        System.out.println("Scope: JVM only (AppUsageDays, ReportCrypto). Reading real Android usage events was NOT executed here.");
        if (failed != 0) System.exit(1);
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        return LocalDateTime.of(year, month, day, hour, minute).atZone(PARIS).toInstant().toEpochMilli();
    }

    private static LocalDate today(long now) { return Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate(); }

    private static JSONObject row(JSONObject report) { return report.getJSONObject("usage").getJSONArray("apps").getJSONObject(0); }

    private static JSONObject report(long now, boolean usage) {
        return new JSONObject()
                .put("format", "boussole-android-v1").put("generatedAt", now)
                .put("childId", UUID.randomUUID().toString()).put("childName", "Profil synthétique")
                .put("deviceId", UUID.randomUUID().toString()).put("deviceLabel", "JVM de test")
                .put("calls", new JSONArray()).put("sms", new JSONArray())
                .put("capabilities", new JSONObject().put("calls", false).put("sms", false).put("usage", usage))
                .put("availability", new JSONObject().put("calls", "Non autorisé").put("sms", "Non autorisé").put("usage", "Données synthétiques"))
                .put("truncated", new JSONObject().put("calls", false).put("sms", false).put("smsText", false))
                .put("windowDays", new JSONObject().put("calls", 30).put("sms", 30).put("usage", 7))
                .put("usage", new JSONObject().put("youtubeForegroundMs", usage ? 720_000L : 0L).put("videoHistoryAvailable", false));
    }

    private static JSONObject detailed() {
        long now = System.currentTimeMillis();
        LocalDate today = today(now);
        JSONObject report = report(now, true);
        report.getJSONObject("usage").put("appsDay", today.toString()).put("apps", new JSONArray()
                .put(new JSONObject().put("packageName", A).put("label", "Jeu d’essai").put("day", today.toString()).put("foregroundMs", 1_800_000L))
                .put(new JSONObject().put("packageName", B).put("label", "Vidéo 🙂").put("day", today.toString()).put("foregroundMs", 600_000L))
                .put(new JSONObject().put("packageName", A).put("label", "Jeu d’essai").put("day", today.minusDays(1).toString()).put("foregroundMs", 60_000L)));
        return report;
    }

    private interface Action { void run() throws Exception; }

    private static void test(String name, Action action) {
        try {
            action.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (Throwable failure) {
            failed++;
            System.out.println("FAIL " + name + " [" + failure.getClass().getSimpleName() + ": " + failure.getMessage() + "]");
        }
    }

    private static void rejects(Action action) throws Exception {
        try {
            action.run();
        } catch (JSONException | IOException expected) {
            return;
        }
        throw new AssertionError("Invalid input was accepted");
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + " but got " + actual);
    }

    private static void truth(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
