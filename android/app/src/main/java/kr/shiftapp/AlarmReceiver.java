package kr.shiftapp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        long now = System.currentTimeMillis();
        if (Alarms.FIRE.equals(a)) {
            long t = i.getLongExtra("t", now);
            String text = Alarms.textAt(Alarms.state(c), t);
            if (text != null) ring(c, text);
            Alarms.schedule(c, Math.max(now, t));
        } else if (Alarms.SNOOZE.equals(a) || Alarms.TEST.equals(a)) {
            ring(c, i.getStringExtra("text"));
        } else {
            /* 폰 켜짐, 앱 업데이트, 시각 바뀜: 다시 예약 */
            Alarms.schedule(c, now);
        }
    }
    private static void ring(Context c, String text) {
        c.startForegroundService(new Intent(c, RingService.class).setAction("ring").putExtra("text", text));
    }
}
