#include "touchpad_cleanup.h"
#include "touchpad_lifecycle.h"

#include <atomic>
#include <cerrno>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <map>
#include <mutex>
#include <poll.h>
#include <stdexcept>
#include <sys/eventfd.h>
#include <thread>
#include <unistd.h>
#include <vector>

using namespace touchpad;

static int g_failures = 0;

#define CHECK(cond)                                                            \
	do {                                                                       \
		if (!(cond)) {                                                         \
			std::fprintf(stderr, "CHECK failed: %s (%s:%d)\n", #cond, __FILE__, \
			             __LINE__);                                            \
			g_failures++;                                                      \
		}                                                                      \
	} while (0)

#define CHECK_EQ(a, b)                                                         \
	do {                                                                       \
		auto va = (a);                                                         \
		auto vb = (b);                                                         \
		if (!(va == vb)) {                                                     \
			std::fprintf(stderr,                                               \
			             "CHECK_EQ failed: %s == %s (%lld vs %lld) (%s:%d)\n",  \
			             #a, #b, (long long)va, (long long)vb, __FILE__,       \
			             __LINE__);                                            \
			g_failures++;                                                      \
		}                                                                      \
	} while (0)

namespace {

std::mutex g_ownerMu;
std::map<const void*, int> g_releases;

bool sameOwner(const void* a, const void* b) { return a == b; }

void releaseOwner(void* token) {
	std::lock_guard<std::mutex> lk(g_ownerMu);
	g_releases[token]++;
}

int releasesOf(const void* token) {
	std::lock_guard<std::mutex> lk(g_ownerMu);
	auto it = g_releases.find(token);
	return it == g_releases.end() ? 0 : it->second;
}

TouchpadLifecycle::OwnerOps ownerOps() { return {sameOwner, releaseOwner}; }

bool isClosed(int fd) {
	return fcntl(fd, F_GETFD) == -1 && errno == EBADF;
}

struct Pipe {
	int r = -1;
	int w = -1;
};

Pipe makePipe() {
	Pipe p;
	int fds[2];
	if (pipe(fds) != 0) {
		std::perror("pipe");
		std::abort();
	}
	// Production evdev fds are O_NONBLOCK; the worker's read drain relies on it.
	fcntl(fds[0], F_SETFL, O_NONBLOCK);
	p.r = fds[0];
	p.w = fds[1];
	return p;
}

int makeEventFd() {
	int fd = eventfd(0, EFD_NONBLOCK | EFD_CLOEXEC);
	if (fd < 0) {
		std::perror("eventfd");
		std::abort();
	}
	return fd;
}

// One-device fixture: device pipe (evdev), virtual pipe (uinput), eventfd wake.
struct Fixture {
	Pipe device = makePipe();
	Pipe virt = makePipe();
	int wake = makeEventFd();
	int* owner = new int(0);
	int* otherOwner = new int(0);
	LifecycleOps ops;

