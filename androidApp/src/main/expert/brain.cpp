// The 26B on a phone (D174, and in Rick itself D176): the file stays in storage (mmap) and only the experts a word needs are brought into memory.
//   brain26 <model.gguf> [<room for words>]      then one command a line on stdin; answers are lines "name|..." on stdout.
//     ayar <experts> <threads> <fetch ahead 0|1>      experts for a word (8 as made, 6 faster)
//     yeni <think 0|1>                                forget the chat
//     sor <most tokens> <question>                    \n stands for a new line
//     metin <most tokens> <most thinking tokens> <text>   Rick's own: the whole talk as it stands. \x01 begins and ends a mark of
//                                                     the chat (<|turn>); what was read before is not read again. 0 tokens: read only.
//                                                     \x02 first: only what comes after everything in memory (`son|bos`: nothing is there)
//     dur                                             (any time) stop the answer
//     olcum                                           the whole measurement
//     cik
// No socket and no network call anywhere. Everything it says is about this phone and goes only to the app that started it.
#include <dirent.h>
#include <fcntl.h>
#include <poll.h>
#include <sys/mman.h>
#include <unistd.h>
#if defined(__aarch64__)
#include <sys/auxv.h>
#endif

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <list>
#include <unordered_map>
#include <set>
#include <string>
#include <vector>

#include "ggml-backend.h"
#include "llama-model.h"
#include "llama.h"

namespace {

constexpr int BATCH = 512;
int CONTEXT = 4096;
const char * SYSTEM = "Sen Rick'sin: Türkçe konuşan, kısa ve doğru cevap veren kişisel bir asistan. Yalnız Türkçe yaz. Bilmediğin bir şeyi uydurma, bilmediğini söyle.";

double now() { return std::chrono::duration<double>(std::chrono::steady_clock::now().time_since_epoch()).count(); }

std::string line_safe(const std::string & s) {
    std::string o;
    for (char c : s) o += c == '\n' ? "\\n" : c == '\\' ? "\\\\" : c == '\r' ? "" : std::string(1, c);
    return o;
}

std::string unsafe(const std::string & s) {
    std::string o;
    for (size_t i = 0; i < s.size(); ++i) {
        if (s[i] == '\\' && i + 1 < s.size()) o += s[++i] == 'n' ? '\n' : s[i];
        else o += s[i];
    }
    return o;
}

/** The number after `key` in a small file of /proc, or -1. */
long long proc(const char * file, const char * key) {
    FILE * f = std::fopen(file, "r");
    if (!f) return -1;
    char l[256];
    long long v = -1;
    while (std::fgets(l, sizeof l, f))
        if (!std::strncmp(l, key, std::strlen(key))) { v = std::atoll(l + std::strlen(key)); break; }
    std::fclose(f);
    return v;
}

double read_mb() { return proc("/proc/self/io", "read_bytes:") / 1e6; }

void memory(const char * when) {
    std::printf("bellek|%s|bos %.1f GB|programin kendi payi %.2f GB|dosyadan bellekte %.2f GB\n", when, proc("/proc/meminfo", "MemAvailable:") / 1e6,
                proc("/proc/self/status", "RssAnon:") / 1e6, proc("/proc/self/status", "RssFile:") / 1e6);
}

struct Layer { std::vector<const ggml_tensor *> parts; };

// Trial only. Skip duplicate WILLNEED requests within a byte-limited LRU window.
// Actual mapped pages remain managed by Android. Never pin, evict or copy weights.
struct HintWindow {
    using Entry = std::pair<uintptr_t, size_t>;
    std::list<Entry> recent;
    std::unordered_map<uintptr_t, std::list<Entry>::iterator> index;
    size_t capacity = 0, bytes = 0;
    long long lookups = 0, hits = 0;
    void reset(int mib) {
        recent.clear(); index.clear(); bytes = 0;
        capacity = size_t(mib) * 1024 * 1024;
        hits = lookups = 0;
    }
    bool seen(uintptr_t addr, size_t len) {
        if (!capacity) return false;
        ++lookups;
        auto it = index.find(addr);
        if (it != index.end()) {
            recent.splice(recent.begin(), recent, it->second);
            ++hits;
            return true;
        }
        bytes += len;
        recent.emplace_front(addr, len);
        index.emplace(addr, recent.begin());
        while (bytes > capacity) {
            bytes -= recent.back().second;
            index.erase(recent.back().first);
            recent.pop_back();
        }
        return false;
    }
};

struct Brain {
    HintWindow hints;
    bool measure = false;
    std::string path;
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    llama_sampler * pick = nullptr;
    const llama_vocab * vocab = nullptr;
    int experts = 0, threads = 4, made_with = 0;
    bool ahead = true, think = false;
    std::map<int, Layer> layers;
    int past = 0;
    bool stop = false;
    std::vector<llama_token> had; // What is in memory, as long as only `metin` was used.

