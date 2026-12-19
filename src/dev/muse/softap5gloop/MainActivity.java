package dev.muse.softap5gloop;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * All-in-one SoftAP 5/6GHz tool for the OPPO Find X9 Pro:
 * keeper loop as a foreground service (per-band), one-shot apply,
 * direct hotspot start/stop, status probe, and an embedded Xposed
 * module (legacy + libxposed). JA/EN, dark theme fixed.
 */
public class MainActivity extends Activity {
    private static final String PIDFILE = "/data/local/tmp/softap5g_loop.pid";
    private static final String STOPFLAG = "/data/local/tmp/softap5g_loop.stop";

    private static final String PROP5 = "setprop oplus.softap.band 5Gband1orband4";
    private static final String PROP6 = "setprop oplus.softap6g.band 6Gband1";

    private static final String STORE =
            "/data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml";

    // Force the persisted system-tethering security to WPA3-only (SecurityType 3).
    // The store sits behind SELinux for the ksu domain, so flip to permissive
    // briefly; rewrite via tmp + cat so the file keeps its inode/owner/context.
    private static final String WPA3_PATCH =
            "setenforce 0; "
            + "if grep -q 'name=\"SecurityType\" value=\"3\"' " + STORE + " 2>/dev/null; then "
            + "echo WPA3_OK; else "
            + "sed -e 's/name=\"SecurityType\" value=\"2\"/name=\"SecurityType\" value=\"3\"/' "
            + "-e 's/name=\"SecurityType\" value=\"1\"/name=\"SecurityType\" value=\"3\"/' "
            + STORE + " > /data/local/tmp/.sapx 2>/dev/null; "
            + "cat /data/local/tmp/.sapx > " + STORE + " 2>/dev/null; "
            + "echo WPA3_PATCHED; fi; "
            + "setenforce 1";

    // Legacy cleanup: kill any old script-based loop still hanging around.
    private static final String STOP_CMD =
            "touch " + STOPFLAG + "; "
            + "P=$(cat " + PIDFILE + " 2>/dev/null); "
            + "if [ -n \"$P\" ]; then kill $P 2>/dev/null; sleep 0.5; kill -9 $P 2>/dev/null; fi; "
            + "for p in $(pgrep -f softap5g_loop); do "
            + "if [ \"$p\" != \"$$\" ]; then kill -9 $p 2>/dev/null; fi; done; "
            + "rm -f " + PIDFILE + "; echo STOPPED";

    private static final String PROBE_CMD =
            "if [ -f " + PIDFILE + " ] && kill -0 $(cat " + PIDFILE + ") 2>/dev/null; then "
            + "echo loop=RUNNING; elif pgrep -f softap5g_loop >/dev/null 2>&1; then "
            + "echo loop=RUNNING; else echo loop=NOT_RUNNING; fi; "
            + "echo prop=$(getprop oplus.softap.band); "
            + "echo prop6g=$(getprop oplus.softap6g.band); "
            + "echo country=$(cmd wifi get-country-code); "
            + "echo freq=$(dumpsys wifi | grep -o 'frequency= [0-9]*' | head -1 | grep -o '[0-9]*'); "
            + "echo std=$(dumpsys wifi | grep -o 'wifiStandard= [0-9]*' | head -1 | grep -o '[0-9]*'); "
            + "echo sec=$(dumpsys wifi | grep -i -o 'securitytype[:=] *[0-9]*' | head -1 | grep -o '[0-9]*$'); "
            + "echo module=$(grep -a -l SoftAP5G /data/adb/lspd/log/modules_*.log 2>/dev/null | head -1)";

    // Fixed dark palette (accent #A8C7FA).
    private final int cPrimary = Color.rgb(0xA8, 0xC7, 0xFA);
    private final int cOnPrimary = Color.rgb(0x0A, 0x1E, 0x3C);
    private final int cSurface = Color.rgb(0x0A, 0x0C, 0x10);
    private final int cCard = Color.rgb(0x14, 0x18, 0x22);
    private final int cCardOk = Color.rgb(0x1E, 0x33, 0x27);
    private final int cCardNg = Color.rgb(0x3A, 0x23, 0x23);
    private final int cText = Color.rgb(0xE3, 0xE8, 0xF2);
    private final int cSub = Color.rgb(0xA8, 0xB2, 0xC1);
    private final int cOutline = Color.rgb(0x5A, 0x6B, 0x82);

