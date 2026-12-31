// Rick's own declarations of the phone's Neuron library, for the 35B's engine (D169). The library is MediaTek's and lies on
// the phone; nothing of it is in Rick. Each call is looked up by name the first time it is made, so the program also starts on
// a phone without the library and can say so. The operand, operation and preference numbers are those of Android's public
// Neural Networks API, which Neuron follows.
#pragma once
#include <cstddef>
#include <cstdint>
#include <cstdio>
#include <dlfcn.h>
#include <type_traits>
#include <unistd.h>

struct AHardwareBuffer;
struct NeuronModel;
struct NeuronMemory;
struct NeuronDevice;
struct NeuronCompilation;
struct NeuronExecution;
struct NeuronOperandType {
    int32_t type;
    uint32_t dimensionCount;
    const uint32_t *dimensions;
    float scale;
    int32_t zeroPoint;
};
using NeuronOperationType = int32_t;

enum : int32_t {
    NEURON_INT32 = 1, NEURON_TENSOR_INT32 = 4, NEURON_BOOL = 6, NEURON_TENSOR_FLOAT16 = 8, NEURON_TENSOR_QUANT8_SYMM = 13,
    NEURON_EXT_TENSOR_QUANT4_SYMM = 9005,
};
enum : int32_t {
    NEURON_ADD = 0, NEURON_CONCATENATION = 2, NEURON_FULLY_CONNECTED = 9, NEURON_LOGISTIC = 14, NEURON_MUL = 18, NEURON_RESHAPE = 22,
    NEURON_TRANSPOSE = 37, NEURON_SLICE = 86, NEURON_BATCH_MATMUL = 102,
};
enum : int32_t { NEURON_PREFER_TURBO_BOOST = 3 };
enum : int32_t { NEURON_QOS_KIND_SYSTEM_SCENARIO_HINT = 3, NEURON_SYSTEM_SCENARIO_HINT_PERFORMANCE = 1 };

namespace rick {
inline void *neuron(const char *name) {
    static void *const lib = [] {
        // The files were made for version 9 of the library; a phone has it under this name.
        void *l = dlopen("libneuronusdk_adapter.9.mtk.so", RTLD_NOW | RTLD_LOCAL);
        if (!l)
            std::printf("FAIL no chip library: %s\n", dlerror()), std::fflush(stdout), _exit(3);
        return l;
    }();
    void *call = dlsym(lib, name);
    if (!call)
        std::printf("FAIL the chip library has no %s\n", name), std::fflush(stdout), _exit(3);
    return call;
}
} // namespace rick

#define RICK_CALL(result, name, args, values)                                                                          \
    inline result name args {                                                                                          \
        static const auto call = reinterpret_cast<result(*) args>(rick::neuron(#name));                                \
        return call values;                                                                                            \
    }
RICK_CALL(int, Neuron_getDeviceCount, (uint32_t *n), (n))
RICK_CALL(int, Neuron_getDevice, (uint32_t i, NeuronDevice **d), (i, d))
RICK_CALL(int, NeuronDevice_getName, (const NeuronDevice *d, const char **name), (d, name))
RICK_CALL(int, NeuronMemory_createFromAHardwareBuffer, (const AHardwareBuffer *b, NeuronMemory **m), (b, m))
RICK_CALL(void, NeuronMemory_free, (NeuronMemory *m), (m))
RICK_CALL(int, NeuronModel_create, (NeuronModel **m), (m))
RICK_CALL(int, NeuronModel_addOperand, (NeuronModel *m, const NeuronOperandType *t), (m, t))
RICK_CALL(int, NeuronModel_setOperandValue, (NeuronModel *m, int32_t i, const void *v, size_t n), (m, i, v, n))
RICK_CALL(int, NeuronModel_addOperation, (NeuronModel *m, NeuronOperationType t, uint32_t in, const uint32_t *ins, uint32_t out, const uint32_t *outs), (m, t, in, ins, out, outs))
RICK_CALL(int, NeuronModel_identifyInputsAndOutputs, (NeuronModel *m, uint32_t in, const uint32_t *ins, uint32_t out, const uint32_t *outs), (m, in, ins, out, outs))
RICK_CALL(int, NeuronModel_suppressInputConversion, (NeuronModel *m, bool on), (m, on))
RICK_CALL(int, NeuronModel_suppressOutputConversion, (NeuronModel *m, bool on), (m, on))
RICK_CALL(int, NeuronModel_finish, (NeuronModel *m), (m))
RICK_CALL(int, NeuronModel_getSupportedOperationsForDevices, (const NeuronModel *m, const NeuronDevice *const *d, uint32_t n, bool *ok), (m, d, n, ok))
RICK_CALL(int, NeuronModel_restoreFromCompiledNetwork, (NeuronModel **m, NeuronCompilation **c, const void *data, size_t n), (m, c, data, n))
RICK_CALL(int, NeuronCompilation_create, (NeuronModel *m, NeuronCompilation **c), (m, c))
RICK_CALL(int, NeuronCompilation_setPreference, (NeuronCompilation *c, int32_t p), (c, p))
RICK_CALL(int, NeuronCompilation_setOptimizationString, (NeuronCompilation *c, const char *s), (c, s))
RICK_CALL(int, NeuronCompilation_finish, (NeuronCompilation *c), (c))
RICK_CALL(int, NeuronCompilation_getCompiledNetworkSize, (NeuronCompilation *c, size_t *n), (c, n))
RICK_CALL(int, NeuronCompilation_storeCompiledNetwork, (NeuronCompilation *c, void *to, size_t n), (c, to, n))
RICK_CALL(int, NeuronCompilation_getInputPaddedSize, (NeuronCompilation *c, int32_t i, size_t *n), (c, i, n))
RICK_CALL(int, NeuronCompilation_getOutputPaddedSize, (NeuronCompilation *c, int32_t i, size_t *n), (c, i, n))
RICK_CALL(int, NeuronExecution_create, (NeuronCompilation *c, NeuronExecution **e), (c, e))
RICK_CALL(int, NeuronExecution_setBoostHint, (NeuronExecution *e, uint8_t v), (e, v))
RICK_CALL(int, NeuronExecution_setCacheFlushHint, (NeuronExecution *e, uint8_t v), (e, v))
RICK_CALL(int, NeuronExecution_setQosByKind, (NeuronExecution *e, int32_t kind, int64_t v), (e, kind, v))
RICK_CALL(int, NeuronExecution_setInputFromMemory, (NeuronExecution *e, uint32_t i, const NeuronOperandType *t, const NeuronMemory *m, size_t at, size_t n), (e, i, t, m, at, n))
RICK_CALL(int, NeuronExecution_setOutputFromMemory, (NeuronExecution *e, uint32_t i, const NeuronOperandType *t, const NeuronMemory *m, size_t at, size_t n), (e, i, t, m, at, n))
RICK_CALL(int, NeuronExecution_compute, (NeuronExecution *e), (e))
#undef RICK_CALL