    // The router has just chosen: ask the storage for all of these experts at once, before the sum needs them one by one.
    static bool chosen(ggml_tensor * t, bool ask, void * data) {
        auto & b = *static_cast<Brain *>(data);
        static constexpr char NAME[] = "ffn_moe_topk-";
        const bool ours = b.ahead && !std::strncmp(t->name, NAME, sizeof NAME - 1);
        if (ask) return ours;
        if (!ours) return true;
        const auto it = b.layers.find(std::atoi(t->name + sizeof NAME - 1));
        if (it == b.layers.end() || !ggml_backend_buffer_is_host(t->view_src ? t->view_src->buffer : t->buffer)) return true;
        std::set<int> which;
        for (int64_t j = 0; j < t->ne[1]; ++j)
            for (int64_t i = 0; i < t->ne[0]; ++i) which.insert(*reinterpret_cast<const int32_t *>(static_cast<const char *>(t->data) + j * t->nb[1] + i * t->nb[0]));
        static const uintptr_t page = sysconf(_SC_PAGESIZE);
        for (const ggml_tensor * w : it->second.parts)
            for (int e : which) {
                if (e < 0 || e >= w->ne[2]) continue;
                const uintptr_t from = reinterpret_cast<uintptr_t>(w->data) + e * w->nb[2], start = from / page * page;
                if (b.measure && b.hints.seen(from, w->nb[2])) continue;
                madvise(reinterpret_cast<void *>(start), from + w->nb[2] - start, MADV_WILLNEED);
            }
        return true;
    }

    bool open(int wanted) {
        if (model && wanted == experts) return true;
        close();
        llama_model_params p = llama_model_default_params();
        p.n_gpu_layers = 0;
        p.load_mode = LLAMA_LOAD_MODE_MMAP;
        p.use_extra_bufts = false; // Repacked weights would be a second copy, in memory for good.
        llama_model_kv_override o[2] = {};
        if (wanted) {
            o[0].tag = LLAMA_KV_OVERRIDE_TYPE_INT;
            std::snprintf(o[0].key, sizeof o[0].key, "gemma4.expert_used_count");
            o[0].val_i64 = wanted;
            p.kv_overrides = o;
        }
        model = llama_model_load_from_file(path.c_str(), p);
        if (!model) return false;
        vocab = llama_model_get_vocab(model);
        experts = wanted;
        layers.clear();
        for (const auto & [name, t] : llama_internal_get_tensor_map(model))
            if (int il; std::sscanf(name.c_str(), "blk.%d.", &il) == 1 && name.find("_exps.weight") != std::string::npos) layers[il].parts.push_back(t);
        return context();
    }

