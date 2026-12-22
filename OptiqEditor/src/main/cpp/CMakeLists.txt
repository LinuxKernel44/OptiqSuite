cmake_minimum_required(VERSION 3.22)
project(optiqraw CXX)

set(CMAKE_CXX_STANDARD 17)
set(LIBRAW ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/LibRaw)

file(GLOB_RECURSE LIBRAW_SOURCES ${LIBRAW}/src/*.cpp)
# The *_ph files are stand-ins for features that are switched off.
list(FILTER LIBRAW_SOURCES EXCLUDE REGEX "_ph\\.cpp$")

add_library(raw STATIC ${LIBRAW_SOURCES})
target_include_directories(raw PUBLIC ${LIBRAW})
# zlib reads deflated DNG files. There is no JPEG library, so lossy compressed DNG is not supported.
target_compile_definitions(raw PRIVATE USE_ZLIB)
# Demosaicing is unusably slow without optimization, so it is on in debug builds too.
target_compile_options(raw PRIVATE -O3 -w -fexceptions -frtti)

add_library(optiqraw SHARED raw.cpp)
target_compile_options(optiqraw PRIVATE -O3 -Wall -Wextra)
target_link_libraries(optiqraw PRIVATE raw z)
