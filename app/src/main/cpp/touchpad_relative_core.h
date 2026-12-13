#pragma once

#include <cerrno>
#include <cstdint>
#include <cstring>
#include <fcntl.h>
#include <functional>
#include <linux/input-event-codes.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <unistd.h>
#include <utility>
#include <vector>

#include "evdev_common.h"

namespace touchpad_relative {

struct UinputOps {
	std::function<int(const char* path, int flags)> open;
	std::function<int(int fd, unsigned long request, uintptr_t arg)> ioctl;
	std::function<int(int fd)> close;
};

inline int defaultUinputOpen(const char* path, int flags) {
	return ::open(path, flags);
}

inline int defaultUinputIoctl(int fd, unsigned long request, uintptr_t arg) {
	if (request == UI_DEV_CREATE) {
		return ::ioctl(fd, request);
	}
	if (request == UI_DEV_SETUP) {
		return ::ioctl(fd, request, reinterpret_cast<void*>(arg));
	}
	return ::ioctl(fd, request, static_cast<int>(arg));
}

inline int defaultUinputClose(int fd) {
	return ::close(fd);
}

inline int SetupUinputDevice(UinputOps ops = {}) {
	if (!ops.open) ops.open = defaultUinputOpen;
	if (!ops.ioctl) ops.ioctl = defaultUinputIoctl;
	if (!ops.close) ops.close = defaultUinputClose;

	int uinput_fd = ops.open("/dev/uinput", O_WRONLY | O_NONBLOCK);
	if (uinput_fd < 0) return -1;

	auto closeOnFail = [&]() {
		ops.close(uinput_fd);
		return -1;
	};

	/* enable mouse buttons and relative events */
	if (ops.ioctl(uinput_fd, UI_SET_EVBIT, EV_KEY) < 0) return closeOnFail();
	if (ops.ioctl(uinput_fd, UI_SET_EVBIT, EV_REL) < 0) return closeOnFail();

	if (ops.ioctl(uinput_fd, UI_SET_KEYBIT, BTN_MOUSE) < 0) return closeOnFail();
	if (ops.ioctl(uinput_fd, UI_SET_KEYBIT, BTN_RIGHT) < 0) return closeOnFail();
	if (ops.ioctl(uinput_fd, UI_SET_KEYBIT, BTN_MIDDLE) < 0) return closeOnFail();

	if (ops.ioctl(uinput_fd, UI_SET_RELBIT, REL_X) < 0) return closeOnFail();
	if (ops.ioctl(uinput_fd, UI_SET_RELBIT, REL_Y) < 0) return closeOnFail();

	struct uinput_setup uinputSetup {};
	std::strncpy(uinputSetup.name, x_virtual_mouse, sizeof(uinputSetup.name) - 1);
	uinputSetup.name[sizeof(uinputSetup.name) - 1] = '\0';
	uinputSetup.id.version = 1;
	uinputSetup.id.bustype = BUS_VIRTUAL;
	uinputSetup.id.vendor = 0x1234;  /* sample vendor */
	uinputSetup.id.product = 0x5678; /* sample product */

	if (ops.ioctl(uinput_fd, UI_DEV_SETUP, reinterpret_cast<uintptr_t>(&uinputSetup)) < 0) {
		return closeOnFail();
	}

	if (ops.ioctl(uinput_fd, UI_DEV_CREATE, 0) < 0) {
		return closeOnFail();
	}

	return uinput_fd;
}

struct RelativeBaseline {
	int lastX = 0;
	int lastY = 0;
	bool touchDown = false;
	bool hasX = false;
	bool hasY = false;
	bool dropped = false;
	bool btnMouseDown = false;
	bool btnRightDown = false;
	bool btnMiddleDown = false;
	std::vector<input_event> pendingEvents;