	Fixture() {
		ops.scan = [this]() {
			TouchpadScanResult r;
			r.status = ScanStatus::OK;
			r.fds = {device.r};
			return r;
		};
		ops.createVirtual = [this](int) { return virt.w; };
		ops.createWake = [this]() { return wake; };
		ops.closeWake = [](int fd) { return ::close(fd) == 0; };
		ops.writeWake = [](int fd) {
			uint64_t one = 1;
			return ::write(fd, &one, sizeof(one)) ==
			       static_cast<ssize_t>(sizeof(one));
		};
		ops.releaseDevice = [](int fd) { return ::close(fd) == 0; };
		ops.destroyVirtual = [](int fd) { return ::close(fd) == 0; };
		ops.transform = [](int, const input_event& in) {
			return std::vector<input_event> {in};
		};
		// spawnWorker/joinWorker left unset: the core's default (real thread) runs.
	}
};

struct ScopedFd {
	int fd = -1;
	explicit ScopedFd(int f = -1) : fd(f) {}
	~ScopedFd() { reset(); }
	ScopedFd(const ScopedFd&) = delete;
	ScopedFd& operator=(const ScopedFd&) = delete;
	ScopedFd(ScopedFd&& other) noexcept : fd(other.fd) { other.fd = -1; }
	ScopedFd& operator=(ScopedFd&& other) noexcept {
		if (this != &other) {
			reset();
			fd = other.fd;
			other.fd = -1;
		}
		return *this;
	}
	void reset(int newFd = -1) {
		if (fd >= 0) ::close(fd);
		fd = newFd;
	}
	int get() const { return fd; }
};

bool readBackEvent(int fd, input_event& out) {
	auto* buf = reinterpret_cast<uint8_t*>(&out);
	size_t received = 0;
	for (int i = 0; i < 200 && received < sizeof(out); i++) {
		ssize_t r = ::read(fd, buf + received, sizeof(out) - received);
		if (r > 0) {
			received += static_cast<size_t>(r);
			if (received == sizeof(out)) return true;
			continue;
		}
		if (r == 0) return false;
		if (errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR) return false;
		std::this_thread::sleep_for(std::chrono::milliseconds(1));
	}
	return received == sizeof(out);
}

bool feedAndReadBack(Fixture& f, const input_event& in, input_event& out) {
	if (::write(f.device.w, &in, sizeof(in)) !=
	    static_cast<ssize_t>(sizeof(in)))
		return false;
	return readBackEvent(f.virt.r, out);
}

// ---- scan outcomes -------------------------------------------------------

void testNoDevice() {
	Fixture f;
	f.ops.scan = []() {
		return TouchpadScanResult {ScanStatus::NO_DEVICE, {}};
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::NO_DEVICE);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(life.stop(f.owner) == StopOutcome::ALREADY_STOPPED);
}

void testScanError() {
	Fixture f;
	f.ops.scan = []() {
		return TouchpadScanResult {ScanStatus::SCAN_ERROR, {}};
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::SCAN_ERROR);
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testAccessError() {
	Fixture f;
	f.ops.scan = []() {
		return TouchpadScanResult {ScanStatus::ACCESS_ERROR, {}};
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::ACCESS_ERROR);
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testScanThrows() {
	Fixture f;
	f.ops.scan = []() -> TouchpadScanResult {
		throw std::runtime_error("scanner exploded");
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::SCAN_ERROR);
	CHECK_EQ(releasesOf(f.owner), 1);
}

// ---- happy path + event forwarding --------------------------------------

void testStartStopHappyPath() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);

	input_event in {};
	in.type = EV_REL;
	in.code = REL_X;
	in.value = 5;
	input_event out {};
	CHECK(feedAndReadBack(f, in, out));
	CHECK_EQ(out.type, EV_REL);
	CHECK_EQ(out.code, REL_X);
	CHECK_EQ(out.value, 5);

	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(f.device.r));
	CHECK(isClosed(f.virt.w));
	CHECK(isClosed(f.wake));

	CHECK(life.stop(f.owner) == StopOutcome::ALREADY_STOPPED);
}

// ---- owner identity ------------------------------------------------------

void testBusyAndStaleStop() {
	Fixture f;
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);

	// A rejected start releases its never-adopted token exactly once.
	CHECK(life.start(f.otherOwner, f.ops) == StartOutcome::BUSY);
	CHECK_EQ(releasesOf(f.otherOwner), 1);
	CHECK(life.start(f.otherOwner, f.ops) == StartOutcome::BUSY);
	CHECK_EQ(releasesOf(f.otherOwner), 2);
	CHECK_EQ(releasesOf(f.owner), 0); // the active owner's token is untouched

	// A stale stop from another owner can never stop this run.
	CHECK(life.stop(f.otherOwner) == StopOutcome::NOT_OWNER);
	CHECK_EQ(releasesOf(f.otherOwner), 2); // stop releases no non-owner token

	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testStaleStopDuringStartupReturnsNotOwner() {
	Fixture f;
	std::mutex m;
	std::condition_variable cv;
	bool inScan = false;
	bool releaseScan = false;
	f.ops.scan = [&]() {
		{
			std::lock_guard<std::mutex> lk(m);
			inScan = true;
		}
		cv.notify_all();
		{
			std::unique_lock<std::mutex> lk(m);
			cv.wait(lk, [&] { return releaseScan; });
		}
		return TouchpadScanResult {ScanStatus::OK, {f.device.r}};
	};
	TouchpadLifecycle life(ownerOps());
	std::atomic<StartOutcome> startOutcome {StartOutcome::BUSY};
	std::thread starter([&] { startOutcome = life.start(f.owner, f.ops); });
	{
		std::unique_lock<std::mutex> lk(m);
		cv.wait(lk, [&] { return inScan; });
	}

	// Deterministic interleave: the start is provably inside scan (STARTING).
	CHECK(life.stop(f.otherOwner) == StopOutcome::NOT_OWNER);
	CHECK_EQ(releasesOf(f.otherOwner), 0);

	{
		std::lock_guard<std::mutex> lk(m);
		releaseScan = true;
	}
	cv.notify_all();
	starter.join();
	CHECK(startOutcome == StartOutcome::STARTED); // startup survived the stale stop

	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
}

