#pragma once

#include <cerrno>
#include <cstdio>
#include <cstring>
#include <functional>
#include <linux/input.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <unistd.h>

namespace touchpad {

struct CleanupSyscallOps {
	std::function<int(int fd, unsigned long request, void* arg)> ioctlFn =
	    [](int fd, unsigned long request, void* arg) {
		    return ::ioctl(fd, request, arg);
	    };
	std::function<int(int fd)> closeFn = [](int fd) { return ::close(fd); };
};

namespace detail {

// Closes fd once and returns true whenever closeFn is available.
// On Linux, close() always releases the file descriptor even when it returns -1
// with errno == EINTR or EIO (and EBADF means it is already closed); retrying
// close() risks closing an fd concurrently reused by another thread. Unexpected
// close errors (other than EINTR/EBADF) are logged to stderr separately.
inline bool closeReleasedFd(int fd, const char* label, const CleanupSyscallOps& ops) {
	if (!ops.closeFn) return false;
	if (ops.closeFn(fd) != 0) {
		const int closeErr = errno;
		if (closeErr != EINTR && closeErr != EBADF) {
			std::fprintf(stderr, "%s close failed for fd %d: %s (%d)\n",
			             label, fd, std::strerror(closeErr), closeErr);
		}
	}
	return true;
}

} // namespace detail

// Closes a wake eventfd/pipe.
// Always returns true once closeFn is invoked, including on EINTR/EBADF/EIO,
// because the descriptor is released and must not be retried.
inline bool closeWakeFd(int fd, const CleanupSyscallOps& ops = {}) {
	if (fd < 0) return true;
	return detail::closeReleasedFd(fd, "wake", ops);
}

// Ungrabs an evdev device (EVIOCGRAB = 0) and closes its file descriptor.
// Retries ioctl on EINTR. Treats ENODEV/EBADF on ungrab as already gone,
// still closing the fd. Returns false on genuine ungrab failures (before
// close) so lifecycle cleanup can retry; once closeFn is invoked, returns true
// (including on EIO) so the released descriptor is never retried.
inline bool releaseEvdevDevice(int fd, const CleanupSyscallOps& ops = {}) {
	if (fd < 0) return true;
	if (!ops.ioctlFn || !ops.closeFn) return false;

	int rc = 0;
	do {
		rc = ops.ioctlFn(fd, EVIOCGRAB, reinterpret_cast<void*>(0));
	} while (rc < 0 && errno == EINTR);

	if (rc < 0) {
		const int err = errno;
		if (err != ENODEV && err != EBADF) {
			return false;
		}
	}

	return detail::closeReleasedFd(fd, "evdev", ops);
}

// Destroys a uinput virtual device (UI_DEV_DESTROY) and closes its fd.
// Retries ioctl on EINTR. Always attempts close(fd) even if UI_DEV_DESTROY
// fails so the file descriptor is not leaked. Logs unexpected UI_DEV_DESTROY
// and close() failures to stderr, and returns true once closeFn is invoked
// (including on EIO) so cleanupResources() never retains a released fd for
// retry on a potentially reused fd number.
inline bool destroyUinputVirtual(int fd, const CleanupSyscallOps& ops = {}) {
	if (fd < 0) return true;
	if (!ops.ioctlFn || !ops.closeFn) return false;

	int rc = 0;
	do {
		rc = ops.ioctlFn(fd, UI_DEV_DESTROY, nullptr);
	} while (rc < 0 && errno == EINTR);

	if (rc < 0) {
		const int err = errno;
		if (err != ENODEV && err != EBADF && err != EINTR) {
			std::fprintf(stderr, "UI_DEV_DESTROY failed for fd %d: %s (%d)\n",
			             fd, std::strerror(err), err);
		}
	}

	return detail::closeReleasedFd(fd, "uinput", ops);
}

} // namespace touchpad
