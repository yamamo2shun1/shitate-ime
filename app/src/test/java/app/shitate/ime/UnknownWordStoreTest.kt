package app.shitate.ime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.shitate.ime.backup.RestoreTransaction
import app.shitate.ime.conversion.Learning
import app.shitate.ime.conversion.UserDictionary
import app.shitate.ime.conversion.UserDictionary.Pos
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** 組み立てた語の登録と、登録した語を消したときに学習からも消えること (再起動しても戻らないこと) */
class UnknownWordStoreTest {
    private inner class Ops : RestoreTransaction.FileOps() {
        val unwritable = HashSet<String>()
        val unreadable = HashSet<String>()
        /** 置き換えたか消したファイル */
        val written = ArrayList<String>()
        override fun read(file: File): ByteArray = if (file.name in unreadable) throw IOException("EIO") else super.read(file)
        override fun move(from: File, to: File) {
            if (to.name in unwritable) throw IOException("書けない")
            written.add(to.name)
            super.move(from, to)
        }
        override fun delete(file: File) {
            written.add(file.name)
            super.delete(file)
        }
    }

    private lateinit var dir: File
    private lateinit var ops: Ops
    private val prefs = BackupStoreTest.Prefs()
    private val context: Context by lazy {
        object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
    }

    private fun Any.setField(name: String, value: Any?) = javaClass.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    private fun restart() {
        for (store in listOf(LearningStore, UserDictionaryStore)) store.setField("cached", null)
        UserDictionaryStore.setField("unread", false)
        LearningStore.setField("dirty", false)
        AppFiles.setField("transaction", null)
        AppFiles.restoreTransaction(context)
    }

    @Before fun setUp() {
        dir = Files.createTempDirectory("unknownword").toFile()
        ops = Ops()
        AppFiles.ops = ops
        restart()
    }

    @After fun tearDown() {
        for (store in listOf(LearningStore, UserDictionaryStore)) store.setField("cached", null)
        UserDictionaryStore.setField("unread", false)
        LearningStore.setField("dirty", false)
        AppFiles.setField("transaction", null)
        AppFiles.ops = RestoreTransaction.FileOps()
        dir.deleteRecursively()
    }

    private val reading = "きらぼしがくえん"
    private val word = "煌星学園"
    private fun learn() = UnknownWordStore.learn(context, reading, word)
    private val dictionary get() = UserDictionaryStore.get(context)
    private val learning get() = LearningStore.get(context)
    private fun record(vararg words: Pair<String, String>) {
        LearningStore.update(learning) { l -> for ((r, s) in words) l.record(r, s, 20000) }
        assertTrue(LearningStore.save(context))
    }
    private fun refused(action: () -> Unit): IOException {
        try { action() } catch (e: IOException) { return e }
        fail("断らなかった"); throw AssertionError()
    }

    @Test fun secondTimeRegisters() {
        assertFalse(learn())
        restart()
        assertTrue("1 回目は数えるだけで、すぐ保存する", learning.isPending(reading, word))
        assertTrue(dictionary.isEmpty)
        assertTrue(learn())
        assertFalse("続けて届いた同じ語の結果では、もう登録しない", learn())
        restart()
        assertEquals(listOf(UserDictionary.Entry(reading, word, Pos.NOUN, UserDictionary.UNKNOWN_PACK, auto = true)), dictionary.entries)
        assertTrue(learning.isEmpty)
    }

    @Test fun knownWordsAreNotCounted() {
        dictionary.add(reading, word, Pos.PERSON, "")
        UserDictionaryStore.save(context)
        assertFalse(learn())
        assertTrue(learning.isEmpty)
        assertEquals(Pos.PERSON, dictionary.entries.single().pos)
        record("はくおうりゅう" to "珀桜龍")
        repeat(3) { assertFalse(UnknownWordStore.learn(context, "はくおうりゅう", "珀桜龍")) }
        assertEquals(1, dictionary.size)
        // 数えた後に手で登録した: 数えかけも消える
        assertFalse(UnknownWordStore.learn(context, "ぎんろう", "銀狼"))
        dictionary.add("ぎんろう", "銀狼", Pos.NOUN, "")
        UserDictionaryStore.save(context)
        assertFalse(UnknownWordStore.learn(context, "ぎんろう", "銀狼"))
        assertEquals(emptyList<Pair<String, String>>(), learning.pendingWords())
    }

