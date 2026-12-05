# Milou r: the app's own native code, built by app/milou-r.gradle.kts. One library so far: libstore3d.so, the native
# window references of Retro Store's 3D screens (store/stage3d/NativeWindows.kt).
cmake_minimum_required(VERSION 3.22.1)
project(milou_r C)

add_library(store3d SHARED native_windows.c)
target_link_libraries(store3d android)
# 16 KB pages (Android 15+ devices); the Thor's 4 KB pages load it either way.
target_link_options(store3d PRIVATE "-Wl,-z,max-page-size=16384")
