package kr.shiftapp;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

/** 잠금 화면 위에 뜨는 알람 화면 */
public class RingActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (RingService.current == null) { finish(); return; }
        float d = getResources().getDisplayMetrics().density;
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding((int) (28 * d), (int) (120 * d), (int) (28 * d), (int) (56 * d));
        l.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xff4a57d8, 0xff232a66}));
        TextClock c = new TextClock(this);
        c.setFormat12Hour("h:mm");
        c.setFormat24Hour("H:mm");
        c.setTextSize(76);
        c.setTextColor(0xffffffff);
        c.setGravity(Gravity.CENTER);
        l.addView(c);
        TextView t = new TextView(this);
        t.setText(RingService.current);
        t.setTextSize(26);
        t.setTextColor(0xffffd772);
        t.setGravity(Gravity.CENTER);
        l.addView(t, new LinearLayout.LayoutParams(-1, 0, 1));
        l.addView(button("5분 뒤 다시", "snooze", 0x33ffffff, 0xffffffff, d));
        l.addView(button("끄기", "stop", 0xffffd772, 0xff232a66, d));
        setContentView(l);
        getWindow().setStatusBarColor(0xff4a57d8);
        getWindow().setNavigationBarColor(0xff232a66);
        RingService.onStop = this::finish;
    }
    private Button button(String s, String action, int bg, int fg, float d) {
        Button b = new Button(this);
        b.setText(s);
        b.setTextSize(22);
        b.setTextColor(fg);
        b.setAllCaps(false);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadius(24 * d);
        b.setBackground(g);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, (int) (76 * d));
        p.topMargin = (int) (14 * d);
        b.setLayoutParams(p);
        b.setOnClickListener(v -> { startService(new Intent(this, RingService.class).setAction(action)); finish(); });
        return b;
    }
    @Override public void onBackPressed() { }
    @Override protected void onDestroy() { if (isFinishing()) RingService.onStop = null; super.onDestroy(); }
}
