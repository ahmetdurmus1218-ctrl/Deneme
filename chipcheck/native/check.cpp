// What the phone's AI chip, memory and storage can do (D168). It writes one line for each step, `name|state|detail`, and
// flushes it at once: if the chip's driver takes the program down, the last line tells where.
//
// It only runs networks that it makes itself, and it writes only into its own memory. The last step of `chip` is the way
// https://github.com/charlesnchr/mediatek-npu-engine (MIT) found to choose weights without a copy: the driver keeps the
// chip's list of commands in the memory of the program that uses it, so the program can let a matrix be read from
// another place. The words written here are the driver's own, seen when it was given the other matrix.
#include "neuron.h"
#include <algorithm>
#include <android/hardware_buffer.h>
#include <atomic>
#include <cmath>
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <dirent.h>
#include <fcntl.h>
#include <map>
#include <random>
#include <set>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <thread>
#include <unistd.h>
#include <linux/dma-buf.h>
#include <vector>

using namespace neuron;
using u32 = uint32_t;
static FILE *out = stdout;
static void line(const char *name, const char *state, const std::string &detail = "") {
    std::string d = detail;
    for (char &c : d)
        if (c == '\n' || c == '|') c = ' ';
    std::fprintf(out, "%s|%s|%s\n", name, state, d.c_str());
    std::fflush(out);
}
static std::string text(const char *format, ...) {
    char b[400];
    va_list a;
    va_start(a, format), std::vsnprintf(b, sizeof b, format, a), va_end(a);
    return b;
}
static double now() {
    timespec t{};
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec + t.tv_nsec / 1e9;
}

// Half precision by hand, so that the same source runs on every processor.
static uint16_t half(float f) {
    u32 x;
    std::memcpy(&x, &f, 4);
    const u32 sign = x >> 16 & 0x8000;
    const int e = int(x >> 23 & 255) - 112;
    if (e <= 0) return uint16_t(sign);
    if (e >= 31) return uint16_t(sign | 0x7C00);
    return uint16_t(sign | ((u32(e) << 10 | (x >> 13 & 1023)) + (x >> 12 & 1)));
}
static float whole(uint16_t h) {
    const int e = h >> 10 & 31;
    const float m = float(h & 1023) / 1024;
    const float v = e == 31 ? INFINITY : e ? std::ldexp(1 + m, e - 15) : std::ldexp(m, -14);
    return h & 0x8000 ? -v : v;
}

