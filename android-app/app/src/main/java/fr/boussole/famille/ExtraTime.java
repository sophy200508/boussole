package fr.boussole.famille;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Version 0.7.0 : temps en plus. Depuis l’écran de pause (plages horaires, durée du jour, durée d’une application),
 * l’enfant peut demander 15, 30 ou 60 minutes ; la demande part au parent à la synchronisation suivante, et la
 * réponse du parent revient dans les règles (format v4, champ extraTime). Un accord ouvre une fenêtre qui commence
 * à la réception sur cet appareil : pendant cette fenêtre, les plages horaires et les durées ne mettent plus en
 * pause. La pause immédiate du parent et les applications bloquées restent bloquées.
 * Rien n’est caché : la demande transmet seulement la durée, la raison, le nom de l’application et l’heure.
 * Les méthodes statiques sans Context sont pures et testées sur la JVM.
 * Version 0.7.3 : après une demande, la réponse est vérifiée une fois par minute pendant trente minutes, même si
 * l’écran de pause a été fermé (essai du 7 déc. 2026 : l’accord n’arrivait qu’après « Vérifier la réponse »).
 */
final class ExtraTime {
    static final int MIN_MINUTES = 5, MAX_MINUTES = 240;
    /** Durées proposées à l’enfant sur l’écran de pause. */
    static final int[] CHOICES = {15, 30, 60};
    /** Une demande, ou un accord, plus vieux que trois heures n’a plus d’effet (même délai que le tableau de bord). */
    static final long EXPIRY_MS = 3 * 3600000L, FUTURE_MS = 10 * 60000L;
    /** 0.7.3 : vérification de la réponse après une demande. */
    static final long ANSWER_EVERY_MS = 60000L, ANSWER_DURING_MS = 30 * 60000L;
    /** Après un refus, nouvelle demande possible au bout de quinze minutes. */
    static final long RETRY_AFTER_REFUSAL_MS = 15 * 60000L;
    static final long MAX_TIME = 4102444800000L;
    static final String TAG = "extra-", NO_GRANT = "null";
    private static final Pattern UUID_PATTERN = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Clé de la réponse reçue dans les règles (écrite par RemotePolicy, effacée avec elles). */
    static final String POLICY_KEY = "extra_time";
    private static final String APPLIED = "extra_applied", START = "extra_start", UNTIL = "extra_until", ACTIVE_ID = "extra_active";
    private static final String REQ_ID = "extra_request_id", REQ_MINUTES = "extra_request_minutes", REQ_REASON = "extra_request_reason",
            REQ_LABEL = "extra_request_label", REQ_AT = "extra_request_at";
    private static final String ANS_DECISION = "extra_answer", ANS_MINUTES = "extra_answer_minutes", ANS_AT = "extra_answer_at",
            ANS_REQUEST = "extra_answer_request";

    private ExtraTime() { }

    // ---- Partie pure (JVM) ----

    /** Réponse du parent, telle qu’envoyée par le site. */
    static final class Grant {
        final String id, decision, requestId;
        final int minutes;
        final long decidedAt;

        private Grant(String id, String decision, int minutes, String requestId, long decidedAt) {
            this.id = id; this.decision = decision; this.minutes = minutes; this.requestId = requestId; this.decidedAt = decidedAt;
        }

        boolean granted() { return "granted".equals(decision); }

        /** Forme canonique (ordre des champs fixe), pour le condensé des règles et le stockage. */
        String canonical() {
            return "{\"id\":\"" + id + "\",\"decision\":\"" + decision + "\",\"minutes\":" + minutes + ",\"requestId\":"
                    + (requestId == null ? "null" : "\"" + requestId + "\"") + ",\"decidedAt\":" + decidedAt + "}";
        }
    }

    /**
     * Valide le champ extraTime des règles v4 : null, ou un objet de cinq champs exactement. Accord : 5 à 240 minutes ;
     * refus : 0 minute et identifiant de demande obligatoire. Toute autre forme rend les règles invalides.
     */
    static Grant grant(Object raw) {
        if (raw == null) throw invalid();
        if (raw == JSONObject.NULL) return null;
        if (!(raw instanceof JSONObject)) throw invalid();
        JSONObject value = (JSONObject) raw;
        if (value.length() != 5) throw invalid();
        try {
            String id = uuid(value.get("id"));
            Object decision = value.get("decision"), rawRequest = value.get("requestId");
            if (!"granted".equals(decision) && !"refused".equals(decision)) throw invalid();
            int minutes = (int) whole(value.get("minutes"), 0, MAX_MINUTES);
            String requestId = rawRequest == JSONObject.NULL ? null : uuid(rawRequest);
            long decidedAt = whole(value.get("decidedAt"), 0, MAX_TIME);
            if ("granted".equals(decision) ? minutes < MIN_MINUTES : minutes != 0 || requestId == null) throw invalid();
            return new Grant(id, (String) decision, minutes, requestId, decidedAt);
        } catch (JSONException missing) { throw invalid(); }
    }

