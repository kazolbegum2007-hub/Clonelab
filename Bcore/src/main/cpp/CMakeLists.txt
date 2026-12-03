# For more information about using CMake with Android Studio, read the
# documentation: https://d.android.com/studio/projects/add-native-code.html

# Sets the minimum version of CMake required to build the native library.

cmake_minimum_required(VERSION 3.4.1)

# Creates and names a library, sets it as either STATIC
# or SHARED, and provides the relative paths to its source code.
# You can define multiple libraries, and CMake builds them for you.
# Gradle automatically packages shared libraries with your APK.
include_directories(JniHook)
include_directories(./)

# --- ByteHook v1.1.2 (vendored) + ShadowHook v2.0.1 (vendored, arm/arm64 only) ---
# Patch 26. PLAN.md §6 as written, with one correction (see below):
# bh_task_manager.c includes "shadowhook.h" on arm/arm64
# (#if defined(__arm__) || defined(__aarch64__)), so the shadowhook
# public header dir must be on the path for the bytehook sources too.
# PLAN.md's include list omits it; without this line the arm/arm64
# build fails in bh_task_manager.c. No vendored source was changed.
include_directories(third_party/bytehook)
include_directories(third_party/bytehook/include)
include_directories(third_party/bytehook/third_party/bsd)
include_directories(third_party/bytehook/third_party/lss)
include_directories(third_party/shadowhook/include)

# Patch 37: bytehook-এর bytesig.c বিল্ড লিস্টে নেই — bhook আর shadowhook
# দুজনেই bytesig.c ভেন্ডর করে, আর দুটো ফাইল functionally identical
# (diff শুধু copyright year: bytehook 2021-2024, shadowhook 2021-2025;
# bytesig.h-ও একই — শুধু year আলাদা)। দুটোই একই blackbox টার্গেটে
# কম্পাইল হলে ld-তে bytesig_init/protect/unprotect multiple definition
# হয় (Patch 36 বিল্ড লগ 2026-12-03 09:23 UTC, :Bcore:externalNativeBuildDebug)।
# ভেন্ডর করা ফাইল ডিলিট করা হয়নি — শুধু বিল্ড লিস্ট থেকে বাদ দেওয়া হয়েছে;
# shadowhook-এর নতুন (2025) কপিটাই কম্পাইল হয়, আর bytehook.c / shadowhook.c
# দুজনেই bytesig.h থেকে একই declaration পায় বলে লিংক ঠিক থাকে।
file(GLOB BYTEHOOK_SRC
        third_party/bytehook/bh_array.c
        third_party/bytehook/bh_cfi.c
        third_party/bytehook/bh_dl.c
        third_party/bytehook/bh_dl_iterate.c
        third_party/bytehook/bh_dl_monitor.c
        third_party/bytehook/bh_elf.c
        third_party/bytehook/bh_elf_manager.c
        third_party/bytehook/bh_elf_relocator.c
        third_party/bytehook/bh_hub.c
        third_party/bytehook/bh_linker.c
        third_party/bytehook/bh_linker_mutex.c
        third_party/bytehook/bh_log.c
        third_party/bytehook/bh_recorder.c
        third_party/bytehook/bh_safe.c
        third_party/bytehook/bh_sleb128.c
        third_party/bytehook/bh_switch.c
        third_party/bytehook/bh_task.c
        third_party/bytehook/bh_task_manager.c
        third_party/bytehook/bh_trampo.c
        third_party/bytehook/bh_util.c
        third_party/bytehook/bytehook.c)

