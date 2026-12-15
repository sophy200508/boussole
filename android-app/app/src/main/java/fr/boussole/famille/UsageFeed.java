package fr.boussole.famille;

import java.util.HashMap;
import java.util.Map;

/**
 * Version 0.4.2 : tri des événements d’usage relus avec chevauchement. Android peut publier un événement
 * (ouverture d’application, par exemple) plus d’une seconde et demie après son heure : la lecture incrémentale
 * relit donc la dernière minute à chaque fois. Cette classe écarte les événements déjà comptés et signale
 * un événement arrivé en retard et antérieur au dernier compté : le compteur doit alors tout relire, car
 * UsageTally exige l’ordre chronologique. Classe pure, testée sur la JVM.
 */
final class UsageFeed {
    static final long OVERLAP_MS = 60000;
    static final int NEW = 0, SEEN = 1, LATE = 2;

    private final Map<String, Long> seen = new HashMap<>();
    private long last = Long.MIN_VALUE;

    /**
     * NEW : à ajouter au compteur ; SEEN : déjà compté ; LATE : nouveau mais antérieur au dernier compté
     * (seulement en lecture stricte, c’est-à-dire incrémentale ; il n’est alors pas retenu).
     * keepFrom : les événements plus anciens ne seront plus relus, inutile de les mémoriser.
     */
    int accept(String packageName, String className, int type, long time, long keepFrom, boolean strict) {
        String key = time + "|" + type + "|" + packageName + "|" + className;
        if (seen.containsKey(key)) return SEEN;
        if (strict && time < last) return LATE;
        last = Math.max(last, time);
        if (time >= keepFrom) seen.put(key, time);
        return NEW;
    }

    /** Oublie les événements qui ne seront plus relus. */
    void forget(long before) { seen.values().removeIf(time -> time < before); }

    int remembered() { return seen.size(); }
}