    /** Forme canonique du champ extraTime (« null » s’il n’y a aucune réponse). */
    static String canonical(Object raw) {
        Grant value = grant(raw);
        return value == null ? NO_GRANT : value.canonical();
    }

    /** Relit une forme canonique stockée ; null si absente ou illisible. */
    static Grant stored(String canonical) {
        if (canonical == null || NO_GRANT.equals(canonical) || canonical.length() > 400) return null;
        try { return grant(new JSONObject(canonical)); }
        catch (RuntimeException | JSONException unreadable) { return null; }
    }

    /** Vrai si la décision du parent date de moins de trois heures, selon l’horloge du serveur (inconnue : non). */
    static boolean fresh(Grant value, long serverTime) {
        return value != null && serverTime > 0 && serverTime - value.decidedAt <= EXPIRY_MS && value.decidedAt - serverTime <= FUTURE_MS;
    }

    /**
     * Fin de la fenêtre de temps en plus si elle est en cours, 0 sinon. Une heure de l’appareil antérieure au début
     * (horloge reculée) ou une fenêtre plus longue que 240 minutes ne donne aucun temps.
     */
    static long until(long start, long until, long now) {
        return start > 0 && now >= start && now < until && until - start <= MAX_MINUTES * 60000L ? until : 0;
    }

    /** Raisons levées par le temps en plus : plages horaires, durée du jour, durée d’une application. */
    static boolean lifts(int reason) {
        return reason == ScreenTimeRules.SCHEDULE || reason == ScreenTimeRules.DAILY || reason == ScreenTimeRules.APP_LIMIT;
    }

    /** Raison de la demande, au format du site. */
    static String reasonCode(int reason) {
        switch (reason) {
            case ScreenTimeRules.SCHEDULE: return "schedule";
            case ScreenTimeRules.DAILY: return "daily";
            case ScreenTimeRules.APP_LIMIT: return "app";
            default: return null;
        }
    }

    /** Raison finale : pendant le temps en plus (until > 0), plages et durées ne mettent plus en pause. */
    static int reason(int found, long until) {
        return until > 0 && lifts(found) ? ScreenTimeRules.NONE : found;
    }

    /**
     * Prochain arrêt annoncé pendant le temps en plus : la fin de ce temps si une limite reprend alors (déjà atteinte,
     * ou prévue avant cette fin) ; sinon l’arrêt normal. tag « extra-<id> » : un seul avertissement par accord.
     */
    static ScreenTimeRules.Upcoming next(int found, ScreenTimeRules.Upcoming normal, String id, long until, long now) {
        if (until <= 0) return normal;
        if (lifts(found)) return new ScreenTimeRules.Upcoming(found, until, now, TAG + id);
        if (found == ScreenTimeRules.NONE && normal != null && normal.at < until) {
            return new ScreenTimeRules.Upcoming(normal.reason, until, now, TAG + id);
        }
        return normal;
    }

    /** Vrai si l’avertissement concerne la fin d’un temps en plus. */
    static boolean isEnding(ScreenTimeRules.Upcoming next) {
        return next != null && next.tag != null && next.tag.startsWith(TAG);
    }

    /**
     * 0.7.1 : juste après son ouverture, l’écran de pause garde pendant ce délai la raison transmise par le service
     * d’accessibilité, revérifiée toutes les deux secondes : Android publie la fin d’utilisation de l’application
     * quittée avec un peu de retard, et le total du jour peut repasser un instant sous la limite.
     */
    static final long SETTLE_MS = 15000L, SETTLE_CHECK_MS = 2000L;
    /** 0.7.1 : un accord reçu depuis moins de dix minutes est annoncé sur l’écran de pause, même rouvert entre-temps. */
    static final long GRANT_NOTICE_MS = 10 * 60000L;

    /**
     * Raison affichée par l’écran de pause : found est la raison recalculée, opened celle transmise à l’ouverture,
     * sinceOpen le temps écoulé depuis l’ouverture, extraUntil la fin d’un temps en plus en cours (0 : aucun).
     * Pendant les premières secondes, une durée ou une plage horaire qui semble levée reste affichée, sauf temps en plus.
     */
    static int settled(int found, int opened, long sinceOpen, long extraUntil) {
        return found == ScreenTimeRules.NONE && lifts(opened) && extraUntil <= 0 && sinceOpen >= 0 && sinceOpen < SETTLE_MS
                ? opened : found;
    }

