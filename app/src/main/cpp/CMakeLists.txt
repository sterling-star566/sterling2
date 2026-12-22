cmake_minimum_required(VERSION 3.22.1)
project(sterling_llama LANGUAGES C CXX)

include(FetchContent)

set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_IS_DEV OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
if(ANDROID)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
else()
    set(GGML_NATIVE ON CACHE BOOL "" FORCE)
endif()
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG 7b923e60af99239b876f33c192b736623ab573cf
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(llama_cpp)

add_library(sterling_engine STATIC llama_engine.cpp)
target_include_directories(sterling_engine PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}")
target_compile_features(sterling_engine PUBLIC cxx_std_17)
target_link_libraries(sterling_engine PUBLIC llama)

if(ANDROID)
    add_library(sterling_llama SHARED llama_jni.cpp)
    target_compile_features(sterling_llama PRIVATE cxx_std_17)
    target_link_libraries(sterling_llama PRIVATE sterling_engine android log)
else()
    add_executable(sterling_llama_smoke llama_smoke.cpp)
    target_link_libraries(sterling_llama_smoke PRIVATE sterling_engine)
endif()
