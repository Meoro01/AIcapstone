cmake_minimum_required(VERSION 3.22.1)
project("llama_bridge")

# 네이티브 라이브러리 경로를 jniLibs 폴더 내의 상대 경로로 명시적으로 지정
# 이렇게 하면 CMake가 빌드 시점에 라이브러리를 정확히 찾을 수 있습니다.
set(JNILIBS_DIR ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI})

# ggml-base 라이브러리
add_library(ggml-base SHARED IMPORTED)
set_target_properties(ggml-base PROPERTIES
        IMPORTED_LOCATION ${JNILIBS_DIR}/libggml-base.so
        IMPORTED_NO_SONAME TRUE)

# ggml 라이브러리
add_library(ggml SHARED IMPORTED)
set_target_properties(ggml PROPERTIES
        IMPORTED_LOCATION ${JNILIBS_DIR}/libggml.so
        IMPORTED_NO_SONAME TRUE)

# ggml-cpu 라이브러리
add_library(ggml-cpu SHARED IMPORTED)
set_target_properties(ggml-cpu PROPERTIES
        IMPORTED_LOCATION ${JNILIBS_DIR}/libggml-cpu.so
        IMPORTED_NO_SONAME TRUE)

# llama-common 라이브러리
add_library(llama-common SHARED IMPORTED)
set_target_properties(llama-common PROPERTIES
        IMPORTED_LOCATION ${JNILIBS_DIR}/libllama-common.so
        IMPORTED_NO_SONAME TRUE)

# llama 라이브러리
add_library(llama SHARED IMPORTED)
set_target_properties(llama PROPERTIES
        IMPORTED_LOCATION ${JNILIBS_DIR}/libllama.so
        IMPORTED_NO_SONAME TRUE)

include_directories(${CMAKE_SOURCE_DIR}/include)

add_library(llama_bridge SHARED llama_bridge.cpp)

find_library(log-lib log)

target_link_libraries(
        llama_bridge
        ggml-base
        ggml
        ggml-cpu
        llama-common
        llama
        ${log-lib}
)