package app.shitate.ime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.shitate.ime.backup.Backup
import app.shitate.ime.backup.RestoreTransaction
import app.shitate.ime.config.ConfigKind
import app.shitate.ime.config.UserConfig
import app.shitate.ime.conversion.UserDictionary
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** バックアップの復元と、学習・辞書・定型文・履歴・表の保存先のつながり (メモリの中身と、起動し直した後の中身) */
class BackupStoreTest {
    /** commit の失敗を選べる SharedPreferences。[disk] が保存済みの値 */
    private class Prefs : SharedPreferences {
        var disk: Map<String, Any?> = emptyMap()
        var memory = HashMap<String, Any?>()
        var commitFails = false
        /** commit に失敗しても値は書けている */
        var storedAnyway = false

        override fun getAll(): MutableMap<String, *> = HashMap(memory)
        override fun getString(k: String, d: String?) = memory[k] as String? ?: d
        override fun getStringSet(k: String, d: MutableSet<String>?) = d
        override fun getInt(k: String, d: Int) = memory[k] as Int? ?: d
        override fun getLong(k: String, d: Long) = memory[k] as Long? ?: d
        override fun getFloat(k: String, d: Float) = d
        override fun getBoolean(k: String, d: Boolean) = memory[k] as Boolean? ?: d
        override fun contains(k: String) = k in memory
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit() = object : SharedPreferences.Editor {
            private val ops = ArrayList<() -> Unit>()
            private fun op(f: () -> Unit): SharedPreferences.Editor { ops.add(f); return this }
            override fun putString(k: String, v: String?) = op { memory[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?) = op { memory[k] = v }
            override fun putInt(k: String, v: Int) = op { memory[k] = v }
            override fun putLong(k: String, v: Long) = op { memory[k] = v }
            override fun putFloat(k: String, v: Float) = op { memory[k] = v }
            override fun putBoolean(k: String, v: Boolean) = op { memory[k] = v }
            override fun remove(k: String) = op { memory.remove(k) }
            override fun clear() = op { memory.clear() }
            override fun commit(): Boolean {
                ops.forEach { it() }
                if (!commitFails || storedAnyway) disk = HashMap(memory)
                return !commitFails
            }
            override fun apply() { commit() }
        }
    }

    private lateinit var dir: File
    private val prefs = Prefs()
    private val context: Context by lazy {
        object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir() = dir
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
    }

    private fun Any.setField(name: String, value: Any?) = javaClass.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    /** プロセスの作り直し: メモリの中身を捨て、設定を読み直し、起動したときの処理をする */
    private fun restart() {
        for (store in listOf(LearningStore, UserDictionaryStore, PhraseStore, ClipHistoryStore)) store.setField("cached", null)
        LearningStore.setField("dirty", false)
        ClipHistoryStore.setField("unsaved", false)
        AppFiles.setField("transaction", null)
        prefs.memory = HashMap(prefs.disk)
        AppFiles.restoreTransaction(context)
    }

    private val now = System.currentTimeMillis()

    @Before fun setUp() {
        dir = Files.createTempDirectory("backupstore").toFile()
        File(dir, "learning.tsv").writeText("きゅう\t1\t20000\t旧\n")
        File(dir, "userdict.tsv").writeText("きゅう\t旧辞書\t名詞\n")
        File(dir, "phrases.txt").writeText("旧定型文\n")
        File(dir, "romaji_user.tsv").writeText("qa\tくぁ\n")
        File(dir, "clip_history.tsv").writeText("$now\t0\t旧コピー\n")
        prefs.disk = mapOf("theme" to "dark", "learning" to false, "clip_history_ignore_up_to" to 5L, "others" to 3)
        restart()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
        for (store in listOf(LearningStore, UserDictionaryStore, PhraseStore, ClipHistoryStore)) store.setField("cached", null)
        AppFiles.setField("transaction", null)
    }

    private fun load(settings: Map<String, Any?> = mapOf("theme" to "light")) = BackupStore.load(ByteArrayInputStream(
        ByteArrayOutputStream().also {
            Backup.write(it, mapOf(Backup.LEARNING to "しん\t1\t20000\t新\n", Backup.USER_DICTIONARY to "しん\t新辞書\t名詞\n",
                Backup.PHRASES to "新定型文\n", Backup.KEYMAP to "Direct\tF14\tToggle\n"), settings, "1.0.1")
        }.toByteArray()))

