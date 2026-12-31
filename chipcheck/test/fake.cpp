// A stand-in for the phone's Neuron library, only for tests: it does the sums on the processor and keeps a "list of
// commands" whose words say where a matrix lies, as the real driver does. FAKE (on Android the property
// debug.rick.chip) picks what goes wrong: crash, hang, wrong, refuse, nolist, nostore, refusefile, nofile, drift, fixed (the list is there but changes
// nothing), inside (it only works in an Android process, not in a program of its own).
#include "../native/neuron.h"
#include <android/hardware_buffer.h>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <string>
#include <sys/mman.h>
#include <sys/syscall.h>
#include <unistd.h>
#include <vector>
#ifdef __ANDROID__
#include <sys/system_properties.h>
#else
constexpr int PROP_VALUE_MAX = 92;
#endif
using namespace neuron;
using u32 = uint32_t;
static std::string mode() {
    if (const char *m = std::getenv("FAKE")) return m;
    char b[PROP_VALUE_MAX] = "";
#ifdef __ANDROID__
    __system_property_get("debug.rick.chip", b);
#endif
    return b;
}
static float whole(uint16_t h) {
    const int e = h >> 10 & 31;
    const float v = e ? std::ldexp(1 + float(h & 1023) / 1024, e - 15) : std::ldexp(float(h & 1023) / 1024, -14);
    return h & 0x8000 ? -v : v;
}
static uint16_t half(float f) {
    u32 x;
    std::memcpy(&x, &f, 4);
    const int e = int(x >> 23 & 255) - 112;
    return uint16_t((x >> 16 & 0x8000) | (e <= 0 ? 0 : e >= 31 ? 0x7C00 : (u32(e) << 10 | (x >> 13 & 1023)) + (x >> 12 & 1)));
}
struct Model { std::vector<std::vector<u32>> dims; std::map<int, std::vector<char>> values; int op = 0; std::vector<u32> in; };
struct Made { Model *m; bool used = false; };
struct Memory { const AHardwareBuffer *b; };
struct Place { const AHardwareBuffer *b = nullptr; size_t at = 0; };
constexpr int FINISHED = 1000; // A finished network from a file: halves its first input.
struct Run {
    Model *m; Place in[3], to, more[9]; int fd = -1; u32 *list = nullptr; u32 copy[8]{}; int boost = 0; bool stale = true;
};
// Open for the time of one run, as a driver would.
struct Open {
    AHardwareBuffer *b;
    char *p;
    ~Open() { AHardwareBuffer_unlock(b, nullptr); }
};
static Open map(const AHardwareBuffer *b) {
    void *p = nullptr;
    AHardwareBuffer_lock(const_cast<AHardwareBuffer *>(b), AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN | AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, nullptr, &p);
    return {const_cast<AHardwareBuffer *>(b), static_cast<char *>(p)};
}
constexpr u32 BASE = 0x1000000;
#define API extern "C" __attribute__((visibility("default"))) int
API Neuron_getVersion(Version *v) {
    char self[300] = "";
    if (readlink("/proc/self/exe", self, 299) > 0 && std::strstr(self, "libcheck") && mode() == "inside") return 7;
    *v = {9, 0, 3};
    return 0;
}
API Neuron_getDeviceCount(u32 *n) { *n = 2; return 0; }
API Neuron_getDevice(u32 i, Any *d) { *d = reinterpret_cast<Any>(size_t(i + 1)); return 0; }
API NeuronDevice_getName(Any d, const char **s) { *s = d == reinterpret_cast<Any>(1) ? "fake-mdla" : "fake-dsp"; return 0; }
API NeuronModel_create(Any *m) { *m = new Model; return 0; }
API NeuronModel_addOperand(Any m, const Operand *o) { static_cast<Model *>(m)->dims.emplace_back(o->dims, o->dims + o->count); return 0; }
API NeuronModel_setOperandValue(Any m, int32_t i, const void *v, size_t b) { auto *c = static_cast<const char *>(v); static_cast<Model *>(m)->values[i] = {c, c + b}; return 0; }
API NeuronModel_addOperation(Any m, int32_t op, u32 k, const u32 *in, u32, const u32 *) { auto *x = static_cast<Model *>(m); x->op = op, x->in = {in, in + k}; return 0; }
API NeuronModel_identifyInputsAndOutputs(Any, u32, const u32 *, u32, const u32 *) { return 0; }
API NeuronModel_suppressInputConversion(Any, bool) { return 0; }
API NeuronModel_suppressOutputConversion(Any, bool) { return 0; }
API NeuronModel_finish(Any) { return mode() == "refuse" ? 4 : 0; }
API NeuronModel_getSupportedOperationsForDevices(Any, const Any *d, u32, bool *ok) { *ok = d[0] == reinterpret_cast<Any>(1); return 0; }
API NeuronModel_restoreFromCompiledNetwork(Any *m, Any *c, const void *b, size_t n) {
    if (n > 1000) {
        if (mode() == "refusefile") return 4;
        *m = new Model, static_cast<Model *>(*m)->op = FINISHED, *c = new Made{static_cast<Model *>(*m)};
        return 0;
    }
    if (n != sizeof(Model *)) return 4;
    auto *x = *static_cast<Model *const *>(b);
    *m = x, *c = new Made{x};
    return 0;
}
API NeuronCompilation_create(Any m, Any *c) { *c = new Made{static_cast<Model *>(m)}; return 0; }
API NeuronCompilation_setPreference(Any, int32_t) { return 0; }
API NeuronCompilation_finish(Any) { return 0; }
API NeuronCompilation_getCompiledNetworkSize(Any c, size_t *n) {
    if (static_cast<Made *>(c)->used || mode() == "nostore") return 7; // As the real one does once something runs it.
    *n = sizeof(Model *);
    return 0;
}
API NeuronCompilation_storeCompiledNetwork(Any c, void *b, size_t n) { std::memcpy(b, &static_cast<Made *>(c)->m, n); return 0; }
API NeuronCompilation_getInputPaddedSize(Any, int32_t, size_t *n) { *n = 128; return 0; }
API NeuronCompilation_getOutputPaddedSize(Any, int32_t, size_t *n) { *n = 64; return 0; }
API NeuronMemory_createFromAHardwareBuffer(const AHardwareBuffer *b, Any *m) { *m = new Memory{b}; return 0; }
API NeuronExecution_create(Any c, Any *r) {
    static_cast<Made *>(c)->used = true;
    auto *x = new Run{static_cast<Made *>(c)->m, {}, {}, {}};
    if (x->m->op == BATCH_MATMUL && mode() != "nolist") {
        x->fd = int(syscall(SYS_memfd_create, "dmabuf:APUCB0:1:APUSYS", 0u));
        if (ftruncate(x->fd, 4096)) return 1;
        x->list = static_cast<u32 *>(mmap(nullptr, 4096, PROT_READ | PROT_WRITE, MAP_SHARED, x->fd, 0));
    }
    *r = x;
    return 0;
}
API NeuronExecution_setBoostHint(Any r, uint8_t b) { auto *x = static_cast<Run *>(r); x->stale |= x->boost != b, x->boost = b; return 0; }
API NeuronExecution_setInputFromMemory(Any r, u32 i, const Operand *, Any m, size_t at, size_t) {
    auto *x = static_cast<Run *>(r);
    x->in[i] = {static_cast<Memory *>(m)->b, at};
    if (x->list && i == 1) {
        for (u32 k = 0; k < 8; ++k) x->list[100 + k] = BASE + u32(at >> 5) + k * 8192;
        x->stale = true;
    }
    return 0;
}
API NeuronExecution_setOutputFromMemory(Any r, u32 i, const Operand *, Any m, size_t at, size_t) {
    auto *x = static_cast<Run *>(r);
    x->more[i] = {static_cast<Memory *>(m)->b, at};
    if (!i) x->to = x->more[0];
    return 0;
}
API NeuronExecution_compute(Any r) {
    auto *x = static_cast<Run *>(r);
    const std::string how = mode();
    if (how == "crash" && x->m->op != FULLY_CONNECTED) *reinterpret_cast<volatile int *>(16) = 1;
    if (how == "hang" && x->m->op != FULLY_CONNECTED) for (;;) sleep(1);
    if (x->m->op == FINISHED) {
        if (how == "nofile") return 5;
        const Open to = map(x->more[1].b), from = map(x->in[0].b);
        static float drift = .5f;
        if (how == "drift") drift += .1f;
        for (int i = 0; i < 32768; ++i) reinterpret_cast<uint16_t *>(to.p)[i] = half(whole(reinterpret_cast<uint16_t *>(from.p)[i]) * drift);
        return 0;
    }
    const Open to = map(x->to.b), from = map(x->in[0].b);
    char *y = to.p + x->to.at;
    auto *a = reinterpret_cast<uint16_t *>(from.p + x->in[0].at);
    if (x->m->op == FULLY_CONNECTED) {
        auto &w = x->m->values[int(x->m->in[1])];
        const auto *wp = reinterpret_cast<const uint16_t *>(w.data());
        for (int i = 0; i < 32; ++i) {
            float s = how == "wrong" ? 1 : 0;
            for (int j = 0; j < 64; ++j) s += whole(a[j]) * whole(wp[i * 64 + j]);
            reinterpret_cast<uint16_t *>(y)[i] = half(s);
        }
        return 0;
    }
    if (x->list && x->stale) std::memcpy(x->copy, x->list + 100, 32), x->stale = false;
    size_t at = x->in[1].at;
    if (x->list && how != "fixed") at = size_t(x->copy[0] - BASE) << 5;
    static std::map<size_t, std::vector<uint16_t>> known; // The same sum again is taken from here: the test is not about speed.
    const u32 R = 128, H = 1024;
    auto &done = known[at];
    if (done.empty()) {
        const Open bank = map(x->in[1].b);
        const auto *w = reinterpret_cast<const uint16_t *>(bank.p + at);
        std::vector<float> wf(size_t(H) * H), s(size_t(R) * H);
        for (size_t i = 0; i < wf.size(); ++i) wf[i] = whole(w[i]);
        for (u32 i = 0; i < R; ++i)
            for (u32 j = 0; j < H; ++j) {
                const float v = whole(a[size_t(i) * H + j]);
                for (u32 c = 0; c < H; ++c) s[size_t(i) * H + c] += v * wf[size_t(j) * H + c];
            }
        for (float v : s) done.push_back(half(v));
    }
    std::memcpy(y, done.data(), 2 * done.size());
    return 0;
}
