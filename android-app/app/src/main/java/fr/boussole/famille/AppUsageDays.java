package fr.boussole.famille;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Version 0.4.0 : durée au premier plan par application et par jour calendaire (aujourd’hui et les 6 jours
 * précédents, dans le fuseau de l’appareil), à partir des événements d’usage Android.
 * Classe pure : aucune dépendance Android, testée sur JVM. Même lecture des événements que UsageTally
 * (une seule application comptée à la fois ; écran éteint, verrouillage et arrêt ferment l’intervalle).
 * Prudence : un intervalle dont le début ou la fin est inconnu (redémarrage brutal, événements déjà effacés
 * par Android) n’est pas compté. Les durées sont donc des estimations, plutôt basses que hautes.
 */
final class AppUsageDays {
    static final int DAYS = 7, MAX_PER_DAY = 50;
    static final long MIN_MS = 60_000L, MAX_MS = 86_400_000L;

    /** Une ligne transmise au parent : une application, un jour, une durée arrondie à la seconde. */
    static final class Row {
        final String packageName, day;
        final long foregroundMs;

        Row(String packageName, String day, long foregroundMs) {
            this.packageName = packageName; this.day = day; this.foregroundMs = foregroundMs;
        }
    }

    /** starts[i] : début du jour i (0 = le plus ancien, DAYS - 1 = aujourd’hui) ; starts[DAYS] : début de demain. */
    private final long[] starts;
    private final String[] names;
    private final Map<String, long[]> totals = new HashMap<>();
    private String current, currentClass;
    private long since;
    private int events;

    AppUsageDays(long[] starts, String[] names) {
        if (starts == null || names == null || starts.length != DAYS + 1 || names.length != DAYS) throw new IllegalArgumentException();
        for (int i = 0; i < DAYS; i++) if (starts[i] >= starts[i + 1] || names[i] == null) throw new IllegalArgumentException();
        this.starts = starts.clone(); this.names = names.clone();
    }

    /** Fenêtre de sept jours calendaires se terminant par le jour de `now` dans `zone`. */
    static AppUsageDays forZone(long now, ZoneId zone) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        long[] starts = new long[DAYS + 1];
        String[] names = new String[DAYS];
        for (int i = 0; i <= DAYS; i++) {
            LocalDate day = today.minusDays(DAYS - 1 - i);
            starts[i] = day.atStartOfDay(zone).toInstant().toEpochMilli();
            if (i < DAYS) names[i] = day.toString();
        }
        return new AppUsageDays(starts, names);
    }

    /** Début du jour le plus ancien de la fenêtre. */
    long start() { return starts[0]; }

    /** Date locale du jour le plus récent, au format AAAA-MM-JJ. */
    String today() { return names[DAYS - 1]; }

    /** Nombre d’événements utiles lus : zéro signifie qu’Android n’a rien fourni d’exploitable. */
    int events() { return events; }

    void add(String packageName, String className, int type, long time) {
        switch (type) {
            case UsageTally.RESUMED:
                if (packageName == null) break;
                if (packageName.equals(current)) { currentClass = className; break; }
                close(time);
                current = packageName; currentClass = className; since = time;
                break;
            case UsageTally.PAUSED:
                if (packageName == null) break;
                // Une mise en pause sans ouverture connue n’est pas comptée : son début est inconnu.
                if (packageName.equals(current) && (className == null || currentClass == null || className.equals(currentClass))) close(time);
                break;
            case UsageTally.SCREEN_NON_INTERACTIVE:
            case UsageTally.KEYGUARD_SHOWN:
            case UsageTally.SHUTDOWN:
                close(time);
                break;
            case UsageTally.STARTUP:
                // Redémarrage sans arrêt propre : la fin de l’intervalle en cours est inconnue, il est abandonné.
                current = null; currentClass = null;
                break;
            default:
                return;
        }
        events++;
    }

    private void close(long time) {
        if (current != null) credit(current, since, time);
        current = null; currentClass = null;
    }

    private void credit(String packageName, long from, long to) {
        from = Math.max(from, starts[0]); to = Math.min(to, starts[DAYS]);
        if (to <= from) return;
        long[] days = totals.get(packageName);
        if (days == null) { days = new long[DAYS]; totals.put(packageName, days); }
        for (int i = 0; i < DAYS; i++) {
            long part = Math.min(to, starts[i + 1]) - Math.max(from, starts[i]);
            if (part > 0) days[i] += part;
        }
    }

    /**
     * Lignes à transmettre, du jour le plus récent au plus ancien puis par durée décroissante. Seules les
     * applications de `known` utilisées au moins une minute dans la journée sont retenues, 50 au plus par jour.
     * `live` : l’écran est allumé, l’application en cours est comptée jusqu’à `now`. À appeler une seule fois.
     */
    List<Row> rows(long now, boolean live, Set<String> known) {
        if (live) close(now); else { current = null; currentClass = null; }
        List<Row> result = new ArrayList<>();
        for (int i = DAYS - 1; i >= 0; i--) {
            List<Row> day = new ArrayList<>();
            for (Map.Entry<String, long[]> entry : totals.entrySet()) {
                if (known == null || !known.contains(entry.getKey())) continue;
                long value = Math.min(MAX_MS, entry.getValue()[i]);
                value -= value % 1000L;
                if (value >= MIN_MS) day.add(new Row(entry.getKey(), names[i], value));
            }
            day.sort((first, second) -> first.foregroundMs != second.foregroundMs
                    ? Long.compare(second.foregroundMs, first.foregroundMs) : first.packageName.compareTo(second.packageName));
            result.addAll(day.size() > MAX_PER_DAY ? day.subList(0, MAX_PER_DAY) : day);
        }
        return result;
    }
}
