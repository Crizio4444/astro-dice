cmake_minimum_required(VERSION 3.22.1)
project("astrodice-llama" LANGUAGES CXX C)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# llama.cpp source directory
set(LLAMA_DIR ${CMAKE_SOURCE_DIR}/llama.cpp)

if(NOT EXISTS ${LLAMA_DIR}/CMakeLists.txt)
    message(FATAL_ERROR "llama.cpp not found at ${LLAMA_DIR}. Please run: git submodule update --init")
endif()

# Include llama.cpp build
add_subdirectory(${LLAMA_DIR} ${CMAKE_BINARY_DIR}/llama.cpp)

# JNI bridge
add_library(
        astrodice-llama
        SHARED
        jni-bridge.cpp
)

find_library(
        log-lib
        log
)

target_include_directories(astrodice-llama PRIVATE ${LLAMA_DIR}/include ${LLAMA_DIR}/common)

target_link_libraries(
        astrodice-llama
        llama
        llama-common
        ${log-lib}
)
