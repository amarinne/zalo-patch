#include "recorder_guard.h"

#include <jni.h>
#include <link.h>
#include <atomic>
#include <mutex>
#include <string_view>

namespace {
using Hook = int (*)(void*, void*, void**);
struct NativeApi { std::uint32_t version; Hook hook; int (*unhook)(void*); };
using Loaded = void (*)(const char*, void*);
std::atomic<Hook> hookFunction{nullptr};
std::atomic<bool> installed{false};
std::atomic<int> constructions{0};
std::mutex installMutex;
zalo_patch::Constructor originalConstructor;

[[maybe_unused]] void construct(void* object, std::uint32_t id, std::int32_t format) {
    zalo_patch::constructRecorder(originalConstructor, object, id, format);
    constructions.fetch_add(1, std::memory_order_relaxed);
}

bool zrtcLibrary(const char* name) {
    if (name == nullptr) return false;
    std::string_view path(name);
    return path == "libzrtc.so" || path.ends_with("/libzrtc.so");
}

int inspectImage(dl_phdr_info* image, std::size_t, void* result) {
    if (!zrtcLibrary(image->dlpi_name)) return 0;
    auto& state = *static_cast<int*>(result);
    std::lock_guard<std::mutex> lock(installMutex);
    if (installed.load(std::memory_order_acquire)) { state = 1; return 1; }
#if defined(__aarch64__)
    const zalo_patch::GuardInspection inspection = zalo_patch::inspectZrtcArm64(image);
    if (inspection.state != 0) {
        state = inspection.state;
        return 1;
    }
    state = -1;
    Hook hook = hookFunction.load(std::memory_order_acquire);
    if (hook == nullptr) return 1;
    auto* target = reinterpret_cast<void*>(image->dlpi_addr + inspection.constructorVaddr);
    if (hook(target, reinterpret_cast<void*>(construct),
             reinterpret_cast<void**>(&originalConstructor)) == 0 && originalConstructor != nullptr) {
        installed.store(true, std::memory_order_release);
        state = 1;
    }
#else
    state = 2;
#endif
    return 1;
}

int ensure() {
    if (installed.load(std::memory_order_acquire)) return 1;
    int state = 0;
    dl_iterate_phdr(inspectImage, &state);
    return state;
}

void loaded(const char* name, void*) {
    if (zrtcLibrary(name)) ensure();
}
}

extern "C" [[gnu::visibility("default"), gnu::used]]
Loaded native_init(const NativeApi* api) {
    if (api != nullptr && api->version >= 1 && api->version <= 2) {
        hookFunction.store(api->hook, std::memory_order_release);
    }
    return loaded;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_ez_zalopatch_ZrtcRecorderGuard_nativePrepare(JNIEnv*, jclass) { return ensure(); }

extern "C" JNIEXPORT jint JNICALL
Java_com_ez_zalopatch_ZrtcRecorderGuard_nativeConstructions(JNIEnv*, jclass) {
    return constructions.load(std::memory_order_relaxed);
}