// ---- acquisition failures ------------------------------------------------

void testVirtualCreateFailure() {
	Fixture f;
	f.ops.createVirtual = [](int) { return -1; };
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::ACQUISITION_FAILED);
	CHECK(isClosed(f.device.r)); // scan fd released by rollback
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(life.stop(f.owner) == StopOutcome::ALREADY_STOPPED);
}

void testWakeCreateFailure() {
	Fixture f;
	f.ops.createWake = []() { return -1; };
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::ACQUISITION_FAILED);
	CHECK(isClosed(f.virt.w));
	CHECK(isClosed(f.device.r));
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testSpawnFailure() {
	Fixture f;
	f.ops.spawnWorker = [](std::function<void()>) { return false; };
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::THREAD_FAILED);
	CHECK(isClosed(f.virt.w));
	CHECK(isClosed(f.device.r));
	CHECK(isClosed(f.wake));
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testSpawnThrowIsThreadFailed() {
	Fixture f;
	f.ops.spawnWorker = [](std::function<void()>) -> bool {
		throw std::runtime_error("spawn exploded");
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::THREAD_FAILED);
	CHECK(isClosed(f.virt.w));
	CHECK(isClosed(f.device.r));
	CHECK(isClosed(f.wake));
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testFdZeroIsAValidDeviceFd() {
	Fixture f;
	std::vector<int> released;
	f.ops.scan = []() {
		return TouchpadScanResult {ScanStatus::OK, {0}};
	};
	f.ops.createVirtual = [](int) { return -1; }; // fail after fd 0 accepted
	f.ops.releaseDevice = [&released](int fd) {
		released.push_back(fd);
		return true;
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::ACQUISITION_FAILED);
	CHECK_EQ(released.size(), 1u);
	CHECK_EQ(released[0], 0);
}

// ---- START_INCOMPLETE retention ------------------------------------------

void testStartIncompleteRetainsOwnerAndBlocksNewRuns() {
	Fixture f;
	Pipe device2 = makePipe();
	f.ops.scan = [&]() {
		return TouchpadScanResult {ScanStatus::OK, {f.device.r, device2.r}};
	};
	int virtualCalls = 0;
	f.ops.createVirtual = [&](int) {
		// First device succeeds, second fails: rollback must release both fds.
		return ++virtualCalls == 1 ? f.virt.w : -1;
	};
	bool failRelease = true;
	f.ops.releaseDevice = [&](int fd) {
		if (failRelease) return false;
		return ::close(fd) == 0;
	};
	f.ops.destroyVirtual = [](int fd) { return ::close(fd) == 0; };

	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::START_INCOMPLETE);
	CHECK_EQ(releasesOf(f.owner), 0); // owner retained for retry

	// No new run while cleanup is unresolved — even from another owner.
	CHECK(life.start(f.otherOwner, f.ops) == StartOutcome::BUSY);
	CHECK_EQ(releasesOf(f.otherOwner), 1); // rejected token released, owner retained

	failRelease = false;
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(f.device.r));
	CHECK(isClosed(device2.r)); // unpaired scan fd also released
}

// ---- stop-time retention + retry -----------------------------------------

void testJoinFailureRetainsThenRetryCompletes() {
	Fixture f;
	std::thread realThread;
	f.ops.spawnWorker = [&realThread](std::function<void()> main) {
		realThread = std::thread(std::move(main));
		return true;
	};
	bool failJoin = true;
	f.ops.joinWorker = [&]() {
		if (failJoin) return false;
		if (realThread.joinable()) realThread.join();
		return true;
	};

	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	CHECK(life.stop(f.owner) == StopOutcome::INCOMPLETE);
	CHECK_EQ(releasesOf(f.owner), 0); // owner + thread + records retained

	// Retried stop (e.g. from the registry obligation path) now succeeds.
	failJoin = false;
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(f.device.r));
	CHECK(isClosed(f.virt.w));
	CHECK(isClosed(f.wake));
}

void testReleaseDeviceFailureRetainsThenRetryCompletes() {
	Fixture f;
	bool failRelease = true;
	f.ops.releaseDevice = [&](int fd) {
		if (failRelease) return false;
		return ::close(fd) == 0;
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	CHECK(life.stop(f.owner) == StopOutcome::INCOMPLETE);
	CHECK_EQ(releasesOf(f.owner), 0);
	CHECK(!isClosed(f.device.r)); // retained for retry

	failRelease = false;
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(f.device.r));
}