    bool context() {
        if (ctx) llama_free(ctx);
        llama_context_params c = llama_context_default_params();
        c.n_ctx = CONTEXT, c.n_batch = c.n_ubatch = BATCH, c.n_seq_max = 1, c.n_outputs_max = 1;
        c.n_threads = c.n_threads_batch = threads;
        c.cb_eval = chosen, c.cb_eval_user_data = this;
        c.swa_full = false; // Most layers look only at the last part of the chat: room for that much is enough.
        c.no_perf = true;
        ctx = llama_init_from_model(model, c);
        past = 0;
        if (!pick) {
            pick = llama_sampler_chain_init(llama_sampler_chain_default_params()); // Rick's own settings, with a fixed seed.
            llama_sampler_chain_add(pick, llama_sampler_init_top_k(40));
            llama_sampler_chain_add(pick, llama_sampler_init_top_p(0.95f, 1));
            llama_sampler_chain_add(pick, llama_sampler_init_temp(0.3f));
            llama_sampler_chain_add(pick, llama_sampler_init_dist(7));
        }
        return ctx != nullptr;
    }

    void close() {
        if (ctx) llama_free(ctx), ctx = nullptr;
        if (model) llama_model_free(model), model = nullptr;
        past = 0;
    }

    void use(int n) { threads = n; llama_set_n_threads(ctx, n, n); }
    void forget() { llama_memory_clear(llama_get_memory(ctx), true); past = 0, had.clear(); }

    std::vector<llama_token> tokens(const std::string & s, bool first) const {
        std::vector<llama_token> t(s.size() + 8);
        const int n = llama_tokenize(vocab, s.data(), int(s.size()), t.data(), int(t.size()), first, true);
        t.resize(std::max(n, 0));
        return t;
    }

    /** What the brain's own template writes around a question (checked against it in the tests). */
    std::string wrap(const std::string & q) const {
        std::string s = past ? "<turn|>\n" : std::string("<|turn>system\n") + (think ? "<|think|>\n" : "") + SYSTEM + "<turn|>\n";
        return s + "<|turn>user\n" + q + "<turn|>\n<|turn>model\n" + (think ? "" : "<|channel>thought\n<channel|>");
    }

    static bool said_stop() {
        // "dur" may come while an answer is being written.
        pollfd p{0, POLLIN, 0};
        if (poll(&p, 1, 0) <= 0) return false;
        char c[64];
        const ssize_t n = read(0, c, sizeof c);
        if (n <= 0) std::_Exit(0); // The app has gone.
        return std::string(c, size_t(n)).find("dur") != std::string::npos;
    }

    struct Told {
        bool ok = false;
        int asked = 0, answered = 0;
        double reading = 0, writing = 0, asked_mb = 0, answered_mb = 0;
        std::string text;
        double speed() const { return writing > 0 ? (answered - 1) / writing : 0; }
    };

    Told ask(const std::string & question, int most, bool aloud, bool goes_on = false) {
        Told a;
        had.clear();
        auto in = tokens(wrap(question), past == 0);
        if (past + int(in.size()) + most > CONTEXT) {
            forget();
            in = tokens(wrap(question), true);
            if (aloud) std::printf("not|sohbet uzadi, bastan baslandi\n");
        }
        if (int(in.size()) + 16 > CONTEXT) { if (aloud) std::printf("son|uzun\n"); return a; }
        most = std::min(most, CONTEXT - past - int(in.size()) - 1);
        a.asked = int(in.size());
        const double t = now();
        double mb = read_mb();
        for (size_t i = 0; i < in.size(); i += BATCH) {
            const int n = int(std::min<size_t>(BATCH, in.size() - i));
            if (llama_decode(ctx, llama_batch_get_one(in.data() + i, n))) { if (aloud) std::printf("son|hata\n"); return a; }
            past += n;
            if (aloud) std::printf("okundu|%zu|%zu\n", i + size_t(n), in.size());
        }
        a.reading = now() - t, a.asked_mb = read_mb() - mb;
        mb = read_mb();
        bool thinking = think;
        write(a, most, -1, thinking, aloud, goes_on);
        a.answered_mb = read_mb() - mb;
        if (aloud) std::printf("son|tamam|%d|%.2f|%d|%.1f\n", a.answered, a.speed(), a.asked, a.reading);
        return a;
    }

