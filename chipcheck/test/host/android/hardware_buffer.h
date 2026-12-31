// Android's shared buffers as plain memory, so that the checks run on a PC (tests only).
#pragma once
#include <cstdint>
#include <cstdlib>
struct AHardwareBuffer { void *p; };
struct AHardwareBuffer_Desc { uint32_t width, height, layers, format; uint64_t usage; uint32_t stride, rfu0; uint64_t rfu1; };
enum { AHARDWAREBUFFER_FORMAT_BLOB = 0x21 };
enum : uint64_t { AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN = 3, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN = 3 << 4, AHARDWAREBUFFER_USAGE_GPU_DATA_BUFFER = 1 << 24 };
inline int AHardwareBuffer_allocate(const AHardwareBuffer_Desc *d, AHardwareBuffer **b) { *b = new AHardwareBuffer{std::calloc(1, d->width)}; return 0; }
inline int AHardwareBuffer_lock(AHardwareBuffer *b, uint64_t, int, const void *, void **p) { *p = b->p; return 0; }
inline int AHardwareBuffer_unlock(AHardwareBuffer *, int *) { return 0; }
