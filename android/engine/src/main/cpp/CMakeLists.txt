cmake_minimum_required(VERSION 3.22.1)
project(stockfishjni CXX)

# Stockfish 17.1 (GPL-3.0) : mêmes sources et même pont que l'application iOS, sans copie.
set(CSTOCKFISH_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../Packages/StockfishKit/Sources/CStockfish)
set(NNUE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../../Packages/StockfishKit/Sources/StockfishKit/Resources)

file(GLOB_RECURSE STOCKFISH_SOURCES ${CSTOCKFISH_DIR}/stockfish/*.cpp)

add_library(stockfishjni SHARED
    ${STOCKFISH_SOURCES}
    ${CSTOCKFISH_DIR}/bridge.cpp
    jni_bridge.cpp)

set_target_properties(stockfishjni PROPERTIES CXX_STANDARD 17 CXX_STANDARD_REQUIRED ON)

target_include_directories(stockfishjni PRIVATE ${CSTOCKFISH_DIR} ${CSTOCKFISH_DIR}/include)

# Les deux réseaux NNUE sont embarqués dans la bibliothèque (incbin) : Android la projette
# en mémoire depuis l'APK, sans seconde copie sur l'appareil.
target_compile_options(stockfishjni PRIVATE
    -O3 -funroll-loops -w -fexceptions -frtti
    -Wa,-I${NNUE_DIR} -I${NNUE_DIR})

target_compile_definitions(stockfishjni PRIVATE
    NDEBUG IS_64BIT USE_PTHREADS USE_POPCNT USE_NEON=8)

target_link_libraries(stockfishjni log)
