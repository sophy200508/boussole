package fr.boussole.famille;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Toast;

import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Visible, revocable app-opening control. Observes package names, never screen contents.
 * Version 0.3.0 : applique aussi les limites horaires (pause, plages, durée du jour, durée par application).
 * Le service ne reçoit que les changements de fenêtre ; il revérifie l’application affichée toutes les
 * trente secondes environ, écran allumé, pour constater qu’une durée ou une plage vient de se terminer.
 * Version 0.4.1 : cette revérification demande à Android (statistiques d’usage) quelle application est
 * réellement ouverte, au lieu de se fier à la dernière fenêtre vue, qui peut être une fenêtre système ;
 * un calcul interrompu ou bloqué ne peut plus empêcher les vérifications suivantes.
 * Version 0.4.2 : pendant une vidéo, Android peut ne pas avoir publié l’ouverture de l’application ; la
 * revérification examinait alors une autre application et le temps en cours n’était pas compté. Le service
 * signale désormais l’application qu’il voit affichée (ScreenTime.windowShown), la revérification l’examine
 * quand Android déclare ouverte une application non comptée ou aucune, ne s’exécute pas écran verrouillé,
 * et chaque vérification est inscrite dans un journal local affiché dans la page « Temps d’écran ».
 * Version 0.4.3 : une application bloquée peut continuer en fenêtre flottante (image dans l’image) au-dessus
 * de l’accueil. La revérification examine aussi cette fenêtre (déduite des événements d’usage, UsageTally) :
 * si l’application doit être arrêtée, la lecture est mise en pause par la commande multimédia « pause »
 * (comme un bouton de casque) et l’enfant en est informé ; si un son reprend ensuite alors que la fenêtre est
 * toujours là (tentative de relecture), l’application est ramenée en plein écran puis arrêtée comme à
 * l’ouverture, ce qui ferme la fenêtre flottante. Lors d’un arrêt, une lecture en cours est mise en pause avant
 * le retour à l’accueil pour que la vidéo ne reparte pas en fenêtre flottante. Aucune nouvelle autorisation,
 * aucune lecture de l’écran : le service sait seulement si un son est en cours sur l’appareil, sans savoir lequel.
 * Version 0.4.4 : chaque vérification calcule aussi le prochain arrêt prévisible de l’application (fin de plage,
 * durée du jour, durée de l’application, minuit). S’il est dans dix minutes ou moins, l’enfant est prévenu une
 * fois (notification et message à l’écran), et la ligne « avertissement » est inscrite au journal.
 * Version 0.7.2 : l’écran de pause est ouvert directement par-dessus l’application arrêtée, sans passer d’abord par
 * l’accueil : après un retour à l’accueil, Android peut retarder ou refuser l’ouverture d’un écran par une application
 * en arrière-plan, et l’enfant se retrouvait sur l’accueil sans explication (essai du 7 déc. 2026). Le retour à
 * l’accueil ne sert plus que si l’écran ne peut pas s’ouvrir. Une application revenue au premier plan moins de
 * 1,5 s après son arrêt n’est plus laissée ouverte : elle est revérifiée juste après ce délai.
 */
