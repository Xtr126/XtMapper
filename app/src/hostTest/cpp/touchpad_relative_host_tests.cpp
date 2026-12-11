#include "touchpad_relative_core.h"

#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fcntl.h>
#include <linux/input-event-codes.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <vector>

using namespace touchpad_relative;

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

input_event makeEvent(uint16_t type, uint16_t code, int32_t value) {
	input_event ev {};
	ev.type = type;
	ev.code = code;
	ev.value = value;
	return ev;
}

input_event synReport() { return makeEvent(EV_SYN, SYN_REPORT, 0); }
input_event synDropped() { return makeEvent(EV_SYN, SYN_DROPPED, 0); }

// ---- Packet boundary & relativeTransform tests ---------------------------

void testSeedAndMultiEventPacketBoundaries() {
	RelativeTransformer t;

	// Initial touch down + seed X, Y + SYN_REPORT should emit nothing.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 100)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 200)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// Next packet: ABS_X + ABS_Y + SYN_REPORT -> single packet {REL_X, REL_Y, SYN_REPORT}.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 115)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 190)).empty());

	auto pkt = t.transform(0, synReport());
	CHECK_EQ(pkt.size(), size_t{3});
	if (pkt.size() == 3) {
		CHECK_EQ(pkt[0].type, EV_REL);
		CHECK_EQ(pkt[0].code, REL_X);
		CHECK_EQ(pkt[0].value, 15);
		CHECK_EQ(pkt[1].type, EV_REL);
		CHECK_EQ(pkt[1].code, REL_Y);
		CHECK_EQ(pkt[1].value, -10);
		CHECK_EQ(pkt[2].type, EV_SYN);
		CHECK_EQ(pkt[2].code, SYN_REPORT);
	}

	// Empty SYN_REPORT should not emit a spurious sync.
	CHECK(t.transform(0, synReport()).empty());
}

void testBtnTouchAndKeyForwardingPacket() {
	RelativeTransformer t;

	// BTN_TOUCH + ABS_X (seeded) + SYN_REPORT -> nothing emitted.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 50)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// BTN_TOUCH + BTN_MOUSE + SYN_REPORT -> {BTN_MOUSE, SYN_REPORT}.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_MOUSE, 1)).empty());
	auto pkt = t.transform(0, synReport());
	CHECK_EQ(pkt.size(), size_t{2});
	if (pkt.size() == 2) {
		CHECK_EQ(pkt[0].type, EV_KEY);
		CHECK_EQ(pkt[0].code, BTN_MOUSE);
		CHECK_EQ(pkt[0].value, 1);
		CHECK_EQ(pkt[1].type, EV_SYN);
		CHECK_EQ(pkt[1].code, SYN_REPORT);
	}

	// Lift finger and re-touch: baseline must re-seed without a jump.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 0)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// ABS_X while touch is up must be ignored.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 500)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// New touch down at 300 seeds baseline cleanly.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 300)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// Move to 312 -> delta is +12, not +262.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 312)).empty());
	auto pkt2 = t.transform(0, synReport());
	CHECK_EQ(pkt2.size(), size_t{2});
	if (pkt2.size() == 2) {
		CHECK_EQ(pkt2[0].type, EV_REL);
		CHECK_EQ(pkt2[0].code, REL_X);
		CHECK_EQ(pkt2[0].value, 12);
		CHECK_EQ(pkt2[1].type, EV_SYN);
		CHECK_EQ(pkt2[1].code, SYN_REPORT);
	}
}

