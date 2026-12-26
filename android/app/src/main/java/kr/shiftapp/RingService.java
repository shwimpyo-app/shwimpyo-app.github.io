package kr.shiftapp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** 끌 때까지 소리와 진동을 낸다. 10분 동안 아무도 안 끄면 멈추고 알림을 남긴다. */
public class RingService extends Service {
    static volatile String current;
    static Runnable onStop;
    private static final int ID = 7;
    private final Handler h = new Handler(Looper.getMainLooper());
    private MediaPlayer mp;
    private PowerManager.WakeLock lock;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public int onStartCommand(Intent i, int f, int id) {
        String a = i == null ? "stop" : i.getAction();
        if ("ring".equals(a)) {
            String text = i.getStringExtra("text");
            current = text == null ? "알람" : text;
            startForeground(ID, note(current));
            start();
        } else {
            if ("snooze".equals(a) && current != null) Alarms.once(this, Alarms.SNOOZE, current, System.currentTimeMillis() + 5 * 60000L);
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void start() {
        h.removeCallbacksAndMessages(null);
        if (lock == null) {
            lock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "shiftapp:ring");
            lock.acquire(11 * 60000L);
        }
        if (mp == null) {
            String s = Alarms.prefs(this).getString("sound", null);
            Uri def = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM);
            if ((s == null || !play(Uri.parse(s))) && (def == null || !play(def)))
                play(Uri.parse("android.resource://" + getPackageName() + "/" + R.raw.beep));
        }
        AudioAttributes at = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
        getSystemService(Vibrator.class).vibrate(VibrationEffect.createWaveform(new long[]{0, 700, 500}, 0), at);
        h.postDelayed(() -> {
            NotificationManager m = getSystemService(NotificationManager.class);
            m.notify(ID + 1, new Notification.Builder(this, channel()).setSmallIcon(R.drawable.ic_note).setContentTitle("놓친 알람")
                .setContentText(current).setAutoCancel(true).setContentIntent(open()).build());
            stopSelf();
        }, 10 * 60000L);
    }

    private boolean play(Uri u) {
        MediaPlayer p = new MediaPlayer();
        try {
            p.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            p.setDataSource(this, u);
            p.setLooping(true);
            p.prepare();
            p.start();
            mp = p;
            return true;
        } catch (Exception e) { p.release(); return false; }
    }

    private String channel() {
        NotificationChannel ch = new NotificationChannel("ring", "근무 알람", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        return "ring";
    }
    private PendingIntent open() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN), PendingIntent.FLAG_IMMUTABLE);
    }
    private Notification.Action act(String label, String action) {
        return new Notification.Action.Builder(null, label, PendingIntent.getService(this, 0, new Intent(this, RingService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE)).build();
    }
    private Notification note(String text) {
        PendingIntent full = PendingIntent.getActivity(this, 1, new Intent(this, RingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, channel()).setSmallIcon(R.drawable.ic_note).setContentTitle(text).setContentText("쉼표 알람이 울리고 있어요")
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(true)
            .setContentIntent(full).setFullScreenIntent(full, true).addAction(act("끄기", "stop")).addAction(act("5분 뒤 다시", "snooze")).build();
    }

    @Override public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (mp != null) { try { mp.stop(); } catch (Exception ignored) { } mp.release(); mp = null; }
        getSystemService(Vibrator.class).cancel();
        if (lock != null && lock.isHeld()) lock.release();
        current = null;
        if (onStop != null) onStop.run();
        super.onDestroy();
    }
}
