package fr.boussole.famille;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Limites horaires reçues du compte parent (bloc « screenTime » du format boussole-device-policy-v2).
 * Classe pure (org.json + java.time) : aucune dépendance Android, testée sur la JVM.
 * Jours indexés à partir du lundi (0) ; minutes depuis minuit dans le fuseau des règles.
 */
public final class ScreenTimeRules {
    /** Raisons de mise en pause d’une application, par ordre de priorité. */
    public static final int NONE = 0, PAUSE = 1, SCHEDULE = 2, DAILY = 3, APP_LIMIT = 4, LIST = 5;
    public static final int UNLIMITED = 1440, MAX_APPS = 50, MAX_RANGES = 4;
    public static final long MAX_PAUSE_UNTIL = 4102444800000L;
    private static final String[] KEYS = {"enabled", "timezone", "dailyMinutes", "allowedRanges", "appLimits", "alwaysAllowed", "pauseUntil"};
    /** Aucune limite : état par défaut, et état retenu si rien n’a été reçu. */
    public static final ScreenTimeRules OFF = new ScreenTimeRules(false, "UTC", ZoneId.of("UTC"),
            new int[]{UNLIMITED, UNLIMITED, UNLIMITED, UNLIMITED, UNLIMITED, UNLIMITED, UNLIMITED},
            new int[7][0][], new TreeMap<String, Integer>(), new TreeSet<String>(), 0);

    public final boolean enabled;
    public final String timezone;
    public final ZoneId zone;
    public final long pauseUntil;
    private final int[] dailyMinutes;
    private final int[][][] ranges;
    private final TreeMap<String, Integer> appLimits;
    private final TreeSet<String> alwaysAllowed;

    private ScreenTimeRules(boolean enabled, String timezone, ZoneId zone, int[] dailyMinutes, int[][][] ranges,
                            TreeMap<String, Integer> appLimits, TreeSet<String> alwaysAllowed, long pauseUntil) {
        this.enabled = enabled; this.timezone = timezone; this.zone = zone; this.dailyMinutes = dailyMinutes;
        this.ranges = ranges; this.appLimits = appLimits; this.alwaysAllowed = alwaysAllowed; this.pauseUntil = pauseUntil;
    }

