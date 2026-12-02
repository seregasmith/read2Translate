#pragma once

#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <atomic>
#include <cstdint>
#include <fstream>
#include <memory>
#include <stdexcept>
#include <string>

#include "ctranslate2/models/model_reader.h"

namespace read2translate {

class MappedModelStream final : public std::ifstream {
public:
    MappedModelStream(const std::string& path, int8_t* data, size_t size)
        : std::ifstream(path, std::ios::binary), data(data), size(size) {}

    int8_t* readView(size_t bytes) {
        const auto offset = tellg();
        if (offset < 0 || static_cast<size_t>(offset) > size
            || bytes > size - static_cast<size_t>(offset)) {
            throw std::runtime_error("Invalid model tensor offset");
        }
        seekg(static_cast<std::streamoff>(bytes), std::ios::cur);
        if (!*this) throw std::runtime_error("Cannot seek past model tensor");
        return data + static_cast<size_t>(offset);
    }

private:
    int8_t* data;
    size_t size;
};

class MappedModelReader final : public ctranslate2::models::ModelFileReader {
public:
    explicit MappedModelReader(const std::string& directory)
        : ModelFileReader(directory), weightsPath(directory + "/model.bin") {
        const int file = open(weightsPath.c_str(), O_RDONLY | O_CLOEXEC);
        if (file < 0) throw std::runtime_error("Cannot open model weights");

        struct stat info {};
        if (fstat(file, &info) != 0 || info.st_size <= 0) {
            close(file);
            throw std::runtime_error("Cannot determine model weight file size");
        }
        size = static_cast<size_t>(info.st_size);
        void* address = mmap(nullptr, size, PROT_READ, MAP_PRIVATE, file, 0);
        close(file);
        if (address == MAP_FAILED) throw std::runtime_error("Cannot map model weights");
        data = static_cast<int8_t*>(address);
        madvise(data, size, MADV_RANDOM);
        active.store(this);
    }

    ~MappedModelReader() override {
        const MappedModelReader* current = this;
        active.compare_exchange_strong(current, nullptr);
        munmap(data, size);
    }
    MappedModelReader(const MappedModelReader&) = delete;
    MappedModelReader& operator=(const MappedModelReader&) = delete;

    std::unique_ptr<std::istream> get_file(const std::string& filename, bool binary) override {
        if (filename != "model.bin") return ModelFileReader::get_file(filename, binary);
        auto stream = std::make_unique<MappedModelStream>(weightsPath, data, size);
        if (!*stream) return nullptr;
        return stream;
    }

    static void releaseMatrixPages(const int8_t* matrix, size_t bytes) {
        const auto* reader = active.load();
        if (!reader) return;
        const auto address = reinterpret_cast<uintptr_t>(matrix);
        const auto start = reinterpret_cast<uintptr_t>(reader->data);
        if (address < start || address - start >= reader->size
            || bytes > reader->size - (address - start)) return;

        static const auto pageSize = sysconf(_SC_PAGESIZE);
        if (pageSize <= 0) return;
        const auto first = address + ((pageSize - address % pageSize) % pageSize);
        const auto last = address + bytes - (address + bytes) % pageSize;
        if (last > first) {
            madvise(reinterpret_cast<void*>(first), last - first, MADV_DONTNEED);
        }
    }

private:
    // The local runtime owns one translator and waits for its workers before unmapping.
    inline static std::atomic<const MappedModelReader*> active = nullptr;
    std::string weightsPath;
    int8_t* data = nullptr;
    size_t size = 0;
};

}  // namespace read2translate
