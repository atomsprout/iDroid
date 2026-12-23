#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Run against an idle shared stopwatch in a disposable debug installation."""
import contextlib
import secrets
import struct
import subprocess
import sys
import time
from collections import namedtuple

Frame = namedtuple("Frame", "magic op phone watch revision running base anchor sample request action")
wire = struct.Struct("<11Q")
read = Frame(0x314B434F4C43, 1, *([0] * 9))


@contextlib.contextmanager
def connect(prefix):
    with subprocess.Popen(["adb", "shell", "-T", "run-as", sys.argv[1], "nc", "-U",
                           prefix + "/root/private/var/tmp/idroid-clock.sock"],
                          stdin=subprocess.PIPE, stdout=subprocess.PIPE) as proc:
        try:
            yield proc
        finally:
            proc.terminate()


def exchange(proc, frame):
    proc.stdin.write(wire.pack(*frame))
    proc.stdin.flush()
    reply = Frame(*wire.unpack(proc.stdout.read(wire.size)))
    assert reply.magic == read.magic
    return reply


def request(state, action):
    return state._replace(op=3, action=action, request=secrets.randbits(63) or 1)


with connect("files/watch") as watch, connect("files") as phone:
    w = exchange(watch, read)
    hello = read._replace(watch=w.watch)
    p = exchange(phone, hello)
    assert p.op == w.op == 5 and p.phone == w.phone and p.watch == w.watch
    assert p.revision == w.revision and not p.running and not p.base
    start = request(p, 1)
    assert exchange(phone, start._replace(phone=p.phone ^ 1)).op == 6
    assert exchange(phone, start._replace(watch=p.watch ^ 1)).op == 6
    # Deliver an entire command, disconnect without consuming the response.
    phone.stdin.write(wire.pack(*start))
    phone.stdin.flush()
    time.sleep(0.15)

with connect("files") as phone:
    running = exchange(phone, hello)
    assert running.running and running.revision == p.revision + 1
    replay = exchange(phone, start)
    assert replay.op == 5 and replay.anchor == running.anchor and replay.revision == running.revision
    assert exchange(phone, request(p, 1)).op == 6
    pause = request(running, 2)
    stopped = exchange(phone, pause)
    assert stopped.op == 5 and stopped.revision == p.revision + 2 and stopped.base > 0
    assert exchange(phone, request(running, 2)).op == 6
    assert exchange(phone, start).op == 6
    assert exchange(phone, pause).base == stopped.base
    print("PASS. Reopen Shared stopwatch to reconcile watch revision", w.revision,
          "with phone revision", stopped.revision, "at", stopped.base, "ms.")
