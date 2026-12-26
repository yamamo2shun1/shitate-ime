package app.shitate.ime.backup

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import java.io.File
import java.io.IOException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.NoSuchFileException

/** 復元が「全部置き換わるか、まったく変わらないか」になるかを、ディスクの操作と設定の保存の 1 つずつで失敗・停止させて確かめる */
class RestoreTransactionTest {
    private enum class Fault { NONE, FAIL, STOP_BEFORE, STOP_AFTER }

    /** 操作を数え、[at] 番目で [fault] を起こす。[lasting] ならその後の操作もすべて失敗する */
    private class Disk {
        var count = 0
        var at = -1
        var fault = Fault.NONE
        var lasting = false
        /** プロセスが止まった (この後は何も変えられない) */
        var stopped = false
        val log = ArrayList<String>()

        fun arm(at: Int, fault: Fault, lasting: Boolean = false) {
            count = 0; this.at = at; this.fault = fault; this.lasting = lasting; stopped = false; log.clear()
        }

        fun disarm() = arm(-1, Fault.NONE)

        /** [half]: 途中まで書けて止まったときの跡 */
        fun op(name: String, half: () -> Unit = {}, action: () -> Unit) {
            if (stopped) throw IOException("止まっている")
            val i = count++
            log.add(name)
            val hit = i == at || (lasting && at in 0..i)
            if (hit && fault == Fault.FAIL) throw IOException("失敗 $i $name")
            if (hit && fault == Fault.STOP_BEFORE) { stopped = true; half(); throw IOException("停止 $i $name") }
            action()
            if (hit && fault == Fault.STOP_AFTER) { stopped = true; throw IOException("停止 $i $name") }
        }
    }

    private val windows = File.separatorChar == '\\'

    /** 差し込んだものではない、本物のディスクの操作の失敗 ([reset] から後)。テストが失敗したらメッセージに出す */
    private val realErrors = LinkedHashSet<String>()

