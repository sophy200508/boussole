package fr.boussole.famille;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.CancellationSignal;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 0.6.0 : dernière position du téléphone, lue seulement quand le parent a activé la localisation
 * (règles boussole-device-policy-v3). Une seule position est gardée : aucun historique, aucun suivi en direct,
 * aucune adresse calculée. Les méthodes round, accuracy, state et json n’utilisent pas Android (tests JVM).
 */
final class DeviceLocation {
    static final String OK = "ok", OFF = "off", DENIED = "denied", BACKGROUND = "background", UNAVAILABLE = "unavailable";
    /** Bornes du tableau de bord (lib/device-model.ts) : précision 0 à 100 000 m, heure jusqu’au 1er janvier 2100. */
    static final int MAX_ACCURACY = 100000;
    static final long MAX_CAPTURED_AT = 4102444800000L;
    /** Attente d’une position fraîche pendant la synchronisation (fil de la tâche Android, jamais l’interface). */
    static final long WAIT_MS = 15000;
    static final String LAT = "location_last_lat", LON = "location_last_lon", ACC = "location_last_accuracy", AT = "location_last_at";

    private DeviceLocation() {}

    /** Position mémorisée ou à transmettre, arrondie à 5 décimales (environ un mètre). */
    static final class Fix {
        final double latitude, longitude;
        final int accuracyMeters;
        final long capturedAt;
        Fix(double latitude, double longitude, int accuracyMeters, long capturedAt) {
            this.latitude = Double.isFinite(latitude) ? round(latitude) : Double.NaN;
            this.longitude = Double.isFinite(longitude) ? round(longitude) : Double.NaN;
            this.accuracyMeters = accuracyMeters;
            this.capturedAt = capturedAt;
        }
        boolean valid() {
            return latitude >= -90 && latitude <= 90 && longitude >= -180 && longitude <= 180
                    && accuracyMeters >= 0 && accuracyMeters <= MAX_ACCURACY && capturedAt >= 0 && capturedAt <= MAX_CAPTURED_AT;
        }
    }

    static double round(double value) { return Math.round(value * 100000d) / 100000d; }

    /** Précision en mètres entiers ; -1 si Android n’en donne pas ; plafonnée à 100 km (position très imprécise). */
    static int accuracy(float meters) {
        if (Float.isNaN(meters) || Float.isInfinite(meters) || meters < 0) return -1;
        long rounded = Math.round((double) meters);
        return rounded > MAX_ACCURACY ? MAX_ACCURACY : (int) rounded;
    }

    /** État transmis au parent. L’ordre suit ce que l’enfant doit faire en premier pour que la position parte. */
    static String state(boolean permitted, boolean locationOn, boolean always, boolean found) {
        if (!permitted) return DENIED;
        if (!locationOn) return OFF;
        if (!always) return BACKGROUND;
        return found ? OK : UNAVAILABLE;
    }

    /**
     * Objet status.location attendu par le tableau de bord : état, puis les quatre champs de position ensemble ou aucun.
     * Une position hors bornes n’est jamais envoyée ; « ok » sans position devient « unavailable ». Aucun autre champ.
     */
    static JSONObject json(String state, Fix fix) throws JSONException {
        if (!OK.equals(state) && !OFF.equals(state) && !DENIED.equals(state) && !BACKGROUND.equals(state) && !UNAVAILABLE.equals(state)) {
            throw new IllegalArgumentException("État de localisation inconnu.");
        }
        boolean position = fix != null && fix.valid();
        JSONObject value = new JSONObject().put("state", OK.equals(state) && !position ? UNAVAILABLE : state);
        if (position) {
            value.put("latitude", fix.latitude).put("longitude", fix.longitude)
                    .put("accuracyMeters", fix.accuracyMeters).put("capturedAt", fix.capturedAt);
        }
        return value;
    }

    // ---- Android ----

