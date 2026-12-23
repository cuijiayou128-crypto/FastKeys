package com.example.fastkeys;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.lang.reflect.Method;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

public class FloatService extends Service {
    WindowManager wm;
    SharedPreferences sp;
    Socket sock;
    OutputStream out;
    ExecutorService exec = Executors.newSingleThreadExecutor();
    boolean stopped = false;

    int appMode = 0;
    int execMode = 0;
    int circleDp = 34;
    int screenW = 1080, screenH = 2400;

    LinearLayout clickPanel;
    WindowManager.LayoutParams clickPanelLp;
    View targetCircle;
    WindowManager.LayoutParams circleLp;
    int targetX = 540, targetY = 1000;
    int interval = 50;
    boolean clicking = false;
    TextView clickToggle;
    Process shizukuClickProc;
    Process rapidKeyProc;

    Handler imeHandler = new Handler(Looper.getMainLooper());
    Runnable imeClickRun = null;

    BroadcastReceiver screenOffReceiver;

    List<View> keyViews = new ArrayList<>();
    List<WindowManager.LayoutParams> keyLps = new ArrayList<>();

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        sp = getSharedPreferences("cfg", MODE_PRIVATE);

        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;

        startForeground(1, buildNotif());

        screenOffReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                    stopEverything();
                }
            }
        };
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOffReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(screenOffReceiver, filter);
        }
    }

    boolean isScreenOn() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm != null && pm.isInteractive();
    }

    Notification buildNotif() {
        String ch = "fastkeys";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(ch, "FastKeys", NotificationManager.IMPORTANCE_LOW));
        }
        Intent stop = new Intent(this, FloatService.class);
        stop.setAction("STOP_ALL");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getService(this, 0, stop, flags);

        Notification.Builder b = new Notification.Builder(this, ch)
                .setContentTitle("FastKeys 运行中")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .addAction(new Notification.Action.Builder(null, "停止并退出", pi).build());
        return b.build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP_ALL".equals(intent.getAction())) {
            stopEverything();
            return START_NOT_STICKY;
        }
        if (!isScreenOn()) {
            stopEverything();
            return START_NOT_STICKY;
        }
        cleanupViews();
        appMode = sp.getInt("app_mode", 0);
        execMode = sp.getInt("exec_mode", 0);
        circleDp = sp.getInt("circle_dp", 34);
        if (appMode == 0) buildClickMode();
        else buildMappingMode();
        return START_STICKY;
    }

    boolean isLocalExec() {
        return execMode == 0 || execMode == 2 || sp.getBoolean("use_local_tapd", false);
    }

    int overlayType() {
        return Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    void cleanupViews() {
        stopClicking();
        stopImeClickLoop();
        stopTapLoop();
        stopCommandRapid();
        FastKeysImeService.stopRapid();
        if (clickPanel != null) { try { wm.removeView(clickPanel); } catch (Exception ignored) {} clickPanel = null; }
        if (targetCircle != null) { try { wm.removeView(targetCircle); } catch (Exception ignored) {} targetCircle = null; }
        for (View v : keyViews) { try { wm.removeView(v); } catch (Exception ignored) {} }
        keyViews.clear();
        keyLps.clear();
    }

    void buildClickMode() {
        targetX = sp.getInt("click_x", 540);
        targetY = sp.getInt("click_y", 1000);
        interval = sp.getInt("click_ms", 50);

        targetCircle = new View(this);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(0x22FF0000);
        gd.setStroke(dp(2), 0xCCFF4444);
        targetCircle.setBackground(gd);

        int size = dp(circleDp);
        circleLp = new WindowManager.LayoutParams(
                size, size,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        circleLp.gravity = Gravity.TOP | Gravity.START;
        circleLp.x = targetX - size / 2;
        circleLp.y = targetY - size / 2;

        targetCircle.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX(); downY = e.getRawY();
                        startX = circleLp.x; startY = circleLp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        circleLp.x = startX + (int)(e.getRawX() - downX);
                        circleLp.y = startY + (int)(e.getRawY() - downY);
                        wm.updateViewLayout(targetCircle, circleLp);
                        return true;
                    case MotionEvent.ACTION_UP:
                        int s = dp(circleDp);
                        targetX = circleLp.x + s / 2;
                        targetY = circleLp.y + s / 2;
                        sp.edit().putInt("click_x", targetX).putInt("click_y", targetY).apply();
                        return true;
                }
                return false;
            }
        });
        wm.addView(targetCircle, circleLp);

        clickPanel = new LinearLayout(this);
        clickPanel.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC1A1A1A);
        bg.setCornerRadius(dp(8));
        clickPanel.setBackground(bg);
        clickPanel.setPadding(dp(6), dp(4), dp(6), dp(4));

        TextView dragHandle = new TextView(this);
        dragHandle.setText("≡");
        dragHandle.setTextColor(Color.parseColor("#AAAAAA"));
        dragHandle.setTextSize(14);
        dragHandle.setPadding(dp(6), dp(6), dp(6), dp(6));
        clickPanel.addView(dragHandle);

        clickToggle = new TextView(this);
        clickToggle.setText("开始连点");
        clickToggle.setTextColor(Color.WHITE);
        clickToggle.setPadding(dp(10), dp(6), dp(10), dp(6));
        clickToggle.setOnClickListener(v -> toggleClicking());

        TextView msBtn = new TextView(this);
        msBtn.setText(interval + "ms");
        msBtn.setTextColor(Color.WHITE);
        msBtn.setPadding(dp(10), dp(6), dp(10), dp(6));
        msBtn.setOnClickListener(v -> {
            interval = interval >= 200 ? 20 : interval + 20;
            sp.edit().putInt("click_ms", interval).apply();
            msBtn.setText(interval + "ms");
        });

        TextView close = new TextView(this);
        close.setText("×");
        close.setTextColor(Color.parseColor("#FF6666"));
        close.setPadding(dp(10), dp(6), dp(10), dp(6));
        close.setOnClickListener(v -> stopEverything());

        clickPanel.addView(clickToggle);
        clickPanel.addView(msBtn);
        clickPanel.addView(close);

        clickPanelLp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        clickPanelLp.gravity = Gravity.TOP | Gravity.START;
        clickPanelLp.x = sp.getInt("panel_x", dp(20));
        clickPanelLp.y = sp.getInt("panel_y", dp(120));

        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startX, startY;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = clickPanelLp.x;
                        startY = clickPanelLp.y;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        clickPanelLp.x = startX + (int)(e.getRawX() - downRawX);
                        clickPanelLp.y = startY + (int)(e.getRawY() - downRawY);
                        wm.updateViewLayout(clickPanel, clickPanelLp);
                        return true;
                    case MotionEvent.ACTION_UP:
                        sp.edit().putInt("panel_x", clickPanelLp.x).putInt("panel_y", clickPanelLp.y).apply();
                        return true;
                }
                return false;
            }
        });

        wm.addView(clickPanel, clickPanelLp);
    }

    void toggleClicking() {
        if (!clicking) {
            if (!isScreenOn()) {
                Toast.makeText(this, "屏幕已熄灭，无法启动", Toast.LENGTH_SHORT).show();
                stopEverything();
                return;
            }
            if (execMode == 3 && !FastKeysImeService.isReady()) {
                Toast.makeText(this, "请先切换并选中 FastKeys 输入法", Toast.LENGTH_SHORT).show();
                return;
            }
            clicking = true;
            clickToggle.setText("停止");
            targetCircle.setVisibility(View.GONE);
            if (execMode == 3) {
                startImeClickLoop();
            } else {
                startTapLoop();
            }
        } else {
            stopClicking();
        }
    }

    java.lang.Process runPrivilegedCmdProcess(String cmd) {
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
        try {
            return Runtime.getRuntime().exec(new String[]{"sh", "-c", cmd});
        } catch (Exception e) {
            return null;
        }
    }

    void startTapLoop() {
        stopTapLoop();
        try {
            double sec = Math.max(0.02, interval / 1000.0);
            String cmd = "while true; do input tap " + targetX + " " + targetY + "; sleep " + sec + "; done";
            if (execMode == 0) {
                shizukuClickProc = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            } else {
                shizukuClickProc = runPrivilegedCmdProcess(cmd);
            }
            if (shizukuClickProc == null) {
                Toast.makeText(this, "启动点击失败", Toast.LENGTH_SHORT).show();
                stopClicking();
            }
        } catch (Exception e) {
            Toast.makeText(this, "启动点击失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            stopClicking();
        }
    }

    void stopTapLoop() {
        if (shizukuClickProc != null) {
            try { shizukuClickProc.destroy(); } catch (Exception ignored) {}
            shizukuClickProc = null;
        }
        if (execMode == 0) {
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", "pkill -f 'input tap' 2>/dev/null"}).waitFor();
            } catch (Exception ignored) {}
        }
    }

    void startCommandRapid(String key, int ms) {
        stopCommandRapid();
        try {
            double sec = Math.max(0.02, ms / 1000.0);
            String cmd = "while true; do input keyevent " + key + "; sleep " + sec + "; done";
            rapidKeyProc = runPrivilegedCmdProcess(cmd);
        } catch (Exception ignored) {}
    }

    void stopCommandRapid() {
        if (rapidKeyProc != null) {
            try { rapidKeyProc.destroy(); } catch (Exception ignored) {}
            rapidKeyProc = null;
        }
    }

    void startImeClickLoop() {
        stopImeClickLoop();
        imeClickRun = new Runnable() {
            @Override
            public void run() {
                if (!clicking || execMode != 3 || !isScreenOn()) {
                    stopClicking();
                    return;
                }
                FastKeysImeService.sendKey(57);
                imeHandler.postDelayed(this, Math.max(10, interval));
            }
        };
        imeHandler.post(imeClickRun);
    }

    void stopImeClickLoop() {
        if (imeClickRun != null) {
            imeHandler.removeCallbacks(imeClickRun);
            imeClickRun = null;
        }
    }

    void stopClicking() {
        clicking = false;
        if (clickToggle != null) clickToggle.setText("开始连点");
        if (targetCircle != null) targetCircle.setVisibility(View.VISIBLE);
        if (execMode == 3) {
            stopImeClickLoop();
            FastKeysImeService.stopRapid();
        } else {
            stopTapLoop();
        }
    }

    boolean overlapsOtherKey(int selfIdx, int nx, int ny) {
        int w = dp(68);
        int h = dp(44);
        Rect cand = new Rect(nx, ny, nx + w, ny + h);
        cand.inset(-dp(4), -dp(4));
        for (int j = 0; j < keyLps.size(); j++) {
            if (j == selfIdx) continue;
            WindowManager.LayoutParams q = keyLps.get(j);
            Rect other = new Rect(q.x, q.y, q.x + w, q.y + h);
            if (Rect.intersects(cand, other)) return true;
        }
        return false;
    }

    int[] findFreePos(int desiredX, int desiredY) {
        int w = dp(68);
        int h = dp(44);
        int stepX = w + dp(8);
        int stepY = h + dp(8);

        if (!overlapsOtherKey(-1, desiredX, desiredY)) {
            return new int[]{desiredX, desiredY};
        }

        for (int ring = 1; ring <= 12; ring++) {
            for (int dy = -ring; dy <= ring; dy++) {
                for (int dx = -ring; dx <= ring; dx++) {
                    if (Math.abs(dx) != ring && Math.abs(dy) != ring) continue;
                    int tx = desiredX + dx * stepX;
                    int ty = desiredY + dy * stepY;
                    if (tx < dp(8) || ty < dp(8) || tx + w > screenW - dp(8) || ty + h > screenH - dp(8)) continue;
                    if (!overlapsOtherKey(-1, tx, ty)) {
                        return new int[]{tx, ty};
                    }
                }
            }
        }
        return new int[]{desiredX, desiredY};
    }

    void buildMappingMode() {
        String[] lines = sp.getString("btns",
                "Q|Q|1|20|100|300\nE|E|1|20|200|300\nW|W|1|20|100|420\n跳|SPACE|0|20|200|420").split("\n");

        int w = dp(68);
        int h = dp(44);

        for (int i = 0; i < lines.length; i++) {
            if (lines[i].trim().isEmpty()) continue;
            final int idx = i;
            String[] q = lines[i].split("\\|", -1);
            String label = q.length > 0 ? q[0] : "?";
            String expr = q.length > 1 ? q[1] : "";
            int mode = getInt(q, 2, 0);
            int ms = getInt(q, 3, 20);
            int x = getInt(q, 4, 100);
            int y = getInt(q, 5, 300 + i * 110);

            int[] pos = findFreePos(x, y);
            if (pos[0] != x || pos[1] != y) {
                x = pos[0];
                y = pos[1];
                saveKeyPos(idx, x, y);
            }

            Button b = new Button(this);
            b.setText(label);
            b.setTextColor(Color.WHITE);
            b.setTextSize(13);
            b.setAllCaps(false);
            b.setPadding(dp(10), dp(4), dp(10), dp(4));
            GradientDrawable bgb = new GradientDrawable();
            bgb.setColor(0xCC333333);
            bgb.setCornerRadius(dp(8));
            b.setBackground(bgb);

            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    w, h,
                    overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.x = x;
            lp.y = y;

            b.setOnTouchListener(new View.OnTouchListener() {
                float downRawX, downRawY;
                int startX, startY;
                boolean moved;
                long downTime;

                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            if (!isScreenOn()) {
                                stopEverything();
                                return true;
                            }
                            downRawX = e.getRawX();
                            downRawY = e.getRawY();
                            startX = lp.x; startY = lp.y;
                            moved = false;
                            downTime = System.currentTimeMillis();
                            v.setPressed(true);
                            if (mode == 1) {
                                int kc = keyCode(expr);
                                if (execMode == 3) {
                                    FastKeysImeService.startRapid(kc, ms);
                                } else if (isLocalExec()) {
                                    if (kc > 0) send("RAPID_START " + kc + " " + ms);
                                } else {
                                    startCommandRapid(keyName(expr), ms);
                                }
                            }
                            return true;
                        case MotionEvent.ACTION_MOVE:
                            int nx = startX + (int)(e.getRawX() - downRawX);
                            int ny = startY + (int)(e.getRawY() - downRawY);
                            if (Math.abs(nx - startX) > 6 || Math.abs(ny - startY) > 6) moved = true;
                            if (moved && !overlapsOtherKey(idx, nx, ny)) {
                                lp.x = nx; lp.y = ny;
                                wm.updateViewLayout(v, lp);
                            }
                            return true;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            v.setPressed(false);
                            if (moved) {
                                saveKeyPos(idx, lp.x, lp.y);
                                return true;
                            }
                            if (mode == 1) {
                                if (execMode == 3) {
                                    FastKeysImeService.stopRapid();
                                } else if (isLocalExec()) {
                                    send("RAPID_STOP");
                                } else {
                                    stopCommandRapid();
                                }
                            } else if (mode == 2) {
                                if (isDoubleClick(downTime)) {
                                    triggerKey(expr);
                                } else {
                                    if (runningRapidExpr != null && runningRapidExpr.equals(expr)) {
                                        runningRapidExpr = null;
                                        if (execMode == 3) FastKeysImeService.stopRapid();
                                        else if (isLocalExec()) send("RAPID_STOP");
                                        else stopCommandRapid();
                                    } else {
                                        runningRapidExpr = expr;
                                        int kc = keyCode(expr);
                                        if (execMode == 3) FastKeysImeService.startRapid(kc, ms);
                                        else if (isLocalExec() && kc > 0) send("RAPID_START " + kc + " " + ms);
                                        else startCommandRapid(keyName(expr), ms);
                                    }
                                }
                            } else {
                                triggerKey(expr);
                            }
                            return true;
                    }
                    return false;
                }
            });

            keyViews.add(b);
            keyLps.add(lp);
            wm.addView(b, lp);
        }
    }

    String runningRapidExpr = null;
    long lastTapTime = 0;

    boolean isDoubleClick(long t) {
        boolean dbl = (t - lastTapTime) < 300;
        lastTapTime = t;
        return dbl;
    }

    void saveKeyPos(int idx, int x, int y) {
        String[] lines = sp.getString("btns",
                "Q|Q|1|20|100|300\nE|E|1|20|200|300\nW|W|1|20|100|420\n跳|SPACE|0|20|200|420").split("\n");
        if (idx < 0 || idx >= lines.length) return;
        String[] q = lines[idx].split("\\|", -1);
        while (q.length < 6) q = appendStr(q, "0");
        q[4] = String.valueOf(x);
        q[5] = String.valueOf(y);
        lines[idx] = joinStr(q, "|");
        sp.edit().putString("btns", joinStr(lines, "\n")).apply();
    }

    String[] appendStr(String[] arr, String v) {
        String[] r = new String[arr.length + 1];
        System.arraycopy(arr, 0, r, 0, arr.length);
        r[arr.length] = v;
        return r;
    }

    String joinStr(String[] arr, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length; i++) {
            if (i > 0) sb.append(sep);
            sb.append(arr[i]);
        }
        return sb.toString();
    }

    int getInt(String[] q, int idx, int def) {
        if (q.length <= idx) return def;
        try { return Integer.parseInt(q[idx]); } catch (Exception e) { return def; }
    }

    void triggerKey(String expr) {
        if (execMode == 3) {
            if (expr.contains("+")) {
                List<Integer> list = new ArrayList<>();
                for (String p : expr.split("\\+")) {
                    int c = keyCode(p);
                    if (c > 0) list.add(c);
                }
                int[] arr = new int[list.size()];
                for (int i = 0; i < list.size(); i++) arr[i] = list.get(i);
                FastKeysImeService.sendCombo(arr);
            } else if (expr.contains(",")) {
                List<Integer> list = new ArrayList<>();
                for (String p : expr.split(",")) {
                    int c = keyCode(p);
                    if (c > 0) list.add(c);
                }
                int[] arr = new int[list.size()];
                for (int i = 0; i < list.size(); i++) arr[i] = list.get(i);
                FastKeysImeService.sendSeq(arr, 20);
            } else {
                int c = keyCode(expr);
                FastKeysImeService.sendKey(c);
            }
            return;
        }

        if (isLocalExec()) {
            if (expr.contains("+")) {
                StringBuilder sb = new StringBuilder("COMBO");
                for (String p : expr.split("\\+")) {
                    int c = keyCode(p);
                    if (c > 0) sb.append(" ").append(c);
                }
                send(sb.toString());
            } else if (expr.contains(",")) {
                StringBuilder sb = new StringBuilder("SEQ");
                for (String p : expr.split(",")) {
                    int c = keyCode(p);
                    if (c > 0) sb.append(" ").append(c);
                }
                send(sb.toString());
            } else {
                int c = keyCode(expr);
                if (c > 0) send("TAP " + c);
            }
        } else {
            String cmd;
            if (expr.contains("+") || expr.contains(",")) {
                StringBuilder sb = new StringBuilder("input keyevent");
                for (String p : expr.split("[+,]")) {
                    sb.append(" ").append(keyName(p));
                }
                cmd = sb.toString();
            } else {
                cmd = "input keyevent " + keyName(expr);
            }
            java.lang.Process p = runPrivilegedCmdProcess(cmd);
            if (p != null) {
                try { p.waitFor(); } catch (Exception ignored) {}
            }
        }
    }

    int keyCode(String s) {
        s = s.trim().toUpperCase();
        if (s.equals("CTRL")) return 29;
        if (s.equals("SHIFT")) return 42;
        if (s.equals("ALT")) return 56;
        if (s.equals("SPACE") || s.equals("空格")) return 57;
        if (s.equals("ENTER") || s.equals("回车")) return 28;
        if (s.equals("ESC")) return 1;
        if (s.equals("TAB")) return 15;
        if (s.equals("BACKSPACE")) return 14;
        if (s.equals("UP") || s.equals("上")) return 103;
        if (s.equals("DOWN") || s.equals("下")) return 108;
        if (s.equals("LEFT") || s.equals("左")) return 105;
        if (s.equals("RIGHT") || s.equals("右")) return 106;
        if (s.length() == 1) {
            char c = s.charAt(0);
            if (c >= 'A' && c <= 'Z') {
                int[] m = {30,48,46,32,18,33,34,35,23,36,37,38,50,49,24,25,16,19,31,20,22,47,17,45,21,44};
                return m[c - 'A'];
            }
            if (c >= '1' && c <= '9') return 2 + (c - '1');
            if (c == '0') return 11;
        }
        return -1;
    }

    String keyName(String s) {
        s = s.trim().toUpperCase();
        if (s.length() == 1) {
            char c = s.charAt(0);
            if (c >= 'A' && c <= 'Z') return "KEYCODE_" + c;
            if (c >= '0' && c <= '9') return "KEYCODE_" + c;
        }
        if (s.equals("SPACE") || s.equals("空格")) return "KEYCODE_SPACE";
        if (s.equals("ENTER") || s.equals("回车")) return "KEYCODE_ENTER";
        if (s.equals("CTRL")) return "KEYCODE_CTRL_LEFT";
        if (s.equals("SHIFT")) return "KEYCODE_SHIFT_LEFT";
        if (s.equals("ALT")) return "KEYCODE_ALT_LEFT";
        if (s.equals("ESC")) return "KEYCODE_ESCAPE";
        if (s.equals("TAB")) return "KEYCODE_TAB";
        if (s.equals("BACKSPACE")) return "KEYCODE_DEL";
        if (s.equals("UP") || s.equals("上")) return "KEYCODE_DPAD_UP";
        if (s.equals("DOWN") || s.equals("下")) return "KEYCODE_DPAD_DOWN";
        if (s.equals("LEFT") || s.equals("左")) return "KEYCODE_DPAD_LEFT";
        if (s.equals("RIGHT") || s.equals("右")) return "KEYCODE_DPAD_RIGHT";
        return "KEYCODE_" + s;
    }

    void stopEverything() {
        if (stopped) return;
        stopped = true;
        send("RAPID_STOP");
        send("EXIT");
        stopImeClickLoop();
        stopTapLoop();
        stopCommandRapid();
        FastKeysImeService.stopRapid();
        try { if (sock != null) sock.close(); } catch (Exception ignored) {}
        if (execMode == 0 || execMode == 2) {
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", "killall tapd 2>/dev/null"}).waitFor();
            } catch (Exception ignored) {}
        }
        stopSelf();
    }

    void send(String cmd) {
        exec.execute(() -> {
            try {
                if (sock == null || sock.isClosed()) {
                    sock = new Socket("127.0.0.1", 45678);
                    out = sock.getOutputStream();
                }
                out.write((cmd + "\n").getBytes());
                out.flush();
            } catch (Exception e) {
                try { if (sock != null) sock.close(); } catch (Exception ignored) {}
                sock = null; out = null;
            }
        });
    }

    int dp(int v) { return (int)(v * getResources().getDisplayMetrics().density); }

    @Override
    public void onDestroy() {
        if (screenOffReceiver != null) {
            try { unregisterReceiver(screenOffReceiver); } catch (Exception ignored) {}
            screenOffReceiver = null;
        }
        if (!stopped) {
            stopped = true;
            send("RAPID_STOP");
            send("EXIT");
            stopImeClickLoop();
            stopTapLoop();
            stopCommandRapid();
            FastKeysImeService.stopRapid();
            try { if (sock != null) sock.close(); } catch (Exception ignored) {}
        }
        cleanupViews();
        exec.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
