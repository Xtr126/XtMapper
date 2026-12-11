#pragma once

#include <cerrno>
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

// Closes a wake eventfd/pipe.
// On Linux, close() always closes the file descriptor even when it returns -1
// with errno == EINTR; retrying close() on EINTR risks closing an fd that was
// concurrently reused by another thread. EBADF means the fd is already closed.
inline bool closeWakeFd(int fd, const CleanupSyscallOps& ops = {}) {
	if (fd < 0) return true;
	if (!ops.closeFn) return false;
	if (ops.closeFn(fd) == 0) return true;
	const int err = errno;
	return err == EINTR || err == EBADF;
}

// Ungrabs an evdev device (EVIOCGRAB = 0) and closes its file descriptor.
// Retries ioctl on EINTR. Treats ENODEV/EBADF on ungrab as already gone,
// still closing the fd. Returns false on genuine ungrab or close failures
// so lifecycle cleanup can retry.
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

	if (ops.closeFn(fd) == 0) return true;
	const int closeErr = errno;
	return closeErr == EINTR || closeErr == EBADF;
}

// Destroys a uinput virtual device (UI_DEV_DESTROY) and closes its fd.
// Retries ioctl on EINTR. Always attempts close(fd) even if UI_DEV_DESTROY
// fails so the file descriptor is not leaked. Returns false if either
// UI_DEV_DESTROY or close fails with a real error (excluding already-gone
// ENODEV/EBADF or Linux close EINTR).
inline bool destroyUinputVirtual(int fd, const CleanupSyscallOps& ops = {}) {
	if (fd < 0) return true;
	if (!ops.ioctlFn || !ops.closeFn) return false;

	int rc = 0;
	do {
		rc = ops.ioctlFn(fd, UI_DEV_DESTROY, nullptr);
	} while (rc < 0 && errno == EINTR);

	bool destroyOk = (rc == 0);
	if (!destroyOk) {
		const int err = errno;
		destroyOk = (err == ENODEV || err == EBADF);
	}

	bool closeOk = (ops.closeFn(fd) == 0);
	if (!closeOk) {
		const int closeErr = errno;
		closeOk = (closeErr == EINTR || closeErr == EBADF);
	}

	return destroyOk && closeOk;
}

} // namespace touchpad
