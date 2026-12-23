// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.ThreadLocalRandom;

/** Foreground transport for the opt-in test pair in tests/companion. No Android timer state. */
final class CompanionClock implements AutoCloseable {
    static final int START = 1, PAUSE = 2, RESET = 3;
    private static final int READ = 1, PROPOSE = 2, COMMIT = 3, REPLICATE = 4, SNAPSHOT = 5;
    private static final long MAGIC = 0x314b434f4c43L;
    static final String SOCKET = "root/private/var/tmp/idroid-clock.sock";

    static final class State {
        long midpoint, roundTrip;
        long op, phone, watch, revision, running, base, anchor, sample, request, action;
        long elapsed() { return base + (running == 0 ? 0 : sample - anchor); }
        boolean same(State b) {
            return phone == b.phone && watch == b.watch && revision == b.revision &&
                    running == b.running && (running != 0 || base == b.base) && request == b.request && action == b.action;
        }
    }

    private final HostSocket phone, watch;
    private State current;

    CompanionClock(File phoneFile, File watchFile) throws IOException {
        phone = HostSocket.connect(phoneFile);
        try {
            watch = HostSocket.connect(watchFile);
        } catch (IOException | RuntimeException e) {
            phone.close();
            throw e;
        }
        phone.setSoTimeout(1200);
        watch.setSoTimeout(1200);
    }

    private static State exchange(HostSocket socket, int op, State s, long request, int action) throws IOException {
        ByteBuffer buf = ByteBuffer.allocate(88).order(ByteOrder.LITTLE_ENDIAN);
        buf.putLong(MAGIC).putLong(op).putLong(s.phone).putLong(s.watch).putLong(s.revision)
                .putLong(s.running).putLong(s.base).putLong(s.anchor).putLong(s.sample)
                .putLong(request).putLong(action);
        long before = android.os.SystemClock.elapsedRealtime();
        socket.getOutputStream().write(buf.array());
        new DataInputStream(socket.getInputStream()).readFully(buf.array());
        buf.rewind();
        if (buf.getLong() != MAGIC) throw new IOException("Unknown clock protocol");
        State r = new State();
        r.roundTrip = android.os.SystemClock.elapsedRealtime() - before;
        r.midpoint = before + r.roundTrip / 2;
        r.op = buf.getLong();
        r.phone = buf.getLong();
        r.watch = buf.getLong();
        r.revision = buf.getLong();
        r.running = buf.getLong();
        r.base = buf.getLong();
        r.anchor = buf.getLong();
        r.sample = buf.getLong();
        r.request = buf.getLong();
        r.action = buf.getLong();
        if (r.op != (op == PROPOSE ? COMMIT : SNAPSHOT) || r.running < 0 || r.running > 1 ||
                r.base < 0 || r.anchor < 0 || r.sample < r.anchor || r.elapsed() < 0)
            throw new IOException("Clock conflict or invalid response");
        return r;
    }

    // One writer. The watch produces a proposal, the phone commits it, then
    // the watch installs the resulting snapshot and reports its own sample.
    State[] step(boolean fromWatch, int action) throws IOException {
        State w = exchange(watch, READ, new State(), 0, 0);
        State p;
        if (action == 0) {
            p = exchange(phone, READ, w, 0, 0);
        } else {
            if (current == null || !current.same(w)) throw new IOException("Stale clock");
            long id = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
            State proposal = fromWatch ? exchange(watch, PROPOSE, current, id, action) : current;
            if (fromWatch && (proposal.request != id || proposal.action != action ||
                    proposal.revision != current.revision || proposal.watch != w.watch ||
                    proposal.phone != w.phone)) throw new IOException("Invalid proposal");
            p = exchange(phone, COMMIT, proposal, id, action);
            if (p.request != id || p.action != action || p.revision != current.revision + 1)
                throw new IOException("Commit not confirmed");
        }
        if (p.phone == 0 || w.watch == 0 || p.watch != w.watch || (current != null &&
                (p.phone != current.phone || p.watch != current.watch || p.revision < current.revision)))
            throw new IOException("Clock session changed");
        if (current == null || !p.same(w)) {
            // Guest epochs start at different boots. Rebase elapsed time at
            // the phone sample onto the watch clock, using the two host RTT
            // midpoints. Never subtract timestamps from different guests.
            State copy = new State();
            copy.phone = p.phone;
            copy.watch = p.watch;
            copy.revision = p.revision;
            copy.running = p.running;
            copy.base = p.elapsed();
            copy.anchor = p.running == 0 ? 0 : w.sample + (p.midpoint - w.midpoint);
            w = exchange(watch, REPLICATE, copy, p.request, (int) p.action);
        }
        long skew = w.elapsed() - p.elapsed() - (p.running == 0 ? 0 : w.midpoint - p.midpoint);
        if (action != 0) android.util.Log.i("iDroid", "Clock source=" + (fromWatch ? "watch" : "phone")
                + " revision=" + p.revision + " phoneMs=" + p.elapsed() + " watchMs=" + w.elapsed()
                + " skewMs=" + skew + " phoneRttMs=" + p.roundTrip + " watchRttMs=" + w.roundTrip);
        if (!p.same(w) || skew < -100 || skew > 100)
            throw new IOException("Watch did not confirm phone state");
        current = p;
        return new State[]{p, w};
    }

    @Override public void close() throws IOException {
        try { phone.close(); } finally { watch.close(); }
    }
}
