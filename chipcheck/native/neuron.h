// The few calls of the phone's own Neuron library that this check needs, looked up by name while it runs (D168).
// The library is MediaTek's and lies on the phone; nothing of it is in this app. The operand and operation numbers are
// those of Android's public Neural Networks API, which Neuron follows.
#pragma once
#include <cstddef>
#include <cstdint>
#include <dlfcn.h>
#include <string>

struct AHardwareBuffer;
namespace neuron {
struct Version { uint8_t major, minor, patch; };
struct Operand { int32_t type; uint32_t count; const uint32_t *dims; float scale; int32_t zero; };
constexpr int32_t BOOL = 6, INT32 = 1, TENSOR_INT32 = 4, TENSOR_FLOAT16 = 8;
constexpr int32_t FULLY_CONNECTED = 9, BATCH_MATMUL = 102;
constexpr int32_t PREFER_SUSTAINED = 2;
using Any = void *;

struct Api {
    void *lib = nullptr;
    std::string name, missing;
#define CALLS(X)                                                                                                       \
    X(Neuron_getVersion, (Version *))                                                                                  \
    X(Neuron_getDeviceCount, (uint32_t *))                                                                             \
    X(Neuron_getDevice, (uint32_t, Any *))                                                                             \
    X(NeuronDevice_getName, (Any, const char **))                                                                      \
    X(NeuronModel_create, (Any *))                                                                                     \
    X(NeuronModel_addOperand, (Any, const Operand *))                                                                  \
    X(NeuronModel_setOperandValue, (Any, int32_t, const void *, size_t))                                               \
    X(NeuronModel_addOperation, (Any, int32_t, uint32_t, const uint32_t *, uint32_t, const uint32_t *))                \
    X(NeuronModel_identifyInputsAndOutputs, (Any, uint32_t, const uint32_t *, uint32_t, const uint32_t *))             \
    X(NeuronModel_suppressInputConversion, (Any, bool))                                                                \
    X(NeuronModel_suppressOutputConversion, (Any, bool))                                                               \
    X(NeuronModel_finish, (Any))                                                                                       \
    X(NeuronModel_getSupportedOperationsForDevices, (Any, const Any *, uint32_t, bool *))                              \
    X(NeuronModel_restoreFromCompiledNetwork, (Any *, Any *, const void *, size_t))                                    \
    X(NeuronCompilation_create, (Any, Any *))                                                                          \
    X(NeuronCompilation_setPreference, (Any, int32_t))                                                                 \
    X(NeuronCompilation_finish, (Any))                                                                                 \
    X(NeuronCompilation_getCompiledNetworkSize, (Any, size_t *))                                                       \
    X(NeuronCompilation_storeCompiledNetwork, (Any, void *, size_t))                                                   \
    X(NeuronCompilation_getInputPaddedSize, (Any, int32_t, size_t *))                                                  \
    X(NeuronCompilation_getOutputPaddedSize, (Any, int32_t, size_t *))                                                 \
    X(NeuronMemory_createFromAHardwareBuffer, (const AHardwareBuffer *, Any *))                                        \
    X(NeuronExecution_create, (Any, Any *))                                                                            \
    X(NeuronExecution_setBoostHint, (Any, uint8_t))                                                                    \
    X(NeuronExecution_setInputFromMemory, (Any, uint32_t, const Operand *, Any, size_t, size_t))                       \
    X(NeuronExecution_setOutputFromMemory, (Any, uint32_t, const Operand *, Any, size_t, size_t))                      \
    X(NeuronExecution_compute, (Any))
#define X(n, args) int(*n) args = nullptr;
    CALLS(X)
#undef X
    bool open(const std::string &file) {
        lib = dlopen(file.c_str(), RTLD_NOW | RTLD_LOCAL);
        if (!lib) {
            const char *e = dlerror();
            missing = e ? e : "?";
            return false;
        }
        name = file;
#define X(n, args)                                                                                                     \
    if (!(n = reinterpret_cast<int(*) args>(dlsym(lib, #n))))                                                          \
        missing += std::string(missing.empty() ? "" : " ") + #n;
        CALLS(X)
#undef X
        return missing.empty();
    }
};
} // namespace neuron
