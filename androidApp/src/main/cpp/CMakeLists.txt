# D71: the Studio's compressed picture model. stable-diffusion.cpp (with its ggml) is fetched by Gradle at a
# pinned commit (see androidApp/build.gradle.kts, fetchSdCpp) and built here for the phone's CPU, then wrapped
# in a small JNI library. No network code: the library only reads the hash-verified GGUF file.
cmake_minimum_required(VERSION 3.22)
project(rickpicture C CXX)

if (NOT SD_SOURCE_DIR)
    message(FATAL_ERROR "SD_SOURCE_DIR (stable-diffusion.cpp checkout) is required")
endif()

set(CMAKE_CXX_STANDARD 17)
set(SD_OPENSSL OFF CACHE BOOL "" FORCE)
set(SD_WEBP OFF CACHE BOOL "" FORCE)
set(SD_WEBM OFF CACHE BOOL "" FORCE)
set(SD_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SD_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

add_subdirectory(${SD_SOURCE_DIR} sd-build EXCLUDE_FROM_ALL)

add_library(rickpicture SHARED rick_picture.cpp)
target_include_directories(rickpicture PRIVATE ${SD_SOURCE_DIR}/include)
target_link_libraries(rickpicture PRIVATE stable-diffusion log)
# 16 KB pages (Android 15+ devices).
target_link_options(rickpicture PRIVATE "-Wl,-z,max-page-size=16384")
