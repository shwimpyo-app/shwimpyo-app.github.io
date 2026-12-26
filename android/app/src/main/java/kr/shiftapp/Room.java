package kr.shiftapp;

import android.content.Context;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Iterator;
import java.util.TreeMap;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;

/** 가족과 같이 보는 방. 앱을 열지 않아도 위젯이 일정을 직접 받아 암호를 푼다. 모양은 웹앱(index.html)의 방과 같다. */
class Room {
    static final String DB = "https://shwimpyo-59aa6-default-rtdb.asia-southeast1.firebasedatabase.app/r/";
    static final String[] COLOR = {"#e5484d", "#f08c00", "#2b9a66", "#3b74d6", "#8e4ec6", "#6b7280"};

    /** 웹앱이 넘긴 일정을 위젯이 쓰는 곳에 옮긴다. { 날짜: [[글, 색], ...] } */
    static synchronized void saved(Context c, String state) {
        SharedPreferences.Editor e = ShiftWidget.prefs(c).edit().putString("state", state);
        try {
            JSONObject s = new JSONObject(state);
            if (s.has("room") && s.has("ev")) e.putString("ev", s.getJSONObject("ev").toString()); else e.remove("ev");
        } catch (Exception x) { e.remove("ev"); }
        e.apply();
    }

    static String open(byte[] key, String box) throws Exception {
        String[] p = box.split("\\.");
        Cipher a = Cipher.getInstance("AES/GCM/NoPadding");
        a.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, Base64.getUrlDecoder().decode(p[0])));
        return new String(a.doFinal(Base64.getUrlDecoder().decode(p[1])), StandardCharsets.UTF_8);
    }

    /** 새로 받은 것이 있으면 true. 못 받으면 가진 것을 그대로 둔다. */
    static boolean fetch(Context c) {
        SharedPreferences p = ShiftWidget.prefs(c);
        try {
            String before = p.getString("state", "{}");
            JSONObject st = new JSONObject(before), room = st.optJSONObject("room");
            if (room == null) return false;
            String id = room.getString("i"), body = ShiftWidget.get(DB + id + ".json").trim();
            JSONObject all = body.equals("null") ? new JSONObject() : new JSONObject(body), e = all.optJSONObject("e");
            byte[] key = Base64.getUrlDecoder().decode(room.getString("k"));
            long today = LocalDate.now().toEpochDay();
            TreeMap<Long, ArrayList<JSONObject>> days = new TreeMap<>();
            if (e != null) for (Iterator<String> i = e.keys(); i.hasNext(); ) {
                try {
                    JSONObject o = new JSONObject(open(key, e.getString(i.next())));
                    if (o.getLong("n") >= today) days.computeIfAbsent(o.getLong("n"), k -> new ArrayList<>()).add(o);
                } catch (Exception ignored) { }
            }
            JSONObject ev = new JSONObject();
            for (Long n : days.keySet()) {
                ArrayList<JSONObject> l = days.get(n);
                l.sort((a, b) -> Long.compare(a.optLong("t"), b.optLong("t")));
                JSONArray a = new JSONArray();
                for (JSONObject o : l) a.put(new JSONArray().put(o.optString("x")).put(COLOR[Math.floorMod(o.optInt("c"), COLOR.length)]));
                ev.put("" + n, a);
            }
            // 가족 폰이면 근무도 주인이 고친 대로 바꾼다
            String after = before;
            if (st.optBoolean("view") && all.has("s")) after = shifts(st, new JSONObject(open(key, all.getString("s")))).toString();
            synchronized (Room.class) {
                if (!before.equals(p.getString("state", "{}"))) return false; // 받는 사이 앱이 더 새 것을 넘겼다
                p.edit().putString("state", after).putString("ev", ev.toString()).apply();
            }
            return true;
        } catch (Exception x) { return false; }
    }

    private static JSONObject shifts(JSONObject st, JSONObject d) throws Exception {
        JSONArray s = d.getJSONArray("s"), out = new JSONArray(), pat = new JSONArray();
        for (int i = 0; i < s.length(); i++) {
            JSONArray a = s.getJSONArray(i);
            out.put(new JSONObject().put("id", "v" + i).put("name", a.getString(0)).put("short", a.getString(1)).put("color", a.getString(2)).put("off", a.optInt(3) == 1));
        }
        String p = d.getString("p");
        for (int i = 0; i < p.length(); i++) pat.put("v" + p.charAt(i));
        JSONObject o = d.optJSONObject("o"), ov = new JSONObject();
        if (o != null) for (Iterator<String> i = o.keys(); i.hasNext(); ) { String k = i.next(); ov.put(k, "v" + o.getInt(k)); }
        return st.put("shifts", out).put("pattern", pat).put("anchor", d.getLong("a")).put("overrides", ov)
            .put("notes", d.optJSONObject("m") == null ? new JSONObject() : d.getJSONObject("m"));
    }
}
