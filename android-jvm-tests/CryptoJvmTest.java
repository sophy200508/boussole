package fr.boussole.famille;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Standalone tests of actual production crypto against real org.json, without Android stubs. */
public final class CryptoJvmTest {
    private static final char[] PASSWORD = "synthetic-testing-passphrase".toCharArray();
    private static int passed;
    private static int failed;

    public static void main(String[] arguments) throws Exception {
        test("encrypted Unicode report round trip", () -> {
            JSONObject original = report();
            byte[] encrypted = ReportCrypto.encrypt(original, PASSWORD);
            JSONObject recovered = ReportCrypto.decrypt(encrypted, PASSWORD);
            check(original.similar(recovered), "Round-trip report differs");
            check(!new String(encrypted, StandardCharsets.ISO_8859_1).contains("SYNTHETIC_PRIVATE_MESSAGE"), "Ciphertext contains plaintext");
        });
        test("fresh salt and nonce produce distinct exports", () -> {
            JSONObject original = report();
            byte[] first = ReportCrypto.encrypt(original, PASSWORD);
            byte[] second = ReportCrypto.encrypt(original, PASSWORD);
            check(!Arrays.equals(first, second), "Exports repeated their randomness");
            check(!Arrays.equals(Arrays.copyOfRange(first, 24, 40), Arrays.copyOfRange(second, 24, 40)), "Salt was reused");
            check(!Arrays.equals(Arrays.copyOfRange(first, 40, 52), Arrays.copyOfRange(second, 40, 52)), "Nonce was reused");
        });
        test("wrong password rejected", () -> {
            byte[] encrypted = ReportCrypto.encrypt(report(), PASSWORD);
            rejects(() -> ReportCrypto.decrypt(encrypted, "different-synthetic-password".toCharArray()));
        });
        test("ciphertext and salt tampering rejected", () -> {
            byte[] encrypted = ReportCrypto.encrypt(report(), PASSWORD);
            byte[] alteredCiphertext = encrypted.clone();
            alteredCiphertext[alteredCiphertext.length - 1] ^= 1;
            rejects(() -> ReportCrypto.decrypt(alteredCiphertext, PASSWORD));
            byte[] alteredSalt = encrypted.clone();
            alteredSalt[24] ^= 1;
            rejects(() -> ReportCrypto.decrypt(alteredSalt, PASSWORD));
        });
        test("unknown version and attacker KDF work factor rejected", () -> {
            byte[] encrypted = ReportCrypto.encrypt(report(), PASSWORD);
            byte[] alteredVersion = encrypted.clone();
            ByteBuffer.wrap(alteredVersion).putInt(4, 2);
            rejects(() -> ReportCrypto.decrypt(alteredVersion, PASSWORD));
            byte[] alteredRounds = encrypted.clone();
            ByteBuffer.wrap(alteredRounds).putInt(8, Integer.MAX_VALUE);
            rejects(() -> ReportCrypto.decrypt(alteredRounds, PASSWORD));
        });
        test("oversize truncated and trailing-byte envelopes rejected", () -> {
            rejects(() -> ReportCrypto.decrypt(new byte[ReportCrypto.MAX_IMPORT_BYTES + 1], PASSWORD));
            rejects(() -> ReportCrypto.decrypt(new byte[8], PASSWORD));
            byte[] encrypted = ReportCrypto.encrypt(report(), PASSWORD);
            rejects(() -> ReportCrypto.decrypt(Arrays.copyOf(encrypted, encrypted.length - 1), PASSWORD));
            rejects(() -> ReportCrypto.decrypt(Arrays.copyOf(encrypted, encrypted.length + 1), PASSWORD));
        });
        test("authenticated malformed UUID rejected on import", () -> {
            JSONObject malformed = report().put("childId", "../../other-device");
            byte[] encrypted = envelope(malformed.toString());
            rejects(() -> ReportCrypto.decrypt(encrypted, PASSWORD));
        });
        test("authenticated inconsistent capability rejected on import", () -> {
            JSONObject malformed = report();
            malformed.getJSONObject("capabilities").put("sms", false);
            byte[] encrypted = envelope(malformed.toString());
            rejects(() -> ReportCrypto.decrypt(encrypted, PASSWORD));
        });
        test("authenticated out-of-window call date rejected on import", () -> {
            JSONObject malformed = report();
            malformed.getJSONArray("calls").getJSONObject(0).put("at", malformed.getLong("generatedAt") + 1);
            byte[] encrypted = envelope(malformed.toString());
            rejects(() -> ReportCrypto.decrypt(encrypted, PASSWORD));
        });
        test("authenticated numeric string rejected without coercion", () -> {
            JSONObject malformed = report();
            malformed.put("generatedAt", Long.toString(malformed.getLong("generatedAt")));
            byte[] encrypted = envelope(malformed.toString());
            rejects(() -> ReportCrypto.decrypt(encrypted, PASSWORD));
        });
        test("deeply nested authenticated JSON rejected without stack overflow", () -> {
            String nested = "{\"x\":" + "[".repeat(10_000) + "0" + "]".repeat(10_000) + "}";
            byte[] encrypted = envelope(nested);
            rejects(() -> ReportCrypto.decrypt(encrypted, PASSWORD));
        });
        test("authenticated invalid UTF-8 rejected", () -> {
            byte[] encrypted = envelope(new byte[]{(byte) 0xc3, (byte) 0x28});
            rejects(() -> ReportCrypto.decrypt(encrypted, PASSWORD));
        });
        test("unsupported history claim and duplicate records rejected", () -> {
            JSONObject history = report();
            history.getJSONObject("usage").put("videoHistoryAvailable", true);
            rejects(() -> ReportCrypto.validateReport(history));
            JSONObject duplicate = report();
            duplicate.getJSONArray("calls").put(duplicate.getJSONArray("calls").getJSONObject(0));
            rejects(() -> ReportCrypto.validateReport(duplicate));
        });
        test("oversize arrays text and unexpected fields rejected", () -> {
            JSONObject rows = report();
            JSONArray messages = rows.getJSONArray("sms");
            JSONObject first = messages.getJSONObject(0);
            for (int i = 0; i < 1000; i++) messages.put(first);
            rejects(() -> ReportCrypto.validateReport(rows));
            JSONObject text = report();
            text.getJSONArray("sms").getJSONObject(0).put("body", "x".repeat(10_001));
            rejects(() -> ReportCrypto.validateReport(text));
            JSONObject unknown = report().put("unexpected", true);
            rejects(() -> ReportCrypto.encrypt(unknown, PASSWORD));
        });
        test("weak password rejected and caller password remains intact", () -> {
            rejects(() -> ReportCrypto.encrypt(report(), "short".toCharArray()));
            char[] passwordCopy = PASSWORD.clone();
            ReportCrypto.encrypt(report(), passwordCopy);
            check(Arrays.equals(PASSWORD, passwordCopy), "Caller-owned password unexpectedly changed");
            Arrays.fill(passwordCopy, '\0');
        });
        System.out.println("RESULT " + passed + " passed; " + failed + " failed");
        System.out.println("Scope: JVM export crypto/schema only. Android Keystore and provider tests were NOT executed.");
        if (failed != 0) System.exit(1);
    }

