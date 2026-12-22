#!/bin/bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Import a fresh Apple TV System volume into an installed debug APK. See docs/tvos.md.
set -euo pipefail
repo=$(cd "$(dirname "$0")/.." && pwd)
pkg=dev.idroid.panel
if [[ $# != 2 ]]; then
    echo "usage: $0 SYSTEM_ROOT DeviceTree.j255ap.im4p" >&2
    exit 2
fi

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
    adb shell "run-as $pkg test ! -e files/tv/root" || {
        echo "Install a debuggable iDroid APK and remove any previous TV in Settings first" >&2
        exit 1
    }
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
    stage=$(adb shell mktemp -d /data/local/tmp/tvos.XXXXXXXX)
    [[ $stage =~ ^/data/local/tmp/tvos[.][a-zA-Z0-9]+$ ]] || exit 1
    trap 'rm -rf "$tmp"; adb shell "rm -rf $stage"' EXIT
    adb push -Z "$tmp/system.tgz" "$stage/"
    adb push -q "$tree" "$stage/tree"
    # The shell owns the archive. Only the app writes to its private directory.
    # The guest becomes selectable only after the final rename.
    adb shell -T "sh -es -- $pkg $stage" <<'ANDROID'
pkg=$1
stage=$2
apk=$(pm path "$pkg" | sed -n 's/^package://p' | head -1)
lib=${apk%/base.apk}/lib/arm64
run-as "$pkg" test -x "$lib/libfwprep.so"
run-as "$pkg" test -x "$lib/libgpuhost.so"
run-as "$pkg" mkdir -p files/tv
run-as "$pkg" mkdir files/tv/import
cat "$stage/tree" | run-as "$pkg" sh -c 'cat > files/tv/tree.im4p'
cat "$stage/system.tgz" | run-as "$pkg" tar -xzof - -C files/tv/import
run-as "$pkg" sh -ec '
    cd files/tv
    "$1/libfwprep.so" cache import/System/Library/Caches/com.apple.dyld
    "$1/libfwprep.so" registry -root import tree.im4p
    "$1/libfwprep.so" data -root "$PWD/import" -ikernel "$1/libikernel.so"
    touch setup-by-script
    test ! -e root
    mv import root
' sh "$lib"
ANDROID
    echo "Select Apple TV 4K in the iDroid welcome screen or Settings > Device."
}

prepare "$@"
