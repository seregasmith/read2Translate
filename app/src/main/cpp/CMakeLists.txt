cmake_minimum_required(VERSION 3.24)
project(read2translate_nllb LANGUAGES C CXX)

include(FetchContent)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
# Keep inference optimized in debug APKs used on the reader.
set(CMAKE_C_FLAGS_DEBUG "-O2 -g")
set(CMAKE_CXX_FLAGS_DEBUG "-O2 -g")

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_CLI OFF CACHE BOOL "" FORCE)
set(BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WITH_MKL OFF CACHE BOOL "" FORCE)
set(WITH_RUY ON CACHE BOOL "" FORCE)
set(OPENMP_RUNTIME NONE CACHE STRING "" FORCE)
FetchContent_Declare(ctranslate2
    GIT_REPOSITORY https://github.com/OpenNMT/CTranslate2.git
    GIT_TAG 88e735ac42a2a97c7c10daec4e7ce9db49edf562
    GIT_SUBMODULES third_party/spdlog third_party/cpu_features third_party/ruy
)
FetchContent_MakeAvailable(ctranslate2)
set_target_properties(ctranslate2 PROPERTIES POSITION_INDEPENDENT_CODE ON)

# Keep the quantized matrices in a read-only file mapping instead of copying
# them into anonymous memory. CTranslate2 still validates each payload range.
file(READ "${ctranslate2_SOURCE_DIR}/src/models/model.cc" model)
string(REPLACE "#include \"ctranslate2/models/model.h\""
    "#include \"ctranslate2/models/model.h\"\n#include \"mapped_model_reader.h\""
    model_with_reader "${model}")
string(REPLACE "StorageView variable(std::move(shape), dtype);\n      consume<char>(stream, num_bytes,"
    "if (dtype == DataType::INT8 && shape.size() == 2) {
        if (auto* mapped = dynamic_cast<read2translate::MappedModelStream*>(&stream))
          return StorageView(std::move(shape), mapped->readView(static_cast<size_t>(num_bytes)));
      }
      StorageView variable(std::move(shape), dtype);
      consume<char>(stream, num_bytes,"
    mapped_model "${model_with_reader}")
if(model_with_reader STREQUAL model OR mapped_model STREQUAL model_with_reader)
    message(FATAL_ERROR "CTranslate2's model loader changed. Review mapped weight loading.")
endif()
set(mapped_model_file "${CMAKE_CURRENT_BINARY_DIR}/model_mapped.cc")
file(CONFIGURE OUTPUT "${mapped_model_file}" CONTENT "${mapped_model}" @ONLY)
target_include_directories(ctranslate2 PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}")
get_target_property(ctranslate2_sources ctranslate2 SOURCES)
list(REMOVE_ITEM ctranslate2_sources src/models/model.cc)
set_property(TARGET ctranslate2 PROPERTY SOURCES ${ctranslate2_sources} "${mapped_model_file}")

# Limit temporary packing for the large NLLB output matrix. Each block computes
# the same integer dot products and writes them into the original output row.
file(READ "${ctranslate2_SOURCE_DIR}/src/cpu/primitives.cc" primitives)
string(REPLACE "#  include <ruy/ruy.h>" "#  include <ruy/ruy.h>\n#include \"mapped_model_reader.h\""
    primitives_with_reader "${primitives}")
string(REPLACE "ruy::Matrix<std::int8_t> lhs;"
    "const dim_t block_columns = std::max<dim_t>(1, (8 * 1024 * 1024) / std::max<dim_t>(1, k));
      if (m == 1 && transpose_b && n > block_columns && !a_is_packed && !b_is_packed) {
        for (dim_t start = 0; start < n; start += block_columns) {
          const dim_t columns = std::min(block_columns, n - start);
          gemm(a_is_packed, b_is_packed, transpose_a, transpose_b,
               m, columns, k, alpha, a, lda, b + start * ldb, ldb,
               beta, c + start, columns, a_shift_compensation);
        }
        return;
      }

      ruy::Matrix<std::int8_t> lhs;"
    tiled_primitives "${primitives_with_reader}")
string(REPLACE "ruy::MulParams<std::int32_t, std::int32_t> mul_params;\n      ruy::Mul(lhs, rhs, mul_params, context, &dst);"
    "ruy::MulParams<std::int32_t, std::int32_t> mul_params;
      ruy::Mul(lhs, rhs, mul_params, context, &dst);
      read2translate::MappedModelReader::releaseMatrixPages(b, static_cast<size_t>(n * k));"
    bounded_primitives "${tiled_primitives}")
if(primitives_with_reader STREQUAL primitives OR tiled_primitives STREQUAL primitives_with_reader
    OR bounded_primitives STREQUAL tiled_primitives)
    message(FATAL_ERROR "CTranslate2's Ruy code changed. Review block matrix multiplication.")
endif()
set(bounded_primitives_file "${CMAKE_CURRENT_BINARY_DIR}/primitives_bounded.cc")
file(CONFIGURE OUTPUT "${bounded_primitives_file}" CONTENT "${bounded_primitives}" @ONLY)
get_target_property(ctranslate2_sources ctranslate2 SOURCES)
list(REMOVE_ITEM ctranslate2_sources src/cpu/primitives.cc)
set_property(TARGET ctranslate2 PROPERTY SOURCES ${ctranslate2_sources} "${bounded_primitives_file}")


if(ANDROID)
    # Bionic does not have pthread_setaffinity_np. The app uses OS scheduling.
    file(READ "${ctranslate2_SOURCE_DIR}/src/thread_pool.cc" thread_pool)
    string(REPLACE "#if !defined(__linux__) || defined(_OPENMP)"
        "#if !defined(__linux__) || defined(__ANDROID__) || defined(_OPENMP)"
        thread_pool_android "${thread_pool}")
    if(thread_pool_android STREQUAL thread_pool)
        message(FATAL_ERROR "CTranslate2's thread-affinity code changed. Review the Android fix.")
    endif()
    set(thread_pool_file "${CMAKE_CURRENT_BINARY_DIR}/thread_pool_android.cc")
    file(CONFIGURE OUTPUT "${thread_pool_file}" CONTENT "${thread_pool_android}" @ONLY)
    get_target_property(ctranslate2_sources ctranslate2 SOURCES)
    list(REMOVE_ITEM ctranslate2_sources src/thread_pool.cc)
    set_property(TARGET ctranslate2 PROPERTY SOURCES ${ctranslate2_sources} "${thread_pool_file}")
endif()

set(SPM_ENABLE_SHARED OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "" FORCE)
FetchContent_Declare(sentencepiece
    GIT_REPOSITORY https://github.com/google/sentencepiece.git
    GIT_TAG 31646a467d2051eb904e0b45de3a73e91fe1c1e3
)
FetchContent_MakeAvailable(sentencepiece)

add_library(read2translate_nllb SHARED local_nllb.cpp)
target_compile_features(read2translate_nllb PRIVATE cxx_std_17)
target_include_directories(read2translate_nllb PRIVATE "${sentencepiece_SOURCE_DIR}/src")
target_link_libraries(read2translate_nllb PRIVATE ctranslate2 sentencepiece-static)
