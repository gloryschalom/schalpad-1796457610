package com.schaltech.schalpad;

import android.app.*;
import android.content.*;
import android.os.*;

public class PadKeepAliveService extends Service {
    private static final String CHANNEL = "schalpad_bluetooth";
    @Override public void onCreate() {
        super.onCreate();
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL, "SCHAL PAD Bluetooth", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Maintient SCHAL PAD actif pendant le jeu.");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 7041, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Notification n = b.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("SCHAL PAD actif")
            .setContentText("Manette Bluetooth maintenue en arrière-plan.")
            .setContentIntent(pending).setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE).build();
        startForeground(7041, n);
    }
    @Override public int onStartCommand(Intent intent, int flags, int id) {
        return START_STICKY;
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
