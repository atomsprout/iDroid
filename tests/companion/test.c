// SPDX-License-Identifier: GPL-3.0-or-later
#define CLOCK_UNIT_TEST
#include "clock.c"
#include <assert.h>

int main(void) {
    Record p = {.magic = MAGIC, .op = Snapshot, .phone = 1};
    Record w = {.magic = MAGIC, .op = Snapshot, .watch = 2};
    bool pb = false, wb = false;
    uint64_t t = now();
    Record read = {.op = Read, .watch = 2};
    Record copy = handle(&p, false, read, t, &pb);
    copy.op = Replicate;
    assert(handle(&w, true, copy, 10, &wb).op == Snapshot);
    Record start = w;
    start.op = Propose;
    start.action = Start;
    start.request = 77;
    Record proposal = handle(&w, true, start, 11, &wb);
    assert(proposal.op == Commit && !w.running);
    Record first = handle(&p, false, proposal, t, &pb);
    assert(first.running && first.revision == 1);
    // Lost reply, competing start, then late delivery of revision zero.
    assert(handle(&p, false, proposal, t+6, &pb).anchor == t && p.revision == 1);
    proposal.request++;
    assert(handle(&p, false, proposal, t+7, &pb).op == Conflict);
    first.op = Replicate;
    first.anchor = 120;
    assert(handle(&w, true, first, 12, &wb).op == Conflict);
    first.anchor = 13;
    assert(handle(&w, true, first, 12, &wb).anchor == 12);
    assert(handle(&w, true, copy, 14, &wb).op == Conflict);
    Record pause = p;
    pause.op = Commit;
    pause.request++;
    pause.action = Pause;
    assert(handle(&p, false, pause, t+300, &pb).base == 300);
    pause.request++;
    assert(handle(&p, false, pause, t+400, &pb).op == Conflict);
    Record reset = p;
    reset.op = Commit;
    reset.action = Reset;
    reset.request++;
    reset.watch++;
    assert(handle(&p, false, reset, t+500, &pb).op == Conflict);
    reset.watch--;
    assert(handle(&p, false, reset, t+501, &pb).base == 0);
    assert(handle(&p, false, reset, t+502, &pb).revision == 3);
    assert(!p.running && p.revision == 3);
    return 0;
}
