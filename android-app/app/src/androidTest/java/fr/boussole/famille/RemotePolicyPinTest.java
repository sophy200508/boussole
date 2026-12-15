package fr.boussole.famille;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.test.AndroidTestCase;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Collections;
import java.util.Map;

/** Runs against isolated/restored local preferences. No network, roles, calls or UI interaction. */
@SuppressWarnings("deprecation")
public final class RemotePolicyPinTest extends AndroidTestCase {
    private SharedPreferences callPrefs, pinPrefs;
    private Map<String, ?> previousCalls, previousPin;

    @Override protected void setUp() throws Exception {
        super.setUp();
        callPrefs = getContext().getSharedPreferences("call_rules", Context.MODE_PRIVATE);
        pinPrefs = getContext().getSharedPreferences("parent_pin", Context.MODE_PRIVATE);
        previousCalls = callPrefs.getAll(); previousPin = pinPrefs.getAll();
        assertTrue(callPrefs.edit().clear().commit());
        assertTrue(pinPrefs.edit().clear().commit());
    }

    @Override protected void tearDown() throws Exception {
        try { restore(callPrefs, previousCalls); }
        finally { try { restore(pinPrefs, previousPin); } finally { super.tearDown(); } }
    }

    public void testRemoteRevisionAndInvalidPolicyPreserveCompleteSnapshot() throws Exception {
        JSONObject first = policy(1, "+33612345678");
        RemotePolicy.apply(getContext(), first);
        assertEquals(1L, RemotePolicy.revision(getContext()));
        assertTrue(CallRules.matches(getContext(), "0033612345678"));
        RemotePolicy.apply(getContext(), first); // Idempotent redelivery.
        JSONObject invalid = policy(2, "+33612345679");
        invalid.getJSONObject("apps").put("blockedPackages", new JSONArray().put("com.android.settings"));
        expectRejected(invalid);
        assertEquals(1L, RemotePolicy.revision(getContext()));
        assertTrue(CallRules.matches(getContext(), "+33612345678"));
        assertFalse(CallRules.matches(getContext(), "+33612345679"));
        RemotePolicy.apply(getContext(), policy(2, "+33612345679"));
        expectRejected(first);
        expectRejected(policy(2, "+33612345678"));
        assertEquals(2L, RemotePolicy.revision(getContext()));
        assertEquals(Collections.singletonList("+33612345679"), CallRules.load(getContext()));
    }

    public void testStrictTypesAndUnpairClearRules() throws Exception {
        RemotePolicy.apply(getContext(), policy(1, "+33612345678"));
        JSONObject invalid = policy(2, "+33612345679");
        invalid.getJSONObject("calls").put("enabled", "true");
        expectRejected(invalid);
        assertEquals(1L, RemotePolicy.revision(getContext()));
        RemotePolicy.clear(getContext());
        assertEquals(0L, RemotePolicy.revision(getContext()));
        assertFalse(CallRules.isEnabled(getContext()));
        assertTrue(CallRules.load(getContext()).isEmpty());
        assertFalse(RemotePolicy.isAppsEnabled(getContext()));
        assertTrue(RemotePolicy.blockedPackages(getContext()).isEmpty());
    }

    /** Version 0.3.0 : le format v2 ajoute les limites horaires sans assouplir les règles de révision. */
    public void testScreenTimeV2UpgradeRejectionAndV1Removal() throws Exception {
        assertFalse(RemotePolicy.hasScreenTime(getContext()));
        assertFalse(RemotePolicy.screenTime(getContext()).enabled);
        RemotePolicy.apply(getContext(), policy(1, "+33612345678"));
        assertFalse(RemotePolicy.hasScreenTime(getContext()));
        String v1Stamp = RemotePolicy.stamp(getContext());
        // La même révision, d’abord reçue en v1, est complétée une seule fois par ses limites horaires.
        RemotePolicy.apply(getContext(), timed(1, "+33612345678", 90, 0));
        assertEquals(1L, RemotePolicy.revision(getContext()));
        assertTrue(RemotePolicy.hasScreenTime(getContext()));
        ScreenTimeRules rules = RemotePolicy.screenTime(getContext());
        assertTrue(rules.enabled);
        assertEquals("Europe/Paris", rules.timezone);
        assertEquals(90, rules.dailyLimitOn(0));
        assertEquals(30, rules.appLimit("com.example.game"));
        assertTrue(rules.isAlwaysAllowed("com.example.school"));
        assertFalse(v1Stamp.equals(RemotePolicy.stamp(getContext())));
        String v2Stamp = RemotePolicy.stamp(getContext());
        RemotePolicy.apply(getContext(), timed(1, "+33612345678", 90, 0)); // Idempotent redelivery.
        assertEquals(v2Stamp, RemotePolicy.stamp(getContext()));
        // Ensuite, un contenu différent exige une nouvelle révision, et un retour au v1 de même révision est refusé.
        expectRejected(timed(1, "+33612345678", 60, 0));
        expectRejected(policy(1, "+33612345678"));
        assertEquals(90, RemotePolicy.screenTime(getContext()).dailyLimitOn(0));
        // Un bloc invalide rejette toute la règle : l’instantané précédent reste complet.
        JSONObject invalid = timed(2, "+33612345679", 60, 0);
        invalid.getJSONObject("screenTime").put("timezone", "Mars/Olympus");
        expectRejected(invalid);
        invalid = timed(2, "+33612345679", 60, 0);
        invalid.getJSONObject("screenTime").put("extra", true);
        expectRejected(invalid);
        invalid = timed(2, "+33612345679", 60, 0);
        invalid.remove("screenTime");
        expectRejected(invalid);
        assertEquals(1L, RemotePolicy.revision(getContext()));
        assertEquals(v2Stamp, RemotePolicy.stamp(getContext()));
        assertTrue(CallRules.matches(getContext(), "+33612345678"));
        // Nouvelle révision v2 : pause temporaire, limites désactivées.
        long pauseUntil = System.currentTimeMillis() + 3600000L;
        JSONObject paused = timed(2, "+33612345678", 60, pauseUntil);
        paused.getJSONObject("screenTime").put("enabled", false);
        RemotePolicy.apply(getContext(), paused);
        rules = RemotePolicy.screenTime(getContext());
        assertFalse(rules.enabled);
        assertEquals(pauseUntil, rules.pauseUntil);
        assertTrue(rules.inForce(System.currentTimeMillis()));
        assertEquals(ScreenTimeRules.PAUSE, rules.decide("com.example.game", System.currentTimeMillis(), false, 0, 0));
        assertEquals(ScreenTimeRules.NONE, rules.decide("com.example.school", System.currentTimeMillis(), false, 0, 0));
        // Une règle v1 plus récente ne contient pas de limites horaires : les anciennes sont retirées.
        RemotePolicy.apply(getContext(), policy(3, "+33612345678"));
        assertEquals(3L, RemotePolicy.revision(getContext()));
        assertFalse(RemotePolicy.hasScreenTime(getContext()));
        assertFalse(RemotePolicy.screenTime(getContext()).inForce(System.currentTimeMillis()));
        // La révocation efface aussi les limites horaires.
        RemotePolicy.apply(getContext(), timed(4, "+33612345678", 45, 0));
        assertTrue(RemotePolicy.hasScreenTime(getContext()));
        RemotePolicy.clear(getContext());
        assertEquals(0L, RemotePolicy.revision(getContext()));
        assertFalse(RemotePolicy.hasScreenTime(getContext()));
        assertFalse(RemotePolicy.screenTime(getContext()).enabled);
    }

