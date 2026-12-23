// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Run with compiled panel classes and android.jar on the class path. */
public final class CompanionRemoteTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    private static void checkRequest(int power, int usage, boolean truncated) throws IOException {
        byte[] header = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(0x57504449).putInt(power).putInt(60).putInt(100).array();
        if (power == -1) header[0] = 0;
        ByteArrayInputStream input = new ByteArrayInputStream(header, 0, truncated ? 19 : 20) {
            @Override public synchronized int read(byte[] b, int off, int len) {
                return super.read(b, off, Math.min(3, len));
            }
        };
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        boolean valid = !truncated && (power == 0 || power == 1);
        try {
            int answer = CompanionRemote.exchange(input, output, usage);
            check(valid && answer == power);
        } catch (IOException failure) {
            if (valid) throw failure;
        }
        boolean press = valid && usage != 0;
        ByteBuffer expected = ByteBuffer.allocate(press ? 60 : 20).order(ByteOrder.LITTLE_ENDIAN);
        expected.putInt(0x504E4449).putInt(1).position(20);
        if (press) {
            expected.putInt(0x594B4449).putInt(12).putInt(usage).putInt(1).putInt(0);
            expected.putInt(0x594B4449).putInt(12).putInt(usage).putInt(0).putInt(0);
        }
        check(Arrays.equals(expected.array(), output.toByteArray()));
    }

    public static void main(String[] args) throws IOException {
        for (int usage : new int[]{0, 0x30, 0x40}) {
            checkRequest(0, usage, false);
            checkRequest(1, usage, false);
            checkRequest(-1, usage, false);
            checkRequest(2, usage, false);
            checkRequest(1, usage, true);
        }
    }
}
