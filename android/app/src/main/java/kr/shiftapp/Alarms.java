package kr.shiftapp;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.json.JSONArray;
import org.json.JSONObject;

/** 근무에 맞는 다음 알람 하나를 폰에 예약한다. 울리면 그다음 것을 다시 예약한다. */
final class Alarms {
    static final String FIRE = "kr.shiftapp.FIRE", SNOOZE = "kr.shiftapp.SNOOZE", TEST = "kr.shiftapp.TEST";

    /** 폰을 껐다 켠 뒤 잠금을 풀기 전에도 읽을 수 있는 저장 공간 */
    static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("alarm", Context.MODE_PRIVATE);
    }
    static JSONObject state(Context c) {
        try { return new JSONObject(prefs(c).getString("state", "{}")); } catch (Exception e) { return new JSONObject(); }
    }
    static void save(Context c, String json) {
        prefs(c).edit().putString("state", json).commit();
        schedule(c, System.currentTimeMillis());
    }

    private static boolean rings(JSONObject st, JSONObject a, LocalDate date) {
        if (!a.optBoolean("on")) return false;
        JSONObject s = Shifts.at(st, (int) date.toEpochDay() - (a.optBoolean("next") ? 1 : 0));
        return s != null && !s.optBoolean("off") && s.optString("id").equals(a.optString("s"));
    }

    /** now 뒤에 처음 울릴 시각. 없으면 0 */
    static long next(JSONObject st, long now) {
        JSONArray l = st.optJSONArray("alarms");
        if (l == null || !st.optBoolean("setup")) return 0;
        ZoneId z = ZoneId.systemDefault();
        LocalDate today = Instant.ofEpochMilli(now).atZone(z).toLocalDate();
        long best = Long.MAX_VALUE;
        for (int i = 0; i < l.length(); i++) {
            JSONObject a = l.optJSONObject(i);
            if (a == null || !a.optBoolean("on")) continue;
            for (int d = 0; d < 400; d++) {
                LocalDate date = today.plusDays(d);
                if (!rings(st, a, date)) continue;
                long t = date.atTime(a.optInt("h") % 24, a.optInt("m") % 60).atZone(z).toInstant().toEpochMilli();
                if (t > now) { best = Math.min(best, t); break; }
            }
        }
        return best == Long.MAX_VALUE ? 0 : best;
    }

    /** 시각 t 에 울려야 하는 알람들의 글. 그사이 휴무로 바뀌었으면 null */
    static String textAt(JSONObject st, long t) {
        JSONArray l = st.optJSONArray("alarms");
        if (l == null) return null;
        LocalDateTime w = LocalDateTime.ofInstant(Instant.ofEpochMilli(t), ZoneId.systemDefault());
        StringBuilder b = null;
        for (int i = 0; i < l.length(); i++) {
            JSONObject a = l.optJSONObject(i);
            if (a == null || a.optInt("h") != w.getHour() || a.optInt("m") != w.getMinute() || !rings(st, a, w.toLocalDate())) continue;
            JSONObject s = Shifts.byId(st, a.optString("s"));
            String n = a.optString("n");
            if (b == null) b = new StringBuilder(); else b.append(", ");
            b.append(n.isEmpty() ? (s == null ? "" : s.optString("name")) + " 알람" : n);
        }
        return b == null ? null : b.toString();
    }

    static synchronized void schedule(Context c, long after) {
        long t = next(state(c), after);
        PendingIntent p = intent(c, FIRE, null, t);
        AlarmManager m = c.getSystemService(AlarmManager.class);
        m.cancel(p);
        if (t > 0) set(c, t, p);
        prefs(c).edit().putLong("next", t).apply();
    }
    static void once(Context c, String action, String text, long t) { set(c, t, intent(c, action, text, t)); }

    private static void set(Context c, long t, PendingIntent p) {
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN), PendingIntent.FLAG_IMMUTABLE);
        try { c.getSystemService(AlarmManager.class).setAlarmClock(new AlarmManager.AlarmClockInfo(t, open), p); }
        catch (SecurityException e) { c.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, p); }
    }
    private static PendingIntent intent(Context c, String action, String text, long t) {
        Intent i = new Intent(c, AlarmReceiver.class).setAction(action).putExtra("text", text).putExtra("t", t);
        return PendingIntent.getBroadcast(c, 0, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