    public void testParentPinAndPersistentFiveAttemptLockout() {
        assertFalse(ParentPin.isSet(getContext()));
        ParentPin.setPin(getContext(), "482951");
        assertTrue(ParentPin.isSet(getContext()));
        assertTrue(ParentPin.verify(getContext(), "482951"));
        try { ParentPin.setPin(getContext(), "12345"); fail("Accepted a short PIN"); }
        catch (IllegalArgumentException expected) { }
        assertTrue(ParentPin.verify(getContext(), "482951"));
        for (int i = 0; i < 5; i++) assertFalse(ParentPin.verify(getContext(), "invalid"));
        assertTrue(ParentPin.lockedUntil(getContext()) > System.currentTimeMillis());
        assertTrue(pinPrefs.getLong("lock_wall", 0) > System.currentTimeMillis());
        assertFalse("Even the right PIN must wait during lockout", ParentPin.verify(getContext(), "482951"));
        assertTrue(pinPrefs.edit().putLong("lock_wall", System.currentTimeMillis() - 1)
                .putLong("lock_elapsed", SystemClock.elapsedRealtime() - 1).commit());
        assertEquals(0L, ParentPin.lockedUntil(getContext()));
        assertTrue(ParentPin.verify(getContext(), "482951"));
        assertEquals(0, pinPrefs.getInt("failures", 0));
    }

    private JSONObject policy(long revision, String number) throws Exception {
        return new JSONObject().put("format", "boussole-device-policy-v1").put("revision", revision)
                .put("calls", new JSONObject().put("enabled", true).put("numbers", new JSONArray().put(number)))
                .put("apps", new JSONObject().put("enabled", false).put("blockedPackages", new JSONArray()));
    }

    private JSONObject timed(long revision, String number, int dailyMinutes, long pauseUntil) throws Exception {
        JSONArray days = new JSONArray(), ranges = new JSONArray();
        for (int day = 0; day < 7; day++) { days.put(dailyMinutes); ranges.put(new JSONArray()); }
        ranges.put(0, new JSONArray().put(new JSONObject().put("start", 960).put("end", 1140)));
        return policy(revision, number).put("format", "boussole-device-policy-v2").put("screenTime", new JSONObject()
                .put("enabled", true).put("timezone", "Europe/Paris").put("dailyMinutes", days).put("allowedRanges", ranges)
                .put("appLimits", new JSONArray().put(new JSONObject().put("packageName", "com.example.game").put("minutes", 30)))
                .put("alwaysAllowed", new JSONArray().put("com.example.school")).put("pauseUntil", pauseUntil));
    }

    private void expectRejected(JSONObject policy) {
        try { RemotePolicy.apply(getContext(), policy); fail("Invalid policy was accepted"); }
        catch (IllegalArgumentException expected) { }
    }

    private void restore(SharedPreferences preferences, Map<String, ?> original) {
        if (preferences == null || original == null) return;
        SharedPreferences.Editor edit = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : original.entrySet()) {
            Object v = entry.getValue(); String key = entry.getKey();
            if (v instanceof String) edit.putString(key, (String) v);
            else if (v instanceof Boolean) edit.putBoolean(key, (Boolean) v);
            else if (v instanceof Long) edit.putLong(key, (Long) v);
            else if (v instanceof Integer) edit.putInt(key, (Integer) v);
            else if (v instanceof Float) edit.putFloat(key, (Float) v);
            else if (v instanceof java.util.Set) {
                @SuppressWarnings("unchecked") java.util.Set<String> set = (java.util.Set<String>) v;
                edit.putStringSet(key, set);
            }
        }
        assertTrue(edit.commit());
    }
}
