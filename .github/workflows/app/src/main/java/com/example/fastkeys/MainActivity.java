package com.example.fastkeys;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MainActivity extends Activity {
    SharedPreferences sp;
    LinearLayout listBox;
    TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        sp = getSharedPreferences("cfg", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = dp(12);
        root.setPadding(p, p, p, p);

        // 署名
        TextView credit = new TextView(this);
        credit.setText("此软件为cjy制作");
        credit.setTextSize(14);
        credit.setPadding(0, 0, 0, dp(8));
        root.addView(credit);

        status = new TextView(this);
        status.setText("未启动");
        root.addView(status);

        LinearLayout top = new LinearLayout(this);
        top.addView(mkBtn("悬浮窗权限", v -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName())))));
        top.addView(mkBtn("启动", v -> startFloat()));
        top.addView(mkBtn("停止", v -> stopAll()));
        root.addView(top);

        LinearLayout cfg = new LinearLayout(this);
        cfg.addView(mkBtn("＋添加按钮", v -> editBtn(-1)));
        cfg.addView(mkBtn("列数:" + sp.getInt("cols", 2), v -> {
            int c = sp.getInt("cols", 2) % 4 + 1;
            sp.edit().putInt("cols", c).apply();
            ((Button) v).setText("列数:" + c);
        }));
        root.addView(cfg);

        TextView tip = new TextView(this);
        tip.setText("点击按钮编辑，长按删除。按键支持：Q、SPACE、CTRL+E（同时）、W,A,S,D（顺序）");
        tip.setTextSize(12);
        root.addView(tip);

        ScrollView sv = new ScrollView(this);
        sv.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        sv.addView(listBox);
        root.addView(sv);

        setContentView(root);
        refresh();
    }

    String getCfg() {
        return sp.getString("btns", "Q|Q|0\nE|E|0\nW|W|1\n跳|SPACE|0");
    }

    void refresh() {
        listBox.removeAllViews();
        String[] lines = getCfg().split("\n");
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].trim().isEmpty()) continue;
            final int idx = i;
            String[] q = lines[i].split("\\|", -1);
            String s = (q.length > 0 ? q[0] : "") +
                    " → " + (q.length > 1 ? q[1] : "") +
                    (q.length > 2 && q[2].equals("1") ? " [按住]" : " [点按]");
            Button it = mkBtn(s, v -> editBtn(idx));
            it.setOnLongClickListener(v -> {
                delBtn(idx);
                return true;
            });
            listBox.addView(it);
        }
    }

    void delBtn(int idx) {
        List<String> ls = new ArrayList<>(Arrays.asList(getCfg().split("\n")));
        if (idx >= 0 && idx < ls.size()) ls.remove(idx);
        sp.edit().putString("btns", TextUtils.join("\n", ls)).apply();
        refresh();
    }

    void editBtn(int idx) {
        List<String> ls = new ArrayList<>(Arrays.asList(getCfg().split("\n")));
        String cur = (idx >= 0 && idx < ls.size()) ? ls.get(idx) : "新键|Q|0";
        String[] q = cur.split("\\|", -1);

        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.VERTICAL);

        EditText e1 = new EditText(this);
        e1.setHint("显示文字，如 Q / 跳");
        e1.setText(q.length > 0 ? q[0] : "");

        EditText e2 = new EditText(this);
        e2.setHint("按键：Q / SPACE / CTRL+E / W,A,S,D");
        e2.setText(q.length > 1 ? q[1] : "");

        CheckBox cb = new CheckBox(this);
        cb.setText("按住保持（松手抬起）");
        cb.setChecked(q.length > 2 && q[2].equals("1"));

        ll.addView(e1);
        ll.addView(e2);
        ll.addView(cb);

        new AlertDialog.Builder(this)
                .setTitle(idx >= 0 ? "编辑按钮" : "添加按钮")
                .setView(ll)
                .setPositiveButton("保存", (d, w) -> {
                    String line = e1.getText().toString().trim() + "|" +
                            e2.getText().toString().trim() + "|" +
                            (cb.isChecked() ? "1" : "0");
                    if (idx >= 0 && idx < ls.size()) ls.set(idx, line);
                    else ls.add(line);
                    sp.edit().putString("btns", TextUtils.join("\n", ls)).apply();
                    refresh();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    void startFloat() {
        if (!Settings.canDrawOverlays(this)) {
            toast("先点【悬浮窗权限】开启权限");
            return;
        }
        status.setText("初始化中...");
        new Thread(() -> {
            try {
                Process p0 = Runtime.getRuntime().exec(new String[]{"su", "-c", "id"});
                p0.waitFor();
                if (p0.exitValue() != 0) throw new Exception("未获得 root");

                File bin = new File(getFilesDir(), "tapd.bin");
                try (InputStream in = getAssets().open("tapd");
                     OutputStream out = new FileOutputStream(bin)) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }

                String cmd =
                        "mkdir -p /data/local/tmp/fastkeys; " +
                        "cp \"" + bin.getAbsolutePath() + "\" /data/local/tmp/fastkeys/tapd; " +
                        "chmod 755 /data/local/tmp/fastkeys/tapd; " +
                        "pkill -f /data/local/tmp/fastkeys/tapd 2>/dev/null; " +
                        "killall tapd 2>/dev/null; " +
                        "sleep 0.1; " +
                        "chmod 666 /dev/uinput 2>/dev/null; " +
                        "(/data/local/tmp/fastkeys/tapd >/dev/null 2>&1 &)";

                Process p1 = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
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
                    status.setText("运行中（安全虚拟键盘模式）");
                    startService(new Intent(this, FloatService.class));
                });
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("失败: " + e.getMessage()));
            }
        }).start();
    }

    void stopAll() {
        try {
            Intent i = new Intent(this, FloatService.class);
            i.setAction("STOP_ALL");
            startService(i);
            new Thread(() -> {
                try {
                    Runtime.getRuntime().exec(new String[]{
                            "su", "-c", "pkill -f /data/local/tmp/fastkeys/tapd; killall tapd"
                    }).waitFor();
                } catch (Exception ignored) {}
                runOnUiThread(() -> status.setText("已停止"));
            }).start();
        } catch (Exception e) {
            toast("停止失败: " + e.getMessage());
        }
    }

    Button mkBtn(String t, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setOnClickListener(l);
        return b;
    }

    void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
