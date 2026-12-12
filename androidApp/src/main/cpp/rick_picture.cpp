// D71: JNI bridge from the Studio to stable-diffusion.cpp. One context holds the GGUF model while the app
// draws; the Kotlin side (SdCpp.kt) frees it after the picture so the memory goes back to the phone.
#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <cstring>
#include <mutex>
#include <string>
#include <unistd.h>
#include <vector>

#include "stable-diffusion.h"

#define TAG "RickPicture"

namespace {
std::mutex g_error_lock;
std::string g_error;

void set_error(const std::string& e) {
    std::lock_guard<std::mutex> guard(g_error_lock);
    g_error = e;
    __android_log_print(ANDROID_LOG_WARN, TAG, "%s", e.c_str());
}

std::string last_sd_error(const char* what, sd_status_t status) {
    const char* detail = sd_get_last_error();
    return std::string(what) + " (" + std::to_string(static_cast<int>(status)) + "): " + (detail ? detail : "");
}

void log_cb(enum sd_log_level_t level, const char* text, void*) {
    if (level >= SD_LOG_WARN) __android_log_print(ANDROID_LOG_WARN, TAG, "%s", text);
}

// D82: what the engine is doing, for the Studio to show (a picture takes minutes on a phone), and the
// context being drawn with, so "Durdur" can stop it. Read by polling from Kotlin; no calls into Java here.
enum Phase { IDLE = 0, LOADING = 1, READING = 2, SAMPLING = 3, DECODING = 4 };
std::atomic<int> g_phase{IDLE};
std::atomic<long long> g_done{0}, g_total{0};
std::atomic<int> g_preview_version{0};
std::mutex g_preview_lock;
std::vector<unsigned char> g_preview;
int g_preview_dims[3] = {0, 0, 0};
std::mutex g_run_lock;
sd_ctx_t* g_running = nullptr;
std::atomic<bool> g_cancel{false};

void keep_preview(const sd_tensor_t* t) {
    if (!t || sd_tensor_type(t) != SD_TENSOR_U8) return;
    const int c = static_cast<int>(sd_tensor_dim(t, 0)), w = static_cast<int>(sd_tensor_dim(t, 1)), h = static_cast<int>(sd_tensor_dim(t, 2));
    const size_t bytes = sd_tensor_byte_size(t);
    if (c < 3 || w < 1 || h < 1 || bytes < static_cast<size_t>(c) * w * h) return;
    std::lock_guard<std::mutex> guard(g_preview_lock);
    const auto* data = static_cast<const unsigned char*>(sd_tensor_data(t));
    g_preview.assign(data, data + static_cast<size_t>(c) * w * h);
    g_preview_dims[0] = w; g_preview_dims[1] = h; g_preview_dims[2] = c;
    g_preview_version.fetch_add(1);
}

void progress_cb(const sd_generation_progress_t* p, void*) {
    if (!p || !p->stage) return;
    const std::string stage = p->stage;
    if (stage == "loading") {
        // The decoder is read only after the last step: that is still the finishing, not a new loading.
        if (g_phase.load() >= SAMPLING) return;
        g_phase = LOADING;
    } else if (stage == "executing") {
        if (g_phase.load() < READING) g_phase = READING;
        return;
    } else if (stage == "sampling") {
        g_phase = (p->total > 0 && p->completed >= p->total) ? DECODING : SAMPLING;
        const auto* s = static_cast<const sd_sampling_progress_t*>(p->stage_data);
        if (s && s->denoised.frame_count > 0 && s->denoised.frames) keep_preview(s->denoised.frames[0]);
    } else if (stage == "tiling") {
        if (g_phase.load() < DECODING) return; // tiles of the text encoder or the sampler: keep the step count
    } else {
        return;
    }
    g_done = p->completed;
    g_total = p->total;
}

// Progress, with a first look from the latents ("proj": a fixed colour projection, nearly free). Without
// a known projection for the model the engine refuses those options: progress then comes without it.
void watch(sd_ctx_t* ctx) {
    sd_progress_options_t opts{};
    opts.console_progress = false;
    opts.preview.mode = "proj";
    opts.preview.interval = 1;
    opts.preview.denoised = true;
    opts.preview.noisy = false;
    if (sd_ctx_set_progress_callback(ctx, progress_cb, nullptr, &opts) != SD_STATUS_OK) {
        sd_progress_options_t plain{};
        plain.console_progress = false;
        if (sd_ctx_set_progress_callback(ctx, progress_cb, nullptr, &plain) != SD_STATUS_OK)
            __android_log_print(ANDROID_LOG_WARN, TAG, "no progress callback: %s", sd_get_last_error() ? sd_get_last_error() : "");
    }
}

// One generation at a time: marks [ctx] as the one "Durdur" stops. False when a stop came before it began.
bool begin_run(sd_ctx_t* ctx) {
    std::lock_guard<std::mutex> guard(g_run_lock);
    g_phase = LOADING; g_done = 0; g_total = 0;
    {
        std::lock_guard<std::mutex> p(g_preview_lock);
        g_preview.clear();
        g_preview_dims[0] = g_preview_dims[1] = g_preview_dims[2] = 0;
    }
    g_preview_version.fetch_add(1);
    if (g_cancel.exchange(false)) return false;
    g_running = ctx;
    return true;
}

void end_run() {
    std::lock_guard<std::mutex> guard(g_run_lock);
    g_running = nullptr;
    g_phase = IDLE;
    g_cancel = false;
}

std::string str(JNIEnv* env, jstring s) {
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}
}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeOpen(JNIEnv* env, jobject, jstring model, jstring taesd, jint threads) {
    sd_set_log_callback(log_cb, nullptr, false);
    sd_ctx_opt_t* opt = sd_ctx_opt_create();
    if (!opt) { set_error("no memory for options"); return 0; }
    const std::string path = str(env, model);
    // sd.cpp loads lazily, so a missing file would only fail at the first picture: refuse it here.
    if (access(path.c_str(), R_OK) != 0) {
        set_error("model file not readable: " + path);
        sd_opt_free(reinterpret_cast<sd_opt_t*>(opt));
        return 0;
    }
    sd_status_t st = sd_opt_set_string(reinterpret_cast<sd_opt_t*>(opt), "model_path", path.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_int(reinterpret_cast<sd_opt_t*>(opt), "n_threads", threads);
    // Weights read straight from the file: clean pages Android can reclaim, not ~1.7 GB of the app's own.
    if (st == SD_STATUS_OK) st = sd_opt_set_bool(reinterpret_cast<sd_opt_t*>(opt), "enable_mmap", true);
    // TAESD instead of the full VAE: the last step takes ~3 s instead of ~30 s on a CPU.
    std::string tiny;
    if (taesd) tiny = str(env, taesd);
    if (!tiny.empty() && access(tiny.c_str(), R_OK) != 0) {
        set_error("decoder file not readable: " + tiny);
        sd_opt_free(reinterpret_cast<sd_opt_t*>(opt));
        return 0;
    }
    if (st == SD_STATUS_OK && !tiny.empty()) st = sd_opt_set_string(reinterpret_cast<sd_opt_t*>(opt), "taesd_path", tiny.c_str());
    if (st != SD_STATUS_OK) {
        set_error(last_sd_error("options", st));
        sd_opt_free(reinterpret_cast<sd_opt_t*>(opt));
        return 0;
    }
    sd_ctx_t* ctx = nullptr;
    st = sd_ctx_create(opt, &ctx);
    sd_opt_free(reinterpret_cast<sd_opt_t*>(opt));
    if (st != SD_STATUS_OK || !ctx) {
        set_error(last_sd_error("load", st));
        return 0;
    }
    watch(ctx);
    return reinterpret_cast<jlong>(ctx);
}

// Returns packed RGB (width * height * 3 bytes, row by row) or null; [out] receives width, height, channels.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeDraw(JNIEnv* env, jobject, jlong handle, jstring prompt, jlong seed,
                                                              jint steps, jint width, jint height, jstring method, jfloat cfg,
                                                              jintArray out) {
    auto* ctx = reinterpret_cast<sd_ctx_t*>(handle);
    if (!ctx) { set_error("no context"); return nullptr; }
    sd_img_gen_opt_t* opt = sd_img_gen_opt_create();
    if (!opt) { set_error("no memory for options"); return nullptr; }
    auto* o = reinterpret_cast<sd_opt_t*>(opt);
    const std::string p = str(env, prompt), sm = str(env, method);
    sd_status_t st = sd_opt_set_string(o, "prompt", p.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "seed", seed);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "width", width);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "height", height);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "sample.steps", steps);
    if (st == SD_STATUS_OK) st = sd_opt_set_float(o, "sample.guidance.txt_cfg", cfg);
    if (st == SD_STATUS_OK) st = sd_opt_set_string(o, "sample.method", sm.c_str());
    if (st != SD_STATUS_OK) {
        set_error(last_sd_error("options", st));
        sd_opt_free(o);
        return nullptr;
    }
    if (!begin_run(ctx)) {
        set_error("stopped");
        sd_opt_free(o);
        return nullptr;
    }
    sd_result_t* result = nullptr;
    st = sd_generate_image(ctx, opt, &result);
    end_run();
    sd_opt_free(o);
    if (st != SD_STATUS_OK || !result || sd_result_get_image_count(result) < 1) {
        set_error(last_sd_error("draw", st));
        if (result) sd_result_free(result);
        return nullptr;
    }
    const sd_tensor_t* image = sd_result_get_image(result, 0);
    const jint c = static_cast<jint>(sd_tensor_dim(image, 0));
    const jint w = static_cast<jint>(sd_tensor_dim(image, 1));
    const jint h = static_cast<jint>(sd_tensor_dim(image, 2));
    const size_t bytes = sd_tensor_byte_size(image);
    if (sd_tensor_type(image) != SD_TENSOR_U8 || c < 3 || bytes < static_cast<size_t>(w) * h * c) {
        set_error("unexpected image tensor");
        sd_result_free(result);
        return nullptr;
    }
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(bytes));
    if (arr) env->SetByteArrayRegion(arr, 0, static_cast<jsize>(bytes), reinterpret_cast<const jbyte*>(sd_tensor_data(image)));
    const jint dims[3] = {w, h, c};
    env->SetIntArrayRegion(out, 0, 3, dims);
    sd_result_free(result);
    return arr;
}

