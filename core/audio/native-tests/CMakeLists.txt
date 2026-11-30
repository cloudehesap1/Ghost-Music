cmake_minimum_required(VERSION 3.18)
project(ghost_engine_tests CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT CMAKE_BUILD_TYPE)
  set(CMAKE_BUILD_TYPE Release)
endif()
find_package(Threads REQUIRED)
set(ENGINE ../src/main/cpp/engine)
add_executable(engine_tests
  engine_tests.cpp
  ${ENGINE}/SampleBank.cpp
  ${ENGINE}/Streamer.cpp
  ${ENGINE}/SamplerEngine.cpp
  ${ENGINE}/StringSynth.cpp
  ${ENGINE}/dr_flac_impl.cpp)
target_compile_options(engine_tests PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(engine_tests PRIVATE Threads::Threads)