void testDestroyVirtualCloseEioCompletesWithoutRetry() {
	Fixture f;
	int closeCalls = 0;
	CleanupSyscallOps cleanupOps;
	cleanupOps.ioctlFn = [](int, unsigned long, void*) { return 0; };
	cleanupOps.closeFn = [&](int fd) {
		closeCalls++;
		::close(fd);
		errno = EIO;
		return -1;
	};
	f.ops.destroyVirtual = [&](int fd) {
		return destroyUinputVirtual(fd, cleanupOps);
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(f.virt.w));
	CHECK_EQ(closeCalls, 1);

	CHECK(life.stop(f.owner) == StopOutcome::ALREADY_STOPPED);
	CHECK_EQ(closeCalls, 1);
}

void testDestroyVirtualCallbackFailureRetainsThenRetryCompletes() {
	Fixture f;
	bool failDestroy = true;
	f.ops.destroyVirtual = [&](int fd) {
		if (failDestroy) return false;
		return ::close(fd) == 0;
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	CHECK(life.stop(f.owner) == StopOutcome::INCOMPLETE);
	CHECK_EQ(releasesOf(f.owner), 0);
	CHECK(!isClosed(f.virt.w));

	failDestroy = false;
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(f.virt.w));
}

void testCloseWakeFailureRetainsThenRetryCompletes() {
	Fixture f;
	bool failClose = true;
	f.ops.closeWake = [&](int fd) {
		if (failClose) return false;
		return ::close(fd) == 0;
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	CHECK(life.stop(f.owner) == StopOutcome::INCOMPLETE);

	failClose = false;
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(f.wake));
}

// ---- worker wakeup -------------------------------------------------------

void testStopWakeWriteFailureStillCompletes() {
	Fixture f;
	f.ops.writeWake = [](int) { return false; };
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	// Poll backstop (1s) ends the worker even without the wake write.
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testWorkerExitsWhenAllDevicesDie() {
	Fixture f;
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	::close(f.device.w); // EOF: worker marks the device dead and exits early
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testTransformExceptionDoesNotKillWorker() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	f.ops.transform = [](int, const input_event&) -> std::vector<input_event> {
		throw std::runtime_error("transform exploded");
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	input_event in {};
	in.type = EV_KEY;
	::write(f.device.w, &in, sizeof(in)); // swallowed by the worker
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testContinuousInputDoesNotStarveStop() {
	Fixture f;
	int zeroFd = ::open("/dev/zero", O_RDONLY | O_CLOEXEC);
	CHECK(zeroFd >= 0);
	f.ops.scan = [=]() {
		return TouchpadScanResult {ScanStatus::OK, {zeroFd}};
	};
	std::atomic<int> drained {0};
	f.ops.transform = [&](int, const input_event&) {
		drained.fetch_add(1, std::memory_order_relaxed);
		return std::vector<input_event> {};
	};
	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);
	auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(5);
	while (drained.load(std::memory_order_relaxed) == 0 &&
	       std::chrono::steady_clock::now() < deadline)
		std::this_thread::yield();
	CHECK(drained.load(std::memory_order_relaxed) > 0);
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(zeroFd));
}

// ---- virtual write error handling (Finding #2) ---------------------------

void testVirtualShortWriteCompletesRemainingBytes() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	std::atomic<int> writeCalls {0};
	f.ops.writeVirtual = [&](int fd, const void* buf, size_t len) -> ssize_t {
		int call = writeCalls.fetch_add(1, std::memory_order_relaxed);
		size_t chunk = (call == 0) ? 5 : (call == 1 ? 7 : len);
		if (chunk > len) chunk = len;
		return ::write(fd, buf, chunk);
	};

	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);

	input_event in {};
	in.type = EV_ABS;
	in.code = ABS_MT_POSITION_X;
	in.value = 1234;
	input_event out {};
	CHECK(feedAndReadBack(f, in, out));
	CHECK_EQ(out.type, EV_ABS);
	CHECK_EQ(out.code, ABS_MT_POSITION_X);
	CHECK_EQ(out.value, 1234);
	CHECK(writeCalls.load(std::memory_order_relaxed) >= 3);

	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
}

