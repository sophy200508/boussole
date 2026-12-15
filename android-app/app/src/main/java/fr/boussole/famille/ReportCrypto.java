package fr.boussole.famille;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Explicit, password-protected report export. Never writes passwords or plaintext files. */
public final class ReportCrypto {
    public static final int MAX_IMPORT_BYTES = 5 * 1024 * 1024;
    public static final int MAX_PLAINTEXT_BYTES = 4 * 1024 * 1024;
    public static final int MIN_PASSWORD_LENGTH = 12;
    private static final int ITERATIONS = 210_000;
    private static final int MAGIC = 0x42534C52; // BSLR
    private static final int VERSION = 1;
    private static final int SALT_BYTES = 16;
    private static final int NONCE_BYTES = 12;
    private static final int HEADER_BYTES = 24;
    private static final SecureRandom RANDOM = new SecureRandom();

    private ReportCrypto() {}

    public static byte[] encrypt(JSONObject report, char[] password)
            throws GeneralSecurityException, JSONException, IOException {
        validatePassword(password);
        validateReport(report);
        byte[] plain = report.toString().getBytes(StandardCharsets.UTF_8);
        if (plain.length > MAX_PLAINTEXT_BYTES) {
            Arrays.fill(plain, (byte) 0);
            throw new IOException("Le rapport dépasse la taille autorisée.");
        }
        byte[] salt = new byte[SALT_BYTES];
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(nonce);
        byte[] key = null;
        try {
            key = derive(password, salt);
            int cipherLength = plain.length + 16;
            ByteBuffer envelope = ByteBuffer.allocate(HEADER_BYTES + SALT_BYTES + NONCE_BYTES + cipherLength);
            envelope.putInt(MAGIC).putInt(VERSION).putInt(ITERATIONS)
                    .putInt(SALT_BYTES).putInt(NONCE_BYTES).putInt(cipherLength).put(salt).put(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(Arrays.copyOf(envelope.array(), envelope.position()));
            envelope.put(cipher.doFinal(plain));
            return envelope.array();
        } finally {
            Arrays.fill(plain, (byte) 0);
            if (key != null) Arrays.fill(key, (byte) 0);
        }
    }

    public static JSONObject decrypt(byte[] encrypted, char[] password)
            throws GeneralSecurityException, JSONException, IOException {
        validatePassword(password);
        if (encrypted == null || encrypted.length > MAX_IMPORT_BYTES
                || encrypted.length < HEADER_BYTES + SALT_BYTES + NONCE_BYTES + 16) {
            throw new IOException("Fichier de rapport invalide ou trop volumineux.");
        }
        ByteBuffer envelope = ByteBuffer.wrap(encrypted);
        int magic = envelope.getInt();
        int version = envelope.getInt();
        int rounds = envelope.getInt();
        int saltLength = envelope.getInt();
        int nonceLength = envelope.getInt();
        int cipherLength = envelope.getInt();
        // Exact parameters prevent attacker-selected KDF work factors and oversized allocations.
        if (magic != MAGIC || version != VERSION || rounds != ITERATIONS
                || saltLength != SALT_BYTES || nonceLength != NONCE_BYTES
                || cipherLength < 16 || cipherLength > MAX_PLAINTEXT_BYTES + 16
                || (long) HEADER_BYTES + saltLength + nonceLength + cipherLength != encrypted.length) {
            throw new IOException("Ce format de rapport n’est pas pris en charge.");
        }
        byte[] salt = new byte[SALT_BYTES];
        byte[] nonce = new byte[NONCE_BYTES];
        envelope.get(salt).get(nonce);
        int bodyOffset = envelope.position();
        byte[] key = null;
        byte[] plain = null;
        try {
            key = derive(password, salt);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(Arrays.copyOf(encrypted, bodyOffset));
            plain = cipher.doFinal(encrypted, bodyOffset, cipherLength);
            return parseAndValidate(plain);
        } finally {
            if (key != null) Arrays.fill(key, (byte) 0);
            if (plain != null) Arrays.fill(plain, (byte) 0);
        }
    }

    private static byte[] derive(char[] password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec specification = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(specification).getEncoded();
        } finally {
            specification.clearPassword();
        }
    }

    private static void validatePassword(char[] password) throws GeneralSecurityException {
        if (password == null || password.length < MIN_PASSWORD_LENGTH || password.length > 1024) {
            throw new GeneralSecurityException("Le mot de passe doit contenir entre 12 et 1 024 caractères.");
        }
    }

