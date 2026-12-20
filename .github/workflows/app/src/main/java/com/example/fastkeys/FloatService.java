package com.example.fastkeys;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.OutputStream;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FloatService extends Service {
    WindowManager wm;
    LinearLayout panel;
    LinearLayout body;
    WindowManager.LayoutParams lp;
    SharedPreferences sp;
    Socket sock;
    OutputStream out;
    ExecutorService exec = Executors.newSingleThreadExecutor();
    boolean stopped = false;

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        sp = getSharedPreferences("cfg", MODE_PRIVATE);
        startForeground(1, buildNotif());
    }

    Notification buildNotif() {
        String ch = "fastkeys";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(
                    ch, "FastKeys", NotificationManager.IMPORTANCE_LOW));
        }

        Intent stop = new Intent(this, FloatService.class);
        stop.setAction("STOP_ALL");
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getService(this, 0, stop, flags);

        Notification.Builder b = new Notification.Builder(this, ch)
                .setContentTitle("FastKeys 运行中（安全虚拟键盘）")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .addAction(new Notification.Action.Builder(
                        null, "停止并退出", pi).build());

        return b.build();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "STOP_ALL".equals(intent.getAction())) {
            stopEverything();
            return START_NOT_STICKY;
        }
        if (panel != null) {
            wm.removeView(panel);
            panel = null;
        }
        buildPanel();
        return START_STICKY;
    }

    void stopEverything() {
        if (stopped) return;
        stopped = true;
        send("EXIT");
        try { if (sock != null) sock.close(); } catch (Exception ignored) {}
        try {
            Runtime.getRuntime().exec(new String[]{
                    "su", "-c", "pkill -f /data/local/tmp/fastkeys/tapd"
            });
        } catch (Exception ignored) {}
        stopSelf();
    }

    void buildPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xCC1A1A1A);
        bg.setCornerRadius(dp(10));
        panel.setBackground(bg);
        panel.setPadding(dp(6), dp(4), dp(6), dp(6));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);

        TextView bar = new TextView(this);
        bar.setText("≡ 拖动 / 折叠");
        bar.setTextColor(Color.WHITE);
        bar.setTextSize(11);
        bar.setGravity(Gravity.CENTER);
        bar.setPadding(dp(10), dp(6), dp(10), dp(6));

        TextView close = new TextView(this);
        close.setText(" × ");
        close.setTextColor(Color.parseColor("#FF6666"));
        close.setTextSize(14);
        close.setPadding(dp(10), dp(4), dp(10), dp(6));
        close.setOnClickListener(v -> stopEverything());

        header.addView(bar);
        header.addView(close);
        panel.addView(header);

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        panel.addView(body);

        int cols = Math.max(1, sp.getInt("cols", 2));
        String[] lines = sp.getString("btns", "Q|Q|0\nE|E|0\nW|W|1\n跳|SPACE|0").split("\n");

        LinearLayout row = null;
        int count = 0;
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            String[] q = line.split("\\|", -1);
            String label = q.length > 0 ? q[0] : "?";
            String expr = q.length > 1 ? q[1] : "";
            boolean hold = q.length > 2 && q[2].equals("1");

            if (count % cols == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                body.addView(row);
            }

            Button b = new Button(this);
            b.setText(label);
            b.setTextColor(Color.WHITE);
            b.setTextSize(14);
            b.setAllCaps(false);
            b.setPadding(dp(10), dp(4), dp(10), dp(4));

            GradientDrawable bgb = new GradientDrawable();
            bgb.setColor(0xFF333333);
            bgb.setCornerRadius(dp(6));
            b.setBackground(bgb);

            b.setOnTouchListener((v, e) -> {
                int kc = keyCode(expr);
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    v.setPressed(true);
                    if (hold) {
                        if (kc > 0) send("DOWN " + kc);
                    } else {
                        trigger(expr);
                    }
                    return true;
                } else if (e.getAction() == MotionEvent.ACTION_UP ||
                        e.getAction() == MotionEvent.ACTION_CANCEL) {
                    v.setPressed(false);
                    if (hold && kc > 0) send("UP " + kc);
                    return true;
                }
                return false;
            });

            row.addView(b);
            count++;
        }

        int type = (Build.VERSION.SDK_INT >= 26)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);

        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = sp.getInt("pos_x", 80);
        lp.y = sp.getInt("pos_y", 300);

        bar.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startX, startY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startX = lp.x;
                        startY = lp.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int nx = startX + (int) (e.getRawX() - downRawX);
                        int ny = startY + (int) (e.getRawY() - downRawY);
                        if (Math.abs(nx - startX) > 4 || Math.abs(ny - startY) > 4) moved = true;
                        if (moved) {
                            lp.x = nx;
                            lp.y = ny;
                            wm.updateViewLayout(panel, lp);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved) {
                            sp.edit().putInt("pos_x", lp.x).putInt("pos_y", lp.y).apply();
                        } else {
                            boolean show = body.getVisibility() != View.VISIBLE;
                            body.setVisibility(show ? View.VISIBLE : View.GONE);
                            bar.setText(show ? "≡ 拖动 / 折叠" : "≡ 展开");
                        }
                        return true;
                }
                return false;
            }
        });

        wm.addView(panel, lp);
    }

    void trigger(String expr) {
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
                int[] m = {
                        30, 48, 46, 32, 18, 33, 34, 35, 23, 36, 37, 38, 50, 49,
                        24, 25, 16, 19, 31, 20, 22, 47, 17, 45, 21, 44
                };
                return m[c - 'A'];
            }
            if (c >= '1' && c <= '9') return 2 + (c - '1');
            if (c == '0') return 11;
            if (c == '-') return 12;
            if (c == '=') return 13;
            if (c == ',') return 51;
            if (c == '.') return 52;
            if (c == '/') return 53;
        }
        return -1;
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
                sock = null;
                out = null;
            }
        });
    }

    int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onDestroy() {
        if (!stopped) {
            stopped = true;
            send("EXIT");
            try { if (sock != null) sock.close(); } catch (Exception ignored) {}
        }
        if (panel != null) {
            try { wm.removeView(panel); } catch (Exception ignored) {}
        }
        exec.shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
