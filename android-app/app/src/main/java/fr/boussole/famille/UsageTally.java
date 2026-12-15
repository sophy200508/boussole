package fr.boussole.famille;

import java.util.HashMap;
import java.util.Map;

/**
 * Additionne le temps passé au premier plan depuis minuit à partir des événements d’usage Android,
 * fournis dans l’ordre chronologique. Classe pure, testée sur la JVM.
 * Modèle volontairement simple : une seule application « courante ». En écran partagé, seule la dernière
 * application activée est comptée : le résultat est une durée estimée, pas une mesure exacte.
 * Version 0.4.2 : « indication de fenêtre ». Le service d’accessibilité signale l’application qu’il voit
 * affichée. Si Android n’a pas (encore) publié son ouverture, son temps est compté depuis cette indication,
 * écran allumé et déverrouillé, au lieu d’attendre la relecture complète des dix minutes. L’indication
 * n’ajoute que du temps à une application qu’Android ne déclare pas déjà ouverte, et cesse dès qu’Android
 * publie l’ouverture d’une autre application.
 * Version 0.4.3 : « fenêtre flottante » (image dans l’image). Une application mise en pause par Android sans
 * être arrêtée reste visible, par exemple une vidéo YouTube réduite en petite fenêtre au-dessus de l’accueil.
 * Android ne publie alors que la pause, puis l’arrêt à la fermeture de la fenêtre. Si l’arrêt n’arrive pas
 * dans les FLOAT_MIN qui suivent la pause (un changement d’application ordinaire l’envoie en général en moins
 * d’une seconde, au plus une dizaine de secondes quand Android le retarde), l’application est considérée comme flottante : son temps est compté jusqu’à l’arrêt, la
 * réouverture de l’application, l’extinction de l’écran ou le verrouillage. Le temps passé en même temps
 * dans une autre application comptée n’est retenu qu’une fois dans la durée du jour. C’est une déduction
 * tirée des événements d’Android, pas une lecture de l’écran.
 */
final class UsageTally {
    /** Valeurs de android.app.usage.UsageEvents.Event, recopiées pour rester testable hors Android. */
    static final int RESUMED = 1, PAUSED = 2, SCREEN_INTERACTIVE = 15, SCREEN_NON_INTERACTIVE = 16, KEYGUARD_SHOWN = 17,
            KEYGUARD_HIDDEN = 18, STOPPED = 23, DESTROYED = 24, SHUTDOWN = 26, STARTUP = 27;
    /** Durée minimale d’une pause sans arrêt pour retenir une fenêtre flottante (Android peut retarder l’arrêt d’environ dix secondes). */
    static final long FLOAT_MIN = 15000L;
    private static final long SUSPENDED = Long.MIN_VALUE;

    interface Counted { boolean test(String packageName); }

    private final long dayStart;
    private final Map<String, Long> totals = new HashMap<>();
    private String current, currentClass;
    private long since;
    private boolean sawEvent, locked, asleep;
    /** Heure du dernier événement pris en compte (ouverture, fermeture, écran, verrouillage). */
    private long lastEvent = Long.MIN_VALUE;
    /** Application vue à l’écran par le service d’accessibilité, et depuis quand (heure murale). */
    private String hint;
    private long hintSince;
    /**
     * Fenêtre flottante possible : application mise en pause et pas encore arrêtée. floatPaused : heure de la
     * pause ; floatSince : début de l’intervalle en cours (SUSPENDED écran éteint ou verrouillé) ;
     * floatKept : la fenêtre a déjà dépassé FLOAT_MIN, elle reste retenue après une extinction de l’écran.
     */
    private String floating, floatingClass;
    private long floatPaused, floatSince;
    private boolean floatKept;
    /**
     * Android n’affiche qu’une fenêtre flottante à la fois. Tant qu’une fenêtre flottante est retenue, une autre
     * application mise en pause (changement d’application ordinaire) attend ici : elle n’est retenue à son
     * tour que si la première se ferme avant qu’elle-même soit arrêtée.
     */
    private String waiting, waitingClass;
    private long waitingPaused;
    /** Temps des autres applications passé pendant l’intervalle flottant en cours, par application. */
    private final Map<String, Long> pendingOverlap = new HashMap<>();
    /** Temps compté à la fois pour une application flottante et une autre : « flottante \n autre » → durée. */
    private final Map<String, Long> overlaps = new HashMap<>();

    UsageTally(long dayStart) { this.dayStart = dayStart; }

    long dayStart() { return dayStart; }

