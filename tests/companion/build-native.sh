#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
set -eu
build_adapter() {
    mkdir -p "$1"
    xcrun --sdk "$2" clang -target "arm64e-apple-${3}27.0" -Os -Wall -Wextra -Werror \
        -dynamiclib -fobjc-arc -framework Foundation "$(dirname "$0")/native.m" \
        -o "$1/idroid-stopwatch.dylib"
    codesign -s - -f "$1/idroid-stopwatch.dylib"
}
build_adapter "$1/native-clock-phone" iphoneos ios
build_adapter "$1/native-clock-watch" watchos watchos
