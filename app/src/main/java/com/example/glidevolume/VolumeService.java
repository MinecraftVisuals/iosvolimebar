package com.example.glidevolume;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.*;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;

public class VolumeService extends AccessibilityService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private WindowManager windows;
    private Bar bar;
    private int direction;

    private final Runnable hide = this::removeBar;
    private final Runnable repeat = new Runnable() {
        @Override public void run() {
            step();
            handler.postDelayed(this, 80);
        }
    };

    @Override
    protected void onServiceConnected() {
        audio = (AudioManager) getSystemService(AUDIO_SERVICE);
        windows = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int key = e.getKeyCode();
        if (key != KeyEvent.KEYCODE_VOLUME_UP && key != KeyEvent.KEYCODE_VOLUME_DOWN)
            return false;
        handler.removeCallbacks(repeat);
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            direction = key == KeyEvent.KEYCODE_VOLUME_UP
                    ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
            step();
            handler.postDelayed(repeat, 400);
        }
        return true;
    }

    private int stream() {
        int mode = audio.getMode();
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
                ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC;
    }

    private void step() {
        audio.adjustStreamVolume(stream(), direction, 0);
        showBar();
    }

    private void showBar() {
        if (bar == null) {
            bar = new Bar(this);
            float d = getResources().getDisplayMetrics().density;
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                    (int) (52 * d), (int) (180 * d),
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                    PixelFormat.TRANSLUCENT);
            p.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
            p.x = (int) (14 * d);
            windows.addView(bar, p);
            bar.setAlpha(0f);
            bar.setTranslationX(-30 * d);
            bar.animate().alpha(1f).translationX(0).setDuration(180);
        }
        bar.invalidate();
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, 2000);
    }

    private void removeBar() {
        if (bar != null) {
            windows.removeView(bar);
            bar = null;
        }
    }

    private class Bar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape = new Path();

        Bar(Context c) { super(c); }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight();
            float level = audio.getStreamVolume(stream())
                    / (float) audio.getStreamMaxVolume(stream());
            shape.reset();
            shape.addRoundRect(0, 0, w, h, w / 2.4f, w / 2.4f, Path.Direction.CW);
            canvas.clipPath(shape);
            canvas.drawColor(0xCC222226);
            paint.setColor(0xFFF2F2F7);
            canvas.drawRect(0, h * (1 - level), w, h, paint);
            paint.setColor(level > 0.15f ? 0xFF222226 : 0xFFF2F2F7);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(w / 4);
            canvas.drawText(Math.round(level * 100) + "%", w / 2, h - w / 3, paint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float level = Math.max(0, Math.min(1, 1 - e.getY() / getHeight()));
            try {
                audio.setStreamVolume(stream(),
                        Math.round(level * audio.getStreamMaxVolume(stream())), 0);
            } catch (SecurityException ignored) { }
            showBar();
            return true;
        }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    @Override
    public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        removeBar();
        super.onDestroy();
    }
}
