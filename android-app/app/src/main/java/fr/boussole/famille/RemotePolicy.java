package fr.boussole.famille;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.telecom.TelecomManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** A complete server policy is validated before replacing the local enforcement snapshot. */
public final class RemotePolicy {
    private static final String REVISION = "remote_revision";
    private static final String DIGEST = "remote_digest";
    private static final String APP_ENABLED = "apps_enabled";
    private static final String APP_PACKAGES = "blocked_packages";
    private static final String FORMAT = "remote_format";
    private static final String SCREEN_TIME = "screen_time";
    private static final String LOCATION_ENABLED = "location_enabled";
    static final String FORMAT_V1 = "boussole-device-policy-v1", FORMAT_V2 = "boussole-device-policy-v2",
            FORMAT_V3 = "boussole-device-policy-v3", FORMAT_V4 = "boussole-device-policy-v4";
    private static String cachedScreenTime;
    private static ScreenTimeRules cachedRules = ScreenTimeRules.OFF;
    private static final int MAX_APPS = 200;
    private static final Set<String> PROTECTED = new HashSet<>(Arrays.asList(
            "android", "com.android.settings", "com.android.systemui", "com.android.phone",
            "com.android.dialer", "com.android.incallui", "com.android.emergency",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.google.android.dialer", "com.google.android.apps.safetyhub",
            "com.samsung.android.dialer", "com.samsung.android.incallui",
            "com.samsung.android.app.telephonyui", "com.samsung.android.sos",
            "com.samsung.android.safetyinformation", "com.samsung.android.lool",
            "com.samsung.android.sm", "com.sec.android.app.launcher",
            "com.android.launcher", "com.android.launcher3", "com.google.android.apps.nexuslauncher",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller"));

    private RemotePolicy() { }

    public static void apply(Context context, JSONObject policy) {
        try {
            Object format = policy == null ? null : policy.get("format");
            int rank = rank(format);
            if (rank == 0) throw invalid();
            boolean timed = rank >= 2;
            Object rawRevision = policy.get("revision");
            if (!(rawRevision instanceof Integer) && !(rawRevision instanceof Long)) throw invalid();
            long nextRevision = ((Number) rawRevision).longValue();
            if (nextRevision < 1 || nextRevision > 9007199254740991L) throw invalid();
            JSONObject calls = policy.getJSONObject("calls"), apps = policy.getJSONObject("apps");
            boolean callsEnabled = strictBoolean(calls, "enabled");
            boolean appsEnabled = strictBoolean(apps, "enabled");
            JSONArray rawNumbers = calls.getJSONArray("numbers"), rawApps = apps.getJSONArray("blockedPackages");
            if (rawNumbers.length() > CallRules.MAX_RULES || rawApps.length() > MAX_APPS) throw invalid();
            Set<String> numbers = new TreeSet<>(), packages = new TreeSet<>();
            for (int i = 0; i < rawNumbers.length(); i++) {
                Object value = rawNumbers.get(i);
                if (!(value instanceof String)) throw invalid();
                String normalized = CallRules.normalize(context, (String) value);
                if (normalized == null) throw invalid();
                numbers.add(normalized);
            }
            for (int i = 0; i < rawApps.length(); i++) {
                Object value = rawApps.get(i);
                if (!(value instanceof String) || !validPackage((String) value)) throw invalid();
                String packageName = (String) value;
                if (isProtectedPackage(context, packageName)) {
                    throw new IllegalArgumentException("Une application essentielle ne peut pas être bloquée : " + packageName);
                }
                packages.add(packageName);
            }
            // Format v2 (application 0.3.0) : limites horaires validées en bloc. Une application essentielle qui y
            // figurerait n’est pas refusée ici : elle est simplement ignorée au moment d’appliquer (voir ScreenTime).
            String screenTime = null;
            if (timed) {
                Object rawTime = policy.get("screenTime");
                if (!(rawTime instanceof JSONObject)) throw invalid();
                screenTime = ScreenTimeRules.parse((JSONObject) rawTime).canonical();
            }
            // Format v3 (application 0.6.0) : interrupteur de localisation du parent, strictement booléen.
            boolean locationEnabled = false;
            if (rank >= 3) {
                Object rawLocation = policy.get("location");
                if (!(rawLocation instanceof JSONObject)) throw invalid();
                locationEnabled = strictBoolean((JSONObject) rawLocation, "enabled");
            }
            // Format v4 (application 0.7.0) : dernière réponse du parent à une demande de temps en plus (ou null).
            // La clé doit être présente ; la réponse est appliquée une seule fois après la synchronisation (ExtraTime.receive).
            String extra = null;
            if (rank >= 4) {
                if (!policy.has("extraTime")) throw invalid();
                extra = ExtraTime.canonical(policy.get("extraTime"));
            }
            String numberJson = new JSONArray(new ArrayList<>(numbers)).toString();
            String packageJson = new JSONArray(new ArrayList<>(packages)).toString();
            // Le condensé v1 reste celui de la version 0.2 ; le format v2 y ajoute les limites horaires, le v3 la localisation,
            // le v4 la réponse de temps en plus.
            String legacy = callsEnabled + "\n" + numberJson + "\n" + appsEnabled + "\n" + packageJson;
            String digest = digest(rank >= 4 ? legacy + "\n" + screenTime + "\n" + locationEnabled + "\n" + extra
                    : rank == 3 ? legacy + "\n" + screenTime + "\n" + locationEnabled : timed ? legacy + "\n" + screenTime : legacy);
            synchronized (CallRules.class) {
                ensureUnlocked(context);
                SharedPreferences preferences = CallRules.preferences(context);
                long previous = preferences.getLong(REVISION, 0);
                if (nextRevision < previous) {
                    throw new IllegalArgumentException("Cette version des règles est plus ancienne que celle déjà reçue.");
                }
                if (nextRevision == previous && !digest.equals(preferences.getString(DIGEST, ""))) {
                    // Seule exception : la même révision, reçue dans un format plus ancien (version 0.2 à 0.5 ou association),
                    // est complétée une fois quand le site répond dans un format plus récent (v2 : limites, v3 : localisation,
                    // v4 : temps en plus).
                    boolean upgrade = rank > rank(preferences.getString(FORMAT, FORMAT_V1));
                    if (!upgrade) throw new IllegalArgumentException("Le contenu a changé sans nouvelle version des règles.");
                }
                // Same snapshot and revision also repair any local edits since the previous sync.
                SharedPreferences.Editor editor = preferences.edit().putString("blocked_e164", numberJson)
                        .putBoolean("enabled", callsEnabled).putBoolean(APP_ENABLED, appsEnabled)
                        .putString(APP_PACKAGES, packageJson).putLong(REVISION, nextRevision)
                        .putString(DIGEST, digest).putString(FORMAT, rank >= 4 ? FORMAT_V4 : rank == 3 ? FORMAT_V3 : timed ? FORMAT_V2 : FORMAT_V1);
                // Des règles v1 plus récentes ne contiennent pas de limites horaires : les anciennes sont retirées.
                if (timed) editor.putString(SCREEN_TIME, screenTime); else editor.remove(SCREEN_TIME);
                if (extra != null) editor.putString(ExtraTime.POLICY_KEY, extra); else editor.remove(ExtraTime.POLICY_KEY);
                // Localisation désactivée (ou règles sans localisation) : la dernière position gardée ici est effacée.
                if (locationEnabled) editor.putBoolean(LOCATION_ENABLED, true);
                else { editor.remove(LOCATION_ENABLED); DeviceLocation.forget(editor); }
                if (!editor.commit()) throw new IllegalStateException("Les règles n’ont pas pu être enregistrées.");
            }
        } catch (JSONException error) {
            throw invalid();
        }
    }

    /** Limites horaires de la dernière règle valide ; aucune si l’appareil est verrouillé ou si rien n’a été reçu. */
    public static ScreenTimeRules screenTime(Context context) {
        synchronized (CallRules.class) {
            try {
                if (!CallRules.isUnlocked(context)) return ScreenTimeRules.OFF;
                String stored = CallRules.preferences(context).getString(SCREEN_TIME, null);
                if (stored == null || stored.length() > 20000) return ScreenTimeRules.OFF;
                if (!stored.equals(cachedScreenTime)) {
                    cachedRules = ScreenTimeRules.parse(new JSONObject(stored));
                    cachedScreenTime = stored;
                }
                return cachedRules;
            } catch (RuntimeException | JSONException unavailable) { return ScreenTimeRules.OFF; }
        }
    }

    /** Vrai si la dernière règle reçue contient un bloc de limites horaires (format v2), même désactivé. */
    public static boolean hasScreenTime(Context context) {
        synchronized (CallRules.class) {
            try {
                return CallRules.isUnlocked(context) && CallRules.preferences(context).getString(SCREEN_TIME, null) != null;
            } catch (RuntimeException unavailable) { return false; }
        }
    }

    /** Identifie l’instantané appliqué (révision et contenu) pour savoir si une synchronisation l’a changé. */
    public static String stamp(Context context) {
        synchronized (CallRules.class) {
            try {
                if (!CallRules.isUnlocked(context)) return "";
                SharedPreferences preferences = CallRules.preferences(context);
                return preferences.getLong(REVISION, 0) + ":" + preferences.getString(DIGEST, "");
            } catch (RuntimeException unavailable) { return ""; }
        }
    }

    public static long revision(Context context) {
        synchronized (CallRules.class) {
            try {
                return CallRules.isUnlocked(context) ? CallRules.preferences(context).getLong(REVISION, 0) : 0;
            } catch (RuntimeException unavailable) { return 0; }
        }
    }

    public static void clear(Context context) {
        synchronized (CallRules.class) {
            ensureUnlocked(context);
            if (!CallRules.preferences(context).edit().clear().commit()) {
                throw new IllegalStateException("Les règles n’ont pas pu être effacées.");
            }
        }
    }

    /** Rang du format de règles : 1 (v1), 2 (v2), 3 (v3), 4 (v4), 0 si inconnu. */
    static int rank(Object format) {
        if (FORMAT_V1.equals(format)) return 1;
        if (FORMAT_V2.equals(format)) return 2;
        if (FORMAT_V3.equals(format)) return 3;
        if (FORMAT_V4.equals(format)) return 4;
        return 0;
    }

    /** Vrai si la dernière règle reçue est au format v4 : le site accepte les demandes de temps en plus (0.7.0). */
    public static boolean supportsExtraTime(Context context) {
        synchronized (CallRules.class) {
            try {
                return CallRules.isUnlocked(context) && FORMAT_V4.equals(CallRules.preferences(context).getString(FORMAT, null));
            } catch (RuntimeException unavailable) { return false; }
        }
    }

    /** Vrai seulement si la dernière règle valide (format v3) demande la localisation. */
    public static boolean isLocationEnabled(Context context) {
        synchronized (CallRules.class) {
            try {
                return CallRules.isUnlocked(context) && CallRules.preferences(context).getBoolean(LOCATION_ENABLED, false);
            } catch (RuntimeException unavailable) { return false; }
        }
    }

    public static boolean isAppsEnabled(Context context) {
        synchronized (CallRules.class) {
            try {
                return CallRules.isUnlocked(context) && CallRules.preferences(context).getBoolean(APP_ENABLED, false);
            } catch (RuntimeException unavailable) { return false; }
        }
    }

    public static List<String> blockedPackages(Context context) {
        synchronized (CallRules.class) {
            try {
                if (!CallRules.isUnlocked(context)) return Collections.emptyList();
                String encoded = CallRules.preferences(context).getString(APP_PACKAGES, "[]");
                if (encoded == null || encoded.length() > 52000) return Collections.emptyList();
                JSONArray array = new JSONArray(encoded);
                if (array.length() > MAX_APPS) return Collections.emptyList();
                List<String> result = new ArrayList<>();
                for (int i = 0; i < array.length(); i++) {
                    Object value = array.get(i);
                    if (!(value instanceof String) || !validPackage((String) value)) return Collections.emptyList();
                    result.add((String) value);
                }
                return Collections.unmodifiableList(result);
            } catch (RuntimeException | JSONException unavailable) { return Collections.emptyList(); }
        }
    }

    public static boolean isAppBlocked(Context context, String packageName) {
        if (packageName == null) return false;
        synchronized (CallRules.class) {
            if (!isAppsEnabled(context) || !blockedPackages(context).contains(packageName)) return false;
        }
        return !isProtectedPackage(context, packageName);
    }

    /** Check again at enforcement time in case the default phone app or launcher changes. */
    public static boolean isProtectedPackage(Context context, String packageName) {
        if (packageName == null || packageName.equals(context.getPackageName()) || PROTECTED.contains(packageName)) return true;
        try {
            PackageManager pm = context.getPackageManager();
            TelecomManager telecom = context.getSystemService(TelecomManager.class);
            if (telecom != null && (packageName.equals(telecom.getDefaultDialerPackage())
                    || packageName.equals(telecom.getSystemDialerPackage()))) return true;
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            if (resolvesTo(pm, home, packageName) || resolvesTo(pm, new Intent(Settings.ACTION_SETTINGS), packageName)) return true;
            for (ResolveInfo activity : pm.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)) {
                if (activity.activityInfo != null && packageName.equals(activity.activityInfo.packageName)) return true;
            }
            return false;
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    private static boolean resolvesTo(PackageManager pm, Intent intent, String packageName) {
        ResolveInfo info = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
        return info != null && info.activityInfo != null && packageName.equals(info.activityInfo.packageName);
    }

    private static boolean validPackage(String value) {
        return value != null && value.length() <= 160
                && value.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+");
    }

    private static boolean strictBoolean(JSONObject object, String key) throws JSONException {
        Object value = object.get(key);
        if (!(value instanceof Boolean)) throw invalid();
        return (Boolean) value;
    }

    private static String digest(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder();
            for (byte b : bytes) result.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private static void ensureUnlocked(Context context) {
        if (!CallRules.isUnlocked(context)) throw new IllegalStateException("Déverrouillez le téléphone pour enregistrer les règles.");
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Le format ou le contenu des règles reçues est invalide.");
    }
}
