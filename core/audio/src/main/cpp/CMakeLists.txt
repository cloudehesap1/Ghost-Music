cmake_minimum_required(VERSION 3.22.1)
project(ghostaudio CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(oboe REQUIRED CONFIG)

add_library(ghostaudio SHARED
    engine/SampleBank.cpp
    engine/Streamer.cpp
    engine/SamplerEngine.cpp
    engine/StringSynth.cpp
    engine/dr_flac_impl.cpp
    android/OboeOutput.cpp
    android/jni_bridge.cpp)

# Debug derlemede bile ses motoru optimize derlensin (-O0 ses kesilmelerine yol açar).
target_compile_options(ghostaudio PRIVATE -O2 -Wall -Wno-unused-parameter)
# 16 KB sayfa boyutu uyumluluğu (Android 15+ / Google Play gereksinimi)
target_link_options(ghostaudio PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(ghostaudio PRIVATE oboe::oboe android log)
