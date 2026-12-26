package kr.shiftapp;

import org.json.JSONArray;
import org.json.JSONObject;

/** 웹앱의 shiftAt 과 같은 계산. n 은 1970-01-01 부터 센 날수. */
final class Shifts {
    static JSONObject at(JSONObject st, int n) {
        JSONObject ov = st.optJSONObject("overrides");
        JSONObject s = ov == null ? null : byId(st, ov.optString("" + n));
        if (s != null) return s;
        JSONArray pt = st.optJSONArray("pattern");
        if (pt == null || pt.length() == 0) return null;
        return byId(st, pt.optString(Math.floorMod(n - st.optInt("anchor"), pt.length())));
    }
    static JSONObject byId(JSONObject st, String id) {
        JSONArray a = st.optJSONArray("shifts");
        for (int i = 0; a != null && !id.isEmpty() && i < a.length(); i++) {
            JSONObject s = a.optJSONObject(i);
            if (s != null && id.equals(s.optString("id"))) return s;
        }
        return null;
    }
}
