#include <jni.h>

#include <algorithm>
#include <memory>
#include <stdexcept>
#include <string>
#include <vector>

#include "ctranslate2/translator.h"
#include "mapped_model_reader.h"
#include "sentencepiece_processor.h"

namespace {

constexpr char SourceLanguage[] = "eng_Latn";
constexpr char TargetLanguage[] = "rus_Cyrl";
constexpr char EndOfSentence[] = "</s>";
constexpr size_t MaxInputTokens = 512;
constexpr size_t MaxOutputTokens = 640;
constexpr float MinAlignmentWeight = 0.45f;
constexpr float MinAlignmentMargin = 0.15f;

class Engine {
public:
    Engine(const std::string& directory, jint threads, bool opus)
        : tokenizer(tokenizerFrom(directory + (opus ? "/source.spm" : "/sentencepiece.bpe.model"))),
          targetTokenizer(opus ? tokenizerFrom(directory + "/target.spm") : nullptr),
          weights(std::make_shared<read2translate::MappedModelReader>(directory)),
          translator(modelLoader(weights), {static_cast<size_t>(threads)}) {
        if (opus) {
            appendOpusEos = translator.post<bool>([](ctranslate2::models::SequenceToSequenceReplica& replica) {
                const auto& model = static_cast<const ctranslate2::models::SequenceToSequenceModel&>(*replica.model());
                return !model.with_source_eos();
            }).get();
        }
    }

    std::string translate(const std::string& sentence, jint start, jint end, std::vector<jint>& aligned) {
        if (targetTokenizer) return translateOpus(sentence, start, end, aligned);
        std::vector<std::string> tokens;
        if (!tokenizer->Encode(sentence, &tokens).ok())
            throw std::runtime_error("Tokenization failed");
        if (tokens.empty() || tokens.size() + 2 > MaxInputTokens)
            throw std::invalid_argument("Invalid input length");
        tokens.insert(tokens.begin(), SourceLanguage);
        tokens.emplace_back(EndOfSentence);

        const auto results = translator.translate_batch({std::move(tokens)}, {{TargetLanguage}}, options());
        auto output = results.at(0).hypotheses.at(0);
        if (!output.empty() && output.front() == TargetLanguage) output.erase(output.begin());
        std::string translation;
        if (!tokenizer->Decode(output, &translation).ok() || translation.empty())
            throw std::runtime_error("Decoding failed");
        return translation;
    }

private:
    std::string translateOpus(const std::string& sentence, jint start, jint end, std::vector<jint>& aligned) {
        sentencepiece::ImmutableSentencePieceText source;
        if (!tokenizer->Encode(sentence, source.mutable_proto()).ok())
            throw std::runtime_error("Tokenization failed");
        if (source.pieces_size() == 0 || source.pieces_size() + 1 > MaxInputTokens)
            throw std::invalid_argument("Invalid input length");

        std::vector<std::string> tokens;
        std::vector<bool> selected;
        tokens.reserve(source.pieces_size() + 1);
        selected.reserve(source.pieces_size());
        for (const auto& piece : source.pieces()) {
            tokens.push_back(piece.piece());
            selected.push_back(start < end && piece.end() > static_cast<uint32_t>(start)
                && piece.begin() < static_cast<uint32_t>(end));
        }

        // Some conversions omit automatic source EOS insertion in their model config.
        if (appendOpusEos) tokens.emplace_back(EndOfSentence);

        auto settings = options();
        settings.return_attention = std::find(selected.begin(), selected.end(), true) != selected.end();
        const auto results = translator.translate_batch({std::move(tokens)}, settings);
        const auto& result = results.at(0);
        const auto& output = result.hypotheses.at(0);
        sentencepiece::ImmutableSentencePieceText target;
        if (!targetTokenizer->Decode(output, target.mutable_proto()).ok() || target.text().empty())
            throw std::runtime_error("Decoding failed");

        if (settings.return_attention && !result.attention.empty()) {
            const auto& attention = result.attention.front();
            // The decoder returns one row per hypothesis piece, in hypothesis order.
            if (attention.size() == target.pieces_size()) {
                for (size_t i = 0; i < attention.size(); ++i) {
                    const auto piece = target.pieces(static_cast<int>(i));
                    if (piece.begin() == piece.end() || !matchesSelection(attention[i], selected)) continue;
                    aligned.push_back(static_cast<jint>(piece.begin()));
                    aligned.push_back(static_cast<jint>(piece.end()));
                }
            }
        }
        return target.text();
    }

