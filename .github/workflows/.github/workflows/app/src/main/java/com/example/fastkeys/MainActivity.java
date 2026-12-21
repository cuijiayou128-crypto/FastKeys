package com.example.fastkeys;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    SharedPreferences sp;
    LinearLayout listBox;
    TextView status;
    Button modeBtn, execBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("cfg", MODE_PRIVATE);

        if (android.os.Process.myUid() == 1000) {
            sp.edit().putInt("exec_mode", 2).apply();
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(12);
        root.setPadding(p, p, p, p);

        TextView credit = new TextView(this);
        credit.setText("此软件为cjy制作");
        credit.setTextSize(14);
        root.addView(credit);

        status = new TextView(this);
        status.setText("未启动  UID=" + android.os.Process.myUid());
        root.addView(status);

        LinearLayout top = new LinearLayout(this);
        top.addView(mkBtn("悬浮窗权限", v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())))));
        top.addView(mkBtn("输入法设置", v -> startActivity(new Intent(
                Settings.ACTION_INPUT_METHOD_SETTINGS))));
        top.addView(mkBtn("启动", v -> startFloat()));
        top.addView(mkBtn("停止", v -> stopAll()));
        root.addView(top);

        LinearLayout rowMode = new LinearLayout(this);
        modeBtn = mkBtn("模式:" + modeName(sp.getInt("app_mode", 0)), v -> {
            int m = sp.getInt("app_mode", 0) == 0 ? 1 : 0;
            sp.edit().putInt("app_mode", m).apply();
            modeBtn.setText("模式:" + modeName(m));
            refresh();
        });
        execBtn = mkBtn("方式:" + execName(sp.getInt("exec_mode", 0)), v -> {
            int m = (sp.getInt("exec_mode", 0) + 1) % 4;
            sp.edit().putInt("exec_mode", m).apply();
            execBtn.setText("方式:" + execName(m));
        });
        rowMode.addView(modeBtn);
        rowMode.addView(execBtn);
        rowMode.addView(mkBtn("切输入法", v -> {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        }));
        root.addView(rowMode);

        LinearLayout cfg = new LinearLayout(this);
        cfg.addView(mkBtn("＋添加", v -> editBtn(-1)));
        cfg.addView(mkBtn("列数:" + sp.getInt("cols", 2), v -> {
            int c = sp.getInt("cols", 2) % 4 + 1;
            sp.edit().putInt("cols", c).apply();
            ((Button) v).setText("列数:" + c);
        }));
        cfg.addView(mkBtn("圆大小:" + sp.getInt("circle_dp", 34), v -> {
            int s = sp.getInt("circle_dp", 34);
            s = s >= 50 ? 26 : s + 8;
            sp.edit().putInt("circle_dp", s).apply();
            ((Button) v).setText("圆大小:" + s);
        }));
        root.addView(cfg);

        TextView tip = new TextView(this);
        tip.setText("映射模式：每个按键独立悬浮窗，可自由拖动。\n连点器模式：启动后隐藏圆框，停止恢复。\n方式：Root / Shizuku / System(1000) / 输入法(IME)。\n输入法模式：先点【输入法设置】启用 FastKeys，再用【切输入法】选中，完全离线且不抢屏幕。");
        tip.setTextSize(12);
        root.addView(tip);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listBox);
        root.addView(sv);

        setContentView(root);
        execBtn.setText("方式:" + execName(sp.getInt("exec_mode", 0)));
        refresh();
    }

    String modeName(int m) { return m == 0 ? "连点器" : "映射"; }
    String execName(int m) {
        if (m == 1) return "Shizuku";
        if (m == 2) return "System(1000)";
        if (m == 3) return "输入法(IME)";
        return "Root";
    }

    String getCfg() {
        return sp.getString("btns",
                "Q|Q|1|20|100|300\nE|E|1|20|200|300\nW|W|1|20|100|420\n跳|SPACE|0|20|200|420");
    }

    void refresh() {
        listBox.removeAllViews();
        String[] lines = getCfg().split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].trim().isEmpty()) continue;
            final int idx = i;
            String[] q = lines[i].split("\\|", -1);
            String label = q.length > 0 ? q[0] : "";
            String expr = q.length > 1 ? q[1] : "";
            int mode = getInt(q, 2, 0);
            int ms = getInt(q, 3, 20);
            String modeStr = mode == 1 ? "按住连发" : (mode == 2 ? "开关连发" : "点按");
            Button it = mkBtn(label + " → " + expr + " [" + modeStr + " " + ms + "ms]", v -> editBtn(idx));
            it.setOnLongClickListener(v -> { delBtn(idx); return true; });
            listBox.addView(it);
        }
    }

    int getInt(String[] q, int idx, int def) {
        if (q.length <= idx) return def;
        try { return Integer.parseInt(q[idx]); } catch (Exception e) { return def; }
    }

    void delBtn(int idx) {
        List<String> ls = new ArrayList<>(Arrays.asList(getCfg().split("\n")));
        if (idx >= 0 && idx < ls.size()) ls.remove(idx);
        sp.edit().putString("btns", TextUtils.join("\n", ls)).apply();
        refresh();
    }

    void editBtn(int idx) {
        List<String> ls = new ArrayList<>(Arrays.asList(getCfg().split("\n")));
        String cur = (idx >= 0 && idx < ls.size()) ? ls.get(idx) : "新键|Q|0|20|100|300";
        String[] q = cur.split("\\|", -1);

        int mode = getInt(q, 2, 0);
        int ms = getInt(q, 3, 20);

        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);

        EditText e1 = new EditText(this);
        e1.setHint("显示文字");
        e1.setText(q.length > 0 ? q[0] : "");

        EditText e2 = new EditText(this);
        e2.setHint("按键：Q / SPACE / CTRL+E / W,A,S,D");
        e2.setText(q.length > 1 ? q[1] : "");

        RadioGroup rg = new RadioGroup(this);
        RadioButton rb0 = new RadioButton(this); rb0.setText("点按"); rb0.setId(1);
        RadioButton rb1 = new RadioButton(this); rb1.setText("按住连发"); rb1.setId(2);
        RadioButton rb2 = new RadioButton(this); rb2.setText("点击开关连发"); rb2.setId(3);
        rg.addView(rb0); rg.addView(rb1); rg.addView(rb2);
        rg.check(mode == 1 ? 2 : (mode == 2 ? 3 : 1));

        EditText e3 = new EditText(this);
        e3.setHint("间隔 ms");
        e3.setText(String.valueOf(ms));

        ll.addView(e1); ll.addView(e2); ll.addView(rg); ll.addView(e3);

        new AlertDialog.Builder(this)
                .setTitle(idx >= 0 ? "编辑按键" : "添加按键")
                .setView(ll)
                .setPositiveButton("保存", (d, w) -> {
                    int checked = rg.getCheckedRadioButtonId();
                    int newMode = checked == 2 ? 1 : (checked == 3 ? 2 : 0);
                    int newMs = getInt(new String[]{e3.getText().toString()}, 0, 20);
                    if (newMs < 5) newMs = 5;
                    int x = getInt(q, 4, 100);
                    int y = getInt(q, 5, 300);
                    String line = e1.getText().toString().trim() + "|" +
                            e2.getText().toString().trim() + "|" +
                            newMode + "|" + newMs + "|" + x + "|" + y;
                    if (idx >= 0 && idx < ls.size()) ls.set(idx, line);
                    else ls.add(line);
                    sp.edit().putString("btns", TextUtils.join("\n", ls)).apply();
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    boolean isImeEnabled() {
        String enabled = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_INPUT_METHODS);
        return enabled != null && enabled.contains(getPackageName());
    }

    void startFloat() {
        if (!Settings.canDrawOverlays(this)) {
            toast("先点【悬浮窗权限】开启权限");
            return;
        }

        int execMode = sp.getInt("exec_mode", 0);
        if (execMode == 3) {
            if (!isImeEnabled()) {
                status.setText("请先点【输入法设置】勾选 FastKeys 输入法");
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                return;
            }
            status.setText("运行中（输入法 IME）");
            startService(new Intent(this, FloatService.class));
        } else if (execMode == 2) {
            startSystemMode();
        } else if (execMode == 0) {
            startRootMode();
        } else {
            startShizukuMode();
        }
    }

    void startSystemMode() {
        if (android.os.Process.myUid() != 1000) {
            status.setText("失败: 当前 UID=" + android.os.Process.myUid() + "，不是 1000(system)");
            return;
        }
        status.setText("初始化 System 模式...");
        new Thread(() -> {
            try {
                File bin = new File(getFilesDir(), "tapd_sys");
                try (InputStream in = getAssets().open("tapd");
                     OutputStream out = new FileOutputStream(bin)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                bin.setReadable(true, false);
                bin.setExecutable(true, false);

                DisplayMetrics dm = new DisplayMetrics();
                getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                int w = dm.widthPixels, h = dm.heightPixels;

                ProcessBuilder pb = new ProcessBuilder(
                        bin.getAbsolutePath(), String.valueOf(w), String.valueOf(h));
                pb.redirectErrorStream(true);
                pb.start();

                boolean connected = false;
                for (int i = 0; i < 15; i++) {
                    try (Socket s = new Socket("127.0.0.1", 45678)) {
                        connected = true;
                        break;
                    } catch (Exception ex) {
                        Thread.sleep(200);
                    }
                }
                if (!connected) throw new Exception("tapd 端口未监听");

                runOnUiThread(() -> {
                    status.setText("运行中（System UID 1000）");
                    startService(new Intent(this, FloatService.class));
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("System失败: " + e.getMessage()));
            }
        }).start();
    }

    void startRootMode() {
        status.setText("初始化 Root...");
        new Thread(() -> {
            try {
                java.lang.Process p0 = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
                p0.waitFor();
                if (p0.exitValue() != 0) throw new Exception("未获得 root");

                File bin = new File(getFilesDir(), "tapd.bin");
                try (InputStream in = getAssets().open("tapd");
                     OutputStream out = new FileOutputStream(bin)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }

                DisplayMetrics dm = new DisplayMetrics();
                getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                int w = dm.widthPixels, h = dm.heightPixels;

                String cmd =
                        "mkdir -p /data/local/tmp/fastkeys; " +
                        "cp \"" + bin.getAbsolutePath() + "\" /data/local/tmp/fastkeys/tapd; " +
                        "chmod 755 /data/local/tmp/fastkeys/tapd; " +
                        "killall tapd 2>/dev/null; " +
                        "sleep 0.1; " +
                        "chmod 666 /dev/uinput 2>/dev/null; " +
                        "(/data/local/tmp/fastkeys/tapd " + w + " " + h + " >/dev/null 2>&1 &)";

                java.lang.Process p1 = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                p1.waitFor();

                boolean connected = false;
                for (int i = 0; i < 15; i++) {
                    try (Socket s = new Socket("127.0.0.1", 45678)) {
                        connected = true;
                        break;
                    } catch (Exception ex) {
                        Thread.sleep(200);
                    }
                }
                if (!connected) throw new Exception("tapd 端口未监听");

                runOnUiThread(() -> {
                    status.setText("运行中（Root）");
                    startService(new Intent(this, FloatService.class));
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("失败: " + e.getMessage()));
            }
        }).start();
    }

    void startShizukuMode() {
        status.setText("检查 Shizuku...");
        try {
            if (!Shizuku.pingBinder()) throw new Exception("Shizuku 未运行");
            if (Shizuku.isPreV11() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                Shizuku.requestPermission(1001);
                status.setText("请在 Shizuku 弹窗点允许后再点启动");
                return;
            }
            status.setText("运行中（Shizuku）");
            startService(new Intent(this, FloatService.class));
        } catch (Exception e) {
            status.setText("失败: " + e.getMessage());
        }
    }

    void stopAll() {
        Intent i = new Intent(this, FloatService.class);
        i.setAction("STOP_ALL");
        startService(i);
        new Thread(() -> {
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", "killall tapd 2>/dev/null"}).waitFor();
            } catch (Exception ignored) {}
            runOnUiThread(() -> status.setText("已停止"));
        }).start();
    }

    Button mkBtn(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density); }
}
