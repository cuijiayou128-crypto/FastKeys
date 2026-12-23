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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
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

        detectPrivilege();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(12);
        root.setPadding(p, p, p, p);

        TextView credit = new TextView(this);
        credit.setText("此软件为cjy制作");
        credit.setTextSize(14);
        root.addView(credit);

        status = new TextView(this);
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
            refreshExecLabel();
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
        cfg.addView(mkBtn("刷新权限", v -> {
            detectPrivilege();
            refreshExecLabel();
            toast("已刷新权限状态");
        }));
        root.addView(cfg);

        TextView tip = new TextView(this);
        tip.setText("映射模式：每个按键独立悬浮窗，可自由拖动且不会重叠。\n连点器模式：启动后隐藏圆框，控制条可拖动，息屏自动停止。\n方式：Root / Shizuku(自动尝试SUI) / System(1000) / 输入法(IME)。");
        tip.setTextSize(12);
        root.addView(tip);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listBox);
        root.addView(sv);

        setContentView(root);
        refreshExecLabel();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        detectPrivilege();
        refreshExecLabel();
    }

    void detectPrivilege() {
        int selfUid = android.os.Process.myUid();
        sp.edit().putInt("self_uid", selfUid).apply();

        if (selfUid == 1000) {
            sp.edit().putInt("exec_mode", 2).apply();
            return;
        }

        int suid = -1;
        try {
            if (Shizuku.pingBinder()) {
                suid = Shizuku.getUid();
                sp.edit().putString("priv_source", "Shizuku").apply();
            }
        } catch (Throwable ignored) {
            suid = -1;
        }

        if (suid < 0 && isSuiBinderAlive()) {
            suid = getSuiUid();
            sp.edit().putString("priv_source", "SUI").apply();
        }

        sp.edit().putInt("shizuku_uid", suid).apply();
    }

    boolean isSuiBinderAlive() {
        try {
            Class<?> c = Class.forName("rikka.sui.Sui");
            Object res = c.getMethod("pingBinder").invoke(null);
            if (Boolean.TRUE.equals(res)) return true;
        } catch (Throwable ignored) {}
        try {
            Class<?> c2 = Class.forName("rikka.sui.ktx.Sui");
            Object res = c2.getMethod("pingBinder").invoke(null);
            if (Boolean.TRUE.equals(res)) return true;
        } catch (Throwable ignored) {}
        return false;
    }

    int getSuiUid() {
        try {
            Class<?> c = Class.forName("rikka.sui.Sui");
            Object res = c.getMethod("getUid").invoke(null);
            if (res instanceof Integer) return (Integer) res;
        } catch (Throwable ignored) {}
        try {
            Class<?> c2 = Class.forName("rikka.sui.ktx.Sui");
            Object res = c2.getMethod("getUid").invoke(null);
            if (res instanceof Integer) return (Integer) res;
        } catch (Throwable ignored) {}
        return 1000;
    }

    boolean checkSuiPermission() {
        try {
            Class<?> c = Class.forName("rikka.sui.Sui");
            Object res = c.getMethod("checkSelfPermission").invoke(null);
            if (res instanceof Integer) return (Integer) res == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {}
        return true;
    }

    void requestSuiPermission() {
        try {
            Class<?> c = Class.forName("rikka.sui.Sui");
            c.getMethod("requestPermission", int.class).invoke(null, 1002);
        } catch (Throwable ignored) {}
    }

    void refreshExecLabel() {
        int selfUid = android.os.Process.myUid();
        int suid = sp.getInt("shizuku_uid", -1);
        String src = sp.getString("priv_source", "");
        String s = "未启动  自身UID=" + selfUid + "  特权=" +
                (suid < 0 ? "无" : (src + " UID " + suid +
                        (suid == 0 ? "(root)" : suid == 1000 ? "(system)" : suid == 2000 ? "(adb)" : "")));
        status.setText(s);
        if (execBtn != null) {
            execBtn.setText("方式:" + execName(sp.getInt("exec_mode", 0)));
        }
    }

    String modeName(int m) { return m == 0 ? "连点器" : "映射"; }

    String execName(int m) {
        int suid = sp.getInt("shizuku_uid", -1);
        if (m == 1) {
            String tag = "";
            if (suid == 0) tag = "(root)";
            else if (suid == 1000) tag = "(system)";
            else if (suid == 2000) tag = "(adb)";
            return "Shizuku/SUI" + tag;
        }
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

    void autoSwitchIme() {
        try {
            Settings.Secure.putString(getContentResolver(),
                    Settings.Secure.DEFAULT_INPUT_METHOD,
                    "com.example.fastkeys/.FastKeysImeService");
        } catch (Throwable ignored) {}
    }

    void startFloat() {
        if (!Settings.canDrawOverlays(this)) {
            toast("先点【悬浮窗权限】开启权限");
            return;
        }

        detectPrivilege();
        refreshExecLabel();

        int execMode = sp.getInt("exec_mode", 0);
        if (execMode == 3) {
            if (!isImeEnabled()) {
                status.setText("请先点【输入法设置】勾选 FastKeys 输入法");
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
                return;
            }
            sp.edit().putBoolean("use_local_tapd", false).apply();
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
        int selfUid = android.os.Process.myUid();
        if (selfUid == 1000) {
            autoSwitchIme();
            startDirectSystemTapd();
            return;
        }
        int suid = sp.getInt("shizuku_uid", -1);
        if ((suid == 1000 || suid == 0) && (Shizuku.pingBinder() || isSuiBinderAlive())) {
            autoSwitchIme();
            startViaShizukuTapd();
            return;
        }
        status.setText("失败: 自身UID=" + selfUid + "，特权UID=" + suid + "，无 system 权限");
    }

    void startDirectSystemTapd() {
        status.setText("初始化 System 模式...");
        new Thread(() -> {
            try {
                File bin = new File(getFilesDir(), "tapd_sys");
                copyAsset("tapd", bin);
                bin.setReadable(true, false);
                bin.setExecutable(true, false);

                DisplayMetrics dm = new DisplayMetrics();
                getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                int w = dm.widthPixels, h = dm.heightPixels;

                ProcessBuilder pb = new ProcessBuilder(
                        bin.getAbsolutePath(), String.valueOf(w), String.valueOf(h));
                pb.redirectErrorStream(true);
                pb.start();

                boolean connected = waitPort(45678, 15);
                if (!connected) throw new Exception("tapd 端口未监听");

                sp.edit().putBoolean("use_local_tapd", true).apply();
                runOnUiThread(() -> {
                    status.setText("运行中（System UID 1000）");
                    startService(new Intent(this, FloatService.class));
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("System失败: " + e.getMessage()));
            }
        }).start();
    }

    void startViaShizukuTapd() {
        status.setText("初始化 Shizuku/SUI 特权 tapd...");
        new Thread(() -> {
            try {
                File bin = new File(getFilesDir(), "tapd_shizuku.bin");
                copyAsset("tapd", bin);
                byte[] bytes = fileToBytes(bin);
                String b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);

                DisplayMetrics dm = new DisplayMetrics();
                getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                int w = dm.widthPixels, h = dm.heightPixels;

                String cmd =
                        "ime enable com.example.fastkeys/.FastKeysImeService 2>/dev/null; " +
                        "ime set com.example.fastkeys/.FastKeysImeService 2>/dev/null; " +
                        "mkdir -p /data/local/tmp/fastkeys; " +
                        "printf '%s' '" + b64 + "' | base64 -d > /data/local/tmp/fastkeys/tapd 2>/dev/null || " +
                        "cp \"" + bin.getAbsolutePath() + "\" /data/local/tmp/fastkeys/tapd; " +
                        "chmod 755 /data/local/tmp/fastkeys/tapd; " +
                        "killall tapd 2>/dev/null; " +
                        "sleep 0.1; " +
                        "chmod 666 /dev/uinput 2>/dev/null; " +
                        "(/data/local/tmp/fastkeys/tapd " + w + " " + h + " >/dev/null 2>&1 &)";

                java.lang.Process p = runPrivilegedCmd(cmd);
                if (p != null) p.waitFor();

                boolean connected = waitPort(45678, 15);
                if (!connected) {
                    int suid = sp.getInt("shizuku_uid", -1);
                    if (suid == 2000) {
                        sp.edit().putBoolean("use_local_tapd", false).apply();
                        runOnUiThread(() -> {
                            status.setText("运行中（Shizuku ADB 普通模式）");
                            startService(new Intent(this, FloatService.class));
                        });
                        return;
                    }
                    throw new Exception("tapd 端口未监听");
                }

                sp.edit().putBoolean("use_local_tapd", true).apply();
                runOnUiThread(() -> {
                    status.setText("运行中（Shizuku/SUI 特权 tapd）");
                    startService(new Intent(this, FloatService.class));
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Shizuku/SUI失败: " + e.getMessage()));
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
                copyAsset("tapd", bin);

                DisplayMetrics dm = new DisplayMetrics();
                getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                int w = dm.widthPixels, h = dm.heightPixels;

                String cmd =
                        "ime enable com.example.fastkeys/.FastKeysImeService 2>/dev/null; " +
                        "ime set com.example.fastkeys/.FastKeysImeService 2>/dev/null; " +
                        "mkdir -p /data/local/tmp/fastkeys; " +
                        "cp \"" + bin.getAbsolutePath() + "\" /data/local/tmp/fastkeys/tapd; " +
                        "chmod 755 /data/local/tmp/fastkeys/tapd; " +
                        "killall tapd 2>/dev/null; " +
                        "sleep 0.1; " +
                        "chmod 666 /dev/uinput 2>/dev/null; " +
                        "(/data/local/tmp/fastkeys/tapd " + w + " " + h + " >/dev/null 2>&1 &)";

                java.lang.Process p1 = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                p1.waitFor();

                boolean connected = waitPort(45678, 15);
                if (!connected) throw new Exception("tapd 端口未监听");

                sp.edit().putBoolean("use_local_tapd", true).apply();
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
        status.setText("检查 Shizuku/SUI...");
        try {
            boolean shizukuOk = false;
            if (Shizuku.pingBinder()) {
                if (!Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    shizukuOk = true;
                } else {
                    Shizuku.requestPermission(1001);
                    status.setText("请在 Shizuku 弹窗点允许，失败将自动尝试 SUI");
                }
            }

            if (!shizukuOk && isSuiBinderAlive()) {
                if (!checkSuiPermission()) {
                    requestSuiPermission();
                    status.setText("请在 SUI 弹窗点允许后再点启动");
                    return;
                }
                int suid = getSuiUid();
                sp.edit().putInt("shizuku_uid", suid).putString("priv_source", "SUI").apply();
                refreshExecLabel();
                autoSwitchIme();
                if (suid == 1000 || suid == 0) {
                    startViaShizukuTapd();
                } else {
                    sp.edit().putBoolean("use_local_tapd", false).apply();
                    status.setText("运行中（SUI UID " + suid + "）");
                    startService(new Intent(this, FloatService.class));
                }
                return;
            }

            if (shizukuOk) {
                int suid = Shizuku.getUid();
                sp.edit().putInt("shizuku_uid", suid).putString("priv_source", "Shizuku").apply();
                refreshExecLabel();
                autoSwitchIme();
                if (suid == 1000 || suid == 0) {
                    startViaShizukuTapd();
                } else {
                    sp.edit().putBoolean("use_local_tapd", false).apply();
                    status.setText("运行中（Shizuku UID " + suid + "）");
                    startService(new Intent(this, FloatService.class));
                }
                return;
            }

            throw new Exception("Shizuku 与 SUI 均授权失败");
        } catch (Throwable e) {
            status.setText("授权失败: " + e.getMessage());
        }
    }

    java.lang.Process runPrivilegedCmd(String cmd) throws Exception {
        try {
            if (Shizuku.pingBinder()) {
                Method m = Shizuku.class.getMethod("newProcess",
                        String[].class, String[].class, String.class);
                m.setAccessible(true);
                return (java.lang.Process) m.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
            }
        } catch (Throwable ignored) {}
        try {
            Class<?> c = Class.forName("rikka.sui.Sui");
            Method m = c.getMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            return (java.lang.Process) m.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
        } catch (Throwable ignored) {}
        try {
            Class<?> c2 = Class.forName("rikka.sui.ktx.Sui");
            Method m = c2.getMethod("newProcess", String[].class, String[].class, String.class);
            m.setAccessible(true);
            return (java.lang.Process) m.invoke(null, new String[]{"sh", "-c", cmd}, null, null);
        } catch (Throwable ignored) {}
        return Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
    }

    boolean waitPort(int port, int tries) {
        for (int i = 0; i < tries; i++) {
            try (Socket s = new Socket("127.0.0.1", port)) {
                return true;
            } catch (Exception ex) {
                try { Thread.sleep(200); } catch (Exception ignored) {}
            }
        }
        return false;
    }

    void copyAsset(String name, File dst) throws Exception {
        try (InputStream in = getAssets().open(name);
             OutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    byte[] fileToBytes(File f) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) baos.write(buf, 0, n);
        }
        return baos.toByteArray();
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
