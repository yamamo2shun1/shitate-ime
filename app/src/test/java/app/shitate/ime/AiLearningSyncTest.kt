package app.shitate.ime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.shitate.ime.backup.RestoreTransaction
import app.shitate.ime.conversion.AiLearningData
import app.shitate.ime.engine.AiLearner
import app.shitate.ime.engine.AiLearningSync
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** AI 学習の順番 ([AiLearningSync]) と保存 ([AiLearningStore])。エンジンは偽物で、専用のスレッドとメインスレッドの進みを 1 つずつ動かす */
class AiLearningSyncTest {
    /** 偽物のエンジン: 学ぶたびに、モデルの分と表の頭の値を 1/8 ずつ増やす。「×」は学べない */
    private class FakeLearner : AiLearner {
        var state: Pair<Float, Float>? = null
        var undo: Pair<Float, Float>? = null
        var loads = 0

        override fun aiLoad(data: AiLearningData?) { state = data?.let { it.model[0] to it.words[0] } ?: (0f to 0f); undo = null; loads++ }
        override fun aiOff() { state = null; undo = null }
        override fun aiLearn(left: String, reading: String, text: String): Boolean {
            if (text == "×") return false
            undo = state
            state = state!!.let { it.first + 0.125f to it.second + 0.125f }
            return true
        }
        override fun aiUndo(): Boolean { state = undo ?: return false; undo = null; return true }
        override fun aiExport() = state!!.let { (m, w) -> AiLearningData(1, floatArrayOf(m), FloatArray(AiLearningData.WORDS).also { it[0] = w }) }
    }

    private val learner = FakeLearner()

    /** 専用のスレッドとメインスレッドに積まれた処理 */
    private val engineQueue = ArrayDeque<(AiLearner) -> Unit>()
    private val mainQueue = ArrayDeque<() -> Unit>()
    private var timeout = false

    private val worker = object : AiLearningSync.Worker {
        override fun submit(block: (AiLearner) -> Unit) { engineQueue.add(block) }
        override fun <T : Any> await(block: (AiLearner) -> T?): T? {
            if (timeout) return null
            runEngine()
            return block(learner)
        }
        override fun postMain(block: () -> Unit) { mainQueue.add(block) }
    }

    private fun runEngine() { while (engineQueue.isNotEmpty()) engineQueue.removeFirst()(learner) }
    private fun runMain() { while (mainQueue.isNotEmpty()) mainQueue.removeFirst()() }
    private fun runAll() { while (engineQueue.isNotEmpty() || mainQueue.isNotEmpty()) { runEngine(); runMain() } }

    private lateinit var dir: File
    private lateinit var sync: AiLearningSync
    private val prefs = BackupStoreTest.Prefs()
    private val context: Context by lazy {
        object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
    }

    private fun Any.setField(name: String, value: Any?) = javaClass.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    private fun forgetMemory() {
        AiLearningStore.setField("cached", null)
        for (f in listOf("read", "failed", "dirty")) AiLearningStore.setField(f, false)
        LearningStore.setField("cached", null)
        AppFiles.setField("transaction", null)
    }

    /** プロセスの作り直し: 積まれた処理もメモリの中身も捨て、ファイルから始める */
    private fun restart() {
        forgetMemory()
        recreate()
    }

    /** IME だけの作り直し (同じプロセスなので、[AiLearningStore] の中身は残る) */
    private fun recreate() {
        engineQueue.clear()
        mainQueue.clear()
        sync = AiLearningSync(worker, object : AiLearningSync.Store {
            override val version get() = AiLearningStore.version
            override fun save(data: AiLearningData) = AiLearningStore.save(context, data).also { log() }
            override fun retry() { AiLearningStore.flush(context); log() }
            override fun discard() = AiLearningStore.discardUnsaved()
        })
        enter()
        runAll()
    }

    /** 入力欄に入る */
    private fun enter() = sync.sync(AiLearningStore.isEnabled(context)) { AiLearningStore.require(context) }

    private fun learn(text: String = "作製") = sync.learn("", "さくせい", text)

    /** ファイルにあるモデルの分と表の頭の値 (無ければ null) */
    private fun saved(): Pair<Float, Float>? =
        File(dir, "ai_learning.txt").takeIf { it.exists() }?.let { AiLearningData.parse(it.readText()) }?.let { it.model[0] to it.words[0] }

    /** 書き込みのたびに、ファイルにあった中身 (途中の中身も確かめる) */
    private val written = ArrayList<Pair<Float, Float>?>()
    private fun log() { written.add(if (File(dir, "ai_learning.txt").isDirectory) null else saved()) }

    /** ファイルへの書き込みを失敗させる (前の中身は残す) */
    private var failing = false
    private val ops = object : RestoreTransaction.FileOps() {
        override fun move(from: File, to: File) {
            if (failing && to.name == "ai_learning.txt") throw IOException("書けない (試し)")
            super.move(from, to)
        }
    }

    private val one = 0.125f to 0.125f
    private val two = 0.25f to 0.25f
    private val empty = 0f to 0f

