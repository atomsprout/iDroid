// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Process;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.util.function.Supplier;

/** A second panel, in :watch. Never changes the device selected by the main process. */
public final class WatchActivity extends MainActivity {
    static volatile boolean companion;

    public WatchActivity() {
        companion = true;
    }

    @Override protected void attachBaseContext(Context base) {
        WatchSettings.refresh(base);
        super.attachBaseContext(base);
    }

    @Override protected void onResume() {
        WatchSettings.refresh(this);
        super.onResume();
    }

    public static final class KeepAlive extends BackgroundService {
        public KeepAlive() {
            companion = true;
        }
    }

    static boolean available(Context c) {
        return Device.selected(c) == Device.PHONE && Device.PHONE.installed(c) && Device.WATCH.installed(c);
    }

    // Kernel.class serializes callers in each process. A watch boot must not race
    // a switch to standalone watchOS or removal of either firmware in the other.
    static <T> T locked(Context c, Supplier<T> action) {
        try (RandomAccessFile file = new RandomAccessFile(new File(c.getFilesDir(), "watch.lock"), "rw");
             FileLock ignored = file.getChannel().lock()) {
            return action.get();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot lock companion session", e);
        }
    }

    static void retire(Context c) {
        if (companion) return;
        ActivityManager manager = c.getSystemService(ActivityManager.class);
        java.util.List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
        if (processes == null) return;
        for (ActivityManager.RunningAppProcessInfo p : processes) {
            if (p.uid == Process.myUid() && (c.getPackageName() + ":watch").equals(p.processName))
                Process.killProcess(p.pid);
        }
    }

    private static Button control(MainActivity a, int text, int icon) {
        Button button = new Button(a);
        button.setText(text);
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setTextSize(14);
        float dp = a.getResources().getDisplayMetrics().density;
        int padding = Math.round(14 * dp);
        button.setPadding(padding, 0, padding, 0);
        button.setMinHeight(Math.round(48 * dp));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        button.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
        button.setCompoundDrawablePadding(Math.round(6 * dp));
        GradientDrawable tile = new GradientDrawable();
        tile.setCornerRadius(24 * dp);
        tile.setColor(0xe6292a2e);
        tile.setStroke(Math.max(1, Math.round(dp)), 0x33ffffff);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x36ffffff), tile, null));
        return button;
    }

    static LinearLayout withControls(MainActivity a, FrameLayout watch) {
        // Measure the controls first, even in split screen or with large text.
        // PanelView and WatchCase share exactly the same remaining rectangle.
        LinearLayout parent = new LinearLayout(a);
        parent.setOrientation(LinearLayout.VERTICAL);
        parent.setBackgroundColor(Color.BLACK);
        LinearLayout bar = new LinearLayout(a);
        Button back = control(a, R.string.companion_return, R.drawable.ic_tray_back);
        back.setOnClickListener(v -> {
            a.startActivity(new Intent(a, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            a.finish();
        });
        bar.addView(back, new LinearLayout.LayoutParams(-2, -2, 1));
        Button remote = control(a, R.string.companion_remote, R.drawable.nav_remote);
        remote.setOnClickListener(v -> CompanionRemote.show(a, Device.PHONE));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(-2, -2, 1);
        right.setMarginStart(Math.round(8 * a.getResources().getDisplayMetrics().density));
        bar.addView(remote, right);
        int gap = right.getMarginStart();
        bar.setPadding(gap, gap, gap, gap);
        bar.setOnApplyWindowInsetsListener((view, insets) -> {
            int top = insets.getStableInsetTop();
            if (android.os.Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null)
                top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
            view.setPadding(gap, top + gap, gap, gap);
            return insets;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        parent.addView(bar, lp);
        parent.addView(watch, new LinearLayout.LayoutParams(-1, 0, 1));
        return parent;
    }
}
