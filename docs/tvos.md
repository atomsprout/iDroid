<!-- SPDX-License-Identifier: GPL-3.0-or-later -->
# Experimental tvOS boot over ADB

This developer workflow runs an Apple TV 4K guest on an arm64 Android device.
It targets **AppleTV14,1 (J255AP), tvOS 27.3 build 24K312**. A Mac prepares the
files and displays a remote through the existing web panel. Android runs the
guest processes and renders the frames. The guest lives under
`/data/local/tmp/idroid-tv` as the shell user, separate from the APK and the
usual phone shell root. The APK's setup wizard does not install tvOS.

## Requirements

- Follow [Building](building.md) for the Android SDK, NDK, Go and GPU tools.
  Use a device that can run the [GPU host](../gpu/README.md) with its stock
  Vulkan driver. This path requires the GPU and the usual Android child process
  limit adjustment. Keep the device awake and USB debugging connected.
- Allow 22 GiB free on Android during installation and about 25 GiB on the Mac
  for the OTA, extracted files and temporary archive, in addition to the build.
- Start with a fresh, trusted System volume and matching device tree. Keep both
  outside version control. A prepared shared cache cannot be prepared twice.

### Preparing the inputs

One way to extract a full OTA is [CarrySeed's host fwprep](https://github.com/everettjf/carryseed/tree/4ad341dae89db57b74d53ae87a2e8c8661dbc287/tools/fwprep).
Its OTA reader uses LZRaven from macOS 27. Use the AppleTV14,1 full OTA listed in
[its device table](https://github.com/everettjf/carryseed/blob/4ad341dae89db57b74d53ae87a2e8c8661dbc287/tools/fwprep/devices.json)
and the matching CarrySeed checkout. Run these commands from the iDroid checkout
with `CARRYSEED` set to that checkout's absolute path and `OTA` to your local OTA.

```sh
mkdir -p work/tvos
"$CARRYSEED/tools/fwprep/with-apfs.sh" build -o "$PWD/work/tvos/extract" .
work/tvos/extract ota "$OTA" work/tvos/system DeviceTree.j255ap.im4p
```

### Building and booting

```sh
export ANDROID_SERIAL=...  # from adb devices
scripts/build.sh
scripts/build-fwprep.sh
scripts/gpu-sources.sh
scripts/build-gpu.sh lib bundle host
scripts/tvos.sh prepare work/tvos/system work/tvos/DeviceTree.j255ap.im4p
scripts/tvos.sh start
```

Run `prepare` once. It refuses to overwrite an existing TV directory. It packs
the System volume, uploads it and runs iDroid's cache preparation on the device.
Allow several minutes. `start` refreshes the binaries and prepares the Data
volume, preserving the guest's settings between boots. For diagnostics use
`adb shell tail -n 30 /data/local/tmp/idroid-tv/boot.log` and the adjacent
`host.log`.

### Remote

```sh
python3 -m venv build/tv-panel
. build/tv-panel/bin/activate
python3 -m pip install Pillow
scripts/tvos.sh panel
```

![Web remote controls](tvos-remote.png)

Open [the local viewer](http://127.0.0.1:8080/). Use the buttons or the arrow
keys, Enter to select, Escape to go back, Home for the TV button and Space for
Play/Pause. A new guest defaults the TV button to the Home Screen. The panel
receives full 3840 × 2160 frames over USB and scales them for viewing. Expect
a lower frame rate than a local display. The web viewer carries no audio.
There is no Siri, physical remote pairing or protected video playback support.
Apple Account services and third-party apps are outside this workflow.
On the Pixel 10 Pro the Photos tile is black when focused. Its preview and
the unfocused icon render. [CarrySeed reports the same limitation](https://github.com/everettjf/carryseed/blob/4ad341dae89db57b74d53ae87a2e8c8661dbc287/KNOWN-ISSUES.md#carryseed-on-the-mac).

### Stop and remove

Close the viewer with Ctrl-C, then run `scripts/tvos.sh stop`. To boot the
same guest later, run `start` and `panel` again. Stop this guest before using
other shell boot scripts, whose cleanup may target all shell guests.

To permanently delete this TV's files, including its Data volume, or discard an
incomplete preparation, run the following only after stopping the guest.

```sh
adb shell rm -rf /data/local/tmp/idroid-tv
```