    @Before fun setUp() {
        dir = Files.createTempDirectory("ailearning").toFile()
        AppFiles.ops = ops
        prefs.memory = hashMapOf("ai_learning" to true)
        restart()
    }

    @After fun tearDown() {
        forgetMemory()
        AppFiles.ops = RestoreTransaction.FileOps()
        dir.deleteRecursively()
    }

    @Test fun offByDefaultAndFollowsLearning() {
        prefs.memory = HashMap()
        assertFalse(AiLearningStore.isEnabled(context))
        AiLearningStore.setEnabled(context, true)
        assertTrue(AiLearningStore.isEnabled(context))
        LearningStore.setEnabled(context, false)
        assertFalse("変換の学習を切れば使わない", AiLearningStore.isEnabled(context))
        assertTrue("切り替えの値は変わらない", AiLearningStore.isOn(context))
    }

    @Test fun savesOnceForSeveralCommits() {
        val writes = AiLearningStore.writes
        learn(); learn()
        sync.save()
        runAll()
        assertEquals(two, saved())
        // 変わっていなければ書かない
        sync.save(); runAll()
        sync.finish()
        assertEquals(writes + 1, AiLearningStore.writes)
        restart()
        assertEquals(two, learner.state)
    }

    /** 保存した後に取り消し、起動し直すと、モデルと表の両方が確定前に戻っている */
    @Test fun undoAfterSaveSurvivesRestart() {
        learn(); sync.save(); runAll()
        val n = learn()!!
        sync.save(); runAll()
        assertEquals(two, saved())
        sync.undo(n)
        sync.save(); runAll()
        assertEquals(one, saved())
        restart()
        assertEquals(one, learner.state)
    }

    /** 取り出した中身が届く前に取り消し、すぐに欄を離れても、確定前のものになる */
    @Test fun undoWhileExportingDropsTheOldState() {
        learn(); sync.save(); runAll()
        val n = learn()!!
        sync.save()
        runEngine()                 // 取り消す前の中身を取り出した (まだ届いていない)
        sync.undo(n)
        sync.save()                 // 欄を離れた
        runMain()
        assertEquals("取り消す前の中身を書かない", one, saved())
        runAll()
        assertEquals(one, saved())
        restart()
        assertEquals(one, learner.state)
    }

    /** 学べた後に、保存する前に、学べない確定が続いても、前の分は保存する */
    @Test fun failedLearningKeepsTheUnsavedOne() {
        learn()
        val n = learn("×")!!
        sync.save(); runAll()
        assertEquals(one, saved())
        // 学べなかった確定を取り消しても、前の学習は消えない
        sync.undo(n); sync.save(); runAll()
        assertEquals(one, learner.state)
        assertEquals(one, saved())
    }

    @Test fun failedLearningWritesNothing() {
        val n = learn("×")!!
        sync.undo(n); sync.save(); runAll()
        assertNull(saved())
    }

    /** 取り出しの途中でリセットしても、古い中身を書かない。前の控えでも戻さない */
    @Test fun resetWhileExportingStaysEmpty() {
        val n = learn()!!
        sync.save()
        runEngine()
        AiLearningStore.clear(context)
        runAll()
        assertNull(saved())
        // エンジンに入れ直すまでは、学ばず、取り消さず、書かない
        assertNull(learn())
        sync.undo(n); sync.save(); runAll()
        assertNull(saved())
        enter(); runAll()
        assertEquals(empty, learner.state)
        sync.undo(n); sync.save(); runAll()
        assertEquals(empty, learner.state)
        assertNull("リセットの後に何も学んでいなければ書かない", saved())
        assertNotNull(learn())
        sync.save(); runAll()
        assertEquals(one, saved())
    }

    @Test fun restoreWhileExportingKeepsTheRestored() {
        val restored = AiLearningData(1, floatArrayOf(0.5f), FloatArray(AiLearningData.WORDS).also { it[0] = 0.5f })
        learn(); sync.save(); runEngine()
        File(dir, "ai_learning.txt").writeText(restored.serialize())
        AiLearningStore.replace(restored)
        runAll()
        sync.finish()
        assertEquals(0.5f to 0.5f, saved())
        enter(); runAll()
        assertEquals(0.5f to 0.5f, learner.state)
    }

    @Test fun finishSavesAndDropsLateExports() {
        learn(); sync.save(); runEngine()
        learn()
        sync.finish()
        assertEquals(two, saved())
        runAll()
        assertEquals("先に取り出した中身を後から書かない", two, saved())
        assertNull(learn())
        // 待ち切れなければ捨てる
        restart()
        learn(); timeout = true
        sync.finish()
        runAll()
        assertEquals(two, saved())
    }

    /** 切っても中身は残し、また使うと続きから */
    @Test fun turningOffKeepsTheData() {
        learn()
        AiLearningStore.setEnabled(context, false)
        enter(); runAll()
        assertNull(learner.state)
        assertNull(learn())
        assertEquals(one, saved())
        AiLearningStore.setEnabled(context, true)
        enter(); runAll()
        assertEquals(one, learner.state)
    }

    @Test fun enteringAnotherFieldKeepsTheEngineState() {
        val loads = learner.loads
        learn(); enter(); enter(); runAll()
        assertEquals(loads, learner.loads)
        assertEquals(one, learner.state)
    }