    /** Vrai si un accord du parent, reçu récemment sur cet appareil, a ouvert le temps en plus en cours. */
    static boolean recentGrant(String decision, long answeredAt, long extraUntil, long now) {
        return "granted".equals(decision) && extraUntil > 0 && answeredAt > 0 && answeredAt <= now && now - answeredAt < GRANT_NOTICE_MS;
    }

    /** Titre et texte de la notification envoyée à la réception d’un accord. */
    static String grantedTitle(int minutes) {
        return "Temps en plus accordé : " + minutes + " min";
    }

    static String grantedText(long extraUntil, ZoneId zone) {
        String clock = DateTimeFormatter.ofPattern("HH:mm", Locale.FRANCE).withZone(zone).format(Instant.ofEpochMilli(extraUntil));
        return "Votre parent a accepté. Jusqu’à " + clock + ", les horaires et les durées ne mettent plus les applications en pause.";
    }

    /** Une demande déjà envoyée est-elle encore valable à cet instant ? */
    static boolean alive(long requestedAt, long now) {
        return requestedAt > now - EXPIRY_MS && requestedAt < now + FUTURE_MS;
    }

    /** 0.7.3 : faut-il demander une synchronisation pour aller chercher la réponse du parent ? */
    static boolean askAnswer(long pendingAt, long lastAsk, long now) {
        if (pendingAt <= 0 || now < pendingAt || now - pendingAt >= ANSWER_DURING_MS) return false;
        return lastAsk > now || now - lastAsk >= ANSWER_EVERY_MS;
    }

    /** Une nouvelle demande est-elle permise : pas de demande en attente, et pas de refus depuis moins de quinze minutes. */
    static boolean mayAsk(long pendingAt, String lastDecision, long answeredAt, long now) {
        if (pendingAt > 0 && alive(pendingAt, now)) return false;
        return !"refused".equals(lastDecision) || answeredAt > now || now - answeredAt >= RETRY_AFTER_REFUSAL_MS;
    }

    /** Corps transmis au parent (champs exacts attendus par le tableau de bord). */
    static JSONObject requestJson(String id, int minutes, String reason, String label, long requestedAt) throws JSONException {
        JSONObject request = new JSONObject().put("id", id).put("minutes", minutes).put("reason", reason).put("requestedAt", requestedAt);
        if (label != null && !label.isEmpty()) request.put("appLabel", label);
        return request;
    }

    private static String uuid(Object raw) {
        if (!(raw instanceof String) || !UUID_PATTERN.matcher((String) raw).matches()) throw invalid();
        return ((String) raw).toLowerCase(Locale.ROOT);
    }

    private static long whole(Object raw, long min, long max) {
        if (!(raw instanceof Integer) && !(raw instanceof Long)) throw invalid();
        long value = ((Number) raw).longValue();
        if (value < min || value > max) throw invalid();
        return value;
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Le format ou le contenu des règles reçues est invalide.");
    }

    // ---- Partie Android (stockage protégé par les identifiants, comme les règles) ----

    /** Demande en attente d’une réponse. */
    static final class Pending {
        final String id, reason, label;
        final int minutes;
        final long at;

        Pending(String id, int minutes, String reason, String label, long at) {
            this.id = id; this.minutes = minutes; this.reason = reason; this.label = label; this.at = at;
        }
    }

    /** Dernière réponse reçue du parent (heure de réception sur cet appareil). */
    static final class Answer {
        final String decision, requestId;
        final int minutes;
        final long at;

        Answer(String decision, int minutes, String requestId, long at) {
            this.decision = decision; this.minutes = minutes; this.requestId = requestId; this.at = at;
        }

        boolean refused() { return "refused".equals(decision); }
        boolean granted() { return "granted".equals(decision); }
    }

    static Pending pending(Context context) {
        synchronized (CallRules.class) {
            try {
                if (!CallRules.isUnlocked(context)) return null;
                SharedPreferences preferences = CallRules.preferences(context);
                String id = preferences.getString(REQ_ID, null);
                long at = preferences.getLong(REQ_AT, 0);
                if (id == null || !alive(at, System.currentTimeMillis())) return null;
                return new Pending(id, preferences.getInt(REQ_MINUTES, 0), preferences.getString(REQ_REASON, ""),
                        preferences.getString(REQ_LABEL, null), at);
            } catch (RuntimeException unavailable) { return null; }
        }
    }

    static Answer answer(Context context) {
        synchronized (CallRules.class) {
            try {
                if (!CallRules.isUnlocked(context)) return null;
                SharedPreferences preferences = CallRules.preferences(context);
                String decision = preferences.getString(ANS_DECISION, null);
                if (decision == null) return null;
                String request = preferences.getString(ANS_REQUEST, "");
                return new Answer(decision, preferences.getInt(ANS_MINUTES, 0), request.isEmpty() ? null : request, preferences.getLong(ANS_AT, 0));
            } catch (RuntimeException unavailable) { return null; }
        }
    }