public final class AppBlockAccessibilityService extends AccessibilityService {
    private static final long RECHECK_MS = 30000, DEBOUNCE_MS = 1500, STUCK_MS = 120000;
    /** Délais laissés à l’application pour suspendre sa lecture, revenir en plein écran ; attente après un changement de son. */
    private static final long PAUSE_SETTLE_MS = 300, EXPAND_MS = 900, REPLAY_MS = 500;
    /** Journal local des dernières vérifications (CheckLog), lu par MainActivity. Jamais transmis. */
    static final String CHECKS = "boussole_checks", CHECK_LINES = "lines";
    /** Version 0.4.4 : avertissements déjà donnés aujourd’hui (TimeWarning), canal et numéro de leur notification. */
    private static final String WARNED = "warned", WARNING_CHANNEL = "boussole_time_warning";
    private static final int WARNING_ID = 41006;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService worker;
    private String lastPackage = "";
    private long lastBlockAt;
    /** 0.7.2 : application arrêtée revenue pendant le délai anti-répétition, revérifiée ensuite. Fil principal. */
    private String retryPackage;
    /** 0.7.3 : dernière synchronisation demandée pour aller chercher une réponse du parent. */
    private long lastAnswerAsk;
    private final Runnable retry = this::retryBlocked;
    /** Dernière application affichée, connue par son seul nom de paquet. Fil principal uniquement. */
    private String foreground;
    /** Change à chaque nouvelle application affichée : un calcul devenu périmé n’arrête rien. Fil principal. */
    private int generation;
    /** Numéro du calcul en cours ; un résultat tardif d’un calcul abandonné est ignoré. Fil principal. */
    private int run;
    private boolean checking, checkAgain;
    private long checkingSince;
    /** Application bloquée trouvée en fenêtre flottante et déjà mise en pause ; une relecture la ferme. Fil principal. */
    private String pausedFloating;
    private boolean listening;
    private final Runnable replay = () -> {
        if (pausedFloating == null || !playing() || !screenOn() || locked()) return;
        if (checking) checkAgain = true; else start(foreground, true);
    };
    /** Un son démarre ou s’arrête sur l’appareil : relecture possible d’une fenêtre flottante mise en pause. */
    private final AudioManager.AudioPlaybackCallback playback = new AudioManager.AudioPlaybackCallback() {
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            if (pausedFloating == null) return;
            main.removeCallbacks(replay);
            main.postDelayed(replay, REPLAY_MS);
        }
    };
    private final Runnable recheck = new Runnable() {
        @Override public void run() {
            main.postDelayed(this, RECHECK_MS);
            askAnswer();
            if (screenOn() && !locked()) start(foreground, true);
        }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        if (worker == null) worker = Executors.newSingleThreadExecutor();
        main.removeCallbacks(recheck);
        main.postDelayed(recheck, RECHECK_MS);
        if (!listening) {
            try {
                AudioManager audio = getSystemService(AudioManager.class);
                if (audio != null) { audio.registerAudioPlaybackCallback(playback, main); listening = true; }
            } catch (RuntimeException unavailable) { /* La revérification des trente secondes reste active. */ }
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null) return;
        String packageName = event.getPackageName().toString();
        if (RemotePolicy.isAppBlocked(this, packageName)) { block(packageName, ScreenTimeRules.LIST); return; }
        if (packageName.equals(getPackageName())) { show(null); generation++; return; }
        if (!ScreenTime.mayLimit(this)) { show(packageName); generation++; return; }
        // Le clavier et le volet de notifications s’affichent par-dessus l’application sans la remplacer.
        if (ScreenTime.isOverlayPackage(this, packageName)) return;
        show(packageName);
        generation++;
        start(packageName, false);
    }

    /** Nouvelle application affichée (null : aucune à limiter), signalée aussi au comptage du temps. */
    private void show(String packageName) {
        if (packageName == null ? foreground == null : packageName.equals(foreground)) return;
        foreground = packageName;
        ScreenTime.windowShown(packageName);
    }

    /**
     * Le calcul des durées interroge Android : il est fait hors du fil principal.
     * periodic : revérification des trente secondes ; l’application examinée est alors celle qu’Android
     * déclare ouverte si son temps est compté, et à défaut (accès d’usage absent, aucune ouverture connue,
     * application non comptée comme l’écran d’accueil) la dernière fenêtre vue. Version 0.4.3 : la
     * revérification examine aussi l’application restée en fenêtre flottante, s’il y en a une.
     */
    private void start(final String shown, final boolean periodic) {
        if ((!periodic && shown == null) || worker == null || !ScreenTime.mayLimit(this)) return;
        long now = SystemClock.elapsedRealtime();
        if (checking) {
            if (now - checkingSince < STUCK_MS) return;
            // Calcul sans réponse depuis deux minutes : le fil de calcul est remplacé.
            worker.shutdownNow();
            worker = Executors.newSingleThreadExecutor();
        }
        final int id = ++run, started = generation;
        checking = true;
        checkingSince = now;
        try {
            worker.execute(() -> {
                String target = shown, actual = null, floating = null;
                int found = ScreenTimeRules.NONE, minutes = -1, floatFound = ScreenTimeRules.NONE, floatMinutes = -1;
                ScreenTimeRules.Upcoming next = null, floatNext = null;
                try {
                    if (periodic) {
                        actual = ScreenTime.foregroundPackage(this);
                        if (actual != null && (shown == null || ScreenTime.counted(this, actual))) target = actual;
                    }
                    if (target != null) {
                        ScreenTime.Check check = ScreenTime.check(this, target);
                        found = check.reason; minutes = check.minutes; next = check.next;
                    }
                    if (periodic && found == ScreenTimeRules.NONE) {
                        floating = ScreenTime.floatingPackage(this);
                        if (floating != null && !floating.equals(target)) {
                            ScreenTime.Check check = ScreenTime.check(this, floating);
                            floatFound = check.reason; floatMinutes = check.minutes; floatNext = check.next;
                        }
                    }
                } catch (RuntimeException unavailable) {
                    found = ScreenTimeRules.NONE; // Dans le doute, l’application reste disponible.
                    floatFound = ScreenTimeRules.NONE;
                    next = null; floatNext = null;
                } finally {
                    // Toujours rendre la main, même après une erreur inattendue, pour ne pas bloquer la suite.
                    final String checked = target, declared = actual, floated = floating;
                    final int reason = found, counted = minutes, floatReason = floatFound, floatCounted = floatMinutes;
                    final ScreenTimeRules.Upcoming soon = next, floatSoon = floatNext;
                    main.post(() -> {
                        boolean current = id == run && started == generation;
                        finish(id, started, checked, reason, periodic, declared, counted);
                        if (current && reason == ScreenTimeRules.NONE) warn(checked, soon);
                        if (current && periodic && reason == ScreenTimeRules.NONE) {
                            floating(floated, floatReason, floatCounted);
                            if (floatReason == ScreenTimeRules.NONE) warn(floated, floatSoon);
                        }
                        if (checkAgain && !checking) { checkAgain = false; start(foreground, true); }
                    });
                }
            });
        } catch (RejectedExecutionException stopped) {
            checking = false;
        }
    }

    private void finish(int id, int started, String checked, int reason, boolean periodic, String declared, int minutes) {
        if (id != run) return;
        checking = false;
        if (started == generation) {
            remember(periodic, checked, declared, minutes, reason);
            if (checked != null && reason != ScreenTimeRules.NONE) block(checked, reason);
        } else {
            start(foreground, false); // Une autre application a été ouverte pendant le calcul.
        }
    }

    /**
     * Version 0.4.3 : application bloquée restée en fenêtre flottante. Première constatation : la lecture en
     * cours est mise en pause et l’enfant est prévenu. Ensuite, si un son reprend alors que la fenêtre est
     * toujours là (tentative de relecture), l’application est fermée : ramenée en plein écran, puis arrêtée.
     */
    private void floating(String packageName, int reason, int minutes) {
        if (packageName == null || reason == ScreenTimeRules.NONE) { pausedFloating = null; return; }
        boolean playing = playing();
        if (!packageName.equals(pausedFloating)) {
            pausedFloating = packageName;
            if (playing) pausePlayback();
            rememberFloating(packageName, playing ? CheckLog.FLOAT_PAUSED : CheckLog.FLOAT_IDLE, minutes, reason);
            Toast.makeText(this, "Boussole : " + label(packageName) + " est en pause (limite fixée par le parent). "
                    + "La lecture en petite fenêtre est arrêtée ; si elle est relancée, la fenêtre sera fermée.", Toast.LENGTH_LONG).show();
        } else if (playing) {
            rememberFloating(packageName, CheckLog.FLOAT_CLOSED, minutes, reason);
            pausedFloating = null;
            closeFloating(packageName, reason);
        }
    }

    /** Fermeture indirecte : Android ne permet pas de fermer la fenêtre d’une autre application. */
    private void closeFloating(String packageName, int reason) {
        pausePlayback();
        main.postDelayed(() -> {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage(packageName);
                if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (RuntimeException unavailable) { /* L’arrêt ci-dessous a lieu quand même. */ }
            main.postDelayed(() -> { lastPackage = ""; block(packageName, reason); }, EXPAND_MS);
        }, PAUSE_SETTLE_MS);
    }

    private void block(String packageName, int reason) {
        long now = SystemClock.elapsedRealtime();
        if (packageName.equals(lastPackage) && now - lastBlockAt < DEBOUNCE_MS) {
            // 0.7.2 : revenue aussitôt (relancée, ou ramenée par Android) : revérifiée dès la fin du délai.
            retryPackage = packageName;
            main.removeCallbacks(retry);
            main.postDelayed(retry, DEBOUNCE_MS - (now - lastBlockAt) + 100);
            return;
        }
        lastPackage = packageName;
        lastBlockAt = now;
        show(null);
        // Version 0.4.3 : une vidéo en cours partirait en fenêtre flottante au retour à l’accueil ; elle est d’abord mise en pause.
        if (playing()) {
            pausePlayback();
            main.postDelayed(() -> leave(packageName, reason), PAUSE_SETTLE_MS);
        } else {
            leave(packageName, reason);
        }
    }

    private void leave(String packageName, int reason) {
        // 0.7.2 : l’écran de pause s’ouvre directement par-dessus l’application ; « Retour » y mène à l’accueil.
        try {
            startActivity(new Intent(this, BlockedAppActivity.class)
                    .putExtra("blocked_package", packageName).putExtra("blocked_reason", reason)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (RuntimeException unavailable) {
            performGlobalAction(GLOBAL_ACTION_HOME);
            Toast.makeText(this, reason == ScreenTimeRules.LIST
                    ? "Boussole : cette application est bloquée par une règle parentale."
                    : "Boussole : cette application est en pause (limite horaire fixée par le parent).", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 0.7.3 : une demande de temps en plus attend la réponse du parent : synchronisation demandée une fois par
     * minute pendant trente minutes, même si l’écran de pause a été fermé. Android peut la retarder un peu.
     */
    private void askAnswer() {
        try {
            ExtraTime.Pending pending = ExtraTime.pending(this);
            long now = System.currentTimeMillis();
            if (pending == null || !ExtraTime.askAnswer(pending.at, lastAnswerAsk, now)) return;
            lastAnswerAsk = now;
            SyncJobService.requestNow(this);
        } catch (RuntimeException unavailable) { /* La synchronisation périodique transmettra la réponse. */ }
    }

    /** 0.7.2 : l’application arrêtée est toujours au premier plan après le délai anti-répétition : nouvelle vérification. */
    private void retryBlocked() {
        String packageName = retryPackage;
        retryPackage = null;
        if (packageName == null || !packageName.equals(foreground) || !screenOn() || locked()) return;
        rememberScreen(packageName, CheckLog.SCREEN_RETRY);
        if (checking) checkAgain = true; else start(packageName, false);
    }

    /** 0.7.2 : ligne « nouvel arrêt » du journal local. */
    private void rememberScreen(String packageName, String event) {
        try {
            SharedPreferences checks = getSharedPreferences(CHECKS, MODE_PRIVATE);
            String line = CheckLog.screen(System.currentTimeMillis(), packageName, event, -1, ScreenTimeRules.NONE);
            checks.edit().putString(CHECK_LINES, CheckLog.push(checks.getString(CHECK_LINES, ""), line)).apply();
        } catch (RuntimeException unavailable) { /* Journal indisponible : sans effet sur l’arrêt. */ }
    }

    /** Inscrit la vérification dans le journal local (six dernières), affiché dans la page « Temps d’écran ». */
    private void remember(boolean periodic, String checked, String declared, int minutes, int reason) {
        try {
            SharedPreferences checks = getSharedPreferences(CHECKS, MODE_PRIVATE);
            String line = CheckLog.record(periodic, System.currentTimeMillis(), checked, declared, minutes, reason);
            checks.edit().putString(CHECK_LINES, CheckLog.push(checks.getString(CHECK_LINES, ""), line)).apply();
        } catch (RuntimeException unavailable) {
            // Journal indisponible : la vérification elle-même n’est pas affectée.
        }
    }

    private void rememberFloating(String packageName, String action, int minutes, int reason) {
        try {
            SharedPreferences checks = getSharedPreferences(CHECKS, MODE_PRIVATE);
            String line = CheckLog.floating(System.currentTimeMillis(), packageName, action, minutes, reason);
            checks.edit().putString(CHECK_LINES, CheckLog.push(checks.getString(CHECK_LINES, ""), line)).apply();
        } catch (RuntimeException unavailable) {
            // Journal indisponible : la mise en pause n’est pas affectée.
        }
    }

    /**
     * Version 0.4.4 : prévient l’enfant quand l’application vérifiée sera mise en pause dans dix minutes ou moins
     * (TimeWarning), une seule fois par arrêt prévu et par jour : notification « Boussole · plus que N min » si les
     * notifications sont autorisées, et message à l’écran dans tous les cas (visible pendant une vidéo plein écran).
     */
    private void warn(String packageName, ScreenTimeRules.Upcoming next) {
        if (packageName == null || !TimeWarning.due(next)) return;
        try {
            ScreenTimeRules rules = RemotePolicy.screenTime(this);
            String date = rules.dateKey(System.currentTimeMillis());
            SharedPreferences checks = getSharedPreferences(CHECKS, MODE_PRIVATE);
            String key = TimeWarning.key(date, next), stored = checks.getString(WARNED, "");
            if (TimeWarning.already(stored, key)) return;
            checks.edit().putString(WARNED, TimeWarning.remember(stored, key, date)).apply();
            String text = TimeWarning.text(next, label(packageName), ZoneId.systemDefault());
            boolean notified = notifyWarning(TimeWarning.title(next), text, next.millis);
            Toast.makeText(this, "Boussole : " + text, Toast.LENGTH_LONG).show();
            String line = CheckLog.warning(System.currentTimeMillis(), packageName,
                    notified ? CheckLog.NOTICE_FULL : CheckLog.NOTICE_TOAST, TimeWarning.minutes(next.millis), next.reason);
            checks.edit().putString(CHECK_LINES, CheckLog.push(checks.getString(CHECK_LINES, ""), line)).apply();
        } catch (RuntimeException unavailable) {
            // Avertissement impossible : l’arrêt lui-même n’est pas affecté.
        }
    }

    /** Notification d’avertissement, retirée d’elle-même à l’heure prévue de l’arrêt. Faux si non autorisée. */
    private boolean notifyWarning(String title, String text, long millis) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false;
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager == null || !manager.areNotificationsEnabled()) return false;
            NotificationChannel channel = new NotificationChannel(WARNING_CHANNEL, "Avertissement avant la fin du temps d’écran",
                    NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Prévient environ dix minutes avant qu’une limite fixée par le parent mette une application en pause.");
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
            NotificationChannel created = manager.getNotificationChannel(WARNING_CHANNEL);
            if (created == null || created.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
            PendingIntent open = PendingIntent.getActivity(this, WARNING_ID,
                    new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification notification = new Notification.Builder(this, WARNING_CHANNEL).setSmallIcon(R.drawable.ic_boussole)
                    .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
                    .setTimeoutAfter(Math.max(60000L, millis)).build();
            manager.notify(WARNING_ID, notification);
            return true;
        } catch (RuntimeException denied) {
            return false;
        }
    }

    /** Vrai si un son est en cours sur l’appareil (sans savoir quelle application le produit). */
    private boolean playing() {
        try {
            AudioManager audio = getSystemService(AudioManager.class);
            return audio != null && audio.isMusicActive();
        } catch (RuntimeException unavailable) { return false; }
    }

    /** Commande multimédia « pause », comme le bouton d’un casque : reçue par le lecteur actif. */
    private void pausePlayback() {
        try {
            AudioManager audio = getSystemService(AudioManager.class);
            if (audio == null) return;
            long time = SystemClock.uptimeMillis();
            audio.dispatchMediaKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
            audio.dispatchMediaKeyEvent(new KeyEvent(time, time, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        } catch (RuntimeException unavailable) { /* L’arrêt de l’application reste possible. */ }
    }

    private String label(String packageName) {
        try {
            ApplicationInfo application = getPackageManager().getApplicationInfo(packageName, 0);
            return getPackageManager().getApplicationLabel(application).toString();
        } catch (Exception unavailable) { return packageName; }
    }

    private boolean locked() {
        try {
            KeyguardManager keyguard = getSystemService(KeyguardManager.class);
            return keyguard != null && keyguard.isKeyguardLocked();
        } catch (RuntimeException unavailable) { return false; }
    }

    private boolean screenOn() {
        try {
            PowerManager power = getSystemService(PowerManager.class);
            return power != null && power.isInteractive();
        } catch (RuntimeException unavailable) { return false; }
    }

    @Override public void onInterrupt() { }

    @Override public boolean onUnbind(Intent intent) { stop(); return super.onUnbind(intent); }

    @Override public void onDestroy() { stop(); super.onDestroy(); }

    private void stop() {
        main.removeCallbacksAndMessages(null);
        if (worker != null) { worker.shutdownNow(); worker = null; }
        if (listening) {
            try {
                AudioManager audio = getSystemService(AudioManager.class);
                if (audio != null) audio.unregisterAudioPlaybackCallback(playback);
            } catch (RuntimeException unavailable) { /* Service arrêté de toute façon. */ }
            listening = false;
        }
        show(null); checking = false; checkAgain = false; pausedFloating = null; run++;
    }
}