    /** 書けなければ、次の機会にまた書く */
    @Test fun failedWriteIsRetried() {
        val blocker = File(dir, "ai_learning.txt").apply { mkdir(); File(this, "x").writeText("x") }
        AiLearningStore.replace(null)
        enter(); learn(); sync.save(); runAll()
        blocker.deleteRecursively()
        sync.save(); runAll()
        assertEquals(one, saved())
    }

    /** B の保存だけ失敗し、B を取り消してから書き直すとき、途中の書き込みにも B を入れない */
    @Test fun retryAfterUndoNeverWritesTheUndone() {
        learn(); sync.save(); runAll()
        failing = true
        val b = learn()!!
        sync.save(); runAll()
        assertEquals("失敗しても前の中身は残る", one, saved())
        sync.undo(b)
        failing = false
        written.clear()
        sync.save()
        assertEquals("エンジンに聞く前には書かない", emptyList<Any>(), written)
        runAll()
        assertEquals(listOf(one), written)
        restart()
        assertEquals(one, learner.state)
    }

    /** 同じことを、欄を離れずに終わるとき・オフにするとき */
    @Test fun finishAfterUndoNeverWritesTheUndone() {
        for (off in listOf(false, true)) {
            File(dir, "ai_learning.txt").delete()
            restart()
            learn(); sync.save(); runAll()
            failing = true
            val b = learn()!!
            sync.save(); runAll()
            sync.undo(b)
            failing = false
            written.clear()
            if (off) { sync.sync(false) { null }; sync.save(); runAll() } else sync.finish()
            assertEquals(setOf(one), written.toSet())
        }
    }

    /** エンジンに新しい変更が無ければ、書けなかった中身を書き直す (オフにした後も) */
    @Test fun failedWriteIsRetriedWhenNothingChanged() {
        failing = true
        learn(); sync.save(); runAll()
        sync.sync(false) { null }; runAll()
        assertNull(saved())
        failing = false
        sync.save(); runAll()
        assertEquals(one, saved())
        // オフの間も失敗し続け、またオンにしたとき
        failing = true
        enter(); learn(); sync.save(); runAll()
        sync.sync(false) { null }; enter(); runAll()
        assertEquals(two, learner.state)
        failing = false
        sync.save(); runAll()
        assertEquals(two, saved())
    }

    /** 終わりにエンジンの中身を受け取れなければ、書けなかった中身は捨てる。同じプロセスで使い直しても、取り消した学習は戻らない */
    @Test fun timeoutNeverBringsBackTheUndone() {
        for (recreated in listOf(false, true)) {
            File(dir, "ai_learning.txt").delete()
            timeout = false
            restart()
            learn(); sync.save(); runAll()
            failing = true
            val b = learn()!!
            sync.save(); runAll()
            sync.undo(b); runAll()
            failing = false
            written.clear()
            timeout = true
            if (recreated) sync.finish() else sync.sync(false) { null }
            timeout = false
            sync.save(); runAll()
            assertEquals("オフの間", one, saved())
            if (recreated) recreate() else { enter(); runAll() }
            assertEquals("エンジンに入れ直した中身", one, learner.state)
            sync.save(); runAll()
            assertEquals(one, saved())
            assertTrue("途中の書き込み", written.all { it == one })
            // その後は、最後に書けた中身の続きから学べる
            learn(); sync.save(); runAll()
            assertEquals(two, saved())
        }
    }

    /** 入力先に確定できたときだけ、1 回学ぶ (全体の確定も文節の確定もこれを通る) */
    @Test fun learnsOnlyWhenCommitted() {
        val record = AiLearningSync.Record("", "さくせい", "作製")
        assertNull(sync.commitAndLearn(record) { false })
        assertEquals("学習を頼まない", 0, engineQueue.size)
        assertNull("学ばない確定も、確定はする", sync.commitAndLearn(null) { true })
        assertEquals(0, engineQueue.size)
        var commits = 0
        val n = sync.commitAndLearn(record) {
            assertEquals("確定してから頼む", 0, engineQueue.size)
            commits++
            true
        }
        assertNotNull(n)
        assertEquals(1, commits)
        assertEquals(1, engineQueue.size)
        runAll()
        assertEquals(one, learner.state)
        sync.undo(n!!); runAll()
        assertEquals(empty, learner.state)
    }

    /** 壊れたファイルは使わず、上書きもしない。リセットすれば空から使える */
    @Test fun brokenFileIsNeverReplaced() {
        val f = File(dir, "ai_learning.txt")
        f.writeText("壊れた中身")
        restart()
        assertTrue(AiLearningStore.unreadable(context))
        assertFalse(AiLearningStore.isEnabled(context))
        assertNull(learn())
        assertFalse(AiLearningStore.save(context, FakeLearner().apply { aiLoad(null) }.aiExport()))
        assertEquals("壊れた中身", f.readText())
        AiLearningStore.clear(context)
        assertFalse(f.exists())
        enter(); learn(); sync.save(); runAll()
        assertEquals(one, saved())
    }
}