// D80: Z-Image-Turbo. The diffusion model GGUF + Qwen3 4B GGUF (reads the words) + the FLUX VAE.
extern "C" JNIEXPORT jlong JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeOpenDit(JNIEnv* env, jobject, jstring model, jstring textEncoder,
                                                                 jstring vae, jint threads) {
    sd_set_log_callback(log_cb, nullptr, false);
    const std::string m = str(env, model), t = str(env, textEncoder), v = str(env, vae);
    for (const std::string* path : {&m, &t, &v}) {
        if (access(path->c_str(), R_OK) != 0) { set_error("file not readable: " + *path); return 0; }
    }
    sd_ctx_opt_t* opt = sd_ctx_opt_create();
    if (!opt) { set_error("no memory for options"); return 0; }
    auto* o = reinterpret_cast<sd_opt_t*>(opt);
    sd_status_t st = sd_opt_set_string(o, "diffusion_model_path", m.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_string(o, "llm_path", t.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_string(o, "vae_path", v.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "n_threads", threads);
    // Weights read straight from the files: clean pages the phone can reclaim (the text encoder's are
    // not touched again once the words are read).
    if (st == SD_STATUS_OK) st = sd_opt_set_bool(o, "enable_mmap", true);
    if (st != SD_STATUS_OK) {
        set_error(last_sd_error("options", st));
        sd_opt_free(o);
        return 0;
    }
    sd_ctx_t* ctx = nullptr;
    st = sd_ctx_create(opt, &ctx);
    sd_opt_free(o);
    if (st != SD_STATUS_OK || !ctx) {
        set_error(last_sd_error("load", st));
        return 0;
    }
    watch(ctx);
    return reinterpret_cast<jlong>(ctx);
}

// D76: the video model. Self-Forcing (Wan 2.1 1.3B) GGUF + umT5 text encoder GGUF + TAEHV decoder.
extern "C" JNIEXPORT jlong JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeOpenVideo(JNIEnv* env, jobject, jstring model, jstring textEncoder,
                                                                   jstring decoder, jboolean tiny, jint threads) {
    sd_set_log_callback(log_cb, nullptr, false);
    const std::string m = str(env, model), t = str(env, textEncoder), d = str(env, decoder);
    for (const std::string* path : {&m, &t, &d}) {
        if (access(path->c_str(), R_OK) != 0) { set_error("file not readable: " + *path); return 0; }
    }
    sd_ctx_opt_t* opt = sd_ctx_opt_create();
    if (!opt) { set_error("no memory for options"); return 0; }
    auto* o = reinterpret_cast<sd_opt_t*>(opt);
    sd_status_t st = sd_opt_set_string(o, "diffusion_model_path", m.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_string(o, "t5xxl_path", t.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_string(o, tiny ? "taesd_path" : "vae_path", d.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "n_threads", threads);
    // Weights read straight from the files (clean pages the phone can reclaim).
    if (st == SD_STATUS_OK) st = sd_opt_set_bool(o, "enable_mmap", true);
    if (st != SD_STATUS_OK) {
        set_error(last_sd_error("options", st));
        sd_opt_free(o);
        return 0;
    }
    sd_ctx_t* ctx = nullptr;
    st = sd_ctx_create(opt, &ctx);
    sd_opt_free(o);
    if (st != SD_STATUS_OK || !ctx) {
        set_error(last_sd_error("load", st));
        return 0;
    }
    if (!sd_ctx_supports_video_generation(ctx)) {
        set_error("model does not make video");
        sd_ctx_free(ctx);
        return 0;
    }
    watch(ctx);
    return reinterpret_cast<jlong>(ctx);
}

// Returns every frame as packed RGB, one after another (width * height * 3 bytes each), or null;
// [out] receives width, height, channels, frames, fps.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeVideo(JNIEnv* env, jobject, jlong handle, jstring prompt, jstring negative,
                                                               jlong seed, jint steps, jint width, jint height, jint frames, jint fps,
                                                               jfloat shift, jstring method, jfloat cfg, jboolean tiled, jintArray out) {
    auto* ctx = reinterpret_cast<sd_ctx_t*>(handle);
    if (!ctx) { set_error("no context"); return nullptr; }
    sd_vid_gen_opt_t* opt = sd_vid_gen_opt_create();
    if (!opt) { set_error("no memory for options"); return nullptr; }
    auto* o = reinterpret_cast<sd_opt_t*>(opt);
    const std::string p = str(env, prompt), n = str(env, negative), sm = str(env, method);
    sd_status_t st = sd_opt_set_string(o, "prompt", p.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_string(o, "negative_prompt", n.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "seed", seed);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "width", width);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "height", height);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "video_frames", frames);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "fps", fps);
    if (st == SD_STATUS_OK) st = sd_opt_set_int(o, "sample.steps", steps);
    if (st == SD_STATUS_OK) st = sd_opt_set_string(o, "sample.method", sm.c_str());
    if (st == SD_STATUS_OK) st = sd_opt_set_float(o, "sample.flow_shift", shift);
    if (st == SD_STATUS_OK) st = sd_opt_set_float(o, "sample.guidance.txt_cfg", cfg);
    // Decoding a whole clip at once needs several GB more than the drawing; tiles keep it bounded.
    if (st == SD_STATUS_OK && tiled) st = sd_opt_set_bool(o, "vae_tiling.enabled", true);
    if (st != SD_STATUS_OK) {
        set_error(last_sd_error("options", st));
        sd_opt_free(o);
        return nullptr;
    }
    if (!begin_run(ctx)) {
        set_error("stopped");
        sd_opt_free(o);
        return nullptr;
    }
    sd_result_t* result = nullptr;
    st = sd_generate_video(ctx, opt, &result);
    end_run();
    sd_opt_free(o);
    const sd_video_t* video = (st == SD_STATUS_OK && result) ? sd_result_get_video(result) : nullptr;
    if (!video || !video->data) {
        set_error(last_sd_error("video", st));
        if (result) sd_result_free(result);
        return nullptr;
    }
    const sd_tensor_t* t = video->data;
    if (sd_tensor_type(t) != SD_TENSOR_U8 || sd_tensor_rank(t) != 4) {
        set_error("unexpected video tensor");
        sd_result_free(result);
        return nullptr;
    }
    const jint c = static_cast<jint>(sd_tensor_dim(t, 0));
    const jint w = static_cast<jint>(sd_tensor_dim(t, 1));
    const jint h = static_cast<jint>(sd_tensor_dim(t, 2));
    const jint f = static_cast<jint>(sd_tensor_dim(t, 3));
    const size_t bytes = sd_tensor_byte_size(t);
    if (c < 3 || f < 1 || bytes < static_cast<size_t>(w) * h * c * f || bytes > static_cast<size_t>(INT32_MAX)) {
        set_error("unexpected video size");
        sd_result_free(result);
        return nullptr;
    }
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(bytes));
    if (arr) env->SetByteArrayRegion(arr, 0, static_cast<jsize>(bytes), reinterpret_cast<const jbyte*>(sd_tensor_data(t)));
    const jint dims[5] = {w, h, c, f, video->fps > 0 ? video->fps : fps};
    env->SetIntArrayRegion(out, 0, 5, dims);
    sd_result_free(result);
    return arr;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeClose(JNIEnv*, jobject, jlong handle) {
    if (handle) sd_ctx_free(reinterpret_cast<sd_ctx_t*>(handle));
}

