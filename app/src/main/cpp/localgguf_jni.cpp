// 本地 GGUF 推理桥（llama.cpp CPU 后端）
// 只做纯文本对话：加载一次模型，每次生成重建上下文（简单可靠，避免长会话状态错乱）。

#include <jni.h>
#include <android/log.h>
#include <string>
#include <atomic>
#include <vector>
#include <mutex>
#include <cstring>
#include <cstdlib>

#include "llama.h"

#define LOG_TAG "LocalGgufJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static llama_model * g_model = nullptr;
static std::atomic<bool> g_cancel{false};
static llama_context * g_ctx = nullptr;
static std::mutex g_mutex;
static std::string g_err;
static bool g_backend_inited = false;
static int g_n_ctx = 0;

static void set_error(const std::string & msg) {
    g_err = msg;
}

static void free_ctx_locked() {
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_n_ctx = 0;
}

// 把 UTF-8 字节流按“完整字符”切块回调，避免半个汉字
static void emit_utf8(JNIEnv * env, jobject cb, jmethodID mid, std::string & pending) {
    size_t i = 0;
    size_t last = 0;
    while (i < pending.size()) {
        unsigned char c = (unsigned char) pending[i];
        size_t len = 1;
        if ((c & 0x80) == 0) len = 1;
        else if ((c & 0xE0) == 0xC0) len = 2;
        else if ((c & 0xF0) == 0xE0) len = 3;
        else if ((c & 0xF8) == 0xF0) len = 4;
        if (i + len > pending.size()) break;
        i += len;
        last = i;
    }
    if (last == 0) return;
    jbyteArray arr = env->NewByteArray((jsize) last);
    if (arr == nullptr) return;
    env->SetByteArrayRegion(arr, 0, (jsize) last, (const jbyte *) pending.data());
    env->CallVoidMethod(cb, mid, arr);
    env->DeleteLocalRef(arr);
    pending.erase(0, last);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_shuochen_local_LocalGguf_nativeLoad(JNIEnv * env, jclass, jstring path, jint n_ctx, jint n_threads) {
    std::lock_guard<std::mutex> lock(g_mutex);
    set_error("");
    if (path == nullptr) { set_error("模型路径为空"); return JNI_FALSE; }
    const char * cpath = env->GetStringUTFChars(path, nullptr);
    if (cpath == nullptr) { set_error("无法读取模型路径"); return JNI_FALSE; }
    std::string spath(cpath);
    env->ReleaseStringUTFChars(path, cpath);
    if (spath.empty()) { set_error("模型路径为空"); return JNI_FALSE; }

    free_ctx_locked();
    if (!g_backend_inited) {
        llama_backend_init();
        g_backend_inited = true;
    }

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    mp.use_extra_bufts = true;

    LOGI("loading model %s", spath.c_str());
    g_model = llama_model_load_from_file(spath.c_str(), mp);
    if (g_model == nullptr) {
        set_error("无法加载 GGUF 文件（文件损坏、分片模型或格式不受支持）");
        return JNI_FALSE;
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) (n_ctx > 0 ? n_ctx : 2048);
    cp.n_batch = 512;
    cp.n_ubatch = 512;
    cp.n_threads = n_threads > 0 ? n_threads : 4;
    cp.n_threads_batch = cp.n_threads;

    g_ctx = llama_init_from_model(g_model, cp);
    if (g_ctx == nullptr) {
        free_ctx_locked();
        set_error("创建推理上下文失败（内存不足时请减小上下文或换更小的量化模型）");
        return JNI_FALSE;
    }
    g_n_ctx = (int) llama_n_ctx(g_ctx);
    LOGI("model loaded, n_ctx=%d", g_n_ctx);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_shuochen_local_LocalGguf_nativeUnload(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    free_ctx_locked();
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_shuochen_local_LocalGguf_nativeLastError(JNIEnv * env, jclass) {
    return env->NewStringUTF(g_err.empty() ? "" : g_err.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_shuochen_local_LocalGguf_nativeGenerate(JNIEnv * env, jclass, jobjectArray roles,
                                                 jobjectArray contents, jint max_tokens,
                                                 jfloat temp, jfloat top_p, jobject cb) {
    std::lock_guard<std::mutex> lock(g_mutex);
    set_error("");
    if (g_model == nullptr || g_ctx == nullptr) { set_error("本地模型尚未加载"); return -2; }
    if (roles == nullptr || contents == nullptr || cb == nullptr) { set_error("参数不完整"); return -1; }

    jsize n_msg = env->GetArrayLength(roles);
    if (n_msg != env->GetArrayLength(contents) || n_msg == 0) { set_error("消息为空"); return -1; }

    std::vector<std::string> role_store;
    std::vector<std::string> content_store;
    role_store.reserve(n_msg);
    content_store.reserve(n_msg);
    for (jsize i = 0; i < n_msg; i++) {
        jstring jr = (jstring) env->GetObjectArrayElement(roles, i);
        jstring jc = (jstring) env->GetObjectArrayElement(contents, i);
        const char * cr = jr ? env->GetStringUTFChars(jr, nullptr) : nullptr;
        const char * cc = jc ? env->GetStringUTFChars(jc, nullptr) : nullptr;
        role_store.emplace_back(cr ? cr : "user");
        content_store.emplace_back(cc ? cc : "");
        if (cr) env->ReleaseStringUTFChars(jr, cr);
        if (cc) env->ReleaseStringUTFChars(jc, cc);
        if (jr) env->DeleteLocalRef(jr);
        if (jc) env->DeleteLocalRef(jc);
    }

    std::vector<llama_chat_message> chat;
    chat.reserve(n_msg);
    for (jsize i = 0; i < n_msg; i++) {
        chat.push_back({role_store[i].c_str(), content_store[i].c_str()});
    }

    const char * tmpl = llama_model_chat_template(g_model, nullptr);
    std::string prompt;
    bool used_template = false;
    if (tmpl != nullptr) {
        size_t total = 1024;
        for (auto & s : content_store) total += s.size() * 2 + 32;
        std::vector<char> buf(total);
        int32_t need = llama_chat_apply_template(tmpl, chat.data(), chat.size(), true,
                                                 buf.data(), (int32_t) buf.size());
        if (need > (int32_t) buf.size()) {
            buf.resize((size_t) need + 64);
            need = llama_chat_apply_template(tmpl, chat.data(), chat.size(), true,
                                             buf.data(), (int32_t) buf.size());
        }
        if (need > 0) {
            prompt.assign(buf.data(), (size_t) need);
            used_template = true;
        }
    }
    if (!used_template) {
        // 没有内置模板：使用最常见的 ChatML 兜底
        for (jsize i = 0; i < n_msg; i++) {
            const std::string & r = role_store[i];
            const std::string & c = content_store[i];
            if (r == "system") {
                prompt += "<|im_start|>system\n" + c + "<|im_end|>\n";
            } else if (r == "assistant") {
                prompt += "<|im_start|>assistant\n" + c + "<|im_end|>\n";
            } else {
                prompt += "<|im_start|>user\n" + c + "<|im_end|>\n";
            }
        }
        prompt += "<|im_start|>assistant\n";
    }

    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    int n_tok = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                               nullptr, 0, !used_template, true);
    if (n_tok < 0) n_tok = -n_tok;
    if (n_tok <= 0) { set_error("提示词分词失败"); return -3; }
    std::vector<llama_token> tokens((size_t) n_tok);
    int got = llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                             tokens.data(), n_tok, !used_template, true);
    if (got <= 0) { set_error("提示词分词失败"); return -3; }
    tokens.resize((size_t) got);

    int budget = max_tokens > 0 ? max_tokens : 512;
    int ctx_limit = g_n_ctx > 0 ? g_n_ctx : 2048;
    int keep = ctx_limit - budget - 8;
    if (keep < 16) keep = ctx_limit / 2;
    if ((int) tokens.size() > keep) {
        // 上下文不足：丢弃最早的内容，保留最近对话
        tokens.erase(tokens.begin(), tokens.begin() + (tokens.size() - (size_t) keep));
    }

    llama_memory_clear(llama_get_memory(g_ctx), true);

    int n_batch = 512;
    for (size_t off = 0; off < tokens.size(); off += (size_t) n_batch) {
        size_t len = std::min((size_t) n_batch, tokens.size() - off);
        llama_batch batch = llama_batch_get_one(tokens.data() + off, (int32_t) len);
        int rc = llama_decode(g_ctx, batch);
        if (rc != 0) {
            set_error("提示词推理失败（上下文过长或内存不足）");
            return -4;
        }
    }

    llama_sampler_chain_params sp = llama_sampler_chain_default_params();
    sp.no_perf = true;
    llama_sampler * smpl = llama_sampler_chain_init(sp);
    if (temp <= 0.01f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p > 0 ? top_p : 0.9f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));
    }

    jclass cb_cls = env->GetObjectClass(cb);
    jmethodID mid = env->GetMethodID(cb_cls, "onBytes", "([B)V");
    if (mid == nullptr) {
        env->DeleteLocalRef(cb_cls);
        llama_sampler_free(smpl);
        set_error("回调接口不匹配");
        return -5;
    }

    g_cancel.store(false);
    std::string pending;
    int produced = 0;
    int rc = 0;
    char piece[512];
    for (int i = 0; i < budget; i++) {
        if (g_cancel.load()) break;
        llama_token id = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, id)) break;
        int n = llama_token_to_piece(vocab, id, piece, (int32_t) sizeof(piece), 0, false);
        if (n > 0) {
            pending.append(piece, (size_t) n);
            emit_utf8(env, cb, mid, pending);
            produced++;
        }
        llama_batch one = llama_batch_get_one(&id, 1);
        rc = llama_decode(g_ctx, one);
        if (rc != 0) {
            // 末 token 解码失败通常已是最后一步，保留已生成内容
            break;
        }
    }
    if (!pending.empty()) {
        jbyteArray arr = env->NewByteArray((jsize) pending.size());
        if (arr != nullptr) {
            env->SetByteArrayRegion(arr, 0, (jsize) pending.size(),
                                    (const jbyte *) pending.data());
            env->CallVoidMethod(cb, mid, arr);
            env->DeleteLocalRef(arr);
        }
    }
    env->DeleteLocalRef(cb_cls);
    llama_sampler_free(smpl);

    if (produced == 0) {
        set_error("模型没有生成任何内容（可能上下文不足或模型不兼容）");
        return -6;
    }
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_shuochen_local_LocalGguf_nativeCancel(JNIEnv *, jclass) {
    g_cancel.store(true);
}