    /** One word after the other. `budget`: this many of thinking at most, then the answer begins (-1: no limit); they do not count as answer then. */
    void write(Told & a, int most, int budget, bool thinking, bool aloud, bool goes_on) {
        double t = now();
        int thoughts = 0;
        std::string waiting;
        llama_sampler_reset(pick);
        for (int i = 0; i - (budget < 0 ? 0 : thoughts) < most && past + 1 < CONTEXT && !stop; ++i) {
            llama_token id = llama_sampler_sample(pick, ctx, -1);
            if (i == 0) t = now();
            if (thinking && budget >= 0 && ++thoughts > budget) id = tokens("<channel|>", false).at(0);
            ++a.answered;
            if (llama_vocab_is_eog(vocab, id) && !goes_on) break;
            char c[256];
            const int n = llama_token_to_piece(vocab, id, c, sizeof c, 0, true);
            std::string piece(c, size_t(std::max(n, 0)));
            if (piece == "<|channel>") thinking = true, piece = "";
            else if (piece == "<channel|>") thinking = false, piece = "";
            waiting += piece;
            if (!thinking) a.text += piece;
            // A letter may come in pieces: only whole ones are sent.
            size_t whole = waiting.size();
            for (size_t k = 1; k <= 3 && k <= waiting.size(); ++k) {
                const unsigned char ch = static_cast<unsigned char>(waiting[waiting.size() - k]);
                if ((ch & 0xC0) == 0x80) continue;
                if (ch >= 0xC0 && k < size_t(ch >= 0xF0 ? 4 : ch >= 0xE0 ? 3 : 2)) whole = waiting.size() - k;
                break;
            }
            if (aloud && whole) std::printf("%s|%s\n", thinking ? "dusunce" : "parca", line_safe(waiting.substr(0, whole)).c_str());
            waiting.erase(0, whole);
            if (llama_decode(ctx, llama_batch_get_one(&id, 1))) break;
            ++past;
            had.push_back(id);
            if (aloud && said_stop()) break;
        }
        a.writing = now() - t, a.ok = true;
    }