    static JSONObject parseAndValidate(byte[] plain) throws IOException, JSONException {
        if (plain == null || plain.length > MAX_PLAINTEXT_BYTES) throw new IOException("Rapport trop volumineux.");
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(plain)).toString();
        } catch (CharacterCodingException failure) {
            throw new IOException("Le rapport n’est pas un texte UTF-8 valide.", failure);
        }
        checkJsonComplexity(text);
        JSONTokener tokener = new JSONTokener(text);
        Object value = tokener.nextValue();
        if (!(value instanceof JSONObject) || tokener.nextClean() != 0) throw invalid();
        JSONObject report = (JSONObject) value;
        validateReport(report);
        return report;
    }

    private static void checkJsonComplexity(String text) throws JSONException {
        // Bound nesting before the recursive platform parser sees untrusted imported JSON.
        int depth = 0;
        int containers = 0;
        int fields = 0;
        boolean quoted = false;
        boolean escaped = false;
        for (int i = 0; i < text.length(); i++) {
            char value = text.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (value == '\\') escaped = true;
                else if (value == '"') quoted = false;
                continue;
            }
            if (value == '"') quoted = true;
            else if (value == '{' || value == '[') {
                // 1 000 appels + 1 000 SMS + 350 lignes d’usage par application (0.4.0) + les objets fixes.
                if (++depth > 4 || ++containers > 2_500) throw invalid();
            } else if (value == '}' || value == ']') {
                if (--depth < 0) throw invalid();
            } else if (value == ':') {
                if (++fields > 15_000) throw invalid();
            } else if (value == '\'' || value == '/' || value == '#' || value == ';' || value == '=') {
                // Android's permissive JSONTokener accepts non-JSON syntax; exports do not use it.
                throw invalid();
            }
        }
        if (quoted || depth != 0) throw invalid();
    }

    /** Validates types and bounds without trusting JSONObject's coercing opt/get accessors. */
    public static void validateReport(JSONObject report) throws JSONException {
        if (report == null) throw invalid();
        keys(report, "format", "generatedAt", "childId", "childName", "deviceId", "deviceLabel",
                "calls", "sms", "capabilities", "availability", "truncated", "windowDays", "usage");
        if (!"boussole-android-v1".equals(string(report, "format", 24, false))) throw invalid();
        long generatedAt = number(report, "generatedAt", 1_577_836_800_000L, 4_102_444_800_000L);
        uuid(string(report, "childId", 36, false));
        uuid(string(report, "deviceId", 36, false));
        string(report, "childName", 80, false);
        string(report, "deviceLabel", 160, false);
        JSONObject capabilities = object(report, "capabilities");
        keys(capabilities, "calls", "sms", "usage");
        bool(capabilities, "calls"); bool(capabilities, "sms"); bool(capabilities, "usage");
        JSONObject availability = object(report, "availability");
        keys(availability, "calls", "sms", "usage");
        string(availability, "calls", 500, false);
        string(availability, "sms", 500, false);
        string(availability, "usage", 500, false);
        JSONObject truncated = object(report, "truncated");
        keys(truncated, "calls", "sms", "smsText");
        bool(truncated, "calls"); bool(truncated, "sms"); bool(truncated, "smsText");
        JSONObject windows = object(report, "windowDays");
        keys(windows, "calls", "sms", "usage");
        number(windows, "calls", 30, 30); number(windows, "sms", 30, 30); number(windows, "usage", 7, 7);
        JSONObject usage = object(report, "usage");
        // Version 0.4.0 : `appsDay` et `apps` sont facultatifs mais vont ensemble. Les rapports antérieurs restent valides.
        boolean appDetail = usage.has("appsDay") || usage.has("apps");
        if (appDetail) keys(usage, "youtubeForegroundMs", "videoHistoryAvailable", "appsDay", "apps");
        else keys(usage, "youtubeForegroundMs", "videoHistoryAvailable");
        number(usage, "youtubeForegroundMs", 0, 7L * 86_400_000L);
        if (bool(usage, "videoHistoryAvailable")) throw invalid();
        if (appDetail) validateAppUsage(usage, generatedAt, bool(capabilities, "usage"));
        JSONArray calls = array(report, "calls", 1000);
        JSONArray messages = array(report, "sms", 1000);
        if (!bool(capabilities, "calls") && calls.length() != 0) throw invalid();
        if (!bool(capabilities, "sms") && messages.length() != 0) throw invalid();
        if (!bool(capabilities, "usage") && number(usage, "youtubeForegroundMs", 0, 604_800_000L) != 0) throw invalid();
        long earliest = generatedAt - 30L * 86_400_000L;
        Set<String> callIds = new HashSet<>();
        Set<String> smsIds = new HashSet<>();
        for (int i = 0; i < calls.length(); i++) {
            JSONObject item = arrayObject(calls, i);
            keys(item, "id", "number", "at", "durationSeconds", "type");
            String id = string(item, "id", 32, false);
            if (!id.matches("[0-9]{1,32}") || !callIds.add(id)) throw invalid();
            string(item, "number", 200, true);
            number(item, "at", earliest, generatedAt);
            number(item, "durationSeconds", 0, 604_800L);
            if (!"outgoing".equals(string(item, "type", 12, false))) throw invalid();
        }
        long totalText = 0;
        for (int i = 0; i < messages.length(); i++) {
            JSONObject item = arrayObject(messages, i);
            keys(item, "id", "number", "at", "body", "type", "bodyTruncated");
            String id = string(item, "id", 32, false);
            if (!id.matches("[0-9]{1,32}") || !smsIds.add(id)) throw invalid();
            string(item, "number", 200, true);
            number(item, "at", earliest, generatedAt);
            totalText += string(item, "body", 10_000, true).length();
            String type = string(item, "type", 12, false);
            if (!"inbox".equals(type) && !"sent".equals(type)) throw invalid();
            if (bool(item, "bodyTruncated") && !bool(truncated, "smsText")) throw invalid();
        }
        if (totalText > 600_000) throw invalid();
    }

    /**
     * Durée par application et par jour : au plus 350 lignes (50 applications sur 7 jours), une seule ligne par
     * couple application-jour, jours compris entre `appsDay` et les six jours précédents, durées d’une minute à 24 h.
     */
    private static void validateAppUsage(JSONObject usage, long generatedAt, boolean usageAllowed) throws JSONException {
        long last = day(string(usage, "appsDay", 10, false));
        // Date locale de l’appareil : au plus deux jours d’écart avec la date UTC du rapport.
        if (Math.abs(last - Math.floorDiv(generatedAt, 86_400_000L)) > 2) throw invalid();
        JSONArray apps = array(usage, "apps", 350);
        if (!usageAllowed && apps.length() != 0) throw invalid();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < apps.length(); i++) {
            JSONObject item = arrayObject(apps, i);
            keys(item, "packageName", "label", "day", "foregroundMs");
            String name = string(item, "packageName", 160, false);
            if (!name.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")) throw invalid();
            string(item, "label", 100, false);
            String date = string(item, "day", 10, false);
            long age = last - day(date);
            if (age < 0 || age > 6 || !seen.add(name + ' ' + date)) throw invalid();
            number(item, "foregroundMs", 60_000L, 86_400_000L);
        }
    }

    /** Numéro du jour (depuis 1970) d’une date AAAA-MM-JJ réelle ; le 30 février est refusé. */
    private static long day(String value) throws JSONException {
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw invalid();
        try {
            return LocalDate.parse(value).toEpochDay();
        } catch (DateTimeParseException impossible) {
            throw invalid();
        }
    }

    private static void keys(JSONObject object, String... names) throws JSONException {
        if (object.length() != names.length) throw invalid();
        Set<String> expected = new HashSet<>(Arrays.asList(names));
        Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) if (!expected.contains(iterator.next())) throw invalid();
    }

    private static String string(JSONObject object, String key, int maximum, boolean emptyAllowed) throws JSONException {
        Object raw = object.get(key);
        if (!(raw instanceof String)) throw invalid();
        String value = (String) raw;
        if (value.length() > maximum || (!emptyAllowed && value.trim().isEmpty())) throw invalid();
        // Reject terminal controls and unpaired surrogate code units; permit SMS line breaks and tabs.
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if ((character < 0x20 && character != '\n' && character != '\r' && character != '\t')
                    || character == 0x7f) throw invalid();
            if (Character.isHighSurrogate(character)) {
                if (i + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(++i))) throw invalid();
            } else if (Character.isLowSurrogate(character)) throw invalid();
        }
        return value;
    }

    private static long number(JSONObject object, String key, long minimum, long maximum) throws JSONException {
        Object raw = object.get(key);
        if (!(raw instanceof Integer) && !(raw instanceof Long)) throw invalid();
        long value = ((Number) raw).longValue();
        if (value < minimum || value > maximum) throw invalid();
        return value;
    }

    private static boolean bool(JSONObject object, String key) throws JSONException {
        Object raw = object.get(key);
        if (!(raw instanceof Boolean)) throw invalid();
        return (Boolean) raw;
    }

    private static JSONObject object(JSONObject object, String key) throws JSONException {
        Object raw = object.get(key);
        if (!(raw instanceof JSONObject)) throw invalid();
        return (JSONObject) raw;
    }

    private static JSONArray array(JSONObject object, String key, int maximum) throws JSONException {
        Object raw = object.get(key);
        if (!(raw instanceof JSONArray) || ((JSONArray) raw).length() > maximum) throw invalid();
        return (JSONArray) raw;
    }

    private static JSONObject arrayObject(JSONArray array, int index) throws JSONException {
        Object raw = array.get(index);
        if (!(raw instanceof JSONObject)) throw invalid();
        return (JSONObject) raw;
    }

    static String uuid(String value) throws JSONException {
        try {
            if (value == null || !UUID.fromString(value).toString().equals(value)) throw invalid();
            return value;
        } catch (IllegalArgumentException failure) {
            throw invalid();
        }
    }

    private static JSONException invalid() {
        return new JSONException("Le contenu du rapport est invalide ou incompatible.");
    }
}
