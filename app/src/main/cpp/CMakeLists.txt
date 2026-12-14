cmake_minimum_required(VERSION 3.22)
project(vtuberdroid_bridge LANGUAGES CXX)

# The Rust cdylib is packaged as a second Android native library. It must
# publish a SONAME so DT_NEEDED contains only "libvtuberdroid_engine.so".
# Without this, lld can embed the GitHub runner's absolute build path into
# libvtuberdroid_bridge.so, which makes dlopen fail on every phone.
add_library(vtuberdroid_engine SHARED IMPORTED)
set_target_properties(vtuberdroid_engine PROPERTIES
    IMPORTED_LOCATION
    "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libvtuberdroid_engine.so"
    IMPORTED_SONAME "libvtuberdroid_engine.so"
)

add_library(vtuberdroid_bridge SHARED native_engine_jni.cpp tuning_jni.cpp)
target_compile_features(vtuberdroid_bridge PRIVATE cxx_std_17)
target_link_libraries(vtuberdroid_bridge
    PRIVATE
    vtuberdroid_engine
    android
    jnigraphics
    log
)
