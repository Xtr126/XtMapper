#include "touchpad_jni.h"

#include <memory>

#include "touchpad_relative_core.h"

namespace {

touchpad::TouchpadLifecycle& lifecycle() {
	static touchpad::TouchpadLifecycle instance({
		/*same=*/touchpad::sameOwner,
		/*release=*/touchpad::releaseOwner,
	});
	return instance;
}

} // namespace

extern "C"
JNIEXPORT jint JNICALL
Java_xtr_keymapper_server_InputService_startTouchpadRelative(JNIEnv *env, jobject thiz) {
	try {
		touchpad::LifecycleOps ops = touchpad::withCommonOps({});
		auto transformer = std::make_shared<touchpad_relative::RelativeTransformer>();
		// One virtual mouse for all devices; the evdev fd is unused by the fixed setup.
		ops.createVirtual = [](int /*device_fd*/) {
			return touchpad_relative::SetupUinputDevice();
		};
		ops.transform = [transformer](int index, const input_event& in) {
			return transformer->transform(index, in);
		};
		ops.resyncAfterDrop = [transformer](int index, int evdevFd) {
			return transformer->resyncFromDevice(index, evdevFd);
		};
		return touchpad::startTouchpad(env, thiz, lifecycle(), std::move(ops));
	} catch (...) {
		return static_cast<jint>(touchpad::StartOutcome::INTERNAL_ERROR);
	}
}

extern "C"
JNIEXPORT jint JNICALL
Java_xtr_keymapper_server_InputService_stopTouchpadRelative(JNIEnv *env, jobject thiz) {
	try {
		return touchpad::stopTouchpad(env, thiz, lifecycle());
	} catch (...) {
		// The probe never ran: report the retained-resource outcome.
		return static_cast<jint>(touchpad::StopOutcome::INCOMPLETE);
	}
}
