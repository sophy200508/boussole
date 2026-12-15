package fr.boussole.famille;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Protects Boussole settings only. Does not change Android credentials or prevent uninstall. */
public final class ParentPin {
    public static final int MIN_LENGTH = 6;
    public static final int MAX_LENGTH = 64;
    private static final int ITERATIONS = 210000;
    private static final long LOCK_MS = 5 * 60 * 1000L;
    private ParentPin() { }

    public static synchronized boolean isSet(Context context) {
        try {
            SharedPreferences p = prefs(context);
            return p.contains("hash") || p.contains("salt");
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    /** Run on a worker thread; the calling UI must authorize a replacement of an existing PIN. */
    public static synchronized void setPin(Context context, String pin) {
        if (!valid(pin)) throw new IllegalArgumentException("Choisissez un code parental de 6 à 64 chiffres.");
        SharedPreferences p = prefs(context);
        if (lockedUntil(context) > System.currentTimeMillis()) {
            throw new IllegalStateException("Trop de tentatives. Attendez cinq minutes avant de réessayer.");
        }
        byte[] salt = new byte[16], hash = null;
        new SecureRandom().nextBytes(salt);
        try {
            hash = derive(pin, salt);
            if (!p.edit().clear().putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                    .putString("hash", Base64.encodeToString(hash, Base64.NO_WRAP))
                    .putInt("version", 1).commit()) throw new IllegalStateException("Le code parental n’a pas pu être enregistré.");
        } finally {
            Arrays.fill(salt, (byte) 0);
            if (hash != null) Arrays.fill(hash, (byte) 0);
        }
    }

    /** Run on a worker thread. Invalid codes count toward a persistent five-attempt limit. */
    public static synchronized boolean verify(Context context, String pin) {
        SharedPreferences p = prefs(context);
        if (!isSet(context) || lockedUntil(context) > System.currentTimeMillis()) return false;
        byte[] salt = null, stored = null, actual = null;
        boolean success = false;
        try {
            if (valid(pin) && p.getInt("version", 0) == 1) {
                salt = Base64.decode(p.getString("salt", ""), Base64.NO_WRAP);
                stored = Base64.decode(p.getString("hash", ""), Base64.NO_WRAP);
                if (salt.length == 16 && stored.length == 32) {
                    actual = derive(pin, salt);
                    success = MessageDigest.isEqual(stored, actual);
                }
            }
        } catch (IllegalArgumentException corrupted) {
            success = false;
        } finally {
            if (salt != null) Arrays.fill(salt, (byte) 0);
            if (stored != null) Arrays.fill(stored, (byte) 0);
            if (actual != null) Arrays.fill(actual, (byte) 0);
        }
        SharedPreferences.Editor next = p.edit();
        if (success) {
            next.remove("failures").remove("lock_wall").remove("lock_elapsed").remove("lock_boot");
        } else {
            // An expired lock starts a fresh series rather than relocking after a single error.
            int failed = p.contains("lock_wall") ? 1 : p.getInt("failures", 0) + 1;
            next.putInt("failures", failed).remove("lock_wall").remove("lock_elapsed").remove("lock_boot");
            if (failed >= 5) {
                next.putLong("lock_wall", System.currentTimeMillis() + LOCK_MS)
                        .putLong("lock_elapsed", SystemClock.elapsedRealtime() + LOCK_MS)
                        .putInt("lock_boot", bootCount(context));
            }
        }
        if (!next.commit()) throw new IllegalStateException("La vérification n’a pas pu être enregistrée.");
        return success;
    }

    /** Remaining lockout expressed as a wall-clock deadline for display; zero means unlocked. */
    public static synchronized long lockedUntil(Context context) {
        SharedPreferences p = prefs(context);
        long wall = p.getLong("lock_wall", 0);
        if (wall == 0) return 0;
        int boot = bootCount(context);
        if (boot >= 0 && boot == p.getInt("lock_boot", -2)) {
            long remaining = p.getLong("lock_elapsed", 0) - SystemClock.elapsedRealtime();
            return remaining > 0 ? System.currentTimeMillis() + Math.min(remaining, LOCK_MS) : 0;
        }
        return wall > System.currentTimeMillis() ? wall : 0;
    }

    private static byte[] derive(String pin, byte[] salt) {
        char[] chars = pin.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, ITERATIONS, 256);
        Arrays.fill(chars, '\0');
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (java.security.GeneralSecurityException error) {
            throw new IllegalStateException("Le code parental ne peut pas être vérifié sur cet appareil.", error);
        } finally { spec.clearPassword(); }
    }

    private static boolean valid(String pin) {
        return pin != null && pin.length() >= MIN_LENGTH && pin.length() <= MAX_LENGTH && pin.matches("[0-9]+");
    }

    private static int bootCount(Context context) {
        try { return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
        catch (RuntimeException unavailable) { return -1; }
    }

    private static SharedPreferences prefs(Context context) {
        if (!CallRules.isUnlocked(context)) throw new IllegalStateException("Déverrouillez le téléphone avant de vérifier le code parental.");
        Context storage = context.getApplicationContext();
        if (storage == null) storage = context;
        if (storage.isDeviceProtectedStorage()) throw new IllegalStateException("Stockage du code parental indisponible.");
        return storage.getSharedPreferences("parent_pin", Context.MODE_PRIVATE);
    }
}
