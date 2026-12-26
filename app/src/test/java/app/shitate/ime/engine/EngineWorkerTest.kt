package app.shitate.ime.engine

import app.shitate.ime.conversion.Conversion
import app.shitate.ime.conversion.Phrase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * 終わり (IME の onDestroy) と変換の頼みが重なったときの [EngineWorker]。
 * ネイティブのエンジンは単体テストで開けないので、開けなかったとき (null) の形で試す
 */
class EngineWorkerTest {
    /**
     * 偽物のエンジン: 求めた候補の数 (max) ごとの結果を返す。打ったキーの並びと右の文脈は、本物と同じく変換 1 回で消える。
     * [EngineWorker.convertPhrases] と同じ組み立てで変換し、変換ごとの条件を [calls] に残す
     */
    private class FakeEngine(val results: Map<Int, KkcEngine.Result>) : Conversion.Converter {
        data class Call(val max: Int, val keys: String, val spanEnd: List<Int>, val right: String)

        val calls = ArrayList<Call>()
        private var pending = Call(0, "", emptyList(), "")

        override fun convertPhrases(left: String, reading: String, right: String, keys: String, spanEnd: IntArray): List<Phrase> {
            val r = EngineWorker.convertTop(
                prepare = { pending = Call(0, keys, spanEnd.toList(), right) },
                convert = { max ->
                    calls.add(pending.copy(max = max))
                    pending = Call(0, "", emptyList(), "")
                    results[max] ?: result()
                },
            )
            return EngineWorker.phrasesOf(reading, r) { '0' }
        }

        override fun convertSegment(left: String, reading: String, right: String): List<String> = emptyList()
    }

    private companion object {
        fun result(vararg candidates: String, ends: IntArray = IntArray(0), lens: IntArray = IntArray(0)) =
            KkcEngine.Result(candidates.toList(), KkcEngine.Segments(ends, lens), DoubleArray(5))
    }

    private fun FakeEngine.zero(): List<Phrase> = Conversion.phrasesFor(this, "", "ぜろ", "です", "zero", intArrayOf(2, 4))

    @Test fun convertsOnceWhenFirstTrySucceeds() {
        val e = FakeEngine(mapOf(1 to result("ゼロ", ends = intArrayOf(2), lens = intArrayOf(2)), 10 to result("零")))
        assertEquals(listOf(Phrase("ぜろ", "ゼロ")), e.zero())
        assertEquals(listOf(FakeEngine.Call(1, "zero", listOf(2, 4), "です")), e.calls)
    }

    @Test fun retriesOnceWithSameInputWhenEmpty() {
        // 標準のモデルの「ぜろ」: 1 位は「ゼロ」(2 字) でも、区切りの表記の長さは「0」の分の 1 で返る
        val e = FakeEngine(mapOf(10 to result("ゼロ", "〇", "零", ends = intArrayOf(2), lens = intArrayOf(1))))
        assertEquals(listOf(Phrase("ぜろ", "ゼロ")), e.zero())
        assertEquals(
            listOf(FakeEngine.Call(1, "zero", listOf(2, 4), "です"), FakeEngine.Call(10, "zero", listOf(2, 4), "です")),
            e.calls,
        )
    }

    @Test fun keepsReadingWhenRetryIsEmptyToo() {
        val e = FakeEngine(emptyMap())
        assertEquals(listOf(Phrase("ぜろ", "ぜろ")), e.zero())
        assertEquals(listOf(1, 10), e.calls.map { it.max })
    }

    /** 予測のスレッドから漏れた例外 */
    private val leaked = AtomicReference<Throwable?>()

    /** IME の予測のスレッドと同じもの (漏れた例外を [leaked] に残す) */
    private fun predictionThread(): ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "predictions").apply { setUncaughtExceptionHandler { _, t -> leaked.set(t) } }
    }

    private fun ExecutorService.awaitEnd() = assertTrue("予測のスレッドが終わらない", awaitTermination(10, TimeUnit.SECONDS))

    @Test fun callsAfterCloseReturnEmpty() {
        val worker = EngineWorker { null }
        worker.open()
        worker.close()
        assertEquals(emptyList<String>(), worker.completeNow("きょう", 5))
        assertTrue(worker.convertPhrases("", "きょう", "").isEmpty())
        assertTrue(worker.convertSegment("", "きょう", "").isEmpty())
        worker.setUserWords(emptyList())
    }

    @Test fun closeWhileWaitingDoesNotLeakException() {
        val engineBusy = CountDownLatch(1)
        val worker = EngineWorker { engineBusy.await(); null }
        worker.open()
        val predictions = predictionThread()
        val waiting = AtomicReference<Thread?>()
        val interrupted = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val phrases = AtomicReference<String?>()
        predictions.execute {
            waiting.set(Thread.currentThread())
            worker.completeNow("きょう", 5)
            interrupted.countDown()
            closed.await()
            phrases.set(Conversion.phrasesFor(worker, "", "きょう", "").joinToString("") { it.surface })
        }
        try {
            // エンジンの結果を待ち始めるまで待つ
            val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (waiting.get()?.state != Thread.State.TIMED_WAITING && System.nanoTime() < limit) Thread.sleep(1)
            predictions.shutdownNow()
            assertTrue(interrupted.await(5, TimeUnit.SECONDS))
            worker.close()
        } finally {
            closed.countDown()
            engineBusy.countDown()
        }
        predictions.awaitEnd()
        assertNull(leaked.get())
        assertEquals("きょう", phrases.get())
    }

    @Test fun closeRacingWithPredictionsDoesNotLeakException() {
        repeat(3000) { i ->
            val worker = EngineWorker { null }
            worker.open()
            val predictions = predictionThread()
            val started = CountDownLatch(1)
            predictions.execute {
                started.countDown()
                worker.completeNow("きょう", 5)
                Conversion.phrasesFor(worker, "", "きょう", "")
            }
            started.await()
            // 重なる時点を 0〜99 マイクロ秒でずらす
            val until = System.nanoTime() + i % 100 * 1000L
            while (System.nanoTime() < until) Thread.onSpinWait()
            predictions.shutdownNow()
            worker.close()
            predictions.awaitEnd()
            assertNull("$i 回目", leaked.get())
        }
    }
}
