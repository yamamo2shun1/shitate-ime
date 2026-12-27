package app.shitate.ime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.shitate.ime.backup.Backup
import app.shitate.ime.backup.RestoreTransaction
import app.shitate.ime.config.ConfigKind
import app.shitate.ime.config.UserConfig
import app.shitate.ime.config.UserTables
import app.shitate.ime.conversion.AiLearningData
import app.shitate.ime.conversion.Learning
import app.shitate.ime.conversion.UserDictionary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * 学習・辞書・定型文・履歴のファイルを読めないとき、空とみなして元のファイルを上書き・削除しないか。
 * 元のファイルは所定の場所に置いたまま、読み取りや有無の確認だけを失敗させる (書き込みと削除は本物なので、誤って保存すれば実際に消える)
 */
class UnreadableFilesTest {
    private inner class Ops : RestoreTransaction.FileOps() {
        /** 読み取りが失敗する・有無が分からない・消せないファイル (filesDir からの道) */
        val unreadable = HashSet<String>()
        val unknown = HashSet<String>()
        val undeletable = HashSet<String>()
        /** 有無の確認が、先頭のこの回数だけ失敗するファイル */
        val unknownFor = HashMap<String, Int>()
        /** 置き換えたか消したファイル */
        val changed = ArrayList<String>()
        /** 中身を読もうとしたファイル */
        val reads = ArrayList<String>()

        private fun name(f: File) = f.relativeTo(dir).invariantSeparatorsPath
        override fun read(file: File): ByteArray {
            reads.add(name(file))
            if (name(file) in unreadable) throw IOException("EIO")
            return super.read(file)
        }
        override fun exists(file: File): Boolean {
            val left = unknownFor[name(file)] ?: 0
            if (left > 0) unknownFor[name(file)] = left - 1
            if (left > 0 || name(file) in unknown) throw IOException("有無が分からない")
            return super.exists(file)
        }
        override fun move(from: File, to: File) { changed.add(name(to)); super.move(from, to) }
        override fun delete(file: File) {
            changed.add(name(file))
            if (name(file) in undeletable) throw IOException("消せない")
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

    private fun forgetMemory() {
        for (store in listOf(LearningStore, AiLearningStore, UserDictionaryStore, PhraseStore, ClipHistoryStore)) store.setField("cached", null)
        for (name in listOf("read", "dirty")) AiLearningStore.setField(name, false)
        for (store in listOf(UserDictionaryStore, PhraseStore)) store.setField("unread", false)
        LearningStore.setField("dirty", false)
        ClipHistoryStore.setField("unsaved", false)
        AppFiles.setField("transaction", null)
    }

    /** プロセスの作り直し */
    private fun restart() {
        forgetMemory()
        prefs.memory = HashMap(prefs.disk)
        AppFiles.restoreTransaction(context)
    }

    private val now = System.currentTimeMillis()

    @Before fun setUp() {
        dir = Files.createTempDirectory("unreadable").toFile()
        ops = Ops()
        AppFiles.ops = ops
        for (k in kinds) File(dir, k.file).writeText(k.text)
        restart()
    }

    @After fun tearDown() {
        forgetMemory()
        AppFiles.ops = RestoreTransaction.FileOps()
        dir.deleteRecursively()
    }

    /** 保存先の 1 つ。[add] は [new] を足して保存する (断られたら例外) */
    private class Kind(val file: String, val label: String, val text: String, val old: String, val new: String, val items: () -> List<String>, val add: () -> Unit)

    private val learning = Kind("learning.tsv", "学習", "きゅう\t3\t20000\t旧\n", "旧", "新",
        { listOf("きゅう", "しん").flatMap { LearningStore.get(context).surfaces(it) } },
        { LearningStore.update(LearningStore.get(context)) { it.record("しん", "新", 20001) }; LearningStore.save(context) })
    private val dictionary = Kind("userdict.tsv", "ユーザー辞書", "きゅう\t旧辞書\t名詞\n", "旧辞書", "新辞書",
        { UserDictionaryStore.get(context).entries.map { it.word } },
        { UserDictionaryStore.get(context).add("しん", "新辞書", UserDictionary.Pos.NOUN); UserDictionaryStore.save(context) })
    private val phrases = Kind("phrases.txt", "定型文", "旧定型文\n", "旧定型文", "新定型文",
        { PhraseStore.get(context).items.toList() },
        { PhraseStore.get(context).add("新定型文"); PhraseStore.save(context) })
    private val history = Kind("clip_history.tsv", "履歴", "$now\t1\t旧コピー\n", "旧コピー", "新コピー",
        { ClipHistoryStore.get(context).items.map { it.text }.reversed() },
        { ClipHistoryStore.get(context).add("新コピー", now + 1); ClipHistoryStore.save(context) })
    private val kinds = listOf(learning, dictionary, phrases, history)

    private fun text(k: Kind) = File(dir, k.file).readText()
    private fun refused(message: String, action: () -> Unit): IOException {
        try { action() } catch (e: IOException) { return e }
        fail("断らなかった: $message"); throw AssertionError()
    }

    /** 読めない間に使って足しても、元のファイルに触らない。読めるようになれば、起動し直さなくても元の中身が使える */
    @Test fun unreadableFilesAreNeverReplaced() {
        for (k in kinds) for (blocked in listOf(ops.unreadable, ops.unknown)) {
            File(dir, k.file).writeText(k.text)
            restart()
            blocked.add(k.file)
            ops.changed.clear()
            repeat(2) {
                assertEquals(k.label, emptyList<String>(), k.items())
                try { k.add() } catch (e: IOException) { }
                assertEquals(k.label, emptyList<String>(), k.items())
            }
            assertEquals(k.label, emptyList<String>(), ops.changed.filter { it == k.file })
            assertEquals(k.label, k.text, text(k))
            blocked.clear()
            assertEquals("起動し直さずに戻る: ${k.label}", listOf(k.old), k.items())
            k.add()
            assertEquals(k.label, listOf(k.old, k.new), k.items())
            restart()
            assertEquals(k.label, listOf(k.old, k.new), k.items())
        }
    }

    /** 初めの読み取りだけが失敗し、足して保存する前に読めるようになったとき */
    @Test fun readFailureBeforeEditKeepsTheFile() {
        for (k in kinds) {
            ops.unreadable.add(k.file)
            val l = LearningStore.get(context)
            val d = UserDictionaryStore.get(context)
            val p = PhraseStore.get(context)
            val h = ClipHistoryStore.get(context)
            ops.unreadable.clear()
            // 画面や IME が持っている参照に足して保存する
            when (k) {
                learning -> { LearningStore.update(l) { it.record("しん", "新", 20001) }; LearningStore.save(context) }
                dictionary -> { d.add("しん", "新辞書", UserDictionary.Pos.NOUN); refused(k.label) { UserDictionaryStore.save(context) } }
                phrases -> { p.add("新定型文"); refused(k.label) { PhraseStore.save(context) } }
                else -> { h.add("新コピー", now + 1); ClipHistoryStore.save(context) }
            }
            assertEquals(k.label, k.text, text(k))
            assertEquals(k.label, listOf(k.old), k.items())
            restart()
            assertEquals(k.label, listOf(k.old), k.items())
        }
    }

    /** 最後の定型文を消す (ファイルごと消す) のに失敗したら、一覧に戻る */
    @Test fun failedDeletionKeepsTheLastPhrase() {
        val p = PhraseStore.get(context)
        ops.undeletable.add(phrases.file)
        assertTrue(p.remove(phrases.old))
        refused("削除") { PhraseStore.save(context) }
        assertEquals(phrases.text, text(phrases))
        assertEquals(listOf(phrases.old), p.items)
        ops.undeletable.clear()
        assertTrue(p.remove(phrases.old))
        PhraseStore.save(context)
        assertFalse(File(dir, phrases.file).exists())
    }

    /** 定型文の保存に続いて読み直しにも失敗したら、読めるようになるまで空とみなして保存しない */
    @Test fun failedSaveAndReloadKeepsThePhrases() {
        val p = PhraseStore.get(context)
        val tmp = File(dir, "${phrases.file}.tmp").apply { mkdir(); File(this, "x").writeText("x") }
        ops.unreadable.add(phrases.file)
        p.add("新定型文")
        refused("保存") { PhraseStore.save(context) }
        tmp.deleteRecursively()
        assertTrue(PhraseStore.unreadable(context))
        assertEquals(emptyList<String>(), p.items)
        refused("読めない間の保存") { PhraseStore.save(context) }
        assertEquals(phrases.text, text(phrases))
        ops.unreadable.clear()
        assertFalse(PhraseStore.unreadable(context))
        assertEquals("画面が持っている参照からも、元の中身が見える", listOf(phrases.old), p.items)
        assertEquals(phrases.text, text(phrases))
    }

    /** 1 回の確定 (対象を決める・控える・覚える) の途中で読めるようになっても、取り消すと確定の前に戻る */
    @Test fun undoAcrossRecoveryRestoresTheLearning() {
        for (step in 0..3) {
            restart()
            ops.unreadable.add(learning.file)
            fun at(i: Int) { if (i == step) ops.unreadable.clear() }
            at(0)
            val l = LearningStore.get(context)
            at(1)
            val snapshot = l.snapshot(listOf("きゅう", "しん"))
            at(2)
            val learned = LearningStore.update(l) { it.record("きゅう", "球", 20001); it.record("しん", "新", 20001) }
            assertEquals("読めていたときだけ覚える", step == 0, learned)
            at(3)
            LearningStore.get(context)
            assertEquals(step == 0, LearningStore.restore(snapshot))
            ops.changed.clear()
            LearningStore.save(context)
            assertEquals("覚えていなければ保存しない", step == 0, ops.changed.isNotEmpty())
            restart()
            assertEquals("$step", listOf("旧"), LearningStore.get(context).surfaces("きゅう"))
            assertFalse(LearningStore.get(context).contains("しん"))
            assertTrue("回数も戻る", LearningStore.get(context).serialize().contains("きゅう\t3\t20000\t旧"))
        }
    }

    private fun exported() = Backup.read(ByteArrayInputStream(BackupStore.export(context))).files

    @Test fun exportNamesWhatCannotBeRead() {
        File(dir, ConfigKind.ROMAJI.userFile).writeText("qa\tくぁ\n")
        File(dir, ConfigKind.KEYMAP.userFile).writeText("Direct\tF14\tToggle\n")
        for ((file, label) in kinds.filter { it != history }.map { it.file to it.label } + ConfigKind.entries.map { it.userFile to it.label }) {
            for (blocked in listOf(ops.unreadable, ops.unknown)) {
                restart()
                blocked.add(file)
                val e = refused(label) { BackupStore.export(context) }
                assertTrue("${e.message}", e.message!!.contains(label))
                blocked.clear()
                assertTrue(exported().keys.containsAll(listOf(Backup.LEARNING, Backup.USER_DICTIONARY, Backup.PHRASES, Backup.ROMAJI, Backup.KEYMAP)))
            }
        }
        // 履歴はバックアップに入れないので、読めなくても書き出せる
        restart()
        ops.unreadable.add(history.file)
        exported()
        // どれも無ければ、今までどおり空で書き出せる
        ops.unreadable.clear()
        dir.listFiles()!!.forEach { it.delete() }
        restart()
        assertEquals("学習は見出しだけが入る (今までと同じ)", setOf(Backup.LEARNING), exported().keys - Backup.SETTINGS - Backup.MANIFEST)
    }

    @Test fun editsAreRefusedWhileUnreadable() {
        kinds.forEach { ops.unreadable.add(it.file) }
        refused("忘れる") { LearningStore.forget(context) { it.forget("きゅう", "旧") } }
        refused("ピン留め") { ClipHistoryStore.setPinned(context, "旧コピー", false) }
        refused("履歴の削除") { ClipHistoryStore.remove(context, "旧コピー") }
        for (k in listOf(dictionary, phrases)) {
            val e = refused(k.label) { k.add() }
            assertTrue("${e.message}", e.message!!.contains(k.label))
        }
        kinds.forEach { assertEquals(it.label, it.text, text(it)) }
        assertTrue(LearningStore.unreadable(context) && UserDictionaryStore.unreadable(context) && PhraseStore.unreadable(context))
        ops.unreadable.clear()
        assertFalse(LearningStore.unreadable(context) || UserDictionaryStore.unreadable(context) || PhraseStore.unreadable(context))
        kinds.forEach { assertEquals(it.label, listOf(it.old), it.items()) }
    }

    /** ずっと読めないときに、ユーザーの操作で抜け出せる */
    private val escapes = listOf<Pair<Kind, () -> Unit>>(
        learning to { LearningStore.clear(context) },
        history to { ClipHistoryStore.clear(context) },
        history to { ClipHistoryStore.setEnabled(context, false) },
        dictionary to { assertTrue(UserDictionaryStore.discardUnreadable(context)) },
        phrases to { assertTrue(PhraseStore.discardUnreadable(context)) },
    )

    @Test fun unreadableFilesCanBeDiscarded() {
        for ((k, escape) in escapes) {
            File(dir, k.file).writeText(k.text)
            restart()
            ops.unreadable.add(k.file)
            k.items()
            val version = UserDictionaryStore.version
            escape()
            assertFalse(k.label, File(dir, k.file).exists())
            if (k == dictionary) assertTrue("エンジンに入れ直す", UserDictionaryStore.version > version)
            ops.unreadable.clear()
            k.add()
            assertEquals(k.label, listOf(k.new), k.items())
            restart()
            assertEquals(k.label, listOf(k.new), k.items())
        }
        assertFalse(ClipHistoryStore.enabled(context))
    }

    @Test fun failedDiscardChangesNothing() {
        for ((k, escape) in escapes) for (blocked in listOf(ops.undeletable, ops.unknown)) for (read in listOf(true, false)) {
            // 辞書と定型文は、読めれば消さない
            if (read && (k == dictionary || k == phrases)) continue
            restart()
            if (read) k.items() else ops.unreadable.add(k.file)
            blocked.add(k.file)
            refused(k.label) { escape() }
            assertTrue("設定も変えない", ClipHistoryStore.enabled(context))
            blocked.clear(); ops.unreadable.clear()
            assertEquals(k.label, k.text, text(k))
            assertEquals(k.label, listOf(k.old), k.items())
        }
    }

    /** 「空から始める」を押したときに読めるようになっていれば、消さずに元の中身を出す */
    @Test fun discardKeepsAFileThatBecameReadable() {
        for ((k, discard) in listOf<Pair<Kind, () -> Boolean>>(dictionary to { UserDictionaryStore.discardUnreadable(context) },
            phrases to { PhraseStore.discardUnreadable(context) })) {
            ops.unreadable.add(k.file)
            k.items()
            ops.unreadable.clear()
            assertFalse(k.label, discard())
            assertEquals(k.label, listOf(k.old), k.items())
            assertEquals(k.label, k.text, text(k))
        }
    }

    /** 復元が途中で止まり、元のファイルが控えの場所にあるとき、「空から始める」の途中で元に戻っても、戻った元の中身を消さない */
    @Test fun discardNeverDeletesAFileRecoveredMidway() {
        for ((k, discard) in listOf<Pair<Kind, () -> Boolean>>(dictionary to { UserDictionaryStore.discardUnreadable(context) },
            phrases to { PhraseStore.discardUnreadable(context) })) for (failures in 0..6) {
            val message = "${k.label} $failures"
            forgetMemory()
            File(dir, RestoreTransaction.DIR).deleteRecursively()
            File(dir, k.file).delete()
            val old = "${RestoreTransaction.DIR}/old/${k.file}"
            File(dir, old).apply { parentFile!!.mkdirs(); writeText(k.text) }
            File(dir, "${RestoreTransaction.DIR}/${RestoreTransaction.MARKER}").writeText("file\t${k.file}\ttrue\nend\n")
            ops.unknown.add(old)
            restart()
            assertEquals(message, emptyList<String>(), k.items())
            assertTrue(message, AppFiles.pending(context))
            ops.unknown.clear()
            ops.unknownFor[old] = failures
            ops.changed.clear()
            val discarded = try { discard() } catch (e: IOException) { false }
            assertFalse(message, discarded)
            // 消したのは復元の印だけ (元の場所への変更は、控えを戻す移動の 1 回まで)
            assertTrue("$message ${ops.changed}", ops.changed.count { it == k.file } <= 1)
            ops.unknownFor.clear()
            assertEquals(message, listOf(k.old), k.items())
            assertEquals(message, k.text, text(k))
            restart()
            assertEquals(message, listOf(k.old), k.items())
        }
    }

    /** 知らせのあった、読めなくなった表 */
    private val failures = ArrayList<ConfigKind>()
    private fun tables() = UserTables(context) { kind, _ -> failures.add(kind) }
    private fun writeTables() = ConfigKind.entries.forEach { File(dir, it.userFile).writeText("${it.name}\n") }

    /** 読めなかった表は、印が変わらなくても、読めるようになれば次の入力欄から使う。もう片方の表は効いたまま */
    @Test fun unreadableTableIsReadAgainWithoutRestart() {
        for (failing in listOf(ops.unreadable, ops.unknown)) for (kind in ConfigKind.entries) {
            val other = ConfigKind.entries.first { it != kind }
            failures.clear()
            writeTables()
            failing.add(kind.userFile)
            val tables = tables()
            assertTrue("初めは必ず表を組み立てる", tables.refresh())
            assertEquals("", tables.text(kind))
            assertEquals("${other.name}\n", tables.text(other))

            ops.reads.clear()
            repeat(3) { assertFalse("読めないままなら作り直さない", tables.refresh()) }
            assertFalse("読めている表は読み直さない", other.userFile in ops.reads)
            assertEquals("知らせるのは 1 回だけ", listOf(kind), failures)

            val stamp = UserConfig.stamp(context)
            failing.clear()
            assertEquals("印は変わらない", stamp, UserConfig.stamp(context))
            assertTrue(tables.refresh())
            assertEquals("${kind.name}\n", tables.text(kind))
            assertEquals("${other.name}\n", tables.text(other))
            ops.reads.clear()
            assertFalse(tables.refresh())
            assertEquals("読めた後は読み直さない", emptyList<String>(), ops.reads)

            // 保存し直したものを、また読めない
            failing.add(kind.userFile)
            File(dir, kind.userFile).writeText("保存し直した ${kind.name}\n")
            assertTrue(tables.refresh())
            assertEquals("", tables.text(kind))
            assertEquals("もう一度知らせる", listOf(kind, kind), failures)
            failing.clear()
            assertTrue(tables.refresh())
            assertEquals("保存し直した ${kind.name}\n", tables.text(kind))
        }
    }

    /** 両方読めなくても初めは表を組み立て、1 つずつ読めるようになるたびに効く */
    @Test fun unreadableTablesComeBackOneByOne() {
        writeTables()
        ConfigKind.entries.forEach { ops.unreadable.add(it.userFile) }
        val tables = tables()
        assertTrue(tables.refresh())
        assertFalse(tables.refresh())
        ops.unreadable.remove(ConfigKind.KEYMAP.userFile)
        assertTrue(tables.refresh())
        assertEquals(listOf("", "KEYMAP\n"), ConfigKind.entries.map { tables.text(it) })
        assertFalse(tables.refresh())
        ops.unreadable.clear()
        assertTrue(tables.refresh())
        assertEquals(listOf("ROMAJI\n", "KEYMAP\n"), ConfigKind.entries.map { tables.text(it) })
        assertEquals(2, failures.size)
    }

    /** 読めているとき・表が無いときは、保存や削除で変わったときだけ読む */
    @Test fun readableTablesAreReadOnlyWhenChanged() {
        val tables = tables()
        assertTrue("表が無くても、初めは組み立てる", tables.refresh())
        assertFalse(tables.refresh())
        writeTables()
        assertTrue(tables.refresh())
        ops.reads.clear()
        repeat(3) { assertFalse(tables.refresh()) }
        assertEquals(emptyList<String>(), ops.reads)
        UserConfig.saveUser(context, ConfigKind.ROMAJI, "")
        assertTrue(tables.refresh())
        assertEquals(listOf("", "KEYMAP\n"), ConfigKind.entries.map { tables.text(it) })
        assertFalse(tables.refresh())
        assertEquals(emptyList<ConfigKind>(), failures)
    }

    /** 復元を元に戻し終えていない間は、控えを読める表は使い、元の中身か分からない表だけを空にする */
    @Test fun pendingRestoreUsesOnlyTablesKnownToBeOld() {
        for (known in ConfigKind.entries) {
            val other = ConfigKind.entries.first { it != known }
            failures.clear()
            writeTables()
            val old = File(dir, "${RestoreTransaction.DIR}/old").apply { mkdirs() }
            File(dir, known.userFile).renameTo(File(old, known.userFile))
            File(dir, known.userFile).writeText("復元の途中の新しい中身\n")
            val marker = File(dir, "${RestoreTransaction.DIR}/${RestoreTransaction.MARKER}").apply { writeText("読めない") }
            restart()
            val tables = tables()
            assertTrue(tables.refresh())
            assertTrue(AppFiles.pending(context))
            assertEquals("${known.name}\n", tables.text(known))
            assertEquals("", tables.text(other))
            assertFalse(tables.refresh())
            assertEquals(listOf(other), failures)
            marker.writeText(ConfigKind.entries.joinToString("") { "file\t${it.userFile}\ttrue\n" } + "end\n")
            assertTrue(tables.refresh())
            assertFalse(AppFiles.pending(context))
            assertEquals(ConfigKind.entries.map { "${it.name}\n" }, ConfigKind.entries.map { tables.text(it) })
        }
    }

    private fun backup() = BackupStore.load(ByteArrayInputStream(ByteArrayOutputStream().also {
        Backup.write(it, mapOf(Backup.LEARNING to "しん\t1\t20000\t新\n", Backup.USER_DICTIONARY to "しん\t新辞書\t名詞\n",
            Backup.PHRASES to "新定型文\n"), mapOf("clip_history_enabled" to false), "1.0.2")
    }.toByteArray()))

    /** 読めないファイルがあっても、バックアップから戻せる。途中で失敗したら、読めないファイルも元のまま残る */
    @Test fun restoreWorksWithUnreadableFiles() {
        kinds.forEach { ops.unreadable.add(it.file); it.items() }
        prefs.commitFails = true
        refused("復元") { BackupStore.restore(context, backup()) }
        assertTrue(AppFiles.pending(context))
        prefs.commitFails = false
        assertFalse(AppFiles.restoreTransaction(context).let { it.recover(); it.pending })
        kinds.forEach { assertEquals(it.label, it.text, text(it)) }
        BackupStore.restore(context, backup())
        ops.unreadable.clear()
        for (again in listOf(false, true)) {
            if (again) restart()
            for (k in listOf(learning, dictionary, phrases)) assertEquals(k.label, listOf(k.new), k.items())
            assertEquals("履歴を残さない設定なので消す", emptyList<String>(), history.items())
        }
        assertFalse(File(dir, RestoreTransaction.DIR).exists())
    }

    /** ファイルが無ければ、今までどおり空から始めて保存できる */
    @Test fun missingFilesStartEmpty() {
        for (k in kinds) {
            File(dir, k.file).delete()
            restart()
            assertEquals(k.label, emptyList<String>(), k.items())
            k.add()
            restart()
            assertEquals(k.label, listOf(k.new), k.items())
        }
        assertEquals("", UserConfig.readUser(context, ConfigKind.ROMAJI))
        assertFalse(LearningStore.unreadable(context) || UserDictionaryStore.unreadable(context) || PhraseStore.unreadable(context))
    }

    /** AI 学習を読めない間は、使わず、書かず、書き出しも断る。読めるようになれば元の中身が使え、リセットでも抜け出せる */
    @Test fun unreadableAiLearningIsNeverReplaced() {
        val data = { v: Float -> AiLearningData(1, floatArrayOf(v), FloatArray(AiLearningData.WORDS)) }
        val f = File(dir, "ai_learning.txt")
        val text = data(0.5f).serialize()
        prefs.disk = mapOf("ai_learning" to true)
        for (blocked in listOf(ops.unreadable, ops.unknown)) {
            f.writeText(text)
            restart()
            blocked.add(f.name)
            ops.changed.clear()
            assertFalse(AiLearningStore.isEnabled(context))
            assertFalse(AiLearningStore.save(context, data(0.25f)))
            assertTrue(refused("書き出し") { BackupStore.export(context) }.message!!.contains("AI 学習"))
            assertFalse(f.name in ops.changed)
            blocked.clear()
            assertEquals(text, f.readText())
            assertTrue(AiLearningStore.isEnabled(context))
            assertEquals(0.5f, AiLearningStore.require(context)!!.model[0], 0f)
        }
        restart()
        ops.unreadable.add(f.name)
        AiLearningStore.clear(context)
        assertFalse(f.exists())
        ops.unreadable.clear()
        assertTrue(AiLearningStore.isEnabled(context))
    }
}
