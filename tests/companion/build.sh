#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
set -eu
build_endpoint() {
    mkdir -p "$1"
    xcrun --sdk "$2" clang -target "arm64e-apple-${3}27.0" -Os -Wall -Wextra -Werror \
        "$(dirname "$0")/clock.c" -o "$1/idroid-clock"
    codesign -s - -f "$1/idroid-clock"
}
build_endpoint "$1/clock-phone" iphoneos ios
build_endpoint "$1/clock-watch" watchos watchos
