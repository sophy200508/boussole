package fr.boussole.famille;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Visible enrolment and automatic family sync, with a separate parent PIN. */
public class MainActivity extends Activity {
    private static final int INK=Color.rgb(29,51,57), TEAL=Color.rgb(23,99,93), MUTED=Color.rgb(88,111,117);
    private static final int EXPORT=41, IMPORT=42, NOTIFICATIONS=44, PROTECTION=45, LOCATION=46, LOCATION_ALWAYS=47;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private LinearLayout content;
    private SharedPreferences prefs;
    private String page="home";
    private JSONObject activeReport;
    private byte[] pendingExport;
    private boolean busy=false;
    private Runnable afterNotification;
    private boolean parentUnlocked=false;
    private boolean locationPending=false;
    private int uiGeneration=0;
    private final List<AlertDialog> protectedDialogs=new ArrayList<>();
    private TextView syncStatus;
    private final android.os.Handler statusHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable statusRefresh=new Runnable(){public void run(){if(syncStatus!=null)syncStatus.setText(syncStatusText());statusHandler.postDelayed(this,3000);}};
    private android.window.OnBackInvokedCallback backCallback;
    private int shown=50;
    private String filter="", reportTab="calls", direction="all";

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_SECURE,WindowManager.LayoutParams.FLAG_SECURE);
        prefs=getSharedPreferences("boussole_ui",MODE_PRIVATE);
        SyncJobService.createChannel(this);
        if(SyncStore.shouldRun(this))SyncJobService.schedule(this);
        if(android.os.Build.VERSION.SDK_INT>=33){
            backCallback=this::handleBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,backCallback);
        }
        home();
    }
    @Override protected void onResume() {
        super.onResume();
        statusHandler.removeCallbacks(statusRefresh);statusHandler.post(statusRefresh);
        // Retour des réglages de position : nouvel état affiché, et position transmise dès que tout est autorisé.
        if(locationPending&&!busy){locationPending=false;if(DeviceLocation.OK.equals(DeviceLocation.localState(this)))syncSoon();if(page.equals("home")){home();return;}}
        if(!parentUnlocked&&!page.equals("home")&&!page.equals("limits")&&!page.equals("time")){home();return;}
        if(!busy && page.equals("device")) device();
        else if(!busy && page.equals("rules")) rules();
        else if(!busy && page.equals("time")) time();
    }
    @Override protected void onStop(){uiGeneration++;parentUnlocked=false;for(AlertDialog dialog:new ArrayList<>(protectedDialogs))dialog.dismiss();protectedDialogs.clear();statusHandler.removeCallbacks(statusRefresh);super.onStop();}
    @Override protected void onDestroy() {
        if(android.os.Build.VERSION.SDK_INT>=33&&backCallback!=null)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        statusHandler.removeCallbacks(statusRefresh);worker.shutdownNow(); erasePendingExport(); super.onDestroy();
    }
    // Only the legacy Android 10–12 path; newer Android uses the registered platform callback.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() { handleBack(); }
    private void handleBack(){if(busy)return;if(page.equals("home"))finish();else home();}

    private void ui(Runnable action){runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())action.run();else erasePendingExport();});}
    private int dp(float x){return Math.round(x*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView text(String value,int size,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setLineSpacing(dp(3),1f);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private void frame(String current,String title,String subtitle){
        page=current;
        syncStatus=null;
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(Color.rgb(245,247,248));
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(android.os.Build.VERSION.SDK_INT>=30){android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);}
            else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout header=new LinearLayout(this);header.setGravity(android.view.Gravity.CENTER_VERTICAL);header.setPadding(dp(20),dp(12),dp(20),dp(10));
        TextView logo=text("boussole.",26,TEAL,true);header.addView(logo,new LinearLayout.LayoutParams(0,-2,1));
        if(!current.equals("home")){Button back=button("Accueil",this::home,false);header.addView(back);}
        root.addView(header);ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(20),dp(8),dp(20),dp(30));
        TextView badge=text("ANDROID · VERSION "+SyncClient.APP_VERSION+" D’ESSAI",12,MUTED,true);badge.setLetterSpacing(.1f);content.addView(badge);
        TextView h=text(title,28,INK,true);h.setPadding(0,dp(14),0,dp(8));content.addView(h);
        if(!subtitle.isEmpty()){TextView sub=text(subtitle,16,MUTED,false);sub.setPadding(0,0,0,dp(18));content.addView(sub);}
        scroll.addView(content);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
    }
    private LinearLayout card(String heading,String body){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(18),dp(17),dp(18),dp(17));box.setBackground(bg(Color.WHITE,16));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,0,0,dp(14));content.addView(box,lp);
        if(!heading.isEmpty())box.addView(text(heading,19,INK,true));
        if(!body.isEmpty()){TextView t=text(body,15,MUTED,false);t.setPadding(0,dp(9),0,dp(6));box.addView(t);}return box;
    }
    private Button button(String label,Runnable click,boolean primary){
        Button b=new Button(this);b.setText(label);b.setTextSize(14);b.setAllCaps(false);b.setMinHeight(dp(48));b.setTextColor(primary?Color.WHITE:TEAL);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary?TEAL:Color.rgb(232,242,238)));
        b.setOnClickListener(v->{if(!busy)click.run();});return b;
    }
    private void action(LinearLayout box,String label,Runnable click,boolean primary){Button b=button(label,click,primary);LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(9);box.addView(b,p);}
    private AlertDialog.Builder dialog(){
        return new AlertDialog.Builder(MainActivity.this){
            @Override public AlertDialog create(){AlertDialog d=super.create();protectedDialogs.add(d);d.setOnDismissListener(ignored->protectedDialogs.remove(d));return d;}
            @Override public AlertDialog show(){AlertDialog d=create();d.show();return d;}
        };
    }
    private void note(String value){TextView t=text(value,14,MUTED,false);t.setPadding(dp(4),dp(6),dp(4),dp(16));content.addView(t);}
    private void message(String title,String body){if(!isFinishing())dialog().setTitle(title).setMessage(body).setPositiveButton("Compris",null).show();}
    private EditText input(String hint,int type){EditText e=new EditText(this);e.setHint(hint);e.setTextSize(16);e.setInputType(type);e.setMinHeight(dp(52));e.setPadding(dp(10),dp(10),dp(10),dp(10));return e;}
    private LinearLayout dialogBody(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setPadding(dp(24),dp(8),dp(24),dp(8));return l;}
    private boolean permitted(String permission){return checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;}
    private String date(long millis){return DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT,Locale.FRANCE).format(new Date(millis));}
    private String minutes(long millis){return (millis/60000)+" min";}
    private SyncStore.Session session(){try{return SyncStore.read(this);}catch(Exception e){SyncStore.status(this,"Connexion locale inaccessible. Déverrouillez l’appareil ou refaites l’association dans les réglages parent.",false);return null;}}
    private String childName(){SyncStore.Session s=session();return s!=null&&s.paired?s.childName:prefs.getString("child_name","");}
    private String childId(){SyncStore.Session s=session();return s!=null&&s.paired?s.childId:prefs.getString("child_id","");}
    private String syncStatusText(){long success=SyncStore.lastSuccess(this);return SyncStore.statusText(this)+(success>0?"\nDernière réception confirmée : "+date(success):"\nAucune réception confirmée pour l’instant.");}
    private void home(){
        activeReport=null;filter="";reportTab="calls";direction="all";
        frame("home","À chacun ses repères.","Cet appareil Android peut transmettre ses rapports au compte parent, consultable depuis l’iPhone.");
        SyncStore.Session s=session();boolean paired=s!=null&&s.paired;
        LinearLayout device=card(paired?"L’appareil de "+s.childName:"Associer cet appareil",paired?(s.enabled?"Synchronisation automatique activée.":"Synchronisation automatique en pause."):"Le parent ouvre Boussole sur son iPhone et génère un code. L’association se fait une seule fois sur cet appareil.");
        syncStatus=text(syncStatusText(),14,MUTED,false);device.addView(syncStatus);
        if(paired){
            action(device,"Demander une actualisation",()->{if(!SyncStore.shouldRun(this)){message("Synchronisation en pause","Le parent peut la réactiver dans les réglages.");return;}if(!SyncJobService.notificationsAllowed(this)){message("Notifications nécessaires","Le parent doit autoriser les notifications Boussole pour que le suivi reste visible.");return;}SyncStore.status(this,"Actualisation demandée. En attente du réseau et de l’exécution par Android.",false);SyncJobService.requestNow(this);SyncJobService.showNotification(this);home();},true);
            action(device,"Accès et réglages parent",()->guard(this::connectionSettings),false);
        }else action(device,"Associer avec le code du parent",()->guard(()->ensureNotifications(this::pairDialog)),true);
        boolean detail=ReportStore.appUsageNoticeSeen(this);
        if(paired&&!detail){
            LinearLayout news=card("Nouveauté de la version 0.4","Boussole peut maintenant transmettre au parent la durée d’utilisation de chaque application, jour par jour, sur 7 jours (par exemple : YouTube, 42 min mardi). Seuls le nom de l’application et sa durée sont transmis : jamais ce qui est regardé, écrit ou recherché dans l’application. Ce détail n’est pas envoyé tant que ce message n’a pas été lu ici, parent et enfant ensemble."+(ReportStore.hasUsageAccess(this)?"":" Il nécessite aussi l’accès aux statistiques d’utilisation, à autoriser dans Accès et réglages parent."));
            action(news,"J’ai compris, activer ce détail",()->{if(!ReportStore.acknowledgeAppUsageNotice(this)){message("Enregistrement impossible","Réessayez après avoir déverrouillé l’appareil.");return;}if(SyncStore.shouldRun(this)&&SyncJobService.notificationsAllowed(this))SyncJobService.requestNow(this);home();},true);
        }
        LinearLayout time=card("Temps d’écran",timeSummary());
        action(time,"Voir les limites horaires",this::time,false);
        if(paired)locationCard();
        LinearLayout scope=card("Un suivi visible","Seuls les appels émis, les SMS accessibles et le temps YouTube autorisés sur cet appareil sont transmis, avec l’état des accès Android et le fuseau horaire de l’appareil. "+(detail||!paired?"La durée d’utilisation de chaque application (nom et durée, jour par jour sur 7 jours, jamais le contenu) est aussi transmise lorsque les statistiques d’utilisation sont autorisées. ":"La durée d’utilisation par application n’est pas transmise tant que la nouveauté ci-dessus n’a pas été validée. ")+"Si le parent active des limites horaires, le nombre de minutes d’écran comptées aujourd’hui est aussi transmis. La liste des applications lançables sert à afficher leurs noms dans l’espace parent. L’état de la protection contre la désinstallation est aussi transmis. Si le parent active la localisation, la dernière position du téléphone (pas un historique) et l’état de l’autorisation de localisation sont aussi transmis. Quand une limite met une application en pause, l’enfant peut demander du temps en plus depuis l’écran de pause : la durée souhaitée, l’heure et le nom de l’application sont alors transmis, ainsi que l’heure de fin du temps en plus accordé. Une notification indique le suivi activé.");
        action(scope,"Comprendre les limites",this::limits,false);
        if(!paired)action(scope,"Réglages parent et anciennes copies",()->guard(this::connectionSettings),false);
        note("Cadence demandée : 15 minutes. Android, le réseau, l’économie d’énergie et la mise en veille Samsung peuvent retarder les mises à jour. Le suivi n’est pas instantané.");
    }
    private void nameDialog(){
        LinearLayout box=dialogBody();EditText name=input("Prénom de l’enfant",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_WORDS);name.setText(childName());name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});box.addView(name);
        box.addView(text("Ce prénom désigne l’utilisateur de ce téléphone. Présentez-lui les informations recueillies avant d’activer les accès.",15,MUTED,false));
        AlertDialog d=dialog().setTitle("Profil de cet appareil").setView(box).setNegativeButton("Annuler",null).setPositiveButton("Enregistrer",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{String n=name.getText().toString().trim();if(n.isEmpty()){name.setError("Saisissez un prénom.");return;}String id=childId().isEmpty()?UUID.randomUUID().toString():childId();prefs.edit().putString("child_name",n).putString("child_id",id).apply();d.dismiss();device();}));d.show();
    }
    private void device(){
        if(childName().isEmpty()){home();return;}
        frame("device","L’appareil de "+childName(),"Les accès sont accordés sur ce téléphone. Une permission refusée reste visible et n’empêche pas les autres fonctions.");
        LinearLayout permissions=card("Choisir les données du rapport","Lorsque la synchronisation est activée, les données autorisées ci-dessous sont transmises automatiquement au compte parent associé. Refuser un accès laisse les autres fonctions disponibles.");
        action(permissions,"Appels émis · "+(permitted(Manifest.permission.READ_CALL_LOG)?"autorisé":"non autorisé"),()->permission(Manifest.permission.READ_CALL_LOG,"Appels émis","Lire le numéro, la date et la durée des appels téléphoniques émis des 30 derniers jours. Aucun audio n’est enregistré."),false);
        action(permissions,"SMS · "+(permitted(Manifest.permission.READ_SMS)?"autorisé":"non autorisé"),()->permission(Manifest.permission.READ_SMS,"SMS reçus et envoyés","Lire le contenu, l’interlocuteur et la date des SMS conservés sur ce téléphone sur les 30 derniers jours. Cela exclut les conversations WhatsApp, Signal, Instagram et les messages effacés."),false);
        action(permissions,"Statistiques d’utilisation · "+(ReportStore.hasUsageAccess(this)?"autorisées":"non autorisées"),()->dialog().setTitle("Temps d’utilisation").setMessage("Autorisez l’accès aux statistiques d’utilisation dans les réglages Android. Boussole en extrait le temps d’utilisation de YouTube et la durée d’utilisation de chaque application, jour par jour sur 7 jours : nom de l’application et durée, jamais les titres des vidéos ni le contenu des applications. Ces durées sont transmises au parent. Si le parent active des limites horaires, Boussole s’en sert aussi sur cet appareil pour appliquer ces limites, et transmet le total de minutes d’écran du jour.").setNegativeButton("Annuler",null).setPositiveButton("Ouvrir les réglages",(d,w)->openSettings(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))).show(),false);
        action(permissions,"Position · "+(RemotePolicy.isLocationEnabled(this)?locationLabel(DeviceLocation.localState(this)):"non demandée par le parent"),()->{if(!RemotePolicy.isLocationEnabled(this)){message("Localisation non activée","Le parent n’a pas activé la localisation dans son espace : la position de ce téléphone n’est ni lue ni transmise. Une fois la localisation activée, l’explication et la demande d’autorisation apparaîtront ici et sur l’accueil.");return;}locationStep(DeviceLocation.localState(this));},false);
        LinearLayout calls=card("Règles du parent","Le parent choisit les règles dans son espace. Leur application nécessite les accès Android correspondants sur cet appareil.");
        action(calls,"Configurer le blocage",()->guard(this::rules),false);
        SyncStore.Session s=session();if(s==null||!s.paired)action(calls,"Modifier le prénom local",()->guard(this::nameDialog),false);
        action(calls,"Autorisations de l’application",()->openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))),false);
        LinearLayout collect=card("Copie locale facultative","Jusqu’à 1 000 appels émis et 1 000 SMS. Un export chiffré manuel reste disponible en complément de la synchronisation.");
        action(collect,"Préparer une copie locale",()->guard(this::collect),false);
        note("L’installation privée ne garantit pas l’accès aux SMS ou aux appels. Android peut refuser ces permissions selon le téléphone et son installateur. L’application indique ce refus, sans contourner les protections.");
    }
    private void permission(String value,String title,String detail){
        dialog().setTitle(title).setMessage(detail+"\n\nVous pourrez révoquer cet accès dans les réglages Android.").setNegativeButton("Annuler",null).setPositiveButton(permitted(value)?"Gérer l’accès":"Autoriser",(d,w)->{
            if(permitted(value))openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
            else requestPermissions(new String[]{value},20);
        }).show();
    }
    // ---- 0.6.0 : localisation (dernière position seule, expliquée à l’enfant avant toute demande Android) ----
    private void locationCard(){
        if(!RemotePolicy.isLocationEnabled(this)){card("Localisation","Le parent n’a pas activé la localisation : la position de ce téléphone n’est ni lue ni transmise.");return;}
        String state=DeviceLocation.localState(this);DeviceLocation.Fix last=DeviceLocation.last(this);
        String body="Le parent a activé la localisation. À chaque synchronisation (environ toutes les 15 minutes, sans garantie : la veille Android peut la retarder), Boussole lit la position du téléphone et transmet au parent seulement la dernière : latitude, longitude, précision et heure. Pas d’historique des trajets, pas de suivi en direct, pas d’adresse calculée par Boussole.\n\nÉtat : "+locationLabel(state)+"."+(DeviceLocation.OK.equals(state)&&!DeviceLocation.precise(this)?" Position approximative seulement : choisissez « Utiliser la position exacte » dans les autorisations de Boussole.":"")+(last==null?"\nAucune position lue pour l’instant.":"\nDernière position lue le "+date(last.capturedAt)+" : "+String.format(Locale.ROOT,"%.5f, %.5f",last.latitude,last.longitude)+" (précision d’environ "+last.accuracyMeters+" m).");
        LinearLayout box=card("Localisation",body);
        action(box,locationButton(state),()->locationStep(DeviceLocation.localState(this)),!DeviceLocation.OK.equals(state));
    }
    private String locationLabel(String state){
        if(DeviceLocation.OK.equals(state))return DeviceLocation.precise(this)?"autorisée (toujours, position exacte)":"autorisée (toujours, position approximative)";
        if(DeviceLocation.DENIED.equals(state))return "non autorisée";
        if(DeviceLocation.OFF.equals(state))return "localisation du téléphone coupée";
        if(DeviceLocation.BACKGROUND.equals(state))return "autorisée seulement pendant l’utilisation";
        return "indisponible";
    }
    private String locationButton(String state){
        if(DeviceLocation.DENIED.equals(state))return "Autoriser la localisation";
        if(DeviceLocation.OFF.equals(state))return "Activer la localisation du téléphone";
        if(DeviceLocation.BACKGROUND.equals(state))return "Autoriser « Toujours »";
        return "Gérer l’accès à la position";
    }
    private void locationStep(String state){
        if(DeviceLocation.DENIED.equals(state))askLocation();
        else if(DeviceLocation.OFF.equals(state))dialog().setTitle("Localisation coupée").setMessage("La localisation de ce téléphone est coupée : aucune position ne peut être lue. Les réglages Android vont s’ouvrir pour la réactiver.").setNegativeButton("Annuler",null).setPositiveButton("Ouvrir les réglages",(d,w)->{locationPending=true;openSettings(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));}).show();
        else if(DeviceLocation.BACKGROUND.equals(state))askLocationAlways();
        else dialog().setTitle("Accès à la position").setMessage("Boussole a l’autorisation « Toujours autoriser ». Vous pouvez la retirer à tout moment dans les autorisations de Boussole ; le parent verra alors « localisation non autorisée ».").setNegativeButton("Fermer",null).setPositiveButton("Ouvrir les autorisations",(d,w)->{locationPending=true;openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}).show();
    }
    private void askLocation(){
        dialog().setTitle("Position du téléphone").setMessage("Le parent a activé la localisation. Boussole lira la position de ce téléphone pendant chaque synchronisation et transmettra uniquement la dernière (pas d’historique, pas de suivi en direct).\n\nDans la fenêtre d’Android, choisissez « Position exacte » pour une position à la rue près, puis autorisez. À l’étape suivante, choisissez « Toujours autoriser » : sans cela, Android ne donne pas la position quand Boussole est fermée.\n\nVous pourrez révoquer cet accès dans les réglages Android.").setNegativeButton("Annuler",null).setPositiveButton("Continuer",(d,w)->requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},LOCATION)).show();
    }
    private void askLocationAlways(){
        dialog().setTitle("Toujours autoriser").setMessage("Pour que la position parte aussi quand Boussole est fermée, Android demande « Toujours autoriser ». "+(android.os.Build.VERSION.SDK_INT>=30?"Android va ouvrir la page Position de Boussole : choisissez « Toujours autoriser », puis revenez ici.":"Choisissez « Toujours autoriser » dans la fenêtre suivante.")+" Boussole ne lit la position que pendant les synchronisations : aucun suivi en direct.").setNegativeButton("Plus tard",null).setPositiveButton("Continuer",(d,w)->{locationPending=true;requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},LOCATION_ALWAYS);}).show();
    }
    private void locationResult(int code,int[] results){
        boolean granted=false;for(int r:results)if(r==PackageManager.PERMISSION_GRANTED)granted=true;
        if(!busy){if(page.equals("home"))home();else if(parentUnlocked&&page.equals("device"))device();}
        if(code==LOCATION){
            if(!granted)message("Localisation non autorisée","Aucune position n’est lue ni transmise ; le parent verra « localisation non autorisée ». Vous pourrez l’autoriser plus tard depuis l’accueil de Boussole.");
            else if(!DeviceLocation.always(this))askLocationAlways();
            else syncSoon();
        }else if(DeviceLocation.always(this)){locationPending=false;syncSoon();message("Localisation autorisée","La dernière position sera transmise au parent à la prochaine synchronisation.");}
    }
    private void syncSoon(){try{if(SyncStore.shouldRun(this)&&SyncJobService.notificationsAllowed(this))SyncJobService.requestNow(this);}catch(Exception ignored){}}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results){super.onRequestPermissionsResult(code,permissions,results);if(code==LOCATION||code==LOCATION_ALWAYS){locationResult(code,results);return;}if(code==NOTIFICATIONS){Runnable next=afterNotification;afterNotification=null;if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED&&next!=null){if(parentUnlocked)next.run();else guard(next);}else message("Notifications non autorisées","La synchronisation automatique reste désactivée. Les notifications rendent le suivi visible sur cet appareil.");return;}if(!parentUnlocked)home();else if(page.equals("rules"))rules();else device();if(results.length>0&&results[0]!=PackageManager.PERMISSION_GRANTED)message("Accès non accordé","Aucune donnée de cette catégorie ne sera lue. Si Android refuse l’accès sans vous proposer de choix, cette installation ne permet peut-être pas cette permission restreinte.");}
    private void guard(Runnable action){
        pinDialog(!ParentPin.isSet(this),action);
    }
    private void pinDialog(boolean create,Runnable action){
        final int generation=uiGeneration;
        LinearLayout box=dialogBody();box.addView(text(create?"Le parent choisit un code d’au moins 6 chiffres, différent du code de déverrouillage de l’enfant.":"Saisissez le code parent Boussole. Cinq essais incorrects entraînent une attente de cinq minutes.",15,MUTED,false));
        EditText pin=input("Code parent",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);pin.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);pin.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(64)});box.addView(pin);
        EditText repeat=input("Confirmer le code",InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD);if(create)box.addView(repeat);
        AlertDialog dialog=dialog().setTitle(create?"Créer le code parent":"Accès parent").setView(box).setNegativeButton("Annuler",null).setPositiveButton("Continuer",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{String value=pin.getText().toString();if(!value.matches("[0-9]{6,64}")){pin.setError("Au moins 6 chiffres.");return;}if(create&&!value.equals(repeat.getText().toString())){repeat.setError("Les codes diffèrent.");return;}pin.setText("");repeat.setText("");dialog.dismiss();busy=true;worker.execute(()->{
            boolean ok=false,locked=false;
            try{if(create){ParentPin.setPin(this,value);ok=true;}else ok=ParentPin.verify(this,value);}catch(Exception ignored){}
            if(!ok)try{locked=ParentPin.lockedUntil(this)>System.currentTimeMillis();}catch(Exception ignored){}
            boolean accepted=ok,waiting=locked;
            ui(()->{busy=false;if(generation!=uiGeneration){home();return;}if(accepted){parentUnlocked=true;action.run();}else message("Accès parent refusé",waiting?"Trop d’essais incorrects. Patientez cinq minutes avant de réessayer.":"Code incorrect ou stockage sécurisé indisponible.");});
        });}));dialog.show();
    }
    private void ensureNotifications(Runnable next){
        if(SyncJobService.notificationsAllowed(this)){next.run();return;}
        if(android.os.Build.VERSION.SDK_INT>=33&&!permitted(Manifest.permission.POST_NOTIFICATIONS)){afterNotification=next;requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},NOTIFICATIONS);}
        else{message("Autoriser les notifications","Activez les notifications et le canal Synchronisation familiale visible, puis revenez à Boussole.");openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));}
    }
    private void pairDialog(){
        LinearLayout box=dialogBody();EditText url=input("URL HTTPS de connexion",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);SyncStore.Session s=session();url.setText(s==null?SyncClient.DEFAULT_BASE_URL:s.baseUrl);url.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(2048)});box.addView(url);
        EditText code=input("Code du parent",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);code.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(128)});code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);box.addView(code);
        CheckBox consent=new CheckBox(this);consent.setText("J’ai expliqué à l’enfant le suivi visible : rapports des accès autorisés, durée d’utilisation de chaque application, liste des applications, règles et limites horaires du parent, et dernière position du téléphone si le parent active la localisation. J’active la transmission automatique vers l’URL indiquée.");consent.setTextColor(INK);box.addView(consent);
        AlertDialog dialog=dialog().setTitle("Associer au compte parent").setView(box).setNegativeButton("Annuler",null).setPositiveButton("Associer",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{if(!consent.isChecked()){consent.setError("L’activation doit être expliquée et acceptée sur cet appareil.");return;}String base=url.getText().toString(),pairCode=code.getText().toString();if(pairCode.trim().isEmpty()){code.setError("Saisissez le code.");return;}dialog.dismiss();busy=true;worker.execute(()->{String error=null;try{SyncClient.pair(getApplicationContext(),base,pairCode);ReportStore.acknowledgeAppUsageNotice(getApplicationContext());}catch(SyncClient.SyncFailure e){error=e.getMessage();}catch(Exception e){error="Association non terminée. Vérifiez l’URL HTTPS, le code, le réseau et le déverrouillage. Le même code peut être réessayé pendant sa validité.";}String failure=error;ui(()->{busy=false;home();if(failure!=null){SyncStore.status(this,failure,false);message("Association à vérifier",failure);}else message("Appareil associé","Le profil vient du compte parent. Ouvrez Accès et réglages parent pour autoriser les données et fonctions Android souhaitées.");});});}));dialog.show();
    }
    private void connectionSettings(){
        frame("settings","Réglages parent","Le code Boussole protège ces réglages. Android permet toujours de révoquer les accès ou de désinstaller l’application.");
        SyncStore.Session s=session();boolean paired=s!=null&&s.paired;
        LinearLayout connection=card("Connexion automatique",paired?"Profil : "+s.childName+"\nServeur : "+s.baseUrl+"\n"+syncStatusText():"Cet appareil n’est pas encore associé au compte parent.");
        if(paired){action(connection,s.enabled?"Mettre la synchronisation en pause":"Réactiver la synchronisation",()->{Runnable change=()->{try{SyncStore.setEnabled(this,!s.enabled);if(!s.enabled){SyncStore.status(this,"Synchronisation réactivée. Prochaine exécution dès que le réseau et Android le permettent.",false);SyncJobService.schedule(this);SyncJobService.requestNow(this);}else{SyncJobService.cancel(this);SyncStore.status(this,"Synchronisation mise en pause. Les règles locales sont conservées ; un envoi déjà engagé peut avoir été reçu.",false);}connectionSettings();}catch(Exception e){message("Modification impossible","Le stockage de connexion est indisponible.");}};if(!s.enabled)ensureNotifications(change);else change.run();},true);
            action(connection,"Retirer cette association",()->dialog().setTitle("Retirer l’association ?").setMessage("Les transmissions s’arrêtent et les règles Boussole locales sont désactivées. Le parent peut aussi révoquer cet appareil dans son espace. Les rapports déjà reçus restent dans son compte.").setNegativeButton("Annuler",null).setPositiveButton("Retirer",(d,w)->{try{SyncJobService.cancel(this);SyncStore.clear(this);home();}catch(Exception e){message("Retrait incomplet","Vérifiez la connexion locale et réessayez. Aucun rôle Android n’a été modifié.");}}).show(),false);
        }else{
            action(connection,"Associer au compte parent",()->ensureNotifications(this::pairDialog),true);
            action(connection,"Réinitialiser une connexion incomplète",()->dialog().setTitle("Réinitialiser la connexion locale ?").setMessage("À utiliser si une ancienne association reste inaccessible. La connexion locale et les règles seront effacées ; le code parent restera en place. Le parent peut révoquer l’ancienne association depuis son compte.").setNegativeButton("Annuler",null).setPositiveButton("Réinitialiser",(d,w)->{try{SyncJobService.cancel(this);SyncStore.clear(this);connectionSettings();}catch(Exception e){message("Réinitialisation impossible","Le stockage local reste indisponible.");}}).show(),false);
        }
        LinearLayout access=card("Accès Android","Ces autorisations doivent être accordées sur chaque Samsung. Le parent choisit ensuite les règles à distance.");
        action(access,"Données et autorisations",()->{if(childName().isEmpty())nameDialog();else device();},false);
        action(access,"Blocage des appels et applications",this::rules,false);
        action(access,"Notifications",()->openSettings(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName())),false);
        action(access,"Changer le code parent",()->pinDialog(true,this::connectionSettings),false);
        protectionCard();
        LinearLayout legacy=card("Copies manuelles facultatives","Les anciens fichiers chiffrés restent consultables. Ils ne sont pas nécessaires au suivi automatique.");action(legacy,"Ouvrir les copies locales",this::parent,false);
    }
    /** 0.5.0 : protection contre la désinstallation, réglée par le parent (écran protégé par son code). */
    private void protectionCard(){
        String state=UninstallProtection.state(this);long removed=UninstallProtection.removedAt(this);
        String body=UninstallProtection.ACTIVE.equals(state)?"Activée. Android demande de retirer cette protection avant de désinstaller Boussole. Le retrait reste possible dans les paramètres Android (Sécurité, « Applications d’administration de l’appareil ») ; il est alors signalé au parent à la synchronisation suivante, si le réseau le permet.":UninstallProtection.REMOVED.equals(state)?"Retirée dans les paramètres Android"+(removed>0?" le "+new java.text.SimpleDateFormat("d MMM 'à' HH:mm",java.util.Locale.FRANCE).format(new java.util.Date(removed)):"")+". Boussole peut être désinstallée ; le tableau de bord parent affiche « Protection retirée ».":"Non activée. Si le parent l’active, Boussole devient « application d’administration de l’appareil » sans aucun droit supplémentaire : Android demande alors de retirer cette protection avant de désinstaller Boussole. Cela ralentit la désinstallation sans l’empêcher.";
        LinearLayout box=card("Protection contre la désinstallation",body);
        if(!UninstallProtection.ACTIVE.equals(state))action(box,"Activer la protection",()->dialog().setTitle("Activer la protection ?").setMessage("Android va afficher son écran « Activer l’application d’administration de l’appareil ». Boussole ne demande aucun droit : ni verrouillage, ni effacement, ni lecture de l’écran. Expliquez à l’enfant que retirer cette protection reste possible, et que le parent en sera informé.").setNegativeButton("Annuler",null).setPositiveButton("Continuer",(d,w)->{try{startActivityForResult(new Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,UninstallProtection.component(this)).putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,"Boussole demande seulement que cette protection soit retirée avant toute désinstallation. Aucun verrouillage, effacement ou lecture de l’écran. Le retrait reste possible et sera signalé au parent."),PROTECTION);}catch(Exception e){message("Réglage indisponible","Ce téléphone ne propose pas l’écran d’administration de l’appareil. Si Android affiche « paramètre restreint », autorisez d’abord les paramètres restreints de Boussole (Paramètres > Applications > Boussole > trois points).");}}).show(),true);
        else action(box,"Désactiver la protection",()->dialog().setTitle("Désactiver la protection ?").setMessage("Boussole pourra de nouveau être désinstallée sans étape supplémentaire. Le tableau de bord parent affichera « Protection non activée » (et non « retirée »).").setNegativeButton("Annuler",null).setPositiveButton("Désactiver",(d,w)->{UninstallProtection.disableByParent(this);requestStatusSync();connectionSettings();}).show(),false);
        if(UninstallProtection.REMOVED.equals(state))action(box,"Ne plus signaler ce retrait",()->{UninstallProtection.forget(this);requestStatusSync();connectionSettings();},false);
    }
    private void requestStatusSync(){try{if(SyncStore.shouldRun(this)&&SyncJobService.notificationsAllowed(this))SyncJobService.requestNow(this);}catch(Exception ignored){}}
    private void collect(){
        frame("collect","Lecture en cours…","Boussole prépare un rapport local. La collecte s’arrête une fois le rapport créé.");busy=true;
        worker.execute(()->{
            try{JSONObject report=ReportStore.collect(this,childName(),childId());ReportStore.saveReport(this,report);ui(()->{busy=false;if(!parentUnlocked){home();return;}activeReport=report;reportTab="calls";filter="";direction="all";report();});}
            catch(Exception e){ui(()->{busy=false;if(!parentUnlocked){home();return;}device();message("Rapport indisponible","Impossible de créer ou de conserver le rapport. Vérifiez les autorisations et l’espace disponible, puis réessayez.");});}
        });
    }
    private void parent(){
        frame("parent","Ma famille","Les rapports sont importés manuellement. Leur date indique jusqu’où les informations ont été recueillies.");
        LinearLayout transfer=card("Recevoir un rapport","Sur le téléphone de l’enfant, préparez puis exportez le rapport avec une phrase secrète. Transférez le fichier .boussole, puis importez-le ici.");
        action(transfer,"Importer un rapport chiffré",()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("*/*");startActivityForResult(i,IMPORT);},true);
        busy=true;
        worker.execute(()->{try{List<JSONObject> reports=ReportStore.listReports(this);ui(()->{busy=false;if(!parentUnlocked){home();return;}if(!page.equals("parent"))return;if(reports.isEmpty())card("Aucun rapport importé","Le premier rapport fera apparaître l’enfant ici.");for(JSONObject r:reports){LinearLayout c=card(r.optString("childName"),r.optString("deviceLabel")+"\nRapport du "+date(r.optLong("generatedAt")));action(c,"Consulter le rapport",()->{activeReport=r;reportTab="calls";filter="";direction="all";report();},false);}});}catch(Exception e){ui(()->{busy=false;message("Rapports indisponibles","Les rapports locaux n’ont pas pu être déchiffrés. Réimportez vos fichiers conservés si le problème persiste.");});}});
    }
    private void report(){
        if(activeReport==null){home();return;}
        JSONObject r=activeReport;shown=50;
        frame("report",r.optString("childName"),r.optString("deviceLabel")+" · Rapport du "+date(r.optLong("generatedAt")));
        LinearLayout tabs=new LinearLayout(this);tabs.setOrientation(LinearLayout.HORIZONTAL);
        for(String[] item:new String[][]{{"calls","Appels"},{"sms","SMS"},{"youtube","YouTube"},{"apps","Applis"}}){Button b=button(item[1],()->{reportTab=item[0];filter="";direction="all";report();},reportTab.equals(item[0]));tabs.addView(b,new LinearLayout.LayoutParams(0,-2,1));}content.addView(tabs);
        JSONObject caps=r.optJSONObject("capabilities"),available=r.optJSONObject("availability"),truncated=r.optJSONObject("truncated");
        if(reportTab.equals("apps"))appsReport(r,caps,available);
        else if(reportTab.equals("youtube")){
            JSONObject usage=r.optJSONObject("usage");boolean enabled=caps!=null&&caps.optBoolean("usage");
            card("Temps d’utilisation · 7 jours",enabled?minutes(usage==null?0:usage.optLong("youtubeForegroundMs"))+" au premier plan, d’après les statistiques Android.":(available==null?"Statistiques indisponibles.":available.optString("usage")));
            card("Historique des vidéos indisponible","Cette application n’accède ni aux titres des vidéos regardées, ni aux recherches effectuées dans l’application YouTube. Le temps d’utilisation ne prouve pas qu’une vidéo a été regardée.");
        } else {
            boolean sms=reportTab.equals("sms");String key=sms?"sms":"calls";JSONArray data=r.optJSONArray(key);
            card(sms?"SMS reçus et envoyés":"Appels téléphoniques émis",available==null?"Données disponibles dans ce rapport.":available.optString(key));
            if(truncated!=null&&(truncated.optBoolean(key)||(sms&&truncated.optBoolean("smsText"))))note("Rapport partiel : le nombre d’entrées ou la longueur des messages a atteint la limite. Les éléments les plus récents sont privilégiés.");
            if(caps!=null&&caps.optBoolean(key)){
                EditText search=input(sms?"Numéro ou contenu du SMS":"Rechercher un numéro",InputType.TYPE_CLASS_TEXT);search.setText(filter);content.addView(search);
                if(sms){Spinner spinner=new Spinner(this);String[] choices={"Tous les SMS","Reçus","Envoyés"};spinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,choices));spinner.setSelection(direction.equals("inbox")?1:direction.equals("sent")?2:0);content.addView(spinner);spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){public void onItemSelected(android.widget.AdapterView<?> p,View v,int pos,long id){direction=pos==1?"inbox":pos==2?"sent":"all";shown=50;renderRows(data,sms);}public void onNothingSelected(android.widget.AdapterView<?> p){}});}
                rows=new LinearLayout(this);rows.setOrientation(LinearLayout.VERTICAL);content.addView(rows);renderRows(data,sms);
                search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){filter=s.toString();shown=50;renderRows(data,sms);}public void afterTextChanged(Editable e){}});
            }
        }
        LinearLayout actions=card("Gérer ce rapport","L’export est chiffré avec une phrase secrète que vous choisissez. Conservez-la séparément du fichier.");
        action(actions,"Exporter le rapport chiffré",this::exportDialog,true);
        action(actions,"Supprimer ce rapport local",()->dialog().setTitle("Supprimer le rapport ?").setMessage("Cette suppression concerne uniquement la copie conservée dans Boussole sur ce téléphone. Les SMS du téléphone et les fichiers déjà exportés restent présents.").setNegativeButton("Annuler",null).setPositiveButton("Supprimer",(d,w)->{try{ReportStore.deleteReport(this,r);activeReport=null;parent();}catch(Exception e){message("Suppression impossible","Réessayez après avoir déverrouillé le téléphone.");}}).show(),false);
    }
    /** Durée par application et par jour d’un rapport local (version 0.4) : une carte par jour, du plus récent au plus ancien. */
    private void appsReport(JSONObject r,JSONObject caps,JSONObject available){
        JSONObject usage=r.optJSONObject("usage");JSONArray apps=usage==null?null:usage.optJSONArray("apps");
        if(caps==null||!caps.optBoolean("usage")){card("Durée par application indisponible",available==null?"Statistiques indisponibles.":available.optString("usage"));return;}
        if(apps==null||usage.optString("appsDay").isEmpty()){card("Durée par application absente de ce rapport","Ce rapport ne contient que le total YouTube. Le détail par application est ajouté à partir de la version 0.4, une fois la nouveauté lue et validée sur l’appareil de l’enfant.");return;}
        Map<String,StringBuilder> lines=new LinkedHashMap<>();Map<String,Long> totals=new HashMap<>();
        for(int i=0;i<apps.length();i++){
            JSONObject row=apps.optJSONObject(i);if(row==null)continue;
            String day=row.optString("day");long ms=row.optLong("foregroundMs");
            StringBuilder b=lines.get(day);if(b==null){b=new StringBuilder();lines.put(day,b);}else b.append('\n');
            b.append(row.optString("label")).append(" · ").append(duration(ms));
            Long sum=totals.get(day);totals.put(day,(sum==null?0L:sum)+ms);
        }
        if(lines.isEmpty())card("Aucune application listée","Aucune application n’a été utilisée au moins une minute sur ces 7 jours, ou Android n’en a pas conservé le détail.");
        for(Map.Entry<String,StringBuilder> e:lines.entrySet())card(dayTitle(e.getKey())+" · "+duration(totals.get(e.getKey())),e.getValue().toString());
        note("Estimation fournie par Android : temps au premier plan, écran allumé, pour les applications utilisées au moins une minute dans la journée (50 au plus par jour). Boussole et l’écran d’accueil ne sont pas comptés. Aucune information sur ce qui est fait dans les applications.");
    }
    private String duration(long millis){long m=millis/60000;return m>=60?(m/60)+" h "+(m%60)+" min":m+" min";}
    private String dayTitle(String key){try{String t=java.time.LocalDate.parse(key).format(java.time.format.DateTimeFormatter.ofPattern("EEEE d MMMM",Locale.FRANCE));return t.substring(0,1).toUpperCase(Locale.FRANCE)+t.substring(1);}catch(RuntimeException e){return key;}}
    private LinearLayout rows;
    private void renderRows(JSONArray data,boolean sms){
        if(rows==null)return;rows.removeAllViews();List<JSONObject> filtered=new ArrayList<>();String q=filter.toLowerCase(Locale.ROOT);
        if(data!=null)for(int i=0;i<data.length();i++){JSONObject e=data.optJSONObject(i);if(e==null)continue;if(sms&&!direction.equals("all")&&!direction.equals(e.optString("type")))continue;if(!(e.optString("number")+" "+e.optString("body")).toLowerCase(Locale.ROOT).contains(q))continue;filtered.add(e);}
        TextView count=text(filtered.size()+" résultat(s) · 30 derniers jours du rapport",14,MUTED,false);count.setPadding(0,dp(12),0,dp(10));rows.addView(count);
        if(filtered.isEmpty())rows.addView(text("Aucun élément dans ce rapport pour ces critères.",16,MUTED,false));
        for(int i=0;i<Math.min(shown,filtered.size());i++){
            JSONObject e=filtered.get(i);LinearLayout item=new LinearLayout(this);item.setOrientation(LinearLayout.VERTICAL);item.setPadding(dp(14),dp(12),dp(14),dp(12));item.setBackground(bg(Color.WHITE,12));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(9);rows.addView(item,lp);
            String number=e.optString("number");item.addView(text(number.isEmpty()?"Numéro indisponible":number,17,INK,true));
            String detail=date(e.optLong("at"))+" · "+(sms?(e.optString("type").equals("sent")?"Envoyé":"Reçu"):"Émis · "+e.optLong("durationSeconds")+" s");item.addView(text(detail,13,MUTED,false));
            if(sms){TextView body=text(e.optString("body"),16,INK,false);body.setPadding(0,dp(8),0,0);item.addView(body);if(e.optBoolean("bodyTruncated"))item.addView(text("Texte abrégé dans le rapport",13,MUTED,false));}
        }
        if(filtered.size()>shown)rows.addView(button("Afficher 50 éléments de plus",()->{shown+=50;renderRows(data,sms);},false));
    }
    private interface PasswordAction {void run(char[] password);}
    private void passwordDialog(String title,boolean confirm,PasswordAction callback){
        LinearLayout box=dialogBody();box.addView(text(confirm?"Choisissez une phrase secrète d’au moins 12 caractères. Elle ne sera pas conservée par Boussole.":"Saisissez la phrase secrète choisie lors de l’export.",15,MUTED,false));
        EditText pass=input("Phrase secrète",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);pass.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);pass.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1024)});box.addView(pass);
        EditText repeat=input("Confirmer la phrase secrète",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);repeat.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);if(confirm)box.addView(repeat);
        AlertDialog d=dialog().setTitle(title).setView(box).setNegativeButton("Annuler",null).setPositiveButton(confirm?"Chiffrer":"Ouvrir",null).create();
        d.setOnShowListener(v->d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{String p=pass.getText().toString();if(p.length()<12){pass.setError("Au moins 12 caractères.");return;}if(confirm&&!p.equals(repeat.getText().toString())){repeat.setError("Les deux phrases doivent être identiques.");return;}char[] chars=p.toCharArray();pass.setText("");repeat.setText("");d.dismiss();callback.run(chars);}));d.show();
    }
    private void exportDialog(){
        JSONObject snapshot=activeReport;if(snapshot==null)return;
        passwordDialog("Protéger le rapport",true,password->{busy=true;worker.execute(()->{try{byte[] encrypted=ReportCrypto.encrypt(snapshot,password);ui(()->{busy=false;pendingExport=encrypted;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType("application/octet-stream");i.putExtra(Intent.EXTRA_TITLE,"boussole-rapport-"+new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT).format(new Date())+".boussole");startActivityForResult(i,EXPORT);});}catch(Exception e){ui(()->{busy=false;message("Export impossible","Le rapport n’a pas pu être chiffré.");});}finally{Arrays.fill(password,'\0');}});});
    }
    private void importReport(Uri uri){
        passwordDialog("Déchiffrer le rapport",false,password->{busy=true;worker.execute(()->{byte[] data=null;try(InputStream in=getContentResolver().openInputStream(uri)){
            if(in==null)throw new java.io.IOException();ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] block=new byte[8192];int n;while((n=in.read(block))!=-1){if(out.size()+n>ReportCrypto.MAX_IMPORT_BYTES)throw new java.io.IOException();out.write(block,0,n);}data=out.toByteArray();JSONObject report=ReportCrypto.decrypt(data,password);ReportStore.saveReport(this,report);
            ui(()->{busy=false;if(!parentUnlocked){home();return;}activeReport=report;reportTab="calls";filter="";direction="all";report();});
        }catch(Exception e){ui(()->{busy=false;message("Rapport non importé","La phrase secrète est incorrecte, le fichier est invalide ou incompatible, ou ce rapport est plus ancien que la copie locale. Aucun nouveau rapport n’a été ajouté.");});}finally{Arrays.fill(password,'\0');if(data!=null)Arrays.fill(data,(byte)0);}});});
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==EXPORT){if(result!=RESULT_OK||data==null||data.getData()==null){erasePendingExport();return;}if(pendingExport==null){message("Export annulé","L’application a été interrompue. Préparez un nouvel export.");return;}byte[] bytes=pendingExport;pendingExport=null;Uri uri=data.getData();busy=true;worker.execute(()->{boolean ok=false;try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new java.io.IOException();out.write(bytes);out.flush();ok=true;}catch(Exception ignored){}finally{Arrays.fill(bytes,(byte)0);}boolean success=ok;ui(()->{busy=false;message(success?"Rapport enregistré":"Enregistrement impossible",success?"Le fichier est chiffré. Transférez-le au téléphone parent et communiquez la phrase secrète séparément.":"Le fichier n’a pas pu être enregistré complètement. Supprimez le fichier incomplet éventuel et réessayez.");});});}
        else if(request==IMPORT&&result==RESULT_OK&&data!=null&&data.getData()!=null){Uri uri=data.getData();if(parentUnlocked)importReport(uri);else guard(()->importReport(uri));}
        else if(request==PROTECTION){if(UninstallProtection.adminActive(this)){requestStatusSync();message("Protection activée","Android demandera désormais de retirer cette protection avant de désinstaller Boussole. Le parent verra « Protection activée » après la prochaine synchronisation.");}if(parentUnlocked)connectionSettings();}
    }
    private void erasePendingExport(){if(pendingExport!=null){Arrays.fill(pendingExport,(byte)0);pendingExport=null;}}
    private boolean hasRole(String role){RoleManager m=getSystemService(RoleManager.class);return m!=null&&m.isRoleAvailable(role)&&m.isRoleHeld(role);}
    private void requestRole(String role){RoleManager m=getSystemService(RoleManager.class);if(m==null||!m.isRoleAvailable(role)){message("Fonction indisponible","Ce téléphone ne propose pas ce rôle Android. Le blocage correspondant ne peut pas être activé.");return;}startActivityForResult(m.createRequestRoleIntent(role),50);}
    private void rules(){
        frame("rules","Appels et applications","Les règles reçues sont conservées hors ligne. Un accès Android manquant laisse la fonction concernée inactive.");
        LinearLayout status=card("Activer les fonctions Android","La liste de numéros s’applique uniquement si la fonction correspondante est attribuée à Boussole.");
        action(status,"Appels sortants · "+(hasRole(RoleManager.ROLE_CALL_REDIRECTION)?"Boussole sélectionné":"à configurer"),()->requestRole(RoleManager.ROLE_CALL_REDIRECTION),false);
        action(status,"Appels entrants · "+(hasRole(RoleManager.ROLE_CALL_SCREENING)?"Boussole sélectionné":"à configurer"),()->requestRole(RoleManager.ROLE_CALL_SCREENING),false);
        action(status,"Contacts · "+(permitted(Manifest.permission.READ_CONTACTS)?"autorisé":"non autorisé"),()->permission(Manifest.permission.READ_CONTACTS,"Filtrage des contacts","Android nécessite cet accès pour transmettre au filtre les appels de numéros déjà présents dans les contacts. Boussole n’exporte pas votre carnet d’adresses."),false);
        LinearLayout apps=card("Applications choisies par le parent","L’accès d’accessibilité détecte uniquement le nom de l’application affichée pour revenir à l’accueil lorsqu’elle est bloquée ou qu’une limite horaire s’applique. Boussole ne lit pas le contenu de l’écran. Ce contrôle peut être révoqué dans Android et ne suspend pas l’application au niveau système.");
        action(apps,"Accessibilité · "+(SyncClient.accessibilityEnabled(this)?"activée":"à configurer"),()->dialog().setTitle("Autoriser le retour à l’accueil ?").setMessage("Boussole utilise les événements de changement d’application pour détecter une application bloquée ou soumise à une limite horaire et revenir à l’accueil. Aucun texte, message ni contenu d’écran n’est lu. Activez Boussole dans les réglages d’accessibilité seulement après avoir expliqué cette fonction à l’enfant.").setNegativeButton("Annuler",null).setPositiveButton("Ouvrir les réglages",(d,w)->openSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))).show(),false);
        SyncStore.Session paired=session();
        if(paired!=null&&paired.paired){
            List<String> packages=RemotePolicy.blockedPackages(this);StringBuilder names=new StringBuilder();for(String name:packages){if(names.length()>0)names.append("\n");try{names.append(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(name,0)));}catch(Exception missing){names.append("Application absente de cet appareil");}}
            LinearLayout received=card("Règles reçues · révision "+RemotePolicy.revision(this),"Limites horaires : "+timeSummary()+"\nAppels : "+(CallRules.isEnabled(this)?"liste activée":"liste désactivée")+"\n"+android.text.TextUtils.join("\n",CallRules.load(this))+"\nApplications : "+(RemotePolicy.isAppsEnabled(this)?"liste activée":"liste désactivée")+(names.length()>0?"\n"+names:""));
            action(received,"Voir les limites horaires",this::time,false);
            note("Le parent modifie les listes et les limites horaires dans son espace sur iPhone. La révision indique les règles reçues ; les indicateurs d’accès ci-dessus montrent si Android permet leur application. Appels d’urgence préservés. Aucun blocage de SMS n’est mis en place.");return;
        }
        LinearLayout numbers=card("Numéros à bloquer","Un numéro complet par ligne, avec indicatif international de préférence, par exemple +33… Les numéros courts et d’urgence sont exclus.");
        EditText input=input("Numéros, un par ligne",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);input.setMinLines(3);input.setMaxLines(8);
        input.setText(android.text.TextUtils.join("\n",CallRules.load(this)));numbers.addView(input);
        Switch enabled=new Switch(this);enabled.setText("Appliquer cette liste sur ce téléphone");enabled.setTextSize(16);enabled.setPadding(0,dp(12),0,dp(12));enabled.setChecked(CallRules.isEnabled(this));numbers.addView(enabled);
        action(numbers,"Enregistrer les règles",()->{try{List<String> list=new ArrayList<>();for(String line:input.getText().toString().split("[\n\r]+"))if(!line.trim().isEmpty())list.add(line.trim());CallRules.save(this,list);CallRules.setEnabled(this,enabled.isChecked());message("Règles enregistrées",enabled.isChecked()?"La liste est activée pour les fonctions attribuées à Boussole. Vérifiez son fonctionnement avec un numéro de test non urgent.":"Le blocage Boussole est désactivé.");rules();}catch(IllegalArgumentException e){message("Vérifiez les numéros",e.getMessage()==null?"Saisissez uniquement des numéros complets, au maximum 100.":e.getMessage());}catch(Exception e){message("Enregistrement impossible","Déverrouillez le téléphone puis réessayez.");}},true);
        note("Les appels d’urgence restent disponibles. Certains appels, notamment masqués ou transmis par une passerelle, ne sont pas filtrables. Aucun blocage de SMS n’est activé par cette liste. L’application peut être désinstallée et ses rôles révoqués.");
    }
    private static final String[] DAYS={"Lundi","Mardi","Mercredi","Jeudi","Vendredi","Samedi","Dimanche"};
    /** Résumé rapide (sans mesure de durée) affiché sur l’accueil et dans les règles reçues. */
    private String timeSummary(){
        try{
            ScreenTimeRules rules=RemotePolicy.screenTime(this);
            if(rules.pauseActive(System.currentTimeMillis()))return SyncClient.accessibilityEnabled(this)?"Une pause demandée par le parent est en cours.":"Une pause est demandée par le parent, mais l’accès d’accessibilité est désactivé : elle n’est pas appliquée.";
            if(!RemotePolicy.hasScreenTime(this))return "Aucune limite horaire reçue pour l’instant.";
            if(!rules.enabled)return "Les limites horaires sont désactivées par le parent.";
            return SyncClient.accessibilityEnabled(this)?"Des limites horaires choisies par le parent sont appliquées sur cet appareil.":"Des limites horaires sont reçues, mais l’accès d’accessibilité est désactivé : elles ne sont pas appliquées.";
        }catch(RuntimeException unavailable){return "État des limites horaires indisponible pour l’instant.";}
    }
    private String appLabel(String packageName){try{return getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(packageName,0)).toString();}catch(Exception missing){return packageName+" (absente de cet appareil)";}}
    private static String dayLimit(int minutes){return minutes>=ScreenTimeRules.UNLIMITED?"sans durée maximale":minutes==0?"aucun temps d’écran":ScreenTime.span(minutes);}
    /** Page en lecture seule, visible sans code parent : ce que les limites horaires font réellement sur cet appareil. */
    private void time(){
        frame("time","Temps d’écran","Les limites choisies par le parent, telles qu’elles sont reçues et appliquées sur cet appareil.");
        final LinearLayout shown=content;final TextView wait=text("Lecture des règles…",15,MUTED,false);content.addView(wait);
        // La mesure des durées interroge Android : elle est faite hors du fil principal.
        worker.execute(()->{
            ScreenTime.Status found=null;
            try{found=ScreenTime.status(this);}catch(RuntimeException unavailable){/* Présenté comme indisponible ci-dessous. */}
            final ScreenTime.Status status=found;
            ui(()->{if(content!=shown||!page.equals("time"))return;content.removeView(wait);timeCards(status);});
        });
    }
    private void timeCards(ScreenTime.Status status){
        if(status==null){card("État indisponible","Déverrouillez l’appareil, puis rouvrez cette page.");return;}
        if(!status.configured){
            card("Aucune limite horaire reçue","Le parent n’a pas envoyé de limites horaires à cet appareil, ou l’appareil n’est pas associé. Aucune application n’est limitée dans le temps.");
            note("Le parent règle les limites dans son espace sur iPhone. Elles arrivent ici à la synchronisation suivante, qu’Android peut retarder.");return;
        }
        ScreenTimeRules rules=RemotePolicy.screenTime(this);
        String heading,body;
        switch(status.state){
            case "active":heading="Limites appliquées";body="Les règles ci-dessous sont appliquées sur cet appareil.";break;
            case "partial":heading="Limites appliquées en partie";body="La pause et les horaires sont appliqués. Les durées ne peuvent pas être mesurées : l’accès aux statistiques d’utilisation n’est pas autorisé.";break;
            case "inactive":heading="Limites reçues, non appliquées";body="L’accès d’accessibilité de Boussole est désactivé : aucune application n’est mise en pause par ces règles.";break;
            default:heading="Aucune limite en vigueur";body="Les limites horaires sont désactivées par le parent et aucune pause n’est en cours.";
        }
        card(heading,body+"\nRègles reçues : révision "+RemotePolicy.revision(this)+".");
        if(status.pauseActive)card("Pause en cours","Les applications sont en pause jusqu’au "+date(status.pauseUntil)+" (heure de cet appareil). Le téléphone, les réglages et les applications toujours autorisées restent disponibles.");
        if(status.enabled){
            String counted=status.minutesToday>=0?ScreenTime.span(status.minutesToday)+" (estimation d’Android)":status.usageAccess?"non disponible pour l’instant":"non mesurable, accès aux statistiques d’utilisation non autorisé";
            card("Aujourd’hui · "+DAYS[status.day].toLowerCase(Locale.FRANCE),"Durée prévue : "+dayLimit(status.dailyLimit)+"\nTemps compté : "+counted+"\nHoraires autorisés : "+ScreenTime.ranges(rules,status.day)+(status.inRange?"":"\nEn ce moment : en dehors des horaires autorisés."));
            StringBuilder week=new StringBuilder();
            for(int day=0;day<7;day++){if(day>0)week.append("\n");week.append(DAYS[day]).append(" : ").append(dayLimit(rules.dailyLimitOn(day))).append(" · ").append(ScreenTime.ranges(rules,day));}
            card("Semaine",week.toString());
            if(!rules.appLimits().isEmpty()){
                StringBuilder apps=new StringBuilder();
                for(Map.Entry<String,Integer> limit:rules.appLimits().entrySet()){if(apps.length()>0)apps.append("\n");apps.append(appLabel(limit.getKey())).append(" : ").append(ScreenTime.span(limit.getValue())).append(" par jour");}
                card("Durées par application",apps.toString());
            }
        }
        StringBuilder allowed=new StringBuilder();
        for(String name:rules.alwaysAllowed()){allowed.append(appLabel(name)).append("\n");}
        card("Toujours disponibles",allowed+"Le téléphone, les appels d’urgence, les réglages, l’horloge, le clavier et Boussole ne sont jamais limités.");
        boolean sameZone=status.timezone.equals(status.deviceTimezone);
        card("Fuseau horaire","Règles : "+status.timezone+(sameZone?" (identique à celui de cet appareil).":"\nCet appareil : "+status.deviceTimezone+"\nLes horaires et le changement de jour suivent le fuseau des règles."));
        card("Accès Android","Accessibilité : "+(status.accessibility?"activée":"désactivée, aucune limite horaire n’est appliquée")+"\nStatistiques d’utilisation : "+(status.usageAccess?"autorisées":status.needsUsage?"non autorisées, les durées ne sont pas appliquées":"non autorisées (non nécessaires pour les règles actuelles)")+"\nLe parent gère ces accès depuis « Accès et réglages parent ».");
        if(status.enabled||status.pauseActive){
            java.util.List<String> checks=CheckLog.describe(getSharedPreferences(AppBlockAccessibilityService.CHECKS,MODE_PRIVATE).getString(AppBlockAccessibilityService.CHECK_LINES,""),java.time.ZoneId.systemDefault(),this::appLabel);
            card("Dernières vérifications",(checks.isEmpty()?"Aucune vérification enregistrée pour l’instant.":String.join("\n",checks))+"\n« Automatique » : vérification faite environ toutes les 30 secondes pendant l’utilisation, écran allumé et déverrouillé ; « Android » indique l’application qu’Android déclare ouverte. « Fenêtre flottante » : application arrêtée par une limite mais restée en petite fenêtre par-dessus l’écran ; sa lecture est mise en pause, et la fenêtre est fermée si la lecture est relancée. « Avertissement » : Boussole a prévenu (notification et message à l’écran) qu’une application allait être mise en pause dans dix minutes ou moins. « Écran de pause » : l’écran d’explication s’est affiché, ou s’est refermé tout seul parce qu’il n’y avait plus rien à arrêter. « Nouvel arrêt » : l’application arrêtée est revenue aussitôt et a été arrêtée de nouveau. Ce journal reste sur cet appareil et n’est pas envoyé au parent.");
        }
        note("Les durées sont estimées par Android et revérifiées environ toutes les 30 secondes : un court dépassement est possible. Environ dix minutes avant qu’une limite mette en pause l’application utilisée, Boussole prévient par une notification et un message à l’écran, une seule fois par limite et par jour ; une pause décidée par le parent est immédiate et n’est pas annoncée. Les nouvelles règles arrivent à la synchronisation suivante, qu’Android peut retarder ; hors ligne, les dernières règles reçues restent appliquées. Ces limites reposent sur des accès visibles et révocables : elles ne remplacent pas un accord entre parent et enfant.");
    }
    private void openSettings(Intent i){try{startActivity(i);}catch(Exception e){message("Réglage indisponible","Ouvrez les paramètres Android de Boussole manuellement.");}}
    private void limits(){
        frame("limits","Ce que fait cette version","Une première version Android privée, à tester sur vos appareils.");
        card("Appels émis et SMS","Après association et activation explicite, lecture et transmission automatiques sous réserve des permissions Android. Seuls les éléments encore présents et accessibles sont inclus : 30 jours, au maximum 1 000 appels émis et 1 000 SMS. Un SMS trop long peut être abrégé, avec une indication dans le rapport. Une tablette Wi-Fi peut ne pas avoir de journal téléphonique ou de SMS accessibles.");
        card("YouTube","Mesure du temps d’utilisation au premier plan sur 7 jours. Aucun accès à l’historique complet des vidéos ou aux recherches dans l’application YouTube.");
        card("Durée par application","Nouveauté de la version 0.4, activée seulement après lecture de l’information sur cet appareil : durée d’utilisation au premier plan de chaque application, jour par jour sur 7 jours, d’après les statistiques d’utilisation d’Android. Sont listées les applications ayant une icône de lancement et utilisées au moins une minute dans la journée, 50 au plus par jour ; Boussole et l’écran d’accueil ne sont pas comptés. Ce sont des estimations : en écran partagé une seule application est comptée, Android ne conserve le détail que quelques jours, et une utilisation interrompue par un redémarrage brutal n’est pas comptée. Seuls le nom de l’application et sa durée sont transmis : aucune page, vidéo, recherche ou conversation. Retirer l’accès aux statistiques d’utilisation dans les réglages Android arrête cette transmission.");
        card("Autres messageries","Cette version ne lit pas WhatsApp, Snapchat, Instagram, Signal ou les autres conversations privées. Elle ne reconstitue pas les messages effacés.");
        card("Blocage des appels et applications","Les rôles Android de filtrage entrant et redirection sortante permettent d’appliquer les numéros choisis. Les urgences restent disponibles. L’accessibilité peut ramener à l’accueil lorsqu’une application bloquée est ouverte, sans lire son contenu. Ce contrôle reste révocable. Aucun blocage de SMS n’est mis en place.");
        card("Protection contre la désinstallation","Nouveauté de la version 0.5. Si le parent l’active, Boussole devient « application d’administration de l’appareil », sans aucun droit supplémentaire : elle ne peut ni verrouiller, ni effacer, ni lire l’écran. Android demande alors de retirer cette protection avant de désinstaller Boussole. Ce retrait reste toujours possible dans les paramètres Android ; Boussole transmet alors « protection retirée » au parent dès que le réseau le permet (sans garantie de délai, et pas du tout sans réseau). L’état de cette protection (activée, non activée ou retirée) fait partie des informations envoyées au parent. Elle n’empêche ni le mode sans échec, ni la réinitialisation du téléphone.");
        card("Limites horaires","Le parent peut fixer une durée par jour, des horaires autorisés, des durées par application et une pause temporaire. Leur application repose sur l’accès d’accessibilité (nom de l’application affichée uniquement) et, pour les durées, sur les statistiques d’utilisation d’Android. Les durées sont des estimations, revérifiées environ toutes les 30 secondes : un court dépassement est possible, et l’écran partagé n’est compté que pour une application à la fois. Sans ces accès, ou tant que l’appareil n’a pas été déverrouillé après un redémarrage, la règle concernée ne s’applique pas. Le téléphone, les appels d’urgence, les réglages, l’horloge, le clavier et Boussole ne sont jamais limités. Changer l’heure de l’appareil, désactiver l’accessibilité ou désinstaller Boussole contourne ces limites.");
        card("Localisation","Nouveauté de la version 0.6, désactivée tant que le parent ne l’active pas dans son espace. Une fois activée et autorisée sur ce téléphone (« Position exacte » puis « Toujours autoriser »), Boussole lit la position pendant chaque synchronisation et transmet seulement la dernière : latitude, longitude, précision en mètres et heure de la mesure. Il n’y a ni historique des trajets, ni suivi en direct, ni zones, ni alerte d’arrivée ou de départ. La position peut dater (veille Android, pas de réseau, synchronisation retardée) ou être imprécise (intérieur, Wi-Fi seul) ; une position simulée par une application est ignorée. Si le parent désactive la localisation, la position gardée sur ce téléphone est effacée et n’est plus montrée au parent. L’autorisation se retire à tout moment dans les réglages Android.");
        card("Vos données et votre connexion","La connexion HTTPS et le code fournis par le parent associent cet appareil à son compte. Un jeton propre à cet appareil et les rapports locaux sont protégés par Android Keystore. Les rapports transmis sont stockés dans le service pour être consultés par le parent. Les exports manuels restent protégés par une phrase secrète. Le code parent Boussole est distinct du verrouillage Android.");
        card("Délais et fonctionnement hors ligne","Android reçoit une demande de synchronisation toutes les 15 minutes, avec réseau disponible. La mise en veille, la batterie et Samsung peuvent la retarder. Hors ligne, les dernières règles valides et la copie locale restent conservées ; les nouveaux SMS effacés avant une collecte peuvent manquer. Les limites horaires déjà reçues continuent de s’appliquer hors ligne ; une nouvelle règle ou une pause n’arrive qu’à la synchronisation suivante, sans délai garanti. Un arrêt forcé ou une désinstallation empêche le suivi. Les notifications doivent rester autorisées.");
        note("L’iPhone du parent consulte le service web. Cette application s’installe sur les Samsung des enfants ; elle ne contrôle pas l’iPhone ou l’iPad. Les permissions et blocages doivent être testés sur chacun de vos appareils.");
    }
}
