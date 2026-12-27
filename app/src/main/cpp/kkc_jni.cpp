// 変換エンジン (third_party/shunti-kkc, engine.h の kkc_*) を Kotlin (app.shitate.ime.engine.KkcEngine) から呼ぶ JNI。
//
// 辞書とモデルは APK の中の無圧縮の資産を AAsset_getBuffer でそのまま渡す (読み込みの時間とメモリの複製がない)。
// 資産の開き方と候補の受け渡しは shunti IME の android/app/src/main/cpp/jni.cpp (MIT, Copyright (c) 2026 shuntilettuce)
// を参考にしている。
//
// スレッド: エンジンは 1 つのスレッドから使う前提 (kkc_complete だけは別スレッドから呼んでよい)。
// Kotlin 側で専用のスレッドから呼ぶこと。
#include <android/asset_manager.h>
#include <android/asset_manager_jni.h>
#include <jni.h>

#include <cstdint>
#include <vector>

#include "ai_learn.h"
#include "engine.h"
#include "pos_classes.h"

namespace {

struct Handle {
    AAsset* lex = nullptr;
    AAsset* model = nullptr;
    kkc_engine* e = nullptr;
    // AI 学習で、直前の 1 回を学ぶ前の中身 (モデルの分と表記ごとの点数の表)。空なら取り消せない
    std::vector<float> undo_model, undo_words;
};

Handle* as_handle(jlong p) { return reinterpret_cast<Handle*>(p); }

// 0 区切りの UTF-16 の並び (n 個) を String[] にする
jobjectArray to_string_array(JNIEnv* env, const std::vector<uint16_t>& buf, int n) {
    jclass str = env->FindClass("java/lang/String");
    if (n < 0) n = 0;
    jobjectArray arr = env->NewObjectArray(n, str, nullptr);
    size_t st = 0;
    for (int i = 0; i < n; i++) {
        size_t e = st;
        while (e < buf.size() && buf[e]) e++;
        jstring s = env->NewString(reinterpret_cast<const jchar*>(buf.data() + st), jsize(e - st));
        env->SetObjectArrayElement(arr, i, s);
        env->DeleteLocalRef(s);
        st = e + 1;
    }
    return arr;
}

// jstring の UTF-16 を一時的に借りる
struct Chars {
    JNIEnv* env;
    jstring s;
    const jchar* p;
    jsize n;
    Chars(JNIEnv* env, jstring s) : env(env), s(s), p(env->GetStringChars(s, nullptr)), n(env->GetStringLength(s)) {}
    ~Chars() { env->ReleaseStringChars(s, p); }
    const uint16_t* u16() const { return reinterpret_cast<const uint16_t*>(p); }
};

jfloatArray to_float_array(JNIEnv* env, const std::vector<float>& v) {
    jfloatArray a = env->NewFloatArray(jsize(v.size()));
    if (a) env->SetFloatArrayRegion(a, 0, jsize(v.size()), v.data());
    return a;
}

std::vector<float> from_float_array(JNIEnv* env, jfloatArray a) {
    std::vector<float> v(size_t(env->GetArrayLength(a)));
    env->GetFloatArrayRegion(a, 0, jsize(v.size()), v.data());
    return v;
}

// AI 学習の表記ごとの点数の表の個数 (ai_learn.h の config と同じ)
constexpr int AI_WORDS = 1 << 17;

std::vector<float> ai_model(kkc_engine* e) {
    std::vector<float> v(size_t(kkc_romance_size(e)));
    if (kkc_romance_get(e, v.data(), int(v.size())) != int(v.size())) v.clear();
    return v;
}

std::vector<float> ai_words(kkc_engine* e) {
    std::vector<float> v(size_t(AI_WORDS), 0.0f);
    if (kkc_romance_table_get(e, v.data(), AI_WORDS) != AI_WORDS) v.clear();
    return v;
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeOpen(JNIEnv* env, jclass, jobject am_obj, jstring lex_name,
                                                                                 jstring model_name, jint threads) {
    AAssetManager* am = AAssetManager_fromJava(env, am_obj);
    auto* h = new Handle();
    const char* ln = env->GetStringUTFChars(lex_name, nullptr);
    const char* mn = env->GetStringUTFChars(model_name, nullptr);
    h->lex = AAssetManager_open(am, ln, AASSET_MODE_BUFFER);
    h->model = AAssetManager_open(am, mn, AASSET_MODE_BUFFER);
    env->ReleaseStringUTFChars(lex_name, ln);
    env->ReleaseStringUTFChars(model_name, mn);
    if (h->lex && h->model) {
        const void* a = AAsset_getBuffer(h->lex);
        const void* b = AAsset_getBuffer(h->model);
        if (a && b) h->e = kkc_open(a, size_t(AAsset_getLength(h->lex)), b, size_t(AAsset_getLength(h->model)));
    }
    if (!h->e) {
        if (h->lex) AAsset_close(h->lex);
        if (h->model) AAsset_close(h->model);
        delete h;
        return 0;
    }
    kkc_set_threads(h->e, threads);
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT void JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeClose(JNIEnv*, jclass, jlong p) {
    Handle* h = as_handle(p);
    if (!h) return;
    kkc_close(h->e);
    AAsset_close(h->lex);
    AAsset_close(h->model);
    delete h;
}

extern "C" JNIEXPORT void JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeSetThreads(JNIEnv*, jclass, jlong p, jint n) {
    if (Handle* h = as_handle(p)) kkc_set_threads(h->e, n);
}

// 変換。mode: 0 = 辞書だけ、1 = モデルあり、2 = 段階式 (辞書が迷うときだけモデル)。times (null 可) に 5 段階のミリ秒
extern "C" JNIEXPORT jobjectArray JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeConvert(JNIEnv* env, jclass, jlong p, jstring ctx,
                                                                                           jstring kana, jint max_out, jint mode,
                                                                                           jdoubleArray times) {
    Handle* h = as_handle(p);
    std::vector<uint16_t> out;
    int n = 0;
    if (h) {
        Chars c(env, ctx);
        Chars k(env, kana);
        // 出力が足りなければ -1 が返るので、広げてやり直す
        for (size_t cap = size_t(1) << 15; cap <= (size_t(1) << 20); cap <<= 2) {
            out.assign(cap, 0);
            n = kkc_convert(h->e, c.u16(), c.n, k.u16(), k.n, max_out, mode, out.data(), int(out.size()));
            if (n >= 0) break;
        }
        if (times) {
            double t[5];
            kkc_last_times(h->e, t);
            env->SetDoubleArrayRegion(times, 0, 5, t);
        }
    }
    return to_string_array(env, out, n);
}

// 直前の変換の 1 位の候補の語の区切り: [読みの終わり0, 表記の長さ0, 読みの終わり1, 表記の長さ1, ...]
// nativeConvert と同じスレッドで、その直後に呼ぶ
extern "C" JNIEXPORT jintArray JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeLastSegments(JNIEnv* env, jclass, jlong p) {
    Handle* h = as_handle(p);
    int32_t ends[512], lens[512];
    int n = h ? kkc_last_segments(h->e, ends, lens, 512) : 0;
    if (n < 0) n = 0;
    std::vector<jint> v;
    v.reserve(size_t(n) * 2);
    for (int i = 0; i < n; i++) {
        v.push_back(ends[i]);
        v.push_back(lens[i]);
    }
    jintArray a = env->NewIntArray(jsize(v.size()));
    if (!v.empty()) env->SetIntArrayRegion(a, 0, jsize(v.size()), v.data());
    return a;
}

// 直前の変換の 1 位の候補の語ごとの品詞の左右 ID: [左0, 右0, 左1, 右1, ...] (辞書に無い語は名詞の ID)。
// nativeConvert と同じスレッドで、その直後に呼ぶ。語を文節にまとめるのに使う
extern "C" JNIEXPORT jintArray JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeLastSegmentPos(JNIEnv* env, jclass, jlong p) {
    Handle* h = as_handle(p);
    int32_t lids[512], rids[512];
    int n = h ? kkc_last_segment_pos(h->e, lids, rids, 512) : 0;
    if (n < 0) n = 0;
    std::vector<jint> v;
    v.reserve(size_t(n) * 2);
    for (int i = 0; i < n; i++) {
        v.push_back(lids[i]);
        v.push_back(rids[i]);
    }
    jintArray a = env->NewIntArray(jsize(v.size()));
    if (!v.empty()) env->SetIntArrayRegion(a, 0, jsize(v.size()), v.data());
    return a;
}

// 品詞 ID ごとの文節の分類 (pos_classes.h の POS_CLASSES。1 = 付属語・2 = 接頭・3 = サ変接続の名詞・4 = サ変の動詞・0 = 自立語)
extern "C" JNIEXPORT jstring JNICALL Java_app_shitate_ime_engine_KkcEngine_nativePosClasses(JNIEnv* env, jclass) {
    return env->NewStringUTF(shunti::POS_CLASSES);
}

// 次の変換 1 回に、打ったキーの並びと「読みの i 文字目がキーの何文字目までで決まったか」を渡す
extern "C" JNIEXPORT void JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeSetKeys(JNIEnv* env, jclass, jlong p, jstring keys,
                                                                                   jintArray span_end) {
    Handle* h = as_handle(p);
    if (!h) return;
    Chars k(env, keys);
    jint* sp = env->GetIntArrayElements(span_end, nullptr);
    kkc_set_keys(h->e, k.u16(), k.n, reinterpret_cast<const int32_t*>(sp), env->GetArrayLength(span_end));
    env->ReleaseIntArrayElements(span_end, sp, JNI_ABORT);
}

// 次の変換 1 回に、カーソルの後ろの文 (右の文脈) を渡す
extern "C" JNIEXPORT void JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeSetRightContext(JNIEnv* env, jclass, jlong p, jstring text) {
    Handle* h = as_handle(p);
    if (!h) return;
    Chars t(env, text);
    kkc_set_right_ctx(h->e, t.u16(), t.n);
}

extern "C" JNIEXPORT jboolean JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeHasRightContext(JNIEnv*, jclass, jlong p) {
    Handle* h = as_handle(p);
    return (h && kkc_has_right_ctx(h->e)) ? JNI_TRUE : JNI_FALSE;
}

// 予測 (読みの前方一致)。辞書を読むだけなので変換と別のスレッドから呼んでよい
extern "C" JNIEXPORT jobjectArray JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeComplete(JNIEnv* env, jclass, jlong p, jstring prefix,
                                                                                            jint max_extra, jint max_out) {
    Handle* h = as_handle(p);
    std::vector<uint16_t> out;
    int n = 0;
    if (h) {
        Chars c(env, prefix);
        out.assign(size_t(1) << 12, 0);
        n = kkc_complete(h->e, c.u16(), c.n, max_extra, max_out, out.data(), int(out.size()));
    }
    return to_string_array(env, out, n);
}

// ユーザー辞書: 前に入れた語を消す。変換と同じスレッドで呼ぶ
// 読み r・表記 s の語が、エンジンの辞書にあるか
extern "C" JNIEXPORT jboolean JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeHasWord(JNIEnv* env, jclass, jlong p, jstring r, jstring s) {
    Handle* h = as_handle(p);
    if (!h) return JNI_FALSE;
    Chars cr(env, r);
    Chars cs(env, s);
    return kkc_has_word(h->e, cr.u16(), cr.n, cs.u16(), cs.n) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeUserClear(JNIEnv*, jclass, jlong p) {
    if (Handle* h = as_handle(p)) kkc_user_clear(h->e);
}

// ユーザー辞書: 読み r・表記 s の語を、辞書にある代表語 (読み tr・表記 ts) の品詞とコストを写して変換の網に入れる
// (コストは代表語より bonus だけ下げる)。代表語が辞書に無ければ入れずに 0。変換と同じスレッドで呼ぶ
extern "C" JNIEXPORT jint JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeUserAddLike(JNIEnv* env, jclass, jlong p, jstring r, jstring s,
                                                                                      jstring tr, jstring ts, jint bonus) {
    Handle* h = as_handle(p);
    if (!h) return 0;
    Chars a(env, r), b(env, s), c(env, tr), d(env, ts);
    return kkc_user_add_like(h->e, a.u16(), a.n, b.u16(), b.n, c.u16(), c.n, d.u16(), d.n, bonus);
}

// ---- AI 学習 (確定した変換から、変換の点数に上乗せする数を育てる)。どれも変換と同じスレッドで呼ぶ ----
// ファイルの読み書きは Kotlin 側 (AiLearningStore) が行うので、ai_learn.h からは学ぶ速さなどの値 (config) だけを使う。

// オンにして中身を入れる。model は今のモデルと印 (tag) と個数が合うときだけ使い、合わなければ初めの値にする。
// words (表記ごとの点数) はモデルに依らないので引き継ぐ。どちらも null なら初めの値
extern "C" JNIEXPORT void JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeAiLoad(JNIEnv* env, jclass, jlong p, jint tag,
                                                                                  jfloatArray model, jfloatArray words) {
    Handle* h = as_handle(p);
    if (!h) return;
    kkc_romance_enable(h->e, 1);
    kkc_romance_reset(h->e);
    kkc_ai::config(h->e);
    h->undo_model.clear();
    h->undo_words.clear();
    if (model && uint32_t(tag) == kkc_model_tag(h->e)) {
        const std::vector<float> v = from_float_array(env, model);
        kkc_romance_set(h->e, v.data(), int(v.size()));
    }
    if (words) {
        const std::vector<float> v = from_float_array(env, words);
        kkc_romance_table_set(h->e, v.data(), int(v.size()));
    }
}

// オフにする (変換は、AI 学習が無いときと同じになる)
extern "C" JNIEXPORT void JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeAiOff(JNIEnv*, jclass, jlong p) {
    Handle* h = as_handle(p);
    if (!h) return;
    kkc_romance_enable(h->e, 0);
    kkc_romance_table(h->e, 0, 0.0f);
    h->undo_model.clear();
    h->undo_words.clear();
}

// 確定した text から 1 回学ぶ。もう 1 度変換して、そのときの候補の網で学ぶ。text がその網に無ければ学ばずに false (中身も控えも変えない)
extern "C" JNIEXPORT jboolean JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeAiLearn(JNIEnv* env, jclass, jlong p, jstring ctx,
                                                                                       jstring kana, jstring text) {
    Handle* h = as_handle(p);
    if (!h) return JNI_FALSE;
    Chars c(env, ctx), k(env, kana), t(env, text);
    std::vector<uint16_t> out;
    int n = 0;
    for (size_t cap = size_t(1) << 15; cap <= (size_t(1) << 20); cap <<= 2) {
        out.assign(cap, 0);
        n = kkc_convert(h->e, c.u16(), c.n, k.u16(), k.n, 10, 1, out.data(), int(out.size()));
        if (n >= 0) break;
    }
    if (n <= 0) return JNI_FALSE;
    std::vector<float> model = ai_model(h->e), words = ai_words(h->e);
    float loss = 0;
    if (model.empty() || words.empty() || kkc_romance_learn(h->e, t.u16(), t.n, &loss) != 1) return JNI_FALSE;
    h->undo_model.swap(model);
    h->undo_words.swap(words);
    return JNI_TRUE;
}

// 直前の 1 回を学ぶ前に戻す (1 度だけ)。控えが無ければ false
extern "C" JNIEXPORT jboolean JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeAiUndo(JNIEnv*, jclass, jlong p) {
    Handle* h = as_handle(p);
    if (!h || h->undo_model.empty() || h->undo_words.empty()) return JNI_FALSE;
    kkc_romance_set(h->e, h->undo_model.data(), int(h->undo_model.size()));
    kkc_romance_table_set(h->e, h->undo_words.data(), int(h->undo_words.size()));
    h->undo_model.clear();
    h->undo_words.clear();
    return JNI_TRUE;
}

// いまのモデルの印と、育てた中身 (モデルの分・表記ごとの点数の表)
extern "C" JNIEXPORT jint JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeModelTag(JNIEnv*, jclass, jlong p) {
    Handle* h = as_handle(p);
    return h ? jint(kkc_model_tag(h->e)) : 0;
}

extern "C" JNIEXPORT jfloatArray JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeAiModel(JNIEnv* env, jclass, jlong p) {
    Handle* h = as_handle(p);
    return to_float_array(env, h ? ai_model(h->e) : std::vector<float>());
}

extern "C" JNIEXPORT jfloatArray JNICALL Java_app_shitate_ime_engine_KkcEngine_nativeAiWords(JNIEnv* env, jclass, jlong p) {
    Handle* h = as_handle(p);
    return to_float_array(env, h ? ai_words(h->e) : std::vector<float>());
}