	void resetTouchAndPacket() {
		touchDown = false;
		hasX = false;
		hasY = false;
		pendingEvents.clear();
	}
};

class RelativeTransformer {
public:
	std::vector<input_event> transform(int evdevIndex, const input_event& event) {
		if (evdevIndex < 0) return {};

		const auto idx = static_cast<size_t>(evdevIndex);
		if (idx >= baselines_.size()) baselines_.resize(idx + 1);
		RelativeBaseline& state = baselines_[idx];

		if (event.type == EV_SYN) {
			if (event.code == SYN_DROPPED) {
				state.dropped = true;
				state.resetTouchAndPacket();
				return {};
			}
			if (event.code == SYN_REPORT) {
				if (state.dropped) {
					state.dropped = false;
					state.pendingEvents.clear();
					return {};
				}
				if (state.pendingEvents.empty()) return {};

				std::vector<input_event> out;
				out.swap(state.pendingEvents);
				for (const auto& ev : out) {
					if (ev.type == EV_KEY) {
						const bool down = (ev.value != 0);
						switch (ev.code) {
							case BTN_MOUSE: state.btnMouseDown = down; break;
							case BTN_RIGHT: state.btnRightDown = down; break;
							case BTN_MIDDLE: state.btnMiddleDown = down; break;
						}
					}
				}
				input_event syn {};
				syn.type = EV_SYN;
				syn.code = SYN_REPORT;
				out.push_back(syn);
				return out;
			}
			return {};
		}

		if (state.dropped) return {};

		if (event.type == EV_ABS) {
			int* last = nullptr;
			bool* has = nullptr;
			if (event.code == ABS_X) {
				last = &state.lastX;
				has = &state.hasX;
			} else if (event.code == ABS_Y) {
				last = &state.lastY;
				has = &state.hasY;
			}

			if (last != nullptr && state.touchDown && event.value > 1) {
				if (!*has) {
					// Seed the baseline; emit nothing for the first sample.
					*last = event.value;
					*has = true;
				} else {
					input_event ie {};
					ie.type = EV_REL;
					ie.code = (last == &state.lastX) ? REL_X : REL_Y;
					ie.value = event.value - *last;
					*last = event.value;
					state.pendingEvents.push_back(ie);
				}
			}
		} else if (event.type == EV_KEY) {
			switch (event.code) {
				case BTN_MOUSE:
				case BTN_RIGHT:
				case BTN_MIDDLE:
					state.pendingEvents.push_back(event);
					break;

				case BTN_TOUCH:
					state.touchDown = (event.value == 1);
					state.hasX = false;
					state.hasY = false;
					break;
			}
		}

		return {};
	}

	struct StateQueryOps {
		std::function<int(int fd, unsigned long request, void* arg)> ioctl;
	};

	static int defaultStateQueryIoctl(int fd, unsigned long request, void* arg) {
		return ::ioctl(fd, request, arg);
	}

	static int retryIoctl(const std::function<int(int, unsigned long, void*)>& fn,
	                      int fd, unsigned long request, void* arg) {
		for (;;) {
			int rc = fn(fd, request, arg);
			if (rc < 0 && errno == EINTR) continue;
			return rc;
		}
	}

	std::vector<input_event> resyncFromDevice(int evdevIndex, int evdevFd, StateQueryOps ops = {}) {
		if (evdevIndex < 0 || evdevFd < 0) return {};
		const auto idx = static_cast<size_t>(evdevIndex);
		if (idx >= baselines_.size()) baselines_.resize(idx + 1);
		RelativeBaseline& state = baselines_[idx];
		state.resetTouchAndPacket();
		state.dropped = false;

		if (!ops.ioctl) ops.ioctl = defaultStateQueryIoctl;

		constexpr size_t kKeyBytes = (KEY_MAX / 8) + 1;
		uint8_t keyBits[kKeyBytes] {};
		if (retryIoctl(ops.ioctl, evdevFd, EVIOCGKEY(sizeof(keyBits)), keyBits) < 0) {
			return {};
		}

		auto isKeyDown = [&](uint16_t code) -> bool {
			return (keyBits[code / 8] & (1u << (code % 8))) != 0;
		};
		state.touchDown = isKeyDown(BTN_TOUCH);

		struct ButtonMapping {
			uint16_t code;
			bool RelativeBaseline::* delivered;
		};
		static constexpr ButtonMapping kButtons[] = {
			{BTN_MOUSE, &RelativeBaseline::btnMouseDown},
			{BTN_RIGHT, &RelativeBaseline::btnRightDown},
			{BTN_MIDDLE, &RelativeBaseline::btnMiddleDown},
		};

		std::vector<input_event> out;
		for (const auto& btn : kButtons) {
			const bool queriedDown = isKeyDown(btn.code);
			if (queriedDown != state.*(btn.delivered)) {
				input_event ev {};
				ev.type = EV_KEY;
				ev.code = btn.code;
				ev.value = queriedDown ? 1 : 0;
				out.push_back(ev);
				state.*(btn.delivered) = queriedDown;
			}
		}
		if (!out.empty()) {
			input_event syn {};
			syn.type = EV_SYN;
			syn.code = SYN_REPORT;
			out.push_back(syn);
		}
		return out;
	}

	void reset() { baselines_.clear(); }

private:
	std::vector<RelativeBaseline> baselines_;
};

inline std::vector<input_event> relativeTransform(int evdevIndex, const input_event& event) {
	thread_local RelativeTransformer transformer;
	return transformer.transform(evdevIndex, event);
}

} // namespace touchpad_relative