void testVirtualWriteEintrAndEagainRecover() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	std::atomic<int> callNum {0};
	f.ops.writeVirtual = [&](int fd, const void* buf, size_t len) -> ssize_t {
		int c = callNum.fetch_add(1, std::memory_order_relaxed);
		if (c == 0) {
			errno = EINTR;
			return -1;
		}
		if (c == 1) {
			return ::write(fd, buf, len > 8 ? 8 : len);
		}
		if (c == 2 || c == 3) {
			errno = EAGAIN;
			return -1;
		}
		return ::write(fd, buf, len);
	};

	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);

	input_event in1 {};
	in1.type = EV_REL;
	in1.code = REL_Y;
	in1.value = -42;
	input_event out1 {};
	CHECK(feedAndReadBack(f, in1, out1));
	CHECK_EQ(out1.type, EV_REL);
	CHECK_EQ(out1.code, REL_Y);
	CHECK_EQ(out1.value, -42);

	// Device must remain alive after recovering from EINTR/EAGAIN.
	input_event in2 {};
	in2.type = EV_SYN;
	in2.code = SYN_REPORT;
	in2.value = 0;
	input_event out2 {};
	CHECK(feedAndReadBack(f, in2, out2));
	CHECK_EQ(out2.type, EV_SYN);

	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
}

void testVirtualWriteEagainExhaustionMarksDeviceDead() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	std::atomic<int> callNum {0};
	std::atomic<bool> sawSecondRead {false};
	f.ops.transform = [&](int, const input_event& in) {
		if (in.value == 77) sawSecondRead.store(true, std::memory_order_relaxed);
		return std::vector<input_event> {in};
	};
	f.ops.writeVirtual = [&](int, const void*, size_t) -> ssize_t {
		callNum.fetch_add(1, std::memory_order_relaxed);
		errno = EAGAIN;
		return -1;
	};

	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);

	input_event first {};
	first.type = EV_REL;
	first.code = REL_X;
	first.value = 99;
	CHECK(::write(f.device.w, &first, sizeof(first)) ==
	      static_cast<ssize_t>(sizeof(first)));

	// Wait until EAGAIN retries are exhausted (1 initial + 5 retries = 6 calls).
	auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(2);
	while (callNum.load(std::memory_order_relaxed) < 6 &&
	       std::chrono::steady_clock::now() < deadline) {
		std::this_thread::sleep_for(std::chrono::milliseconds(1));
	}
	CHECK_EQ(callNum.load(std::memory_order_relaxed), 6);

	// Subsequent event must not trigger further writes because the device is dead.
	input_event second {};
	second.type = EV_REL;
	second.code = REL_Y;
	second.value = 77;
	::write(f.device.w, &second, sizeof(second));
	std::this_thread::sleep_for(std::chrono::milliseconds(30));
	CHECK_EQ(callNum.load(std::memory_order_relaxed), 6);
	CHECK(!sawSecondRead.load(std::memory_order_relaxed));

	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
}

void testVirtualWriteMidPacketEagainUnrecoverableMarksDead() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	std::atomic<int> callNum {0};
	std::atomic<bool> sawSecondRead {false};
	f.ops.transform = [&](int, const input_event& in) {
		if (in.value == 2) sawSecondRead.store(true, std::memory_order_relaxed);
		return std::vector<input_event> {in};
	};
	f.ops.writeVirtual = [&](int, const void*, size_t len) -> ssize_t {
		int c = callNum.fetch_add(1, std::memory_order_relaxed);
		if (c == 0) {
			return static_cast<ssize_t>(len > 8 ? 8 : len); // partial write
		}
		errno = EAGAIN;
		return -1;
	};

	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);

	input_event ev1 {};
	ev1.type = EV_REL;
	ev1.value = 1;
	CHECK(::write(f.device.w, &ev1, sizeof(ev1)) == static_cast<ssize_t>(sizeof(ev1)));

	// Wait for partial write + EAGAIN exhaustion (1 + 6 = 7 calls).
	auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(2);
	while (callNum.load(std::memory_order_relaxed) < 7 &&
	       std::chrono::steady_clock::now() < deadline) {
		std::this_thread::sleep_for(std::chrono::milliseconds(1));
	}
	int callsAfterDeath = callNum.load(std::memory_order_relaxed);
	CHECK_EQ(callsAfterDeath, 7);

	// Writing another input event must not trigger further writes on the dead device.
	input_event ev2 {};
	ev2.type = EV_REL;
	ev2.value = 2;
	::write(f.device.w, &ev2, sizeof(ev2));
	std::this_thread::sleep_for(std::chrono::milliseconds(30));
	CHECK_EQ(callNum.load(std::memory_order_relaxed), 7);
	CHECK(!sawSecondRead.load(std::memory_order_relaxed));

	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
}

