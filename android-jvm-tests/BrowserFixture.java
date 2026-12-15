package fr.boussole.famille;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;

/** Synthetic browser interoperability fixture. Never include generated assets in a published site. */
public final class BrowserFixture {
    public static void main(String[] arguments) throws Exception {
        if (arguments.length != 1) throw new IllegalArgumentException("Output directory required");
        Path directory = Path.of(arguments[0]);
        Files.createDirectories(directory);
        long generatedAt = Instant.parse("2026-10-09T12:00:00Z").toEpochMilli();
        JSONObject expected = new JSONObject()
                .put("format", "boussole-android-v1")
                .put("generatedAt", generatedAt)
                .put("childId", "11111111-1111-4111-8111-111111111111")
                .put("childName", "Camille — test fictif")
                .put("deviceId", "22222222-2222-4222-8222-222222222222")
                .put("deviceLabel", "Galaxy S22 — appareil fictif")
                .put("calls", new JSONArray().put(new JSONObject()
                        .put("id", "1").put("number", "0000000001")
                        .put("at", generatedAt - 3_600_000L).put("durationSeconds", 42).put("type", "outgoing")))
                .put("sms", new JSONArray()
                        .put(new JSONObject().put("id", "2").put("number", "0000000002")
                                .put("at", generatedAt - 2_700_000L)
                                .put("body", "Message reçu fictif : rendez-vous après l’école. 🙂")
                                .put("type", "inbox").put("bodyTruncated", false))
                        .put(new JSONObject().put("id", "3").put("number", "0000000002")
                                .put("at", generatedAt - 1_800_000L)
                                .put("body", "Message envoyé fictif : d’accord, à tout à l’heure !")
                                .put("type", "sent").put("bodyTruncated", false)))
                .put("capabilities", new JSONObject().put("calls", true).put("sms", true).put("usage", true))
                .put("availability", new JSONObject()
                        .put("calls", "Un appel sortant fictif pour vérifier l’affichage du navigateur.")
                        .put("sms", "Deux SMS fictifs pour vérifier les messages reçus et envoyés.")
                        .put("usage", "12 minutes fictives au premier plan sur YouTube. Aucun titre ni historique vidéo disponible."))
                .put("truncated", new JSONObject().put("calls", false).put("sms", false).put("smsText", false))
                .put("windowDays", new JSONObject().put("calls", 30).put("sms", 30).put("usage", 7))
                .put("usage", new JSONObject().put("youtubeForegroundMs", 720_000L).put("videoHistoryAvailable", false));
        char[] password = "Boussole test 2026".toCharArray();
        byte[] encrypted;
        try {
            encrypted = ReportCrypto.encrypt(expected, password);
            JSONObject recovered = ReportCrypto.decrypt(encrypted, password);
            if (!expected.similar(recovered)) throw new AssertionError("Fixture round trip failed");
        } finally {
            Arrays.fill(password, '\0');
        }
        Path binary = directory.resolve("browser-fixture.boussole");
        Path json = directory.resolve("browser-fixture.expected.json");
        Files.write(binary, encrypted);
        Files.writeString(json, expected.toString(2) + "\n", StandardCharsets.UTF_8);
        ByteBuffer header = ByteBuffer.wrap(encrypted);
        String metadata = "Synthetic test fixture; do not publish.\n"
                + "bytes=" + encrypted.length + "\n"
                + "ciphertextBytesIncludingTag=" + header.getInt(20) + "\n"
                + "aadBase64=" + Base64.getEncoder().encodeToString(Arrays.copyOfRange(encrypted, 0, 52)) + "\n"
                + "saltBase64=" + Base64.getEncoder().encodeToString(Arrays.copyOfRange(encrypted, 24, 40)) + "\n"
                + "nonceBase64=" + Base64.getEncoder().encodeToString(Arrays.copyOfRange(encrypted, 40, 52)) + "\n"
                + "generatedAt=" + generatedAt + "\n"
                + "calls=1\nsmsReceived=1\nsmsSent=1\nyoutubeForegroundMs=720000\n";
        Files.writeString(directory.resolve("browser-fixture.metadata.txt"), metadata, StandardCharsets.UTF_8);
        System.out.print(metadata);
        System.out.println("PASS fixture generated and decrypted with production ReportCrypto");
    }
}