    /** Validation stricte : tout champ manquant, en trop ou mal typé rejette l’ensemble des règles. */
    public static ScreenTimeRules parse(JSONObject raw) {
        try {
            if (raw == null || raw.length() != KEYS.length) throw invalid();
            for (String key : KEYS) if (!raw.has(key)) throw invalid();
            Object rawEnabled = raw.get("enabled"), rawZone = raw.get("timezone");
            if (!(rawEnabled instanceof Boolean) || !(rawZone instanceof String)) throw invalid();
            String timezone = (String) rawZone;
            if (timezone.isEmpty() || timezone.length() > 64
                    || !timezone.matches("(?:UTC|[A-Za-z_]+(?:/[A-Za-z0-9_+-]+){1,2})")) throw invalid();
            ZoneId zone;
            try { zone = ZoneId.of(timezone); }
            catch (DateTimeException unknown) { throw new IllegalArgumentException("Fuseau horaire inconnu de cet appareil : " + timezone); }
            JSONArray days = array(raw, "dailyMinutes"), rawRanges = array(raw, "allowedRanges");
            JSONArray rawLimits = array(raw, "appLimits"), rawAllowed = array(raw, "alwaysAllowed");
            if (days.length() != 7 || rawRanges.length() != 7 || rawLimits.length() > MAX_APPS || rawAllowed.length() > MAX_APPS) throw invalid();
            int[] dailyMinutes = new int[7];
            int[][][] ranges = new int[7][][];
            for (int day = 0; day < 7; day++) {
                dailyMinutes[day] = (int) integer(days.get(day), 0, UNLIMITED);
                Object item = rawRanges.get(day);
                if (!(item instanceof JSONArray)) throw invalid();
                JSONArray list = (JSONArray) item;
                if (list.length() > MAX_RANGES) throw invalid();
                ranges[day] = new int[list.length()][];
                for (int i = 0; i < list.length(); i++) {
                    Object entry = list.get(i);
                    if (!(entry instanceof JSONObject)) throw invalid();
                    JSONObject range = (JSONObject) entry;
                    if (range.length() != 2) throw invalid();
                    int start = (int) integer(range.get("start"), 0, 1439), end = (int) integer(range.get("end"), 1, 1440);
                    if (start >= end) throw invalid();
                    ranges[day][i] = new int[]{start, end};
                }
            }
            TreeMap<String, Integer> appLimits = new TreeMap<>();
            for (int i = 0; i < rawLimits.length(); i++) {
                Object entry = rawLimits.get(i);
                if (!(entry instanceof JSONObject)) throw invalid();
                JSONObject limit = (JSONObject) entry;
                if (limit.length() != 2) throw invalid();
                Object name = limit.get("packageName");
                if (!(name instanceof String) || !validPackage((String) name)) throw invalid();
                if (appLimits.put((String) name, (int) integer(limit.get("minutes"), 1, UNLIMITED)) != null) throw invalid();
            }
            TreeSet<String> alwaysAllowed = new TreeSet<>();
            for (int i = 0; i < rawAllowed.length(); i++) {
                Object name = rawAllowed.get(i);
                if (!(name instanceof String) || !validPackage((String) name)) throw invalid();
                if (appLimits.containsKey(name) || !alwaysAllowed.add((String) name)) throw invalid();
            }
            long pauseUntil = integer(raw.get("pauseUntil"), 0, MAX_PAUSE_UNTIL);
            return new ScreenTimeRules((Boolean) rawEnabled, timezone, zone, dailyMinutes, ranges, appLimits, alwaysAllowed, pauseUntil);
        } catch (JSONException malformed) {
            throw invalid();
        }
    }

    /** Forme stable, relue par {@link #parse} : sert à l’enregistrement local et au condensé de la révision. */
    public String canonical() {
        StringBuilder out = new StringBuilder(256);
        out.append("{\"enabled\":").append(enabled).append(",\"timezone\":\"").append(timezone).append("\",\"dailyMinutes\":[");
        for (int day = 0; day < 7; day++) { if (day > 0) out.append(','); out.append(dailyMinutes[day]); }
        out.append("],\"allowedRanges\":[");
        for (int day = 0; day < 7; day++) {
            if (day > 0) out.append(',');
            out.append('[');
            for (int i = 0; i < ranges[day].length; i++) {
                if (i > 0) out.append(',');
                out.append("{\"start\":").append(ranges[day][i][0]).append(",\"end\":").append(ranges[day][i][1]).append('}');
            }
            out.append(']');
        }
        out.append("],\"appLimits\":[");
        boolean first = true;
        for (Map.Entry<String, Integer> limit : appLimits.entrySet()) {
            if (!first) out.append(',');
            first = false;
            out.append("{\"packageName\":\"").append(limit.getKey()).append("\",\"minutes\":").append(limit.getValue()).append('}');
        }
        out.append("],\"alwaysAllowed\":[");
        first = true;
        for (String name : alwaysAllowed) {
            if (!first) out.append(',');
            first = false;
            out.append('"').append(name).append('"');
        }
        return out.append("],\"pauseUntil\":").append(pauseUntil).append('}').toString();
    }

    /** La pause s’applique même si les limites sont désactivées, et se termine seule, sans connexion. */
    public boolean pauseActive(long now) { return pauseUntil > now; }

    /** Vrai si une règle quelconque peut s’appliquer à cet instant. */
    public boolean inForce(long now) { return enabled || pauseActive(now); }