void testVirtualWriteFatalEpipeMarksDeviceDead() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	std::atomic<int> writeCalls {0};
	f.ops.transform = [](int, const input_event& in) {
		// Emit two events per input so we verify the second is not written after EPIPE.
		return std::vector<input_event> {in, in};
	};
	f.ops.writeVirtual = [&](int, const void*, size_t) -> ssize_t {
		writeCalls.fetch_add(1, std::memory_order_relaxed);
		errno = EPIPE;
		return -1;
	};

	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);

	input_event in {};
	in.type = EV_KEY;
	in.code = BTN_LEFT;
	in.value = 1;
	CHECK(::write(f.device.w, &in, sizeof(in)) == static_cast<ssize_t>(sizeof(in)));

	auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(2);
	while (writeCalls.load(std::memory_order_relaxed) == 0 &&
	       std::chrono::steady_clock::now() < deadline) {
		std::this_thread::sleep_for(std::chrono::milliseconds(1));
	}
	// Give worker a moment to exit/settle, then send another event.
	std::this_thread::sleep_for(std::chrono::milliseconds(20));
	::write(f.device.w, &in, sizeof(in));
	std::this_thread::sleep_for(std::chrono::milliseconds(20));

	CHECK_EQ(writeCalls.load(std::memory_order_relaxed), 1);
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	CHECK_EQ(releasesOf(f.owner), 1);
}

void testVirtualWriteEintrExitsOnStop() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	std::atomic<int> eintrCalls {0};
	f.ops.writeVirtual = [&](int, const void*, size_t) -> ssize_t {
		eintrCalls.fetch_add(1, std::memory_order_relaxed);
		std::this_thread::sleep_for(std::chrono::milliseconds(1));
		errno = EINTR;
		return -1;
	};

	TouchpadLifecycle life(ownerOps());
	CHECK(life.start(f.owner, f.ops) == StartOutcome::STARTED);

	input_event in {};
	in.type = EV_REL;
	in.code = REL_X;
	in.value = 1;
	CHECK(::write(f.device.w, &in, sizeof(in)) == static_cast<ssize_t>(sizeof(in)));

	auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(2);
	while (eintrCalls.load(std::memory_order_relaxed) == 0 &&
	       std::chrono::steady_clock::now() < deadline) {
		std::this_thread::sleep_for(std::chrono::milliseconds(1));
	}
	CHECK(eintrCalls.load(std::memory_order_relaxed) > 0);

	auto t0 = std::chrono::steady_clock::now();
	CHECK(life.stop(f.owner) == StopOutcome::COMPLETED);
	auto elapsed = std::chrono::steady_clock::now() - t0;
	CHECK(elapsed < std::chrono::milliseconds(1000));
	CHECK_EQ(releasesOf(f.owner), 1);
}

// ---- cleanup helpers (Finding #4) ----------------------------------------

void testCloseWakeFdSemantics() {
	int closeCalls = 0;
	int errToReturn = 0;
	int rcToReturn = 0;
	CleanupSyscallOps ops;
	ops.closeFn = [&](int) {
		closeCalls++;
		errno = errToReturn;
		return rcToReturn;
	};

	CHECK(closeWakeFd(-1, ops));
	CHECK_EQ(closeCalls, 0);

	rcToReturn = 0;
	CHECK(closeWakeFd(10, ops));
	CHECK_EQ(closeCalls, 1);

	// EINTR on Linux close() must NOT retry close(); fd is already closed.
	closeCalls = 0;
	rcToReturn = -1;
	errToReturn = EINTR;
	CHECK(closeWakeFd(10, ops));
	CHECK_EQ(closeCalls, 1);

	// EBADF means already closed / invalid -> returns true.
	closeCalls = 0;
	errToReturn = EBADF;
	CHECK(closeWakeFd(10, ops));
	CHECK_EQ(closeCalls, 1);

	// EIO on close() still releases the descriptor -> returns true (no retry).
	closeCalls = 0;
	errToReturn = EIO;
	CHECK(closeWakeFd(10, ops));
	CHECK_EQ(closeCalls, 1);
}

