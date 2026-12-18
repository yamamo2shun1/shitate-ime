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

#include "engine.h"
#include "pos_classes.h"

namespace {

struct Handle {
    AAsset* lex = nullptr;
    AAsset* model = nullptr;
    kkc_engine* e = nullptr;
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
