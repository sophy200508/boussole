package fr.boussole.famille;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import android.util.Base64;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Credentials never enter preferences, backups, logs, intents or job extras. */
public final class SyncStore {
    private static final String ALIAS="fr.boussole.famille.sync.v1";
    private static final int MAGIC=0x42534c53, MAX_BYTES=16*1024;
    private SyncStore() { }
    public static final class Session {
        public final String baseUrl, deviceId, childId, childName;
        final String token;
        public final boolean paired, enabled;
        Session(String base,String device,String token,String child,String name,boolean paired,boolean enabled){
            this.baseUrl=base;this.deviceId=device;this.token=token;this.childId=child;this.childName=name;this.paired=paired;this.enabled=enabled;
        }
    }
    private static AtomicFile file(Context context){return new AtomicFile(new File(context.getNoBackupFilesDir(),"sync-session-v1.bin"));}
    public static synchronized Session read(Context context) throws Exception {
        AtomicFile source=file(context);
        if(!source.getBaseFile().exists())return null;
        byte[] encrypted;
        try(FileInputStream input=source.openRead();ByteArrayOutputStream output=new ByteArrayOutputStream()){
            byte[] buffer=new byte[1024];int n;
            while((n=input.read(buffer))!=-1){if(output.size()+n>MAX_BYTES)throw new IOException("Connexion locale endommagée.");output.write(buffer,0,n);}
            encrypted=output.toByteArray();
        }
        if(encrypted.length<36)throw new IOException("Connexion locale endommagée.");
        ByteBuffer bytes=ByteBuffer.wrap(encrypted);
        if(bytes.getInt()!=MAGIC||bytes.getInt()!=1)throw new IOException("Connexion locale incompatible.");
        byte[] nonce=new byte[12];bytes.get(nonce);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,nonce));
        cipher.updateAAD(Arrays.copyOf(encrypted,20));
        byte[] plain=cipher.doFinal(encrypted,20,encrypted.length-20);
        try{
            JSONObject json=new JSONObject(new String(plain,StandardCharsets.UTF_8));
            String base=SyncClient.normalizeBase(json.getString("baseUrl"));
            String device=ReportCrypto.uuid(json.getString("deviceId"));
            String token=json.getString("token");
            if(!token.matches("[A-Za-z0-9_-]{43}"))throw new IOException("Connexion locale invalide.");
            boolean paired=json.getBoolean("paired"), enabled=json.getBoolean("enabled");
            String child=json.getString("childId"),name=json.getString("childName");
            if(paired){ReportCrypto.uuid(child);SyncClient.checkName(name);}
            if(enabled&&!paired)throw new IOException("Connexion locale invalide.");
            return new Session(base,device,token,child,name,paired,enabled);
        }finally{Arrays.fill(plain,(byte)0);}
    }
    /** Commits the generated token BEFORE the first network request; retry reuses this token. */
    public static synchronized Session preparePair(Context context,String base) throws Exception {
        base=SyncClient.normalizeBase(base);
        Session previous=read(context);
        if(previous!=null&&previous.paired)throw new IOException("Retirez d’abord l’ancienne association.");
        if(previous!=null&&previous.baseUrl.equals(base))return previous;
        byte[] random=new byte[32];new SecureRandom().nextBytes(random);
        String token=Base64.encodeToString(random,Base64.URL_SAFE|Base64.NO_PADDING|Base64.NO_WRAP);Arrays.fill(random,(byte)0);
        Session pending=new Session(base,ReportStore.getDeviceId(context),token,"","",false,false);
        write(context,pending);return pending;
    }
    static synchronized Session completePair(Context context,Session pending,String child,String name) throws Exception {
        ReportCrypto.uuid(child);SyncClient.checkName(name);
        Session current=read(context);
        if(current==null||!current.token.equals(pending.token)||!current.baseUrl.equals(pending.baseUrl))throw new IOException("Association annulée.");
        Session paired=new Session(current.baseUrl,current.deviceId,current.token,child,name,true,true);write(context,paired);
        context.getSharedPreferences("sync_status",Context.MODE_PRIVATE).edit().clear().commit();return paired;
    }
    static synchronized boolean same(Context context,Session expected) throws Exception {
        Session current=read(context);return current!=null&&current.paired&&current.enabled&&current.token.equals(expected.token)&&current.baseUrl.equals(expected.baseUrl);
    }
    static synchronized boolean applyPolicyIfCurrent(Context context,Session expected,JSONObject policy) throws Exception {
        if(!same(context,expected))return false;
        RemotePolicy.apply(context,policy);return true;
    }
    static synchronized boolean revokeIfCurrent(Context context,Session expected) throws Exception {
        if(expected==null||!same(context,expected))return false;
        setEnabled(context,false);return true;
    }
    static synchronized void successIfCurrent(Context context,Session expected,String message) throws Exception {
        if(same(context,expected))status(context,message,true);
    }
    static synchronized boolean statusIfCurrent(Context context,Session expected,String message) {
        try{if(expected!=null&&!same(context,expected))return false;status(context,message,false);return true;}
        catch(Exception unavailable){return false;}
    }
    public static synchronized void setEnabled(Context context,boolean enabled) throws Exception {
        Session current=read(context);if(current==null||!current.paired)throw new IOException("Associez d’abord cet appareil.");
        write(context,new Session(current.baseUrl,current.deviceId,current.token,current.childId,current.childName,true,enabled));
    }
    public static synchronized void clear(Context context) throws Exception {
        Session current=null;
        try{current=read(context);}catch(Exception damaged){/* A damaged file can still be removed through the parent screen. */}
        if(current!=null&&current.paired&&current.enabled)setEnabled(context,false);
        RemotePolicy.clear(context);
        AtomicFile target=file(context);target.delete();if(target.getBaseFile().exists())throw new IOException("Impossible de retirer la connexion locale.");
        context.getSharedPreferences("sync_status",Context.MODE_PRIVATE).edit().clear().commit();
        status(context,"Association retirée sur cet appareil.",false);
    }
    public static boolean shouldRun(Context context){try{Session s=read(context);return s!=null&&s.paired&&s.enabled;}catch(Exception unavailable){return false;}}
    public static void status(Context context,String message,boolean success){
        android.content.SharedPreferences.Editor edit=context.getSharedPreferences("sync_status",Context.MODE_PRIVATE).edit()
                .putString("message",message).putLong("last_attempt",System.currentTimeMillis());
        if(success)edit.putLong("last_success",System.currentTimeMillis());edit.apply();
    }
    public static String statusText(Context context){return context.getSharedPreferences("sync_status",Context.MODE_PRIVATE).getString("message","Aucune synchronisation effectuée.");}
    public static long lastSuccess(Context context){return context.getSharedPreferences("sync_status",Context.MODE_PRIVATE).getLong("last_success",0);}
    private static void write(Context context,Session session) throws Exception {
        JSONObject json=new JSONObject().put("baseUrl",session.baseUrl).put("deviceId",session.deviceId).put("token",session.token)
                .put("childId",session.childId).put("childName",session.childName).put("paired",session.paired).put("enabled",session.enabled);
        byte[] plain=json.toString().getBytes(StandardCharsets.UTF_8);
        try{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());byte[] nonce=cipher.getIV();
            if(nonce.length!=12)throw new IOException("Stockage sécurisé indisponible.");
            ByteBuffer output=ByteBuffer.allocate(20+plain.length+16);output.putInt(MAGIC).putInt(1).put(nonce);
            cipher.updateAAD(Arrays.copyOf(output.array(),20));output.put(cipher.doFinal(plain));
            AtomicFile target=file(context);FileOutputStream stream=null;
            try{stream=target.startWrite();stream.write(output.array());target.finishWrite(stream);}
            catch(IOException failure){if(stream!=null)target.failWrite(stream);throw failure;}
        }finally{Arrays.fill(plain,(byte)0);}
    }
    private static SecretKey key() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        java.security.Key existing=store.getKey(ALIAS,null);if(existing instanceof SecretKey)return(SecretKey)existing;
        if(existing!=null)throw new IOException("Clé de connexion incompatible.");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }
}