    private static JSONObject report() {
        long now = System.currentTimeMillis();
        return new JSONObject()
                .put("format", "boussole-android-v1").put("generatedAt", now)
                .put("childId", UUID.randomUUID().toString()).put("childName", "Profil synthétique")
                .put("deviceId", UUID.randomUUID().toString()).put("deviceLabel", "JVM de test")
                .put("calls", new JSONArray().put(new JSONObject().put("id", "1").put("number", "0123456789")
                        .put("at", now - 1000).put("durationSeconds", 42).put("type", "outgoing")))
                .put("sms", new JSONArray().put(new JSONObject().put("id", "2").put("number", "0123456789")
                        .put("at", now - 1000).put("body", "SYNTHETIC_PRIVATE_MESSAGE\nÉmoji : \uD83D\uDE42")
                        .put("type", "inbox").put("bodyTruncated", false)))
                .put("capabilities", new JSONObject().put("calls", true).put("sms", true).put("usage", false))
                .put("availability", new JSONObject().put("calls", "Données synthétiques")
                        .put("sms", "Données synthétiques").put("usage", "Non autorisé"))
                .put("truncated", new JSONObject().put("calls", false).put("sms", false).put("smsText", false))
                .put("windowDays", new JSONObject().put("calls", 30).put("sms", 30).put("usage", 7))
                .put("usage", new JSONObject().put("youtubeForegroundMs", 0L).put("videoHistoryAvailable", false));
    }

    /** Independent envelope creator tests validation of data that production encrypt refuses to export. */
    private static byte[] envelope(String text) throws Exception {
        return envelope(text.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] envelope(byte[] plain) throws Exception {
        SecureRandom random = new SecureRandom();
        byte[] salt = new byte[16];
        byte[] nonce = new byte[12];
        random.nextBytes(salt);
        random.nextBytes(nonce);
        PBEKeySpec specification = new PBEKeySpec(PASSWORD, salt, 210_000, 256);
        byte[] key;
        try {
            key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(specification).getEncoded();
        } finally {
            specification.clearPassword();
        }
        try {
            ByteBuffer result = ByteBuffer.allocate(24 + 16 + 12 + plain.length + 16);
            result.putInt(0x42534c52).putInt(1).putInt(210_000).putInt(16).putInt(12)
                    .putInt(plain.length + 16).put(salt).put(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(Arrays.copyOf(result.array(), result.position()));
            result.put(cipher.doFinal(plain));
            return result.array();
        } finally {
            Arrays.fill(key, (byte) 0);
        }
    }

    private interface Action { void run() throws Exception; }

    private static void test(String name, Action action) {
        try {
            action.run();
            passed++;
            System.out.println("PASS " + name);
        } catch (Throwable failure) {
            failed++;
            System.out.println("FAIL " + name + " [" + failure.getClass().getSimpleName() + "]");
        }
    }

    private static void rejects(Action action) throws Exception {
        try {
            action.run();
        } catch (GeneralSecurityException | JSONException | IOException expected) {
            return;
        }
        throw new AssertionError("Invalid input was accepted");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
