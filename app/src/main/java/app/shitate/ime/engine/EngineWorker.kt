package app.shitate.ime.engine

import android.os.Handler
import android.os.Looper
import android.util.Log
import app.shitate.ime.BuildConfig
import app.shitate.ime.conversion.Conversion
import app.shitate.ime.conversion.Phrase
import app.shitate.ime.conversion.Phrases
import app.shitate.ime.conversion.UserDictionary
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * 変換エンジン ([KkcEngine]) を専用のスレッド 1 本で動かす窓口。
 *
 * エンジンは 1 つのスレッドから使う前提なので、開く・変換する・閉じるをすべてこのスレッドで行う。
 * 開くのには 1 秒ほどかかるので [open] は待たずに戻る。
 * 変換は結果を待って返す (キーの順番どおりに処理するため)。まだ開けていない・時間切れ・閉じた後のときは空を返す。
 *
 * [openEngine] はエンジンを開く (開けなければ null)。専用のスレッドで呼ぶ
 */
class EngineWorker(private val openEngine: () -> KkcEngine?) : Conversion.Converter, AiLearningSync.Worker, UnknownWordSync.Worker {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "kkc-engine") }
    private var engine: KkcEngine? = null   // 専用スレッドからだけ触る

    @Volatile var isReady: Boolean = false
        private set

    fun open() {
        executor.execute {
            val t0 = System.nanoTime()
            engine = openEngine()
            isReady = engine != null
            Log.i(TAG, if (isReady) "エンジンを開きました (%.0f ms)".format((System.nanoTime() - t0) / 1e6) else "エンジンを開けませんでした")
        }
    }

    /**
     * 読みを文として変換し、1 位の候補を文節に分ける。
     * keys / spanEnd は打ったキーの並び (読みと長さが合うときだけ使う)
     */
    override fun convertPhrases(left: String, reading: String, right: String, keys: String, spanEnd: IntArray): List<Phrase> {
        val asked = System.nanoTime()
        return call(emptyList()) { e ->
            val t0 = System.nanoTime()
            val r = convertTop(
                prepare = {
                    if (keys.isNotEmpty() && spanEnd.size == reading.length) e.setKeys(keys, spanEnd)
                    if (right.isNotEmpty() && e.usesRightContext) e.setRightContext(right.take(RIGHT_CONTEXT))
                },
                convert = { max -> e.convert(left.takeLast(LEFT_CONTEXT), reading, max = max) },
            )
            val phrases = phrasesOf(reading, r) { posClass(it) }
            // 読みと変換の結果 (打った内容) はログに出さない。デバッグ版でだけ、かかった時間 (と、前の処理を待った時間) を出す
            if (BuildConfig.DEBUG) Log.d(TAG, "変換 (%.1f ms、待ち %.1f ms)".format((System.nanoTime() - t0) / 1e6, (t0 - asked) / 1e6))
            phrases
        }
    }

    /** 読みを 1 つの文節として変換した候補 (良い順) */
    override fun convertSegment(left: String, reading: String, right: String): List<String> =
        call(emptyList()) { e ->
            if (right.isNotEmpty() && e.usesRightContext) e.setRightContext(right.take(RIGHT_CONTEXT))
            e.convert(left.takeLast(LEFT_CONTEXT), reading, max = MAX_CANDIDATES).candidates
        }

    /** 最後にエンジンに入れたユーザー辞書の語 (同じなら入れ直さない)。専用スレッドからだけ触る */
    private var sentForms: List<UserDictionary.Form>? = null

    /** ユーザー辞書の語を変換の網に入れ直す (待たずに戻る。開く前に呼んでも、開いた後に入る) */
    fun setUserWords(forms: List<UserDictionary.Form>) {
        try {
            executor.execute {
                val e = engine ?: return@execute
                if (forms == sentForms) return@execute
                val n = try {
                    e.setUserWords(forms)
                } catch (t: Exception) {
                    Log.w(TAG, "ユーザー辞書を入れられませんでした: $t")
                    return@execute
                }
                sentForms = forms
                Log.i(TAG, "ユーザー辞書: ${forms.size} 形のうち $n 形を入れました")
            }
        } catch (_: RejectedExecutionException) {
            // 閉じた後 (IME の終わり) は何もしない
        }
    }

    /** 予測: 読みが [prefix] で始まる辞書の語 (よく使う順) を引いて結果を待つ (メインスレッド以外から呼ぶ)。まだ開けていないときは空 */
    fun completeNow(prefix: String, max: Int): List<String> = call(emptyList()) { e -> e.complete(prefix, max) }

    // ---- 組み立てた語の判定 ([UnknownWordSync]) ----

    override fun judge(block: (WordJudge) -> Unit) {
        try {
            executor.execute {
                val e = engine ?: return@execute
                val t0 = System.nanoTime()
                try {
                    block(e)
                } catch (t: Exception) {
                    Log.w(TAG, "組み立てた語を調べられませんでした: $t")
                }
                if (BuildConfig.DEBUG) Log.d(TAG, "組み立てた語の判定 (%.1f ms)".format((System.nanoTime() - t0) / 1e6))
            }
        } catch (_: RejectedExecutionException) {
            // 閉じた後 (IME の終わり) は何もしない
        }
    }

    // ---- AI 学習 ([AiLearningSync]) ----

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    override fun submit(block: (AiLearner) -> Unit) {
        try {
            executor.execute {
                val e = engine ?: return@execute
                val t0 = System.nanoTime()
                try {
                    block(e)
                } catch (t: Exception) {
                    Log.w(TAG, "AI 学習の処理ができませんでした: $t")
                }
                if (BuildConfig.DEBUG) Log.d(TAG, "AI 学習の処理 (%.1f ms)".format((System.nanoTime() - t0) / 1e6))
            }
        } catch (_: RejectedExecutionException) {
            // 閉じた後 (IME の終わり) は何もしない
        }
    }

    override fun <T : Any> await(block: (AiLearner) -> T?): T? = call(null) { e -> block(e) }

    override fun postMain(block: () -> Unit) {
        mainHandler.post(block)
    }

    /** 専用のスレッドで [block] を動かして結果を待つ。まだ開けていない・時間切れ・閉じた後のときは [default] */
    private fun <T> call(default: T, timeoutMs: Long = 2000, block: (KkcEngine) -> T): T {
        val future = try {
            executor.submit<T> {
                val e = engine ?: return@submit default
                block(e)
            }
        } catch (_: RejectedExecutionException) {
            // 閉じた後 (IME の終わり)。裏のスレッドの予測は、終わりと重なるとここに来ることがある
            return default
        }
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (t: Exception) {
            Log.w(TAG, "変換できませんでした: $t")
            future.cancel(false)
            default
        }
    }

    fun close() {
        executor.execute {
            engine?.close()
            engine = null
            isReady = false
        }
        executor.shutdown()
    }

    internal companion object {
        /**
         * 1 位だけを求める変換。空のときだけ、候補を [RETRY_CANDIDATES] 個まで求めて 1 回だけやり直す
         * (エンジンは、小さい数の読みで数字のほかの候補が少ないと数字を捨てるので、1 個だけ求めると「ぜろ」が空になることがある)。
         * [prepare] は打ったキーの並びと右の文脈をエンジンに渡す処理。変換 1 回で消えるので、変換のたびに呼ぶ
         */
        fun convertTop(prepare: () -> Unit, convert: (max: Int) -> KkcEngine.Result): KkcEngine.Result {
            prepare()
            val r = convert(1)
            if (r.candidates.isNotEmpty()) return r
            prepare()
            return convert(RETRY_CANDIDATES)
        }

        /** 変換の結果の 1 位を文節に分ける。語の区切りが 1 位の表記と合わなければ全体で 1 文節、候補が無ければ空 */
        fun phrasesOf(reading: String, r: KkcEngine.Result, posClass: (Int) -> Char): List<Phrase> {
            val top = r.candidates.firstOrNull() ?: return emptyList()
            val seg = r.segments
            val words = Phrases.words(reading, top, seg.ends, seg.lens, seg.lids, seg.rids) ?: return listOf(Phrase(reading, top))
            return Phrases.group(words, posClass)
        }

        private const val TAG = "ShitateEngine"

        /** 変換に使う左の文脈 (カーソルの前の文) と右の文脈 (後ろの文) の字数 */
        const val LEFT_CONTEXT = 40
        private const val RIGHT_CONTEXT = 80

        /** 文節の候補の数 */
        const val MAX_CANDIDATES = 100

        /** [convertTop] でやり直すときに求める候補の数 */
        private const val RETRY_CANDIDATES = 10

        private val posClass: (Int) -> Char by lazy { Phrases.classOf(KkcEngine.posClasses) }
    }
}
