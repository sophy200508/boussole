package fr.boussole.famille;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Version 0.4.2 : journal des dernières vérifications des limites horaires, gardé sur l’appareil seulement
 * (jamais transmis) et affiché à l’enfant comme au parent dans la page « Temps d’écran ». Il permet de
 * constater sur le téléphone si la vérification automatique a bien lieu pendant l’utilisation d’une
 * application et ce qu’elle a décidé. Il ne contient que l’heure, le nom des applications, les minutes
 * comptées et la décision. Classe pure (enregistrement et mise en forme), testée sur la JVM.
 * Version 0.4.3 : lignes « fenêtre flottante » (image dans l’image) indiquant ce qui a été fait :
 * lecture mise en pause, aucune lecture en cours, ou relecture suivie de la fermeture.
 * Version 0.4.4 : lignes « avertissement » (arrêt prévu dans dix minutes ou moins, et comment l’enfant a été prévenu).
 * Version 0.7.2 : lignes « écran de pause » (affiché, refermé, temps en plus accordé montré) et « nouvel arrêt »
 * quand l’application arrêtée revient aussitôt ; dix lignes gardées au lieu de six.
 */
final class CheckLog {
    static final int KEEP = 10;
    /** Actions sur une fenêtre flottante (version 0.4.3). */
    static final String FLOAT_PAUSED = "pause", FLOAT_IDLE = "idle", FLOAT_CLOSED = "close";
    /** Façon dont l’avertissement a été montré (version 0.4.4). */
    static final String NOTICE_FULL = "notif", NOTICE_TOAST = "toast";
    /** Écran de pause (version 0.7.2). */
    static final String SCREEN_SHOWN = "shown", SCREEN_CLOSED = "closed", SCREEN_GRANTED = "granted", SCREEN_RETRY = "retry";
    private static final String SEP = "\t";

    interface Labels { String of(String packageName); }

    private CheckLog() { }

    /** Une vérification : automatique (périodique) ou à l’ouverture d’une fenêtre. */
    static String record(boolean periodic, long at, String checked, String actual, int minutes, int reason) {
        return (periodic ? "p" : "w") + SEP + at + SEP + clean(checked) + SEP + clean(actual) + SEP + minutes + SEP + reason;
    }

    /** Version 0.4.3 : application bloquée trouvée en fenêtre flottante, et ce qui a été fait. */
    static String floating(long at, String packageName, String action, int minutes, int reason) {
        return "f" + SEP + at + SEP + clean(packageName) + SEP + clean(action) + SEP + minutes + SEP + reason;
    }

    /** Version 0.4.4 : avertissement donné avant un arrêt. shown : NOTICE_FULL (notification et message) ou NOTICE_TOAST. */
    static String warning(long at, String packageName, String shown, int minutesLeft, int reason) {
        return "a" + SEP + at + SEP + clean(packageName) + SEP + clean(shown) + SEP + minutesLeft + SEP + reason;
    }

    /** Version 0.7.2 : ce qu’a fait l’écran de pause, ou nouvel arrêt d’une application revenue aussitôt (SCREEN_RETRY). */
    static String screen(long at, String packageName, String event, int minutes, int reason) {
        return "e" + SEP + at + SEP + clean(packageName) + SEP + clean(event) + SEP + minutes + SEP + reason;
    }

    /** Ajoute la vérification en tête et ne garde que les KEEP dernières. */
    static String push(String previous, String record) {
        StringBuilder out = new StringBuilder(record);
        int kept = 1;
        if (previous != null && !previous.isEmpty()) {
            for (String line : previous.split("\n")) {
                if (kept >= KEEP) break;
                if (line.isEmpty()) continue;
                out.append('\n').append(line);
                kept++;
            }
        }
        return out.toString();
    }