    /** Vrai si une règle exige de compter le temps passé (accès aux statistiques d’usage). 0 minute et « sans limite » n’en ont pas besoin. */
    public boolean needsUsage() {
        if (!enabled) return false;
        if (!appLimits.isEmpty()) return true;
        for (int minutes : dailyMinutes) if (minutes > 0 && minutes < UNLIMITED) return true;
        return false;
    }

    private ZonedDateTime at(long now) { return Instant.ofEpochMilli(now).atZone(zone); }
    public int dayIndex(long now) { return at(now).getDayOfWeek().getValue() - 1; }
    public int minuteOfDay(long now) { ZonedDateTime time = at(now); return time.getHour() * 60 + time.getMinute(); }
    /** Minuit du jour en cours dans le fuseau des règles. */
    public long dayStart(long now) { return at(now).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli(); }
    public String dateKey(long now) { return at(now).toLocalDate().toString(); }

    /** Durée quotidienne du jour en cours, en minutes (1440 = sans limite). */
    public int dailyLimit(long now) { return dailyMinutes[dayIndex(now)]; }
    public int dailyLimitOn(int day) { return dailyMinutes[day]; }
    /** Plages du jour sous forme [début, fin[ ; tableau vide = pas de restriction horaire. */
    public int[][] rangesOn(int day) {
        int[][] copy = new int[ranges[day].length][];
        for (int i = 0; i < copy.length; i++) copy[i] = ranges[day][i].clone();
        return copy;
    }
    public Map<String, Integer> appLimits() { return Collections.unmodifiableMap(appLimits); }
    public Set<String> alwaysAllowed() { return Collections.unmodifiableSet(alwaysAllowed); }
    public boolean isAlwaysAllowed(String packageName) { return packageName != null && alwaysAllowed.contains(packageName); }
    /** Limite propre à l’application en minutes, ou -1. */
    public int appLimit(String packageName) { Integer limit = packageName == null ? null : appLimits.get(packageName); return limit == null ? -1 : limit; }

    public boolean inAllowedRange(long now) {
        int[][] today = ranges[dayIndex(now)];
        if (today.length == 0) return true;
        int minute = minuteOfDay(now);
        for (int[] range : today) if (minute >= range[0] && minute < range[1]) return true;
        return false;
    }

    /**
     * Décide si une application ordinaire doit être mise en pause. L’appelant écarte auparavant les applications
     * essentielles (téléphone, réglages, accueil…). Sans durée mesurée (usageKnown faux), seules la pause,
     * les plages horaires et les jours à 0 minute s’appliquent : jamais de blocage sur une durée inconnue.
     */
    public int decide(String packageName, long now, boolean usageKnown, long totalMillis, long appMillis) {
        if (packageName == null || alwaysAllowed.contains(packageName)) return NONE;
        if (pauseActive(now)) return PAUSE;
        if (!enabled) return NONE;
        if (!inAllowedRange(now)) return SCHEDULE;
        int daily = dailyMinutes[dayIndex(now)];
        if (daily == 0) return DAILY;
        if (!usageKnown) return NONE;
        if (daily < UNLIMITED && totalMillis >= daily * 60000L) return DAILY;
        Integer limit = appLimits.get(packageName);
        if (limit != null && limit < UNLIMITED && appMillis >= limit * 60000L) return APP_LIMIT;
        return NONE;
    }

    /**
     * Version 0.4.4 : prochain arrêt prévisible d’une application aujourd’hui autorisée. reason : SCHEDULE (fin de
     * la plage autorisée, ou minuit si le lendemain commence hors plage), DAILY (durée du jour, ou minuit si le
     * lendemain est à 0 minute), APP_LIMIT (durée propre à l’application). at : heure prévue de l’arrêt ; pour une
     * durée, c’est une estimation qui suppose que l’application reste utilisée sans interruption. tag : désigne
     * cet arrêt dans la journée, pour n’avertir qu’une fois.
     */
    public static final class Upcoming {
        public final int reason;
        public final long at, millis;
        public final String tag;

        Upcoming(int reason, long at, long now, String tag) {
            this.reason = reason; this.at = at; this.millis = at - now; this.tag = tag;
        }
    }

