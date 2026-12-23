# Shared stopwatch experiment

Build with `IDROID_COMPANION_CLOCK=1 scripts/build-apk.sh` on a Mac with both
iPhoneOS and WatchOS SDKs. Use disposable guest installations for testing.
Start iPhone, open the watch from quick actions, then choose **Remote → Shared
stopwatch**. On iPhone use the adjacent remote in quick actions. The button
requires both socket paths. Closing the dialog disconnects the relay. A running
stopwatch keeps advancing independently in each guest.

The two rows are samples from separate user processes running as mobile.
Android provides buttons, transport and formatting. No native Clock app data
is read or changed. No Apple pairing, WatchConnectivity or background relay
is involved. A regular APK omits both executables and removes the launch jobs
on the next boot. The guest processes share the Android UID. Local socket peer
checks isolate other Android apps but do not authenticate guest apps. Keep
the experiment limited to nonsensitive stopwatch state.

## Protocol

Each local stream carries fixed 88-byte little-endian records defined in
clock.c. A single controller reads the watch epoch and binds the phone to it.
The phone owns the revision. A watch action needs a proposal from the watch
before the phone can commit it. The phone accepts only a current revision
and legal transition. A retry of the last committed request returns its state.
Older revisions conflict. Android sends the resulting snapshot to the watch
and requires a matching response before enabling controls. On a lost reply
reopen to read both states first. The UI never retries a command.

Monotonic time starts at different points in these guests. The relay uses
the host midpoint of each exchange to translate elapsed time to the watch
epoch. It checks skew against 100 ms after compensating for sampling order.
The independent readings can straddle a tenth of a second. A watch restart
rebuilds its state from the phone on reconnection. A phone process restart
starts a fresh session at zero. No state is written to disk.

## Checks

- Run `cc -Wall -Wextra -Werror tests/companion/test.c -o build/test-clock && build/test-clock`.
- Start on watch, dismiss, pause on phone, resume there, pause on watch and
  reset. Check both readings and the revision after every action.
- With both rows at zero, dismiss the dialog and run
  `python3 tests/companion/probe.py PACKAGE` using the disposable debug APK's
  package name. This deliberately leaves the watch two revisions behind.
  Reopen and check both values against the printed result before resetting.
- Test watchOS Timers separately. Start one minute, pause and resume, wait for
  expiry, wake with the Crown if needed, dismiss and test three minutes.
  Verify Repeat. Check for ClockFace exceptions and display restarts.