void testReleaseEvdevDeviceSemantics() {
	int ioctlCalls = 0;
	int closeCalls = 0;
	CleanupSyscallOps ops;

	// Happy path + EINTR retry on ioctl.
	ops.ioctlFn = [&](int, unsigned long req, void* arg) {
		CHECK_EQ(req, static_cast<unsigned long>(EVIOCGRAB));
		CHECK(arg == nullptr);
		ioctlCalls++;
		if (ioctlCalls <= 2) {
			errno = EINTR;
			return -1;
		}
		return 0;
	};
	ops.closeFn = [&](int) {
		closeCalls++;
		return 0;
	};
	CHECK(releaseEvdevDevice(12, ops));
	CHECK_EQ(ioctlCalls, 3);
	CHECK_EQ(closeCalls, 1);

	// ENODEV on ungrab still closes fd and returns true.
	ioctlCalls = 0;
	closeCalls = 0;
	ops.ioctlFn = [&](int, unsigned long, void*) {
		ioctlCalls++;
		errno = ENODEV;
		return -1;
	};
	CHECK(releaseEvdevDevice(12, ops));
	CHECK_EQ(ioctlCalls, 1);
	CHECK_EQ(closeCalls, 1);

	// Real ioctl failure (EIO) returns false.
	ioctlCalls = 0;
	closeCalls = 0;
	ops.ioctlFn = [&](int, unsigned long, void*) {
		ioctlCalls++;
		errno = EIO;
		return -1;
	};
	CHECK(!releaseEvdevDevice(12, ops));
	CHECK_EQ(ioctlCalls, 1);
	CHECK_EQ(closeCalls, 0);

	// ioctl succeeds, close fails with EIO -> descriptor is released -> returns true.
	ops.ioctlFn = [&](int, unsigned long, void*) { return 0; };
	ops.closeFn = [&](int) {
		closeCalls++;
		errno = EIO;
		return -1;
	};
	CHECK(releaseEvdevDevice(12, ops));
	CHECK_EQ(closeCalls, 1);
}

void testDestroyUinputVirtualSemantics() {
	int ioctlCalls = 0;
	int closeCalls = 0;
	CleanupSyscallOps ops;

	// EINTR retry on UI_DEV_DESTROY + clean close.
	ops.ioctlFn = [&](int, unsigned long req, void*) {
		CHECK_EQ(req, static_cast<unsigned long>(UI_DEV_DESTROY));
		ioctlCalls++;
		if (ioctlCalls == 1) {
			errno = EINTR;
			return -1;
		}
		return 0;
	};
	ops.closeFn = [&](int) {
		closeCalls++;
		return 0;
	};
	CHECK(destroyUinputVirtual(15, ops));
	CHECK_EQ(ioctlCalls, 2);
	CHECK_EQ(closeCalls, 1);

	// UI_DEV_DESTROY fails with EIO, close(fd) succeeds: close(fd) MUST be called,
	// and return true so the already-closed fd is not retained for retry.
	ioctlCalls = 0;
	closeCalls = 0;
	ops.ioctlFn = [&](int, unsigned long, void*) {
		ioctlCalls++;
		errno = EIO;
		return -1;
	};
	ops.closeFn = [&](int) {
		closeCalls++;
		return 0;
	};
	CHECK(destroyUinputVirtual(15, ops));
	CHECK_EQ(ioctlCalls, 1);
	CHECK_EQ(closeCalls, 1);

	// UI_DEV_DESTROY fails with EIO AND close(fd) fails with EIO -> fd is released -> returns true.
	ioctlCalls = 0;
	closeCalls = 0;
	ops.closeFn = [&](int) {
		closeCalls++;
		errno = EIO;
		return -1;
	};
	CHECK(destroyUinputVirtual(15, ops));
	CHECK_EQ(ioctlCalls, 1);
	CHECK_EQ(closeCalls, 1);

	// UI_DEV_DESTROY succeeds, close fails with EIO -> fd is released -> returns true.
	closeCalls = 0;
	ops.ioctlFn = [&](int, unsigned long, void*) { return 0; };
	ops.closeFn = [&](int) {
		closeCalls++;
		errno = EIO;
		return -1;
	};
	CHECK(destroyUinputVirtual(15, ops));
	CHECK_EQ(closeCalls, 1);

	// EBADF / ENODEV on destroy + EBADF on close -> returns true.
	closeCalls = 0;
	ops.ioctlFn = [&](int, unsigned long, void*) {
		errno = ENODEV;
		return -1;
	};
	ops.closeFn = [&](int) {
		closeCalls++;
		errno = EBADF;
		return -1;
	};
	CHECK(destroyUinputVirtual(15, ops));
	CHECK_EQ(closeCalls, 1);
}

// ---- destructor ----------------------------------------------------------

void testDestructorJoinsRunningWorker() {
	Fixture f;
	auto* life = new TouchpadLifecycle(ownerOps());
	CHECK(life->start(f.owner, f.ops) == StartOutcome::STARTED);
	delete life; // must join: a joinable std::thread would terminate here
	CHECK_EQ(releasesOf(f.owner), 1);
	CHECK(isClosed(f.device.r));
	CHECK(isClosed(f.virt.w));
	CHECK(isClosed(f.wake));
}