void testMultipleDevicesAndNegativeIndexBounds() {
	RelativeTransformer t;

	// Negative indices must be safely ignored.
	CHECK(t.transform(-1, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(-1, makeEvent(EV_ABS, ABS_X, 100)).empty());
	CHECK(t.transform(-42, makeEvent(EV_KEY, BTN_MOUSE, 1)).empty());
	CHECK(t.transform(-1, synReport()).empty());

	// Seed device 0 and device 1 independently.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 100)).empty());
	CHECK(t.transform(0, synReport()).empty());

	CHECK(t.transform(1, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(1, makeEvent(EV_ABS, ABS_X, 500)).empty());
	CHECK(t.transform(1, synReport()).empty());

	// Interleave events from device 0 and device 1.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 105)).empty());
	CHECK(t.transform(1, makeEvent(EV_ABS, ABS_X, 490)).empty());

	auto pkt1 = t.transform(1, synReport());
	CHECK_EQ(pkt1.size(), size_t{2});
	if (pkt1.size() == 2) {
		CHECK_EQ(pkt1[0].code, REL_X);
		CHECK_EQ(pkt1[0].value, -10);
		CHECK_EQ(pkt1[1].code, SYN_REPORT);
	}

	auto pkt0 = t.transform(0, synReport());
	CHECK_EQ(pkt0.size(), size_t{2});
	if (pkt0.size() == 2) {
		CHECK_EQ(pkt0[0].code, REL_X);
		CHECK_EQ(pkt0[0].value, 5);
		CHECK_EQ(pkt0[1].code, SYN_REPORT);
	}
}

void testSynDroppedAndRecovery() {
	RelativeTransformer t;

	// Seed device 0 and device 1.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 100)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 200)).empty());
	CHECK(t.transform(0, synReport()).empty());

	CHECK(t.transform(1, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(1, makeEvent(EV_ABS, ABS_X, 300)).empty());
	CHECK(t.transform(1, synReport()).empty());

	// Start a packet on device 0, then hit SYN_DROPPED mid-packet.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 120)).empty());
	CHECK(t.transform(0, synDropped()).empty());

	// All subsequent events on device 0 must be ignored until SYN_REPORT.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 220)).empty());
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_MOUSE, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 999)).empty());
	CHECK(t.transform(0, synDropped()).empty());

	// Device 1 must remain unaffected by device 0's SYN_DROPPED.
	CHECK(t.transform(1, makeEvent(EV_ABS, ABS_X, 310)).empty());
	auto pkt1 = t.transform(1, synReport());
	CHECK_EQ(pkt1.size(), size_t{2});
	if (pkt1.size() == 2) {
		CHECK_EQ(pkt1[0].value, 10);
		CHECK_EQ(pkt1[1].code, SYN_REPORT);
	}

	// Next SYN_REPORT on device 0 exits dropped state without emitting stale events.
	CHECK(t.transform(0, synReport()).empty());

	// Because touchDown/hasX/hasY were invalidated, ABS_X without BTN_TOUCH(1) is ignored.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 150)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// Re-establish touch and seed after recovery.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 400)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 500)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// Next motion packet uses the new post-recovery baseline.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 407)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 503)).empty());
	auto recovered = t.transform(0, synReport());
	CHECK_EQ(recovered.size(), size_t{3});
	if (recovered.size() == 3) {
		CHECK_EQ(recovered[0].code, REL_X);
		CHECK_EQ(recovered[0].value, 7);
		CHECK_EQ(recovered[1].code, REL_Y);
		CHECK_EQ(recovered[1].value, 3);
		CHECK_EQ(recovered[2].type, EV_SYN);
		CHECK_EQ(recovered[2].code, SYN_REPORT);
	}
}

// ---- SetupUinputDevice tests ---------------------------------------------

struct IoctlCall {
	unsigned long request;
	uintptr_t arg;
};

struct UinputMock {
	int openReturnFd = 42;
	int openCalls = 0;
	int closeCalls = 0;
	int lastClosedFd = -1;
	int failOnIoctlIndex = -1; // 0-based index of ioctl call to fail
	std::vector<IoctlCall> ioctls;
	uinput_setup capturedSetup {};
	bool hasCapturedSetup = false;

	UinputOps ops() {
		UinputOps o;
		o.open = [this](const char* path, int flags) -> int {
			openCalls++;
			CHECK(std::strcmp(path, "/dev/uinput") == 0);
			CHECK_EQ(flags, O_WRONLY | O_NONBLOCK);
			return openReturnFd;
		};
		o.ioctl = [this](int fd, unsigned long request, uintptr_t arg) -> int {
			CHECK_EQ(fd, openReturnFd);
			int idx = static_cast<int>(ioctls.size());
			ioctls.push_back({request, arg});
			if (request == UI_DEV_SETUP && arg != 0) {
				capturedSetup = *reinterpret_cast<const uinput_setup*>(arg);
				hasCapturedSetup = true;
			}
			if (idx == failOnIoctlIndex) return -1;
			return 0;
		};
		o.close = [this](int fd) -> int {
			closeCalls++;
			lastClosedFd = fd;
			return 0;
		};
		return o;
	}
};

