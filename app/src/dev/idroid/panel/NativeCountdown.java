// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import android.content.Context;
import dev.idroid.panel.CountdownPair.Reading;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Observe native timer managers only while both clock endpoints exist. */
final class NativeCountdown implements Runnable {
    private static final String PATH = "root/private/var/tmp/idroid-countdown.sock";
    private static final long MAGIC = 0x31524454;
    private final File phone, watch;
    private volatile boolean stopped;
    private volatile HostSocket phoneLink, watchLink;

    NativeCountdown(Context c) {
        phone = new File(Device.PHONE.home(c), PATH);
        watch = new File(Device.WATCH.home(c), PATH);
    }

    void stop() {
        stopped = true;
        close(phoneLink);
        close(watchLink);
    }

    private static void close(HostSocket s) {
        if (s != null) try { s.close(); } catch (IOException ignored) { }
    }

    private static double now() {
        return System.currentTimeMillis() / 1000.0 - 978307200;
    }

    private static Reading exchange(HostSocket socket, Reading before, Reading desired) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(80).order(ByteOrder.LITTLE_ENDIAN);
        b.putLong(MAGIC);
        if (before != null) {
            b.putLong(before.state).putLong(before.hi).putLong(before.lo)
                    .putDouble(before.value).putDouble(before.duration)
                    .putLong(desired.state == CountdownPair.EMPTY ? CountdownPair.STOP : desired.state)
                    .putDouble(desired.value).putDouble(desired.duration).putDouble(now() + 1);
        }
        socket.getOutputStream().write(b.array());
        new DataInputStream(socket.getInputStream()).readFully(b.array());
        b.rewind();
        if (b.getLong() != MAGIC) throw new IOException("Unexpected countdown reply");
        return new Reading(b.getLong(), b.getLong(), b.getLong(), b.getDouble(), b.getDouble());
    }

    private void link() throws IOException, InterruptedException {
        try (HostSocket p = HostSocket.connect(phone); HostSocket w = HostSocket.connect(watch)) {
            phoneLink = p;
            watchLink = w;
            p.setSoTimeout(3000);
            w.setSoTimeout(3000);
            CountdownPair pair = new CountdownPair();
            while (!stopped) {
                long t = android.os.SystemClock.elapsedRealtime();
                Reading a = exchange(p, null, null), b = exchange(w, null, null);
                if (android.os.SystemClock.elapsedRealtime() - t > 1000) {
                    android.util.Log.d("iDroid", "Slow countdown read");
                    return;
                }
                int target = pair.target(a, b, now());
                if (target >= 0 && !stopped) {
                    Reading source = target == 0 ? b : a, before = target == 0 ? a : b;
                    Reading reply = exchange(target == 0 ? p : w, before, source);
                    boolean accepted = pair.confirm(source, before, reply, target);
                    android.util.Log.i("iDroid", "Native countdown " + (accepted ? "confirmed" : "unconfirmed")
                            + " by " + (target == 0 ? "phone" : "watch") + " state=" + reply.state);
                }
                Thread.sleep(500);
            }
        } finally {
            phoneLink = watchLink = null;
        }
    }

    @Override public void run() {
        try {
            while (!stopped) {
                if (phone.exists() && watch.exists()) {
                    try { link(); } catch (IOException | RuntimeException ignored) {
                        // The app may have exited, leaving its socket behind.
                    }
                }
                Thread.sleep(1000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
