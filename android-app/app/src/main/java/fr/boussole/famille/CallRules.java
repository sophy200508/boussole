package fr.boussole.famille;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Explicit, device-local telephone deny rules. An unavailable store always allows calls. */
public final class CallRules {
    public static final int MAX_RULES = 100;
    private static final String PREFS = "call_rules";
    private static final String NUMBERS = "blocked_e164";
    private static final String ENABLED = "enabled";
    private static final int MAX_JSON_LENGTH = 2400;

    private CallRules() { }

    public static synchronized List<String> load(Context context) {
        try {
            if (!isUnlocked(context)) return Collections.emptyList();
            String encoded = preferences(context).getString(NUMBERS, "[]");
            if (encoded == null || encoded.length() > MAX_JSON_LENGTH) {
                return Collections.emptyList();
            }
            JSONArray array = new JSONArray(encoded);
            if (array.length() > MAX_RULES) return Collections.emptyList();
            List<String> result = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                String number = array.getString(i);
                if (!isCanonical(number)) return Collections.emptyList();
                result.add(number);
            }
            return Collections.unmodifiableList(result);
        } catch (RuntimeException | JSONException unavailable) {
            return Collections.emptyList();
        }
    }

    /** Validates the entire list before replacing it; invalid input never partly saves. */
    public static synchronized void save(Context context, List<String> numbers) {
        if (numbers == null || numbers.size() > MAX_RULES) {
            throw new IllegalArgumentException("La liste doit contenir au maximum 100 numéros.");
        }
        if (!isUnlocked(context)) {
            throw new IllegalStateException("Déverrouillez le téléphone avant de modifier les règles.");
        }
        String country = countryIso(context);
        Set<String> unique = new LinkedHashSet<>();
        for (String number : numbers) {
            String canonical = normalizeWithCountry(number, country);
            if (canonical == null) {
                throw new IllegalArgumentException("Numéro non valide. Utilisez un numéro complet, de préférence avec + et l’indicatif du pays. Les numéros courts et les codes de service sont exclus.");
            }
            unique.add(canonical);
        }
        JSONArray array = new JSONArray();
        for (String number : unique) array.put(number);
        if (!preferences(context).edit().putString(NUMBERS, array.toString()).commit()) {
            throw new IllegalStateException("Impossible d’enregistrer les règles sur ce téléphone.");
        }
    }

    public static synchronized void setEnabled(Context context, boolean enabled) {
        if (!isUnlocked(context)) {
            throw new IllegalStateException("Déverrouillez le téléphone avant de modifier les règles.");
        }
        if (!preferences(context).edit().putBoolean(ENABLED, enabled).commit()) {
            throw new IllegalStateException("Impossible d’enregistrer le réglage.");
        }
    }

    public static synchronized boolean isEnabled(Context context) {
        try {
            return isUnlocked(context) && preferences(context).getBoolean(ENABLED, false);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** Exact E.164 equality only: no substring, suffix, prefix or wildcard rules. */
    public static synchronized boolean matches(Context context, String number) {
        try {
            if (!isEnabled(context)) return false;
            String canonical = normalize(context, number);
            return canonical != null && load(context).contains(canonical);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /** Returns null for short numbers, service codes, extensions and malformed input. */
    public static String normalize(Context context, String number) {
        return normalizeWithCountry(number, countryIso(context));
    }

    private static String normalizeWithCountry(String number, String country) {
        if (number == null || number.length() > 80) return null;
        String compact = number.trim().replaceAll("[\\s\\u00a0().-]", "");
        if (compact.startsWith("00")) compact = "+" + compact.substring(2);
        if (!compact.matches("\\+?[0-9]{8,15}")) return null;
        String canonical = PhoneNumberUtils.formatNumberToE164(compact, country);
        return isCanonical(canonical) ? canonical : null;
    }

    private static boolean isCanonical(String value) {
        return value != null && value.matches("\\+[1-9][0-9]{7,14}");
    }

    private static String countryIso(Context context) {
        try {
            TelephonyManager telephony = context.getSystemService(TelephonyManager.class);
            if (telephony != null) {
                String country = telephony.getNetworkCountryIso();
                if (validCountry(country)) return country.toUpperCase(Locale.ROOT);
                country = telephony.getSimCountryIso();
                if (validCountry(country)) return country.toUpperCase(Locale.ROOT);
            }
        } catch (RuntimeException unavailable) {
            // A tablet or restricted telephony service can lack a country.
        }
        String country = Locale.getDefault().getCountry();
        return validCountry(country) ? country.toUpperCase(Locale.ROOT) : "FR";
    }

    private static boolean validCountry(String country) {
        return country != null && country.matches("[a-zA-Z]{2}");
    }

    static boolean isUnlocked(Context context) {
        UserManager users = context.getSystemService(UserManager.class);
        return users != null && users.isUserUnlocked();
    }

    static SharedPreferences preferences(Context context) {
        Context storage = context.getApplicationContext();
        if (storage == null) storage = context;
        if (storage.isDeviceProtectedStorage()) {
            throw new IllegalStateException("Le stockage doit rester protégé par le déverrouillage du téléphone.");
        }
        return storage.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
