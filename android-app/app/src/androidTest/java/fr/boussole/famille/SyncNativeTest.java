package fr.boussole.famille;

import android.test.AndroidTestCase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.io.File;
import java.util.UUID;
import org.json.JSONObject;
import org.json.JSONArray;

/** No network requests. Run only on an isolated test installation. */
@SuppressWarnings("deprecation")
public final class SyncNativeTest extends AndroidTestCase {
    public void testHttpsUrlValidation() throws Exception {
        assertEquals("https://example.com/api/device",SyncClient.normalizeBase(" https://EXAMPLE.com/api/device/ "));
        for(String invalid:new String[]{"http://example.com","https://user:secret@example.com","https://example.com/?token=x","https://example.com/#x","https://example.com/a/../b","https://example.com/%2e%2e","relative/path","file:///secret"}){
            boolean rejected=false;try{SyncClient.normalizeBase(invalid);}catch(Exception expected){rejected=true;}assertTrue("Unsafe URL accepted",rejected);
        }
    }
    public void testTokenIsPersistentEncryptedAndIdentityMatchesReport() throws Exception {
        assertNull("Use isolated test installation",SyncStore.read(getContext()));
        try{
            SyncStore.Session first=SyncStore.preparePair(getContext(),"https://example.com/device");
            assertFalse(first.paired);assertFalse(first.enabled);assertEquals(43,first.token.length());
            assertEquals(ReportStore.getDeviceId(getContext()),first.deviceId);
            SyncStore.Session retry=SyncStore.preparePair(getContext(),"https://example.com/device/");
            assertEquals(first.token,retry.token);assertEquals(first.deviceId,retry.deviceId);
            byte[] bytes=Files.readAllBytes(new File(getContext().getNoBackupFilesDir(),"sync-session-v1.bin").toPath());
            assertFalse(new String(bytes,StandardCharsets.ISO_8859_1).contains(first.token));
            String child=UUID.randomUUID().toString();SyncStore.completePair(getContext(),first,child,"Enfant de test");
            assertTrue(SyncStore.shouldRun(getContext()));
            assertEquals(first.deviceId,ReportStore.collect(getContext(),"Enfant de test",child).getString("deviceId"));
            SyncStore.setEnabled(getContext(),false);assertFalse(SyncStore.shouldRun(getContext()));
            assertEquals(first.token,SyncStore.read(getContext()).token);
        }finally{SyncStore.clear(getContext());}
        assertNull(SyncStore.read(getContext()));
    }
    public void testCancelledPairCannotRestoreCredentials() throws Exception {
        assertNull("Use isolated test installation",SyncStore.read(getContext()));
        SyncStore.Session pending=SyncStore.preparePair(getContext(),"https://example.com/device");SyncStore.clear(getContext());
        boolean rejected=false;try{SyncStore.completePair(getContext(),pending,UUID.randomUUID().toString(),"Profil test");}catch(Exception expected){rejected=true;}
        assertTrue(rejected);assertNull(SyncStore.read(getContext()));
    }
    public void testLateResponseCannotAlterReplacementAssociation() throws Exception {
        assertNull("Use isolated test installation",SyncStore.read(getContext()));
        try{
            SyncStore.Session old=SyncStore.completePair(getContext(),SyncStore.preparePair(getContext(),"https://example.com/device"),UUID.randomUUID().toString(),"Premier profil");
            SyncStore.successIfCurrent(getContext(),old,"Ancienne réception");assertTrue(SyncStore.lastSuccess(getContext())>0);
            SyncStore.clear(getContext());assertEquals(0L,SyncStore.lastSuccess(getContext()));
            SyncStore.Session current=SyncStore.completePair(getContext(),SyncStore.preparePair(getContext(),"https://example.com/device"),UUID.randomUUID().toString(),"Nouveau profil");
            JSONObject policy=new JSONObject().put("format","boussole-device-policy-v1").put("revision",1)
                    .put("calls",new JSONObject().put("enabled",false).put("numbers",new JSONArray()))
                    .put("apps",new JSONObject().put("enabled",false).put("blockedPackages",new JSONArray()));
            assertFalse(SyncStore.applyPolicyIfCurrent(getContext(),old,policy));assertEquals(0L,RemotePolicy.revision(getContext()));
            assertFalse(SyncStore.revokeIfCurrent(getContext(),old));assertTrue(SyncStore.shouldRun(getContext()));
            assertFalse(SyncStore.statusIfCurrent(getContext(),old,"Ancienne erreur"));
            SyncStore.successIfCurrent(getContext(),old,"Ancienne réception");assertEquals(0L,SyncStore.lastSuccess(getContext()));
            assertTrue(SyncStore.applyPolicyIfCurrent(getContext(),current,policy));assertEquals(1L,RemotePolicy.revision(getContext()));
            SyncStore.setEnabled(getContext(),false);assertFalse(SyncStore.applyPolicyIfCurrent(getContext(),current,policy));
        }finally{SyncStore.clear(getContext());}
    }
}
