package app.shitate.ime.engine

import android.content.res.AssetManager
import app.shitate.ime.conversion.AiLearningData
import app.shitate.ime.conversion.UserDictionary

/**
 * かな漢字変換エンジン (third_party/shunti-kkc) の窓口。
 *
 * エンジンは 1 つのスレッドから使う前提。[complete] 以外は、同じ専用スレッドから呼ぶこと。
 * 辞書とモデルは APK の資産 (無圧縮) をそのまま使う。
 */
class KkcEngine private constructor(private var handle: Long) : AiLearner, WordJudge {

    /** 変換でモデル (shuntelligence) をどう使うか */
    enum class Mode(val value: Int) {
        /** 辞書のコストだけ */
        DICTIONARY_ONLY(0),
        /** 常にモデルを通す */
        MODEL(1),
        /** 辞書だけで変換し、1 位と 2 位が近いときだけモデルを通す */
        STAGED(2),
    }

    /**
     * 1 位の候補の語の区切り。ends[i] = i 語目の読みの終わり、lens[i] = i 語目の表記の長さ (どちらも UTF-16)。
     * lids / rids = i 語目の品詞の左右 ID (取れなかったときは空)
     */
    class Segments(val ends: IntArray, val lens: IntArray, val lids: IntArray = IntArray(0), val rids: IntArray = IntArray(0))

    /** 変換の結果。timesMs = [ラティス, ドラフト, エンコーダ, 区間と語, 上位 k] のミリ秒 */
    class Result(val candidates: List<String>, val segments: Segments, val timesMs: DoubleArray)

    val isOpen: Boolean get() = handle != 0L

    /** モデルがカーソルの後ろの文脈を使うか (使わないなら [setRightContext] は不要) */
    val usesRightContext: Boolean get() = handle != 0L && nativeHasRightContext(handle)

    /**
     * 変換する。
     * @param leftContext 確定済みの左の文脈 (カーソルの前の文)
     * @param kana 読み (ひらがな)
     */
    fun convert(leftContext: String, kana: String, max: Int = 10, mode: Mode = Mode.MODEL): Result {
        val times = DoubleArray(5)
        if (handle == 0L || kana.isEmpty()) return Result(emptyList(), Segments(IntArray(0), IntArray(0)), times)
        val cands = nativeConvert(handle, leftContext, kana, max, mode.value, times).toList()
        val seg = nativeLastSegments(handle)
        val n = seg.size / 2
        val pos = nativeLastSegmentPos(handle).takeIf { it.size == seg.size } ?: IntArray(0)
        val m = pos.size / 2
        return Result(
            cands,
            Segments(IntArray(n) { seg[2 * it] }, IntArray(n) { seg[2 * it + 1] }, IntArray(m) { pos[2 * it] }, IntArray(m) { pos[2 * it + 1] }),
            times,
        )
    }

    /**
     * 次の変換 1 回に、ローマ字で打ったキーの並びを渡す (英字のまま打った語の候補・打ち間違いの直しに使われる)。
     * @param spanEnd 読みの i 文字目が keys の何文字目までで決まったか (読みと同じ長さ、単調増加)
     */
    fun setKeys(keys: String, spanEnd: IntArray) {
        if (handle != 0L) nativeSetKeys(handle, keys, spanEnd)
    }

    /** 次の変換 1 回に、カーソルの後ろの文 (80 字ほど) を渡す */
    fun setRightContext(text: String) {
        if (handle != 0L) nativeSetRightContext(handle, text)
    }

    /** 予測: 読みが prefix で始まる辞書の語を、よく使う順に。変換と別のスレッドから呼んでもよい */
    fun complete(prefix: String, max: Int = 5, maxExtra: Int = 6): List<String> =
        if (handle == 0L || prefix.isEmpty()) emptyList() else nativeComplete(handle, prefix, maxExtra, max).toList()

    /**
     * ユーザー辞書の語を変換の網に入れ直す (前に入れた分は消す)。代表語から品詞とコストを写し、
     * そこから [bonus] だけ選ばれやすくする。入れられた数を返す (代表語が辞書に無い形は入らない)
     */
    fun setUserWords(forms: List<UserDictionary.Form>, bonus: Int = USER_WORD_BONUS): Int {
        if (handle == 0L) return 0
        nativeUserClear(handle)
        var n = 0
        for (f in forms) n += nativeUserAddLike(handle, f.reading, f.surface, f.tmplReading, f.tmplSurface, bonus)
        return n
    }