    /** The whole talk as text: goes on from where it is the same as what is in memory. */
    void talk(const std::string & text, int most, int budget) {
        const bool after = !text.empty() && text[0] == '\x02';
        if (after && (had.empty() || int(had.size()) != past)) { std::printf("son|bos\n"); return; }
        std::vector<llama_token> in;
        if (after) in = had;
        else if (llama_vocab_get_add_bos(vocab)) in.push_back(llama_vocab_bos(vocab));
        bool mark = false;
        for (size_t i = after; i <= text.size();) {
            const size_t j = std::min(text.find('\x01', i), text.size());
            const std::string part = text.substr(i, j - i);
            std::vector<llama_token> t(part.size() + 8);
            // Only Rick's own marks are marks; the same letters in a message are letters.
            t.resize(size_t(std::max(0, llama_tokenize(vocab, part.data(), int(part.size()), t.data(), int(t.size()), false, mark))));
            in.insert(in.end(), t.begin(), t.end());
            mark = !mark, i = j + 1;
        }
        if (int(in.size()) + std::max(most, 1) + std::max(budget, 0) + 16 > CONTEXT) { std::printf("son|uzun|%zu\n", in.size()); return; }
        if (int(had.size()) != past) forget();
        size_t same = 0;
        while (same < had.size() && same < in.size() && had[same] == in[same]) ++same;
        if (most > 0 && same == in.size()) --same; // The last one is read again: the first word comes out of it.
        if (same < had.size()) {
            // Most layers keep only the last part of the talk: going back further than that means reading it all again.
            auto * m = llama_get_memory(ctx);
            if (llama_memory_seq_pos_min(m, 0) > std::max(0, int(same) - llama_model_n_swa(model)) || !llama_memory_seq_rm(m, 0, int(same), -1)) forget(), same = 0;
            else had.resize(same), past = int(same);
        }
        Told a;
        const auto io = measure ? proc("/proc/self/io", "read_bytes:") : -1;
        a.asked = int(in.size() - same);
        const double t = now();
        for (size_t i = same; i < in.size();) {
            const int n = int(std::min<size_t>(BATCH / 2, in.size() - i));
            if (llama_decode(ctx, llama_batch_get_one(in.data() + i, n))) { forget(); std::printf("son|hata\n"); return; }
            had.insert(had.end(), in.begin() + long(i), in.begin() + long(i) + n);
            past += n, i += size_t(n);
            std::printf("okundu|%zu|%zu\n", i - same, in.size() - same);
            if (i < in.size() && said_stop()) { std::printf("son|durdu\n"); return; }
        }
        a.reading = now() - t;
        // The talk may end inside a thought: then the brain goes on thinking.
        const llama_token opens = tokens("<|channel>", false).at(0), closes = tokens("<channel|>", false).at(0);
        bool thinking = false;
        for (size_t i = in.size(); i-- > 0 && in.size() - i < 8;)
            if (in[i] == opens || in[i] == closes) { thinking = in[i] == opens; break; }
        if (most > 0) write(a, most, budget, thinking, true, false);
        std::printf("son|tamam|%d|%.2f|%d|%.3f|%zu", a.answered, a.speed(), a.asked, a.reading, same);
        if (measure) {
            const auto end = proc("/proc/self/io", "read_bytes:");
            std::printf("|%d|%d|%zu|%lld|%lld|%lld|%lld|%lld", threads, int(ahead), hints.capacity >> 20,
                        hints.hits, hints.lookups, io >= 0 && end >= io ? end - io : -1,
                        proc("/proc/self/status", "RssAnon:"), proc("/proc/self/status", "RssFile:"));
        }
        std::printf("\n");
    }
};

int best_cores() {
    // How many cores are not of the smallest kind.
    std::vector<long> f;
    for (int i = 0; i < 64; ++i) {
        char p[96];
        std::snprintf(p, sizeof p, "/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", i);
        FILE * x = std::fopen(p, "r");
        if (!x) break;
        long v = 0;
        if (std::fscanf(x, "%ld", &v) == 1) f.push_back(v);
        std::fclose(x);
    }
    std::string s;
    for (long v : f) s += (s.empty() ? "" : " ") + std::to_string(v / 1000);
    std::printf("cekirdek|%ld|%s MHz\n", sysconf(_SC_NPROCESSORS_ONLN), s.empty() ? "?" : s.c_str());
    return int(sysconf(_SC_NPROCESSORS_ONLN));
}

const std::vector<std::pair<const char *, const char *>> ASK = {
    {"yemek", "Bugün biraz yorgunum. Akşam için hafif bir yemek önerir misin?"},
    {"dilekçe", "Ev sahibime kira artışının yasal sınırı aştığını anlatan kısa ve nazik bir dilekçe yaz."},
    {"hesap", "Bir işi Ali 6 saatte, Veli 3 saatte bitiriyor. Birlikte kaç saatte bitirirler? Adım adım anlat."},
    {"program", "Python ile bir klasördeki fotoğrafları tarihine göre klasörlere ayıran bir betik yaz."},
};

const char * NOTE =
    "Yeşilova Belediyesi'nin 14 Mart tarihli duyurusuna göre pazar yeri 3 Nisan'da Çınar Caddesi'ndeki yeni alana taşınıyor. Yeni alanda 126 tezgâh ve 80 araçlık otopark var. "
    "Pazar yine perşembe günleri 08.00-19.00 arasında kurulacak. Tezgâh kirası aylık 1.450 liradan 1.600 liraya çıkıyor; ilk iki ay eski kira alınacak. Esnaf, başvurusunu 25 Mart'a "
    "kadar belediyenin zabıta müdürlüğüne yapacak; başvuru sırasında kimlik, vergi levhası ve son iki ayın kira makbuzu istenecek. Yer seçimi 28 Mart'ta kura ile yapılacak ve sonuçlar aynı "
    "gün belediye binasında asılacak. Eski alan, taşınmanın ardından çocuk parkı ve küçük bir kütüphane olarak düzenlenecek; çalışmaların eylül ayında bitmesi bekleniyor. Belediye, pazara "
    "gelenler için 12 ve 27 numaralı otobüslerin güzergâhını değiştirdi: iki hat da perşembe günleri her on beş dakikada bir yeni pazar alanının önünde duracak. Yaşlılar ve engelliler için "
    "ayrıca ücretsiz bir servis konuldu; servis, saat başı eski alandan kalkacak. Soru sormak isteyenler çağrı merkezini hafta içi 09.00 ile 17.00 arasında arayabilir. ";

void tell(const std::string & what, const Brain::Told & a) {
    std::printf("olcu|%s|%d parca|%.2f parca/sn|parca basina %.1f MB|soru %d parca %.1f sn %.0f MB|%s\n", what.c_str(), a.answered, a.speed(), a.answered ? a.answered_mb / a.answered : 0., a.asked,
                a.reading, a.asked_mb, line_safe(a.text.substr(0, 400)).c_str());
}

void measure(Brain & b, int cores) {
    const auto step = [](int n, const char * s) { std::printf("adim|%d|%s\n", n, s); };
    const auto one = [&](const std::string & name, const char * q, int most, bool on = true) {
        b.forget();
        auto a = b.ask(q, most, false, on);
        tell(name, a);
        return a;
    };
    b.think = false;
    if (!b.open(0)) { std::printf("bitti|HATA|acilmadi\n"); std::fflush(stdout); std::_Exit(1); } // As it was made, whatever a chat before used.
    memory("basta");
    step(1, "Beyin ısınıyor");
    b.use(std::min(4, cores));
    b.ahead = true;
    one("ilk soru (soguk)", ASK[0].second, 64);
    memory("isininca");
    step(2, "Çekirdek sayısı seçiliyor");
    double best = 0;
    int which = b.threads;
    for (int n : {2, 4, 6, 8}) {
        if (n > cores) break;
        b.use(n);
        const double v = one("cekirdek " + std::to_string(n), ASK[0].second, 32).speed();
        if (v > best) best = v, which = n;
    }
    b.use(which);
    std::printf("secim|cekirdek|%d\n", which);
    step(3, "Önden okuma deneniyor");
    // Four different questions, off - on - on - off, so that the memory filling up favours neither.
    double with = 0, without = 0;
    static const char * const OTHER[] = {"İstanbul'un fethi neden önemliydi? Kısaca anlat.", "Evde küçük bir balkonda hangi sebzeleri yetiştirebilirim?",
                                         "Bana üç günlük bir Kapadokya gezisi planla.", "Araba lastiği ne zaman değiştirilir, nasıl anlarım?"};
    for (int k = 0; k < 4; ++k) {
        b.ahead = k == 1 || k == 2;
        (b.ahead ? with : without) += one(b.ahead ? "onden okuma acik" : "onden okuma kapali", OTHER[k], 32).speed();
    }
    b.ahead = with >= without;
    std::printf("secim|onden okuma|%d\n", b.ahead);
    step(4, "Asıl ölçüm: dört ayrı soru");
    double sum = 0, wait = 0;
    for (const auto & [name, q] : ASK) { const auto a = one(std::string("8 uzman, ") + name, q, 96, false); sum += a.speed(), wait += a.reading; }
    std::printf("sonuc|hiz8|%.2f\nsonuc|bekleme|%.1f\n", sum / double(ASK.size()), wait / double(ASK.size()));
    memory("dort soru sonra");
    step(5, "Uzun yazı okutuluyor");
    const auto l = one("uzun yazi", (std::string(NOTE) + NOTE + "\nBu duyuruyu iki cümleyle özetle.").c_str(), 64, false);
    std::printf("sonuc|uzun|%d|%.1f\n", l.asked, l.reading);
    step(6, "Hızlı ayar: kelime başına 6 uzman");
    if (!b.open(6)) { std::printf("bitti|HATA|acilmadi\n"); std::fflush(stdout); std::_Exit(1); }
    b.use(which);
    sum = 0;
    for (const auto & [name, q] : ASK) sum += one(std::string("6 uzman, ") + name, q, 96, false).speed();
    std::printf("sonuc|hiz6|%.2f\n", sum / double(ASK.size()));
    step(7, "Isınınca yavaşlıyor mu");
    const auto e = one("sonda, 6 uzman", ASK[1].second, 160);
    std::printf("sonuc|sonda6|%.2f\n", e.speed());
    memory("sonda");
    std::printf("bitti|OK\n");
}

} // namespace

