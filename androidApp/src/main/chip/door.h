// Where the 35B's engine listens in Rick (D169): a unix socket in Rick's own folder. Rick has no internet permission, so
// Android gives it no network socket at all, not even inside the phone; and no other app can reach a file in that folder.
#pragma once
#include <cstddef>
#include <cstdio>
#include <cstring>
#include <string>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <unistd.h>

namespace door {
// The address of `path`, or a length of 0 if the path is too long for one.
inline socklen_t at(const std::string &path, sockaddr_un &to) {
    to = {}, to.sun_family = AF_UNIX;
    if (path.empty() || path.size() >= sizeof to.sun_path)
        return 0;
    std::memcpy(to.sun_path, path.c_str(), path.size() + 1);
    return offsetof(sockaddr_un, sun_path) + path.size() + 1;
}
// Listen there. What an earlier run left is taken away first. -1 if it cannot be had.
inline int open(const std::string &path, int waiting) {
    sockaddr_un here;
    const socklen_t n = at(path, here);
    const int s = n ? ::socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0) : -1;
    if (s < 0)
        return -1;
    struct stat is{};
    if (!::lstat(path.c_str(), &is) && S_ISSOCK(is.st_mode))
        ::unlink(path.c_str());
    if (::bind(s, reinterpret_cast<sockaddr *>(&here), n) || ::chmod(path.c_str(), 0600) || ::listen(s, waiting))
        return ::close(s), -1;
    return s;
}
// A connection to who listens there, or -1.
inline int join(const std::string &path) {
    sockaddr_un there;
    const socklen_t n = at(path, there);
    const int s = n ? ::socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0) : -1;
    if (s >= 0 && ::connect(s, reinterpret_cast<sockaddr *>(&there), n))
        return ::close(s), -1;
    return s;
}
} // namespace door
