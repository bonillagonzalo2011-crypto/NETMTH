package com.netmth.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.Toast;

public class OverlayService extends Service {

    public static volatile boolean running = false;

    private static final int NONE = 0;
    private static final int HOLD = 1;
    private static final int DRAG = 2;
    private static final int FOLLOW = 3;
    private static final int RETURN = 4;

    private WindowManager wm;
    private FrameLayout ball;
    private WindowManager.LayoutParams lp;
    private final Handler h = new Handler(Looper.getMainLooper());

    private int size, screenW, screenH, slop;
    private boolean locked = false;
    private int mode = NONE;
    private float offX, offY, downX, downY, fingerY;
    private int homeY;
    private long downTime, lastFrame;
    private boolean tfActive, tfMoved;
    private long tfStart;
    private float tfX, tfY;

    public static boolean canDraw(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private int clamp(int v, int lo, int hi) {
        if (hi < lo) {
            hi = lo;
        }
        return Math.max(lo, Math.min(hi, v));
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, buildNotif());
        if (!canDraw(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ball == null) {
            addBall();
        }
        running = true;
        return START_STICKY;
    }

    private Notification buildNotif() {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel("netmth", "NET MTH",
                    NotificationManager.IMPORTANCE_LOW);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(ch);
            b = new Notification.Builder(this, "netmth");
        } else {
            b = new Notification.Builder(this);
        }
        int pf = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), pf);
        b.setContentTitle("NET MTH")
                .setContentText("Bola activa")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .setOngoing(true);
        return b.build();
    }

    private void refreshScreen() {
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
    }

    private void addBall() {
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        refreshScreen();
        size = dp(100);
        slop = dp(8);

        ball = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.argb(89, 37, 99, 235));
        bg.setStroke(dp(6), Color.argb(242, 37, 99, 235));
        ball.setBackground(bg);

        View dot = new View(this);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(Color.rgb(37, 99, 235));
        dot.setBackground(dg);
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER);
        ball.addView(dot, dl);

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(size, size, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = (screenW - size) / 2;
        lp.y = (screenH - size) / 2;

        ball.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                return handleTouch(e);
            }
        });
        wm.addView(ball, lp);
    }

    private void upd() {
        try {
            if (ball != null) {
                wm.updateViewLayout(ball, lp);
            }
        } catch (Exception e) {
            // sin accion
        }
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (ball == null) {
                return;
            }
            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.05f, (now - lastFrame) / 1000f);
            lastFrame = now;
            if (mode == HOLD) {
                if (!tfActive && now - downTime >= 350) {
                    lp.y = Math.max(0, lp.y - Math.round(dp(60) * dt));
                    upd();
                }
                h.postDelayed(this, 16);
            } else if (mode == FOLLOW) {
                float target = Math.max(0f, Math.min((float) homeY, fingerY - size / 2f));
                lp.y = Math.round(lp.y + (target - lp.y) * 0.5f);
                upd();
                h.postDelayed(this, 16);
            } else if (mode == RETURN) {
                lp.y = Math.round(lp.y + (homeY - lp.y) * 0.25f);
                if (Math.abs(homeY - lp.y) <= 2) {
                    lp.y = homeY;
                    mode = NONE;
                    upd();
                } else {
                    upd();
                    h.postDelayed(this, 16);
                }
            }
        }
    };

    private boolean handleTouch(MotionEvent e) {
        long now = SystemClock.uptimeMillis();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                h.removeCallbacks(tick);
                refreshScreen();
                downX = e.getRawX();
                downY = e.getRawY();
                offX = downX - lp.x;
                offY = downY - lp.y;
                tfActive = false;
                tfMoved = false;
                downTime = now;
                lastFrame = now;
                if (locked) {
                    if (mode != RETURN) {
                        homeY = lp.y;
                    }
                    fingerY = downY;
                    mode = FOLLOW;
                } else {
                    mode = HOLD;
                }
                h.post(tick);
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (e.getPointerCount() >= 3 && !tfActive) {
                    tfActive = true;
                    tfMoved = false;
                    tfStart = now;
                    tfX = e.getRawX();
                    tfY = e.getRawY();
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (tfActive) {
                    if (Math.hypot(e.getRawX() - tfX, e.getRawY() - tfY) > dp(25)) {
                        tfMoved = true;
                    }
                    return true;
                }
                if (mode == HOLD && Math.hypot(e.getRawX() - downX, e.getRawY() - downY) > slop) {
                    mode = DRAG;
                    offX = e.getRawX() - lp.x;
                    offY = e.getRawY() - lp.y;
                }
                if (mode == DRAG) {
                    lp.x = clamp(Math.round(e.getRawX() - offX), 0, screenW - size);
                    lp.y = clamp(Math.round(e.getRawY() - offY), 0, screenH - size);
                    upd();
                } else if (mode == FOLLOW) {
                    fingerY = e.getRawY();
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean toggle = tfActive && !tfMoved && (now - tfStart) < 600
                        && e.getActionMasked() == MotionEvent.ACTION_UP;
                tfActive = false;
                if (toggle) {
                    locked = !locked;
                    if (locked) {
                        homeY = lp.y;
                    }
                    Toast.makeText(this, locked ? "Bola fija" : "Bola libre", Toast.LENGTH_SHORT).show();
                }
                h.removeCallbacks(tick);
                if (mode == FOLLOW) {
                    mode = RETURN;
                    lastFrame = now;
                    h.post(tick);
                } else {
                    mode = NONE;
                }
                return true;

            default:
                return true;
        }
    }

    @Override
    public void onDestroy() {
        h.removeCallbacksAndMessages(null);
        if (ball != null) {
            try {
                wm.removeView(ball);
            } catch (Exception e) {
                // sin accion
            }
            ball = null;
        }
        running = false;
        stopForeground(true);
        super.onDestroy();
    }
}
