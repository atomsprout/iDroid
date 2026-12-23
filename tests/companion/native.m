// SPDX-License-Identifier: GPL-3.0-or-later
#import <Foundation/Foundation.h>
// Test adapter for the built-in stopwatch apps. Selector names and signatures
// observed via Objective-C runtime introspection on 24B156 and 24S118.
// Both models use NSDate reference seconds for a running start. Normalize
// their opposite running/paused enums and preserve the destination identity.
#include <TargetConditionals.h>
#include <stdio.h>
#include <sys/stat.h>
#include <time.h>
@interface NSObject (AppClock)
+ (id)sharedApplication;
+ (id)sharedStopwatchModel;
- (id)connectedScenes;
- (id)windows;
- (id)rootViewController;
- (id)childViewControllers;
- (id)viewModel;
- (id)getStopwatch;
- (NSInteger)state;
- (double)offset;
- (id)laps;
- (double)currentTime;
- (double)startTotalTime;
- (double)elapsedTotalTime;
- (NSDate *)startDate;
- (void)startAtTime:(double)t;
- (void)stopAtTime:(double)t;
- (void)reset;
- (void)startLapTimer;
- (void)pauseLapTimer;
- (void)resumeLapTimer;
- (void)resetLapTimer;
- (void)setState:(NSInteger)x;
- (void)setStartDate:(NSDate *)x;
- (void)setOffset:(double)x;
- (void)setCurrentInterval:(double)x;
- (void)updateStopwatch:(id)x;
- (void)renderViewModel;
@end
static id findTimer(id node) {
  if ([node isKindOfClass:NSClassFromString(@"MTAStopwatchViewController")])
    return node;
  for (id child in [node childViewControllers]) {
    id found = findTimer(child);
    if (found)
      return found;
  }
  return nil;
}
static id timer(void) {
  for (id scene in [[NSClassFromString(@"UIApplication") sharedApplication]
           connectedScenes])
    if ([scene respondsToSelector:@selector(windows)])
      for (id win in [scene windows]) {
        id found = findTimer([win rootViewController]);
        if (found)
          return found;
      }
  return nil;
}
#include <errno.h>
#include <math.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>
#define SOCK_PATH "/private/var/tmp/idroid-native-clock.sock"
enum { Idle = 0, Paused, Running, ReadOnly = 3, Unavailable = 4, Conflict = 5 };
typedef struct {
  uint64_t magic, epoch, expected, state;
  double value, before, deadline;
} Packet;
static uint64_t epoch;
static Packet operate(Packet q) {
  Packet r = {q.magic, epoch, 0, Unavailable, 0, 0, 0};
  @try {
    id w = TARGET_OS_WATCH
               ? [NSClassFromString(@"NTSStopwatchModel") sharedStopwatchModel]
               : nil;
    id c = w ? nil : timer(), vm = [c viewModel], p = [vm getStopwatch];
    if (!w && !p)
      return r;
    if ([[(w ?: p) laps] count])
      return r;
    NSInteger s = w ? [w state] : [p state];
    if (s < 0 || s > 2)
      return r;
    r.state = w && s ? 3 - s : s;
    if (w)
      r.value =
          s == 1 ? [w startTotalTime] - [w elapsedTotalTime] : [w currentTime];
    else
      r.value =
          s == 2 ? [[p startDate] timeIntervalSinceReferenceDate] - [p offset]
                 : [p offset];
    if (q.state == ReadOnly)
      return r;
    double now = [NSDate timeIntervalSinceReferenceDate];
    double elapsed = q.state == Running ? now - q.value : q.value;
    // Require the exact observation, a live deadline and one legal edge.
    // A delayed main queue must never apply an expired command.
    if (q.epoch != epoch || q.expected != r.state || q.before != r.value ||
        !isfinite(q.deadline) || q.deadline < now || q.deadline > now + 1 ||
        q.state > Running || !isfinite(elapsed) || elapsed < 0 ||
        elapsed > 86400 || (q.state == Idle && elapsed != 0)) {
      r.state = Conflict;
      return r;
    }
    // Sleep may hide several transitions. Apply the latest complete state,
    // using the model's own actions so the UI and live activity are notified.
    if (w) {
      if (q.state == Idle) {
        if (r.state == Running)
          [w stopAtTime:now];
        [w reset];
      } else if (q.state == Running && r.state != Running &&
                 elapsed >= [w elapsedTotalTime]) {
        [w startAtTime:q.value + [w elapsedTotalTime]];
      } else if (q.state == Paused && r.state == Running) {
        [w stopAtTime:r.value + q.value];
      } else {
        if (r.state == Running)
          [w stopAtTime:now];
        if (r.state != Idle)
          [w reset];
        [w startAtTime:now - elapsed];
        if (q.state == Paused)
          [w stopAtTime:now];
      }
    } else {
      if (q.state == Idle) {
        if (r.state == Running)
          [c pauseLapTimer];
        [c resetLapTimer];
      } else {
        if (r.state == Idle)
          [c startLapTimer];
        else if (r.state == Paused && q.state == Running)
          [c resumeLapTimer];
        if (q.state == Paused && r.state != Paused)
          [c pauseLapTimer];
        id next = [[vm getStopwatch] mutableCopy];
        [next setState:(NSInteger)q.state];
        [next setOffset:q.state == Running ? 0 : elapsed];
        [next setCurrentInterval:elapsed];
        [next setStartDate:
                  q.state == Running
                      ? [NSDate dateWithTimeIntervalSinceReferenceDate:q.value]
                      : nil];
        [vm updateStopwatch:next];
        [c renderViewModel];
      }
    }
    q.state = ReadOnly;
    return operate(q);
  } @catch (NSException *e) {
    r.state = Unavailable;
    return r;
  }
}
static bool transfer(int fd, Packet *packet, bool sending) {
  size_t left = sizeof(*packet);
  char *ptr = (char *)packet;
  while (left) {
    ssize_t n = sending ? send(fd, ptr, left, 0) : read(fd, ptr, left);
    if (n < 0 && errno == EINTR)
      continue;
    if (n <= 0)
      return false;
    ptr += n;
    left -= n;
  }
  return true;
}
static void serve(void) {
  int server = socket(AF_UNIX, SOCK_STREAM, 0);
  if (server < 0)
    return;
  struct sockaddr_un addr = {.sun_family = AF_UNIX, .sun_path = SOCK_PATH};
  unlink(SOCK_PATH);
  if (bind(server, (void *)&addr, sizeof(addr)) || chmod(SOCK_PATH, 0600) ||
      listen(server, 1)) {
    close(server);
    return;
  }
  for (;;) {
    int fd = accept(server, NULL, NULL);
    if (fd < 0) {
      if (errno == EINTR)
        continue;
      break;
    }
    int one = 1;
    struct timeval tv = {.tv_sec = 120};
    if (!setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, sizeof(one)) &&
        !setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv)) &&
        !setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, sizeof(tv))) {
      Packet q;
      while (transfer(fd, &q, false) && q.magic == 0x314e5453) {
        __block Packet result;
        dispatch_sync(dispatch_get_main_queue(), ^{
          @autoreleasepool {
            result = operate(q);
          }
        });
        if (!transfer(fd, &result, true))
          break;
      }
    }
    close(fd);
  }
  close(server);
}
__attribute__((constructor)) static void begin(void) {
  dispatch_async(dispatch_get_main_queue(), ^{
    NSString *expected =
        TARGET_OS_WATCH ? @"com.apple.NanoStopwatch" : @"com.apple.mobiletimer";
    if (![[NSBundle mainBundle].bundleIdentifier isEqualToString:expected])
      return;
    do {
      arc4random_buf(&epoch, sizeof(epoch));
    } while (!epoch);
    dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
      serve();
    });
  });
}
