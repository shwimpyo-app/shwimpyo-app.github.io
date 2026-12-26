package kr.shiftapp;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.NotificationManager;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** 웹앱을 그대로 띄우고, 위젯에 필요한 내용만 폰에 따로 저장한다. */
public class MainActivity extends Activity {
    static final String BASE = "https://shwimpyo-app.github.io/app/";
    private static final int PICK = 1, SAVE = 2, SOUND = 3;
    private WebView web;
    private ValueCallback<Uri[]> picker;
    /** 화면이 다시 만들어져도(글꼴·언어·밝기 변경 등) 옮길 내용이 남도록 앱 전체에서 하나만 둔다 */
    private static volatile String pendingImport;
    private String backupText;
    private boolean failed;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "ShiftNative");
        web.setWebViewClient(new WebViewClient() {
            /* 우리 앱 주소만 이 창에서 연다 (연결 통로가 다른 사이트에 열리지 않게) */
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (r.getUrl().toString().startsWith(BASE)) return false;
                if ("https".equals(r.getUrl().getScheme()) && r.hasGesture())
                    try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) { }
                return true;
            }
            /* 처음 열 때 인터넷이 없으면 안내를 띄우고 연결될 때까지 다시 시도한다 (한 번 열린 뒤에는 인터넷 없이도 열림) */
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame()) return;
                failed = true;
                v.loadDataWithBaseURL(null, "<meta name=viewport content='width=device-width'><body style='font:18px sans-serif;text-align:center;padding:40vh 20px 0;color:#667089'>인터넷에 연결되면 근무표가 열려요", "text/html", "utf-8", null);
                v.postDelayed(() -> { if (!isDestroyed()) v.loadUrl(BASE); }, 4000);
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (failed && url.startsWith(BASE) && "쉼표".equals(v.getTitle())) { failed = false; v.clearHistory(); }
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picker != null) picker.onReceiveValue(null);
                picker = cb;
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try { startActivityForResult(i, PICK); } catch (Exception e) { picker = null; return false; }
                return true;
            }
        });
        readImport(getIntent());
        web.loadUrl(BASE);
    }

    private void readImport(Intent i) {
        Uri u = i == null ? null : i.getData();
        if (u != null && "shiftapp".equals(u.getScheme())) pendingImport = u.getQueryParameter("d");
        if (i != null) i.setData(null);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        readImport(i);
        if (pendingImport != null) web.evaluateJavascript("window.shiftImport&&shiftImport()", null);
    }

    @Override protected void onActivityResult(int req, int res, Intent d) {
        Uri u = res == RESULT_OK && d != null ? d.getData() : null;
        if (req == PICK && picker != null) {
            picker.onReceiveValue(u == null ? null : new Uri[]{u});
            picker = null;
        } else if (req == SOUND && res == RESULT_OK && d != null) {
            Uri s = d.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            Alarms.prefs(this).edit().putString("sound", s == null ? null : s.toString()).apply();
            tellPage();
        } else if (req == SAVE && u != null && backupText != null) {
            try (OutputStream o = getContentResolver().openOutputStream(u, "wt")) {
                o.write(backupText.getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "저장했어요", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "저장하지 못했어요", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void tellPage() { web.evaluateJavascript("window.alarmChanged&&alarmChanged()", null); }
    @Override public void onRequestPermissionsResult(int q, String[] p, int[] r) { super.onRequestPermissionsResult(q, p, r); tellPage(); }

    @Override public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }
    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); tellPage(); ShiftWidget.refresh(this); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }

    class Bridge {
        @JavascriptInterface public void save(String json) {
            ShiftWidget.prefs(MainActivity.this).edit().putString("state", json).apply();
            ShiftWidget.draw(MainActivity.this);
            Alarms.save(getApplicationContext(), json);
        }
        @JavascriptInterface public String alarmStatus() {
            MainActivity c = MainActivity.this;
            NotificationManager n = getSystemService(NotificationManager.class);
            JSONObject o = new JSONObject();
            try {
                String s = Alarms.prefs(c).getString("sound", null);
                Ringtone r = s == null ? null : RingtoneManager.getRingtone(c, Uri.parse(s));
                o.put("next", Alarms.prefs(c).getLong("next", 0)).put("notif", n.areNotificationsEnabled())
                    .put("full", Build.VERSION.SDK_INT < 34 || n.canUseFullScreenIntent())
                    .put("exact", Build.VERSION.SDK_INT < 31 || getSystemService(AlarmManager.class).canScheduleExactAlarms())
                    .put("vol", getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_ALARM))
                    .put("sound", r == null ? "" : r.getTitle(c));
            } catch (Exception ignored) { }
            return o.toString();
        }
        @JavascriptInterface public void testAlarm() { Alarms.once(getApplicationContext(), Alarms.TEST, "시험 알람", System.currentTimeMillis() + 10000); }
        @JavascriptInterface public void pickSound() {
            String s = Alarms.prefs(MainActivity.this).getString("sound", null);
            Intent i = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, s == null ? RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) : Uri.parse(s));
            runOnUiThread(() -> { try { startActivityForResult(i, SOUND); } catch (Exception ignored) { } });
        }
        /** 알람을 막는 폰 설정을 여는 버튼 */
        @JavascriptInterface public void fix(String what) {
            runOnUiThread(() -> {
                Uri me = Uri.parse("package:" + getPackageName());
                try {
                    if ("notif".equals(what)) {
                        SharedPreferences p = Alarms.prefs(MainActivity.this);
                        if (Build.VERSION.SDK_INT >= 33 && !p.getBoolean("asked", false)) {
                            p.edit().putBoolean("asked", true).apply();
                            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9);
                        } else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
                    } else if ("full".equals(what) && Build.VERSION.SDK_INT >= 34) startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, me));
                    else if ("exact".equals(what) && Build.VERSION.SDK_INT >= 31) startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, me));
                    else startActivity(new Intent(Settings.ACTION_SOUND_SETTINGS));
                } catch (Exception e) { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me)); }
            });
        }
        @JavascriptInterface public String city() { return ShiftWidget.prefs(MainActivity.this).getString("city", ""); }
        @JavascriptInterface public void setCity(String name, double lat, double lon) {
            ShiftWidget.prefs(MainActivity.this).edit().putString("city", name).putString("lat", "" + lat).putString("lon", "" + lon)
                .remove("weather").remove("wtime").remove("pm10").remove("pm25").remove("dtime")
                .remove("air").remove("station").remove("ftime").apply();
            ShiftWidget.refresh(MainActivity.this);
        }
        /** 미세먼지를 볼 측정소. 빈 글자면 지역 대표 측정소 */
        @JavascriptInterface public String station() { return ShiftWidget.prefs(MainActivity.this).getString("station", ""); }
        @JavascriptInterface public void setStation(String name) {
            ShiftWidget.prefs(MainActivity.this).edit().putString("station", name).apply();
            ShiftWidget.draw(MainActivity.this);
        }
        @JavascriptInterface public boolean addWidget() {
            AppWidgetManager m = getSystemService(AppWidgetManager.class);
            return m.isRequestPinAppWidgetSupported() && m.requestPinAppWidget(new ComponentName(MainActivity.this, ShiftWidget.class), null, null);
        }
        @JavascriptInterface public void backup(String name, String json) {
            runOnUiThread(() -> {
                backupText = json;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), SAVE);
                } catch (Exception e) { Toast.makeText(MainActivity.this, "저장할 곳을 열 수 없어요", Toast.LENGTH_LONG).show(); }
            });
        }
        @JavascriptInterface public String takeImport() { String s = pendingImport; return s == null ? "" : s; }
        @JavascriptInterface public void doneImport() { pendingImport = null; }
        @JavascriptInterface public void look(String bg, boolean dark) {
            runOnUiThread(() -> {
                int c;
                try { c = Color.parseColor(bg); } catch (Exception e) { return; }
                getWindow().setStatusBarColor(c);
                getWindow().setNavigationBarColor(c);
                web.setBackgroundColor(c);
                getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            });
        }
    }
}
