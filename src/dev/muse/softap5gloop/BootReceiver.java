package dev.muse.softap5gloop;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

/**
 * Restarts the keeper after boot when the user left it enabled.
 * Android 12+ restricts foreground-service starts from the background,
 * so the boot path goes through an exact alarm (an allowed exemption);
 * if that is unavailable it falls back to a tap-to-start notification.
 * The service itself waits for root, so TempRoot can be applied later.
 */
public class BootReceiver extends BroadcastReceiver {
    static final String ACTION_START = "dev.muse.softap5gloop.START_KEEPER";
    private static final long WATCHDOG_MS = 10 * 60 * 1000L;

    /**
     * Arms a repeating exact alarm that revives the keeper if ColorOS
     * killed it in the background. Each firing re-arms the next one.
     */
    static void scheduleWatchdog(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                return;
            }
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + WATCHDOG_MS, watchdogPi(context));
        } catch (Exception e) {
            // Watchdog is best-effort; the FGS itself is the primary path.
        }
    }

    static void cancelWatchdog(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                am.cancel(watchdogPi(context));
            }
        } catch (Exception e) {
            // ignore
        }
    }

    private static PendingIntent watchdogPi(Context context) {
        Intent i = new Intent(context, BootReceiver.class);
        i.setAction(ACTION_START);
        return PendingIntent.getBroadcast(context, 4, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        SharedPreferences prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE);
        if (!prefs.getBoolean("loop_desired", true)) {
            return;
        }
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            if (!scheduleAlarm(context)) {
                startKeeper(context);
            }
        } else if (ACTION_START.equals(action)) {
            scheduleWatchdog(context);
            startKeeper(context);
        }
    }

    private boolean scheduleAlarm(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                return false;
            }
            Intent i = new Intent(context, BootReceiver.class);
            i.setAction(ACTION_START);
            PendingIntent pi = PendingIntent.getBroadcast(context, 2, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + 3000, pi);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void startKeeper(Context context) {
        try {
            Intent svc = new Intent(context, KeeperService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
        } catch (Exception e) {
            // Background FGS start refused: ask the user to tap once.
            NotificationManager nm = (NotificationManager)
                    context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            if (nm.getNotificationChannel(KeeperService.CHANNEL) == null) {
                nm.createNotificationChannel(new NotificationChannel(
                        KeeperService.CHANNEL, "Keeper loop",
                        NotificationManager.IMPORTANCE_LOW));
            }
            boolean ja = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
                    .getBoolean("ja", true);
            PendingIntent openPi = PendingIntent.getActivity(context, 3,
                    new Intent(context, MainActivity.class),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Notification n = new Notification.Builder(context, KeeperService.CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_upload)
                    .setContentTitle("SoftAP 5G")
                    .setContentText(ja ? "タップしてキーパーループを開始"
                            : "Tap to start the keeper loop")
                    .setContentIntent(openPi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(6, n);
        }
    }
}
