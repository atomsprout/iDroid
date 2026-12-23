// SPDX-License-Identifier: GPL-3.0-or-later
// Opt-in test endpoint. Built separately for the iOS and watchOS guests.
// One controller connects to both private sockets and relays complete records.
// No access to Clock, MobileTimer, the network or the other guest's files.
#include <errno.h>
#include <signal.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

enum { Read = 1, Propose, Commit, Replicate, Snapshot, Conflict };
enum { Start = 1, Pause, Reset };
#define MAGIC UINT64_C(0x314b434f4c43)
#define PATH "/private/var/tmp/idroid-clock.sock"

// Both guests are little endian. Times are milliseconds on each guest's own
// monotonic clock. Elapsed at sample = base + (running ? sample - anchor : 0).
typedef struct {
    uint64_t magic, op, phone, watch, revision, running, base, anchor, sample, request, action;
} Record;
_Static_assert(sizeof(Record) == 88, "wire format");

static uint64_t now(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts)) abort();
    return (uint64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static bool same_version(const Record *a, const Record *b) {
    return a->phone == b->phone && a->watch == b->watch && a->revision == b->revision;
}

// Only the phone commits. Binding to a new watch does not reset the phone.
// A repeated command can return its snapshot but never advance the revision twice.
static Record handle(Record *s, bool watch, Record msg, uint64_t t, bool *bound) {
    Record out = *s;
    out.op = Conflict;
    if (msg.op == Read) {
        if (!watch && msg.watch && !*bound) {
            s->watch = msg.watch;
            *bound = true;
        }
        out = *s;
    } else if (watch && msg.op == Replicate && msg.watch == s->watch && msg.phone &&
               (!*bound || (msg.phone == s->phone && msg.revision >= s->revision)) &&
               msg.running <= 1 && msg.anchor <= t + 100 && msg.base <= INT64_MAX - t) {
        // Never roll back within a phone session, even across reconnects.
        if (msg.phone != s->phone || msg.revision >= s->revision) {
            // The estimated host RTT midpoint can land just after receipt.
            // Reject large errors above and never subtract a future anchor.
            if (msg.anchor > t) msg.anchor = t;
            *bound = true;
            msg.op = Snapshot;
            out = *s = msg;
        }
    } else if (*bound && msg.request && msg.phone == s->phone && msg.watch == s->watch &&
               msg.action >= Start && msg.action <= Reset) {
        if (watch && msg.op == Propose && same_version(&msg, s)) {
            out.op = Commit;
            out.request = msg.request;
            out.action = msg.action;
        } else if (!watch && msg.op == Commit) {
            if (msg.request == s->request && msg.action == s->action && msg.revision + 1 == s->revision) {
                out = *s;
            } else if (same_version(&msg, s) && msg.request != s->request &&
                       ((msg.action == Pause) == (s->running != 0))) {
                if (msg.action == Pause) s->base += t - s->anchor;
                if (msg.action == Reset) s->base = 0;
                s->running = msg.action == Start;
                s->anchor = t;
                s->request = msg.request;
                s->action = msg.action;
                ++s->revision;
                out = *s;
            }
        }
    }
    out.sample = t;
    return out;
}

#ifndef CLOCK_UNIT_TEST
static bool transfer(int fd, Record *r, bool send) {
    char *p = (char *)r;
    size_t left = sizeof(*r);
    while (left) {
        ssize_t n = send ? write(fd, p, left) : read(fd, p, left);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return false;
        left -= n;
        p += n;
    }
    return true;
}

int main(int argc, char **argv) {
    if (argc < 2 || (strcmp(argv[1], "0") && strcmp(argv[1], "1"))) return 2;
    bool watch = argv[1][0] == '1';
    signal(SIGPIPE, SIG_IGN);
    uint64_t epoch;
    do { arc4random_buf(&epoch, sizeof(epoch)); } while (!epoch);
    Record state = {.magic = MAGIC, .op = Snapshot, .phone = watch ? 0 : epoch, .watch = watch ? epoch : 0};
    struct sockaddr_un addr = {.sun_family = AF_UNIX, .sun_path = PATH};
    int server = socket(AF_UNIX, SOCK_STREAM, 0);
    if (server < 0) return 3;
    umask(0077);
    unlink(PATH);
    if (bind(server, (struct sockaddr *)&addr, sizeof(addr)) || listen(server, 2)) return 4;
    for (;;) {
        int fd = accept(server, NULL, NULL);
        if (fd < 0) {
            if (errno == EINTR) continue;
            return 5;
        }
        struct timeval tv = {.tv_sec = 4};
        bool bound = false;
        Record msg;
        if (!setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv)) &&
            !setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv))) {
            while (transfer(fd, &msg, false) && msg.magic == MAGIC) {
                Record out = handle(&state, watch, msg, now(), &bound);
                if (!transfer(fd, &out, true)) break;
            }
        }
        close(fd);
    }
}
#endif
