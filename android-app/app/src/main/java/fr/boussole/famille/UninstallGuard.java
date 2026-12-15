package fr.boussole.famille;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Récepteur d'administration de l'appareil, sans aucune politique déclarée
 * (voir res/xml/device_admin.xml). Il ne verrouille, n'efface et ne surveille rien.
 */
public final class UninstallGuard extends DeviceAdminReceiver {
    @Override public void onEnabled(Context context,Intent intent){
        UninstallProtection.enabled(context);
        report(context,false);
    }
    @Override public CharSequence onDisableRequested(Context context,Intent intent){
        return "Le parent a activé cette protection. Si vous la retirez, Boussole pourra être désinstallée et le parent en sera informé à la prochaine synchronisation.";
    }
    @Override public void onDisabled(Context context,Intent intent){
        if(UninstallProtection.disabled(context))report(context,true);
    }
    /** Transmet le nouvel état au parent : tentative immédiate (bornée à 8 s pour le récepteur), puis tâche Android en secours. */
    private void report(Context context,boolean urgent){
        Context app=context.getApplicationContext();
        try{if(SyncStore.shouldRun(app)&&SyncJobService.notificationsAllowed(app))SyncJobService.requestNow(app);}catch(Exception ignored){}
        if(!urgent)return;
        PendingResult pending=goAsync();
        Thread sync=new Thread(()->{try{SyncClient.synchronize(app,false);}catch(Exception ignored){}},"boussole-protection");
        sync.start();
        new Thread(()->{try{sync.join(8000);}catch(InterruptedException ignored){}finally{pending.finish();}},"boussole-protection-wait").start();
    }
}