int main(int argc, char ** argv) {
    setvbuf(stdout, nullptr, _IOLBF, 1 << 16);
    if (argc < 2) return 2;
#if defined(__aarch64__)
    // The sums are built for these two: every strong phone since 2022 has them.
    if (!(getauxval(AT_HWCAP) >> 20 & 1) || !(getauxval(AT_HWCAP2) >> 13 & 1)) return std::printf("bitti|HATA|islemci\n"), 3;
#endif
    llama_log_set([](ggml_log_level l, const char * s, void *) { if (l >= GGML_LOG_LEVEL_WARN && l != GGML_LOG_LEVEL_CONT) std::fputs(s, stderr); }, nullptr);
    llama_backend_init();
    const int cores = best_cores();
    Brain b;
    b.path = argv[1];
    if (argc > 2) CONTEXT = std::clamp(std::atoi(argv[2]), 1024, 32768);
    b.threads = std::min(4, cores);
    const double t = now();
    if (!b.open(0)) return std::printf("bitti|HATA|acilmadi\n"), 1;
    b.experts = 0;
    std::printf("hazir|%.1f|%zu uzman katmani\n", now() - t, b.layers.size());
    char * l = nullptr;
    size_t room = 0;
    setvbuf(stdin, nullptr, _IONBF, 0); // "dur" is read beside it.
    for (ssize_t n; (n = getline(&l, &room, stdin)) > 0;) {
        std::string s(l, size_t(n));
        while (!s.empty() && (s.back() == '\n' || s.back() == '\r')) s.pop_back();
        if (s == "cik") break;
        if (int e, k, a; std::sscanf(s.c_str(), "ayar %d %d %d", &e, &k, &a) == 3) {
            if (!b.open(e == 8 ? 0 : e)) return std::printf("bitti|HATA|acilmadi\n"), 1;
            b.use(std::clamp(k, 1, cores)), b.ahead = a;
            int mib = 0;
            b.measure = std::sscanf(s.c_str(), "ayar %d %d %d %d", &e, &k, &a, &mib) == 4;
            b.hints.reset(std::clamp(mib, 0, 4096));
            std::printf("ayarlandi\n");
        } else if (s.rfind("yeni ", 0) == 0) b.forget(), b.think = s == "yeni 1", std::printf("yenilendi\n");
        else if (s.rfind("sor ", 0) == 0) {
            char * q;
            const int most = int(std::strtol(s.c_str() + 4, &q, 10));
            b.ask(unsafe(*q ? q + 1 : q), std::clamp(most, 1, CONTEXT / 2), true);
        } else if (s.rfind("metin ", 0) == 0) {
            char * q;
            const int most = int(std::strtol(s.c_str() + 6, &q, 10)), budget = int(std::strtol(q, &q, 10));
            b.talk(unsafe(*q ? q + 1 : q), std::clamp(most, 0, CONTEXT / 2), std::clamp(budget, 0, CONTEXT / 2));
        } else if (s == "olcum") measure(b, cores);
        else if (s != "dur" && !s.empty()) std::printf("anlamadim\n");
    }
    b.close();
    return 0;
}
