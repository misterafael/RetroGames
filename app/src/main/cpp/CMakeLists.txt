cmake_minimum_required(VERSION 3.22.1)
project(retrogames_native C)

include(FetchContent)

# SameBoy does not provide a root CMake project. Populate the pinned source
# revision without attempting to add it as a subdirectory.
FetchContent_Declare(
    sameboy
    GIT_REPOSITORY https://github.com/LIJI32/SameBoy.git
    GIT_TAG ea667ad79aa28409f034b1fd6da7304e1844750d
    GIT_SHALLOW FALSE
)
FetchContent_GetProperties(sameboy)
if(NOT sameboy_POPULATED)
    FetchContent_Populate(sameboy)
endif()

# mGBA is built as an isolated static core for the GBA JNI bridge.
# Pin the exact upstream revision so builds are reproducible. The app remains
# proprietary, while mGBA and any modifications to MPL-covered files remain
# available under MPL-2.0 with the required notices and source offer.
set(LIBMGBA_ONLY ON CACHE BOOL "" FORCE)
set(BUILD_STATIC ON CACHE BOOL "" FORCE)
set(BUILD_SHARED OFF CACHE BOOL "" FORCE)
set(SKIP_LIBRARY OFF CACHE BOOL "" FORCE)
set(M_CORE_GBA ON CACHE BOOL "" FORCE)
set(M_CORE_GB OFF CACHE BOOL "" FORCE)
set(MINIMAL_CORE ON CACHE BOOL "" FORCE)
set(ENABLE_DEBUGGERS OFF CACHE BOOL "" FORCE)
set(ENABLE_SCRIPTING OFF CACHE BOOL "" FORCE)
set(DISABLE_DEPS ON CACHE BOOL "" FORCE)
set(DISABLE_FRONTENDS ON CACHE BOOL "" FORCE)
set(BUILD_QT OFF CACHE BOOL "" FORCE)
set(BUILD_SDL OFF CACHE BOOL "" FORCE)
set(BUILD_LIBRETRO OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    mgba
    GIT_REPOSITORY https://github.com/mgba-emu/mgba.git
    GIT_TAG 134f58970928c8459f628e931f8ce00e70c4912f
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(mgba)

set(SAMEBOY_ROOT ${sameboy_SOURCE_DIR})
file(GLOB SAMEBOY_SOURCES CONFIGURE_DEPENDS "${SAMEBOY_ROOT}/Core/*.c")

add_library(sameboy_core STATIC ${SAMEBOY_SOURCES})
target_include_directories(sameboy_core PUBLIC "${SAMEBOY_ROOT}" "${SAMEBOY_ROOT}/Core")
target_compile_features(sameboy_core PRIVATE c_std_11)
target_compile_definitions(sameboy_core PRIVATE
    GB_INTERNAL
    # Keep optional core features enabled: this build compiles all Core/*.c files,
    # and disabling their headers while compiling their implementation files
    # produces missing-type and missing-member errors.
    GB_VERSION="0.16"
    GB_COPYRIGHT_YEAR="2026"
)
target_compile_options(sameboy_core PRIVATE -Wno-deprecated-declarations)

add_library(retrogames_emulation SHARED sameboy_jni.c mgba_gba_jni.c)
target_include_directories(retrogames_emulation PRIVATE "${SAMEBOY_ROOT}" "${SAMEBOY_ROOT}/Core")
target_compile_features(retrogames_emulation PRIVATE c_std_11)
# Keep mGBA's public struct layout feature macros consistent in the JNI bridge.
target_compile_definitions(retrogames_emulation PRIVATE
    MINIMAL_CORE
    ENABLE_VFS
    ENABLE_DIRECTORIES
    M_CORE_GBA
)
target_link_libraries(retrogames_emulation PRIVATE sameboy_core mgba android log)
