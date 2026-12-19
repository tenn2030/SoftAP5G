package dev.muse.softap5gloop;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Settings page: language, WPA3 force, and about/signature. Dark theme fixed. */
public class SettingsActivity extends Activity {
    // Fixed dark palette (accent #A8C7FA).
    private final int cPrimary = Color.rgb(0xA8, 0xC7, 0xFA);
    private final int cOnPrimary = Color.rgb(0x0A, 0x1E, 0x3C);
    private final int cSurface = Color.rgb(0x0A, 0x0C, 0x10);
    private final int cCard = Color.rgb(0x14, 0x18, 0x22);
    private final int cText = Color.rgb(0xE3, 0xE8, 0xF2);
    private final int cSub = Color.rgb(0xA8, 0xB2, 0xC1);
    private final int cOutline = Color.rgb(0x5A, 0x6B, 0x82);

    private boolean langJa = true;
    private boolean wpa3Force = true;
    private SharedPreferences prefs;

    private String s(String ja, String en) {
        return langJa ? ja : en;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("ui", MODE_PRIVATE);
        langJa = prefs.getBoolean("ja", true);
        wpa3Force = prefs.getBoolean("wpa3_force", true);
        Window w = getWindow();
        w.setStatusBarColor(cSurface);
        w.setNavigationBarColor(cSurface);
        w.setBackgroundDrawable(new ColorDrawable(cSurface));
        buildUi();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) {
            d.setStroke(dp(1), stroke);
        }
        return d;
    }

    private Button chip(String text, boolean selected) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setSingleLine(true);
        int ripple = 0x33FFFFFF;
        if (selected) {
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                    rounded(cPrimary, 0, 22), null));
            b.setTextColor(cOnPrimary);
        } else {
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(ripple),
                    rounded(Color.TRANSPARENT, cOutline, 22), null));
            b.setTextColor(cPrimary);
        }
        return b;
    }

    private LinearLayout.LayoutParams chipParams(boolean first) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), 1f);
        if (!first) {
            p.setMargins(dp(8), 0, 0, 0);
        }
        return p;
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(cText);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(22), 0, dp(10));
        t.setLayoutParams(p);
        return t;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cSurface);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(this);
        back.setText("←");
        back.setTextSize(16);
        back.setTextColor(cPrimary);
        back.setBackground(rounded(Color.TRANSPARENT, cOutline, 22));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                finish();
            }
        });
        header.addView(back);
        TextView title = new TextView(this);
        title.setText(s("設定", "Settings"));
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cText);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tp.setMargins(dp(14), 0, 0, 0);
        title.setLayoutParams(tp);
        header.addView(title);
        root.addView(header);

        // Language
        root.addView(label(s("言語", "Language")));
        LinearLayout langRow = new LinearLayout(this);
        langRow.setOrientation(LinearLayout.HORIZONTAL);
        Button jaBtn = chip("日本語", langJa);
        jaBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                langJa = true;
                prefs.edit().putBoolean("ja", true).apply();
                buildUi();
            }
        });
        Button enBtn = chip("English", !langJa);
        enBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                langJa = false;
                prefs.edit().putBoolean("ja", false).apply();
                buildUi();
            }
        });
        langRow.addView(jaBtn, chipParams(true));
        langRow.addView(enBtn, chipParams(false));
        root.addView(langRow);

        // Security: force WPA3 for system tethering
        root.addView(label(s("セキュリティ", "Security")));
        LinearLayout wpa3Row = new LinearLayout(this);
        wpa3Row.setOrientation(LinearLayout.HORIZONTAL);
        Button wpa3OnBtn = chip(s("WPA3強制 ON", "Force WPA3 ON"), wpa3Force);
        wpa3OnBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                wpa3Force = true;
                prefs.edit().putBoolean("wpa3_force", true).apply();
                buildUi();
            }
        });
        Button wpa3OffBtn = chip(s("OFF", "OFF"), !wpa3Force);
        wpa3OffBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                wpa3Force = false;
                prefs.edit().putBoolean("wpa3_force", false).apply();
                buildUi();
            }
        });
        wpa3Row.addView(wpa3OnBtn, chipParams(true));
        wpa3Row.addView(wpa3OffBtn, chipParams(false));
        root.addView(wpa3Row);
        TextView wpa3Note = new TextView(this);
        wpa3Note.setText(s(
                "システムテザリングの保存設定を WPA3 のみに書き換え、ループ中も約1分ごとに維持します。次回のホットスポット起動から反映されます。",
                "Rewrites the saved system-tethering security to WPA3-only and re-asserts it about once a minute while the loop runs. Takes effect from the next hotspot start."));
        wpa3Note.setTextSize(12);
        wpa3Note.setTextColor(cSub);
        LinearLayout.LayoutParams wpa3NoteP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        wpa3NoteP.setMargins(0, dp(8), 0, 0);
        wpa3Note.setLayoutParams(wpa3NoteP);
        root.addView(wpa3Note);

        // About / signature
        root.addView(label(s("このアプリについて", "About")));
        LinearLayout about = new LinearLayout(this);
        about.setOrientation(LinearLayout.VERTICAL);
        about.setPadding(dp(16), dp(16), dp(16), dp(16));
        about.setBackground(rounded(cCard, 0, 16));
        TextView appName = new TextView(this);
        appName.setText("SoftAP 5G  v" + Updater.currentVersion(this));
        appName.setTextSize(16);
        appName.setTypeface(Typeface.DEFAULT_BOLD);
        appName.setTextColor(cText);
        about.addView(appName);
        TextView by = new TextView(this);
        by.setText("by tenn");
        by.setTextSize(14);
        by.setTextColor(cSub);
        LinearLayout.LayoutParams byP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        byP.setMargins(0, dp(6), 0, 0);
        by.setLayoutParams(byP);
        about.addView(by);
        LinearLayout linkRow = new LinearLayout(this);
        linkRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams linkRowP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        linkRowP.setMargins(0, dp(12), 0, 0);
        linkRow.setLayoutParams(linkRowP);
        Button xBtn = new Button(this);
        xBtn.setText("X  @tenn_zip");
        xBtn.setTextSize(14);
        xBtn.setAllCaps(false);
        xBtn.setTextColor(cPrimary);
        xBtn.setBackground(rounded(Color.TRANSPARENT, cOutline, 22));
        xBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://x.com/tenn_zip")));
                } catch (Exception e) {
                    // no browser available; ignore
                }
            }
        });
        linkRow.addView(xBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)));
        Button ghBtn = new Button(this);
        ghBtn.setText("GitHub  @tenn2030");
        ghBtn.setTextSize(14);
        ghBtn.setAllCaps(false);
        ghBtn.setTextColor(cPrimary);
        ghBtn.setBackground(rounded(Color.TRANSPARENT, cOutline, 22));
        ghBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/tenn2030")));
                } catch (Exception e) {
                    // no browser available; ignore
                }
            }
        });
        LinearLayout.LayoutParams ghP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(44));
        ghP.setMargins(dp(8), 0, 0, 0);
        linkRow.addView(ghBtn, ghP);
        about.addView(linkRow);
        Button updateBtn = new Button(this);
        updateBtn.setText(s("アップデートを確認", "Check for updates"));
        updateBtn.setTextSize(14);
        updateBtn.setAllCaps(false);
        updateBtn.setTextColor(cOnPrimary);
        updateBtn.setBackground(rounded(cPrimary, 0, 22));
        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                Updater.check(SettingsActivity.this, true);
            }
        });
        LinearLayout.LayoutParams updateP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        updateP.setMargins(0, dp(14), 0, 0);
        about.addView(updateBtn, updateP);
        root.addView(about);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cSurface);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void haptic(View v) {
        v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }
}