    static bool matchesSelection(const std::vector<float>& row, const std::vector<bool>& selected) {
        if (row.size() < selected.size()) return false;
        float bestSelected = 0;
        float bestOther = 0;
        for (size_t i = 0; i < row.size(); ++i) {
            // Attention to EOS also competes with the selected source pieces.
            auto& best = i < selected.size() && selected[i] ? bestSelected : bestOther;
            best = std::max(best, row[i]);
        }
        return bestSelected >= MinAlignmentWeight && bestSelected - bestOther >= MinAlignmentMargin;
    }

    static ctranslate2::TranslationOptions options() {
        ctranslate2::TranslationOptions result;
        result.beam_size = 1;
        result.max_input_length = MaxInputTokens;
        result.max_decoding_length = MaxOutputTokens;
        return result;
    }

    static ctranslate2::models::ModelLoader modelLoader(
        const std::shared_ptr<read2translate::MappedModelReader>& weights) {
        ctranslate2::models::ModelLoader loader(weights);
        loader.device = ctranslate2::Device::CPU;
        loader.compute_type = ctranslate2::ComputeType::INT8;
        return loader;
    }

    static std::unique_ptr<sentencepiece::SentencePieceProcessor> tokenizerFrom(const std::string& file) {
        auto processor = std::make_unique<sentencepiece::SentencePieceProcessor>();
        if (!processor->Load(file).ok()) throw std::runtime_error("Cannot load tokenizer");
        return processor;
    }

    std::unique_ptr<sentencepiece::SentencePieceProcessor> tokenizer;
    std::unique_ptr<sentencepiece::SentencePieceProcessor> targetTokenizer;
    // Translator holds views into this mapping. Destroy the translator first.
    std::shared_ptr<read2translate::MappedModelReader> weights;
    ctranslate2::Translator translator;
    bool appendOpusEos = false;
};

void raise(JNIEnv* env, const char* type, const char* message) {
    if (env->ExceptionCheck()) return;
    if (const auto exception = env->FindClass(type)) env->ThrowNew(exception, message);
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_smith_read2translate_LocalTranslationRuntime_open(
    JNIEnv* env, jobject, jstring directory, jint threads, jboolean opus) {
    const char* path = env->GetStringUTFChars(directory, nullptr);
    if (!path) return 0;
    Engine* engine = nullptr;
    try {
        engine = new Engine(path, threads, opus == JNI_TRUE);
    } catch (const std::exception&) {
        raise(env, "java/lang/IllegalStateException", "Cannot load the local model");
    }
    env->ReleaseStringUTFChars(directory, path);
    return reinterpret_cast<jlong>(engine);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_smith_read2translate_LocalTranslationRuntime_infer(
    JNIEnv* env, jobject, jlong handle, jbyteArray utf8, jint start, jint end, jintArray alignedPieces) {
    try {
        auto* engine = reinterpret_cast<Engine*>(handle);
        const jsize size = env->GetArrayLength(utf8);
        std::string sentence(static_cast<size_t>(size), '\0');
        env->GetByteArrayRegion(utf8, 0, size, reinterpret_cast<jbyte*>(sentence.data()));
        if (env->ExceptionCheck()) return nullptr;
        std::vector<jint> aligned;
        const std::string translation = engine->translate(sentence, start, end, aligned);
        if (alignedPieces && !aligned.empty() && aligned.size() <= static_cast<size_t>(env->GetArrayLength(alignedPieces))) {
            env->SetIntArrayRegion(alignedPieces, 0, static_cast<jsize>(aligned.size()), aligned.data());
            if (env->ExceptionCheck()) return nullptr;
        }
        const auto length = static_cast<jsize>(translation.size());
        const auto result = env->NewByteArray(length);
        if (result) {
            env->SetByteArrayRegion(result, 0, length, reinterpret_cast<const jbyte*>(translation.data()));
        }
        return result;
    } catch (const std::invalid_argument&) {
        raise(env, "java/lang/IllegalArgumentException", "The sentence has an unsupported length");
    } catch (const std::exception&) {
        raise(env, "java/lang/IllegalStateException", "Local translation failed");
    }
    return nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_com_smith_read2translate_LocalTranslationRuntime_close(JNIEnv*, jobject, jlong handle) {
    delete reinterpret_cast<Engine*>(handle);
}
