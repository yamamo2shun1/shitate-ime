package app.shitate.ime.engine

import android.content.res.AssetManager
import android.util.Log
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 変換エンジン ([KkcEngine]) を専用のスレッド 1 本で動かす窓口。
 *
 * エンジンは 1 つのスレッドから使う前提なので、開く・変換する・閉じるをすべてこのスレッドで行う。
 * 開くのには 1 秒ほどかかるので [open] は待たずに戻る。
 * [convert] は結果を待って返す (キーの順番どおりに処理するため)。まだ開けていない・時間切れのときは空を返す。
 */
class EngineWorker(private val assets: AssetManager) {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "kkc-engine") }
    private var engine: KkcEngine? = null   // 専用スレッドからだけ触る

    @Volatile var isReady: Boolean = false
        private set

    /** 変換に必要な情報。keys / spanEnd は打ったキーの並び (読みと長さが合うときだけ使う) */
    class Request(
        val leftContext: String,
        val kana: String,
        val rightContext: String,
        val keys: String,
        val spanEnd: IntArray,
    )

    fun open() {
        executor.execute {
            val t0 = System.nanoTime()
            engine = KkcEngine.open(assets)
            isReady = engine != null
            Log.i(TAG, if (isReady) "エンジンを開きました (%.0f ms)".format((System.nanoTime() - t0) / 1e6) else "エンジンを開けませんでした")
        }
    }

    fun convert(req: Request, max: Int = 20, timeoutMs: Long = 2000): List<String> {
        val future = executor.submit<List<String>> {
            val e = engine ?: return@submit emptyList()
            if (req.keys.isNotEmpty() && req.spanEnd.size == req.kana.length) e.setKeys(req.keys, req.spanEnd)
            if (req.rightContext.isNotEmpty() && e.usesRightContext) e.setRightContext(req.rightContext)
            val t0 = System.nanoTime()
            val r = e.convert(req.leftContext, req.kana, max)
            Log.d(TAG, "変換 ${req.kana} -> ${r.candidates.firstOrNull()} (%.1f ms)".format((System.nanoTime() - t0) / 1e6))
            r.candidates
        }
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (t: Exception) {
            Log.w(TAG, "変換できませんでした: $t")
            future.cancel(false)
            emptyList()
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
    }
}
