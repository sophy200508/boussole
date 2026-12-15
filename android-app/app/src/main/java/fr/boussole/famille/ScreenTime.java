package fr.boussole.famille;

import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Applique les limites horaires reçues du parent : relie les règles (ScreenTimeRules), le temps mesuré par
 * Android (UsageStatsManager, résumé par UsageTally) et la liste des applications qu’il est permis de limiter.
 * Aucune lecture du contenu de l’écran ; les durées sont des estimations fournies par Android.
 * Principe de prudence : une durée inconnue (accès d’usage absent, appareil verrouillé) ne bloque jamais.
 */
public final class ScreenTime {
    private static final long LOOKBACK_MS = 3 * 3600000L, SETTLE_MS = 1500, MIN_REFRESH_MS = 2000;
    private static final long REBUILD_MS = 600000, CACHE_MS = 600000, RELOAD_MS = 60000;
    /** L’horloge et les alarmes restent utilisables quelles que soient les limites. */
    private static final Set<String> CLOCKS = new HashSet<>(Arrays.asList(
            "com.sec.android.app.clockpackage", "com.google.android.deskclock", "com.android.deskclock"));

    private static UsageTally tally;
    private static String tallyZone;
    private static UsageFeed feed;
    private static long cursor, lastWall, lastRefresh, lastRebuild;
    /** Version 0.4.2 : application vue à l’écran par le service d’accessibilité (voir UsageTally.hint). */
    private static final Object HINT = new Object();
    private static String hintPackage;
    private static long hintSince;
    private static int hintVersion, hintApplied = -1;
    /** Minutes comptées lors de la dernière décision (-1 : non mesurées), pour le journal des vérifications. */
    private static volatile int lastMinutes = -1;
    private static Set<String> launchable, keyboards = Collections.emptySet();
    private static long packagesAt;
    private static final Map<String, Boolean> essential = new HashMap<>();

    private ScreenTime() { }

    /** État présenté à l’enfant sur l’appareil et résumé transmis au parent. */
    public static final class Status {
        /** off : aucune limite en vigueur ; active ; partial : durées non mesurables ; inactive : accessibilité désactivée. */
        public final String state, date, deviceTimezone, timezone;
        public final boolean configured, enabled, usageAccess, needsUsage, accessibility, pauseActive, inRange;
        /** Minutes comptées aujourd’hui (applications soumises aux limites), ou -1 si la durée est inconnue. */
        public final int minutesToday, dailyLimit, day;
        public final long pauseUntil;

        private Status(String state, String date, String deviceTimezone, ScreenTimeRules rules, boolean configured,
                       boolean usageAccess, boolean accessibility, boolean pauseActive, long now, int minutesToday) {
            this.state = state; this.date = date; this.deviceTimezone = deviceTimezone; this.timezone = rules.timezone;
            this.configured = configured; this.enabled = rules.enabled; this.usageAccess = usageAccess;
            this.needsUsage = rules.needsUsage(); this.accessibility = accessibility; this.pauseActive = pauseActive;
            this.inRange = rules.inAllowedRange(now); this.minutesToday = minutesToday;
            this.dailyLimit = rules.dailyLimit(now); this.day = rules.dayIndex(now); this.pauseUntil = rules.pauseUntil;
        }
    }

    /** Contrôle rapide, utilisable sur le fil principal : une limite horaire peut-elle s’appliquer maintenant ? */
    public static boolean mayLimit(Context context) {
        return RemotePolicy.screenTime(context).inForce(System.currentTimeMillis());
    }

    /**
     * Raison de mise en pause de l’application (constantes de ScreenTimeRules), ou NONE.
     * Peut interroger les statistiques d’usage : à appeler de préférence hors du fil principal.
     */
    public static int reason(Context context, String packageName) {
        Check check = check(context, packageName);
        lastMinutes = check.minutes;
        return check.reason;
    }

    /**
     * Version 0.4.4 : résultat complet d’une vérification, pour le service d’accessibilité : raison d’arrêt,
     * minutes comptées (-1 : non mesurées) et, si l’application reste autorisée, prochain arrêt prévisible
     * aujourd’hui (null : aucun). Renvoyé d’un bloc pour qu’un autre appel simultané ne mélange pas les résultats.
     */
    static final class Check {
        final int reason, minutes;
        final ScreenTimeRules.Upcoming next;

        Check(int reason, int minutes, ScreenTimeRules.Upcoming next) {
            this.reason = reason; this.minutes = minutes; this.next = next;
        }
    }

