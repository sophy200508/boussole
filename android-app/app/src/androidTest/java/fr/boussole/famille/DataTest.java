package fr.boussole.famille;

import android.Manifest;
import android.content.pm.PackageManager;
import android.test.AndroidTestCase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Tests use synthetic reports only and never print message contents or passwords. */
@SuppressWarnings("deprecation")
public final class DataTest extends AndroidTestCase {
    private static final char[] PASSWORD = "exemple-local-assez-long".toCharArray();

    public void testEncryptedExportRoundTripAndRandomness() throws Exception {
        JSONObject report = report();
        byte[] first = ReportCrypto.encrypt(report, PASSWORD);
        byte[] second = ReportCrypto.encrypt(report, PASSWORD);
        assertFalse("Each export must use a new salt and nonce", Arrays.equals(first, second));
        assertEquals(report.toString(), ReportCrypto.decrypt(first, PASSWORD).toString());
        assertFalse(new String(first, StandardCharsets.ISO_8859_1).contains("CONTENU_SYNTHETIQUE_PRIVE"));
    }

    public void testWrongPasswordAndTamperingRejected() throws Exception {
        byte[] encrypted = ReportCrypto.encrypt(report(), PASSWORD);
        rejects(() -> ReportCrypto.decrypt(encrypted, "un-autre-mot-de-passe".toCharArray()));
        byte[] modified = encrypted.clone();
        modified[modified.length - 1] ^= 1;
        rejects(() -> ReportCrypto.decrypt(modified, PASSWORD));
        byte[] alteredSalt = encrypted.clone();
        alteredSalt[24] ^= 1;
        rejects(() -> ReportCrypto.decrypt(alteredSalt, PASSWORD));
    }

    public void testUntrustedEnvelopeParametersAndSizesRejected() throws Exception {
        byte[] encrypted = ReportCrypto.encrypt(report(), PASSWORD);
        byte[] alteredIterations = encrypted.clone();
        ByteBuffer.wrap(alteredIterations).putInt(8, Integer.MAX_VALUE);
        rejects(() -> ReportCrypto.decrypt(alteredIterations, PASSWORD));
        byte[] trailingBytes = Arrays.copyOf(encrypted, encrypted.length + 1);
        rejects(() -> ReportCrypto.decrypt(trailingBytes, PASSWORD));
        rejects(() -> ReportCrypto.decrypt(new byte[ReportCrypto.MAX_IMPORT_BYTES + 1], PASSWORD));
        rejects(() -> ReportCrypto.decrypt(new byte[12], PASSWORD));
        rejects(() -> ReportCrypto.encrypt(report(), "short".toCharArray()));
    }

    public void testInvalidReportIdentitiesTypesAndCapabilitiesRejected() throws Exception {
        JSONObject invalidId = report();
        invalidId.put("childId", "../../outside");
        rejects(() -> ReportCrypto.validateReport(invalidId));
        JSONObject coercedTimestamp = report();
        coercedTimestamp.put("generatedAt", "1234567890123");
        rejects(() -> ReportCrypto.validateReport(coercedTimestamp));
        JSONObject impossibleCapabilities = report();
        impossibleCapabilities.getJSONObject("capabilities").put("sms", false);
        rejects(() -> ReportCrypto.validateReport(impossibleCapabilities));
        JSONObject claimedYoutubeHistory = report();
        claimedYoutubeHistory.getJSONObject("usage").put("videoHistoryAvailable", true);
        rejects(() -> ReportCrypto.validateReport(claimedYoutubeHistory));
        JSONObject unexpectedField = report();
        unexpectedField.put("arbitraryField", "untrusted");
        rejects(() -> ReportCrypto.encrypt(unexpectedField, PASSWORD));
    }

    public void testReportRecordBoundsAndJsonDepthRejected() throws Exception {
        JSONObject futureCall = report();
        futureCall.getJSONArray("calls").getJSONObject(0).put("at", futureCall.getLong("generatedAt") + 1);
        rejects(() -> ReportCrypto.validateReport(futureCall));
        JSONObject invalidDuration = report();
        invalidDuration.getJSONArray("calls").getJSONObject(0).put("durationSeconds", -1);
        rejects(() -> ReportCrypto.validateReport(invalidDuration));
        JSONObject tooManyMessages = report();
        JSONArray messages = tooManyMessages.getJSONArray("sms");
        JSONObject message = messages.getJSONObject(0);
        for (int i = 0; i < 1000; i++) messages.put(message);
        rejects(() -> ReportCrypto.validateReport(tooManyMessages));
        rejects(() -> ReportCrypto.parseAndValidate("[[[[[[[[[[0]]]]]]]]]]".getBytes(StandardCharsets.UTF_8)));
        rejects(() -> ReportCrypto.parseAndValidate((report().toString() + "{}").getBytes(StandardCharsets.UTF_8)));
        rejects(() -> ReportCrypto.parseAndValidate(new byte[]{(byte) 0xc3, (byte) 0x28}));
    }