extern "C" JNIEXPORT jstring JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeLastError(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(g_error_lock);
    return env->NewStringUTF(g_error.c_str());
}

// D82: [out] = phase, steps done, steps in all, preview version. Polled by the Studio while it draws.
extern "C" JNIEXPORT void JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeProgress(JNIEnv* env, jobject, jintArray out) {
    const jint v[4] = {g_phase.load(), static_cast<jint>(g_done.load()), static_cast<jint>(g_total.load()), g_preview_version.load()};
    env->SetIntArrayRegion(out, 0, 4, v);
}

// The latest first look as packed RGB, or null; [out] receives width, height, channels.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativePreview(JNIEnv* env, jobject, jintArray out) {
    std::lock_guard<std::mutex> guard(g_preview_lock);
    if (g_preview.empty()) return nullptr;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(g_preview.size()));
    if (!arr) return nullptr;
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(g_preview.size()), reinterpret_cast<const jbyte*>(g_preview.data()));
    env->SetIntArrayRegion(out, 0, 3, g_preview_dims);
    return arr;
}

// "Durdur": the engine stops at its next check (between steps, or between parts of the model while it loads).
extern "C" JNIEXPORT void JNICALL
Java_io_github_ahmetdurmus1218_jarvis_android_SdCpp_nativeCancel(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> guard(g_run_lock);
    if (g_running) sd_cancel_generation(g_running, SD_CANCEL_ALL);
    else g_cancel = true;
}