void testSetupUinputSuccess() {
	UinputMock mock;
	mock.openReturnFd = 0; // fd 0 is valid!
	int fd = SetupUinputDevice(mock.ops());
	CHECK_EQ(fd, 0);
	CHECK_EQ(mock.openCalls, 1);
	CHECK_EQ(mock.closeCalls, 0);
	CHECK_EQ(mock.ioctls.size(), size_t{9});
	if (mock.ioctls.size() == 9) {
		CHECK_EQ(mock.ioctls[0].request, static_cast<unsigned long>(UI_SET_EVBIT));
		CHECK_EQ(mock.ioctls[0].arg, static_cast<uintptr_t>(EV_KEY));
		CHECK_EQ(mock.ioctls[1].request, static_cast<unsigned long>(UI_SET_EVBIT));
		CHECK_EQ(mock.ioctls[1].arg, static_cast<uintptr_t>(EV_REL));
		CHECK_EQ(mock.ioctls[2].request, static_cast<unsigned long>(UI_SET_KEYBIT));
		CHECK_EQ(mock.ioctls[2].arg, static_cast<uintptr_t>(BTN_MOUSE));
		CHECK_EQ(mock.ioctls[3].request, static_cast<unsigned long>(UI_SET_KEYBIT));
		CHECK_EQ(mock.ioctls[3].arg, static_cast<uintptr_t>(BTN_RIGHT));
		CHECK_EQ(mock.ioctls[4].request, static_cast<unsigned long>(UI_SET_KEYBIT));
		CHECK_EQ(mock.ioctls[4].arg, static_cast<uintptr_t>(BTN_MIDDLE));
		CHECK_EQ(mock.ioctls[5].request, static_cast<unsigned long>(UI_SET_RELBIT));
		CHECK_EQ(mock.ioctls[5].arg, static_cast<uintptr_t>(REL_X));
		CHECK_EQ(mock.ioctls[6].request, static_cast<unsigned long>(UI_SET_RELBIT));
		CHECK_EQ(mock.ioctls[6].arg, static_cast<uintptr_t>(REL_Y));
		CHECK_EQ(mock.ioctls[7].request, static_cast<unsigned long>(UI_DEV_SETUP));
		CHECK_EQ(mock.ioctls[8].request, static_cast<unsigned long>(UI_DEV_CREATE));
	}
	CHECK(mock.hasCapturedSetup);
	CHECK(std::strcmp(mock.capturedSetup.name, x_virtual_mouse) == 0);
	CHECK_EQ(mock.capturedSetup.id.version, 1);
	CHECK_EQ(mock.capturedSetup.id.bustype, BUS_VIRTUAL);
	CHECK_EQ(mock.capturedSetup.id.vendor, 0x1234);
	CHECK_EQ(mock.capturedSetup.id.product, 0x5678);
}

void testSetupUinputOpenFailure() {
	UinputMock mock;
	mock.openReturnFd = -1;
	int fd = SetupUinputDevice(mock.ops());
	CHECK_EQ(fd, -1);
	CHECK_EQ(mock.openCalls, 1);
	CHECK_EQ(mock.ioctls.size(), size_t{0});
	CHECK_EQ(mock.closeCalls, 0);
}

void testSetupUinputFailsAtEveryIoctlStep() {
	// Indices 0..8 correspond to:
	// 0: UI_SET_EVBIT (EV_KEY)
	// 1: UI_SET_EVBIT (EV_REL)
	// 2: UI_SET_KEYBIT (BTN_MOUSE)
	// 3: UI_SET_KEYBIT (BTN_RIGHT)
	// 4: UI_SET_KEYBIT (BTN_MIDDLE)
	// 5: UI_SET_RELBIT (REL_X)
	// 6: UI_SET_RELBIT (REL_Y)
	// 7: UI_DEV_SETUP
	// 8: UI_DEV_CREATE
	for (int failIdx = 0; failIdx < 9; failIdx++) {
		UinputMock mock;
		mock.openReturnFd = 17;
		mock.failOnIoctlIndex = failIdx;
		int fd = SetupUinputDevice(mock.ops());
		CHECK_EQ(fd, -1);
		CHECK_EQ(mock.openCalls, 1);
		CHECK_EQ(mock.ioctls.size(), static_cast<size_t>(failIdx + 1));
		CHECK_EQ(mock.closeCalls, 1);
		CHECK_EQ(mock.lastClosedFd, 17);
	}
}

