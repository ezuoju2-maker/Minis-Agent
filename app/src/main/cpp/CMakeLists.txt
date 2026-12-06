cmake_minimum_required(VERSION 3.22.1)
project(minis_native CXX C)

add_library(pty_bridge SHARED pty_bridge.c)

add_library(minis_crash_handler SHARED crash_handler.cpp)

add_library(jieba_jni SHARED jieba_jni.cpp)
target_include_directories(jieba_jni PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/cppjieba/include
)

# Android 15+ devices may run 16 KB memory pages. Without this the .so files are only
# 4 KB-aligned and the APK refuses to install / crashes on those devices.
foreach(tgt pty_bridge minis_crash_handler jieba_jni)
    target_link_options(${tgt} PRIVATE "-Wl,-z,max-page-size=16384")
endforeach()

find_library(log-lib log)
target_link_libraries(pty_bridge ${log-lib})
target_link_libraries(minis_crash_handler ${log-lib})
target_link_libraries(jieba_jni ${log-lib})