void testWorkerInvokesResyncAfterSynDroppedReport() {
	Fixture f;
	ScopedFd devWrite(f.device.w);
	ScopedFd virtRead(f.virt.r);
	TouchpadLifecycle lc(ownerOps());

	std::mutex resyncMu;
	std::condition_variable resyncCv;
	int resyncCalls = 0;
	int resyncIndex = -1;
	int resyncFd = -1;

	f.ops.transform = [](int, const input_event&) {
		return std::vector<input_event>{};
	};
	f.ops.resyncAfterDrop = [&](int index, int fd) {
		{
			std::lock_guard<std::mutex> lk(resyncMu);
			resyncCalls++;
			resyncIndex = index;
			resyncFd = fd;
		}
		resyncCv.notify_all();
		input_event slotEv {};
		slotEv.type = EV_ABS;
		slotEv.code = ABS_MT_SLOT;
		slotEv.value = 1;
		input_event synEv {};
		synEv.type = EV_SYN;
		synEv.code = SYN_REPORT;
		return std::vector<input_event>{slotEv, synEv};
	};

	CHECK_EQ(static_cast<int>(lc.start(f.owner, f.ops)),
	         static_cast<int>(StartOutcome::STARTED));

	input_event evs[3] {};
	evs[0].type = EV_SYN;
	evs[0].code = SYN_DROPPED;
	evs[1].type = EV_ABS;
	evs[1].code = ABS_X;
	evs[1].value = 123;
	evs[2].type = EV_SYN;
	evs[2].code = SYN_REPORT;

	CHECK_EQ(::write(f.device.w, evs, sizeof(evs)),
	         static_cast<ssize_t>(sizeof(evs)));

	{
		std::unique_lock<std::mutex> lk(resyncMu);
		const bool signaled = resyncCv.wait_for(
		    lk, std::chrono::milliseconds(1000),
		    [&]() { return resyncCalls == 1; });
		CHECK(signaled);
		if (signaled) {
			CHECK_EQ(resyncIndex, 0);
			CHECK_EQ(resyncFd, f.device.r);
		}
	}

	input_event out1 {};
	input_event out2 {};
	CHECK(readBackEvent(f.virt.r, out1));
	CHECK_EQ(out1.type, EV_ABS);
	CHECK_EQ(out1.code, ABS_MT_SLOT);
	CHECK_EQ(out1.value, 1);
	CHECK(readBackEvent(f.virt.r, out2));
	CHECK_EQ(out2.type, EV_SYN);
	CHECK_EQ(out2.code, SYN_REPORT);

	CHECK_EQ(static_cast<int>(lc.stop(f.owner)),
	         static_cast<int>(StopOutcome::COMPLETED));
	delete f.owner;
	delete f.otherOwner;
}

} // namespace

int main() {
	testNoDevice();
	testScanError();
	testAccessError();
	testScanThrows();
	testStartStopHappyPath();
	testBusyAndStaleStop();
	testStaleStopDuringStartupReturnsNotOwner();
	testVirtualCreateFailure();
	testWakeCreateFailure();
	testSpawnFailure();
	testSpawnThrowIsThreadFailed();
	testFdZeroIsAValidDeviceFd();
	testStartIncompleteRetainsOwnerAndBlocksNewRuns();
	testJoinFailureRetainsThenRetryCompletes();
	testReleaseDeviceFailureRetainsThenRetryCompletes();
	testDestroyVirtualCloseEioCompletesWithoutRetry();
	testDestroyVirtualCallbackFailureRetainsThenRetryCompletes();
	testCloseWakeFailureRetainsThenRetryCompletes();
	testStopWakeWriteFailureStillCompletes();
	testWorkerExitsWhenAllDevicesDie();
	testTransformExceptionDoesNotKillWorker();
	testContinuousInputDoesNotStarveStop();
	testVirtualShortWriteCompletesRemainingBytes();
	testVirtualWriteEintrAndEagainRecover();
	testVirtualWriteEagainExhaustionMarksDeviceDead();
	testVirtualWriteMidPacketEagainUnrecoverableMarksDead();
	testVirtualWriteFatalEpipeMarksDeviceDead();
	testVirtualWriteEintrExitsOnStop();
	testCloseWakeFdSemantics();
	testReleaseEvdevDeviceSemantics();
	testDestroyUinputVirtualSemantics();
	testDestructorJoinsRunningWorker();
	testWorkerInvokesResyncAfterSynDroppedReport();

	if (g_failures != 0) {
		std::fprintf(stderr, "%d check(s) FAILED\n", g_failures);
		return 1;
	}
	std::printf("touchpad_lifecycle_host_tests: all checks passed\n");
	return 0;
}