    private static boolean granted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
    static boolean permitted(Context context) {
        return granted(context, Manifest.permission.ACCESS_FINE_LOCATION) || granted(context, Manifest.permission.ACCESS_COARSE_LOCATION);
    }
    static boolean precise(Context context) { return granted(context, Manifest.permission.ACCESS_FINE_LOCATION); }
    static boolean always(Context context) { return permitted(context) && granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION); }
    static boolean locationOn(Context context) {
        try {
            LocationManager manager = context.getSystemService(LocationManager.class);
            return manager != null && manager.isLocationEnabled();
        } catch (RuntimeException unavailable) { return false; }
    }

    /** État des accès sur cet appareil, sans lire la position (affichage local). « ok » signifie : tout est autorisé. */
    static String localState(Context context) {
        return state(permitted(context), locationOn(context), always(context), true);
    }

    /**
     * Lit la position et prépare status.location. fresh=false (retrait de la protection, temps limité) : seule la dernière
     * position connue d’Android est utilisée. Ne lève jamais d’exception ; null seulement si rien ne peut être construit.
     */
    static JSONObject status(Context context, boolean fresh) {
        try {
            boolean permitted = permitted(context), precise = precise(context), always = always(context);
            LocationManager manager = context.getSystemService(LocationManager.class);
            boolean on = manager != null && manager.isLocationEnabled();
            Fix fix = null;
            if (permitted && on) {
                Location found = fresh ? current(manager, precise) : null;
                if (found == null) found = lastKnown(manager);
                fix = fix(found);
                Fix saved = last(context);
                if (fix != null && saved != null && saved.capturedAt > fix.capturedAt) fix = saved;
                else if (fix != null) remember(context, fix);
            }
            String state = state(permitted, on, always, fix != null);
            return json(state, fix != null ? fix : last(context));
        } catch (Exception failure) {
            try { return json(UNAVAILABLE, last(context)); } catch (Exception ignored) { return null; }
        }
    }

    private static Fix fix(Location location) {
        if (location == null || !location.hasAccuracy()) return null;
        // Une position simulée (application de localisation fictive, options pour les développeurs) est ignorée.
        if (Build.VERSION.SDK_INT >= 31 ? location.isMock() : location.isFromMockProvider()) return null;
        Fix fix = new Fix(location.getLatitude(), location.getLongitude(), accuracy(location.getAccuracy()), location.getTime());
        return fix.valid() ? fix : null;
    }

    /** Fournisseur fusionné si présent (Android 12 et plus), sinon réseau (Wi-Fi, antennes), sinon GPS. */
    private static String provider(LocationManager manager, boolean precise) {
        if (Build.VERSION.SDK_INT >= 31 && manager.hasProvider(LocationManager.FUSED_PROVIDER)
                && manager.isProviderEnabled(LocationManager.FUSED_PROVIDER)) return LocationManager.FUSED_PROVIDER;
        if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return LocationManager.NETWORK_PROVIDER;
        if (precise && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return LocationManager.GPS_PROVIDER;
        return null;
    }

    /** Position actuelle (Android 11 et plus), attendue au plus WAIT_MS ; null si Android n’en donne pas. */
    @SuppressLint("MissingPermission") // L’autorisation est vérifiée par status() ; un refus (SecurityException) donne null.
    private static Location current(LocationManager manager, boolean precise) {
        if (Build.VERSION.SDK_INT < 30) return null; // Android 10 : dernière position connue seulement.
        String provider = provider(manager, precise);
        if (provider == null) return null;
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Location> result = new AtomicReference<>();
        CancellationSignal cancel = new CancellationSignal();
        try {
            manager.getCurrentLocation(provider, cancel, Runnable::run, location -> { result.set(location); done.countDown(); });
            if (!done.await(WAIT_MS, TimeUnit.MILLISECONDS)) cancel.cancel();
        } catch (InterruptedException stopped) {
            cancel.cancel();
            Thread.currentThread().interrupt(); // La synchronisation s’arrête ensuite d’elle-même.
        } catch (RuntimeException refused) {
            cancel.cancel();
        }
        return result.get();
    }

    /** Position la plus récente gardée par Android, tous fournisseurs confondus. */
    @SuppressLint("MissingPermission") // Idem : autorisation vérifiée par status(), refus intercepté.
    private static Location lastKnown(LocationManager manager) {
        Location best = null;
        try {
            for (String provider : manager.getProviders(true)) {
                try {
                    Location location = manager.getLastKnownLocation(provider);
                    if (location != null && (best == null || location.getTime() > best.getTime())) best = location;
                } catch (RuntimeException refused) { /* fournisseur suivant */ }
            }
        } catch (RuntimeException unavailable) { return best; }
        return best;
    }

    /** Dernière position lue sur cet appareil (mémorisée dans le stockage des règles, chiffré par le déverrouillage). */
    static Fix last(Context context) {
        synchronized (CallRules.class) {
            try {
                if (!CallRules.isUnlocked(context)) return null;
                SharedPreferences preferences = CallRules.preferences(context);
                if (!preferences.contains(AT)) return null;
                Fix fix = new Fix(Double.parseDouble(preferences.getString(LAT, "x")), Double.parseDouble(preferences.getString(LON, "x")),
                        preferences.getInt(ACC, -1), preferences.getLong(AT, -1));
                return fix.valid() ? fix : null;
            } catch (RuntimeException unavailable) { return null; }
        }
    }

    private static void remember(Context context, Fix fix) {
        synchronized (CallRules.class) {
            try {
                if (!CallRules.isUnlocked(context) || !RemotePolicy.isLocationEnabled(context)) return;
                CallRules.preferences(context).edit().putString(LAT, Double.toString(fix.latitude)).putString(LON, Double.toString(fix.longitude))
                        .putInt(ACC, fix.accuracyMeters).putLong(AT, fix.capturedAt).commit();
            } catch (RuntimeException unavailable) { /* rien à mémoriser */ }
        }
    }

    /** Efface la position mémorisée (localisation désactivée par le parent). */
    static void forget(SharedPreferences.Editor editor) { editor.remove(LAT).remove(LON).remove(ACC).remove(AT); }
}
