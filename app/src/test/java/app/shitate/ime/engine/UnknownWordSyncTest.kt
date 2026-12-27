package app.shitate.ime.engine

import app.shitate.ime.conversion.UnknownWords
import app.shitate.ime.conversion.UnknownWords.Piece
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 判定の決まりと、遅れて届いた結果の扱い。偽のエンジンの答えは、PC で今の辞書を調べた結果に合わせる */
class UnknownWordSyncTest {
    private class FakeJudge(val dictionary: Set<String> = emptySet(), val candidates: Map<String, List<String>> = emptyMap()) : WordJudge {
        override fun hasWord(reading: String, surface: String) = surface in dictionary
        override fun candidatesOf(reading: String) = candidates[reading] ?: listOf("ほか")
    }

    /** 頼まれた判定と、メインスレッドに渡した結果を、呼ぶまで溜める */
    private class FakeWorker(var judge: WordJudge) : UnknownWordSync.Worker {
        val jobs = ArrayDeque<(WordJudge) -> Unit>()
        val results = ArrayDeque<() -> Unit>()
        override fun judge(block: (WordJudge) -> Unit) { jobs.add(block) }
        override fun postMain(block: () -> Unit) { results.add(block) }
        fun work() { while (jobs.isNotEmpty()) jobs.removeFirst()(judge) }
        fun deliver() { while (results.isNotEmpty()) results.removeFirst()() }
    }

    private class FakeStore : UnknownWordSync.Store {
        override var version = 1
        override var enabled = true
        val learned = ArrayList<String>()

        /** 登録したことにするか (false なら数えただけ) */
        var registers = true
        var notice: String? = null
        override fun learn(word: UnknownWords.Word): Boolean { learned.add(word.surface); return registers }
        override fun showNotice(word: UnknownWords.Word) { notice = word.surface }
        override fun hideNotice() { notice = null }
    }

    private fun word(vararg parts: String, version: Int = 1): UnknownWords.Word {
        val pieces = parts.map { val (r, s) = it.split('/'); Piece(r, s) }
        return UnknownWords.Word(pieces.joinToString("") { it.reading!! }, pieces.joinToString("") { it.surface }, pieces, version)
    }

    private val star = word("きら/煌", "ぼし/星", "がくえん/学園")

    @Test fun ordinarySequencesAreKnown() {
        val judge = FakeJudge(setOf("田中", "工事", "今日", "課長", "学園", "蒼海", "煌", "木蓮", "柊"))
        assertTrue(UnknownWordSync.isKnown(judge, word("たなか/田中", "こうじ/工事")))
        assertTrue(UnknownWordSync.isKnown(judge, word("きょう/今日", "かちょう/課長")))
        // 1 字の断片か、辞書に無い断片が入っていれば、組み立てた語
        assertFalse(UnknownWordSync.isKnown(judge, star))
        assertFalse(UnknownWordSync.isKnown(judge, word("ひいらぎ/柊", "もくれん/木蓮")))
        assertFalse(UnknownWordSync.isKnown(judge, word("きらぼし/煌星", "がくえん/学園")))
    }

    @Test fun dictionaryWordsAndReachableCandidatesAreKnown() {
        assertTrue(UnknownWordSync.isKnown(FakeJudge(setOf("煌星学園")), star))
        fun at(rank: Int) = FakeJudge(candidates = mapOf(star.reading to List(rank - 1) { "候補$it" } + star.surface))
        assertTrue(UnknownWordSync.isKnown(at(1), star))
        assertTrue(UnknownWordSync.isKnown(at(10), star))
        assertFalse(UnknownWordSync.isKnown(at(11), star))
        assertTrue("変換できないときは、分からないので覚えない", UnknownWordSync.isKnown(FakeJudge(candidates = mapOf(star.reading to emptyList())), star))
    }

    @Test fun unknownWordsReachTheStoreOnce() {
        val worker = FakeWorker(FakeJudge(setOf("田中", "工事")))
        val store = FakeStore()
        val sync = UnknownWordSync(worker, store)
        sync.request(listOf(star, word("たなか/田中", "こうじ/工事")))
        assertEquals("確定は待たせない", emptyList<String>(), store.learned)
        worker.work()
        assertEquals("覚えるのはメインスレッドで", emptyList<String>(), store.learned)
        worker.deliver()
        assertEquals(listOf("煌星学園"), store.learned)
    }

    /** 判定の前でも後でも、リセット・設定の切り替え・終わりを挟んだ結果は捨てる */
    @Test fun lateResultsAreDropped() {
        val changes = listOf<(FakeStore, UnknownWordSync) -> Unit>(
            { s, _ -> s.version++ },
            { s, _ -> s.enabled = false },
            { _, sync -> sync.finish() },
        )
        for (change in changes) for (worked in listOf(false, true)) {
            val worker = FakeWorker(FakeJudge())
            val store = FakeStore()
            val sync = UnknownWordSync(worker, store)
            sync.request(listOf(star))
            if (worked) worker.work()
            change(store, sync)
            worker.work()
            worker.deliver()
            assertEquals(emptyList<String>(), store.learned)
        }
        val worker = FakeWorker(FakeJudge())
        UnknownWordSync(worker, FakeStore()).apply { finish(); request(listOf(star)) }
        assertTrue(worker.jobs.isEmpty())
    }

    /** 知らせは、語を打った入力欄にいる間だけ。欄を離れても、登録はする */
    @Test fun noticeStaysInTheFieldOfTheWord() {
        fun start(): Triple<FakeWorker, FakeStore, UnknownWordSync> {
            val worker = FakeWorker(FakeJudge())
            val store = FakeStore()
            return Triple(worker, store, UnknownWordSync(worker, store).apply { request(listOf(star)) })
        }
        start().let { (worker, store, sync) ->
            worker.work()
            worker.deliver()
            assertEquals("煌星学園", store.notice)
            sync.changeField()
            assertEquals("出している間に欄が変わったら消す", null, store.notice)
        }
        // 判定の前・判定の後 (結果が届く前) に欄が変わった
        for (worked in listOf(false, true)) {
            val (worker, store, sync) = start()
            if (worked) worker.work()
            sync.changeField()
            worker.work()
            worker.deliver()
            assertEquals("登録はする", listOf("煌星学園"), store.learned)
            assertEquals(null, store.notice)
            // 移った先の欄で組み立てた語は知らせる
            sync.request(listOf(star))
            worker.work()
            worker.deliver()
            assertEquals("煌星学園", store.notice)
        }
        // 数えただけなら知らせない
        start().let { (worker, store, _) ->
            store.registers = false
            worker.work()
            worker.deliver()
            assertEquals(null, store.notice)
        }
    }
}
