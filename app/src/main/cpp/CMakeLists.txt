# 変換エンジン (third_party/shunti-kkc) と、このアプリ用の JNI をまとめた libkkc.so
cmake_minimum_required(VERSION 3.22.1)
project(kkc LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(KKC_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/shunti-kkc/src)

add_library(kkc SHARED
    kkc_jni.cpp
    ${KKC_DIR}/engine.cpp
    ${KKC_DIR}/glide.cpp
    ${KKC_DIR}/glide_nn.cpp
)
target_include_directories(kkc PRIVATE ${KKC_DIR})

# 行列計算が -O0 だと数倍遅く、打鍵ごとの変換が重くなるので、debug でも最適化する
# (取得元 entry/src/main/cpp/CMakeLists.txt と同じオプション)
target_compile_options(kkc PRIVATE -O3 -ffp-contract=fast -fno-math-errno -fvisibility=hidden)
target_compile_definitions(kkc PRIVATE NDEBUG)
target_link_options(kkc PRIVATE -Wl,--gc-sections)
# 16 KB ページの端末でも読み込めるよう、LOAD セグメントを 16 KB 境界にそろえる
# (NDK r27 の既定は 4 KB。r28 からは既定で 16 KB になる)
target_link_options(kkc PRIVATE -Wl,-z,max-page-size=16384)
target_link_libraries(kkc PRIVATE android log)
