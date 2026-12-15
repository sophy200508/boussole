package fr.boussole.famille;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Short, persisted periodic jobs. Android chooses execution times; no permanent foreground service. */
public final class SyncJobService extends JobService {
    private static final int PERIODIC=41001, MANUAL=41002, NOTICE=41003, ACK=41004;
    private static final String CHANNEL="boussole_family_sync";
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final Map<Integer,Future<?>> running=new HashMap<>();
    private final Map<Integer,JobParameters> activeJobs=new HashMap<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    public static void createChannel(Context context){
        NotificationManager manager=context.getSystemService(NotificationManager.class);
        if(manager==null)return;
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Synchronisation familiale visible",NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("Indique quand Boussole transmet les rapports au compte parent associé.");channel.setShowBadge(false);manager.createNotificationChannel(channel);
    }
    public static boolean notificationsAllowed(Context context){
        createChannel(context);
        if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return false;
        NotificationManager manager=context.getSystemService(NotificationManager.class);
        if(manager==null||!manager.areNotificationsEnabled())return false;
        NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
        return channel!=null&&channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    public static void showNotification(Context context){
        if(!notificationsAllowed(context)||!SyncStore.shouldRun(context))return;
        Intent open=new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent intent=PendingIntent.getActivity(context,NOTICE,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification publicView=new Notification.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_boussole)
                .setContentTitle("Boussole · suivi familial activé").setContentText("Ouvrez Boussole pour consulter les accès et l’état de la synchronisation.").build();
        Notification notification=new Notification.Builder(context,CHANNEL).setSmallIcon(R.drawable.ic_boussole)
                .setContentTitle("Boussole · suivi familial activé")
                .setContentText(SyncStore.statusText(context)).setStyle(new Notification.BigTextStyle().bigText(SyncStore.statusText(context)))
                .setContentIntent(intent).setOngoing(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(publicView).setCategory(Notification.CATEGORY_STATUS).build();
        try{context.getSystemService(NotificationManager.class).notify(NOTICE,notification);}catch(SecurityException denied){/* Next job rechecks the grant. */}
    }
    public static void schedule(Context context){
        if(!SyncStore.shouldRun(context))return;
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        if(scheduler==null){SyncStore.status(context,"L’ordonnanceur Android est indisponible. Ouvrez l’application pour réessayer.",false);return;}
        if(scheduler.getPendingJob(PERIODIC)==null){
            JobInfo job=new JobInfo.Builder(PERIODIC,new ComponentName(context,SyncJobService.class))
                    .setPeriodic(15*60_000L,5*60_000L).setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(30_000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
            if(scheduler.schedule(job)!=JobScheduler.RESULT_SUCCESS)SyncStore.status(context,"Android n’a pas accepté la synchronisation programmée. Réessayez depuis l’application.",false);
        }
        showNotification(context);
    }
    public static void requestNow(Context context){
        if(!SyncStore.shouldRun(context))return;
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        if(scheduler==null)return;
        // 0.7.3 : délai maximal de 10 s, pour qu’Android ne repousse pas la demande au cycle suivant.
        JobInfo job=new JobInfo.Builder(MANUAL,new ComponentName(context,SyncJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setOverrideDeadline(10_000L).setBackoffCriteria(30_000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
        if(scheduler.getPendingJob(MANUAL)==null&&scheduler.schedule(job)!=JobScheduler.RESULT_SUCCESS)SyncStore.status(context,"La demande immédiate n’a pas été acceptée par Android.",false);
    }
    /**
     * Après réception de nouvelles règles : un passage unique, quelques secondes plus tard, pour que le parent voie la
     * révision réellement reçue sans attendre le cycle suivant. Android reste libre de le retarder.
     */
    public static void requestAck(Context context){
        if(!SyncStore.shouldRun(context))return;
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        if(scheduler==null||scheduler.getPendingJob(ACK)!=null)return;
        JobInfo job=new JobInfo.Builder(ACK,new ComponentName(context,SyncJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(5_000L).setOverrideDeadline(60_000L)
                .setBackoffCriteria(30_000L,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build();
        try{scheduler.schedule(job);}catch(RuntimeException refused){/* Le cycle périodique transmettra la révision. */}
    }
    public static void cancel(Context context){
        SyncClient.cancelTransfer();
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);if(scheduler!=null){scheduler.cancel(PERIODIC);scheduler.cancel(MANUAL);scheduler.cancel(ACK);}
        NotificationManager manager=context.getSystemService(NotificationManager.class);if(manager!=null)manager.cancel(NOTICE);
    }
    @Override public boolean onStartJob(JobParameters parameters){
        if(!SyncStore.shouldRun(this))return false;
        if(!notificationsAllowed(this)){SyncStore.status(this,"Synchronisation en pause : autorisez les notifications Boussole pour conserver un suivi visible.",false);return false;}
        showNotification(this);
        final int id=parameters.getJobId();
        activeJobs.put(id,parameters);
        Future<?> future=executor.submit(()->{
            boolean retry=false;
            try{SyncClient.synchronize(getApplicationContext());}
            catch(SyncClient.SyncFailure failure){retry=failure.retry&&SyncStore.shouldRun(this);}
            final boolean shouldRetry=retry;
            // A stopped run may finish after Android has restarted this same job ID.
            main.post(()->{if(activeJobs.get(id)==parameters){activeJobs.remove(id);running.remove(id);jobFinished(parameters,shouldRetry);showNotification(this);}});
        });
        running.put(id,future);return true;
    }
    @Override public boolean onStopJob(JobParameters parameters){
        int id=parameters.getJobId();
        if(activeJobs.get(id)==parameters){activeJobs.remove(id);Future<?> future=running.remove(id);if(future!=null)future.cancel(true);}
        return SyncStore.shouldRun(this)&&notificationsAllowed(this);
    }
    @Override public void onDestroy(){for(Future<?> future:running.values())future.cancel(true);running.clear();activeJobs.clear();executor.shutdownNow();super.onDestroy();}
}
