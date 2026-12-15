package fr.boussole.famille;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.time.ZoneId;
import java.util.Date;
import java.util.Locale;

/**
 * A straightforward explanation; no hidden overlay, credentials prompt, or settings interference.
 * Version 0.3.0 : la raison affichée (liste, pause, horaires, durée du jour, durée de l’application) est
 * recalculée à chaque affichage ; l’écran se ferme seul dès que la règle ne s’applique plus.
 * Version 0.7.0 : pour les plages horaires et les durées, l’enfant peut demander 15, 30 ou 60 minutes de plus.
 * La demande part à la synchronisation suivante ; tant que cet écran est affiché et qu’une demande attend,
 * la réponse est vérifiée régulièrement (synchronisation demandée au plus une fois par minute, pendant dix minutes ; trente minutes depuis la 0.7.3, même écran fermé).
 * Version 0.7.1 : l’écran ne se referme plus au moment exact où la limite est atteinte (raison transmise gardée
 * quinze secondes, revérifiée toutes les deux secondes) ; « Temps en plus accordé » s’affiche aussi quand l’écran
 * est rouvert ou relancé après la réception de l’accord (dix minutes au plus).
 */
public final class BlockedAppActivity extends Activity {
    private static final long REFRESH_MS = 10000;
    private android.window.OnBackInvokedCallback backCallback;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = this::poll, settle = this::settleCheck;
    private boolean visible, wasBlocked;
    private long lastSyncAsk, openedAt;
    private String shown;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        openedAt = SystemClock.elapsedRealtime();
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            backCallback = this::goHome;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }
    }
    @Override protected void onDestroy() {
        handler.removeCallbacks(poll);
        handler.removeCallbacks(settle);
        if (android.os.Build.VERSION.SDK_INT >= 33 && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        }
        super.onDestroy();
    }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); wasBlocked = false; shown = null;
        openedAt = SystemClock.elapsedRealtime(); }
    @Override protected void onResume() { super.onResume(); visible = true; showReason(); schedulePoll(); }
    @Override protected void onPause() { visible = false; handler.removeCallbacks(poll); handler.removeCallbacks(settle); super.onPause(); }

    /** 0.7.1 : revérification rapprochée pendant les premières secondes, tant que la raison transmise est gardée. */
    private void settleCheck() {
        if (!visible || isFinishing()) return;
        showReason();
    }

    /** Revérifie l’écran toutes les dix secondes tant qu’une demande de temps en plus attend une réponse. */
    private void schedulePoll() {
        handler.removeCallbacks(poll);
        if (visible && !isFinishing() && ExtraTime.pending(this) != null) handler.postDelayed(poll, REFRESH_MS);
    }

    private void poll() {
        if (!visible || isFinishing()) return;
        ExtraTime.Pending pending = ExtraTime.pending(this);
        long now = System.currentTimeMillis();
        if (pending != null && ExtraTime.askAnswer(pending.at, lastSyncAsk, now)) {
            lastSyncAsk = now;
            SyncJobService.requestNow(this);
        }
        showReason();
        schedulePoll();
    }

    private void showReason() {
        String packageName = getIntent().getStringExtra("blocked_package");
        int reason = ScreenTimeRules.NONE;
        try { reason = ScreenTime.reason(this, packageName); }
        catch (RuntimeException unavailable) { /* Dans le doute, rien n’est présenté comme bloqué. */ }
        long extraUntil = ExtraTime.activeUntil(this);
        long sinceOpen = SystemClock.elapsedRealtime() - openedAt;
        int computed = reason;
        reason = ExtraTime.settled(computed, getIntent().getIntExtra("blocked_reason", ScreenTimeRules.NONE), sinceOpen, extraUntil);
        handler.removeCallbacks(settle);
        if (reason != computed && visible) handler.postDelayed(settle, ExtraTime.SETTLE_CHECK_MS);
        String label = packageName;
        try {
            ApplicationInfo application = getPackageManager().getApplicationInfo(packageName, 0);
            label = getPackageManager().getApplicationLabel(application).toString();
        } catch (Exception unavailable) { /* Package name remains a useful honest fallback. */ }
        if (reason == ScreenTimeRules.NONE) {
            // 0.7.0 : le parent vient d’accorder du temps pendant que cet écran était affiché : on le dit à l’enfant.
            // 0.7.1 : aussi quand l’écran est rouvert après la réception de l’accord (dix minutes au plus).
            ExtraTime.Answer answer = ExtraTime.answer(this);
            boolean recent = answer != null && ExtraTime.recentGrant(answer.decision, answer.at, extraUntil, System.currentTimeMillis());
            if (extraUntil > 0 && (wasBlocked || recent)) { showGranted(packageName, label, extraUntil); return; }
            journal(packageName, CheckLog.SCREEN_CLOSED, reason);
            finish(); return;
        }
        if (!wasBlocked) journal(packageName, CheckLog.SCREEN_SHOWN, reason);
        wasBlocked = true;
        ScreenTimeRules rules = RemotePolicy.screenTime(this);
        long now = System.currentTimeMillis();
        String heading, body;
        switch (reason) {
            case ScreenTimeRules.PAUSE:
                heading = "Pause demandée par votre parent";
                body = "Les applications sont en pause jusqu’à " + until(rules.pauseUntil, now) + ". La pause se termine toute seule.";
                break;
            case ScreenTimeRules.SCHEDULE:
                heading = "En dehors des horaires prévus";
                body = label + " n’est pas disponible à cette heure.\nHoraires prévus aujourd’hui : "
                        + ScreenTime.ranges(rules, rules.dayIndex(now)) + zoneNote(rules) + ".";
                break;
            case ScreenTimeRules.DAILY:
                heading = "Temps d’écran du jour terminé";
                body = rules.dailyLimit(now) == 0 ? "Aucun temps d’écran n’est prévu aujourd’hui."
                        : "La durée prévue pour aujourd’hui (" + ScreenTime.span(rules.dailyLimit(now))
                        + ") est atteinte. Cette durée est estimée par Android.";
                break;
            case ScreenTimeRules.APP_LIMIT:
                heading = "Durée de cette application terminée";
                body = "La durée prévue aujourd’hui pour " + label + " (" + ScreenTime.span(Math.max(0, rules.appLimit(packageName)))
                        + ") est atteinte. Cette durée est estimée par Android.";
                break;
            default:
                heading = "Cette application est en pause";
                body = label + " est bloquée par une règle enregistrée dans Boussole.";
        }
        boolean canAsk = ExtraTime.lifts(reason) && RemotePolicy.supportsExtraTime(this) && SyncStore.shouldRun(this);
        ExtraTime.Pending pending = canAsk ? ExtraTime.pending(this) : null;
        ExtraTime.Answer answer = canAsk ? ExtraTime.answer(this) : null;
        boolean mayAsk = canAsk && ExtraTime.mayAsk(this);
        String state = heading + "|" + body + "|" + canAsk + "|" + (pending == null ? "" : pending.id) + "|" + mayAsk + "|"
                + (answer == null ? "" : answer.decision + answer.at);
        if (state.equals(shown)) return; // Rien n’a changé : l’écran n’est pas reconstruit.
        shown = state;

        int padding = padding();
        LinearLayout root = column(padding);
        TextView title = text(heading, 26, true);
        title.setPadding(0, padding, 0, padding / 2);
        root.addView(title);
        root.addView(text(body + "\n\nVous pouvez en parler avec votre parent. Le téléphone, les appels d’urgence "
                + "et les réglages restent disponibles.", 18, false));
        if (canAsk) addRequest(root, padding, reason, label, pending, answer, mayAsk, now);
        root.addView(button("Retourner à l’accueil du téléphone", this::goHome), buttonParams(padding));
        show(root);
    }

    /** 0.7.0 : demande de temps en plus, état de la demande et informations transmises au parent. */
    private void addRequest(LinearLayout root, int padding, int reason, String label, ExtraTime.Pending pending,
                            ExtraTime.Answer answer, boolean mayAsk, long now) {
        TextView heading = text("Temps en plus", 20, true);
        heading.setPadding(0, padding, 0, padding / 3);
        root.addView(heading);
        if (pending != null) {
            root.addView(text("Demande de " + ScreenTime.span(pending.minutes) + " envoyée à " + time(pending.at)
                    + ". En attente de la réponse de votre parent : elle arrive à la prochaine synchronisation, sans délai garanti.", 16, false));
            root.addView(button("Vérifier la réponse", () -> {
                lastSyncAsk = System.currentTimeMillis();
                SyncJobService.requestNow(this);
                Toast.makeText(this, "Vérification demandée. La réponse s’affichera ici.", Toast.LENGTH_SHORT).show();
            }), buttonParams(padding / 2));
        } else {
            if (answer != null && answer.refused() && now - answer.at < ExtraTime.EXPIRY_MS && answer.at <= now) {
                String again = mayAsk ? "" : " Nouvelle demande possible à " + time(answer.at + ExtraTime.RETRY_AFTER_REFUSAL_MS) + ".";
                root.addView(text("Votre parent a refusé la dernière demande à " + time(answer.at) + "." + again, 16, false));
            }
            if (mayAsk) {
                root.addView(text("Demander du temps en plus à votre parent :", 16, false));
                LinearLayout choices = new LinearLayout(this);
                choices.setOrientation(LinearLayout.HORIZONTAL);
                for (int minutes : ExtraTime.CHOICES) {
                    LinearLayout.LayoutParams weight = new LinearLayout.LayoutParams(0, -2, 1);
                    weight.setMarginEnd(padding / 4);
                    choices.addView(button(ScreenTime.span(minutes), () -> ask(minutes, reason, label)), weight);
                }
                root.addView(choices, buttonParams(padding / 2));
            }
        }
        TextView note = text("La demande transmet à votre parent la durée souhaitée, l’heure et le nom de l’application. "
                + "Votre parent l’accepte ou la refuse depuis son tableau de bord. Le temps accordé commence quand ce téléphone "
                + "reçoit la réponse ; la pause demandée par le parent et les applications bloquées restent bloquées.", 14, false);
        note.setPadding(0, padding / 2, 0, 0);
        root.addView(note);
    }

    private void ask(int minutes, int reason, String label) {
        try {
            ExtraTime.request(this, minutes, reason, label);
            lastSyncAsk = System.currentTimeMillis();
            SyncJobService.requestNow(this);
            Toast.makeText(this, "Demande envoyée à votre parent.", Toast.LENGTH_SHORT).show();
        } catch (RuntimeException refused) {
            Toast.makeText(this, refused.getMessage() == null ? "La demande n’a pas pu être envoyée." : refused.getMessage(), Toast.LENGTH_LONG).show();
        }
        shown = null;
        showReason();
        schedulePoll();
    }

    /** 0.7.0 : le temps en plus vient d’être reçu ; l’enfant peut rouvrir l’application. */
    private void showGranted(String packageName, String label, long extraUntil) {
        handler.removeCallbacks(poll);
        ExtraTime.Answer answer = ExtraTime.answer(this);
        String state = "granted|" + extraUntil;
        if (state.equals(shown)) return;
        shown = state;
        journal(packageName, CheckLog.SCREEN_GRANTED, ScreenTimeRules.NONE);
        int padding = padding();
        LinearLayout root = column(padding);
        TextView title = text("Temps en plus accordé", 26, true);
        title.setPadding(0, padding, 0, padding / 2);
        root.addView(title);
        String amount = answer != null && !answer.refused() && answer.minutes > 0 ? ScreenTime.span(answer.minutes) + " de plus" : "du temps en plus";
        root.addView(text("Votre parent a accordé " + amount + ", jusqu’à " + time(extraUntil) + ". Jusque-là, les horaires "
                + "et les durées ne mettent pas " + label + " en pause. Un avertissement est donné environ 10 minutes avant la fin.", 18, false));
        Intent launch = null;
        try { launch = packageName == null ? null : getPackageManager().getLaunchIntentForPackage(packageName); }
        catch (RuntimeException unavailable) { /* Seul le retour à l’accueil est proposé. */ }
        if (launch != null) {
            Intent open = launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            root.addView(button("Ouvrir " + label, () -> {
                try { startActivity(open); } catch (RuntimeException unavailable) { goHome(); return; }
                finish();
            }), buttonParams(padding));
        }
        root.addView(button("Retourner à l’accueil du téléphone", this::goHome), buttonParams(padding / 2));
        show(root);
    }

    private int padding() { return Math.round(28 * getResources().getDisplayMetrics().density); }

    private LinearLayout column(int padding) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(padding, padding * 2, padding, padding * 2);
        TextView brand = text("boussole.", 28, true);
        brand.setTextColor(Color.rgb(23, 99, 93));
        root.addView(brand);
        return root;
    }

    /** Défile si le texte et les boutons dépassent la hauteur de l’écran. */
    private void show(LinearLayout root) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(245, 247, 248));
        scroll.addView(root, new ScrollView.LayoutParams(-1, -2));
        setContentView(scroll);
    }

    private Button button(String value, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(value);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private static LinearLayout.LayoutParams buttonParams(int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = top;
        return params;
    }

    private static String time(long at) {
        return DateFormat.getTimeInstance(DateFormat.SHORT, Locale.FRANCE).format(new Date(at));
    }

    /** Heure de fin de pause, à l’heure de cet appareil ; avec la date si elle n’est pas proche. */
    private static String until(long pauseUntil, long now) {
        DateFormat format = pauseUntil - now > 20 * 3600000L
                ? DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.FRANCE)
                : DateFormat.getTimeInstance(DateFormat.SHORT, Locale.FRANCE);
        return format.format(new Date(pauseUntil));
    }

    /** Les horaires sont exprimés dans le fuseau choisi par le parent ; il est précisé s’il diffère de l’appareil. */
    private static String zoneNote(ScreenTimeRules rules) {
        try { if (rules.zone.equals(ZoneId.systemDefault())) return ""; }
        catch (RuntimeException unknown) { /* Fuseau de l’appareil illisible : la précision reste utile. */ }
        return " (heure de " + rules.timezone + ")";
    }

    private TextView text(String value, int size, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(Color.rgb(29, 51, 57));
        text.setTextSize(size);
        if (bold) text.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return text;
    }

    // Android 10–12 fallback; newer Android uses the platform callback registered above.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() { goHome(); }

    /** 0.7.2 : ce qu’a fait l’écran de pause, inscrit dans « Dernières vérifications » (sur le Samsung seulement). */
    private void journal(String packageName, String event, int reason) {
        try {
            SharedPreferences checks = getSharedPreferences(AppBlockAccessibilityService.CHECKS, MODE_PRIVATE);
            String line = CheckLog.screen(System.currentTimeMillis(), packageName, event, ScreenTime.lastMinutes(), reason);
            checks.edit().putString(AppBlockAccessibilityService.CHECK_LINES,
                    CheckLog.push(checks.getString(AppBlockAccessibilityService.CHECK_LINES, ""), line)).apply();
        } catch (RuntimeException unavailable) { /* Journal indisponible : sans effet sur l’écran. */ }
    }

    private void goHome() {
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (RuntimeException unavailable) { /* Finishing still returns control to Android. */ }
        finish();
    }
}
