package kr.shiftapp;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.RemoteViews;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.LocalDate;
import java.time.ZoneId;
import org.json.JSONArray;
import org.json.JSONObject;

/** 오늘 근무 + 날씨 위젯. 크기에 맞춰 그림 한 장으로 그린다. */
public class ShiftWidget extends AppWidgetProvider {
    static final String TICK = "kr.shiftapp.TICK";
    static final String[] WD = {"월", "화", "수", "목", "금", "토", "일"};

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("shift", Context.MODE_PRIVATE); }
    static int[] ids(Context c) { return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, ShiftWidget.class)); }

    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (AppWidgetManager.ACTION_APPWIDGET_OPTIONS_CHANGED.equals(a)) { draw(c); return; }
        if (AppWidgetManager.ACTION_APPWIDGET_DELETED.equals(a) || AppWidgetManager.ACTION_APPWIDGET_DISABLED.equals(a)) { super.onReceive(c, i); return; }
        Context app = c.getApplicationContext();
        draw(app);
        if (ids(app).length == 0) return;
        nextMidnight(app);
        PendingResult r = goAsync();
        new Thread(() -> { try { update(app); } finally { r.finish(); } }).start();
    }

    /** 앱을 열었을 때: 바로 그리고 날씨가 오래됐으면 새로 받는다. */
    static void refresh(Context c) {
        Context app = c.getApplicationContext();
        if (ids(app).length == 0) return;
        nextMidnight(app);
        new Thread(() -> { draw(app); update(app); }).start();
    }

    /** 같이 보는 일정과 날씨를 함께 받는다. 하나가 늦어도 먼저 온 것부터 그린다. */
    private static void update(Context app) {
        Thread t = new Thread(() -> { if (Room.fetch(app)) draw(app); });
        t.start();
        if (fetch(app)) draw(app);
        try { t.join(8500); } catch (InterruptedException ignored) { }
    }

    private static void nextMidnight(Context c) {
        long t = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() + 5000;
        PendingIntent p = PendingIntent.getBroadcast(c, 1, new Intent(c, ShiftWidget.class).setAction(TICK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        c.getSystemService(AlarmManager.class).set(AlarmManager.RTC, t, p);
    }

    /** 기상청·에어코리아 값을 모아 둔 곳. 지역마다 파일 하나 */
    static final String DATA = "https://raw.githubusercontent.com/shwimpyo-app/shwimpyo-app.github.io/data/";

    /** 관측값을 먼저 받고, 못 받거나 너무 오래됐을 때만 예측 자료로 대신한다. */
    private static synchronized boolean fetch(Context c) {
        SharedPreferences p = prefs(c);
        String lat = p.getString("lat", null), lon = p.getString("lon", null);
        long now = System.currentTimeMillis();
        if (lat == null || lon == null || Math.abs(now - p.getLong("ftime", 0)) < 10 * 60000L) return false;
        try {
            JSONObject w = new JSONObject(get(DATA + lat + "_" + lon + ".json"));
            long at = w.getJSONObject("current").getLong("at");
            w.getJSONObject("current").getDouble("temperature_2m");
            if (Math.abs(now - at) < 3 * 3600000L && lat.equals(p.getString("lat", null))) {
                p.edit().putString("weather", w.toString()).putLong("wtime", at).putString("air", w.toString()).putLong("ftime", now).apply();
                return true;
            }
        } catch (Exception ignored) { }
        return fetchModel(c);
    }

    /** 고른 측정소 값 [미세먼지, 초미세먼지]. 그 측정소가 쉬면 대표 측정소, 그것도 없으면 지역 안 아무 곳. 4시간 넘은 값은 쓰지 않는다. */
    static double[] measured(SharedPreferences p, StringBuilder name) {
        try {
            JSONObject o = new JSONObject(p.getString("air", "{}")), a = o.getJSONObject("air");
            java.util.ArrayList<String> order = new java.util.ArrayList<>();
            order.add(p.getString("station", "")); order.add(o.optString("d"));
            for (java.util.Iterator<String> i = a.keys(); i.hasNext(); ) order.add(i.next());
            for (String s : order) {
                JSONArray v = a.optJSONArray(s);
                if (v == null || Math.abs(System.currentTimeMillis() - v.optLong(2)) > 4 * 3600000L) continue;
                name.append(s);
                return new double[]{v.optDouble(0, 0), v.optDouble(1, 0)};
            }
        } catch (Exception ignored) { }
        return null;
    }

    private static boolean fetchModel(Context c) {
        boolean[] ok = new boolean[1];
        Thread t = new Thread(() -> ok[0] = fetchDust(c));
        t.start();
        boolean w = fetchWeather(c);
        try { t.join(9000); } catch (InterruptedException ignored) { }
        return w | ok[0];
    }

    static String get(String url) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setConnectTimeout(4000);
            h.setReadTimeout(4000);
            if (h.getResponseCode() != 200) throw new java.io.IOException();
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            try (InputStream in = h.getInputStream()) { for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n); }
            return o.toString("UTF-8");
        } finally { h.disconnect(); }
    }

    private static boolean fetchDust(Context c) {
        SharedPreferences p = prefs(c);
        String lat = p.getString("lat", null), lon = p.getString("lon", null);
        if (lat == null || lon == null || Math.abs(System.currentTimeMillis() - p.getLong("dtime", 0)) < 20 * 60000L) return false;
        try {
            JSONObject a = new JSONObject(get("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=" + lat + "&longitude=" + lon
                + "&current=pm10,pm2_5&timezone=Asia%2FSeoul")).getJSONObject("current");
            float pm10 = (float) a.getDouble("pm10"), pm25 = (float) a.getDouble("pm2_5");
            if (!lat.equals(p.getString("lat", null))) return false;
            p.edit().putFloat("pm10", pm10).putFloat("pm25", pm25).putLong("dtime", System.currentTimeMillis()).apply();
            return true;
        } catch (Exception e) { return false; }
    }

    /** 우리나라 등급. 미세먼지와 초미세먼지 가운데 나쁜 쪽. 0 좋음 1 보통 2 나쁨 3 최악(매우나쁨) */
    static int dust(float pm10, float pm25) {
        int a = Math.round(pm10), b = Math.round(pm25);
        return Math.max(a <= 30 ? 0 : a <= 80 ? 1 : a <= 150 ? 2 : 3, b <= 15 ? 0 : b <= 35 ? 1 : b <= 75 ? 2 : 3);
    }
    static final String[] DUST = {"좋음", "보통", "나쁨", "최악"};
    static final int[] DUST_C = {0xff2f80ed, 0xff1f9d61, 0xffe8790c, 0xffe5484d};

    private static boolean fetchWeather(Context c) {
        SharedPreferences p = prefs(c);
        String lat = p.getString("lat", null), lon = p.getString("lon", null);
        if (lat == null || lon == null || Math.abs(System.currentTimeMillis() - p.getLong("wtime", 0)) < 20 * 60000L) return false;
        try {
            JSONObject w = new JSONObject(get("https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon
                + "&current=temperature_2m,weather_code,is_day&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=Asia%2FSeoul&forecast_days=7"));
            w.getJSONObject("current").getDouble("temperature_2m");
            if (!lat.equals(p.getString("lat", null))) return false;
            p.edit().putString("weather", w.toString()).putLong("wtime", System.currentTimeMillis()).apply();
            return true;
        } catch (Exception e) { return false; }
    }

    static synchronized void draw(Context c) {
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (int id : ids(c)) {
            Bundle o = m.getAppWidgetOptions(id);
            boolean land = c.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            int w = o.getInt(land ? AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH : AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0);
            int h = o.getInt(land ? AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT : AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0);
            if (w <= 0) w = 330;
            if (h <= 0) h = 180;
            StringBuilder say = new StringBuilder();
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
            v.setImageViewBitmap(R.id.img, new Painter(c, Math.min(w, 700), Math.min(h, 500), say).bmp);
            v.setContentDescription(R.id.img, say.toString());
            v.setOnClickPendingIntent(R.id.img, PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN), PendingIntent.FLAG_IMMUTABLE));
            m.updateAppWidget(id, v);
        }
    }

    static String icon(int code, boolean day) {
        if (code == 0) return day ? "☀️" : "🌙";
        if (code <= 2) return day ? "⛅" : "☁️";
        if (code == 3) return "☁️";
        if (code <= 48) return "🌫️";
        if (code >= 95) return "⛈️";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "❄️";
        return "🌧️";
    }
    static String word(int code) {
        if (code == 0) return "맑음";
        if (code == 1) return "구름 조금";
        if (code == 2) return "구름 많음";
        if (code == 3) return "흐림";
        if (code <= 48) return "안개";
        if (code >= 95) return "천둥번개";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "눈";
        return "비";
    }

    static class Painter {
        static final int RED = 0xffe5484d;
        final Bitmap bmp;
        private final Canvas cv;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        private final float d;
        private JSONObject st, evs;
        private int bg = 0xffffffff, ink = 0xff1c2333, muted = 0xff667089, line = 0xffe6e9f1, accent = 0xff4257d6;

        Painter(Context c, int w, int h, StringBuilder say) {
            float den = Math.min(c.getResources().getDisplayMetrics().density, 3f);
            float s = Math.max(.72f, Math.min(1.3f, Math.min(w / 330f, h >= 140 ? h / 190f : h / 92f)));
            d = den * s;
            bmp = Bitmap.createBitmap(Math.round(w * den), Math.round(h * den), Bitmap.Config.ARGB_8888);
            cv = new Canvas(bmp);
            float W = w / s, H = h / s;
            SharedPreferences pf = prefs(c);
            try { st = new JSONObject(pf.getString("state", "{}")); } catch (Exception e) { st = new JSONObject(); }
            try { evs = new JSONObject(pf.getString("ev", "{}")); } catch (Exception e) { evs = new JSONObject(); }
            palette(c);
            p.setColor(bg);
            cv.drawRoundRect(0, 0, bmp.getWidth(), bmp.getHeight(), 24 * den, 24 * den, p);
            int today = (int) LocalDate.now().toEpochDay();
            JSONObject t = st.optBoolean("setup") ? shift(today) : null;
            if (t == null) {
                text("앱을 열어 근무를 맞춰 주세요", W / 2, H / 2 + 5, 16, ink, true, Paint.Align.CENTER);
                say.append("앱을 열어 근무를 맞춰 주세요");
                return;
            }
            boolean strip = h >= 140;
            float x = 18, y = strip ? 14 : Math.max(8, (H - 76) / 2);
            LocalDate now = LocalDate.now();
            String date = now.getMonthValue() + "월 " + now.getDayOfMonth() + "일 (" + WD[now.getDayOfWeek().getValue() - 1] + ")";
            text(date, x, y + 13, 13, muted, false, Paint.Align.LEFT);
            String name = t.optString("name");
            StringBuilder stn = new StringBuilder();
            double[] real = measured(pf, stn);
            int air = real != null ? dust((float) real[0], (float) real[1]) : pf.contains("pm10") && Math.abs(System.currentTimeMillis() - pf.getLong("dtime", 0)) < 3 * 3600000L ? dust(pf.getFloat("pm10", 0), pf.getFloat("pm25", 0)) : -1;
            float size = 30, wide = air < 0 ? W * .5f : Math.min(W * .5f, W - 36 - 100 - 56);
            while (size > 14 && width(name, size, true) > wide) size -= 1;
            text(name, x, y + 46, size, tint(color(t), .58f, ink), true, Paint.Align.LEFT);
            boolean off = t.optBoolean("off");
            String next = "";
            for (int i = 1; i <= 60; i++) {
                JSONObject n = shift(today + i);
                if (n != null && n.optBoolean("off") != off) { next = (off ? "다음 출근 " : "다음 휴무 ") + (i == 1 ? "내일" : i + "일 뒤"); break; }
            }
            JSONArray te = plans(today);
            say.append(date).append(' ').append(name).append(", ").append(next);
            if (te == null) text(fit(next, 13, W * .55f), x, y + 68, 13, ink, false, Paint.Align.LEFT);
            else {
                StringBuilder all = new StringBuilder();
                for (int i = 0; i < te.length(); i++) all.append(i > 0 ? ", " : "").append(te.optJSONArray(i).optString(0));
                int ec = parse(te.optJSONArray(0).optString(1), accent);
                String line1 = fit(all.toString(), 13, W * .55f - 14);
                p.setColor(tint(ec, .2f, bg));
                cv.drawRoundRect((x - 5) * d, (y + 54) * d, (x + width(line1, 13, false) + 5) * d, (y + 73) * d, 6 * d, 6 * d, p);
                text(line1, x, y + 68, 13, tint(ec, .45f, ink), false, Paint.Align.LEFT);
                say.append(", 오늘 일정 ").append(all);
            }

            JSONObject cur = null, day = null;
            String city = pf.getString("city", "");
            try {
                JSONObject w0 = new JSONObject(pf.getString("weather", "{}"));
                day = w0.optJSONObject("daily");
                if (Math.abs(System.currentTimeMillis() - pf.getLong("wtime", 0)) < 3 * 3600000L) cur = w0.optJSONObject("current");
            } catch (Exception ignored) { }
            float r = W - 18, right = 0;
            int k = dayIndex(day, now);
            if (city.isEmpty()) {
                text("앱 설정에서", r, y + 30, 13, muted, false, Paint.Align.RIGHT);
                text("날씨 지역을 골라 주세요", r, y + 48, 13, muted, false, Paint.Align.RIGHT);
            } else if (cur == null && k < 0) {
                right = width(city, 13, false);
                text(city, r, y + 13, 13, muted, false, Paint.Align.RIGHT);
                text("날씨 받는 중", r, y + 40, 14, muted, false, Paint.Align.RIGHT);
            } else {
                int code = cur != null ? cur.optInt("weather_code") : num(day, "weather_code", k);
                String temp = cur != null ? Math.round(cur.optDouble("temperature_2m")) + "°" : num(day, "temperature_2m_max", k) + "°";
                String sky = fit(city, 13, W * .35f) + " · " + word(code);
                right = width(sky, 13, false);
                text(sky, r, y + 13, 13, muted, false, Paint.Align.RIGHT);
                text(temp, r, y + 46, 30, ink, true, Paint.Align.RIGHT);
                String ic = icon(code, cur == null || cur.optInt("is_day", 1) == 1);
                float ix = r - width(temp, 30, true) - 8;
                text(ic, ix, y + 44, 24, ink, false, Paint.Align.RIGHT);
                if (air >= 0) {
                    float ax = ix - width(ic, 24, false) - 10 - width("미세먼지", 11, false) / 2;
                    text("미세먼지", ax, y + 30, 11, muted, false, Paint.Align.CENTER);
                    text(DUST[air], ax, y + 47, 15, DUST_C[air], true, Paint.Align.CENTER);
                }
                if (k >= 0) text(num(day, "temperature_2m_min", k) + "° / " + num(day, "temperature_2m_max", k) + "°  ☂ " + num(day, "precipitation_probability_max", k) + "%", r, y + 68, 13, ink, false, Paint.Align.RIGHT);
                say.append(", ").append(city).append(' ').append(word(code)).append(' ').append(temp);
                if (air >= 0) say.append(", 미세먼지 ").append(DUST[air]).append(real != null ? " (" + stn + " 측정소)" : "");
            }
            JSONArray hd = hol(today);
            if (hd != null) {
                float hx = x + width(date, 13, false) + 7, room = r - right - 10 - hx;
                boolean red = hd.optInt(1) == 0;
                if (room > 30) text(fit(hd.optString(0), 13, room), hx, y + 13, 13, red ? RED : ink, false, Paint.Align.LEFT);
                say.append(", 오늘 ").append(hd.optString(0));
            }
            if (!strip) return;
            float top = Math.max(y + 80, H - 96);
            // 위젯을 크게 늘려 가운데가 비면 다가오는 일정을 적는다
            int rows = (int) ((top - y - 80 - 24) / 23), used = 0;
            if (rows > 0) for (int n = today; n <= today + 60 && used < rows; n++) {
                JSONArray a = plans(n);
                LocalDate dt = LocalDate.ofEpochDay(n);
                for (int i = 0; a != null && i < a.length() && used < rows; i++) {
                    if (used == 0) text("다가오는 일정", x, y + 96, 12, muted, false, Paint.Align.LEFT);
                    float ly = y + 118 + 23 * used++;
                    int ec = parse(a.optJSONArray(i).optString(1), muted);
                    if (i == 0) text(n == today ? "오늘" : dt.getMonthValue() + "/" + dt.getDayOfMonth() + " " + WD[dt.getDayOfWeek().getValue() - 1], x, ly, 14, muted, false, Paint.Align.LEFT);
                    p.setColor(ec);
                    cv.drawCircle((x + 66) * d, (ly - 5) * d, 4 * d, p);
                    String t1 = fit(a.optJSONArray(i).optString(0), 15, W - 18 - x - 78);
                    text(t1, x + 78, ly, 15, ink, false, Paint.Align.LEFT);
                    say.append(used == 1 ? ", 다가오는 일정 " : ", ").append(dt.getDayOfMonth()).append("일 ").append(t1);
                }
            }
            p.setColor(line);
            cv.drawRect(18 * d, top * d, r * d, top * d + Math.max(1, den), p);
            int cols = W >= 300 ? 6 : 5;
            float cw = (W - 24) / cols;
            // 앞으로 며칠 안에 공휴일이나 같이 보는 일정이 있을 때만 이름 줄을 끼운다. 같은 날이면 일정을 쓰고, 공휴일은 빨간 날짜로 남는다
            boolean names = false;
            for (int i = 1; i <= cols; i++) { JSONArray a = hol(today + i); names |= (a != null && a.optInt(1) <= 1) || plans(today + i) != null; }
            float a1 = names ? 14 : 18, a2 = names ? 19 : 24, a3 = names ? 40 : 48, a4 = names ? 35 : 41, a5 = names ? 70 : 67, a6 = names ? 86 : 84;
            for (int i = 0; i < cols; i++) {
                LocalDate dt = now.plusDays(i + 1);
                float cx = 12 + cw * i + cw / 2;
                int wd = dt.getDayOfWeek().getValue();
                JSONArray ho = hol(today + i + 1);
                boolean red = ho != null && ho.optInt(1) == 0;
                JSONArray de = plans(today + i + 1);
                if (de != null) {
                    int ec = parse(de.optJSONArray(0).optString(1), accent);
                    String more = de.length() > 1 ? "+" + (de.length() - 1) : "", et = fit(de.optJSONArray(0).optString(0), 10, cw - 8 - width(more, 10, false)) + more;
                    float ew = width(et, 10, false) / 2 + 3;
                    p.setColor(tint(ec, .2f, bg));
                    cv.drawRoundRect((cx - ew) * d, (top + 42) * d, (cx + ew) * d, (top + 55.5f) * d, 4 * d, 4 * d, p);
                    text(et, cx, top + 52, 10, tint(ec, .45f, ink), false, Paint.Align.CENTER);
                    say.append(", ").append(dt.getDayOfMonth()).append("일 일정 ").append(de.optJSONArray(0).optString(0)).append(more);
                }
                if (ho != null && ho.optInt(1) <= 1) {
                    if (de == null) text(fit(ho.optString(0), 10, cw - 2), cx, top + 52, 10, red ? RED : ink, false, Paint.Align.CENTER);
                    say.append(", ").append(dt.getDayOfMonth()).append("일 ").append(ho.optString(0));
                }
                text(WD[wd - 1] + " " + dt.getDayOfMonth(), cx, top + a1, 12, wd == 7 || red ? RED : wd == 6 ? 0xff4b7bec : muted, false, Paint.Align.CENTER);
                JSONObject sh = shift(today + i + 1);
                if (sh != null) {
                    p.setColor(tint(color(sh), .2f, bg));
                    float hw = Math.min(cw / 2 - 3, 21);
                    cv.drawRoundRect((cx - hw) * d, (top + a2) * d, (cx + hw) * d, (top + a3) * d, 8 * d, 8 * d, p);
                    text(sh.optString("short"), cx, top + a4, 14, tint(color(sh), .58f, ink), true, Paint.Align.CENTER);
                }
                int j = dayIndex(day, dt);
                if (j >= 0) {
                    text(icon(num(day, "weather_code", j), true), cx, top + a5, 15, ink, false, Paint.Align.CENTER);
                    text(num(day, "temperature_2m_min", j) + "/" + num(day, "temperature_2m_max", j) + "°", cx, top + a6, 11, muted, false, Paint.Align.CENTER);
                }
            }
        }

        private void palette(Context c) {
            String look = st.optString("look", "auto");
            boolean dark = "dark".equals(look) || (!"light".equals(look)
                && (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
            JSONObject pal = st.optJSONObject("pal");
            JSONArray a = pal == null ? null : pal.optJSONArray(dark ? "d" : "l");
            if (a == null || a.length() < 7) return;
            bg = parse(a.optString(1), bg); ink = parse(a.optString(2), ink); muted = parse(a.optString(3), muted);
            line = parse(a.optString(4), line); accent = parse(a.optString(6), accent);
        }

        /** [이름, 종류]. 종류 0 은 공휴일, 1 은 명절처럼 많이 챙기는 날. 웹앱이 넘겨준다 */
        private JSONArray hol(int n) { JSONObject h = st.optJSONObject("hol"); return h == null ? null : h.optJSONArray("" + n); }
        /** 그날의 같이 보는 일정과 내 메모 [[글, 색], ...]. 없으면 null */
        private JSONArray plans(int n) {
            JSONArray out = new JSONArray(), a = evs.optJSONArray("" + n);
            for (int i = 0; a != null && i < a.length(); i++) if (a.optJSONArray(i) != null) out.put(a.optJSONArray(i));
            JSONObject m = st.optJSONObject("notes");
            String note = m == null ? "" : m.optString("" + n).trim().replaceAll("\\s+", " ");
            if (!note.isEmpty()) out.put(new JSONArray().put(note).put(""));
            return out.length() == 0 ? null : out;
        }
        private JSONObject shift(int n) { return Shifts.at(st, n); }
        private int color(JSONObject s) { return parse(s.optString("color"), accent); }
        private static int parse(String s, int def) { try { return Color.parseColor(s); } catch (Exception e) { return def; } }
        private static int tint(int c, float f, int base) {
            return Color.rgb(Math.round(Color.red(c) * f + Color.red(base) * (1 - f)), Math.round(Color.green(c) * f + Color.green(base) * (1 - f)), Math.round(Color.blue(c) * f + Color.blue(base) * (1 - f)));
        }
        private static int dayIndex(JSONObject day, LocalDate dt) {
            JSONArray t = day == null ? null : day.optJSONArray("time");
            for (int i = 0; t != null && i < t.length(); i++) if (dt.toString().equals(t.optString(i))) return i;
            return -1;
        }
        private static int num(JSONObject day, String key, int i) {
            JSONArray a = day.optJSONArray(key);
            return a == null ? 0 : (int) Math.round(a.optDouble(i, 0));
        }
        private void font(float size, boolean bold) {
            p.setTypeface(Typeface.create(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL));
            p.setTextSize(size * d);
        }
        private float width(String s, float size, boolean bold) { font(size, bold); return p.measureText(s) / d; }
        private String fit(String s, float size, float max) {
            if (width(s, size, false) <= max) return s;
            while (s.length() > 1 && width(s + "…", size, false) > max) s = s.substring(0, s.length() - 1);
            return s + "…";
        }
        private void text(String s, float x, float y, float size, int color, boolean bold, Paint.Align al) {
            font(size, bold); p.setColor(color); p.setTextAlign(al); cv.drawText(s, x * d, y * d, p);
        }
    }
}
