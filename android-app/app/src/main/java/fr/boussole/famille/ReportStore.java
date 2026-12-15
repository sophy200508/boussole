package fr.boussole.famille;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.os.Build;
import android.os.Process;
import android.provider.CallLog;
import android.provider.Telephony;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** On-demand, visible collection only. No service, scheduler, network connection or permission request. */
public final class ReportStore {
    private static final long DAY_MS = 86_400_000L;
    /** Marge de lecture avant le premier jour, pour connaître l’application déjà ouverte à minuit. */
    private static final long USAGE_LOOKBACK_MS = 3L * 3_600_000L;
    private static final String APP_USAGE_NOTICE = "app_usage_notice_v1";
    private static final int MAX_ROWS = 1000;
    private static final int MAX_SMS_CHARACTERS = 600_000;
    private static final String KEY_ALIAS = "fr.boussole.famille.reports.v1";
    private static final int STORE_MAGIC = 0x42534C49; // BSLI
    private static final int STORE_HEADER_BYTES = 16;
    private static final String FILE_PATTERN = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}__[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.bsl";

    private ReportStore() {}

    /** Call from a worker thread after the device user explicitly requests a report. */
    public static JSONObject collect(Context context, String childName, String childId) throws JSONException {
        ReportCrypto.uuid(childId);
        String name = clean(childName, 80).trim();
        if (name.isEmpty()) throw new JSONException("Le prénom de l’enfant est nécessaire.");
        long now = System.currentTimeMillis();
        JSONObject report = new JSONObject();
        report.put("format", "boussole-android-v1");
        report.put("generatedAt", now);
        report.put("childId", childId);
        report.put("childName", name);
        report.put("deviceId", getDeviceId(context));
        String deviceLabel = clean(Build.MANUFACTURER + " " + Build.MODEL, 160).trim();
        report.put("deviceLabel", deviceLabel.isEmpty() ? "Appareil Android" : deviceLabel);
        JSONObject capabilities = new JSONObject().put("calls", false).put("sms", false).put("usage", false);
        JSONObject availability = new JSONObject()
                .put("calls", "Accès aux appels non autorisé sur cet appareil.")
                .put("sms", "Accès aux SMS non autorisé sur cet appareil.")
                .put("usage", "Accès aux statistiques d’utilisation non autorisé sur cet appareil.");
        JSONObject truncated = new JSONObject().put("calls", false).put("sms", false).put("smsText", false);
        report.put("capabilities", capabilities);
        report.put("availability", availability);
        report.put("truncated", truncated);
        report.put("windowDays", new JSONObject().put("calls", 30).put("sms", 30).put("usage", 7));
        report.put("calls", collectCalls(context, now, capabilities, availability, truncated));
        report.put("sms", collectSms(context, now, capabilities, availability, truncated));
        report.put("usage", collectUsage(context, now, capabilities, availability));
        ReportCrypto.validateReport(report);
        return report;
    }

    public static boolean hasUsageAccess(Context context) {
        try {
            AppOpsManager manager = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
            return manager != null && manager.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(), context.getPackageName()) == AppOpsManager.MODE_ALLOWED;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static JSONArray collectCalls(Context context, long now, JSONObject capabilities,
            JSONObject availability, JSONObject truncated) throws JSONException {
        JSONArray calls = new JSONArray();
        if (context.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return calls;
        String[] columns = {CallLog.Calls._ID, CallLog.Calls.NUMBER, CallLog.Calls.DATE,
                CallLog.Calls.DURATION, CallLog.Calls.TYPE};
        try (Cursor cursor = context.getContentResolver().query(CallLog.Calls.CONTENT_URI, columns,
                CallLog.Calls.DATE + ">=? AND " + CallLog.Calls.DATE + "<=? AND " + CallLog.Calls.TYPE + "=?",
                new String[]{Long.toString(now - 30L * DAY_MS), Long.toString(now), Integer.toString(CallLog.Calls.OUTGOING_TYPE)},
                CallLog.Calls.DATE + " DESC")) {
            if (cursor == null) {
                availability.put("calls", "Le journal d’appels n’est pas disponible sur cet appareil.");
                return calls;
            }
            capabilities.put("calls", true);
            availability.put("calls", "Appels sortants présents dans le journal local, sur 30 jours. Les appels effacés ou d’autres applications peuvent manquer.");
            while (cursor.moveToNext()) {
                if (calls.length() >= MAX_ROWS) { truncated.put("calls", true); break; }
                long id = cursor.getLong(0);
                long at = cursor.getLong(2);
                long duration = cursor.getLong(3);
                if (id < 0 || at < now - 30L * DAY_MS || at > now || duration < 0 || duration > 604_800
                        || cursor.getInt(4) != CallLog.Calls.OUTGOING_TYPE) continue;
                calls.put(new JSONObject().put("id", Long.toString(id))
                        .put("number", clean(cursor.getString(1), 200)).put("at", at)
                        .put("durationSeconds", duration).put("type", "outgoing"));
            }
        } catch (RuntimeException deniedOrUnavailable) {
            capabilities.put("calls", false);
            availability.put("calls", "Android ou le fabricant a refusé l’accès au journal d’appels, ou ce journal est indisponible.");
            truncated.put("calls", false);
            return new JSONArray();
        }
        return calls;
    }

    private static JSONArray collectSms(Context context, long now, JSONObject capabilities,
            JSONObject availability, JSONObject truncated) throws JSONException {
        JSONArray messages = new JSONArray();
        if (context.checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) return messages;
        String[] columns = {Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.DATE,
                Telephony.Sms.BODY, Telephony.Sms.TYPE};
        int totalCharacters = 0;
        try (Cursor cursor = context.getContentResolver().query(Telephony.Sms.CONTENT_URI, columns,
                Telephony.Sms.DATE + ">=? AND " + Telephony.Sms.DATE + "<=? AND (" + Telephony.Sms.TYPE + "=? OR " + Telephony.Sms.TYPE + "=?)",
                new String[]{Long.toString(now - 30L * DAY_MS), Long.toString(now),
                        Integer.toString(Telephony.Sms.MESSAGE_TYPE_INBOX), Integer.toString(Telephony.Sms.MESSAGE_TYPE_SENT)},
                Telephony.Sms.DATE + " DESC")) {
            if (cursor == null) {
                availability.put("sms", "La base SMS n’est pas disponible sur cet appareil.");
                return messages;
            }
            capabilities.put("sms", true);
            availability.put("sms", "SMS reçus et envoyés présents sur cet appareil, sur 30 jours. RCS, MMS, WhatsApp, Signal et autres messageries ne sont pas inclus.");
            while (cursor.moveToNext()) {
                if (messages.length() >= MAX_ROWS || totalCharacters >= MAX_SMS_CHARACTERS) {
                    truncated.put("sms", true); break;
                }
                long id = cursor.getLong(0);
                long at = cursor.getLong(2);
                int type = cursor.getInt(4);
                if (id < 0 || at < now - 30L * DAY_MS || at > now
                        || (type != Telephony.Sms.MESSAGE_TYPE_INBOX && type != Telephony.Sms.MESSAGE_TYPE_SENT)) continue;
                String rawBody = cursor.getString(3);
                int maxBody = Math.min(10_000, MAX_SMS_CHARACTERS - totalCharacters);
                String body = clean(rawBody, maxBody);
                boolean shortened = rawBody != null && !body.equals(rawBody);
                if (shortened) truncated.put("smsText", true);
                totalCharacters += body.length();
                messages.put(new JSONObject().put("id", Long.toString(id))
                        .put("number", clean(cursor.getString(1), 200)).put("at", at).put("body", body)
                        .put("type", type == Telephony.Sms.MESSAGE_TYPE_INBOX ? "inbox" : "sent")
                        .put("bodyTruncated", shortened));
            }
        } catch (RuntimeException deniedOrUnavailable) {
            capabilities.put("sms", false);
            availability.put("sms", "Android ou le fabricant a refusé l’accès aux SMS, ou cette base est indisponible.");
            truncated.put("sms", false).put("smsText", false);
            return new JSONArray();
        }
        return messages;
    }

    private static JSONObject collectUsage(Context context, long now, JSONObject capabilities,
            JSONObject availability) throws JSONException {
        JSONObject result = new JSONObject().put("youtubeForegroundMs", 0L).put("videoHistoryAvailable", false);
        if (!hasUsageAccess(context)) return result;
        try {
            UsageStatsManager manager = (UsageStatsManager) context.getSystemService(Context.USAGE_STATS_SERVICE);
            if (manager == null) {
                availability.put("usage", "Les statistiques d’utilisation sont indisponibles sur cet appareil.");
                return result;
            }
            Map<String, UsageStats> usage = manager.queryAndAggregateUsageStats(now - 7L * DAY_MS, now);
            if (usage == null || usage.isEmpty()) {
                availability.put("usage", "Android n’a retourné aucune statistique exploitable. Le temps YouTube est inconnu.");
                return result;
            }
            long foreground = 0;
            // Standard YouTube and YouTube Kids only. Browser activity cannot reveal watched videos.
            for (String packageName : new String[]{"com.google.android.youtube", "com.google.android.apps.youtube.kids"}) {
                UsageStats stat = usage.get(packageName);
                if (stat != null) foreground += Math.max(0, Math.min(7L * DAY_MS, stat.getTotalTimeInForeground()));
            }
            result.put("youtubeForegroundMs", Math.min(7L * DAY_MS, foreground));
            capabilities.put("usage", true);
            String youtubeOnly = "Estimation Android du temps au premier plan pour YouTube et YouTube Kids, sur 7 jours. ";
            String unknown = "Les vidéos regardées, leurs titres et l’activité du navigateur restent inconnus.";
            if (!appUsageNoticeSeen(context)) {
                // Version 0.4.0 : rien de nouveau n’est transmis tant que l’information n’a pas été lue sur l’appareil.
                availability.put("usage", youtubeOnly + "Le détail par application sera transmis quand la nouveauté de la version 0.4 aura été lue et validée sur cet appareil. " + unknown);
            } else if (appendAppUsage(context, manager, now, result)) {
                availability.put("usage", "Estimation Android du temps au premier plan : total YouTube et YouTube Kids sur 7 jours, et durée par application et par jour (aujourd’hui et les 6 jours précédents, applications utilisées au moins une minute). Les vidéos regardées, les pages consultées et le contenu des applications restent inconnus.");
            } else {
                availability.put("usage", youtubeOnly + "Le détail par application est momentanément indisponible sur cet appareil. " + unknown);
            }
        } catch (RuntimeException deniedOrUnavailable) {
            availability.put("usage", "Android a refusé les statistiques d’utilisation, ou elles sont indisponibles.");
        }
        return result;
    }

    /**
     * Version 0.4.0 : ajoute `appsDay` et `apps` (durée par application et par jour). Renvoie faux, sans rien
     * ajouter, si Android ne fournit pas les événements d’usage (appareil pas encore déverrouillé, refus).
     * Seules des durées sont lues : jamais le contenu de l’écran, d’une application ou d’une page.
     */
    private static boolean appendAppUsage(Context context, UsageStatsManager manager, long now, JSONObject result)
            throws JSONException {
        try {
            Map<String, String> labels = usageLabels(context);
            AppUsageDays days = AppUsageDays.forZone(now, ZoneId.systemDefault());
            UsageEvents events = manager.queryEvents(days.start() - USAGE_LOOKBACK_MS, now);
            if (events == null) return false;
            UsageEvents.Event event = new UsageEvents.Event();
            while (events.hasNextEvent()) {
                events.getNextEvent(event);
                days.add(event.getPackageName(), event.getClassName(), event.getEventType(), event.getTimeStamp());
            }
            if (days.events() == 0) return false;
            JSONArray apps = new JSONArray();
            for (AppUsageDays.Row row : days.rows(now, ScreenTime.interactive(context), labels.keySet())) {
                apps.put(new JSONObject().put("packageName", row.packageName).put("label", labels.get(row.packageName))
                        .put("day", row.day).put("foregroundMs", row.foregroundMs));
            }
            result.put("appsDay", days.today()).put("apps", apps);
            return true;
        } catch (RuntimeException unavailable) {
            result.remove("appsDay"); result.remove("apps");
            return false;
        }
    }

    /**
     * Applications dont la durée peut être présentée au parent : celles que l’enfant peut lancer, avec leur nom.
     * Boussole et l’écran d’accueil sont écartés ; le téléphone et les réglages restent listés (leur durée est
     * une information, pas un blocage).
     */
    private static Map<String, String> usageLabels(Context context) {
        PackageManager packages = context.getPackageManager();
        Set<String> homes = new HashSet<>();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo item : packages.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)) {
            if (item.activityInfo != null && item.activityInfo.packageName != null) homes.add(item.activityInfo.packageName);
        }
        Map<String, String> labels = new HashMap<>();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo item : packages.queryIntentActivities(launcher, 0)) {
            try {
                if (item.activityInfo == null) continue;
                String name = item.activityInfo.packageName;
                if (name == null || name.length() > 160 || !name.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")) continue;
                if (name.equals(context.getPackageName()) || homes.contains(name) || labels.containsKey(name)) continue;
                labels.put(name, SyncClient.label(item.loadLabel(packages), name));
            } catch (RuntimeException disappeared) { /* Une application retirée entre-temps est simplement ignorée. */ }
        }
        return labels;
    }

    /** Vrai quand la nouveauté de la version 0.4 (durée par application transmise au parent) a été lue sur l’appareil. */
    public static boolean appUsageNoticeSeen(Context context) {
        return context.getSharedPreferences("boussole_device", Context.MODE_PRIVATE).getBoolean(APP_USAGE_NOTICE, false);
    }

    /** À appeler seulement après une action explicite sur l’appareil (« J’ai compris », ou consentement d’association). */
    public static boolean acknowledgeAppUsageNotice(Context context) {
        return context.getSharedPreferences("boussole_device", Context.MODE_PRIVATE).edit().putBoolean(APP_USAGE_NOTICE, true).commit();
    }

    /** Keeps only the latest report for each child/device pair, encrypted by Android Keystore. */
    public static synchronized void saveReport(Context context, JSONObject report)
            throws GeneralSecurityException, JSONException, IOException {
        ReportCrypto.validateReport(report);
        byte[] plain = report.toString().getBytes(StandardCharsets.UTF_8);
        if (plain.length > ReportCrypto.MAX_PLAINTEXT_BYTES) {
            Arrays.fill(plain, (byte) 0);
            throw new IOException("Rapport trop volumineux.");
        }
        try {
            File directory = directory(context);
            File destination = reportFile(directory, report);
            String[] existing = directory.list((dir, name) -> name.matches(FILE_PATTERN));
            if (!destination.exists() && existing != null && existing.length >= 100) {
                throw new IOException("100 rapports sont déjà conservés. Supprimez un ancien rapport.");
            }
            SecretKey secret = key();
            JSONObject previous = null;
            if (destination.exists()) {
                try {
                    previous = readLocalReport(destination, secret);
                } catch (GeneralSecurityException | JSONException | IOException damagedCopy) {
                    // A newly validated report can repair an unreadable local copy. AtomicFile still
                    // preserves that copy if writing the replacement fails.
                }
            }
            if (previous != null && previous.getLong("generatedAt") > report.getLong("generatedAt")) {
                throw new IOException("Ce rapport est plus ancien que la copie déjà enregistrée.");
            }
            byte[] encrypted = sealLocal(plain, secret);
            AtomicFile atomic = new AtomicFile(destination);
            FileOutputStream output = null;
            try {
                output = atomic.startWrite();
                output.write(encrypted);
                atomic.finishWrite(output);
            } catch (IOException failure) {
                if (output != null) atomic.failWrite(output);
                throw failure;
            }
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }

    /** Reads valid local reports newest-first; refuses damaged files instead of showing partial data. */
    public static synchronized List<JSONObject> listReports(Context context)
            throws GeneralSecurityException, JSONException, IOException {
        File directory = directory(context);
        File[] files = directory.listFiles((dir, name) -> name.matches(FILE_PATTERN));
        List<JSONObject> reports = new ArrayList<>();
        if (files == null || files.length == 0) return reports;
        if (files.length > 100) throw new IOException("Trop de rapports locaux.");
        SecretKey secret = key();
        for (File file : files) {
            reports.add(readLocalReport(file, secret));
        }
        Collections.sort(reports, (first, second) -> Long.compare(second.optLong("generatedAt"), first.optLong("generatedAt")));
        return reports;
    }

    public static synchronized void deleteReport(Context context, JSONObject report) throws JSONException, IOException {
        ReportCrypto.validateReport(report);
        AtomicFile file = new AtomicFile(reportFile(directory(context), report));
        file.delete();
        if (file.getBaseFile().exists()) throw new IOException("Impossible de supprimer le rapport.");
    }

    public static synchronized String getDeviceId(Context context) throws JSONException {
        SharedPreferences preferences = context.getSharedPreferences("boussole_device", Context.MODE_PRIVATE);
        String id = preferences.getString("device_id", null);
        if (id != null) {
            try { return ReportCrypto.uuid(id); } catch (JSONException invalidStoredId) { /* Replace invalid local metadata. */ }
        }
        String created = UUID.randomUUID().toString();
        if (!preferences.edit().putString("device_id", created).commit()) {
            throw new JSONException("Impossible de conserver l’identifiant local de cet appareil.");
        }
        return created;
    }

    private static File directory(Context context) throws IOException {
        File directory = new File(context.getNoBackupFilesDir(), "reports-v1");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Le stockage local est indisponible.");
        return directory;
    }

    private static File reportFile(File directory, JSONObject report) throws JSONException {
        String childId = ReportCrypto.uuid(report.getString("childId"));
        String deviceId = ReportCrypto.uuid(report.getString("deviceId"));
        return new File(directory, childId + "__" + deviceId + ".bsl");
    }

    private static SecretKey key() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        try {
            store.load(null);
        } catch (java.security.cert.CertificateException failure) {
            throw new GeneralSecurityException("Stockage sécurisé indisponible.", failure);
        }
        java.security.Key existing = store.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        if (existing != null) throw new GeneralSecurityException("Clé de stockage incompatible.");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }

    private static byte[] sealLocal(byte[] plain, SecretKey key) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] nonce = cipher.getIV();
        if (nonce.length != 12) throw new GeneralSecurityException("Paramètres de chiffrement non pris en charge.");
        ByteBuffer output = ByteBuffer.allocate(STORE_HEADER_BYTES + nonce.length + plain.length + 16);
        output.putInt(STORE_MAGIC).putInt(1).putInt(nonce.length).putInt(plain.length + 16).put(nonce);
        cipher.updateAAD(Arrays.copyOf(output.array(), output.position()));
        output.put(cipher.doFinal(plain));
        return output.array();
    }

    private static byte[] openLocal(byte[] encrypted, SecretKey key) throws GeneralSecurityException, IOException {
        if (encrypted.length < STORE_HEADER_BYTES + 12 + 16 || encrypted.length > ReportCrypto.MAX_IMPORT_BYTES) {
            throw new IOException("Rapport local endommagé.");
        }
        ByteBuffer input = ByteBuffer.wrap(encrypted);
        int magic = input.getInt(); int version = input.getInt(); int nonceLength = input.getInt(); int length = input.getInt();
        if (magic != STORE_MAGIC || version != 1 || nonceLength != 12 || length < 16
                || length > ReportCrypto.MAX_PLAINTEXT_BYTES + 16
                || (long) STORE_HEADER_BYTES + nonceLength + length != encrypted.length) {
            throw new IOException("Rapport local endommagé.");
        }
        byte[] nonce = new byte[12];
        input.get(nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(Arrays.copyOf(encrypted, input.position()));
        return cipher.doFinal(encrypted, input.position(), length);
    }

    private static byte[] readBounded(AtomicFile file) throws IOException {
        try (FileInputStream input = file.openRead(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int length;
            while ((length = input.read(buffer)) != -1) {
                if ((long) output.size() + length > ReportCrypto.MAX_IMPORT_BYTES) throw new IOException("Rapport local trop volumineux.");
                output.write(buffer, 0, length);
            }
            return output.toByteArray();
        }
    }

    private static JSONObject readLocalReport(File file, SecretKey secret)
            throws GeneralSecurityException, JSONException, IOException {
        byte[] encrypted = readBounded(new AtomicFile(file));
        byte[] plain = null;
        try {
            plain = openLocal(encrypted, secret);
            JSONObject report = ReportCrypto.parseAndValidate(plain);
            if (!reportFile(file.getParentFile(), report).getName().equals(file.getName())) {
                throw new IOException("L’identité d’un rapport local ne correspond pas à son fichier.");
            }
            return report;
        } finally {
            if (plain != null) Arrays.fill(plain, (byte) 0);
        }
    }

    /** Produces bounded display text. Nothing collected is interpreted as HTML, a URL or code. */
    private static String clean(String value, int maximum) {
        if (value == null) return "";
        StringBuilder result = new StringBuilder(Math.min(maximum, value.length()));
        for (int index = 0; index < value.length() && result.length() < maximum; index++) {
            char character = value.charAt(index);
            if ((character < 0x20 && character != '\n' && character != '\r' && character != '\t') || character == 0x7f) continue;
            if (Character.isHighSurrogate(character)) {
                if (index + 1 < value.length() && Character.isLowSurrogate(value.charAt(index + 1))) {
                    if (result.length() + 2 > maximum) break;
                    result.append(character).append(value.charAt(++index));
                }
            } else if (!Character.isLowSurrogate(character)) {
                result.append(character);
            }
        }
        return result.toString();
    }
}
