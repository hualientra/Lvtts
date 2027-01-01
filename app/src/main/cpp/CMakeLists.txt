cmake_minimum_required(VERSION 3.18.1)
project(lvdou_tts_native LANGUAGES C CXX)

# 收集 Wasm3 核心直譯器原始碼（排除用不到的 WASI/UVWASI/Libc 外部 API）
file(GLOB M3_SOURCES "${CMAKE_CURRENT_SOURCE_DIR}/wasm3/source/*.c")
list(FILTER M3_SOURCES EXCLUDE REGEX "m3_api_.*\\.c$")

add_library(m3 STATIC ${M3_SOURCES})
target_include_directories(m3 PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}/wasm3/source")
set_target_properties(m3 PROPERTIES C_STANDARD 11)
target_compile_definitions(m3 PRIVATE
    d_m3HasWASI=0
    d_m3HasMetaWASI=0
    d_m3HasUVWASI=0
    d_m3HasTracer=0
    d_m3LogOutput=0
)
target_compile_options(m3 PRIVATE
    -O3
    -fno-exceptions
    -fvisibility=hidden
    -Wno-unused-function
    -Wno-unused-variable
    -Wno-deprecated-declarations
    -Wno-sign-compare
)

# 注意：官方 lvdou.cpp 會由 lvdou_jni.cpp 直接 #include（不需修改官方檔案即可自動更新）
add_library(lvdou_tts SHARED lvdou_jni.cpp)
set_target_properties(lvdou_tts PROPERTIES CXX_STANDARD 20 CXX_STANDARD_REQUIRED ON)
target_include_directories(lvdou_tts PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}/wasm3/source"
)
target_compile_options(lvdou_tts PRIVATE
    -O3
    -ffast-math
    -fno-exceptions
    -fno-rtti
    -fvisibility=hidden
    -Wall
    -Wno-unused-function
)

find_library(log-lib log)
target_link_libraries(lvdou_tts PRIVATE m3 ${log-lib} m)
target_link_options(lvdou_tts PRIVATE -Wl,--gc-sections)