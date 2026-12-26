cmake_minimum_required(VERSION 3.22.1)
project(fastdl_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(fastdl_native SHARED
    native_engine.cpp
    crypto_vault.cpp
    stream_accelerator.cpp
    decoy_matrix.cpp
)

target_compile_options(fastdl_native PRIVATE
    -O3
    -fvisibility=hidden
    -ffunction-sections
    -fdata-sections
    -fno-rtti
    -Wall
)

target_link_options(fastdl_native PRIVATE
    -Wl,--gc-sections
    -Wl,-z,max-page-size=16384
    -Wl,--exclude-libs,ALL
)

find_library(log-lib log)

target_link_libraries(fastdl_native
    ${log-lib}
)