    private fun words() = UserDictionaryStore.get(context).entries.map { it.word }
    private fun phrases() = PhraseStore.get(context).items.toList()
    private fun history() = ClipHistoryStore.get(context).items.map { it.text }
    private fun table(kind: ConfigKind) = UserConfig.readUser(context, kind)

    private fun assertOld() {
        assertEquals(listOf("旧"), LearningStore.get(context).surfaces("きゅう"))
        assertFalse(LearningStore.get(context).contains("しん"))
        assertEquals(listOf("旧辞書"), words())
        assertEquals(listOf("旧定型文"), phrases())
        assertEquals(listOf("旧コピー"), history())
        assertEquals("qa\tくぁ\n", table(ConfigKind.ROMAJI))
        assertEquals("", table(ConfigKind.KEYMAP))
        assertFalse("学習はオフのまま", LearningStore.isEnabled(context))
        assertEquals(mapOf("theme" to "dark", "learning" to false, "clip_history_ignore_up_to" to 5L, "others" to 3), prefs.memory)
    }

    private fun assertRestored() {
        assertEquals(listOf("新"), LearningStore.get(context).surfaces("しん"))
        assertFalse(LearningStore.get(context).contains("きゅう"))
        assertEquals(listOf("新辞書"), words())
        assertEquals(listOf("新定型文"), phrases())
        assertEquals("", table(ConfigKind.ROMAJI))
        assertEquals("Direct\tF14\tToggle\n", table(ConfigKind.KEYMAP))
        assertEquals("light", prefs.memory["theme"])
        assertTrue("バックアップに無い設定は既定に戻る", LearningStore.isEnabled(context))
        assertEquals("バックアップに入れない設定はそのまま", 3, prefs.memory["others"])
        assertTrue("いままでのコピーは拾わない", prefs.memory["clip_history_ignore_up_to"] as Long >= now)
    }

    private fun restoreFails(settings: Map<String, Any?> = mapOf("theme" to "light")) {
        try {
            BackupStore.restore(context, load(settings))
        } catch (e: IOException) {
            return
        }
        fail("失敗しなかった")
    }

    /** 復元に失敗し、元に戻すのも終わらない状態にする ([commitFails] を戻すまで) */
    private fun leavePending() {
        prefs.commitFails = true
        restoreFails()
        assertTrue(AppFiles.restoreTransaction(context).pending)
    }

    @Test fun restoresAndSurvivesRestart() {
        assertEquals(listOf("旧辞書"), words())
        val version = UserDictionaryStore.version
        BackupStore.restore(context, load())
        assertTrue("変換エンジンに入れ直す", UserDictionaryStore.version > version)
        assertRestored()
        assertEquals("履歴を残す設定ならそのまま", listOf("旧コピー"), history())
        restart()
        assertRestored()
        assertEquals(listOf("旧コピー"), history())
    }

    @Test fun emptyBackupClearsOptionalItems() {
        val empty = ByteArrayOutputStream().also { Backup.write(it, emptyMap(), emptyMap(), "1.0.1") }.toByteArray()
        BackupStore.restore(context, BackupStore.load(ByteArrayInputStream(empty)))
        restart()
        assertEquals(0, LearningStore.get(context).size)
        assertEquals(emptyList<String>(), words() + phrases())
        assertEquals(setOf("others", "clip_history_ignore_up_to"), prefs.disk.keys)
    }

    @Test fun historyOffIsClearedTogetherWithSettings() {
        assertEquals(listOf("旧コピー"), history())
        BackupStore.restore(context, load(mapOf("clip_history_enabled" to false)))
        // 復元が成立した直後に止まっても、残らない
        assertFalse(File(dir, "clip_history.tsv").exists())
        assertTrue(prefs.disk["clip_history_ignore_up_to"] as Long >= now)
        assertEquals(emptyList<String>(), history())
        restart()
        assertEquals(emptyList<String>(), history())
    }

