package fr.boussole.famille;

import android.content.Context;
import android.content.SharedPreferences;
import android.test.AndroidTestCase;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/** Local rule tests only: no roles, permissions, calls, messages or network operations. */
@SuppressWarnings("deprecation")
public final class CallRulesTest extends AndroidTestCase {
    private SharedPreferences preferences;
    private Map<String, ?> original;

    @Override protected void setUp() throws Exception {
        super.setUp();
        preferences = getContext().getSharedPreferences("call_rules", Context.MODE_PRIVATE);
        original = preferences.getAll();
        assertTrue("Test preferences could not be isolated", preferences.edit().clear().commit());
    }

    @Override protected void tearDown() throws Exception {
        try {
            if (preferences != null && original != null) {
                SharedPreferences.Editor restore = preferences.edit().clear();
                for (Map.Entry<String, ?> entry : original.entrySet()) {
                    Object value = entry.getValue();
                    if (value instanceof String) restore.putString(entry.getKey(), (String) value);
                    else if (value instanceof Boolean) restore.putBoolean(entry.getKey(), (Boolean) value);
                    else if (value instanceof Integer) restore.putInt(entry.getKey(), (Integer) value);
                    else if (value instanceof Long) restore.putLong(entry.getKey(), (Long) value);
                    else if (value instanceof Float) restore.putFloat(entry.getKey(), (Float) value);
                    else if (value instanceof java.util.Set) {
                        @SuppressWarnings("unchecked") java.util.Set<String> strings = (java.util.Set<String>) value;
                        restore.putStringSet(entry.getKey(), strings);
                    }
                }
                assertTrue("Original rules could not be restored", restore.commit());
            }
        } finally {
            super.tearDown();
        }
    }

    public void testFrenchInternationalFormatsNormalizeToSameExactNumber() {
        assertEquals("+33612345678", CallRules.normalize(getContext(), "+33 6 12 34 56 78"));
        assertEquals("+33612345678", CallRules.normalize(getContext(), "0033 6 12 34 56 78"));
        CallRules.save(getContext(), Arrays.asList("+33 6 12 34 56 78", "0033612345678"));
        assertEquals(Collections.singletonList("+33612345678"), CallRules.load(getContext()));
    }

    public void testShortAndWildcardRulesAreRejectedWithoutReplacingSavedRules() {
        CallRules.save(getContext(), Collections.singletonList("+33612345678"));
        for (String invalid : new String[]{"112", "15", "911", "*", "+336*", "0612345678#", "0612345678,123"}) {
            assertNull("Unexpectedly normalized " + invalid, CallRules.normalize(getContext(), invalid));
            try {
                CallRules.save(getContext(), Arrays.asList("+33123456789", invalid));
                fail("Accepted invalid rule: " + invalid);
            } catch (IllegalArgumentException expected) {
                // All-or-nothing validation must preserve the previous list.
            }
            assertEquals(Collections.singletonList("+33612345678"), CallRules.load(getContext()));
        }
    }

    public void testDisabledRulesNeverMatchAndEnabledRulesMatchOnlyExactNumber() {
        CallRules.save(getContext(), Collections.singletonList("+33612345678"));
        assertFalse("Filtering must start disabled", CallRules.isEnabled(getContext()));
        assertFalse(CallRules.matches(getContext(), "+33612345678"));
        CallRules.setEnabled(getContext(), true);
        assertTrue(CallRules.isEnabled(getContext()));
        assertTrue(CallRules.matches(getContext(), "+33612345678"));
        assertTrue(CallRules.matches(getContext(), "0033612345678"));
        assertFalse(CallRules.matches(getContext(), "+33612345679"));
        assertFalse(CallRules.matches(getContext(), "112"));
        CallRules.setEnabled(getContext(), false);
        assertFalse(CallRules.matches(getContext(), "+33612345678"));
    }

    public void testCorruptPersistedRulesFailOpen() {
        CallRules.setEnabled(getContext(), true);
        assertTrue(preferences.edit().putString("blocked_e164", "[\"*\"]").commit());
        assertTrue(CallRules.load(getContext()).isEmpty());
        assertFalse(CallRules.matches(getContext(), "+33612345678"));
        assertTrue(preferences.edit().putString("blocked_e164", "not-json").commit());
        assertTrue(CallRules.load(getContext()).isEmpty());
        assertFalse(CallRules.matches(getContext(), "+33612345678"));
    }
}
