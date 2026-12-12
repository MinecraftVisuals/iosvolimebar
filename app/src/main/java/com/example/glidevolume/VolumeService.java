package com.example.glidevolume;

import android.accessibilityservice.AccessibilityService;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.DecelerateInterpolator;

public class VolumeService extends AccessibilityService {
    // Proportions measured from the video. Change SCALE to resize everything.
    private static final float SCALE = 1.3f;
    private static final float BAR_WIDTH = 9, BAR_HEIGHT = 175, EDGE_GAP = 4;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioManager audio;
    private WindowManager windows;
    private Bar bar;
    private int direction;

    private final Runnable hide = () -> {
        if (bar != null) {
            bar.animate().alpha(0f).translationX(px(13))
                    .setDuration(250).withEndAction(this::removeBar);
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

    private float level() {
        return audio.getStreamVolume(stream())
                / (float) audio.getStreamMaxVolume(stream());
    }

    private float px(float videoPixels) {
        return videoPixels * SCALE * getResources().getDisplayMetrics().density;
    }

    private void step() {
        showBar(); // shows the old level first, so the change animates
        try {
            audio.adjustStreamVolume(stream(), direction, 0);
        } catch (SecurityException ignored) { }
        bar.glideTo(level());
        scheduleHide();
    }

    private void showBar() {
        if (bar != null) {
            bar.animate().cancel();
            bar.setAlpha(1f);
            bar.setTranslationX(0);
            return;
        }
        bar = new Bar(this);
        float d = getResources().getDisplayMetrics().density;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                (int) (40 * d), // wider than the bar so it's easy to touch
                (int) px(BAR_HEIGHT),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        windows.addView(bar, p);
        bar.setAlpha(0f);
        bar.setTranslationX(px(13));
        bar.animate().alpha(1f).translationX(0).setDuration(180);
    }

    private void scheduleHide() {
        handler.removeCallbacks(hide);
        handler.postDelayed(hide, 2000);
    }

    private void removeBar() {
        if (bar != null) {
            bar.stopGlide();
            windows.removeView(bar);
            bar = null;
        }
    }

    private class Bar extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path track = new Path();
        private ValueAnimator glide;
        private float shown = level();
        private float startY, startLevel;

        Bar(Context c) {
            super(c);
            fill.setColor(0xFFFDFAF8);
        }

        void glideTo(float target) {
            stopGlide();
            glide = ValueAnimator.ofFloat(shown, target);
            glide.setDuration(180);
            glide.setInterpolator(new DecelerateInterpolator());
            glide.addUpdateListener(a -> {
                shown = (float) a.getAnimatedValue();
                invalidate();
            });
            glide.start();
        }

        void stopGlide() {
            if (glide != null) glide.cancel();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = px(BAR_WIDTH), h = getHeight();
            float right = getWidth() - px(EDGE_GAP), left = right - w;

            track.reset();
            track.addRoundRect(left, 0, right, h, w * 0.4f, w * 0.4f, Path.Direction.CW);
            canvas.clipPath(track);
            canvas.drawColor(0x36000000);

            if (shown > 0) {
                canvas.drawRoundRect(left, h * (1 - shown), right, h + w,
                        w * 0.2f, w * 0.2f, fill);
            }
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    handler.removeCallbacks(hide);
                    showBar();
                    stopGlide();
                    startY = e.getRawY();
                    startLevel = shown;
                    break;
                case MotionEvent.ACTION_MOVE:
                    shown = Math.max(0, Math.min(1,
                            startLevel + (startY - e.getRawY()) / getHeight()));
                    try {
                        audio.setStreamVolume(stream(), Math.round(
                                shown * audio.getStreamMaxVolume(stream())), 0);
                    } catch (SecurityException ignored) { }
                    invalidate();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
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