    /** Application ouverte en dernier et pas encore quittée (écran éteint ou verrouillé : aucune), ou null. */
    String current() { return current; }

    /** Application affichée selon le service d’accessibilité (null : aucune, Boussole ou application arrêtée). */
    void hint(String packageName, long since) { hint = packageName; hintSince = since; }

    String hint() { return hint; }

    /** Application retenue comme fenêtre flottante à cet instant (écran allumé et déverrouillé), ou null. */
    String floating(long now) {
        return floating != null && floatSince != SUSPENDED && !locked && !asleep && retained(now) ? floating : null;
    }

    /** Les événements antérieurs à minuit ne servent qu’à connaître l’application ouverte à minuit. */
    void add(String packageName, String className, int type, long time) {
        switch (type) {
            case RESUMED:
                if (packageName == null) break;
                // Android publie l’ouverture d’une autre application après l’indication : elle n’est plus valable.
                if (hint != null && !packageName.equals(hint) && time >= hintSince) hint = null;
                // La fenêtre flottante revient en plein écran : elle redevient l’application courante.
                if (packageName.equals(floating)) endFloating(time);
                if (packageName.equals(waiting)) waiting = null;
                if (packageName.equals(current)) { currentClass = className; break; }
                close(time);
                current = packageName; currentClass = className; since = Math.max(time, dayStart);
                break;
            case PAUSED:
                if (packageName == null) break;
                if (current == null) {
                    // Application ouverte avant le début de la période lue : comptée depuis minuit.
                    if (!sawEvent && time > dayStart) credit(packageName, time - dayStart);
                } else if (packageName.equals(current)) {
                    // Une autre activité de la même application est ouverte : rien ne change.
                    if (className != null && currentClass != null && !className.equals(currentClass)) break;
                    close(time);
                }
                // Mise en pause sans arrêt pour l’instant : fenêtre flottante possible (jamais écran éteint ou verrouillé).
                if (!asleep && !locked && !packageName.equals(current)) startFloating(packageName, className, time);
                break;
            case STOPPED:
            case DESTROYED:
                if (packageName == null) return;
                if (packageName.equals(waiting) && sameClass(className, waitingClass)) waiting = null;
                if (packageName.equals(floating) && sameClass(className, floatingClass)) {
                    String next = waiting, nextClass = waitingClass;
                    long nextPaused = waitingPaused;
                    endFloating(time);
                    // La fenêtre flottante s’est fermée : l’application en attente, toujours pas arrêtée, prend sa place.
                    if (next != null && !next.equals(current) && !asleep && !locked) {
                        startFloating(next, nextClass, time);
                        floatPaused = nextPaused;
                    }
                }
                return;
            case KEYGUARD_SHOWN:
                locked = true;
                close(time);
                suspendFloating(time);
                break;
            case SCREEN_NON_INTERACTIVE:
            case SHUTDOWN:
                if (type == SCREEN_NON_INTERACTIVE) asleep = true;
                close(time);
                if (type == SHUTDOWN) endFloating(time); else suspendFloating(time);
                break;
            case KEYGUARD_HIDDEN:
                locked = false;
                resumeFloating(time);
                lastEvent = Math.max(lastEvent, time);
                return;
            case SCREEN_INTERACTIVE:
                asleep = false;
                resumeFloating(time);
                lastEvent = Math.max(lastEvent, time);
                return;
            case STARTUP:
                // Après un arrêt brutal, la fin de l’intervalle ouvert est inconnue : il n’est pas compté.
                current = null; currentClass = null;
                asleep = false;
                dropFloating();
                break;
            default:
                return;
        }
        lastEvent = Math.max(lastEvent, time);
        sawEvent = true;
    }

    private void close(long time) {
        if (current != null && time > since) {
            credit(current, time - since);
            noteOverlap(current, since, time);
        }
        current = null; currentClass = null;
    }

    private void credit(String packageName, long millis) {
        Long previous = totals.get(packageName);
        totals.put(packageName, (previous == null ? 0 : previous) + millis);
    }

    private static void add(Map<String, Long> map, String key, long millis) {
        Long previous = map.get(key);
        map.put(key, (previous == null ? 0 : previous) + millis);
    }

    /** Temps de l’application « other » passé pendant l’intervalle flottant en cours. */
    private void noteOverlap(String other, long from, long to) {
        if (floating == null || floatSince == SUSPENDED || other.equals(floating)) return;
        long start = Math.max(from, floatSince);
        if (to > start) add(pendingOverlap, other, to - start);
    }

