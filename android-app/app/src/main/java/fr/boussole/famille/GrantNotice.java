package fr.boussole.famille;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import java.time.ZoneId;

/**
 * Version 0.7.1 : notification « Temps en plus accordé » dès que ce téléphone reçoit l’accord du parent, même si
 * l’écran de pause n’est plus affiché (écran éteint, retour à l’accueil). Retirée d’elle-même à la fin du temps accordé.
 * Sans autorisation des notifications, rien n’est affiché : l’écran de pause l’annonce quand il est rouvert.
 */
final class GrantNotice {
    private static final String CHANNEL = "boussole_extra_time";
    private static final int ID = 4107;
    /** Seul un accord appliqué à l’instant (pendant cette synchronisation) est annoncé. */
    private static final long JUST_MS = 2 * 60000L;

    private GrantNotice() { }

    static void afterSync(Context context) {
        try {
            ExtraTime.Answer answer = ExtraTime.answer(context);
            long until = ExtraTime.activeUntil(context), now = System.currentTimeMillis();
            if (answer == null || !answer.granted() || until <= 0 || answer.at > now || now - answer.at > JUST_MS) return;
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager == null || !manager.areNotificationsEnabled()) return;
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Temps en plus accordé", NotificationManager.IMPORTANCE_HIGH);
            channel.setDescription("Prévient quand votre parent accepte une demande de temps en plus.");
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
            String text = ExtraTime.grantedText(until, ZoneId.systemDefault());
            PendingIntent open = PendingIntent.getActivity(context, ID,
                    new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification notification = new Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_boussole)
                    .setContentTitle(ExtraTime.grantedTitle(answer.minutes)).setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text)).setContentIntent(open).setAutoCancel(true)
                    .setCategory(Notification.CATEGORY_STATUS).setTimeoutAfter(Math.max(60000L, until - now)).build();
            manager.notify(ID, notification);
        } catch (RuntimeException unavailable) {
            // Notification impossible : le temps en plus reste appliqué et l’écran de pause l’annonce.
        }
    }
}