void testSynDroppedResyncWhileFingerDown() {
	RelativeTransformer t;

	// Finger goes down and establishes baseline at (100, 200).
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 100)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 200)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// SYN_DROPPED arrives, followed by SYN_REPORT.
	CHECK(t.transform(0, synDropped()).empty());
	CHECK(t.transform(0, synReport()).empty());

	// Query device state: BTN_TOUCH is still down; EVIOCGABS must NOT be called.
	RelativeTransformer::StateQueryOps qops;
	int keyCalls = 0;
	int absCalls = 0;
	qops.ioctl = [&](int fd, unsigned long req, void* arg) -> int {
		CHECK_EQ(fd, 55);
		if (req == EVIOCGKEY((KEY_MAX / 8) + 1)) {
			keyCalls++;
			if (keyCalls == 1) {
				errno = EINTR;
				return -1;
			}
			auto* bits = static_cast<uint8_t*>(arg);
			bits[BTN_TOUCH / 8] |= static_cast<uint8_t>(1u << (BTN_TOUCH % 8));
			return 0;
		}
		if (req == EVIOCGABS(ABS_X) || req == EVIOCGABS(ABS_Y)) {
			absCalls++;
		}
		return -1;
	};
	auto resyncEvents = t.resyncFromDevice(0, 55, qops);
	CHECK(resyncEvents.empty());
	CHECK_EQ(keyCalls, 2);
	CHECK_EQ(absCalls, 0);

	// First post-recovery ABS_X/ABS_Y seeds the baseline without emitting deltas.
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 350)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 420)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// Next ABS_X/ABS_Y emits accurate relative deltas from (350, 420).
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 362)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_Y, 415)).empty());
	auto pkt = t.transform(0, synReport());
	CHECK_EQ(pkt.size(), size_t{3});
	if (pkt.size() == 3) {
		CHECK_EQ(pkt[0].code, REL_X);
		CHECK_EQ(pkt[0].value, 12);
		CHECK_EQ(pkt[1].code, REL_Y);
		CHECK_EQ(pkt[1].value, -5);
		CHECK_EQ(pkt[2].code, SYN_REPORT);
	}
}

void testSynDroppedResyncWhenFingerLiftedOrQueryFails() {
	RelativeTransformer t;
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 100)).empty());
	CHECK(t.transform(0, synReport()).empty());

	CHECK(t.transform(0, synDropped()).empty());
	CHECK(t.transform(0, synReport()).empty());

	// Finger was lifted during drop (BTN_TOUCH bit = 0).
	RelativeTransformer::StateQueryOps qopsUp;
	qopsUp.ioctl = [](int, unsigned long req, void* arg) -> int {
		if (req == EVIOCGKEY((KEY_MAX / 8) + 1)) {
			std::memset(arg, 0, (KEY_MAX / 8) + 1);
			return 0;
		}
		return -1;
	};
	CHECK(t.resyncFromDevice(0, 55, qopsUp).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 120)).empty());
	CHECK(t.transform(0, synReport()).empty());

	// EVIOCGKEY failure falls back safely to touchDown = false.
	CHECK(t.transform(0, makeEvent(EV_KEY, BTN_TOUCH, 1)).empty());
	CHECK(t.transform(0, synDropped()).empty());
	CHECK(t.transform(0, synReport()).empty());
	RelativeTransformer::StateQueryOps qopsFail;
	qopsFail.ioctl = [](int, unsigned long, void*) -> int {
		errno = ENODEV;
		return -1;
	};
	CHECK(t.resyncFromDevice(0, 55, qopsFail).empty());
	CHECK(t.transform(0, makeEvent(EV_ABS, ABS_X, 140)).empty());
	CHECK(t.transform(0, synReport()).empty());
}

