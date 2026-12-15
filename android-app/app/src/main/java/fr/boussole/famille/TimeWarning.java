package fr.boussole.famille;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Version 0.4.4 : avertissement donné à l’enfant environ dix minutes avant qu’une application soit mise en pause
 * (fin de la plage horaire, durée du jour, durée de l’application, minuit). Un seul avertissement par arrêt prévu
 * et par jour ; si l’arrêt est déjà à moins de dix minutes à la première vérification, l’avertissement donne le
 * temps réellement restant. Classe pure (choix, mémoire du jour, texte), testée sur la JVM.
 */
final class TimeWarning {
    static final long BEFORE_MS = 10 * 60000L;
    /** Nombre d’avertissements gardés en mémoire pour la journée (au-delà, les plus anciens sont oubliés). */
    static final int KEEP = 20;

    private TimeWarning() { }

    /** Vrai si l’arrêt prévu est dans dix minutes ou moins. */
    static boolean due(ScreenTimeRules.Upcoming next) {
        return next != null && next.millis > 0 && next.millis <= BEFORE_MS;
    }

    /** Désigne l’arrêt prévu dans la journée. */
    static String key(String date, ScreenTimeRules.Upcoming next) {
        return date + "|" + next.tag;
    }

    static boolean already(String stored, String key) {
        if (stored == null || stored.isEmpty()) return false;
        for (String line : stored.split("\n")) if (line.equals(key)) return true;
        return false;
    }

    /** Ajoute l’avertissement et oublie ceux des jours précédents. */
    static String remember(String stored, String key, String date) {
        StringBuilder out = new StringBuilder(key);
        int kept = 1;
        if (stored != null && !stored.isEmpty()) {
            for (String line : stored.split("\n")) {
                if (kept >= KEEP) break;
                if (!line.startsWith(date + "|") || line.equals(key)) continue;
                out.append('\n').append(line);
                kept++;
            }
        }
        return out.toString();
    }

    /** Minutes restantes arrondies à la minute supérieure (au moins 1). */
    static int minutes(long millis) {
        return (int) Math.max(1, (millis + 59999) / 60000);
    }

    static String title(ScreenTimeRules.Upcoming next) {
        return "Boussole · plus que " + minutes(next.millis) + " min";
    }

    /** Texte montré à l’enfant. label : nom de l’application concernée. */
    static String text(ScreenTimeRules.Upcoming next, String label, ZoneId zone) {
        String clock = DateTimeFormatter.ofPattern("HH:mm", Locale.FRANCE).withZone(zone).format(Instant.ofEpochMilli(next.at));
        int left = minutes(next.millis);
        boolean midnight = "minuit".equals(next.tag);
        // 0.7.0 : fin du temps en plus accordé par le parent.
        if (ExtraTime.isEnding(next)) return "Le temps en plus accordé par votre parent se termine à " + clock + " (dans " + left
                + " min). Ensuite, les limites habituelles s’appliquent de nouveau, dont celles de " + label + ".";
        switch (next.reason) {
            case ScreenTimeRules.APP_LIMIT:
                return "Il reste environ " + left + " min d’utilisation de " + label + " aujourd’hui. "
                        + "Ensuite, " + label + " sera mis en pause (limite fixée par le parent).";
            case ScreenTimeRules.DAILY:
                if (midnight) return "À minuit (dans " + left + " min), les applications limitées seront mises en pause : "
                        + "aucun temps d’écran n’est prévu demain.";
                return "Il reste environ " + left + " min de temps d’écran aujourd’hui. "
                        + "Ensuite, les applications limitées, dont " + label + ", seront mises en pause.";
            case ScreenTimeRules.SCHEDULE:
                if (midnight) return "À minuit (dans " + left + " min), les applications limitées seront mises en pause "
                        + "jusqu’à la prochaine plage horaire autorisée.";
                return "La plage horaire autorisée se termine à " + clock + " (dans " + left + " min). "
                        + "Ensuite, les applications limitées, dont " + label + ", seront mises en pause.";
            default:
                return "Les applications limitées seront mises en pause dans " + left + " min.";
        }
    }

    /** Raison de l’arrêt annoncé, pour le journal des vérifications. */
    static String cause(int reason) {
        switch (reason) {
            case ScreenTimeRules.SCHEDULE: return "fin de la plage horaire";
            case ScreenTimeRules.DAILY: return "durée du jour";
            case ScreenTimeRules.APP_LIMIT: return "durée de l’application";
            default: return "raison " + reason;
        }
    }
}
