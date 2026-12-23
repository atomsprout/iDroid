// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Optional test surface. Both readouts come from the guests, never an Android clock. */
final class CompanionClockDialog {
    private final AlertDialog dialog;
    private final TextView phone, watch, status;
    private final Button change, reset;
    private final ArrayBlockingQueue<Integer> actions = new ArrayBlockingQueue<>(1);
    private final File phoneSocket, watchSocket;
    private final boolean fromWatch;
    private boolean busy;
    private volatile boolean closed;

    static void attach(MainActivity activity, AlertDialog remote) {
        File phone = new File(Device.PHONE.home(activity), CompanionClock.SOCKET);
        File watch = new File(Device.WATCH.home(activity), CompanionClock.SOCKET);
        if (!phone.exists() || !watch.exists()) return;
        Button open = new Button(activity);
        open.setText(R.string.clock_shared);
        open.setOnClickListener(v -> {
            remote.dismiss();
            new CompanionClockDialog(activity, phone, watch);
        });
        remote.setView(open);
    }

    private CompanionClockDialog(MainActivity a, File p, File w) {
        phoneSocket = p;
        watchSocket = w;
        fromWatch = a instanceof WatchActivity;
        LinearLayout column = new LinearLayout(a);
        column.setOrientation(LinearLayout.VERTICAL);
        int gap = Math.round(24 * a.getResources().getDisplayMetrics().density);
        column.setPadding(gap, gap / 2, gap, 0);
        phone = row(column, "iPhone");
        watch = row(column, "Apple Watch");
        status = new TextView(a);
        status.setText(R.string.companion_connecting);
        column.addView(status);
        dialog = new AlertDialog.Builder(a).setTitle(R.string.clock_shared).setView(column)
                .setPositiveButton(R.string.clock_start, null)
                .setNeutralButton(R.string.clock_reset, null)
                .setNegativeButton(android.R.string.cancel, null).show();
        change = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        reset = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
        change.setEnabled(false);
        reset.setEnabled(false);
        reset.setOnClickListener(v -> submit(CompanionClock.RESET));
        Thread worker = new Thread(this::run, "companion-clock");
        dialog.setOnDismissListener(d -> {
            closed = true;
            worker.interrupt();
        });
        worker.start();
    }

    private static TextView row(LinearLayout column, String name) {
        TextView title = new TextView(column.getContext());
        title.setText(name);
        column.addView(title);
        TextView time = new TextView(column.getContext());
        time.setTextSize(32);
        time.setTypeface(Typeface.MONOSPACE);
        time.setText("--:--.-");
        column.addView(time);
        return time;
    }

    private void submit(int action) {
        if (busy || closed) return;
        busy = true;
        reset.setEnabled(false);
        change.setEnabled(false);
        actions.offer(action);
    }

    private void run() {
        try (CompanionClock clock = new CompanionClock(phoneSocket, watchSocket)) {
            int action = 0;
            while (!closed) {
                CompanionClock.State[] states = clock.step(fromWatch, action);
                boolean reply = action != 0;
                status.post(() -> render(states, reply));
                Integer next = actions.poll(states[0].running != 0 ? 100 : 500, TimeUnit.MILLISECONDS);
                action = next == null ? 0 : next;
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            android.util.Log.w("iDroid", "Shared stopwatch disconnected", e);
            status.post(() -> {
                if (closed) return;
                change.setEnabled(false);
                reset.setEnabled(false);
                status.setText(R.string.clock_lost);
            });
        }
    }

    private static String format(long ms) {
        return String.format(Locale.ROOT, "%02d:%02d.%d", ms / 60000, ms / 1000 % 60, ms / 100 % 10);
    }

    private void render(CompanionClock.State[] s, boolean reply) {
        if (closed || (busy && !reply)) return;
        busy = false;
        phone.setText(format(s[0].elapsed()));
        watch.setText(format(s[1].elapsed()));
        boolean running = s[0].running != 0;
        status.setText(status.getContext().getString(R.string.clock_sync,
                fromWatch ? "Apple Watch" : "iPhone", s[0].revision));
        change.setText(running ? R.string.clock_pause : R.string.clock_start);
        change.setOnClickListener(v -> submit(running ? CompanionClock.PAUSE : CompanionClock.START));
        change.setEnabled(true);
        reset.setEnabled(!running && s[0].base != 0);
    }
}