    public void testKeystorePersistenceReplacesPerDeviceAndDeletes() throws Exception {
        JSONObject report = report();
        String child = report.getString("childId");
        String device = report.getString("deviceId");
        int countBefore = ReportStore.listReports(getContext()).size();
        try {
            ReportStore.saveReport(getContext(), report);
            List<JSONObject> reports = ReportStore.listReports(getContext());
            assertEquals(countBefore + 1, reports.size());
            assertEquals(report.toString(), find(reports, child, device).toString());
            File stored = new File(new File(getContext().getNoBackupFilesDir(), "reports-v1"), child + "__" + device + ".bsl");
            assertTrue(stored.isFile());
            byte[] bytes = new byte[(int) stored.length()];
            try (FileInputStream input = new FileInputStream(stored)) {
                int offset = 0;
                while (offset < bytes.length) {
                    int read = input.read(bytes, offset, bytes.length - offset);
                    assertTrue(read > 0);
                    offset += read;
                }
            }
            assertFalse(new String(bytes, StandardCharsets.ISO_8859_1).contains("CONTENU_SYNTHETIQUE_PRIVE"));
            report.put("childName", "Profil actualisé");
            ReportStore.saveReport(getContext(), report);
            reports = ReportStore.listReports(getContext());
            assertEquals(countBefore + 1, reports.size());
            assertEquals("Profil actualisé", find(reports, child, device).getString("childName"));
            JSONObject older = new JSONObject(report.toString())
                    .put("generatedAt", report.getLong("generatedAt") - 500)
                    .put("childName", "Copie antérieure");
            rejects(() -> ReportStore.saveReport(getContext(), older));
            reports = ReportStore.listReports(getContext());
            assertEquals(countBefore + 1, reports.size());
            assertEquals(report.toString(), find(reports, child, device).toString());
        } finally {
            ReportStore.deleteReport(getContext(), report);
        }
        assertEquals(countBefore, ReportStore.listReports(getContext()).size());
    }

    public void testCollectionReportsUnavailablePermissionsAndStableDeviceIdentity() throws Exception {
        String id = UUID.randomUUID().toString();
        JSONObject first = ReportStore.collect(getContext(), "Profil de test", id);
        JSONObject second = ReportStore.collect(getContext(), "Profil de test", id);
        assertEquals(first.getString("deviceId"), second.getString("deviceId"));
        assertFalse(first.getJSONObject("usage").getBoolean("videoHistoryAvailable"));
        if (getContext().checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            assertFalse(first.getJSONObject("capabilities").getBoolean("calls"));
            assertEquals(0, first.getJSONArray("calls").length());
        }
        if (getContext().checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            assertFalse(first.getJSONObject("capabilities").getBoolean("sms"));
            assertEquals(0, first.getJSONArray("sms").length());
        }
        ReportCrypto.validateReport(first);
    }

    private static JSONObject find(List<JSONObject> reports, String child, String device) throws Exception {
        for (JSONObject report : reports) {
            if (child.equals(report.getString("childId")) && device.equals(report.getString("deviceId"))) return report;
        }
        throw new AssertionError("Saved synthetic report missing");
    }

    private static JSONObject report() throws Exception {
        long now = System.currentTimeMillis();
        return new JSONObject()
                .put("format", "boussole-android-v1").put("generatedAt", now)
                .put("childId", UUID.randomUUID().toString()).put("childName", "Profil de test")
                .put("deviceId", UUID.randomUUID().toString()).put("deviceLabel", "Appareil de test")
                .put("calls", new JSONArray().put(new JSONObject().put("id", "1").put("number", "0123456789")
                        .put("at", now - 1000).put("durationSeconds", 42).put("type", "outgoing")))
                .put("sms", new JSONArray().put(new JSONObject().put("id", "2").put("number", "0123456789")
                        .put("at", now - 1000).put("body", "CONTENU_SYNTHETIQUE_PRIVE\nÉmoji : \uD83D\uDE42")
                        .put("type", "inbox").put("bodyTruncated", false)))
                .put("capabilities", new JSONObject().put("calls", true).put("sms", true).put("usage", false))
                .put("availability", new JSONObject().put("calls", "Données de test")
                        .put("sms", "Données de test").put("usage", "Non autorisé"))
                .put("truncated", new JSONObject().put("calls", false).put("sms", false).put("smsText", false))
                .put("windowDays", new JSONObject().put("calls", 30).put("sms", 30).put("usage", 7))
                .put("usage", new JSONObject().put("youtubeForegroundMs", 0L).put("videoHistoryAvailable", false));
    }

    private interface Action { void run() throws Exception; }

    private static void rejects(Action action) throws Exception {
        try {
            action.run();
        } catch (GeneralSecurityException | org.json.JSONException | java.io.IOException expected) {
            return;
        }
        fail("Untrusted or invalid input should have been rejected");
    }
}