    /** Lignes lisibles, la plus récente en premier ; une ligne illisible est ignorée. */
    static List<String> describe(String stored, ZoneId zone, Labels labels) {
        List<String> lines = new ArrayList<>();
        if (stored == null || stored.isEmpty()) return lines;
        DateTimeFormatter clock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.FRANCE).withZone(zone);
        for (String line : stored.split("\n")) {
            String[] part = line.split(SEP, -1);
            if (part.length != 6) continue;
            try {
                boolean periodic = "p".equals(part[0]), floating = "f".equals(part[0]);
                long at = Long.parseLong(part[1]);
                int minutes = Integer.parseInt(part[4]), reason = Integer.parseInt(part[5]);
                StringBuilder text = new StringBuilder(clock.format(Instant.ofEpochMilli(at)));
                if ("a".equals(part[0])) {
                    text.append(" · avertissement · ").append(part[2].isEmpty() ? "application inconnue" : labels.of(part[2]))
                            .append(" · arrêt prévu dans ").append(Math.max(1, minutes)).append(" min (").append(TimeWarning.cause(reason)).append(")")
                            .append(NOTICE_FULL.equals(part[3]) ? " · notification et message affichés" : " · message affiché (notifications non autorisées)");
                    lines.add(text.toString());
                    continue;
                }
                if ("e".equals(part[0])) {
                    String app = part[2].isEmpty() ? "application inconnue" : labels.of(part[2]);
                    if (SCREEN_RETRY.equals(part[3])) text.append(" · nouvel arrêt · ").append(app).append(" revenue aussitôt");
                    else text.append(" · écran de pause · ").append(app).append(" · ").append(screenEvent(part[3], reason));
                    if (minutes >= 0) text.append(" · ").append(span(minutes)).append(" comptées");
                    lines.add(text.toString());
                    continue;
                }
                if (floating) {
                    text.append(" · fenêtre flottante · ").append(part[2].isEmpty() ? "application inconnue" : labels.of(part[2]));
                    if (minutes >= 0) text.append(" · ").append(span(minutes)).append(" comptées");
                    text.append(" · ").append(decision(reason)).append(" · ").append(action(part[3]));
                    lines.add(text.toString());
                    continue;
                }
                text.append(periodic ? " · automatique" : " · ouverture");
                text.append(" · ").append(part[2].isEmpty() ? "aucune application" : labels.of(part[2]));
                if (periodic) {
                    text.append(" (Android : ").append(part[3].isEmpty() ? "inconnue" : part[3].equals(part[2]) ? "idem" : labels.of(part[3])).append(")");
                }
                if (minutes >= 0) text.append(" · ").append(span(minutes)).append(" comptées");
                text.append(" · ").append(decision(reason));
                lines.add(text.toString());
            } catch (RuntimeException unreadable) {
                // Ligne d’une autre version ou abîmée : ignorée.
            }
        }
        return lines;
    }

    static String action(String action) {
        switch (action) {
            case FLOAT_PAUSED: return "lecture mise en pause";
            case FLOAT_IDLE: return "aucune lecture en cours, une relecture fermera la fenêtre";
            case FLOAT_CLOSED: return "relecture : fenêtre ramenée puis fermée";
            default: return action;
        }
    }

    static String screenEvent(String event, int reason) {
        switch (event) {
            case SCREEN_SHOWN: return "affiché (" + decision(reason).replace("arrêt demandé (", "");
            case SCREEN_CLOSED: return "refermé, plus rien à arrêter";
            case SCREEN_GRANTED: return "temps en plus accordé affiché";
            default: return event;
        }
    }

    static String decision(int reason) {
        switch (reason) {
            case ScreenTimeRules.NONE: return "rien à arrêter";
            case ScreenTimeRules.PAUSE: return "arrêt demandé (pause)";
            case ScreenTimeRules.SCHEDULE: return "arrêt demandé (hors horaires)";
            case ScreenTimeRules.DAILY: return "arrêt demandé (durée du jour atteinte)";
            case ScreenTimeRules.APP_LIMIT: return "arrêt demandé (durée de l’application atteinte)";
            case ScreenTimeRules.LIST: return "arrêt demandé (application bloquée)";
            default: return "décision " + reason;
        }
    }

    /** Même présentation que ScreenTime.span, sans dépendre d’Android. */
    private static String span(int minutes) {
        if (minutes < 60) return minutes + " min";
        int hours = minutes / 60, rest = minutes % 60;
        return rest == 0 ? hours + " h" : hours + " h " + (rest < 10 ? "0" : "") + rest;
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace(SEP, " ").replace("\n", " ");
    }
}
