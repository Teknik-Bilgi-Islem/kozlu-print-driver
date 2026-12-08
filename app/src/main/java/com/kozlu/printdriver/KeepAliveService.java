package com.kozlu.printdriver;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

/**
 * Uygulama son kullanılanlardan kapatıldığında sürecin öldürülmesini önler.
 * Baskıyı yapmaz; onu sistemin bağladığı {@link KozluPrintService} yapar.
 */
public class KeepAliveService extends Service {

    private static final String TAG = "KozluKeepAlive";
    private static final String CHANNEL_ID = "keep_alive";
    private static final int NOTIFICATION_ID = 1;

    /** Servisi ayara göre başlatır veya durdurur. */
    static void sync(Context context) {
        Intent intent = new Intent(context, KeepAliveService.class);
        if (!PrinterSettings.load(context).runInBackground) {
            context.stopService(intent);
            return;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (IllegalStateException e) {
            // Android 12+ arka plandan başlatmayı reddedebilir; uygulama açılınca yeniden denenir.
            Log.w(TAG, "Could not start", e);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIFICATION_ID, notification());
        Log.i(TAG, "Running in foreground");
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        Log.i(TAG, "Task removed, staying alive");
    }

    @Override
    public void onDestroy() {
        Log.i(TAG, "Stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification notification() {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                    getString(R.string.keep_alive_channel), NotificationManager.IMPORTANCE_LOW);
            channel.setShowBadge(false);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return builder
                .setSmallIcon(R.drawable.ic_printer)
                .setColor(getColor(R.color.brand_red))
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.keep_alive_text))
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }
}
