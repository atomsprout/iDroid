# Native stopwatch experiment

The normal full APK includes both adapters. The standard Mac guest build
(`scripts/build-installer.sh`) stages them for `scripts/build-apk.sh`.
Install both systems before booting iPhone. Restart iPhone if the watch was
installed later. A standalone watch does not load the adapter. Use test data
because this modifies the actual stopwatches. Safe mode, a custom
guest command or extra kernel options skip loading the adapter.

1. Open Clock → Stopwatch on iPhone and Stopwatch on the companion watch.
2. Start with both at zero. Existing unequal states stay separate until the
   two readings match. There is no Android setup page.
3. Start on the watch and tap Float. Stop on the phone. Read the two values
   after settling, then reset and start again from the phone. Expand the
   watch, stop there and check both readings. Test the Crown after sleep.
4. Take a lap on the watch and another on the phone. Pause and check the
   phone's lap table against the total, allowing for hundredth truncation.
   Resume without losing the previous laps and reset on the opposite device.

## Implementation and limits

The experiment targets iOS 27.2.1 (24B156) and watchOS 27.2 (24S118).
The guest model interfaces are firmware specific. iDroid's per-program
guest environment loads an adapter into each clock. Each one accesses only
its own native model on the main queue. A link lives in the Android watch
process while the companion is running. Each socket has its own reader, so a
sleeping watch cannot block sampling on the phone.

The two models number running and paused in opposite order. The adapters
exchange a normalized state and either a reference date in seconds adjusted
for prior intervals or a paused duration. Completed splits travel in order.
The phone stores offsets relative to the current lap. The watch records a
lap at an absolute date. Each screen refreshes independently.
A sender supplies the receiver's process epoch, prior state and value, plus
a short deadline. The receiver verifies them before changing its model and
returns a fresh sample. A read stalled for five seconds ends the link.
After reconnecting, both sides must send fresh samples. Only a single
change relative to the last agreement between the same two app processes
can propagate. Independent changes, an unconfirmed write or a process
restart require matching readings before sync resumes. Reset both if
necessary. No pending request or checkpoint is saved to disk. Sampling
can miss rapid intermediate transitions, including a reset followed by
new laps that differ from the other device’s saved history.

The private sockets do not authenticate guests sharing the same Android UID.
There is no Apple pairing, WatchConnectivity or account sync. No claim is
made about restoring identical stopwatch histories after an app restart,
synchronizing more than 128 laps or running longer than a day.

Run the host checks from the repository root with
`javac -d build/test-pair app/src/dev/idroid/panel/StopwatchPair.java app/tests/StopwatchPairTest.java`
and `java -cp build/test-pair dev.idroid.panel.StopwatchPairTest`.

## Automatic window regression checks

Use an Android device with picture-in-picture permission and both systems
installed. Start from a stopped app, not a task switch.

1. With default settings, boot iPhone. Verify that no watch window opens.
2. In **Settings → Navigation and input**, enable **Open Apple Watch with
   iPhone**. Restart iPhone. Wait for the Home Screen and then the watch
   face in a floating window. The phone must still accept input.
3. Expand the watch and return with **iPhone**. Open the watch manually
   and tap **Float**. Close the window with × and switch apps. There should
   be no automatic reopening during this phone boot.
4. Start the app cold again. Check that the window returns once. Turn the
   setting off and repeat. Only the phone should start.
5. Check safe mode, screen pinning and a missing watch installation
   separately. None should start a second guest automatically. Removing
   either system clears the setting.