    /**
     * Version 0.7.0 : le temps en plus accordé par le parent lève les plages horaires et les durées (pas la pause
     * immédiate ni les applications bloquées) ; la fin de ce temps est annoncée comme prochain arrêt.
     */
    static Check check(Context context, String packageName) {
        Check found = rulesCheck(context, packageName);
        if (found.reason != ScreenTimeRules.NONE && !ExtraTime.lifts(found.reason)) return found;
        if (found.reason == ScreenTimeRules.NONE && found.next == null) return found;
        long until = ExtraTime.activeUntil(context);
        if (until <= 0) return found;
        return new Check(ExtraTime.reason(found.reason, until), found.minutes,
                ExtraTime.next(found.reason, found.next, ExtraTime.activeId(context), until, System.currentTimeMillis()));
    }

    private static Check rulesCheck(Context context, String packageName) {
        if (packageName == null) return new Check(ScreenTimeRules.NONE, -1, null);
        if (RemotePolicy.isAppBlocked(context, packageName)) return new Check(ScreenTimeRules.LIST, -1, null);
        ScreenTimeRules rules = RemotePolicy.screenTime(context);
        long now = System.currentTimeMillis();
        if (!rules.inForce(now) || !limitable(context, packageName)) return new Check(ScreenTimeRules.NONE, -1, null);
        // Pause, plages horaires et jour à 0 minute : décidés sans mesurer le temps passé.
        int direct = rules.decide(packageName, now, false, 0, 0);
        if (direct != ScreenTimeRules.NONE) return new Check(direct, -1, null);
        if (!rules.needsUsage()) return new Check(direct, -1, rules.upcoming(packageName, now, false, 0, 0));
        synchronized (ScreenTime.class) {
            // Durées inconnues : seule la fin d’une plage horaire peut être annoncée.
            if (!refresh(context, rules, now)) return new Check(ScreenTimeRules.NONE, -1, rules.upcoming(packageName, now, false, 0, 0));
            boolean live = interactive(context);
            long total = total(context, rules, now, live), app = tally.app(packageName, now, live);
            int minutes = (int) Math.max(0, Math.min(1440, total / 60000L));
            int found = rules.decide(packageName, now, true, total, app);
            return new Check(found, minutes, found == ScreenTimeRules.NONE ? rules.upcoming(packageName, now, true, total, app) : null);
        }
    }

    /**
     * Version 0.4.1 : application au premier plan selon les statistiques d’usage d’Android (dernière ouverte et
     * pas encore quittée), ou null si l’écran est éteint, si l’accès d’usage manque ou si aucune limite n’est en
     * vigueur. Sert à la revérification périodique : une fenêtre système (volet latéral, bulle, panneau Samsung…)
     * peut avoir été vue en dernier alors que l’enfant regarde toujours la même application. Hors du fil principal.
     */
    static int lastMinutes() { return lastMinutes; }

    /**
     * Version 0.4.2 : le service d’accessibilité signale l’application qu’il voit affichée (null : aucune).
     * Appel rapide, sans attente du calcul en cours : utilisable sur le fil principal.
     */
    static void windowShown(String packageName) {
        synchronized (HINT) { hintPackage = packageName; hintSince = System.currentTimeMillis(); hintVersion++; }
    }

    private static void applyHint(UsageTally target, boolean force) {
        synchronized (HINT) {
            if (force || hintApplied != hintVersion) { target.hint(hintPackage, hintSince); hintApplied = hintVersion; }
        }
    }

    /** Vrai si le temps de cette application est compté dans la durée du jour (limitable et pas toujours autorisée). */
    static boolean counted(Context context, String packageName) {
        return packageName != null && limitable(context, packageName)
                && !RemotePolicy.screenTime(context).isAlwaysAllowed(packageName);
    }

    static String foregroundPackage(Context context) {
        ScreenTimeRules rules = RemotePolicy.screenTime(context);
        long now = System.currentTimeMillis();
        if (!rules.inForce(now) || !interactive(context)) return null;
        synchronized (ScreenTime.class) {
            return refresh(context, rules, now) && tally != null ? tally.current() : null;
        }
    }