    private static boolean sameClass(String a, String b) { return a == null || b == null || a.equals(b); }

    private void startFloating(String packageName, String className, long time) {
        if (floating != null && floatSince != SUSPENDED && retained(time)) {
            if (!packageName.equals(floating)) { waiting = packageName; waitingClass = className; waitingPaused = time; }
            return;
        }
        if (floating != null) endFloating(time);
        floating = packageName; floatingClass = className; floatPaused = time;
        floatSince = Math.max(time, dayStart); floatKept = false;
        pendingOverlap.clear();
    }

    private boolean retained(long time) { return floatKept || time - floatPaused >= FLOAT_MIN; }

    /** Retient l’intervalle flottant [floatSince, time[ s’il a assez duré ; sinon tout est oublié. */
    private boolean settle(long time) {
        if (floating == null) return false;
        if (floatSince == SUSPENDED) return true;
        if (!retained(time)) { dropFloating(); return false; }
        floatKept = true;
        // Application courante toujours ouverte : son temps commun avec l’intervalle est noté maintenant.
        if (current != null) noteOverlap(current, since, time);
        if (time > floatSince) credit(floating, time - floatSince);
        for (Map.Entry<String, Long> entry : pendingOverlap.entrySet()) add(overlaps, floating + "\n" + entry.getKey(), entry.getValue());
        pendingOverlap.clear();
        floatSince = time;
        return true;
    }

    private void endFloating(long time) { settle(time); dropFloating(); }

    private void suspendFloating(long time) { if (settle(time)) floatSince = SUSPENDED; }

    private void resumeFloating(long time) {
        if (floating != null && floatSince == SUSPENDED && !asleep && !locked) floatSince = Math.max(time, dayStart);
    }

    private void dropFloating() { floating = null; floatingClass = null; floatKept = false; waiting = null; pendingOverlap.clear(); }

    /** Temps de l’intervalle flottant en cours, s’il est retenu et que l’écran est allumé et déverrouillé. */
    private long floatLive(long now, boolean live) {
        if (!live || floating == null || floatSince == SUSPENDED || locked || asleep || !retained(now)) return 0;
        return now > floatSince ? now - floatSince : 0;
    }

    /**
     * Temps de l’application indiquée par la fenêtre et qu’Android n’a pas (encore) déclarée ouverte :
     * depuis l’indication ou depuis le dernier événement s’il est plus récent, écran allumé et déverrouillé.
     */
    private long hinted(long now, boolean live) {
        if (!live || locked || hint == null) return 0;
        long from = Math.max(Math.max(hintSince, lastEvent), dayStart);
        return now > from ? now - from : 0;
    }

    /** Temps de l’application depuis minuit ; l’intervalle en cours n’est ajouté que si l’écran est allumé (live). */
    long app(String packageName, long now, boolean live) {
        if (packageName == null) return 0;
        Long stored = totals.get(packageName);
        long total = stored == null ? 0 : stored;
        long floated = floatLive(now, live);
        if (packageName.equals(current)) { if (live && now > since) total += now - since; }
        else if (floated > 0 && packageName.equals(floating)) total += floated;
        else if (packageName.equals(hint)) total += hinted(now, live);
        return total;
    }

    /** Temps cumulé des applications retenues par le filtre ; un temps commun à deux d’entre elles compte une fois. */
    long total(Counted counted, long now, boolean live) {
        long total = 0;
        for (Map.Entry<String, Long> entry : totals.entrySet()) if (counted.test(entry.getKey())) total += entry.getValue();
        for (Map.Entry<String, Long> entry : overlaps.entrySet()) {
            String[] pair = entry.getKey().split("\n", 2);
            if (counted.test(pair[0]) && counted.test(pair[1])) total -= entry.getValue();
        }
        boolean currentCounted = current != null && counted.test(current);
        if (live && currentCounted && now > since) total += now - since;
        long floated = floatLive(now, live);
        boolean floatingCounted = floated > 0 && counted.test(floating);
        if (floatingCounted) {
            total += floated;
            for (Map.Entry<String, Long> entry : pendingOverlap.entrySet()) if (counted.test(entry.getKey())) total -= entry.getValue();
            if (currentCounted && now > Math.max(since, floatSince)) total -= now - Math.max(since, floatSince);
        }
        // L’indication ne s’ajoute que si Android ne déclare ouverte aucune application comptée (pas de double compte).
        if (!currentCounted && !floatingCounted && hint != null && counted.test(hint)) total += hinted(now, live);
        return total;
    }
}