    private boolean langJa = true;
    private boolean autoStarted = false;
    private boolean loopDesired = true;
    private boolean wpa3Force = true;
    private boolean wpa3Applied = false;

    private int loopBand = 0;  // 0 = 5+6, 5 = 5GHz, 6 = 6GHz
    private int bandSel = 6;   // direct hotspot band: 2 / 5 / 6

    private final Handler uiHandler = new Handler();
    private boolean refreshing = false;
    private final Runnable refreshTick = new Runnable() {
        @Override
        public void run() {
            if (!refreshing) {
                return;
            }
            runSu(PROBE_CMD, false);
            uiHandler.postDelayed(this, 3000);
        }
    };

    private TextView statusTitle, statusSub, freqView;
    private boolean lastRunning = false;
    private View statusDot;
    private LinearLayout statusCard;
    private EditText ssidField, passField;
    private Button loopChip5, loopChip6, loopChipBoth;
    private Button band2Btn, band5Btn, band6Btn;
    private Button loopStartBtn, loopStopBtn, sapStartBtn, sapStopBtn;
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
        loopDesired = prefs.getBoolean("loop_desired", true);
        wpa3Force = prefs.getBoolean("wpa3_force", true);
        bandSel = prefs.getInt("band", 6);
        loopBand = prefs.getInt("loopband", 0);
        Window w = getWindow();
        w.setStatusBarColor(cSurface);
        w.setNavigationBarColor(cSurface);
        w.setBackgroundDrawable(new ColorDrawable(cSurface));
        buildUi();
        runSu(PROBE_CMD, false);
        Updater.autoCheck(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        wpa3Force = prefs.getBoolean("wpa3_force", true);
        if (wpa3Force && !wpa3Applied) {
            wpa3Applied = true;
            runSu(WPA3_PATCH, true);
        }
        refreshing = true;
        uiHandler.removeCallbacks(refreshTick);
        uiHandler.postDelayed(refreshTick, 3000);
        boolean newJa = prefs.getBoolean("ja", true);
        if (newJa != langJa) {
            langJa = newJa;
            buildUi();
            runSu(PROBE_CMD, false);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        refreshing = false;
        uiHandler.removeCallbacks(refreshTick);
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

    private GradientDrawable circle(int fill) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fill);
        return d;
    }

