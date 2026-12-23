// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import java.io.IOException;

/** Compare native model snapshots, never Android display times. */
final class StopwatchPair {
    static final class Sample {
        final long epoch, state;
        final double value;
        final double[] laps;

        Sample(long epoch, long state, double value, double... laps) {
            this.epoch = epoch;
            this.state = state;
            this.value = value;
            this.laps = laps;
        }

        boolean same(Sample s) {
            if (state != s.state || Math.abs(value - s.value) > 0.001 || laps.length != s.laps.length) return false;
            for (int i = 0; i < laps.length; i++)
                if (Math.abs(laps[i] - s.laps[i]) > 0.001) return false;
            return true;
        }
    }

    private final Sample[] last = new Sample[2];
    private Sample latest;

    // One reader per side. If the watch is suspended, keep only the latest
    // phone state. A local edit on a lagging side is a conflict, never a retry.
    synchronized Sample observe(int side, Sample now) throws IOException {
        Sample prior = last[side];
        if (prior != null && prior.epoch != now.epoch) throw new IOException("New stopwatch process");
        last[side] = now;
        if (latest == null) {
            Sample peer = last[1 - side];
            if (peer != null && peer.same(now)) latest = now;
        } else if (!now.same(prior)) {
            if (!prior.same(latest)) throw new IOException("Both stopwatches changed");
            latest = now;
        }
        return latest != null && !latest.same(now) ? latest : null;
    }

    synchronized void confirm(int side, Sample requested, Sample actual) throws IOException {
        if (last[side].epoch != actual.epoch || !requested.same(actual))
            throw new IOException("Stopwatch did not accept snapshot");
        last[side] = actual;
    }
}