set(SHADOWHOOK_SRC "")
if((${ANDROID_ABI} STREQUAL "arm64-v8a") OR (${ANDROID_ABI} STREQUAL "armeabi-v7a"))
    include_directories(third_party/shadowhook)
    include_directories(third_party/shadowhook/include)
    include_directories(third_party/shadowhook/common)
    include_directories(third_party/shadowhook/third_party/xdl)
    include_directories(third_party/shadowhook/third_party/bsd)
    include_directories(third_party/shadowhook/third_party/lss)
    if(${ANDROID_ABI} STREQUAL "arm64-v8a")
        include_directories(third_party/shadowhook/arch/arm64)
        set(SHADOWHOOK_ARCH_SRC
                third_party/shadowhook/arch/arm64/sh_a64.c
                third_party/shadowhook/arch/arm64/sh_inst.c
                third_party/shadowhook/arch/arm64/sh_glue.S)
    else()
        include_directories(third_party/shadowhook/arch/arm)
        set(SHADOWHOOK_ARCH_SRC
                third_party/shadowhook/arch/arm/sh_a32.c
                third_party/shadowhook/arch/arm/sh_inst.c
                third_party/shadowhook/arch/arm/sh_t16.c
                third_party/shadowhook/arch/arm/sh_t32.c
                third_party/shadowhook/arch/arm/sh_txx.c
                third_party/shadowhook/arch/arm/sh_glue.S)
    endif()
    file(GLOB SHADOWHOOK_SRC
            third_party/shadowhook/sh_elf.c
            third_party/shadowhook/sh_enter.c
            third_party/shadowhook/sh_hub.c
            third_party/shadowhook/sh_island.c
            third_party/shadowhook/sh_linker.c
            third_party/shadowhook/sh_recorder.c
            third_party/shadowhook/sh_safe.c
            third_party/shadowhook/sh_switch.c
            third_party/shadowhook/sh_task.c
            third_party/shadowhook/sh_xdl.c
            third_party/shadowhook/shadowhook.c
            third_party/shadowhook/common/bytesig.c
            third_party/shadowhook/common/sh_errno.c
            third_party/shadowhook/common/sh_log.c
            third_party/shadowhook/common/sh_ref.c
            third_party/shadowhook/common/sh_trampo.c
            third_party/shadowhook/common/sh_util.c
            third_party/shadowhook/third_party/xdl/xdl.c
            third_party/shadowhook/third_party/xdl/xdl_iterate.c
            third_party/shadowhook/third_party/xdl/xdl_linker.c
            third_party/shadowhook/third_party/xdl/xdl_lzma.c
            third_party/shadowhook/third_party/xdl/xdl_util.c
            ${SHADOWHOOK_ARCH_SRC})
    # shadowhook-এর নিজের CMakeLists-এ enable_language(ASM) আছে; .S ফাইলের জন্য এখানেও লাগবে
    enable_language(ASM)
endif()

aux_source_directory(./ SRC1)
aux_source_directory(Utils SRC2)
aux_source_directory(Hook SRC3)
aux_source_directory(JniHook SRC4)
# 新增源文件后需要重新 configure 才能被 aux_source_directory 收录
add_compile_options(-w)
add_library( # Sets the name of the library.
        blackbox
        # Sets the library as a shared library.
        SHARED
        # Provides a relative path to your source file(s).
        BoxCore.cpp
        ${SRC1}
        ${SRC2}
        ${SRC3}
        ${SRC4}
        ${BYTEHOOK_SRC}
        ${SHADOWHOOK_SRC}
        )

# Patch 46: dummy lib for shadowhook's soinfo-layout scan.
# sh_linker.c dlopens "libshadowhook_nothing.so" (hardcoded name,
# SH_LINKER_SHADOWHOOK_NOTHING_BASE_NAME) at the end of
# sh_linker_init(); without it shadowhook_init fails with 12
# (INIT_LINKER). Renaming the dlopen target is NOT an option: the name
# is hardcoded in vendored source, and the scan needs a FRESHLY loaded
# lib whose call_constructors runs during the scan window -- dlopening
# an already-loaded lib (e.g. libblackbox.so) would not re-run
# call_constructors, so the scan would still fail. Gradle packages
# every SHARED library from this CMake build into the APK's
# lib/<abi>/ (see the header comment of this file), and Android's
# dlopen finds a bare soname in the app's nativeLibraryDir, so no
# other wiring is needed. Empty on purpose: no constructors, no
# JNI_OnLoad, no symbols. Bcore builds only armeabi-v7a + arm64-v8a
# (Bcore/build.gradle abiFilters), exactly the ABIs shadowhook runs
# on, so no ABI guard is needed here. Existing targets/flags untouched.
add_library(shadowhook_nothing SHARED nothing/shadowhook_nothing.c)

# arm64: 16KB page size. target_link_options needs CMake 3.13+,
# the project builds with CMake 3.10.2, so use the LINK_FLAGS
# target property instead (PLAN.md §6).
if(${ANDROID_ABI} STREQUAL "arm64-v8a")
    set_target_properties(blackbox PROPERTIES LINK_FLAGS "-Wl,-z,max-page-size=16384")
endif()

# Searches for a specified prebuilt library and stores the path as a
# variable. Because CMake includes system libraries in the search path by
# default, you only need to specify the name of the public NDK library
# you want to add. CMake verifies that the library exists before
# completing its build.

find_library( # Sets the name of the path variable.
        log-lib

        # Specifies the name of the NDK library that
        # you want CMake to locate.
        log)

# Specifies libraries CMake should link to your target library. You
# can link multiple libraries, such as libraries you define in this
# build script, prebuilt third-party libraries, or system libraries.

target_link_libraries( # Specifies the target library.
        blackbox
        # Links the target library to the log library
        # included in the NDK.
        ${log-lib}
        z
        )