    /**
     * Version 0.4.3 : application restée visible en fenêtre flottante (image dans l’image) selon les
     * événements d’usage d’Android (voir UsageTally), ou null. Mêmes conditions que foregroundPackage.
     * Hors du fil principal.
     */
    static String floatingPackage(Context context) {
        ScreenTimeRules rules = RemotePolicy.screenTime(context);
        long now = System.currentTimeMillis();
        if (!rules.inForce(now) || !interactive(context)) return null;
        synchronized (ScreenTime.class) {
            return refresh(context, rules, now) && tally != null ? tally.floating(now) : null;
        }
    }

    public static Status status(Context context) {
        long now = System.currentTimeMillis();
        ScreenTimeRules rules = RemotePolicy.screenTime(context);
        boolean configured = RemotePolicy.hasScreenTime(context), usage = ReportStore.hasUsageAccess(context);
        boolean accessibility = SyncClient.accessibilityEnabled(context), pause = rules.pauseActive(now);
        String state = !rules.inForce(now) ? "off" : !accessibility ? "inactive" : rules.needsUsage() && !usage ? "partial" : "active";
        int minutes = -1;
        // Sans règles horaires reçues, le fuseau du jour à compter est inconnu : aucune durée n’est calculée.
        if (configured && usage) {
            synchronized (ScreenTime.class) {
                if (refresh(context, rules, now)) {
                    minutes = (int) Math.max(0, Math.min(1440, total(context, rules, now, interactive(context)) / 60000L));
                }
            }
        }
        String deviceZone;
        try { deviceZone = ZoneId.systemDefault().getId(); } catch (RuntimeException unknown) { deviceZone = "UTC"; }
        return new Status(state, rules.dateKey(now), deviceZone, rules, configured, usage, accessibility, pause, now, minutes);
    }

    /**
     * Une application n’est limitée que si elle est lançable par l’enfant et n’est ni essentielle (téléphone,
     * réglages, accueil, urgence…), ni Boussole, ni l’horloge, ni un clavier. Tout doute laisse l’application libre.
     */
    static synchronized boolean limitable(Context context, String packageName) {
        if (packageName == null || packageName.equals(context.getPackageName()) || CLOCKS.contains(packageName)) return false;
        long elapsed = SystemClock.elapsedRealtime();
        if (launchable == null || elapsed - packagesAt > CACHE_MS) loadPackages(context, elapsed);
        // Application installée depuis le dernier relevé : nouvelle lecture, au plus une fois par minute.
        if (!launchable.contains(packageName) && elapsed - packagesAt > RELOAD_MS) loadPackages(context, elapsed);
        if (!launchable.contains(packageName) || keyboards.contains(packageName)) return false;
        Boolean protectedPackage = essential.get(packageName);
        if (protectedPackage == null) {
            protectedPackage = RemotePolicy.isProtectedPackage(context, packageName);
            essential.put(packageName, protectedPackage);
        }
        return !protectedPackage;
    }

    /** Vrai pour les fenêtres qui ne changent pas l’application réellement utilisée (clavier, volet de notifications). */
    static synchronized boolean isOverlayPackage(Context context, String packageName) {
        if ("com.android.systemui".equals(packageName)) return true;
        if (launchable == null) loadPackages(context, SystemClock.elapsedRealtime());
        return keyboards.contains(packageName);
    }