    // ---- 組み立てた語の判定 ([UnknownWordSync] から使う) ----

    override fun hasWord(reading: String, surface: String): Boolean =
        handle != 0L && reading.isNotEmpty() && surface.isNotEmpty() && nativeHasWord(handle, reading, surface)

    /** 少ない数で求めると並びが変わることがあるので、文節の候補と同じ数まで求める */
    override fun candidatesOf(reading: String): List<String> = convert("", reading, max = EngineWorker.MAX_CANDIDATES).candidates

    // ---- AI 学習 ([AiLearningSync] から使う) ----

    override fun aiLoad(data: AiLearningData?) {
        if (handle != 0L) nativeAiLoad(handle, data?.modelTag ?: 0, data?.model, data?.words)
    }

    override fun aiOff() {
        if (handle != 0L) nativeAiOff(handle)
    }

    override fun aiLearn(left: String, reading: String, text: String): Boolean =
        handle != 0L && reading.isNotEmpty() && text.isNotEmpty() && nativeAiLearn(handle, left, reading, text)

    override fun aiUndo(): Boolean = handle != 0L && nativeAiUndo(handle)

    override fun aiExport(): AiLearningData = AiLearningData(nativeModelTag(handle), nativeAiModel(handle), nativeAiWords(handle))

    fun setThreads(n: Int) {
        if (handle != 0L) nativeSetThreads(handle, n)
    }

    fun close() {
        if (handle != 0L) nativeClose(handle)
        handle = 0L
    }

    companion object {
        const val LEXICON = "kkc_lex.bin"
        const val MODEL_STANDARD = "kkc_model.bin"
        const val MODEL_LIGHT = "kkc_model_light.bin"

        /** ユーザー辞書の語を代表語より選ばれやすくする量 (shunti IME の Android 版と同じ) */
        const val USER_WORD_BONUS = 800

        init {
            System.loadLibrary("kkc")
        }

        /** 品詞 ID ごとの文節の分類 (1 = 付属語・2 = 接頭・3 = サ変接続の名詞・4 = サ変の動詞・0 = 自立語) */
        val posClasses: String by lazy { nativePosClasses() }

        /** 資産から開く。辞書かモデルが無い・読めないときは null */
        fun open(assets: AssetManager, model: String = MODEL_STANDARD, threads: Int = 4): KkcEngine? {
            val h = nativeOpen(assets, LEXICON, model, threads)
            return if (h == 0L) null else KkcEngine(h)
        }

        @JvmStatic private external fun nativeOpen(am: AssetManager, lex: String, model: String, threads: Int): Long
        @JvmStatic private external fun nativeClose(h: Long)
        @JvmStatic private external fun nativeSetThreads(h: Long, n: Int)
        @JvmStatic private external fun nativeConvert(h: Long, ctx: String, kana: String, max: Int, mode: Int, times: DoubleArray?): Array<String>
        @JvmStatic private external fun nativeLastSegments(h: Long): IntArray
        @JvmStatic private external fun nativeLastSegmentPos(h: Long): IntArray
        @JvmStatic private external fun nativePosClasses(): String
        @JvmStatic private external fun nativeSetKeys(h: Long, keys: String, spanEnd: IntArray)
        @JvmStatic private external fun nativeSetRightContext(h: Long, text: String)
        @JvmStatic private external fun nativeHasRightContext(h: Long): Boolean
        @JvmStatic private external fun nativeComplete(h: Long, prefix: String, maxExtra: Int, maxOut: Int): Array<String>
        @JvmStatic private external fun nativeHasWord(h: Long, r: String, s: String): Boolean
        @JvmStatic private external fun nativeUserClear(h: Long)
        @JvmStatic private external fun nativeUserAddLike(h: Long, r: String, s: String, tr: String, ts: String, bonus: Int): Int
        @JvmStatic private external fun nativeAiLoad(h: Long, tag: Int, model: FloatArray?, words: FloatArray?)
        @JvmStatic private external fun nativeAiOff(h: Long)
        @JvmStatic private external fun nativeAiLearn(h: Long, ctx: String, kana: String, text: String): Boolean
        @JvmStatic private external fun nativeAiUndo(h: Long): Boolean
        @JvmStatic private external fun nativeModelTag(h: Long): Int
        @JvmStatic private external fun nativeAiModel(h: Long): FloatArray
        @JvmStatic private external fun nativeAiWords(h: Long): FloatArray
    }
}