    @Test fun failedRegistrationKeepsTheCount() {
        learn()
        ops.unwritable.add("userdict.tsv")
        assertFalse(learn())
        assertTrue(dictionary.isEmpty)
        assertTrue(learning.isPending(reading, word))
        ops.unwritable.clear()
        assertTrue(learn())
        for (file in listOf("learning.tsv", "userdict.tsv")) {
            restart()
            ops.unreadable.add(file)
            repeat(2) { assertFalse(UnknownWordStore.learn(context, "ぎんろう", "銀狼")) }
            ops.unreadable.clear()
            restart()
            assertFalse(learning.isPending("ぎんろう", "銀狼"))
        }
    }

    /** 自動で登録した「煌星学園」と、手で登録した「煌星学園に」があり、どちらも選んで覚えている */
    private fun registered() {
        learn()
        learn()
        dictionary.add(reading + "に", word + "に", Pos.NOUN, UserDictionary.UNKNOWN_PACK)
        UserDictionaryStore.save(context)
        record(reading to "きら星学園", reading to word, reading + "を" to word + "を", reading + "に" to word + "に", reading + "には" to word + "には")
        ops.written.clear()
    }

    private fun auto() = dictionary.entries.single { it.auto }
    private fun assertLearned(vararg expected: String) {
        val all = listOf("", "を", "に", "には").flatMap { learning.surfaces(reading + it) }
        assertEquals(expected.toSet(), all.toSet())
    }

    @Test fun removingTheWordForgetsItBeforeTheDictionaryIsWritten() {
        val removals = listOf<() -> Unit>(
            { dictionary.remove(auto()) },
            { dictionary.removePack(UserDictionary.UNKNOWN_PACK, withWords = true) },
            { dictionary.replace(auto(), "べつのよみ", word, Pos.NOUN) },
            { dictionary.replace(auto(), reading, "別の表記", Pos.NOUN) },
        )
        removals.forEachIndexed { i, remove ->
            registered()
            remove()
            UserDictionaryStore.save(context)
            assertEquals("$i", listOf("learning.tsv", "userdict.tsv"), ops.written.filter { it.endsWith(".tsv") }.distinct())
            restart()
            assertLearned("きら星学園", word + "に", word + "には")
            assertFalse(dictionary.contains(UserDictionary.Entry(reading, word)))
            dictionary.clear()
            UserDictionaryStore.save(context)
            LearningStore.clear(context)
        }
    }

    @Test fun manualWordsKeepTheirLearning() {
        registered()
        dictionary.move(dictionary.entries, "")
        UserDictionaryStore.save(context)
        restart()
        dictionary.clear()
        ops.written.clear()
        UserDictionaryStore.save(context)
        assertFalse("学習は書き直さない", "learning.tsv" in ops.written)
        restart()
        assertLearned("きら星学園", word, word + "を", word + "に", word + "には")
    }

    @Test fun nothingIsRemovedWhenTheLearningCannotBeSaved() {
        for (unreadable in listOf(false, true)) {
            registered()
            if (unreadable) {
                restart()
                ops.unreadable.add("learning.tsv")
            } else ops.unwritable.add("learning.tsv")
            dictionary.remove(auto())
            assertTrue(refused { UserDictionaryStore.save(context) }.message!!.contains("学習"))
            assertTrue(auto().word == word)
            ops.unwritable.clear()
            ops.unreadable.clear()
            restart()
            assertEquals(word, auto().word)
            assertLearned("きら星学園", word, word + "を", word + "に", word + "には")
            // もう一度消せばやり直せる
            dictionary.remove(auto())
            UserDictionaryStore.save(context)
            restart()
            assertLearned("きら星学園", word + "に", word + "には")
            dictionary.clear()
            UserDictionaryStore.save(context)
            LearningStore.clear(context)
        }
    }

    @Test fun learningComesBackWhenTheDictionaryCannotBeSaved() {
        registered()
        val before = learning.serialize()
        ops.unwritable.add("userdict.tsv")
        dictionary.remove(auto())
        refused { UserDictionaryStore.save(context) }
        assertEquals(word, auto().word)
        assertEquals(before, learning.serialize())
        ops.unwritable.clear()
        restart()
        assertEquals(word, auto().word)
        assertEquals(before, learning.serialize())
    }

    @Test fun settingsAndResetChangeTheVersion() {
        assertTrue(LearningStore.learnsUnknownWords(context))
        val changes = listOf<() -> Unit>(
            { LearningStore.setUnknownWordsOn(context, false) }, { LearningStore.setUnknownWordsOn(context, true) },
            { LearningStore.setEnabled(context, false) }, { LearningStore.clear(context) }, { LearningStore.replace(Learning()) },
        )
        for (change in changes) {
            val before = LearningStore.version
            change()
            assertTrue(LearningStore.version > before)
        }
        assertTrue(LearningStore.isUnknownWordsOn(context))
        assertFalse("変換の学習を切っていれば覚えない", LearningStore.learnsUnknownWords(context))
    }
}