    /**
     * Version 0.4.4 : prochain arrêt de l’application si elle continue d’être utilisée, ou null si elle est déjà à
     * arrêter, toujours autorisée, ou si rien ne l’arrêtera avant la fin de la journée. Les durées ne sont prises en
     * compte que mesurées (usageKnown). Un arrêt après minuit n’est pas annoncé, sauf celui qui a lieu à minuit
     * même (lendemain à 0 minute, ou lendemain commençant hors plage), car les durées repartent de zéro à minuit.
     * La pause décidée par le parent est immédiate : elle ne peut pas être annoncée.
     */
    public Upcoming upcoming(String packageName, long now, boolean usageKnown, long totalMillis, long appMillis) {
        if (packageName == null || alwaysAllowed.contains(packageName) || !enabled) return null;
        if (decide(packageName, now, usageKnown, totalMillis, appMillis) != NONE) return null;
        ZonedDateTime time = at(now);
        long midnight = time.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        int day = dayIndex(now), next = (day + 1) % 7;
        Upcoming best = null;
        if (ranges[day].length > 0) {
            int end = blockEnd(ranges[day], minuteOfDay(now));
            if (end < 1440) {
                long stop = time.toLocalDate().atStartOfDay().plusMinutes(end).atZone(zone).toInstant().toEpochMilli();
                best = earlier(best, new Upcoming(SCHEDULE, stop, now, "plage-" + end));
            }
        }
        if (ranges[next].length > 0 && blockEnd(ranges[next], 0) == 0) {
            best = earlier(best, new Upcoming(SCHEDULE, midnight, now, "minuit"));
        } else if (dailyMinutes[next] == 0) {
            best = earlier(best, new Upcoming(DAILY, midnight, now, "minuit"));
        }
        if (usageKnown) {
            int daily = dailyMinutes[day];
            if (daily < UNLIMITED) {
                long stop = now + Math.max(0, daily * 60000L - totalMillis);
                if (stop < midnight) best = earlier(best, new Upcoming(DAILY, stop, now, "jour"));
            }
            Integer limit = appLimits.get(packageName);
            if (limit != null && limit < UNLIMITED) {
                long stop = now + Math.max(0, limit * 60000L - appMillis);
                if (stop < midnight) best = earlier(best, new Upcoming(APP_LIMIT, stop, now, "app-" + packageName));
            }
        }
        return best;
    }

    /** Fin de la suite de plages qui contient cette minute (plages bout à bout réunies) ; la minute elle-même si aucune. */
    private static int blockEnd(int[][] today, int minute) {
        int end = minute;
        for (int[] range : today) if (minute >= range[0] && minute < range[1]) end = Math.max(end, range[1]);
        boolean grown = end > minute;
        while (grown) {
            grown = false;
            for (int[] range : today) if (range[0] <= end && range[1] > end) { end = range[1]; grown = true; }
        }
        return end;
    }

    /** À heure égale, l’arrêt déjà retenu l’emporte : SCHEDULE, puis DAILY, puis APP_LIMIT, comme dans decide. */
    private static Upcoming earlier(Upcoming best, Upcoming candidate) {
        return best == null || candidate.at < best.at ? candidate : best;
    }

    static boolean validPackage(String value) {
        return value != null && value.length() <= 160 && value.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
    }

    private static JSONArray array(JSONObject object, String key) throws JSONException {
        Object value = object.get(key);
        if (!(value instanceof JSONArray)) throw invalid();
        return (JSONArray) value;
    }

    /** Entier JSON strict : ni chaîne, ni décimal, ni booléen. */
    private static long integer(Object value, long min, long max) {
        if (!(value instanceof Integer) && !(value instanceof Long)) throw invalid();
        long number = ((Number) value).longValue();
        if (number < min || number > max) throw invalid();
        return number;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Le format ou le contenu des limites horaires reçues est invalide.");
    }
}
