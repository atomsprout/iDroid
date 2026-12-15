// SPDX-License-Identifier: GPL-3.0-or-later
// The host owns the entire tree. Removal depends on the guest parent instead.
#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/stat.h>
#include <unistd.h>

#define CHECK(expr) do { if (!(expr)) { printf("failed line %d errno %d\n", __LINE__, errno); return 1; } } while (0)

int main(void) {
  char dir[] = "/tmp/removeperm.XXXXXX";
  CHECK(mkdtemp(dir) && chdir(dir) == 0);
  CHECK(chmod(".", 0755) == 0);
  int fd = open(".", O_RDONLY);
  CHECK(fd >= 0 && close(creat("file", 0444)) == 0 && mkdir("child", 0755) == 0);
  CHECK(setegid(501) == 0 && seteuid(501) == 0);
  CHECK(faccessat(fd, ".", W_OK | X_OK, AT_EACCESS) == -1 && errno == EACCES);
  CHECK(unlink("file") == -1 && errno == EACCES);
  CHECK(unlinkat(fd, "file", 0) == -1 && errno == EACCES);
  CHECK(close(open("file", O_RDONLY)) == 0);
  CHECK(rmdir("child") == -1 && errno == EACCES);
  CHECK(unlinkat(fd, "child", AT_REMOVEDIR) == -1 && errno == EACCES);
  CHECK(unlink("absent") == -1 && errno == ENOENT);
  CHECK(seteuid(0) == 0 && chmod(".", 0777) == 0 && seteuid(501) == 0);
  CHECK(unlinkat(fd, "file", 0) == 0 && rmdir("child") == 0);
  CHECK(seteuid(0) == 0 && close(fd) == 0 && chdir("/") == 0 && rmdir(dir) == 0);
  puts("done");
  return 0;
}
