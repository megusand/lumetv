package br.gus.playerm3u;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** v3.21: mantém o processo vivo enquanto listas por link/GitHub
 *  atualizam. Antes era só uma Thread solta: ao sair do app, o Android
 *  matava o processo (Doze/cache) e a atualização parava no meio.
 *  O trabalho continua na thread da MainActivity; este serviço só
 *  segura o processo (foreground + wake lock parcial) e mostra o
 *  progresso na notificação. */
public class ListSyncService extends Service {
    static final String CHANNEL = "lumetv-listas";
    static final int NOTIF_ID = 4217;
    static volatile ListSyncService instance;
    PowerManager.WakeLock wake;

    public static void start(Context ctx, String title) {
        try {
            Intent i = new Intent(ctx, ListSyncService.class);
            i.putExtra("title", title == null ? "Atualizando listas" : title);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) {}
    }

    public static void progress(String text) {
        ListSyncService s = instance;
        if (s != null) s.show(text);
    }

    public static void stop(Context ctx) {
        try { ctx.stopService(new Intent(ctx, ListSyncService.class)); }
        catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        instance = this;
        String title = intent != null ? intent.getStringExtra("title") : null;
        Notification n = build(title == null ? "Atualizando listas" : title,
                "Baixando e lendo os canais… pode sair do app.");
        try {
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTIF_ID, n);
        } catch (Exception e) {
            try { startForeground(NOTIF_ID, n); } catch (Exception ignored) {}
        }
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && wake == null) {
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LumeTV:listas");
                wake.setReferenceCounted(false);
            }
            if (wake != null && !wake.isHeld()) wake.acquire(2 * 60 * 60 * 1000L);
        } catch (Exception ignored) {}
        return START_NOT_STICKY;
    }

    void show(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, build("Atualizando listas", text));
        } catch (Exception ignored) {}
    }

    Notification build(String title, String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26
                && nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL,
                    "Atualização de listas", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Progresso da atualização das listas salvas");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(0, 0, true)
                .setContentIntent(pi)
                .build();
    }

    @Override public void onDestroy() {
        instance = null;
        try { if (wake != null && wake.isHeld()) wake.release(); }
        catch (Exception ignored) {}
        super.onDestroy();
    }
}