    @Test fun failedCommitKeepsEverything() {
        for (stored in listOf(false, true)) {
            words(); phrases()
            prefs.commitFails = true
            prefs.storedAnyway = stored
            restoreFails(mapOf("clip_history_enabled" to false, "learning" to true))
            assertOld()
            prefs.commitFails = false
            restart()
            assertOld()
            assertFalse(File(dir, RestoreTransaction.DIR).exists())
        }
    }

    @Test fun restartWhileStillUnwritableReadsOld() {
        leavePending()
        prefs.disk = mapOf("theme" to "light", "others" to 3)   // 新しい設定が書けていた
        restart()
        assertTrue(AppFiles.restoreTransaction(context).pending)
        assertOld()
        prefs.commitFails = false
        restart()
        assertOld()
    }

    @Test fun refusedEditsAreDiscarded() {
        val dict = UserDictionaryStore.get(context)
        val list = PhraseStore.get(context)
        leavePending()
        dict.remove(dict.entries.single())
        try { UserDictionaryStore.save(context); fail("断らなかった") } catch (e: IOException) { }
        list.removeAt(0)
        try { PhraseStore.save(context); fail("断らなかった") } catch (e: IOException) { }
        // 画面が持っている参照からも、元の中身が見える
        assertEquals(listOf("旧辞書"), dict.entries.map { it.word })
        assertEquals(listOf("旧定型文"), list.items)

        prefs.commitFails = false
        dict.add("べつ", "別", UserDictionary.Pos.NOUN)
        UserDictionaryStore.save(context)
        list.add("別の定型文")
        PhraseStore.save(context)
        restart()
        assertEquals(listOf("旧辞書", "別"), words())
        assertEquals(listOf("旧定型文", "別の定型文"), phrases())
    }

    @Test fun refusedClearsChangeNothing() {
        LearningStore.get(context); history()
        leavePending()
        for (action in listOf<() -> Unit>({ LearningStore.clear(context) }, { ClipHistoryStore.clear(context) },
            { ClipHistoryStore.setEnabled(context, false) }, { UserConfig.saveUser(context, ConfigKind.ROMAJI, "") })) {
            try { action(); fail("断らなかった") } catch (e: IOException) { }
        }
        assertTrue(ClipHistoryStore.enabled(context))
        assertOld()
        prefs.commitFails = false
        restart()
        assertOld()
    }

    @Test fun learningAndCopiesWhilePendingAreSavedLater() {
        leavePending()
        LearningStore.get(context).record("あと", "後", 20001)
        LearningStore.markDirty()
        LearningStore.save(context)
        ClipHistoryStore.get(context).add("後のコピー", now + 1)
        ClipHistoryStore.save(context)
        prefs.commitFails = false
        LearningStore.save(context)
        ClipHistoryStore.get(context)
        restart()
        assertEquals("後", LearningStore.get(context).top("あと"))
        assertEquals("旧", LearningStore.get(context).top("きゅう"))
        assertEquals(listOf("後のコピー", "旧コピー"), history())
    }

    @Test fun clearsStillWork() {
        LearningStore.clear(context)
        ClipHistoryStore.setEnabled(context, false)
        restart()
        assertEquals(0, LearningStore.get(context).size)
        assertEquals(emptyList<String>(), history())
        assertFalse(ClipHistoryStore.enabled(context))
    }

    /** 普段の保存の失敗: 前のファイルを消さない */
    @Test fun failedSaveKeepsPreviousFile() {
        val tmp = File(dir, "userdict.tsv.tmp").apply { mkdir(); File(this, "x").writeText("x") }
        UserDictionaryStore.get(context).add("べつ", "別", UserDictionary.Pos.NOUN)
        try { UserDictionaryStore.save(context); fail("失敗しなかった") } catch (e: IOException) { }
        assertEquals("きゅう\t旧辞書\t名詞\n", File(dir, "userdict.tsv").readText())
        tmp.deleteRecursively()
        UserDictionaryStore.save(context)
        restart()
        assertEquals(listOf("旧辞書", "別"), words())
        assertNull(dir.listFiles()!!.firstOrNull { it.name.endsWith(".tmp") })
    }
}
