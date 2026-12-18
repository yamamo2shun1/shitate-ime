package app.shitate.ime.engine

import android.content.res.AssetManager
import android.os.Handler
import android.os.Looper
import android.util.Log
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
 * 変換は結果を待って返す (キーの順番どおりに処理するため)。まだ開けていない・時間切れのときは空を返す。
 */
class EngineWorker(private val assets: AssetManager) : Conversion.Converter {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "kkc-engine") }
    private var engine: KkcEngine? = null   // 専用スレッドからだけ触る

    @Volatile var isReady: Boolean = false
        private set

    fun open() {
        executor.execute {
            val t0 = System.nanoTime()
            engine = KkcEngine.open(assets)
            isReady = engine != null
            Log.i(TAG, if (isReady) "エンジンを開きました (%.0f ms)".format((System.nanoTime() - t0) / 1e6) else "エンジンを開けませんでした")
        }
    }

    /**
     * 読みを文として変換し、1 位の候補を文節に分ける。
     * keys / spanEnd は打ったキーの並び (読みと長さが合うときだけ使う)
     */
    override fun convertPhrases(left: String, reading: String, right: String, keys: String, spanEnd: IntArray): List<Phrase> =
        call(emptyList()) { e ->
            if (keys.isNotEmpty() && spanEnd.size == reading.length) e.setKeys(keys, spanEnd)
            if (right.isNotEmpty() && e.usesRightContext) e.setRightContext(right.take(RIGHT_CONTEXT))
            val t0 = System.nanoTime()
            val r = e.convert(left.takeLast(LEFT_CONTEXT), reading, max = 1)
            val top = r.candidates.firstOrNull() ?: return@call emptyList()
            val seg = r.segments
            val words = Phrases.words(reading, top, seg.ends, seg.lens, seg.lids, seg.rids)
            val phrases = if (words == null) listOf(Phrase(reading, top)) else Phrases.group(words, posClass)
            Log.d(TAG, "変換 $reading -> ${phrases.joinToString("|") { it.surface }} (%.1f ms)".format((System.nanoTime() - t0) / 1e6))
            phrases
        }

    /** 読みを 1 つの文節として変換した候補 (良い順) */
    override fun convertSegment(left: String, reading: String, right: String): List<String> =
        call(emptyList()) { e ->
            if (right.isNotEmpty() && e.usesRightContext) e.setRightContext(right.take(RIGHT_CONTEXT))
            e.convert(left.takeLast(LEFT_CONTEXT), reading, max = MAX_CANDIDATES).candidates
        }

    private val mainHandler = Handler(Looper.getMainLooper())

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

    /**
     * 予測: 読みが [prefix] で始まる辞書の語 (よく使う順) を引き、結果をメインスレッドで [onResult] に渡す (待たずに戻る)。
     * まだ開けていないときは空を渡す
     */
    fun complete(prefix: String, max: Int, onResult: (List<String>) -> Unit) {
        try {
            executor.execute {
                val r = try {
                    engine?.complete(prefix, max).orEmpty()
                } catch (t: Exception) {
                    Log.w(TAG, "予測できませんでした: $t")
                    emptyList()
                }
                mainHandler.post { onResult(r) }
            }
        } catch (_: RejectedExecutionException) {
            // 閉じた後 (IME の終わり) は何もしない
        }
    }

    /** 専用のスレッドで [block] を動かして結果を待つ。まだ開けていない・時間切れのときは [default] */
    private fun <T> call(default: T, timeoutMs: Long = 2000, block: (KkcEngine) -> T): T {
        val future = executor.submit<T> {
            val e = engine ?: return@submit default
            block(e)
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

    private companion object {
        const val TAG = "ShitateEngine"

        /** 変換に使う左の文脈 (カーソルの前の文) と右の文脈 (後ろの文) の字数 */
        const val LEFT_CONTEXT = 40
        const val RIGHT_CONTEXT = 80

        /** 文節の候補の数 */
        const val MAX_CANDIDATES = 100

        val posClass: (Int) -> Char by lazy { Phrases.classOf(KkcEngine.posClasses) }
    }
}
