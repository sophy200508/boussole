package fr.boussole.famille;

import android.Manifest;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.UserManager;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import javax.net.ssl.HttpsURLConnection;

/** Only the explicitly paired HTTPS endpoint receives reports. No global API key or browser cookie. */
public final class SyncClient {
    public static final String APP_VERSION="0.7.3";
    /** 0.5.1 : adresse proposée à l'association (service de connexion Cloudflare). Le parent peut toujours la modifier. */
    public static final String DEFAULT_BASE_URL="https://boussole-connexion.sophy200583.workers.dev";
    private static final int MAX_RESPONSE=128*1024;
    private static volatile HttpsURLConnection activeConnection;
    private SyncClient(){ }
    public static final class SyncFailure extends Exception {
        public final boolean retry, revoked;
        SyncFailure(String message,boolean retry,boolean revoked){super(message);this.retry=retry;this.revoked=revoked;}
    }
    public static String normalizeBase(String value) throws Exception {
        if(value==null||value.length()>2048)throw new IOException("URL de connexion invalide.");
        URI uri=new URI(value.trim());String path=uri.getRawPath();
        if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getHost().isEmpty()
                ||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null
                ||uri.getPort()==0||uri.getPort()>65535)throw new IOException("Utilisez l’URL HTTPS complète fournie par le site, sans paramètres ni identifiants.");
        if(path==null)path="";
        if(!path.matches("[A-Za-z0-9_./~\\-]*"))throw new IOException("Chemin de connexion invalide.");
        for(String part:path.split("/"))if(part.equals(".")||part.equals(".."))throw new IOException("Chemin de connexion invalide.");
        while(path.endsWith("/"))path=path.substring(0,path.length()-1);
        return new URI("https",null,uri.getHost().toLowerCase(java.util.Locale.ROOT),uri.getPort(),path,null,null).toASCIIString();
    }
    static void checkName(String value) throws IOException {
        if(value==null||value.trim().isEmpty()||value.length()>80)throw new IOException("Profil reçu invalide.");
        for(int i=0;i<value.length();i++){
            char c=value.charAt(i);
            if((c<32&&c!='\n'&&c!='\r'&&c!='\t')||c==127)throw new IOException("Profil reçu invalide.");
            if(Character.isHighSurrogate(c)){if(i+1>=value.length()||!Character.isLowSurrogate(value.charAt(++i)))throw new IOException("Profil reçu invalide.");}
            else if(Character.isLowSurrogate(c))throw new IOException("Profil reçu invalide.");
        }
    }
    public static synchronized void pair(Context context,String base,String code) throws Exception {
        if(code==null||code.trim().isEmpty()||code.length()>128)throw new IOException("Saisissez le code d’association fourni par le site.");
        if(!SyncJobService.notificationsAllowed(context))throw new IOException("Autorisez les notifications avant l’association automatique.");
        SyncStore.Session pending=SyncStore.preparePair(context,base);
        SyncStore.status(context,"Association en cours…",false);
        JSONObject body=new JSONObject().put("code",code.trim()).put("deviceId",pending.deviceId).put("deviceToken",pending.token);
        JSONObject reply=post(pending.baseUrl+"/pair",body,null,true);
        String child=reply.getString("childId"),name=reply.getString("childName");
        ReportCrypto.uuid(child);checkName(name);
        JSONObject policy=reply.getJSONObject("policy");
        SyncStore.Session paired=SyncStore.completePair(context,pending,child,name);
        try{
            if(!SyncStore.applyPolicyIfCurrent(context,paired,policy))return;
            SyncStore.status(context,"Appareil associé. Première synchronisation en attente d’Android et du réseau.",false);
        }catch(RuntimeException invalidPolicy){
            SyncStore.status(context,"Appareil associé ; règles reçues invalides. Une nouvelle synchronisation est nécessaire.",false);
        }
        SyncJobService.schedule(context);SyncJobService.requestNow(context);SyncJobService.showNotification(context);
    }
    public static void synchronize(Context context) throws SyncFailure { synchronize(context,true); }
    /** freshLocation=false : pas de nouvelle mesure de position (retrait de la protection, temps limité), dernière position connue seulement. */
    public static synchronized void synchronize(Context context,boolean freshLocation) throws SyncFailure {
        SyncStore.Session session=null;
        try{
            UserManager users=context.getSystemService(UserManager.class);
            if(users==null||!users.isUserUnlocked())throw new SyncFailure("Déverrouillez une première fois l’appareil après son redémarrage.",true,false);
            session=SyncStore.read(context);
            if(session==null||!session.paired||!session.enabled)return;
            if(!SyncJobService.notificationsAllowed(context))throw new SyncFailure("Synchronisation en pause : les notifications Boussole doivent être autorisées.",false,false);
            interrupted();SyncJobService.showNotification(context);
            SyncStore.status(context,"Synchronisation en cours…",false);
            JSONObject report=ReportStore.collect(context,session.childName,session.childId);
            if(!session.deviceId.equals(report.getString("deviceId")))throw new SyncFailure("L’identité de cet appareil a changé. Refaites l’association.",false,false);
            ReportStore.saveReport(context,report);
            interrupted();if(!SyncStore.same(context,session))return;
            if(!SyncJobService.notificationsAllowed(context))throw new SyncFailure("Rapport local conservé. Transmission suspendue car les notifications ont été désactivées.",false,false);
            JSONObject status=new JSONObject().put("appVersion",APP_VERSION).put("lastPolicyRevision",RemotePolicy.revision(context))
                    .put("callIncomingRole",hasRole(context,RoleManager.ROLE_CALL_SCREENING))
                    .put("callOutgoingRole",hasRole(context,RoleManager.ROLE_CALL_REDIRECTION))
                    .put("contactsPermission",context.checkSelfPermission(Manifest.permission.READ_CONTACTS)==PackageManager.PERMISSION_GRANTED)
                    .put("notifications",SyncJobService.notificationsAllowed(context)).put("accessibilityEnabled",accessibilityEnabled(context))
                    .put("uninstallProtection",UninstallProtection.state(context)); // 0.5.0 : off, active ou removed
            // 0.3.0 : état des limites horaires. Les minutes du jour ne sont transmises que si le parent a activé des limites.
            ScreenTime.Status screenTime=ScreenTime.status(context);
            status.put("usageAccess",screenTime.usageAccess).put("deviceTimezone",screenTime.deviceTimezone).put("screenTimeState",screenTime.state);
            if(screenTime.enabled&&screenTime.minutesToday>=0)status.put("screenTimeMinutesToday",screenTime.minutesToday).put("screenTimeDate",screenTime.date);
            // 0.6.0 : dernière position et état de l’autorisation, seulement si le parent a activé la localisation (règles v3).
            if(RemotePolicy.isLocationEnabled(context)){try{JSONObject location=DeviceLocation.status(context,freshLocation);if(location!=null)status.put("location",location);}catch(RuntimeException ignored){}}
            // 0.7.0 : demande de temps en plus en attente et fin du temps en plus en cours, seulement si le site les accepte (règles v4).
            if(RemotePolicy.supportsExtraTime(context)){try{JSONObject request=ExtraTime.statusJson(context);if(request!=null)status.put("timeRequest",request);long extraUntil=ExtraTime.activeUntil(context);if(extraUntil>0)status.put("extraTimeUntil",extraUntil);}catch(RuntimeException ignored){}}
            interrupted();
            JSONObject body=new JSONObject().put("deviceId",session.deviceId).put("report",report).put("status",status).put("apps",launchableApps(context));
            interrupted();if(!SyncStore.same(context,session))return;
            if(!SyncJobService.notificationsAllowed(context))throw new SyncFailure("Transmission suspendue : les notifications ont été désactivées.",false,false);
            JSONObject response=post(session.baseUrl+"/sync",body,session.token,false);
            if(!Boolean.TRUE.equals(response.opt("ok")))throw new SyncFailure("Le serveur n’a pas confirmé la réception. Nouvelle tentative prévue.",true,false);
            interrupted();if(!SyncStore.same(context,session))return;
            String before=RemotePolicy.stamp(context);
            try{if(!SyncStore.applyPolicyIfCurrent(context,session,response.getJSONObject("policy")))return;}
            catch(Exception invalidPolicy){throw new SyncFailure("Rapport reçu par le parent, mais nouvelles règles invalides. Les dernières règles valides restent appliquées.",true,false);}
            // Le rapport part avant la réception des règles : un court passage supplémentaire confirme au parent la révision appliquée.
            // 0.7.0 : la réponse du parent à une demande de temps en plus est appliquée une seule fois (horloge du serveur pour son âge).
            boolean extraChanged=false;try{extraChanged=ExtraTime.receive(context,response.optLong("serverTime",0));}catch(RuntimeException ignored){}
            if(extraChanged||!before.equals(RemotePolicy.stamp(context)))SyncJobService.requestAck(context);
            if(extraChanged)GrantNotice.afterSync(context); // 0.7.1 : l’enfant est prévenu même si l’écran de pause est fermé.
            SyncStore.successIfCurrent(context,session,"Rapport transmis et règles actualisées. Révision "+RemotePolicy.revision(context)+".");
            SyncJobService.showNotification(context);
        }catch(SyncFailure failure){
            if(failure.revoked){
                try{if(!SyncStore.revokeIfCurrent(context,session))return;}catch(Exception unavailable){return;}
                SyncStore.status(context,failure.getMessage(),false);SyncJobService.cancel(context);
            }else{
                if(!SyncStore.statusIfCurrent(context,session,failure.getMessage()))return;
            }
            throw failure;
        }catch(InterruptedIOException cancelled){
            Thread.currentThread().interrupt();throw new SyncFailure("Synchronisation interrompue. Nouvelle tentative prévue.",true,false);
        }catch(IOException networkOrStorage){
            String message="Connexion ou stockage indisponible. Le dernier rapport local et les règles sont conservés ; nouvel essai automatique.";
            if(!SyncStore.statusIfCurrent(context,session,message))return;
            throw new SyncFailure(message,true,false);
        }catch(Exception unavailable){
            String message="Synchronisation non terminée. Vérifiez le déverrouillage, les autorisations et l’association.";
            if(!SyncStore.statusIfCurrent(context,session,message))return;
            throw new SyncFailure(message,true,false);
        }
    }
    public static boolean hasRole(Context context,String role){
        try{RoleManager manager=context.getSystemService(RoleManager.class);return manager!=null&&manager.isRoleAvailable(role)&&manager.isRoleHeld(role);}catch(RuntimeException unavailable){return false;}
    }
    public static boolean accessibilityEnabled(Context context){
        try{String enabled=Settings.Secure.getString(context.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if(enabled==null)return false;ComponentName expected=new ComponentName(context,AppBlockAccessibilityService.class);
            for(String item:enabled.split(":")){ComponentName actual=ComponentName.unflattenFromString(item);if(expected.equals(actual))return true;}
        }catch(RuntimeException unavailable){return false;}return false;
    }
    private static JSONArray launchableApps(Context context){
        Map<String,String> apps=new TreeMap<>();
        Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for(ResolveInfo item:context.getPackageManager().queryIntentActivities(launcher,0)){
            try{
            if(item.activityInfo==null)continue;String name=item.activityInfo.packageName;
            if(name==null||name.length()>160||!name.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+"))continue;
            if(RemotePolicy.isProtectedPackage(context,name))continue;
            String label=label(item.loadLabel(context.getPackageManager()),name);apps.put(name,label);
            }catch(RuntimeException disappeared){/* A removed or inaccessible app must not block report sync. */}
        }
        JSONArray array=new JSONArray();
        for(Map.Entry<String,String> entry:apps.entrySet()){
            if(array.length()>=300)break;
            try{array.put(new JSONObject().put("packageName",entry.getKey()).put("label",entry.getValue()));}catch(Exception ignored){}
        }
        return array;
    }
    /** Nom d’application borné et sans caractère de contrôle ; aussi utilisé pour le détail d’usage (ReportStore). */
    static String label(CharSequence raw,String fallback){
        if(raw==null)return fallback.substring(0,Math.min(100,fallback.length()));String source=raw.toString();StringBuilder result=new StringBuilder();
        for(int i=0;i<source.length();){int cp=source.codePointAt(i);i+=Character.charCount(cp);if(Character.isISOControl(cp)||cp>=0xd800&&cp<=0xdfff)continue;if(result.length()+Character.charCount(cp)>100)break;result.appendCodePoint(cp);}
        String value=result.toString().trim();return value.isEmpty()?fallback.substring(0,Math.min(100,fallback.length())):value;
    }
    private static void interrupted() throws InterruptedIOException {if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();}
    public static void cancelTransfer(){HttpsURLConnection connection=activeConnection;if(connection!=null)connection.disconnect();}
    private static JSONObject post(String destination,JSONObject payload,String token,boolean pairing) throws Exception {
        interrupted();HttpsURLConnection connection=(HttpsURLConnection)new URL(destination).openConnection();byte[] request=payload.toString().getBytes(StandardCharsets.UTF_8);
        try{
            if(request.length>ReportCrypto.MAX_PLAINTEXT_BYTES+256*1024)throw new IOException("Rapport trop volumineux.");
            activeConnection=connection;
            connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15000);connection.setReadTimeout(20000);
            connection.setUseCaches(false);connection.setRequestMethod("POST");connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type","application/json; charset=utf-8");connection.setRequestProperty("Accept","application/json");
            if(token!=null)connection.setRequestProperty("Authorization","Bearer "+token);
            connection.setFixedLengthStreamingMode(request.length);
            try(OutputStream out=connection.getOutputStream()){out.write(request);}
            int code=connection.getResponseCode();
            if(code<200||code>=300){
                if(!pairing&&(code==401||code==403))throw new SyncFailure("Association refusée ou révoquée. La synchronisation est arrêtée ; refaites l’association avec le parent.",false,true);
                if(pairing&&(code==400||code==401||code==403||code==404||code==409||code==410))throw new SyncFailure("Code d’association invalide, expiré ou déjà utilisé. Vérifiez l’URL et demandez un nouveau code au parent.",false,false);
                if(code>=300&&code<400)throw new SyncFailure("L’URL redirige vers une autre adresse. Copiez l’URL de connexion exacte fournie par le site.",false,false);
                if(code==413)throw new SyncFailure("Le serveur refuse la taille de ce rapport. Contactez le parent avant de réessayer.",false,false);
                throw new SyncFailure(code==429?"Trop de demandes. Nouvelle tentative avec un délai progressif.":"Serveur indisponible. Nouvelle tentative prévue.",code==429||code>=500,false);
            }
            byte[] bytes;
            try(InputStream input=connection.getInputStream();ByteArrayOutputStream result=new ByteArrayOutputStream()){
                byte[] block=new byte[4096];int n;
                while((n=input.read(block))!=-1){interrupted();if(result.size()+n>MAX_RESPONSE)throw new IOException("Réponse serveur trop volumineuse.");result.write(block,0,n);}bytes=result.toByteArray();
            }
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            int depth=0;boolean quote=false,escape=false;
            for(int i=0;i<text.length();i++){char c=text.charAt(i);if(quote){if(escape)escape=false;else if(c=='\\')escape=true;else if(c=='"')quote=false;}else if(c=='"')quote=true;else if(c=='{'||c=='['){if(++depth>8)throw new IOException("Réponse serveur invalide.");}else if(c=='}'||c==']')depth--;}
            JSONTokener parser=new JSONTokener(text);Object value=parser.nextValue();if(!(value instanceof JSONObject)||parser.nextClean()!=0)throw new IOException("Réponse serveur invalide.");return(JSONObject)value;
        }finally{Arrays.fill(request,(byte)0);if(activeConnection==connection)activeConnection=null;connection.disconnect();}
    }
}
