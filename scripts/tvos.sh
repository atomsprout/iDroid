#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# A developer boot of AppleTV14,1 (24K312) as the Android shell user.
# See docs/tvos.md for the inputs. Keep this guest separate from scripts/boot.sh.
set -euo pipefail
repo=$(cd "$(dirname "$0")/.." && pwd)
d=/data/local/tmp/idroid-tv
gpu="$repo/build/gpu"
usage() {
    echo "usage: $0 prepare SYSTEM_ROOT DeviceTree.j255ap.im4p | start | panel | stop" >&2
    exit 2
}

prepare() {
    local root=$1 tree=$2 version cache free
    version="$root/System/Library/CoreServices/SystemVersion.plist"
    cache="$root/System/Library/Caches/com.apple.dyld"
    if [[ $(plutil -extract ProductName raw "$version") != "Apple TVOS" ||
          $(plutil -extract ProductBuildVersion raw "$version") != 24K312 ||
          ! -f "$root/sbin/launchd" || ! -f "$cache/dyld_shared_cache_arm64e" ||
          -e "$root/System/Library/Caches/idroid/identity" ]]; then
        echo "Expected a freshly extracted Apple TV 4K 24K312 System volume" >&2
        exit 1
    fi
    tmp=$(mktemp -d)
    trap 'rm -rf "$tmp"' EXIT
    "$repo/build/host/fwprep" registry -root "$tmp/check" "$tree"
    local identity="$tmp/check/System/Library/Caches/idroid/identity"
    if ! grep -qx 'machine=AppleTV14,1' "$identity" || ! grep -qx 'board=J255AP' "$identity"; then
        echo "Expected the J255AP device tree" >&2
        exit 1
    fi
    free=$(adb shell df -k /data | awk 'NR==2 {print $4}')
    if (( free < 22 * 1024 * 1024 )); then
        echo "Need 22 GiB free on /data for the archive and system" >&2
        exit 1
    fi
    # Never unpack over a running guest or rebase a cache twice.
    adb shell "mkdir -m 700 $d && mkdir $d/root"
    echo "Packing the System volume..."
    # Android shell cannot create the OTA's hard links. Store regular files
    # independently while preserving symlinks (some point outside the Mac tree).
    python3 - "$root" <<'PYTHON' | gzip -1 > "$tmp/system.tgz"
import os
import sys
import tarfile

os.chdir(sys.argv[1])
skip = {".file", *("System/Library/Caches/com.apple.dyld/dyld_shared_cache_arm64e." + suffix
                   for suffix in ("symbols", "atlas", "a2s"))}
with tarfile.open(fileobj=sys.stdout.buffer, mode="w|", format=tarfile.GNU_FORMAT) as archive:
    def add(path):
        if path in skip:
            return
        archive.dereference = not os.path.islink(path)
        archive.add(path, recursive=False)
        if archive.dereference and os.path.isdir(path):
            for name in os.listdir(path):
                add(os.path.join(path, name))
    for name in os.listdir("."):
        add(name)
PYTHON
    adb push -Z "$tmp/system.tgz" "$d/"
    adb push -q "$tree" "$d/tree.im4p"
    adb push -q "$repo/build/android/fwprep" "$d/"
    adb shell "cd $d && tar -xzof system.tgz -C root && rm system.tgz &&
        chmod 700 fwprep && ./fwprep cache root/System/Library/Caches/com.apple.dyld && touch .ready"
}

start() {
    adb shell "cd $d && test -f .ready && mkdir running && mkdir -p bin lib tmp root/System/Library/Extensions" || {
        echo "Prepare the TV first. If already started, run $0 stop." >&2
        exit 1
    }
    adb push -q "$repo/build/android/"{ikernel,fwprep} "$d/"
    adb push -q "$gpu/host/bin/"{gpu-host,reims-vgpu-compile} "$d/bin/"
    adb push -q "$gpu/host/lib/libreims_vgpu.so" "$d/lib/"
    adb push -q "$gpu/bundle-tv/reims-graphics.bundle" "$d/root/System/Library/Extensions/"
    adb shell -T "cd $d && sh -es" <<'ANDROID'
chmod 700 ikernel fwprep bin/*
./fwprep registry -root root tree.im4p
./fwprep data -root "$PWD/root" -ikernel "$PWD/ikernel"
# Interrupted developer boots otherwise send PreBoard into hardware recovery.
rm -f root/private/var/mobile/Library/Caches/com.apple.PreBoard/BootCount
HOME=$PWD TMPDIR=$PWD/tmp setsid bin/gpu-host -v @idroid-tv-gpu >host.log 2>&1 </dev/null &
i=0
until grep -q 'listening on' host.log; do
    i=$((i+1))
    if [ "$i" -ge 100 ]; then cat host.log; exit 1; fi
    sleep 0.1
done
setsid ./ikernel --root root --gpu @idroid-tv-gpu --panel-port 27242 \
    --system-env CA_DISABLE_PRECOMPILED_PIPELINES=1 --system-env CA_DISABLE_COMPRESSED_CG_IMAGES=1 \
    --system-env RB_DISABLE_GPU=1 --system-env CA_DISABLE_COMPUTE_BLUR=1 \
    --system-env CA_DISABLE_COMPUTE_COPY_BASE_MIP=1 --system-env CA_DISABLE_COMPUTE_DOWNSAMPLE_BLUR=1 \
    --system-env CA_DISABLE_BACKDROP_COMPUTE=1 --system-env CA_DISABLE_ASYNCHRONOUS=1 \
    /sbin/launchd >boot.log 2>&1 </dev/null &
ANDROID
    echo "Booting tvOS. Run $0 panel to connect."
}

stop() {
    # Process names change on guest exec. Match only binaries in this directory.
    adb shell -T "cd $d && sh -es" <<'ANDROID'
for pass in 1 2 3 4 5; do
    n=0
    for pid in $(ps -u shell -o PID=); do
        p=/proc/$pid
        case "$(readlink "$p/exe" 2>/dev/null)" in
            "$PWD/ikernel"|"$PWD/bin/gpu-host"|"$PWD/bin/reims-vgpu-compile")
                kill -9 "$pid" 2>/dev/null || true
                n=$((n+1)) ;;
        esac
    done
    if [ "$n" = 0 ]; then rmdir running 2>/dev/null || true; exit 0; fi
    sleep 1
done
exit 1
ANDROID
}

case "$#" in
    3) [[ $1 == prepare ]] || usage; prepare "$2" "$3" ;;
    1) case "$1" in
        start) start ;;
        stop) stop ;;
        panel)
            port=$(adb forward tcp:0 tcp:27242)
            trap 'adb forward --remove "tcp:$port"' EXIT
            python3 "$repo/docker/web-panel.py" --tv --listen-host 127.0.0.1 --panel-port "$port" ;;
        *) usage ;;
    esac ;;
    *) usage ;;
esac
