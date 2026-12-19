package dev.muse.softap5gloop;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;

/**
 * Foreground-service keeper: holds a persistent root shell and re-asserts
 * the SoftAP band properties every 2 seconds so OPPO's region gate cannot
 * drop the hotspot back to 2.4GHz. Survives the UI closing; retries until
 * root (TempRoot) becomes available after boot.
 */
public class KeeperService extends Service {
    public static final String ACTION_STOP = "dev.muse.softap5gloop.STOP_KEEPER";
    private static final int NOTIF_ID = 5;
    static final String CHANNEL = "keeper";

    public static volatile boolean running = false;
    public static volatile boolean rootOk = false;

    private static final String STORE =
            "/data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml";
    private static final String WPA3_PATCH =
            "setenforce 0\n"
            + "sed -e 's/name=\"SecurityType\" value=\"2\"/name=\"SecurityType\" value=\"3\"/' "
            + "-e 's/name=\"SecurityType\" value=\"1\"/name=\"SecurityType\" value=\"3\"/' "
            + STORE + " > /data/local/tmp/.sapx 2>/dev/null\n"
            + "cat /data/local/tmp/.sapx > " + STORE + " 2>/dev/null\n"
            + "setenforce 1\n";

    private volatile boolean stopRequested = false;
    private Thread worker;
    private Process suProc;
    private BufferedWriter suIn;
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("ui", MODE_PRIVATE);
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "Keeper loop", NotificationManager.IMPORTANCE_LOW));
        }
        running = true;
        startForegroundCompat(buildNotification());
        // ColorOS freezes background apps aggressively; hold a partial wake
        // lock and keep a watchdog alarm armed so a killed keeper revives.
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SoftAP5G:keeper");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire();
        }
        BootReceiver.scheduleWatchdog(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            prefs.edit().putBoolean("loop_desired", false).commit();
            stopRequested = true;
            BootReceiver.cancelWatchdog(this);
            closeShell();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        BootReceiver.scheduleWatchdog(this);
        if (worker == null || !worker.isAlive()) {
            stopRequested = false;
            worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    workLoop();
                }
            }, "keeper");
            worker.start();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopRequested = true;
        closeShell();
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        running = false;
        rootOk = false;
        super.onDestroy();
    }

    private void workLoop() {
        int cycle = 0;
        int lastBand = Integer.MIN_VALUE;
        while (!stopRequested) {
            if (!ensureShell()) {
                if (rootOk) {
                    rootOk = false;
                    updateNotification();
                }
                sleepQuiet(15000);
                continue;
            }
            if (!rootOk) {
                rootOk = true;
                lastBand = Integer.MIN_VALUE;
                sendSetup();
                updateNotification();
            }
            int band = prefs.getInt("loopband", 0);
            boolean ok = true;
            if (band != lastBand) {
                ok &= send("cmd wifi force-country-code enabled US\n");
                ok &= send(channelCmdFor(band) + "\n");
                lastBand = band;
            }
            ok &= send(propsFor(band) + "\n");
            cycle++;
            if (prefs.getBoolean("wpa3_force", true) && cycle % 30 == 1) {
                ok &= send(WPA3_PATCH);
            }
            if (!ok) {
                closeShell();
                rootOk = false;
                updateNotification();
                sleepQuiet(3000);
                continue;
            }
            sleepQuiet(2000);
        }
    }

    private void sendSetup() {
        // Kill any legacy script loop, then self-grant the permissions the
        // boot path needs (notification + exact alarm) while root is here.
        send("touch /data/local/tmp/softap5g_loop.stop\n"
                + "for p in $(pgrep -f softap5g_loop); do kill -9 $p 2>/dev/null; done\n"
                + "rm -f /data/local/tmp/softap5g_loop.pid\n"
                + "pm grant dev.muse.softap5gloop android.permission.POST_NOTIFICATIONS\n"
                + "cmd appops set dev.muse.softap5gloop SCHEDULE_EXACT_ALARM allow\n"
                // Exempt ourselves from battery optimization / background
                // restrictions so ColorOS does not freeze the keeper.
                + "dumpsys deviceidle whitelist +dev.muse.softap5gloop\n"
                + "cmd appops set dev.muse.softap5gloop RUN_IN_BACKGROUND allow\n"
                + "cmd appops set dev.muse.softap5gloop RUN_ANY_IN_BACKGROUND allow\n");
    }

    private boolean ensureShell() {
        if (suProc != null) {
            try {
                suProc.exitValue();
                closeShell();
            } catch (IllegalThreadStateException e) {
                return true; // still alive
            }
        }
        try {
            suProc = new ProcessBuilder("su", "-c", "sh")
                    .redirectErrorStream(true)
                    .start();
            suIn = new BufferedWriter(new OutputStreamWriter(suProc.getOutputStream()));
            Thread.sleep(400);
            try {
                suProc.exitValue();
                closeShell();
                return false; // su denied / TempRoot not applied yet
            } catch (IllegalThreadStateException e) {
                return true;
            }
        } catch (Exception e) {
            closeShell();
            return false;
        }
    }

    private boolean send(String cmd) {
        try {
            suIn.write(cmd);
            suIn.flush();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private synchronized void closeShell() {
        try {
            if (suIn != null) {
                suIn.close();
            }
        } catch (Exception e) {
            // ignore
        }
        if (suProc != null) {
            suProc.destroy();
        }
        suIn = null;
        suProc = null;
    }

    private void sleepQuiet(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            // stop flag is checked by the loop
        }
    }

    private String propsFor(int band) {
        if (band == 5) {
            return "setprop oplus.softap.band 5Gband1orband4";
        }
        if (band == 6) {
            return "setprop oplus.softap6g.band 6Gband1";
        }
        return "setprop oplus.softap.band 5Gband1orband4\n"
                + "setprop oplus.softap6g.band 6Gband1";
    }

    private String channelCmdFor(int band) {
        if (band == 5) {
            return "cmd wifi force-softap-channel enabled 5180";
        }
        if (band == 6) {
            return "cmd wifi force-softap-channel enabled 5955";
        }
        return "cmd wifi force-softap-channel disabled";
    }

    private Notification buildNotification() {
        boolean ja = prefs.getBoolean("ja", true);
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent openPi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent stop = new Intent(this, KeeperService.class);
        stop.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String text;
        if (rootOk) {
            text = ja ? "キーパーループ動作中" : "Keeper loop running";
        } else {
            text = ja ? "root 待ち（TempRoot 適用後に自動開始）"
                    : "Waiting for root (starts automatically)";
        }
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("SoftAP 5G")
                .setContentText(text)
                .setContentIntent(openPi)
                .addAction(new Notification.Action.Builder(null,
                        ja ? "停止" : "Stop", stopPi).build())
                .setOngoing(true)
                .build();
    }

    private void updateNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIF_ID, buildNotification());
        }
    }

    private void startForegroundCompat(Notification n) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, n);
        }
    }
}