    private static void loadPackages(Context context, long elapsed) {
        Set<String> apps = new HashSet<>(), inputs = new HashSet<>();
        essential.clear();
        try {
            Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo info : context.getPackageManager().queryIntentActivities(launcher, 0)) {
                if (info.activityInfo != null && info.activityInfo.packageName != null) apps.add(info.activityInfo.packageName);
            }
            InputMethodManager input = context.getSystemService(InputMethodManager.class);
            if (input != null) for (InputMethodInfo method : input.getEnabledInputMethodList()) inputs.add(method.getPackageName());
            packagesAt = elapsed;
        } catch (RuntimeException unavailable) {
            // Liste indisponible : rien n’est limité pour l’instant ; nouvel essai dans une minute.
            apps.clear();
            packagesAt = elapsed - CACHE_MS + RELOAD_MS;
        }
        launchable = apps; keyboards = inputs;
    }

    static boolean interactive(Context context) {
        try {
            PowerManager power = context.getSystemService(PowerManager.class);
            return power != null && power.isInteractive();
        } catch (RuntimeException unavailable) { return false; }
    }

    private static long total(Context context, ScreenTimeRules rules, long now, boolean live) {
        return tally.total(name -> limitable(context, name) && !rules.isAlwaysAllowed(name), now, live);
    }

    /**
     * Met à jour le compteur du jour (minuit dans le fuseau des règles). Lecture incrémentale, avec une marge
     * de 1,5 s car Android publie les événements avec un léger retard ; relecture complète au changement de jour
     * ou de fuseau, si l’horloge recule, et toutes les dix minutes. Faux si la durée n’est pas mesurable.
     * Version 0.4.2 : chaque lecture incrémentale relit aussi la dernière minute (UsageFeed écarte les doublons),
     * car un événement publié en retard était jusqu’ici ignoré jusqu’à la relecture complète suivante ;
     * un événement en retard et antérieur au dernier compté provoque une relecture complète immédiate.
     */
    private static boolean refresh(Context context, ScreenTimeRules rules, long now) {
        if (!ReportStore.hasUsageAccess(context)) { tally = null; return false; }
        long elapsed = SystemClock.elapsedRealtime(), dayStart = rules.dayStart(now);
        boolean rebuild = tally == null || feed == null || tally.dayStart() != dayStart || !rules.timezone.equals(tallyZone)
                || now < lastWall || elapsed - lastRebuild > REBUILD_MS;
        if (!rebuild) applyHint(tally, false);
        if (!rebuild && elapsed - lastRefresh < MIN_REFRESH_MS) return true;
        long end = now - SETTLE_MS;
        if (!rebuild && end > cursor) {
            int read = read(context, tally, feed, Math.max(dayStart - LOOKBACK_MS, cursor - UsageFeed.OVERLAP_MS), end, true);
            if (read < 0) { tally = null; return false; }
            if (read == UsageFeed.LATE) rebuild = true;
            else cursor = end;
        }
        if (rebuild) {
            UsageTally target = new UsageTally(dayStart);
            UsageFeed fresh = new UsageFeed();
            applyHint(target, true); // Avant les événements : ceux qui suivent l’indication peuvent l’annuler.
            long begin = dayStart - LOOKBACK_MS;
            if (end > begin) {
                if (read(context, target, fresh, begin, end, false) < 0) { tally = null; return false; }
                cursor = end;
            }
            tally = target; feed = fresh; lastRebuild = elapsed;
        }
        tallyZone = rules.timezone; lastWall = now; lastRefresh = elapsed;
        return true;
    }

    /**
     * Lit les événements d’usage de [begin, end) dans le compteur. -1 : statistiques indisponibles ;
     * UsageFeed.LATE : événement en retard trouvé (lecture stricte), le compteur doit être reconstruit ; 0 sinon.
     */
    private static int read(Context context, UsageTally target, UsageFeed seen, long begin, long end, boolean strict) {
        try {
            UsageStatsManager manager = context.getSystemService(UsageStatsManager.class);
            UsageEvents events = manager == null ? null : manager.queryEvents(begin, end);
            // Android renvoie null tant que l’appareil n’a pas été déverrouillé depuis le démarrage.
            if (events == null) return -1;
            long keepFrom = end - UsageFeed.OVERLAP_MS;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                String name = event.getPackageName(), className = event.getClassName();
                int type = event.getEventType();
                long time = event.getTimeStamp();
                int found = seen.accept(name, className, type, time, keepFrom, strict);
                if (found == UsageFeed.LATE) return UsageFeed.LATE;
                if (found == UsageFeed.NEW) target.add(name, className, type, time);
            }
            seen.forget(keepFrom);
            return 0;
        } catch (RuntimeException unavailable) {
            return -1;
        }
    }

    /** « 45 min », « 2 h », « 1 h 30 ». */
    public static String span(int minutes) {
        if (minutes < 60) return minutes + " min";
        int hours = minutes / 60, rest = minutes % 60;
        return rest == 0 ? hours + " h" : hours + " h " + (rest < 10 ? "0" : "") + rest;
    }

    /** Minutes depuis minuit vers « 16:30 » (1440 donne « 24:00 »). */
    public static String clock(int minute) {
        return String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60);
    }

    /** Plages autorisées d’un jour (lundi = 0), ou « toute la journée » s’il n’y a pas de restriction horaire. */
    public static String ranges(ScreenTimeRules rules, int day) {
        int[][] ranges = rules.rangesOn(day);
        if (ranges.length == 0) return "toute la journée";
        StringBuilder text = new StringBuilder();
        for (int[] range : ranges) {
            if (text.length() > 0) text.append(", ");
            text.append(clock(range[0])).append("–").append(clock(range[1]));
        }
        return text.toString();
    }
}