    @get:Rule val showRealErrors = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() = try {
                base.evaluate()
            } catch (t: Throwable) {
                throw if (realErrors.isEmpty()) t else AssertionError("${t.message}\n本物のディスクの失敗: $realErrors", t)
            }
        }
    }

    /**
     * 本物のディスクの操作。Windows では、ほかのプログラム (ウイルス対策など) が一瞬開いているだけで、
     * 名前の変更や削除が失敗するので、合わせて 1 秒ほど試し直す
     */
    private fun real(name: String, action: () -> Unit) {
        var wait = 1L
        while (true) {
            try {
                return action()
            } catch (e: FileSystemException) {
                realErrors.add("$name: $e")
                if (!windows || e is NoSuchFileException || wait > 512) throw e
                Thread.sleep(wait)
                wait *= 2
            }
        }
    }

    /** 読み取りが失敗する・有無が分からないファイル (「フォルダー/名前」) */
    private val unreadable = HashSet<String>()
    private val unknown = HashSet<String>()

    private inner class FakeOps(private val disk: Disk) : RestoreTransaction.FileOps() {
        private fun name(f: File) = if (f.parentFile == dir) f.name else "${f.parentFile.name}/${f.name}"
        override fun read(file: File) = if (name(file) in unreadable) throw IOException("EIO") else super.read(file)
        override fun exists(file: File) = if (name(file) in unknown) throw IOException("有無が分からない") else super.exists(file)
        override fun write(file: File, text: ByteArray) =
            disk.op("write ${file.parentFile.name}/${file.name}", { file.writeBytes(text.copyOf(text.size / 2)) }) { super.write(file, text) }
        override fun move(from: File, to: File) = disk.op("move ${from.parentFile.name}/${from.name}") { real("move ${from.name}") { super.move(from, to) } }
        override fun delete(file: File) = disk.op("delete ${file.name}") { real("delete ${file.name}") { super.delete(file) } }
        override fun syncDir(dir: File) = disk.op("sync ${dir.name}") { }
    }

    /** SharedPreferences と同じく、保存の成否によらずメモリはすぐ変わる */
    private class FakeSettings(private val disk: Disk) : RestoreTransaction.Settings {
        var memory: Map<String, Any> = emptyMap()
        var stored: Map<String, Any> = emptyMap()
        /** 書けているのに false を返す回数 */
        var falseThoughStored = 0

        override fun current() = memory
        override fun write(values: Map<String, Any>): Boolean { memory = values; return flush() }
        override fun flush(): Boolean {
            try {
                disk.op("settings") { stored = memory }
            } catch (e: IOException) {
                return false
            }
            return falseThoughStored-- <= 0
        }
    }

    private lateinit var dir: File
    private val disk = Disk()
    private val settings = FakeSettings(disk)

    // a: 両方にある、b: 元だけにある、c: 新しいほうだけにある、d: どちらにも無い
    private val oldFiles = mapOf("a" to "旧a\n", "b" to "旧b\n")
    private val newFiles = mapOf("a" to "新a\n", "b" to null, "c" to "新c\n", "d" to null)
    private val oldSettings = mapOf("theme" to "暗\t\\い\n", "learning" to false, "height" to 110, "ignore" to 1L)
    private val newSettings = mapOf("theme" to "light", "sound" to true, "ignore" to 1234567890123L)

    private val oldState get() = oldFiles to (oldSettings as Map<String, Any>)
    private val newState get() = newFiles.filterValues { it != null } to (newSettings as Map<String, Any>)

    /** ディスクにあるもの (プロセスを作り直したときに見えるもの) */
    private fun stored() = dir.listFiles()!!.filter { it.isFile }.associate { it.name to it.readText() } to settings.stored

    private fun reset() {
        dir.listFiles()!!.forEach { real("reset ${it.name}") { if (!it.deleteRecursively()) throw FileSystemException(it.path) } }
        oldFiles.forEach { (n, t) -> File(dir, n).writeText(t) }
        settings.memory = oldSettings; settings.stored = oldSettings; settings.falseThoughStored = 0
        disk.disarm()
        realErrors.clear()
    }

    private fun transaction() = RestoreTransaction(dir, settings, FakeOps(disk))

    /** プロセスの作り直し: 設定のメモリはディスクから読み直す */
    private fun restart(): RestoreTransaction { settings.memory = settings.stored; return transaction().also { it.start() } }

    private fun marker() = File(dir, "${RestoreTransaction.DIR}/${RestoreTransaction.MARKER}")
    private fun work() = File(dir, RestoreTransaction.DIR)

    private fun restoreFails(t: RestoreTransaction) = try { t.run(newFiles, newSettings); false } catch (e: IOException) { true }

    /** 何も起きないときの操作の並び */
    private fun steps(): List<String> { reset(); transaction().run(newFiles, newSettings); return disk.log.toList() }

    /**
     * 作業フォルダーが片付いている。Windows では、開かれているファイルを消せずに残ることがあるので、
     * 印がもう無ければ、アプリと同じく次の起動の片付けに任せて確かめる (ほかでは、残っていれば失敗)
     */
    private fun assertCleanedUp(message: String = "") {
        if (windows && work().exists() && !marker().exists()) real("clean up") {
            transaction().start()
            if (work().exists()) throw FileSystemException(work().path)
        }
        assertFalse(message, work().exists())
    }

    private fun assertRecovered(message: String, t: RestoreTransaction) {
        assertFalse(message, t.pending)
        assertEquals(message, oldState, stored())
        assertEquals(message, oldSettings, settings.memory)
        assertCleanedUp(message)
    }

    @Before fun setUp() { dir = Files.createTempDirectory("restore").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    @Test fun replacesEverything() {
        reset()
        val t = transaction()
        t.start()
        t.run(newFiles, newSettings)
        assertEquals(newState, stored())
        assertCleanedUp()
        // 続けてもう一度戻せる
        t.run(oldFiles + ("c" to null), oldSettings)
        assertEquals(oldState, stored())
    }

    @Test fun anySingleFailureKeepsOldState() {
        val steps = steps()
        val commit = steps.indexOf("delete ${RestoreTransaction.MARKER}")
        for (i in steps.indices) {
            reset()
            disk.arm(i, Fault.FAIL)
            val t = transaction()
            val failed = restoreFails(t)
            disk.disarm()
            assertEquals("$i ${steps[i]}", i <= commit, failed)
            if (failed) assertRecovered("$i ${steps[i]}", t) else assertEquals(newState, stored())
        }
    }

    @Test fun stoppingAnywhereEndsInOldOrNewState() {
        val steps = steps()
        val commit = steps.indexOf("delete ${RestoreTransaction.MARKER}")
        for (fault in listOf(Fault.STOP_BEFORE, Fault.STOP_AFTER)) for (i in steps.indices) {
            reset()
            disk.arm(i, fault)
            restoreFails(transaction())
            disk.disarm()
            restart()
            val done = i > commit || (i == commit && fault == Fault.STOP_AFTER)
            assertEquals("$fault $i ${steps[i]}", if (done) newState else oldState, stored())
            assertCleanedUp()
        }
    }

    @Test fun stoppingAgainWhileRecoveringStillEndsInOldState() {
        val steps = steps()
        val commit = steps.indexOf("delete ${RestoreTransaction.MARKER}")
        var tried = 0
        for (i in 0..commit) for (fault in listOf(Fault.STOP_BEFORE, Fault.STOP_AFTER)) {
            var j = 0
            while (true) {
                reset()
                disk.arm(i, Fault.STOP_BEFORE)
                restoreFails(transaction())
                disk.arm(j, fault)
                restart()
                val hit = disk.stopped
                disk.disarm()
                val t = restart()
                assertRecovered("$i ${steps[i]} / $fault $j", t)
                if (!hit) break
                j++; tried++
            }
        }
        assertTrue("$tried", tried > 50)
    }

    /** 新しい設定が書けているのに false が返り、その後の書き込みがすべて失敗しても、元に戻す印と控えが残る */
    @Test fun falseThoughStoredThenNothingWritable() {
        val at = steps().indexOf("settings")
        for (restartFirst in listOf(false, true)) {
            reset()
            settings.falseThoughStored = 1
            disk.arm(at + 1, Fault.FAIL, lasting = true)
            val t = transaction()
            assertTrue(restoreFails(t))
            assertEquals("新しい設定が書けている", newSettings, settings.stored)
            assertEquals("メモリは元の値", oldSettings, settings.memory)
            assertTrue(t.pending)
            assertTrue(marker().exists())
            if (restartFirst) {
                // 書けないまま起動し直しても、控えを残して元の中身を読ませる
                val again = restart()
                assertTrue(again.pending)
                assertTrue(marker().exists())
                assertEquals(oldSettings, settings.memory)
                assertEquals("旧a\n", again.readable("a").readText())
            }
            disk.disarm()
            assertRecovered("$restartFirst", restart())
        }
    }

    @Test fun falseThoughStoredIsUndone() {
        steps()
        for (times in 1..3) {
            reset()
            settings.falseThoughStored = times
            val t = transaction()
            assertTrue(restoreFails(t))
            assertRecovered("$times", if (t.pending) t.also { assertTrue(it.recover()) } else t)
        }
    }

    @Test fun stoppingRightAfterFalseThoughStored() {
        val at = steps().indexOf("settings")
        reset()
        disk.arm(at, Fault.STOP_AFTER)
        assertTrue(restoreFails(transaction()))
        assertEquals(newSettings, settings.stored)
        disk.disarm()
        assertRecovered("", restart())
    }

    @Test fun whilePendingReadsOldAndRefusesWrites() {
        val at = steps().indexOf("settings")
        // ファイルをすべて置き換えた後で、設定の保存も元に戻すのもできなくなる
        reset()
        disk.arm(at, Fault.FAIL, lasting = true)
        val t = transaction()
        assertTrue(restoreFails(t))
        assertTrue(t.pending)
        assertEquals("新a\n", File(dir, "a").readText())
        assertEquals("旧a\n", t.readable("a").readText())
        assertEquals("旧b\n", t.readable("b").readText())
        assertFalse(t.readable("c").exists())
        assertFalse(t.readable("d").exists())
        for (action in listOf<() -> Unit>({ t.writable("a") }, { t.requireRecovered() }, { t.run(newFiles, newSettings) })) {
            try { action(); fail("断らなかった") } catch (e: IOException) { }
        }
        assertEquals("旧a\n", t.readable("a").readText())
        // 待っている間に変わった値 (履歴の除外時刻) は、同じプロセスでのやり直しでは消さない
        settings.memory = settings.memory + ("sound" to false)
        disk.disarm()
        assertEquals("旧a\n", t.writable("a").readText())
        assertFalse(t.pending)
        assertEquals(oldFiles, stored().first)
        assertEquals(oldSettings + ("sound" to false), settings.stored)
        t.run(newFiles, newSettings)
        assertEquals(newState, stored())
    }

    /** 印を読めない間は、元の中身と分かるもの (控え) だけを読ませ、読めるようになれば元に戻す */
    @Test fun unreadableMarkerHidesFilesOfUnknownOrigin() {
        val move = steps().indexOf("move new/c")
        reset()
        disk.arm(move, Fault.STOP_AFTER)
        restoreFails(transaction())
        disk.disarm()
        val text = marker().readText()
        for (broken in listOf("", text.dropLast(2), "file\tc\tmaybe\nend\n")) {
            marker().writeText(broken)
            val t = restart()
            assertTrue(t.pending)
            assertEquals("旧a\n", t.readable("a").readText())
            assertTrue("新しい c がある", File(dir, "c").exists())
            for (action in listOf<() -> Unit>({ t.readable("c") }, { t.readable("d") }, { t.writable("a") }, { t.run(newFiles, newSettings) })) {
                try { action(); fail("断らなかった") } catch (e: IOException) { }
            }
            marker().writeText(text)
            assertFalse("同じプロセスでも、読めるようになれば戻る", t.readable("c").exists())
            if (broken == "") assertRecovered(broken, t)
            // 次の回のために、もう一度止まった跡を作る
            reset(); disk.arm(move, Fault.STOP_AFTER); restoreFails(transaction()); disk.disarm()
        }
    }

    @Test fun failureToDeleteMarkerIsNotCompleted() {
        val at = steps().indexOf("delete ${RestoreTransaction.MARKER}")
        reset()
        disk.arm(at, Fault.FAIL, lasting = true)
        val t = transaction()
        assertTrue(restoreFails(t))
        assertTrue(t.pending)
        assertTrue(marker().exists())
        disk.disarm()
        assertRecovered("", restart())
    }

    /** 印を消した後のフォルダーの同期の失敗: 復元は成立していて、元に戻さず、控えの片付けだけを後に回す */
    @Test fun failureToSyncAfterCompletionKeepsNewState() {
        val at = steps().indexOf("delete ${RestoreTransaction.MARKER}")
        reset()
        disk.arm(at + 1, Fault.FAIL, lasting = true)
        val t = transaction()
        t.run(newFiles, newSettings)
        assertFalse(t.pending)
        assertEquals(newState, stored())
        assertFalse(marker().exists())
        assertTrue("控えを残す", File(work(), "old/a").exists())
        disk.disarm()
        restart()
        assertEquals(newState, stored())
        assertCleanedUp()
    }

    // ---- 読めない・有無が分からないファイル

    /** 元のファイルを読めないときは、控えを書く代わりに、印を書いた後で元のファイルそのものを移す */
    @Test fun unreadableOriginalsAreMovedAsideAfterTheMarker() {
        unreadable.addAll(listOf("a", "b"))
        val steps = steps()
        assertEquals(newState, stored())
        assertTrue(steps.none { it == "write old/a" || it == "write old/b" })
        val marker = steps.indexOf("move ${RestoreTransaction.DIR}/${RestoreTransaction.MARKER}.tmp")
        val aside = steps.indexOf("move ${dir.name}/a")
        val placed = steps.indexOf("move new/a")
        assertTrue("$steps", marker in 0 until aside && aside < placed)
        assertTrue("移したことを確定させてから置く: $steps", steps.subList(aside, placed).containsAll(listOf("sync old", "sync ${dir.name}")))
    }

    @Test fun unreadableOriginalsSurviveAnyFailureOrStop() {
        unreadable.addAll(listOf("a", "b"))
        val steps = steps()
        val commit = steps.indexOf("delete ${RestoreTransaction.MARKER}")
        for (fault in listOf(Fault.FAIL, Fault.STOP_BEFORE, Fault.STOP_AFTER)) for (i in steps.indices) {
            reset()
            disk.arm(i, fault)
            restoreFails(transaction())
            disk.disarm()
            restart()
            val done = i > commit || (i == commit && fault == Fault.STOP_AFTER)
            assertEquals("$fault $i ${steps[i]}", if (done) newState else oldState, stored())
            assertCleanedUp()
        }
    }

    /** 控えがあるか確かめられない間は、戻し終えたとみなさず、印と控えを残して読み書きを断る */
    @Test fun unknownBackupIsNotTakenForRecovered() {
        unreadable.add("a")
        val steps = steps()
        for (stop in listOf("move ${dir.name}/a", "move new/a", "settings")) {
            reset()
            disk.arm(steps.indexOf(stop), Fault.STOP_AFTER)
            restoreFails(transaction())
            disk.disarm()
            unknown.add("old/a")
            val t = restart()
            assertTrue(stop, t.pending)
            assertTrue(stop, marker().exists())
            assertEquals(stop, "旧a\n", File(work(), "old/a").readText())
            for (action in listOf<() -> Unit>({ t.readable("a") }, { t.writable("a") }, { t.run(newFiles, newSettings) })) {
                try { action(); fail("断らなかった: $stop") } catch (e: IOException) { }
            }
            assertEquals("ほかは元の中身を読める", "旧b\n", t.readable("b").readText())
            unknown.clear()
            assertEquals(stop, "旧a\n", t.readable("a").readText())
            assertRecovered(stop, t)
        }
    }

    /** 控えが無くても、元の場所にあると確かめられなければ、戻し終えたとみなさない */
    @Test fun missingOriginalIsNotTakenForRecovered() {
        val steps = steps()
        reset()
        disk.arm(steps.indexOf("move new/a"), Fault.STOP_BEFORE)
        restoreFails(transaction())
        disk.disarm()
        File(work(), "old/a").delete()
        unknown.add("a")
        val t = restart()
        assertTrue(t.pending)
        try { t.readable("a"); fail("断らなかった") } catch (e: IOException) { }
        unknown.clear()
        assertEquals("旧a\n", t.readable("a").readText())
        assertRecovered("元の場所にある", t)
    }

    /** 控えを書けないとき・有無が分からないとき・普通のファイルでないときは、印を書く前に断る */
    @Test fun refusesBeforeTheMarker() {
        val steps = steps()
        fun refuses(message: String) {
            val t = transaction()
            assertTrue(message, restoreFails(t))
            assertTrue(message, disk.log.none { it.startsWith("move") })
            assertFalse(message, t.pending)
            disk.disarm()
        }
        reset()
        disk.arm(steps.indexOf("write old/a"), Fault.FAIL)
        refuses("控えを書けない")
        assertRecovered("控えを書けない", restart())
        for (name in newFiles.keys) {
            reset()
            unknown.add(name)
            refuses("有無が分からない $name")
            unknown.clear()
            assertRecovered("有無が分からない $name", restart())
        }
        reset()
        File(dir, "a").delete()
        File(dir, "a/中").mkdirs()
        refuses("フォルダー")
        assertTrue(File(dir, "a/中").isDirectory)
    }
}
