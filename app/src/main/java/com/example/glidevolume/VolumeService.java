package com.example.glidevolume;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.graphics.*;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;

public class VolumeService extends AccessibilityService {
    private static final float SCALE = 1.0f; // bar size: smaller number = smaller bar
    private static final float EDGE_GAP_DP = 5.2f; // distance from screen edge
    private static final float MOVE_UP_DP = 15.6f; // bigger = higher

    // Shape, in video pixels
    private static final float BAR_WIDTH = 8.5f, BAR_HEIGHT = 159;
    private static final float STRETCH = 18, THIN = 2.25f;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private WindowManager windows;
    private Bar bar;
    private int direction;
    private long pressedAt;

    private final Runnable hide = () -> {
        if (bar != null) {
            bar.animate().alpha(0f).setDuration(200).withEndAction(this::removeBar);
        }
    };

    private final Runnable release = () -> {
        if (bar != null) {
            bar.pull = 0;
            bar.invalidate();
        }
    };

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
            boolean up = key == KeyEvent.KEYCODE_VOLUME_UP;
            direction = up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
            if (e.getRepeatCount() == 0) pressedAt = SystemClock.uptimeMillis();
            handler.removeCallbacks(release);
            step();
            bar.pull = up ? -1 : 1;
            handler.postDelayed(repeat, 400);
        } else {
            long held = SystemClock.uptimeMillis() - pressedAt;
            handler.postDelayed(release, Math.max(0, 150 - held));
        }
        return true;
    }

    private int stream() {
        int mode = audio.getMode();
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
                ? AudioManager.STREAM_VOICE_CALL : AudioManager.STREAM_MUSIC;
    }

    private float level() {
        return audio.getStreamVolume(stream())
                / (float) audio.getStreamMaxVolume(stream());
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private float px(float videoPixels) {
        return dp(videoPixels * SCALE);
    }

    private void step() {
        showBar();
        try {
            audio.adjustStreamVolume(stream(), direction, 0);
        } catch (SecurityException ignored) { }
        bar.target = level();
        bar.invalidate();
        scheduleHide();
    }

    private void showBar() {
        if (bar != null) {
            bar.animate().cancel();
            bar.setAlpha(1f);
            return;
        }
        bar = new Bar(this);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                (int) dp(40),
                (int) px(BAR_HEIGHT + 2 * STRETCH),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        p.y = -(int) dp(MOVE_UP_DP);
        windows.addView(bar, p);
        bar.setAlpha(0f);
        bar.animate().alpha(1f).setDuration(120);
    }

    private void scheduleHide() {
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
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path track = new Path();
        float target = level();
        float pull; // -1 up, 0 rest, 1 down
        private float shown = target, stretch;
        private float startY, lastY, startLevel;
        private long lastFrame;

        Bar(Context c) {
            super(c);
            fill.setColor(0xFFFDFAF8);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            long now = SystemClock.uptimeMillis();
            float dt = lastFrame == 0 ? 16 : Math.min(32, now - lastFrame);
            lastFrame = now;
            shown += (target - shown) * (1 - (float) Math.exp(-dt / 55));
            stretch += (pull - stretch) * (1 - (float) Math.exp(-dt / 45));

            float amount = Math.abs(stretch);
            float w = px(BAR_WIDTH - THIN * amount);
            float center = getWidth() - dp(EDGE_GAP_DP) - 1 - px(BAR_WIDTH) / 2;
            float left = center - w / 2, right = center + w / 2;

            float top = px(STRETCH);
            float bottom = top + px(BAR_HEIGHT);
            if (stretch < 0) {
                top -= px(STRETCH) * amount;
            } else {
                top += px(2) * amount;
                bottom += px(STRETCH) * amount;
            }

            track.reset();
            track.addRoundRect(left, top, right, bottom, w * 0.4f, w * 0.4f,
                    Path.Direction.CW);
            canvas.save();
            canvas.clipPath(track);
            canvas.drawColor(0x36000000);
            if (shown > 0.001f) {
                canvas.drawRoundRect(left, bottom - (bottom - top) * shown,
                        right, bottom + w, w * 0.2f, w * 0.2f, fill);
            }
            canvas.restore();

            if (Math.abs(target - shown) > 0.001f || Math.abs(pull - stretch) > 0.01f) {
                postInvalidateOnAnimation();
            } else {
                lastFrame = 0;
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            float y = e.getRawY();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    handler.removeCallbacks(hide);
                    handler.removeCallbacks(release);
                    showBar();
                    startY = lastY = y;
                    startLevel = shown;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(y - lastY) > px(2)) {
                        pull = y > lastY ? 1 : -1;
                        lastY = y;
                    }
                    target = Math.max(0, Math.min(1,
                            startLevel + (startY - y) / px(BAR_HEIGHT)));
                    try {
                        audio.setStreamVolume(stream(), Math.round(
                                target * audio.getStreamMaxVolume(stream())), 0);
                    } catch (SecurityException ignored) { }
                    invalidate();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    pull = 0;
                    invalidate();
                    scheduleHide();
                    break;
            }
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
