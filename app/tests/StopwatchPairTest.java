// SPDX-License-Identifier: GPL-3.0-or-later
package dev.idroid.panel;

import dev.idroid.panel.StopwatchPair.Sample;
import java.io.IOException;

public class StopwatchPairTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    public static void main(String[] args) throws IOException {
        Sample idle = new Sample(1, 0, 0), watch = new Sample(2, 0, 0);
        Sample started = new Sample(1, 2, 12345), paused = new Sample(1, 1, 2.75);
        StopwatchPair pair = new StopwatchPair();
        check(pair.observe(0, started) == null);
        check(pair.observe(1, watch) == null); // preserve preexisting state
        check(pair.observe(0, idle) == null);
        check(pair.observe(0, started) == null);
        check(pair.observe(0, paused) == null); // watch suspended
        check(pair.observe(1, watch) == paused);
        Sample peer = new Sample(2, 1, 2.750001);
        pair.confirm(1, paused, peer);
        check(pair.observe(1, peer) == null);
        check(pair.observe(1, watch) == null);
        check(pair.observe(0, paused) == watch);
        pair.confirm(0, watch, idle);
        check(pair.observe(0, idle) == null);
        check(pair.observe(0, started) == null);
        try {
            pair.observe(1, new Sample(2, 2, 12346));
            throw new AssertionError("overwrote concurrent start");
        } catch (IOException expected) { }
        try {
            pair.observe(0, new Sample(3, 0, 0));
            throw new AssertionError("accepted stale epoch");
        } catch (IOException expected) { }
        StopwatchPair laps = new StopwatchPair();
        Sample firstLap = new Sample(1, 2, 12345, 1.25);
        Sample secondLap = new Sample(2, 2, 12345, 1.25, 3.75);
        check(laps.observe(0, idle) == null);
        check(laps.observe(1, watch) == null);
        check(laps.observe(0, firstLap) == null);
        check(laps.observe(1, watch) == firstLap);
        laps.confirm(1, firstLap, new Sample(2, 2, 12345, 1.25));
        check(laps.observe(1, secondLap) == null);
        check(laps.observe(0, firstLap) == secondLap);
        try {
            laps.confirm(0, secondLap, new Sample(1, 2, 12345, 1.25, 3.7));
            throw new AssertionError("accepted incorrect split");
        } catch (IOException expected) { }
        System.out.println("StopwatchPairTest passed");
    }
}