    /** Vrai si l’enfant peut faire une nouvelle demande maintenant. */
    static boolean mayAsk(Context context) {
        Pending pending = pending(context);
        Answer answer = answer(context);
        return mayAsk(pending == null ? 0 : pending.at, answer == null ? null : answer.decision, answer == null ? 0 : answer.at,
                System.currentTimeMillis());
    }

    /** Enregistre la demande de l’enfant ; elle part au parent à la synchronisation suivante (demandée tout de suite). */
    static Pending request(Context context, int minutes, int reason, String label) {
        String code = reasonCode(reason);
        if (code == null || minutes < MIN_MINUTES || minutes > MAX_MINUTES) throw new IllegalArgumentException("Demande invalide.");
        String safeLabel = label == null ? null : SyncClient.label(label, "application");
        synchronized (CallRules.class) {
            if (!CallRules.isUnlocked(context)) throw new IllegalStateException("Déverrouillez le téléphone pour envoyer la demande.");
            if (!mayAsk(context)) throw new IllegalStateException("Une demande est déjà en attente.");
            Pending pending = new Pending(UUID.randomUUID().toString(), minutes, code, safeLabel, System.currentTimeMillis());
            SharedPreferences.Editor editor = CallRules.preferences(context).edit().putString(REQ_ID, pending.id)
                    .putInt(REQ_MINUTES, minutes).putString(REQ_REASON, code).putLong(REQ_AT, pending.at);
            if (safeLabel != null) editor.putString(REQ_LABEL, safeLabel); else editor.remove(REQ_LABEL);
            if (!editor.commit()) throw new IllegalStateException("La demande n’a pas pu être enregistrée.");
            return pending;
        }
    }

    /** Demande en attente au format du tableau de bord, ou null. */
    static JSONObject statusJson(Context context) {
        Pending pending = pending(context);
        if (pending == null) return null;
        try { return requestJson(pending.id, pending.minutes, pending.reason, pending.label, pending.at); }
        catch (JSONException unavailable) { return null; }
    }

    /** Fin du temps en plus en cours (heure de l’appareil), ou 0. */
    static long activeUntil(Context context) {
        synchronized (CallRules.class) {
            try {
                if (!CallRules.isUnlocked(context)) return 0;
                SharedPreferences preferences = CallRules.preferences(context);
                return until(preferences.getLong(START, 0), preferences.getLong(UNTIL, 0), System.currentTimeMillis());
            } catch (RuntimeException unavailable) { return 0; }
        }
    }

    /** Identifiant de l’accord en cours (pour n’avertir qu’une fois de sa fin). */
    static String activeId(Context context) {
        synchronized (CallRules.class) {
            try { return CallRules.isUnlocked(context) ? CallRules.preferences(context).getString(ACTIVE_ID, "") : ""; }
            catch (RuntimeException unavailable) { return ""; }
        }
    }

    /**
     * Après chaque synchronisation : applique une fois la réponse du parent présente dans les règles. Un accord récent
     * ouvre la fenêtre [maintenant, maintenant + minutes] et remplace un temps en plus en cours ; un refus ferme la
     * demande correspondante. Une réponse déjà appliquée, ou trop ancienne, n’ouvre rien.
     * Vrai si l’état a changé.
     */
    static boolean receive(Context context, long serverTime) {
        synchronized (CallRules.class) {
            if (!CallRules.isUnlocked(context)) return false;
            SharedPreferences preferences = CallRules.preferences(context);
            Grant value = stored(preferences.getString(POLICY_KEY, null));
            if (value == null || value.id.equals(preferences.getString(APPLIED, ""))) return false;
            long now = System.currentTimeMillis();
            String pendingId = preferences.getString(REQ_ID, null);
            boolean answersPending = value.requestId != null && value.requestId.equals(pendingId);
            SharedPreferences.Editor editor = preferences.edit().putString(APPLIED, value.id);
            if (fresh(value, serverTime)) {
                editor.putString(ANS_DECISION, value.decision).putInt(ANS_MINUTES, value.minutes).putLong(ANS_AT, now)
                        .putString(ANS_REQUEST, value.requestId == null ? "" : value.requestId);
                if (value.granted()) {
                    editor.putLong(START, now).putLong(UNTIL, now + value.minutes * 60000L).putString(ACTIVE_ID, value.id);
                    answersPending = pendingId != null; // Un accord, même sans demande, répond à la demande en attente.
                }
            }
            if (answersPending) editor.remove(REQ_ID).remove(REQ_MINUTES).remove(REQ_REASON).remove(REQ_LABEL).remove(REQ_AT);
            return editor.commit();
        }
    }
}