void testSynDroppedResyncReconcilesVirtualMouseButtons() {
	auto makeKeyQueryOps = [](std::vector<uint16_t> pressedCodes) {
		RelativeTransformer::StateQueryOps qops;
		qops.ioctl = [pressedCodes](int, unsigned long req, void* arg) -> int {
			if (req == EVIOCGKEY((KEY_MAX / 8) + 1)) {
				auto* bits = static_cast<uint8_t*>(arg);
				std::memset(bits, 0, (KEY_MAX / 8) + 1);
				for (uint16_t code : pressedCodes) {
					bits[code / 8] |= static_cast<uint8_t>(1u << (code % 8));
				}
				return 0;
			}
			return -1;
		};
		return qops;
	};

	// 1. BTN_MOUSE pressed and emitted before SYN_DROPPED, released during drop
	//    -> emits BTN_MOUSE=0 + SYN_REPORT.
	{
		RelativeTransformer t;
		CHECK(t.transform(0, makeEvent(EV_KEY, BTN_MOUSE, 1)).empty());
		auto emitted = t.transform(0, synReport());
		CHECK_EQ(emitted.size(), size_t{2});

		CHECK(t.transform(0, synDropped()).empty());
		CHECK(t.transform(0, synReport()).empty());

		auto resync = t.resyncFromDevice(0, 55, makeKeyQueryOps({}));
		CHECK_EQ(resync.size(), size_t{2});
		if (resync.size() == 2) {
			CHECK_EQ(resync[0].type, EV_KEY);
			CHECK_EQ(resync[0].code, BTN_MOUSE);
			CHECK_EQ(resync[0].value, 0);
			CHECK_EQ(resync[1].type, EV_SYN);
			CHECK_EQ(resync[1].code, SYN_REPORT);
		}
		// Delivered state updated: a subsequent resync emits nothing.
		CHECK(t.resyncFromDevice(0, 55, makeKeyQueryOps({})).empty());
	}

	// 2. BTN_RIGHT pressed during drop -> emits BTN_RIGHT=1 + SYN_REPORT.
	{
		RelativeTransformer t;
		CHECK(t.transform(0, synDropped()).empty());
		CHECK(t.transform(0, synReport()).empty());

		auto resync = t.resyncFromDevice(0, 55, makeKeyQueryOps({BTN_RIGHT}));
		CHECK_EQ(resync.size(), size_t{2});
		if (resync.size() == 2) {
			CHECK_EQ(resync[0].type, EV_KEY);
			CHECK_EQ(resync[0].code, BTN_RIGHT);
			CHECK_EQ(resync[0].value, 1);
			CHECK_EQ(resync[1].type, EV_SYN);
			CHECK_EQ(resync[1].code, SYN_REPORT);
		}
		// Delivered state updated: a subsequent resync emits nothing.
		CHECK(t.resyncFromDevice(0, 55, makeKeyQueryOps({BTN_RIGHT})).empty());
	}

	// 3. BTN_MIDDLE pressed in a packet discarded by SYN_DROPPED (never reached
	//    virtual device) and released during drop -> does NOT emit a spurious release.
	{
		RelativeTransformer t;
		CHECK(t.transform(0, makeEvent(EV_KEY, BTN_MIDDLE, 1)).empty());
		CHECK(t.transform(0, synDropped()).empty());
		CHECK(t.transform(0, synReport()).empty());

		auto resync = t.resyncFromDevice(0, 55, makeKeyQueryOps({}));
		CHECK(resync.empty());
	}
}

} // namespace

int main() {
	testSeedAndMultiEventPacketBoundaries();
	testBtnTouchAndKeyForwardingPacket();
	testMultipleDevicesAndNegativeIndexBounds();
	testSynDroppedAndRecovery();
	testSynDroppedResyncWhileFingerDown();
	testSynDroppedResyncWhenFingerLiftedOrQueryFails();
	testSynDroppedResyncReconcilesVirtualMouseButtons();
	testSetupUinputSuccess();
	testSetupUinputOpenFailure();
	testSetupUinputFailsAtEveryIoctlStep();

	if (g_failures != 0) {
		std::fprintf(stderr, "%d check(s) FAILED\n", g_failures);
		return 1;
	}
	std::printf("touchpad_relative_host_tests: all checks passed\n");
	return 0;
}
