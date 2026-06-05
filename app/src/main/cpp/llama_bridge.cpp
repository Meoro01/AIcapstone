#include <jni.h>
#include <string>
#include <vector>
#include <android/log.h>
#include "include/llama.h"


#define LOG_TAG "LLAMA_BRIDGE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static llama_model   * g_model   = nullptr;
static llama_context * g_ctx     = nullptr;
static llama_sampler * g_sampler = nullptr;

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_ai_LlamaWrapper_loadModel(
        JNIEnv *env, jobject, jstring model_path) {

    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    if (g_ctx)     { llama_free(g_ctx);              g_ctx     = nullptr; }
    if (g_model)   { llama_model_free(g_model);      g_model   = nullptr; }
    llama_backend_free();

    const char *path = env->GetStringUTFChars(model_path, nullptr);
    LOGI("모델 로딩 시작: %s", path);
    llama_backend_init();

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;

    g_model = llama_model_load_from_file(path, model_params);
    env->ReleaseStringUTFChars(model_path, path);

    if (g_model == nullptr) {
        LOGE("모델 파일 로드 실패!");
        return env->NewStringUTF("FAIL:모델 파일 로드 실패 (파일 손상 또는 형식 불일치)");
    }

    llama_context_params ctx_params = llama_context_default_params();
    ctx_params.n_ctx     = 1024;
    ctx_params.n_threads = 3;   // 코어 하나 여유: 발열 감소
    ctx_params.n_batch   = 256;

    g_ctx = llama_init_from_model(g_model, ctx_params);

    if (g_ctx == nullptr) {
        LOGE("컨텍스트 생성 실패!");
        llama_model_free(g_model);
        g_model = nullptr;
        return env->NewStringUTF("FAIL:컨텍스트 생성 실패 (메모리 부족)");
    }

    g_sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(g_sampler, llama_sampler_init_greedy());

    LOGI("모델 로드 성공!");
    return env->NewStringUTF("SUCCESS");
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_ai_LlamaWrapper_generate(
        JNIEnv *env, jobject, jstring prompt_str, jint max_tokens) {

    if (g_model == nullptr || g_ctx == nullptr || g_sampler == nullptr) {
        return env->NewStringUTF("[오류] 모델이 로드되지 않았습니다.");
    }

    const char *prompt = env->GetStringUTFChars(prompt_str, nullptr);
    LOGI("추론 시작, 프롬프트 길이: %zu", strlen(prompt));

    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    int n_prompt = -llama_tokenize(
            vocab, prompt, strlen(prompt),
            nullptr, 0, true, true);

    std::vector<llama_token> tokens(n_prompt);
    llama_tokenize(vocab, prompt, strlen(prompt),
                   tokens.data(), tokens.size(), true, true);

    env->ReleaseStringUTFChars(prompt_str, prompt);

    // 시퀀스 0의 모든 토큰 제거 → 포지션 카운터까지 완전 리셋
    llama_memory_seq_rm(llama_get_memory(g_ctx), 0, -1, -1);

    llama_batch batch = llama_batch_get_one(tokens.data(), tokens.size());
    if (llama_decode(g_ctx, batch) != 0) {
        return env->NewStringUTF("[오류] 디코딩 실패");
    }

    std::string result;
    llama_sampler_reset(g_sampler);

    for (int i = 0; i < max_tokens; i++) {
        llama_token token = llama_sampler_sample(g_sampler, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) break;

        char buf[256];
        int n = llama_token_to_piece(vocab, token, buf, sizeof(buf), 0, true);
        if (n > 0) result.append(buf, n);

        llama_batch next = llama_batch_get_one(&token, 1);
        if (llama_decode(g_ctx, next) != 0) break;
    }
    LOGI("추론 완료, 결과 길이: %zu", result.size());
    return env->NewStringUTF(result.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_ai_LlamaWrapper_freeModel(
        JNIEnv *, jobject) {
    if (g_sampler) { llama_sampler_free(g_sampler); g_sampler = nullptr; }
    if (g_ctx)     { llama_free(g_ctx);              g_ctx     = nullptr; }
    if (g_model)   { llama_model_free(g_model);      g_model   = nullptr; }
    llama_backend_free();
    LOGI("메모리 해제 완료");
}