    private android.graphics.drawable.Drawable pressBg(int fill, int stroke, int radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF),
                rounded(fill, stroke, radiusDp), null);
    }

    private Button baseButton(String text, boolean filled) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setSingleLine(true);
        if (filled) {
            b.setTextColor(cOnPrimary);
            b.setBackground(pressBg(cPrimary, 0, 24));
        } else {
            b.setTextColor(cPrimary);
            b.setBackground(pressBg(Color.TRANSPARENT, cOutline, 24));
        }
        return b;
    }

    private Button chip(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setSingleLine(true);
        b.setPadding(dp(4), 0, dp(4), 0);
        return b;
    }

    private void styleChip(Button b, boolean selected) {
        if (selected) {
            b.setBackground(pressBg(cPrimary, 0, 22));
            b.setTextColor(cOnPrimary);
        } else {
            b.setBackground(pressBg(Color.TRANSPARENT, cOutline, 22));
            b.setTextColor(cPrimary);
        }
    }

    private LinearLayout.LayoutParams fullBtn() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        p.setMargins(0, dp(8), 0, 0);
        return p;
    }

    private LinearLayout.LayoutParams chipParams(boolean first) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                0, dp(44), 1f);
        if (!first) {
            p.setMargins(dp(8), 0, 0, 0);
        }
        return p;
    }

    private LinearLayout card(int marginTop) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(16));
        c.setBackground(rounded(cCard, 0, 16));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, dp(marginTop), 0, 0);
        c.setLayoutParams(p);
        return c;
    }

    private TextView cardTitle(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(cText);
        return t;
    }

    private String bandLabel(int band) {
        if (band == 0) {
            return "5+6GHz";
        }
        return band + "GHz";
    }

    private String propsFor(int band) {
        if (band == 5) {
            return PROP5;
        }
        if (band == 6) {
            return PROP6;
        }
        return PROP5 + "; " + PROP6;
    }

    private String channelCmdFor(int band) {
        if (band == 5) {
            return "cmd wifi force-softap-channel enabled 5180";
        }
        if (band == 6) {
            return "cmd wifi force-softap-channel enabled 5955";
        }
        return "cmd wifi force-softap-channel disabled";
    }

    private String oneShotCmd() {
        return (wpa3Force ? WPA3_PATCH + "; " : "")
                + "cmd wifi force-country-code enabled US; "
                + channelCmdFor(loopBand) + "; "
                + propsFor(loopBand) + "; echo APPLIED";
    }

    private void startKeeper() {
        Intent svc = new Intent(this, KeeperService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(svc);
        } else {
            startService(svc);
        }
    }

    private void requestPersistenceGrants() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(Uri.parse("package:" + getPackageName()));
                startActivity(i);
            }
        } catch (Exception e) {
            // OEM may not expose the screen; user can whitelist manually.
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cSurface);
        root.setPadding(dp(16), dp(16), dp(16), dp(24));

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText("SoftAP 5G");
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(cText);
        header.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Button settingsBtn = baseButton(s("⚙ 設定", "⚙ Settings"), false);
        settingsBtn.setTextSize(13);
        settingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        });
        header.addView(settingsBtn);
        root.addView(header);

        // Status card
        statusCard = card(16);
        LinearLayout statusHead = new LinearLayout(this);
        statusHead.setOrientation(LinearLayout.HORIZONTAL);
        statusHead.setGravity(Gravity.CENTER_VERTICAL);
        statusDot = new View(this);
        LinearLayout.LayoutParams dotP = new LinearLayout.LayoutParams(dp(14), dp(14));
        dotP.setMargins(0, 0, dp(10), 0);
        statusDot.setLayoutParams(dotP);
        statusDot.setBackground(circle(Color.GRAY));
        statusHead.addView(statusDot);
        statusTitle = new TextView(this);
        statusTitle.setTextSize(18);
        statusTitle.setTypeface(Typeface.DEFAULT_BOLD);
        statusTitle.setTextColor(cText);
        statusTitle.setText(s("確認中…", "Checking..."));
        statusHead.addView(statusTitle);
        statusCard.addView(statusHead);
        freqView = new TextView(this);
        freqView.setTextSize(30);
        freqView.setTypeface(Typeface.DEFAULT_BOLD);
        freqView.setTextColor(cText);
        freqView.setVisibility(View.GONE);
        LinearLayout.LayoutParams freqP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        freqP.setMargins(0, dp(10), 0, 0);
        freqView.setLayoutParams(freqP);
        statusCard.addView(freqView);
        statusSub = new TextView(this);
        statusSub.setTextSize(13);
        statusSub.setTextColor(cSub);
        LinearLayout.LayoutParams subP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        subP.setMargins(0, dp(10), 0, 0);
        statusSub.setLayoutParams(subP);
        statusCard.addView(statusSub);
        root.addView(statusCard);

        // Loop card
        LinearLayout loopCard = card(16);
        loopCard.addView(cardTitle(s("キーパーループ", "Keeper loop")));
        LinearLayout loopChips = new LinearLayout(this);
        loopChips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams chipsP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        chipsP.setMargins(0, dp(10), 0, 0);
        loopChips.setLayoutParams(chipsP);
        loopChip5 = chip("5 GHz");
        loopChip5.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                setLoopBand(5);
            }
        });
        loopChip6 = chip("6 GHz");
        loopChip6.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                setLoopBand(6);
            }
        });
        loopChipBoth = chip("5+6 GHz");
        loopChipBoth.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                setLoopBand(0);
            }
        });
        loopChips.addView(loopChip5, chipParams(true));
        loopChips.addView(loopChip6, chipParams(false));
        loopChips.addView(loopChipBoth, chipParams(false));
        loopCard.addView(loopChips);
        loopStartBtn = baseButton("", true);
        loopStartBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                loopDesired = true;
                autoStarted = true;
                prefs.edit().putBoolean("loop_desired", true).commit();
                requestPersistenceGrants();
                startKeeper();
                runSu(PROBE_CMD, false);
            }
        });
        loopCard.addView(loopStartBtn, fullBtn());
        loopStopBtn = baseButton("", false);
        loopStopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                loopDesired = false;
                autoStarted = true;
                prefs.edit().putBoolean("loop_desired", false).commit();
                stopService(new Intent(MainActivity.this, KeeperService.class));
                runSu(STOP_CMD, true);
            }
        });
        loopCard.addView(loopStopBtn, fullBtn());
        Button oneShotBtn = baseButton(s("ワンショット適用（ループなし）", "Apply once (no loop)"), false);
        oneShotBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                runSu(oneShotCmd(), true);
            }
        });
        loopCard.addView(oneShotBtn, fullBtn());
        root.addView(loopCard);
        refreshLoopButtons();

        // Direct hotspot card
        LinearLayout sapCard = card(16);
        sapCard.addView(cardTitle(s("ホットスポット直接起動", "Direct hotspot")));
        LinearLayout bandRow = new LinearLayout(this);
        bandRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams bandRowP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        bandRowP.setMargins(0, dp(10), 0, 0);
        bandRow.setLayoutParams(bandRowP);
        band2Btn = chip("2.4 GHz");
        band2Btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                setBand(2);
            }
        });
        band5Btn = chip("5 GHz");
        band5Btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                setBand(5);
            }
        });
        band6Btn = chip("6 GHz");
        band6Btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                setBand(6);
            }
        });
        bandRow.addView(band2Btn, chipParams(true));
        bandRow.addView(band5Btn, chipParams(false));
        bandRow.addView(band6Btn, chipParams(false));
        sapCard.addView(bandRow);

        ssidField = new EditText(this);
        ssidField.setSingleLine(true);
        ssidField.setText(prefs.getString("ssid", "X9Pro-5G"));
        ssidField.setHint("SSID");
        ssidField.setTextColor(cText);
        ssidField.setHintTextColor(cSub);
        ssidField.setBackground(rounded(Color.TRANSPARENT, cOutline, 12));
        ssidField.setPadding(dp(14), dp(6), dp(14), dp(6));
        sapCard.addView(ssidField, fullBtn());
        passField = new EditText(this);
        passField.setSingleLine(true);
        passField.setText(prefs.getString("pass", ""));
        passField.setHint(s("パスワード（空欄=オープン）", "Password (empty = open)"));
        passField.setTextColor(cText);
        passField.setHintTextColor(cSub);
        passField.setBackground(rounded(Color.TRANSPARENT, cOutline, 12));
        passField.setPadding(dp(14), dp(6), dp(14), dp(6));
        sapCard.addView(passField, fullBtn());

        sapStartBtn = baseButton("", true);
        sapStartBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                String ssid = clean(ssidField.getText().toString());
                String pass = clean(passField.getText().toString());
                if (ssid.length() == 0) {
                    ssid = "X9Pro-5G";
                }
                prefs.edit().putString("ssid", ssid).putString("pass", pass).apply();
                String sec;
                if (bandSel == 6) {
                    // 6GHz requires WPA3-SAE or OWE; plain open/WPA2 is rejected.
                    sec = pass.length() == 0 ? "owe" : "wpa3 " + pass;
                } else {
                    sec = pass.length() == 0 ? "open" : "wpa2 " + pass;
                }
                String cmd = "cmd wifi force-country-code enabled US; "
                        + channelCmdFor(bandSel) + "; "
                        + propsFor(bandSel == 2 ? 5 : bandSel) + "; "
                        + "cmd wifi start-softap " + ssid + " " + sec
                        + " -b " + bandSel + "; echo SAP_STARTED";
                emphasize(sapStartBtn, false);
                emphasize(sapStopBtn, true);
                runSu(cmd, true);
            }
        });
        sapCard.addView(sapStartBtn, fullBtn());
        sapStopBtn = baseButton(s("ホットスポット停止", "Stop hotspot"), false);
        sapStopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                haptic(v);
                runSu("cmd wifi stop-softap; echo SAP_STOPPED", true);
            }
        });
        sapCard.addView(sapStopBtn, fullBtn());
        root.addView(sapCard);
        refreshBandButtons();

        // Footer note
        TextView note = new TextView(this);
        note.setTextSize(12);
        note.setTextColor(cSub);
        note.setText(s(
                "キーパーループは常駐サービスで動きます。再起動後も自動で復帰し、"
                        + "TempRoot 適用後に自動で掴みます。停止は通知からもできます。"
                        + "Xposed モジュール（system_server の地域ゲート無効化）も内蔵されています。",
                "The keeper loop runs as a foreground service and restarts after reboot, "
                        + "picking up root once TempRoot is applied. You can also stop it from "
                        + "the notification. An Xposed module that disables the region gate in "
                        + "system_server is built in as well."));
        LinearLayout.LayoutParams noteP = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        noteP.setMargins(dp(4), dp(16), dp(4), 0);
        note.setLayoutParams(noteP);
        root.addView(note);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cSurface);
        scroll.addView(root);
        setContentView(scroll);
    }

    private void setLoopBand(int b) {
        loopBand = b;
        prefs.edit().putInt("loopband", b).apply();
        refreshLoopButtons();
    }

    private void refreshLoopButtons() {
        if (loopChip5 == null) {
            return;
        }
        styleChipWhite(loopChip5, lastRunning ? loopBand != 5 : loopBand == 5);
        styleChipWhite(loopChip6, lastRunning ? loopBand != 6 : loopBand == 6);
        styleChipWhite(loopChipBoth, lastRunning ? loopBand != 0 : loopBand == 0);
        if (loopStartBtn != null) {
            loopStartBtn.setText(bandLabel(loopBand) + " " + s("ループ開始", "Loop start"));
        }
        if (loopStopBtn != null) {
            loopStopBtn.setText(bandLabel(loopBand) + " " + s("ループ停止", "Loop stop"));
        }
    }

    private void setBand(int b) {
        bandSel = b;
        prefs.edit().putInt("band", b).apply();
        refreshBandButtons();
    }

    private void refreshBandButtons() {
        if (band2Btn == null) {
            return;
        }
        styleChip(band2Btn, bandSel == 2);
        styleChip(band5Btn, bandSel == 5);
        styleChip(band6Btn, bandSel == 6);
        if (sapStartBtn != null) {
            sapStartBtn.setText(bandSel + "GHz " + s("ホットスポット開始", "hotspot start"));
        }
        if (passField != null) {
            passField.setHint(bandSel == 6
                    ? s("パスワード（6GHzはWPA3、空欄=OWE）", "Password (6GHz: WPA3, empty = OWE)")
                    : s("パスワード（空欄=オープン）", "Password (empty = open)"));
        }
    }

    private String clean(String v) {
        return v.replaceAll("[^A-Za-z0-9_\\-\\. ]", "").trim().replace(" ", "_");
    }

    private void runSu(final String cmd, final boolean thenRefresh) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String out = execSu(cmd);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (thenRefresh) {
                            runSu(PROBE_CMD, false);
                        } else {
                            updateStatus(out);
                        }
                    }
                });
            }
        }).start();
    }

    private String secLabel(String v) {
        try {
            int n = Integer.parseInt(v.trim());
            switch (n) {
                case 0: return "Open";
                case 1: return "WPA2";
                case 2: return "WPA2/WPA3";
                case 3: return "WPA3";
                case 4: return "WPA3/OWE";
                case 5: return "OWE";
                default: return v;
            }
        } catch (Exception e) {
            return v;
        }
    }

    private String stdLabel(String std) {
        if ("8".equals(std)) {
            return "Wi-Fi 7 (802.11be)";
        }
        if ("6".equals(std)) {
            return "Wi-Fi 6 (802.11ax)";
        }
        if ("5".equals(std)) {
            return "Wi-Fi 5 (802.11ac)";
        }
        if ("4".equals(std)) {
            return "Wi-Fi 4 (802.11n)";
        }
        return std;
    }

    private void emphasize(Button b, boolean prominent) {
        if (b == null) {
            return;
        }
        if (prominent) {
            b.setBackground(pressBg(cPrimary, 0, 24));
            b.setTextColor(cOnPrimary);
        } else {
            b.setBackground(pressBg(Color.TRANSPARENT, cOutline, 24));
            b.setTextColor(cPrimary);
        }
    }

    private void styleChipWhite(Button b, boolean emphasized) {
        if (emphasized) {
            b.setBackground(pressBg(cPrimary, 0, 22));
            b.setTextColor(cOnPrimary);
        } else {
            b.setBackground(pressBg(Color.TRANSPARENT, cOutline, 22));
            b.setTextColor(cPrimary);
        }
    }

    private void updateStatus(String out) {
        if (out == null) {
            statusCard.setBackground(rounded(cCardNg, 0, 16));
            statusDot.setBackground(circle(Color.rgb(0xB3, 0x26, 0x1E)));
            statusTitle.setText(s("root が使えません", "Root unavailable"));
            statusSub.setText(s(
                    "KernelSU でこのアプリに root を許可してください。",
                    "Please grant root to this app in KernelSU."));
            return;
        }
        String loop = "", prop = "", prop6g = "", country = "", freq = "", std = "", module = "", sec = "";
        for (String line : out.split("\n")) {
            if (line.startsWith("loop=")) {
                loop = line.substring(5).trim();
            } else if (line.startsWith("prop6g=")) {
                prop6g = line.substring(7).trim();
            } else if (line.startsWith("prop=")) {
                prop = line.substring(5).trim();
            } else if (line.startsWith("country=")) {
                country = line.substring(8).trim();
            } else if (line.startsWith("freq=")) {
                freq = line.substring(5).trim();
            } else if (line.startsWith("std=")) {
                std = line.substring(4).trim();
            } else if (line.startsWith("sec=")) {
                sec = line.substring(4).trim();
            } else if (line.startsWith("module=")) {
                module = line.substring(7).trim();
            }
        }
        boolean running = KeeperService.running || "RUNNING".equals(loop);
        lastRunning = running;
        emphasize(loopStartBtn, !running);
        emphasize(loopStopBtn, running);
        refreshLoopButtons();
        refreshBandButtons();
        boolean sapActive = freq.length() > 0;
        emphasize(sapStartBtn, !sapActive);
        emphasize(sapStopBtn, sapActive);
        statusCard.setBackground(rounded(running ? cCardOk : cCardNg, 0, 16));
        statusDot.setBackground(circle(running
                ? Color.rgb(0x2E, 0x7D, 0x32) : Color.rgb(0xB3, 0x26, 0x1E)));
        if (running && KeeperService.running && !KeeperService.rootOk) {
            statusTitle.setText(s("ループ待機中（root待ち）", "Loop waiting for root"));
        } else {
            statusTitle.setText(running
                    ? s("ループ動作中", "Loop running")
                    : s("ループ停止中", "Loop stopped"));
        }
        StringBuilder sb = new StringBuilder();
        sb.append("oplus.softap.band = ").append(prop).append("\n");
        sb.append("oplus.softap6g.band = ").append(prop6g).append("\n");
        sb.append(s("国コード", "Country")).append(": ").append(country).append("\n");
        if (freq.length() > 0) {
            freqView.setVisibility(View.VISIBLE);
            freqView.setText(freq + " MHz" + (std.length() > 0 ? "  " + stdLabel(std) : ""));
        } else {
            freqView.setVisibility(View.GONE);
        }
        if (sec.length() > 0) {
            sb.append(s("セキュリティ", "Security")).append(": ")
                    .append(secLabel(sec)).append("\n");
        }
        if (freq.length() > 0) {
            // shown big above; keep details line free of duplication
        } else {
            sb.append(s("ホットスポット: 停止中", "Hotspot: off")).append("\n");
        }
        sb.append(s("Xposed フック", "Xposed hook")).append(": ")
                .append(module.length() > 0
                        ? s("動作ログあり", "active (log found)")
                        : s("未検出", "not detected"));
        statusSub.setText(sb.toString());
        if (!KeeperService.running && !autoStarted && loopDesired) {
            autoStarted = true;
            startKeeper();
        }
    }

    private void haptic(View v) {
        v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
    }

    private String execSu(String cmd) {
        try {
            Process p = new ProcessBuilder("su", "-c", cmd)
                    .redirectErrorStream(true)
                    .start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) {
                sb.append(line).append("\n");
            }
            int rc = p.waitFor();
            if (rc != 0 && sb.length() == 0) {
                return null;
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }
}
