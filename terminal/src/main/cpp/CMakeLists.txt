cmake_minimum_required(VERSION 3.22.1)

project("terminal")

# 库名必须是 termux: com.termux.terminal.JNI 按这个名字加载
#
# 源码是 termux_pty.c (上游 termux_pty.cpp 的 C 移植): 不用 std::vector,
# 所以产出的 libtermux.so 不依赖 libc++_shared.so, 只需要 libc/liblog/libdl。
#
# 注意: 本模块当前并不启用 externalNativeBuild —— 构建机没有 NDK。
# 仓库里直接提交了预编译产物 terminal/src/main/jniLibs/arm64-v8a/libtermux.so,
# 由 AGP 原样打包。改动 termux_pty.c 之后必须重新编译并覆盖那个 .so:
#
#   clang -shared -fPIC -O2 -fvisibility=hidden \
#       -o terminal/src/main/jniLibs/arm64-v8a/libtermux.so \
#       terminal/src/main/cpp/termux_pty.c -llog
#
add_library(termux SHARED
        termux_pty.c)

target_link_libraries(termux
        log)
