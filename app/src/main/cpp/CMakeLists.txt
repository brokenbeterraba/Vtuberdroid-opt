cmake_minimum_required(VERSION 3.22)
project(vtuberdroid_bridge LANGUAGES CXX)

add_library(vtuberdroid_engine SHARED IMPORTED)
set_target_properties(vtuberdroid_engine PROPERTIES
    IMPORTED_LOCATION
    "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libvtuberdroid_engine.so"
)

add_library(vtuberdroid_bridge SHARED native_engine_jni.cpp)
target_compile_features(vtuberdroid_bridge PRIVATE cxx_std_17)
target_link_libraries(vtuberdroid_bridge
    PRIVATE
    vtuberdroid_engine
    android
    log
)
