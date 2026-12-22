package app.shitate.ime.engine

import app.shitate.ime.conversion.Conversion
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