struct Failed { std::string why; };
#define TRY(call)                                                                                                      \
    if (const int rc = (call)) throw Failed { text("%s: %d", #call, rc).substr(0, 160) }

static Api n;

struct Buffer {
    static inline bool plain = false;
    AHardwareBuffer *raw = nullptr;
    Any memory = nullptr;
    explicit Buffer(size_t bytes) {
        AHardwareBuffer_Desc d{};
        d.width = u32(bytes), d.height = d.layers = 1, d.format = AHARDWAREBUFFER_FORMAT_BLOB;
        d.usage = AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN | AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN | AHARDWAREBUFFER_USAGE_GPU_DATA_BUFFER;
        // The kind that the 35B's engine uses; some systems give only the plain kind.
        if (AHardwareBuffer_allocate(&d, &raw)) {
            d.usage &= ~uint64_t(AHARDWAREBUFFER_USAGE_GPU_DATA_BUFFER), plain = true;
            TRY(AHardwareBuffer_allocate(&d, &raw));
        }
        TRY(n.NeuronMemory_createFromAHardwareBuffer(raw, &memory));
    }
    template <class F> void with(F f) {
        void *p = nullptr;
        TRY(AHardwareBuffer_lock(raw, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN | AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, nullptr, &p));
        f(static_cast<char *>(p));
        AHardwareBuffer_unlock(raw, nullptr);
    }
};

struct Net {
    Any model = nullptr, made = nullptr, go = nullptr;
    u32 count = 0;
    std::vector<std::vector<char>> kept;
    Net() { kept.reserve(16); }
    void create() { TRY(n.NeuronModel_create(&model)); }
    u32 operand(int32_t type, std::vector<u32> dims, const void *value = nullptr, size_t bytes = 0) {
        const Operand o{type, u32(dims.size()), dims.empty() ? nullptr : dims.data(), 0, 0};
        TRY(n.NeuronModel_addOperand(model, &o));
        if (value) {
            kept.emplace_back(static_cast<const char *>(value), static_cast<const char *>(value) + bytes);
            TRY(n.NeuronModel_setOperandValue(model, int32_t(count), kept.back().data(), bytes));
        }
        return count++;
    }
    void finish(int32_t op, std::vector<u32> in, std::vector<u32> free, u32 result) {
        TRY(n.NeuronModel_addOperation(model, op, u32(in.size()), in.data(), 1, &result));
        TRY(n.NeuronModel_identifyInputsAndOutputs(model, u32(free.size()), free.data(), 1, &result));
        TRY(n.NeuronModel_suppressInputConversion(model, true));
        TRY(n.NeuronModel_suppressOutputConversion(model, true));
        TRY(n.NeuronModel_finish(model));
    }
    double compile() {
        const double t = now();
        TRY(n.NeuronCompilation_create(model, &made));
        TRY(n.NeuronCompilation_setPreference(made, PREFER_SUSTAINED));
        TRY(n.NeuronCompilation_finish(made));
        return now() - t;
    }
    void ready() {
        TRY(n.NeuronExecution_create(made, &go));
        TRY(n.NeuronExecution_setBoostHint(go, 100));
    }
    void in(u32 i, Buffer &b, size_t at, size_t bytes) { TRY(n.NeuronExecution_setInputFromMemory(go, i, nullptr, b.memory, at, bytes)); }
    void to(Buffer &b, size_t bytes) { TRY(n.NeuronExecution_setOutputFromMemory(go, 0, nullptr, b.memory, 0, bytes)); }
    double run() {
        const double t = now();
        TRY(n.NeuronExecution_compute(go));
        return now() - t;
    }
};

// Where this program sees the chip's list of commands: its open buffers of that name.
struct List { int fd; size_t bytes; u32 *at; };
static std::vector<List> lists() {
    std::vector<List> found;
    std::set<ino_t> seen;
    DIR *d = opendir("/proc/self/fd");
    while (dirent *e = d ? readdir(d) : nullptr) {
        char t[256];
        const ssize_t k = readlinkat(dirfd(d), e->d_name, t, 255);
        if (k <= 0 || (t[k] = 0, !std::strstr(t, "APUCB0"))) continue;
        const int fd = std::atoi(e->d_name);
        struct stat s{};
        if (fstat(fd, &s) || !seen.insert(s.st_ino).second) continue;
        const off_t bytes = lseek(fd, 0, SEEK_END);
        void *p = bytes > 0 ? mmap(nullptr, size_t(bytes), PROT_READ | PROT_WRITE, MAP_SHARED, fd, 0) : MAP_FAILED;
        if (p != MAP_FAILED) found.push_back({fd, size_t(bytes), static_cast<u32 *>(p)});
    }
    if (d) closedir(d);
    std::sort(found.begin(), found.end(), [](const List &a, const List &b) { return a.fd < b.fd; });
    return found;
}
// The kinds of shared memory that this program holds, to see where the commands are if they are not where they should be.
static std::string kinds() {
    std::map<std::string, int> all;
    DIR *d = opendir("/proc/self/fd");
    while (dirent *e = d ? readdir(d) : nullptr) {
        char t[256];
        const ssize_t k = readlinkat(dirfd(d), e->d_name, t, 255);
        if (k <= 0) continue;
        std::string s(t, size_t(k));
        if (s.find("dmabuf") == std::string::npos) continue;
        std::string name;
        for (char c : s)
            if (c < '0' || c > '9') name += c;
        ++all[name.substr(0, 50)];
    }
    if (d) closedir(d);
    std::string s;
    for (auto &[name, k] : all)
        if (s.size() < 220) s += text(" %s x%d", name.c_str(), k);
    return s.empty() ? " yok" : s;
}
static void sync(int fd, bool end) {
    dma_buf_sync s{uint64_t(DMA_BUF_SYNC_RW | (end ? DMA_BUF_SYNC_END : DMA_BUF_SYNC_START))};
    ioctl(fd, DMA_BUF_IOCTL_SYNC, &s);
}

static double wrong(const std::vector<float> &want, Buffer &y) {
    double d = 0, all = 0;
    y.with([&](char *p) {
        for (size_t i = 0; i < want.size(); ++i) {
            const double v = whole(reinterpret_cast<uint16_t *>(p)[i]);
            d += (v - want[i]) * (v - want[i]), all += double(want[i]) * want[i];
        }
    });
    const double e = std::sqrt(d / all);
    return std::isfinite(e) ? e : 9;
}

static std::vector<std::string> names() {
    std::vector<std::string> found;
    for (const char *folder : {"/system/etc", "/system_ext/etc", "/vendor/etc"}) {
        DIR *d = opendir(folder);
        while (dirent *e = d ? readdir(d) : nullptr) {
            const std::string f = e->d_name;
            if (f.rfind("public.libraries", 0)) continue;
            FILE *g = std::fopen((std::string(folder) + "/" + f).c_str(), "r");
            char l[300];
            while (g && std::fgets(l, sizeof l, g)) {
                std::string s = l;
                s = s.substr(0, s.find_first_of(" \t\r\n#"));
                if (s.find("neuron") != std::string::npos && s.find("adapter") != std::string::npos && std::find(found.begin(), found.end(), s) == found.end())
                    found.push_back(s);
            }
            if (g) std::fclose(g);
        }
        if (d) closedir(d);
    }
    std::string all;
    for (const auto &s : found) all += (all.empty() ? "" : " ") + s;
    line("liste", found.empty() ? "YOK" : "OK", all);
    for (const char *s : {"libneuronusdk_adapter.9.mtk.so", "libneuronusdk_adapter.mtk.so"})
        if (std::find(found.begin(), found.end(), s) == found.end()) found.push_back(s);
    // The one that the 35B's engine asks for comes first.
    std::stable_sort(found.begin(), found.end(), [](const std::string &a, const std::string &b) { return (a == "libneuronusdk_adapter.9.mtk.so") > (b == "libneuronusdk_adapter.9.mtk.so"); });
    // A program of its own may have to say where the library lies.
    for (size_t i = 0, k = found.size(); i < k; ++i)
        for (const char *folder : {"/system/lib64/", "/system_ext/lib64/"})
            if (!access((folder + found[i]).c_str(), F_OK)) found.push_back(folder + found[i]);
    return found;
}

static bool library(const std::string &only = "") {
    std::string why;
    bool open = false;
    for (const std::string &s : names()) {
        if (!only.empty() && s != only) continue;
        n = Api();
        if ((open = n.open(s))) break;
        why += s + ": " + n.missing.substr(0, 110) + "; ";
    }
    if (!open) return line("kutuphane", "YOK", why), false;
    line("kutuphane", "OK", n.name);
    return true;
}

static bool chip() {
    if (!library()) return false;
    const char *step = "surum";
    std::mt19937 random(1);
    std::uniform_real_distribution<float> some(-1, 1);
    std::vector<Any> units;
    try {
        Version v{};
        TRY(n.Neuron_getVersion(&v));
        line(step, "OK", text("%u.%u.%u", v.major, v.minor, v.patch));
        step = "birimler";
        u32 many = 0;
        std::string all;
        TRY(n.Neuron_getDeviceCount(&many));
        for (u32 i = 0; i < std::min(many, 16u); ++i) {
            Any u = nullptr;
            const char *name = "?";
            TRY(n.Neuron_getDevice(i, &u));
            TRY(n.NeuronDevice_getName(u, &name));
            all += (i ? " " : "") + std::string(name), units.push_back(u);
        }
        line(step, many ? "OK" : "YOK", all);

        // A small sum whose result is known: 32 times half the sum of 64 numbers.
        step = "hesap";
        Net a;
        a.create();
        const std::vector<uint16_t> w(32 * 64, half(.5f)), zero(32);
        const int32_t none = 0;
        const u32 x = a.operand(TENSOR_FLOAT16, {1, 64}), wa = a.operand(TENSOR_FLOAT16, {32, 64}, w.data(), 2 * w.size()),
                  bias = a.operand(TENSOR_FLOAT16, {32}, zero.data(), 64), act = a.operand(INT32, {}, &none, 4), y = a.operand(TENSOR_FLOAT16, {1, 32});
        a.finish(FULLY_CONNECTED, {x, wa, bias, act}, {x}, y);
        const double took = a.compile();
        // The driver gives a network away only before the first thing that runs it.
        size_t bytes = 0;
        std::vector<char> file;
        int refused = n.NeuronCompilation_getCompiledNetworkSize(a.made, &bytes);
        if (!refused) file.resize(bytes), refused = n.NeuronCompilation_storeCompiledNetwork(a.made, file.data(), bytes);
        a.ready();
        Buffer xs(4096), ys(4096);
        float sum = 0;
        xs.with([&](char *p) {
            for (int i = 0; i < 64; ++i) {
                const uint16_t h = half(some(random));
                std::memcpy(p + 2 * i, &h, 2), sum += whole(h) / 2;
            }
        });
        const std::vector<float> want(32, sum);
        size_t bi = 0, bo = 0;
        TRY(n.NeuronCompilation_getInputPaddedSize(a.made, 0, &bi));
        TRY(n.NeuronCompilation_getOutputPaddedSize(a.made, 0, &bo));
        a.in(0, xs, 0, bi), a.to(ys, bo);
        a.run();
        const double off = wrong(want, ys);
        line(step, off < .01 ? "OK" : "HATA", text("sapma %.5f, hazirlama %.0f ms", off, took * 1e3));

        // The 35B comes as finished networks, so the driver must take one back from a file.
        step = "geri-yukleme";
        if (refused) throw Failed{text("dosyaya yazma: %d, %zu bayt", refused, bytes)};
        Net b;
        TRY(n.NeuronModel_restoreFromCompiledNetwork(&b.model, &b.made, file.data(), bytes));
        b.ready();
        ys.with([](char *p) { std::memset(p, 0, 4096); });
        b.in(0, xs, 0, bi), b.to(ys, bo);
        b.run();
        const double again = wrong(want, ys);
        line(step, again < .01 ? "OK" : "HATA", text("sapma %.5f, %zu bayt", again, bytes));

    } catch (const Failed &f) {
        line(step, "HATA", f.why);
    }

    // On its own, so that a step that fails above does not hide what this one says.
    step = "hiz";
    try {
        // Matrices that arrive while it runs, as a brain's weights do: 128 x 1024 times 1024 x 1024.
        constexpr u32 R = 128, H = 1024;
        constexpr size_t W = size_t(2) * H * H, X = size_t(2) * R * H;
        Net m;
        m.create();
        const bool no = false;
        const u32 p = m.operand(TENSOR_FLOAT16, {1, R, H}), q = m.operand(TENSOR_FLOAT16, {1, H, H}), f = m.operand(BOOL, {}, &no, 1),
                  g = m.operand(BOOL, {}, &no, 1), r = m.operand(TENSOR_FLOAT16, {1, R, H});
        m.finish(BATCH_MATMUL, {p, q, f, g}, {p, q}, r);
        std::string takes;
        for (size_t i = 0; i < units.size(); ++i) {
            bool ok = false;
            if (!n.NeuronModel_getSupportedOperationsForDevices(m.model, &units[i], 1, &ok) && ok) takes += text(" %zu", i);
        }
        m.compile();
        m.ready();
        Buffer bx(X), bank(2 * W), by(X);
        std::vector<float> vx(size_t(R) * H), vw(size_t(2) * H * H);
        auto fill = [&](Buffer &to, std::vector<float> &v, float scale) {
            to.with([&](char *at) {
                for (size_t i = 0; i < v.size(); ++i) {
                    const uint16_t h = half(some(random) * scale);
                    std::memcpy(at + 2 * i, &h, 2), v[i] = whole(h);
                }
            });
        };
        fill(bx, vx, 1), fill(bank, vw, .1f);
        std::vector<float> truth[2];
        for (int k = 0; k < 2; ++k) {
            truth[k].assign(size_t(R) * H, 0);
            const float *wm = &vw[size_t(k) * H * H];
            std::vector<std::thread> team;
            for (u32 part = 0; part < 4; ++part)
                team.emplace_back([&, part] {
                    for (u32 i = part; i < R; i += 4)
                        for (u32 j = 0; j < H; ++j) {
                            const float v = vx[size_t(i) * H + j];
                            float *to = &truth[k][size_t(i) * H];
                            for (u32 c = 0; c < H; ++c) to[c] += v * wm[size_t(j) * H + c];
                        }
                });
            for (auto &t : team) t.join();
        }
        auto bind = [&](size_t which) { m.in(0, bx, 0, X), m.in(1, bank, which * W, W), m.to(by, X); };
        bind(0);
        m.run();
        const double e0 = wrong(truth[0], by);
        double best = 9;
        const double until = now() + .5;
        int runs = 0;
        while (now() < until || runs < 5) best = std::min(best, m.run()), ++runs;
        line(step, e0 < .02 ? "OK" : "HATA", text("%.0f GFLOP/sn, %.2f ms, sapma %.5f, birim%s, %d kez%s", 2.0 * R * H * H / best / 1e9, best * 1e3, e0, takes.c_str(), runs, Buffer::plain ? ", duz bellek" : ""));

        // The other matrix, first as the driver wants it, then by the words alone.
        step = "yer-degistirme";
        auto before = lists();
        std::vector<std::vector<u32>> first;
        for (const List &l : before) sync(l.fd, false), first.emplace_back(l.at, l.at + l.bytes / 4), sync(l.fd, true);
        bind(1);
        m.run();
        const double e1 = wrong(truth[1], by);
        if (e1 >= .02) throw Failed{text("ikinci matris sapma %.5f", e1)};
        struct Word { size_t list, at; u32 value; };
        std::vector<Word> moved;
        std::map<u32, int> steps;
        size_t changed = 0;
        auto after = lists();
        for (size_t k = 0; k < before.size() && k < after.size(); ++k) {
            if (after[k].fd != before[k].fd || after[k].bytes != before[k].bytes) continue;
            sync(after[k].fd, false);
            for (size_t i = 0; i < first[k].size(); ++i)
                if (const u32 by_ = after[k].at[i] - first[k][i]) {
                    ++changed, ++steps[by_];
                    if (by_ == u32(W >> 5)) moved.push_back({k, i, after[k].at[i]});
                }
            sync(after[k].fd, true);
        }
        if (moved.empty()) {
            std::vector<std::pair<int, u32>> most;
            for (auto [by_, k] : steps) most.push_back({-k, by_});
            std::sort(most.begin(), most.end());
            std::string seen;
            for (size_t i = 0; i < std::min(most.size(), size_t(3)); ++i) seen += text(" %dx0x%x", -most[i].first, most[i].second);
            line(step, "YOK", text("%zu liste, adres bulunamadi, %zu soz degisti", before.size(), changed) + seen + ", bellekler:" + kinds());
            return true;
        }
        bind(0);
        m.run();
        const double back = wrong(truth[0], by);
        for (const Word &o : moved) sync(after[o.list].fd, false), after[o.list].at[o.at] = o.value, sync(after[o.list].fd, true);
        // The chip runs the driver's own copy of the list, which it takes anew when a setting changes.
        n.NeuronExecution_setBoostHint(m.go, 99);
        const double t = m.run(), swapped = wrong(truth[1], by), stayed = wrong(truth[0], by);
        bind(0);
        m.run();
        const double end = wrong(truth[0], by);
        line(step, back < .02 && swapped < .02 && end < .02 ? "OK" : "HATA",
             text("%zu adres, %zu liste, sapma %.5f (eski %.3f, geri %.5f %.5f), %.2f ms", moved.size(), before.size(), swapped, stayed, back, end, t * 1e3));
    } catch (const Failed &f) {
        line(step, "HATA", f.why);
    }
    return true;
}

// One finished network of the 35B, `phone/0.net` of charlesnchr/Qwen4-35B-A3B-Dimensity-9500: the front of its first
// layer for 16 words. The app has checked by its SHA-256 that it is this file. Its author made it on another phone, so
// this shows whether the driver here takes his files and runs them. The sizes are those of his 0.plan.
static void layer(const char *path, const std::string &only) {
    if (!library(only)) return;
    const char *step = "yukleme";
    try {
        Version v{};
        TRY(n.Neuron_getVersion(&v));
        line("surum", "OK", text("%u.%u.%u", v.major, v.minor, v.patch));
        FILE *f = std::fopen(path, "rb");
        if (!f) throw Failed{"dosya okunamadi"};
        std::vector<char> file;
        std::vector<char> part(1 << 20);
        for (size_t k; (k = std::fread(part.data(), 1, part.size(), f)) > 0;) file.insert(file.end(), part.begin(), part.begin() + long(k));
        std::fclose(f);
        Net a;
        double t = now();
        TRY(n.NeuronModel_restoreFromCompiledNetwork(&a.model, &a.made, file.data(), file.size()));
        a.ready();
        t = now() - t;
        line(step, "OK", text("%zu bayt, %.0f ms, %zu liste", file.size(), t * 1e3, lists().size()));

        step = "calisma";
        constexpr size_t WORDS = 65536; // 16 words of 2,048 numbers in half precision.
        const size_t ins[] = {WORDS, 1048576, 49152}, outs[] = {2048, WORDS, 16384, 32, WORDS, 32768, 32768, 256, 1024};
        std::vector<Buffer> in, to;
        in.reserve(3), to.reserve(9);
        // As in his engine: the library names the room of the small ones, and only one row of the large ones.
        auto room = [](size_t bytes, size_t told) { return bytes >= 4096 ? bytes : told; };
        for (u32 i = 0; i < 3; ++i) {
            size_t told = 0;
            TRY(n.NeuronCompilation_getInputPaddedSize(a.made, int32_t(i), &told));
            in.emplace_back(std::max(ins[i], told) + 4096);
            in[i].with([&](char *p) { std::memset(p, 0, ins[i]); });
            a.in(i, in[i], 0, room(ins[i], told));
        }
        for (u32 i = 0; i < 9; ++i) {
            size_t told = 0;
            TRY(n.NeuronCompilation_getOutputPaddedSize(a.made, int32_t(i), &told));
            to.emplace_back(std::max(outs[i], told) + 4096);
            to[i].with([&](char *p) { std::memset(p, 0, outs[i]); });
            TRY(n.NeuronExecution_setOutputFromMemory(a.go, i, nullptr, to[i].memory, 0, room(outs[i], told)));
        }
        auto words = [&](unsigned seed) {
            std::mt19937 random(seed);
            std::uniform_real_distribution<float> some(-1, 1);
            in[0].with([&](char *p) {
                for (size_t i = 0; i < WORDS / 2; ++i) {
                    const uint16_t h = half(some(random));
                    std::memcpy(p + 2 * i, &h, 2);
                }
            });
        };
        auto result = [&] {
            std::vector<float> r(WORDS / 2);
            to[1].with([&](char *p) {
                for (size_t i = 0; i < r.size(); ++i) r[i] = whole(reinterpret_cast<uint16_t *>(p)[i]);
            });
            return r;
        };
        words(1);
        const double first = a.run();
        const auto one = result();
        double size = 0;
        for (float x : one) size += double(x) * x;
        size = std::sqrt(size / double(one.size()));
        double best = 9;
        int runs = 0;
        for (const double until = now() + .5; now() < until || runs < 5; ++runs) best = std::min(best, a.run());
        line(step, std::isfinite(size) && size > 0 ? "OK" : "HATA", text("ilk %.2f ms, en iyi %.2f ms, %d kez, buyukluk %.3f%s", first * 1e3, best * 1e3, runs, size, Buffer::plain ? ", duz bellek" : ""));

        // The same words must give the same numbers, and others must not.
        step = "tekrar";
        const double same = wrong(one, to[1]);
        words(2);
        a.run();
        const double other = wrong(one, to[1]);
        words(1);
        a.run();
        const double again = wrong(one, to[1]);
        line(step, same < .001 && again < .001 && other > .01 ? "OK" : "HATA", text("ayni metin %.5f %.5f, baska metin %.3f", same, again, other));
    } catch (const Failed &f) {
        line(step, "HATA", f.why);
    }
}

static void processor(const std::string &folder) {
    std::map<long, int, std::greater<>> cores;
    const int many = int(sysconf(_SC_NPROCESSORS_CONF));
    for (int i = 0; i < many; ++i) {
        long k = 0;
        if (FILE *f = std::fopen(text("/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", i).c_str(), "r")) {
            if (std::fscanf(f, "%ld", &k) != 1) k = 0;
            std::fclose(f);
        }
        ++cores[k / 1000];
    }
    std::string s;
    for (auto [mhz, c] : cores) s += text("%s%dx%ld", s.empty() ? "" : " ", c, mhz);
    line("cekirdek", "OK", s + " MHz");
    std::set<std::string> has;
    if (FILE *f = std::fopen("/proc/cpuinfo", "r")) {
        char l[4000];
        while (std::fgets(l, sizeof l, f)) {
            if (std::strncmp(l, "Features", 8)) continue;
            std::string all = std::string(l) + " ";
            for (char &c : all)
                if (std::strchr("\t\n:", c)) c = ' ';
            for (const char *w : {"asimddp", "i8mm", "sve", "sve2", "sme", "sme2", "bf16"})
                if (all.find(" " + std::string(w) + " ") != std::string::npos) has.insert(w);
        }
        std::fclose(f);
    }
    s.clear();
    for (const auto &h : has) s += (s.empty() ? "" : " ") + h;
    line("yetenek", "OK", s);

    // How fast the memory hands out numbers: this limits how fast a brain on the processor writes.
    double best = 0;
    int with = 0;
    for (const int team : {2, 4, std::max(1, many)}) {
        const size_t each = (size_t(256) << 20) / size_t(team);
        std::vector<char *> blocks;
        for (int i = 0; i < team; ++i) {
            void *p = mmap(nullptr, each, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
            if (p == MAP_FAILED) return line("bellek-hizi", "HATA", "yer yok");
            std::memset(p, i + 1, each), blocks.push_back(static_cast<char *>(p));
        }
        std::atomic<uint64_t> read{0}, keep{0};
        const double start = now(), end = start + .7;
        std::vector<std::thread> all;
        for (char *b : blocks)
            all.emplace_back([&, b] {
                uint64_t a0 = 0, a1 = 0, a2 = 0, a3 = 0, done = 0;
                while (now() < end) {
                    const auto *p = reinterpret_cast<const uint64_t *>(b);
                    for (size_t i = 0; i + 8 <= each / 8; i += 8) a0 += p[i] ^ p[i + 4], a1 += p[i + 1] ^ p[i + 5], a2 += p[i + 2] ^ p[i + 6], a3 += p[i + 3] ^ p[i + 7];
                    done += each;
                }
                read += done, keep += a0 + a1 + a2 + a3;
            });
        for (auto &t : all) t.join();
        const double speed = double(read) / (now() - start) / 1e9;
        if (speed > best) best = speed, with = team;
        for (char *b : blocks) munmap(b, each);
        if (keep == 1) line("", "", "");
    }
    line("bellek-hizi", "OK", text("%.1f GB/sn (%d iş parçacığı)", best, with));

    // Pieces of 1.5 MB from all over a file, as experts that are not in memory would be read.
    const std::string path = folder + "/hiz.bin";
    constexpr size_t BLOCK = 3 << 19, MANY = 256;
    void *block = nullptr;
    if (posix_memalign(&block, 4096, BLOCK)) return;
    std::mt19937_64 random(2);
    for (size_t i = 0; i < BLOCK / 8; ++i) static_cast<uint64_t *>(block)[i] = random();
    int fd = open(path.c_str(), O_CREAT | O_TRUNC | O_WRONLY | O_CLOEXEC, 0600);
    bool good = fd >= 0;
    for (size_t i = 0; good && i < MANY; ++i) good = write(fd, block, BLOCK) == ssize_t(BLOCK);
    if (fd >= 0) good = !fsync(fd) && good, close(fd);
    std::free(block);
    bool direct = true;
    fd = good ? open(path.c_str(), O_RDONLY | O_DIRECT | O_CLOEXEC) : -1;
    if (good && fd < 0) direct = false, fd = open(path.c_str(), O_RDONLY | O_CLOEXEC), posix_fadvise(fd, 0, 0, POSIX_FADV_DONTNEED);
    unlink(path.c_str());
    if (fd < 0) return line("depo-hizi", "HATA", "gecici dosya yazilamadi");
    std::atomic<uint64_t> read{0}, bad{0};
    const double start = now(), end = start + 1;
    std::vector<std::thread> all;
    for (int i = 0; i < 8; ++i)
        all.emplace_back([&, i] {
            void *b = nullptr;
            if (posix_memalign(&b, 4096, BLOCK)) return;
            std::mt19937 any(u32(i) + 9);
            while (now() < end && !bad) {
                const ssize_t k = pread(fd, b, BLOCK, off_t(any() % MANY * BLOCK));
                if (k == ssize_t(BLOCK)) read += BLOCK;
                else ++bad;
            }
            std::free(b);
        });
    for (auto &t : all) t.join();
    line("depo-hizi", bad ? "HATA" : "OK", text("%.2f GB/sn%s", double(read) / (now() - start) / 1e9, direct ? "" : " (önbellekli)"));
    close(fd);
}

static int work(const char *what, const char *folder) {
    if (!std::strcmp(what, "cip")) chip();
    else if (!std::strcmp(what, "dosya")) layer(folder, "");
    else if (!std::strcmp(what, "dosya10")) layer(folder, "libneuronusdk_adapter.10.mtk.so"); // The phone's newer one.
    else processor(folder);
    line("bitti", "OK", what);
    return 0;
}

#ifdef AS_LIBRARY
#include <jni.h>
extern "C" JNIEXPORT void JNICALL Java_io_github_ahmetdurmus1218_jarvis_cipkontrol_ChipService_run(JNIEnv *env, jclass, jstring to) {
    const char *path = env->GetStringUTFChars(to, nullptr);
    if (FILE *f = std::fopen(path, "w")) out = f, work("cip", ""), std::fclose(f);
    env->ReleaseStringUTFChars(to, path);
}
#else
int main(int argc, char **argv) {
    if (argc != 3) return 2;
    const int rc = work(argv[1], argv[2]);
    std::fflush(stdout);
    _exit(rc); // Not through the driver's own farewell, which has nothing left to tell.
}
#endif
