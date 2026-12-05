cmake_minimum_required(VERSION 3.22.1)
project(retrogames_native C)

include(FetchContent)

# SameBoy is pinned to an audited upstream commit. Do not replace with a moving branch.
FetchContent_Declare(
    sameboy
    GIT_REPOSITORY https://github.com/LIJI32/SameBoy.git
    GIT_TAG ea667ad79aa28409f034b1fd6da7304e1844750d
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(sameboy)

set(SAMEBOY_ROOT ${sameboy_SOURCE_DIR})
set(SAMEBOY_SOURCES
    ${SAMEBOY_ROOT}/Core/gb.c
    ${SAMEBOY_ROOT}/Core/sgb.c
    ${SAMEBOY_ROOT}/Core/apu.c
    ${SAMEBOY_ROOT}/Core/memory.c
    ${SAMEBOY_ROOT}/Core/mbc.c
    ${SAMEBOY_ROOT}/Core/timing.c
    ${SAMEBOY_ROOT}/Core/display.c
    ${SAMEBOY_ROOT}/Core/camera.c
    ${SAMEBOY_ROOT}/Core/sm83_cpu.c
    ${SAMEBOY_ROOT}/Core/joypad.c
    ${SAMEBOY_ROOT}/Core/save_state.c
    ${SAMEBOY_ROOT}/Core/random.c
    ${SAMEBOY_ROOT}/Core/rumble.c
    ${SAMEBOY_ROOT}/libretro/agb_boot.c
    ${SAMEBOY_ROOT}/libretro/cgb_boot.c
    ${SAMEBOY_ROOT}/libretro/cgb0_boot.c
    ${SAMEBOY_ROOT}/libretro/mgb_boot.c
    ${SAMEBOY_ROOT}/libretro/dmg_boot.c
    ${SAMEBOY_ROOT}/libretro/sgb_boot.c
    ${SAMEBOY_ROOT}/libretro/sgb2_boot.c
    ${SAMEBOY_ROOT}/libretro/libretro.c
)

add_library(sameboy_core STATIC ${SAMEBOY_SOURCES})
target_include_directories(sameboy_core PRIVATE
    ${SAMEBOY_ROOT}
    ${SAMEBOY_ROOT}/Core
    ${SAMEBOY_ROOT}/libretro
)
target_compile_features(sameboy_core PRIVATE c_std_11)
target_compile_definitions(sameboy_core PRIVATE
    GB_DISABLE_TIMEKEEPING
    GB_DISABLE_REWIND
    GB_DISABLE_DEBUGGER
    GB_DISABLE_CHEATS
    GB_DISABLE_CHEAT_SEARCH
    GB_VERSION="0.16"
    GB_COPYRIGHT_YEAR="2026"
)
target_compile_options(sameboy_core PRIVATE -Wno-deprecated-declarations)

add_library(retrogames_emulation SHARED sameboy_jni.c)
target_include_directories(retrogames_emulation PRIVATE
    ${SAMEBOY_ROOT}/libretro
)
target_compile_features(retrogames_emulation PRIVATE c_std_11)
target_link_libraries(retrogames_emulation PRIVATE sameboy_core android log)
