package com.example.fastkeys;

import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

public class FastKeysImeService extends InputMethodService {
    public static volatile FastKeysImeService instance;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable rapidRun = null;

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public View onCreateInputView() {
        // 极简占位，不弹出大键盘，不抢悬浮窗触摸
        FrameLayout v = new FrameLayout(this);
        v.setLayoutParams(new FrameLayout.LayoutParams(1, 1));
        return v;
    }

    @Override
    public void onDestroy() {
        stopRapid();
        if (instance == this) instance = null;
        super.onDestroy();
    }

    public static boolean isReady() {
        return instance != null;
    }

    public static void sendKey(int keyCode) {
        FastKeysImeService s = instance;
        if (s == null || keyCode <= 0) return;
        s.dispatchKey(keyCode);
    }

    private void dispatchKey(int keyCode) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        long now = SystemClock.uptimeMillis();
        ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
    }

    public static void sendCombo(int[] codes) {
        FastKeysImeService s = instance;
        if (s == null || codes == null || codes.length == 0) return;
        InputConnection ic = s.getCurrentInputConnection();
        if (ic == null) return;
        long now = SystemClock.uptimeMillis();
        for (int code : codes) {
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0));
        }
        for (int i = codes.length - 1; i >= 0; i--) {
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, codes[i], 0));
        }
    }

    public static void sendSeq(int[] codes, int gapMs) {
        FastKeysImeService s = instance;
        if (s == null || codes == null || codes.length == 0) return;
        Handler h = new Handler(Looper.getMainLooper());
        int gap = Math.max(10, gapMs);
        for (int i = 0; i < codes.length; i++) {
            final int code = codes[i];
            h.postDelayed(() -> s.dispatchKey(code), i * gap);
        }
    }

    public static void startRapid(int keyCode, int intervalMs) {
        FastKeysImeService s = instance;
        if (s == null || keyCode <= 0) return;
        s.stopRapid();
        int ms = Math.max(5, intervalMs);
        s.rapidRun = new Runnable() {
            @Override
            public void run() {
                if (s.rapidRun != this) return;
                s.dispatchKey(keyCode);
                s.handler.postDelayed(this, ms);
            }
        };
        s.handler.post(s.rapidRun);
    }

    public static void stopRapid() {
        FastKeysImeService s = instance;
        if (s == null) return;
        if (s.rapidRun != null) {
            s.handler.removeCallbacks(s.rapidRun);
            s.rapidRun = null;
        }
    }
}
