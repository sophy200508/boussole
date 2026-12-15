package fr.boussole.famille;

import android.annotation.SuppressLint;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;

/**
 * 0.5.0 : protection contre la désinstallation, activée par le parent.
 * Boussole devient « application d'administration de l'appareil » sans aucune politique
 * (ni verrouillage, ni effacement, ni mot de passe) : Android demande seulement de retirer
 * cette protection avant de désinstaller. Le retrait reste toujours possible ; il est
 * mémorisé ici et transmis au parent à la synchronisation suivante.
 */
public final class UninstallProtection {
    public static final String OFF="off", ACTIVE="active", REMOVED="removed";
    private static final String PREFS="boussole_protection", KEY_WANTED="wanted", KEY_REMOVED_AT="removedAt";
    private UninstallProtection(){}

    /**
     * État transmis au parent, sans dépendance Android.
     * @param adminActive Android déclare Boussole administrateur actif
     * @param wanted le parent a activé la protection et ne l'a pas désactivée lui-même
     */
    public static String effective(boolean adminActive,boolean wanted){
        if(adminActive)return ACTIVE;
        return wanted?REMOVED:OFF;
    }

    public static ComponentName component(Context context){return new ComponentName(context,UninstallGuard.class);}
    public static boolean adminActive(Context context){
        try{DevicePolicyManager dpm=context.getSystemService(DevicePolicyManager.class);return dpm!=null&&dpm.isAdminActive(component(context));}catch(RuntimeException unavailable){return false;}
    }
    private static SharedPreferences prefs(Context context){return context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
    public static boolean wanted(Context context){return prefs(context).getBoolean(KEY_WANTED,false);}
    public static String state(Context context){return effective(adminActive(context),wanted(context));}
    /** Heure (ms) à laquelle le retrait a été constaté, 0 si inconnue. */
    public static long removedAt(Context context){return prefs(context).getLong(KEY_REMOVED_AT,0L);}

    /** Android confirme l'activation (geste du parent dans l'écran système). Écriture synchrone : le processus peut être arrêté juste après le récepteur. */
    @SuppressLint("ApplySharedPref")
    static void enabled(Context context){prefs(context).edit().putBoolean(KEY_WANTED,true).remove(KEY_REMOVED_AT).commit();}
    /** Android confirme le retrait : si le parent ne l'a pas demandé depuis Boussole, il est signalé. Écriture synchrone avant l'envoi au parent. */
    @SuppressLint("ApplySharedPref")
    static boolean disabled(Context context){
        if(!wanted(context))return false;
        prefs(context).edit().putLong(KEY_REMOVED_AT,System.currentTimeMillis()).commit();
        return true;
    }
    /** Désactivation demandée par le parent depuis les réglages protégés par son code. */
    public static void disableByParent(Context context){
        prefs(context).edit().putBoolean(KEY_WANTED,false).remove(KEY_REMOVED_AT).apply();
        try{DevicePolicyManager dpm=context.getSystemService(DevicePolicyManager.class);if(dpm!=null&&dpm.isAdminActive(component(context)))dpm.removeActiveAdmin(component(context));}catch(RuntimeException ignored){}
    }
    /** Le parent prend acte d'un retrait sans réactiver la protection. */
    public static void forget(Context context){prefs(context).edit().putBoolean(KEY_WANTED,false).remove(KEY_REMOVED_AT).apply();}
}
