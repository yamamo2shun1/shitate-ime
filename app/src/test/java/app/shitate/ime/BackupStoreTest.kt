package app.shitate.ime

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.shitate.ime.backup.Backup
import app.shitate.ime.backup.RestoreTransaction
import app.shitate.ime.clip.PhraseList
import app.shitate.ime.config.ConfigKind
import app.shitate.ime.config.UserConfig
import app.shitate.ime.conversion.AiLearningData
import app.shitate.ime.conversion.UserDictionary
import app.shitate.ime.keyboard.CustomColors
import app.shitate.ime.keyboard.KeyLabels
import app.shitate.ime.keyboard.KeyboardLayout
import app.shitate.ime.keyboard.KeyboardPalette
import app.shitate.ime.keyboard.KeyboardPrefs
import app.shitate.ime.keyboard.KeyboardSide
import app.shitate.ime.keyboard.KeyboardTheme
import app.shitate.ime.romaji.InputStyle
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
    internal class Prefs : SharedPreferences {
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
        for (store in listOf(LearningStore, AiLearningStore, UserDictionaryStore, PhraseStore, ClipHistoryStore, LauncherStore)) store.setField("cached", null)
        for (name in listOf("read", "dirty")) AiLearningStore.setField(name, false)
        for (store in listOf(UserDictionaryStore, PhraseStore)) store.setField("unread", false)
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
        for (store in listOf(LearningStore, AiLearningStore, UserDictionaryStore, PhraseStore, ClipHistoryStore, LauncherStore)) store.setField("cached", null)
        for (name in listOf("read", "dirty")) AiLearningStore.setField(name, false)
        for (store in listOf(UserDictionaryStore, PhraseStore)) store.setField("unread", false)
        AppFiles.setField("transaction", null)
    }

    private fun load(settings: Map<String, Any?> = mapOf("theme" to "light")) = BackupStore.load(ByteArrayInputStream(
        ByteArrayOutputStream().also {
            Backup.write(it, mapOf(Backup.LEARNING to "しん\t1\t20000\t新\n", Backup.USER_DICTIONARY to "しん\t新辞書\t名詞\n",
                Backup.PHRASES to "新定型文\n", Backup.KEYMAP to "Direct\tF14\tToggle\n"), settings, "1.0.1")
        }.toByteArray()))

    /** いまの辞書を [d] にして書き出し、辞書を空にしてから戻した辞書 */
    private fun restoreDictionary(d: UserDictionary): UserDictionary {
        UserDictionaryStore.replace(d)
        UserDictionaryStore.save(context)
        val exported = BackupStore.export(context)
        UserDictionaryStore.replace(UserDictionary())
        UserDictionaryStore.save(context)
        assertFalse(File(dir, "userdict.tsv").exists())
        BackupStore.restore(context, BackupStore.load(ByteArrayInputStream(exported)))
        restart()
        return UserDictionaryStore.get(context)
    }

    @Test fun packsSurviveBackupAndRestore() {
        val d = UserDictionary().apply {
            addPack("空"); addPack("仕事")
            add("しん", "新", UserDictionary.Pos.NOUN, "仕事")
            add("べつ", "別", UserDictionary.Pos.NOUN)
        }
        val expected = d.entries
        val restored = restoreDictionary(d)
        assertEquals(listOf("空", "仕事"), restored.packs)
        assertEquals(expected, restored.entries)
        // 語の無いパックだけでも、保存・バックアップ・復元で残る
        val onlyPack = restoreDictionary(UserDictionary().apply { addPack("空") })
        assertEquals(listOf("空"), onlyPack.packs)
        assertEquals(0, onlyPack.size)
    }

    /** 前の版が画面から取り込めない大きさ (1,000,000 バイト超) でも、バックアップなら移せる */
    @Test fun backupCarriesDictionariesBeyondTheOldImportLimit() {
        val pack = "仕".repeat(UserDictionary.MAX_PACK)
        val source = "#pack\t$pack\n" + (0 until UserDictionary.MAX_ENTRIES).joinToString("") {
            "あ\t${"漢".repeat(10)}${"%04d".format(it)}\t名詞\t$pack\n"
        }
        assertTrue(source.toByteArray().size > 1_000_000)
        val d = UserDictionary.parse(source).dictionary
        val expected = d.entries
        assertEquals(expected, restoreDictionary(d).entries)
    }

    /** 自動で登録した語の印・数えかけの語 (ほかに学習が無くても)・設定が、バックアップで戻る */
    @Test fun unknownWordsSurviveBackupAndRestore() {
        val d = UserDictionary()
        d.addPack(UserDictionary.UNKNOWN_PACK)
        d.add("しゅどう", "手動", UserDictionary.Pos.NOUN, UserDictionary.UNKNOWN_PACK)
        d.addMissing(listOf(UserDictionary.Entry("きらぼしがくえん", "煌星学園")), UserDictionary.UNKNOWN_PACK)
        LearningStore.clear(context)
        LearningStore.update(LearningStore.get(context)) { it.addPending("はくおうりゅう", "珀桜龍", 20000) }
        assertTrue(LearningStore.save(context))
        LearningStore.setUnknownWordsOn(context, false)
        val version = LearningStore.version
        val restored = restoreDictionary(d)
        assertTrue(LearningStore.version > version)
        assertEquals(d.entries, restored.entries)
        assertEquals(listOf("煌星学園"), restored.entries.filter { it.auto }.map { it.word })
        assertEquals(listOf("はくおうりゅう" to "珀桜龍"), LearningStore.get(context).pendingWords())
        assertFalse(LearningStore.isUnknownWordsOn(context))
    }

    @Test fun oldBackupHasNoPacks() {
        BackupStore.restore(context, load())
        assertEquals(listOf(UserDictionary.Entry("しん", "新辞書")), UserDictionaryStore.get(context).entries)
        assertTrue(UserDictionaryStore.get(context).packs.isEmpty())
    }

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
        assertEquals(mapOf("theme" to "dark", "learning" to false, "others" to 3), prefs.memory - "clip_history_ignore_up_to")
        // 除外時刻だけは、復元で進んだら戻さない (戻すより、拾わないほうに倒す)
        val ignore = prefs.memory["clip_history_ignore_up_to"] as Long
        assertTrue("$ignore", ignore == 5L || ignore >= now)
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

    private fun marker() = File(dir, "${RestoreTransaction.DIR}/${RestoreTransaction.MARKER}")

    /**
     * 復元の途中でプロセスが終わった跡を置く: 学習は控えがあり、辞書はもう戻してあり (控えが無い)、
     * 定型文とキーバインド設定は元は無かったのに新しいものがある
     */
    private fun interrupt() {
        val old = File(dir, "${RestoreTransaction.DIR}/old").apply { mkdirs() }
        File(dir, "learning.tsv").renameTo(File(old, "learning.tsv"))
        File(dir, "learning.tsv").writeText("しん\t1\t20000\t新\n")
        File(dir, "phrases.txt").writeText("新定型文\n")
        File(dir, "keymap_user.tsv").writeText("Direct\tF14\tToggle\n")
        marker().writeText("file\tlearning.tsv\ttrue\nfile\tuserdict.tsv\ttrue\nfile\tphrases.txt\tfalse\nfile\tkeymap_user.tsv\tfalse\n" +
            "set\ttheme\tstring\tdark\nset\tlearning\tbool\ttrue\nset\tclip_history_ignore_up_to\tlong\t5\nend\n")
        prefs.disk = mapOf("theme" to "light", "clip_history_ignore_up_to" to 5L, "others" to 3)
    }

    /** 設定は戻せるが、ファイルを戻し終えられないようにする (消すはずのファイルの場所に、空でないフォルダーを置く) */
    private fun blockFiles(on: Boolean) {
        val f = File(dir, "keymap_user.tsv")
        f.deleteRecursively()
        if (on) { f.mkdir(); File(f, "x").writeText("x") }
    }

    /** 復旧を待つ間の設定の変更は、断るか、受けたなら起動し直しても残す */
    @Test fun acceptedSettingsSurviveRestartWhilePending() {
        interrupt()
        blockFiles(true)
        restart()
        assertTrue(AppFiles.restoreTransaction(context).pending)
        assertTrue(LearningStore.isEnabled(context))
        val accepted = try { LearningStore.setEnabled(context, false); true } catch (e: IOException) { false }
        assertEquals("断ったなら変えない", !accepted, LearningStore.isEnabled(context))
        restart()
        assertEquals("受けた変更が取り消された", !accepted, LearningStore.isEnabled(context))
        // 戻し終えたら、変えられて、残る
        blockFiles(false)
        LearningStore.setEnabled(context, false)
        restart()
        assertFalse(LearningStore.isEnabled(context))
    }

    @Test fun everySettingIsRefusedWhilePending() {
        interrupt()
        blockFiles(true)
        restart()
        val before = HashMap(prefs.memory)
        val setters = listOf<() -> Unit>(
            { LearningStore.setEnabled(context, false) }, { LearningStore.setUnknownWordsOn(context, false) }, { AiLearningStore.setEnabled(context, true) }, { ClipHistoryStore.setEnabled(context, false) }, { ClipHistoryStore.setEnabled(context, true) },
            { LauncherStore.setEnabled(context, false) }, { LauncherStore.setEnabled(context, true) },
            { AppTheme.save(context, AppTheme.LIGHT) }, { InputStyleStore.update(context) { InputStyle(fullWidthDigits = true) } },
            { KeyboardPrefs.setKeyLabels(context, KeyboardLayout.KANA, KeyLabels.ALL) }, { KeyboardPrefs.setPreview(context, false) }, { KeyboardPrefs.setVibrate(context, false) },
            { KeyboardPrefs.setSound(context, true) }, { KeyboardPrefs.setBarTextPercent(context, 120) }, { KeyboardPrefs.setHeightPercent(context, 120) },
            { KeyboardPrefs.setEnterWidthPercent(context, 130) },
            { KeyboardPrefs.setSide(context, KeyboardSide.LEFT) }, { KeyboardPrefs.setTheme(context, KeyboardTheme.DARK) },
            { KeyboardPrefs.setEnterCommitsSegment(context, true) },
            { KeyboardPrefs.updateCustom(context, { false }) { CustomColors(1, 2, 3, 4, 5) } },
        )
        for ((i, set) in setters.withIndex()) {
            try { set(); fail("$i 断らなかった") } catch (e: IOException) { }
        }
        // 自動で増えるものは、断りを出さずに足さないだけ
        KeyboardPrefs.addRecent(context, "★", emptyList())
        assertEquals(before, prefs.memory)
        blockFiles(false)
        setters.forEach { it() }
        KeyboardPrefs.addRecent(context, "★", emptyList())
        // 復元の対象の設定を変えるものが、すべて上に並んでいる
        assertEquals(Backup.SETTING_KEYS.keys, prefs.memory.keys - setOf("others", "clip_history_ignore_up_to"))
    }

    /** 復旧を待つ間にパスワードなどの欄でコピーしたものは、起動し直しても拾わない */
    @Test fun skippedCopiesStaySkippedAfterRestart() {
        interrupt()
        blockFiles(true)
        restart()
        ClipHistoryStore.ignoreCopiesUntilNow(context)
        restart()
        assertTrue(prefs.memory["clip_history_ignore_up_to"] as Long >= now)
        blockFiles(false)
        restart()
        assertFalse(AppFiles.restoreTransaction(context).pending)
        assertTrue(prefs.disk["clip_history_ignore_up_to"] as Long >= now)
    }

    /**
     * 新しい設定を書いた後に止まり、印を読めない。元は学習も履歴もオフで、新しい設定にはどちらも無い (既定はオン)。
     * ファイルにはすべて控えがある。元の設定に [before] の行、途中の新しい設定に [new] を足す。返すのは、読めるときの印の中身
     */
    private fun interruptWithUnknownSettings(before: String = "", new: Map<String, Any> = emptyMap()): String {
        val old = File(dir, "${RestoreTransaction.DIR}/old").apply { mkdirs() }
        File(dir, "keymap_user.tsv").writeText("Direct\tF13\tToggle\n")
        val names = listOf("learning.tsv", "userdict.tsv", "phrases.txt", "romaji_user.tsv", "keymap_user.tsv")
        for (n in names) File(dir, n).copyTo(File(old, n))
        marker().writeText("読めない")
        prefs.disk = mapOf("theme" to "light", "others" to 3) + new
        restart()
        assertTrue(AppFiles.restoreTransaction(context).pending)
        return names.joinToString("") { "file\t$it\ttrue\n" } +
            "set\ttheme\tstring\tdark\nset\tlearning\tbool\tfalse\nset\tclip_history_enabled\tbool\tfalse\n${before}end\n"
    }

    /** 設定を変えたときに元に戻っても、選んでいない項目は元のまま (復元の途中の値で書き換えない) */
    @Test fun changingOneStyleKeepsTheOthersAsBefore() {
        val text = interruptWithUnknownSettings(
            "set\tfull_width_space\tbool\ttrue\nset\tpunctuation\tstring\t${InputStyle.Punctuation.entries[1].key}\n",
            mapOf("full_width_symbols" to true, "punctuation" to InputStyle.Punctuation.entries[2].key),
        )
        assertTrue("画面には途中の値が見えている", InputStyleStore.load(context).fullWidthSymbols)
        marker().writeText(text)
        InputStyleStore.update(context) { it.copy(fullWidthDigits = true) }
        restart()
        assertEquals(InputStyle(InputStyle.Punctuation.entries[1], fullWidthDigits = true, fullWidthSymbols = false, fullWidthSpace = true), InputStyleStore.load(context))
    }

    @Test fun changingOneColorKeepsTheOthersAsBefore() {
        val colors = { k: String -> listOf(1, 2, 3, 4, 5).joinToString(",") { "#$k$k$k$k$k$it" } }
        val text = interruptWithUnknownSettings("set\tkeyboard_custom_colors\tstring\t${colors("2")}\n", mapOf("keyboard_custom_colors" to colors("D")))
        val old = 0xFF222220.toInt()
        assertEquals("画面には途中の値が見えている", 0xFFDDDDD2.toInt(), KeyboardPrefs.custom(context)!!.key)
        marker().writeText(text)
        KeyboardPrefs.updateCustom(context) { it.copy(background = 0xFF123456.toInt()) }
        restart()
        assertEquals(CustomColors(0xFF123456.toInt(), old + 2, old + 3, old + 4, old + 5), KeyboardPrefs.custom(context))
    }

    /** カスタムを初めて選ぶときも、1 色だけ変えるときも、元に戻した後の配色の色から始める */
    @Test fun customStartsFromTheThemeBefore() {
        for (choose in listOf(true, false)) {
            val text = interruptWithUnknownSettings("set\tkeyboard_theme\tstring\tink_gold\n", mapOf("keyboard_theme" to "dark", "keyboard_custom_colors" to "#111111,#111111,#111111,#111111,#111111"))
            marker().writeText(text)
            if (choose) KeyboardPrefs.setTheme(context, KeyboardTheme.CUSTOM) { false }
            else KeyboardPrefs.updateCustom(context, { false }) { it }
            restart()
            assertEquals(KeyboardPalette.toCustom(KeyboardPalette.INK_GOLD), KeyboardPrefs.custom(context))
            assertEquals(if (choose) KeyboardTheme.CUSTOM else KeyboardTheme.INK_GOLD, KeyboardPrefs.theme(context))
            tearDown(); setUp()
        }
    }

    /** 元の設定が分からない間は、学習も履歴も残さず、途中の設定を書き出さない */
    @Test fun nothingIsCollectedWhileSettingsAreUnknown() {
        val text = interruptWithUnknownSettings()
        assertEquals("控えは読める", listOf("旧"), LearningStore.get(context).surfaces("きゅう"))
        assertFalse(LearningStore.isEnabled(context))
        assertFalse(ClipHistoryStore.enabled(context))
        assertFalse(ClipHistoryStore.accepts(context, skip = false))
        try { BackupStore.export(context); fail("書き出した") } catch (e: IOException) { }
        marker().writeText(text)
        // 同じプロセスで読めるようになれば、元の値 (オフ) に従う
        assertFalse(LearningStore.isEnabled(context))
        assertFalse(ClipHistoryStore.enabled(context))
        assertFalse(AppFiles.restoreTransaction(context).pending)
        assertEquals(false, prefs.disk["learning"])
        LearningStore.setEnabled(context, true)
        assertTrue(LearningStore.isEnabled(context))
        BackupStore.export(context)
        restart()
        assertTrue(LearningStore.isEnabled(context))
        assertFalse(ClipHistoryStore.enabled(context))
    }

    /** 元の設定を戻せていれば、ファイルが戻っていなくても、その値に従う */
    @Test fun knownSettingsAreFollowedWhilePending() {
        for (on in listOf(true, false)) {
            interrupt()
            marker().writeText(marker().readText().replace("learning\tbool\ttrue", "learning\tbool\t$on\nset\tclip_history_enabled\tbool\t$on"))
            blockFiles(true)
            restart()
            assertTrue(AppFiles.restoreTransaction(context).pending)
            assertEquals(on, LearningStore.isEnabled(context))
            assertEquals(on, ClipHistoryStore.enabled(context))
            BackupStore.export(context)
            blockFiles(false)
            tearDown(); setUp()
        }
    }

    /** 元の設定が分からない間のパスワードなどの欄のコピーは、元に戻った後も拾わない */
    @Test fun secretCopiesWhileSettingsAreUnknownStaySkipped() {
        val text = interruptWithUnknownSettings().replace("clip_history_enabled\tbool\tfalse", "clip_history_enabled\tbool\ttrue")
        assertFalse(ClipHistoryStore.accepts(context, skip = true))
        marker().writeText(text)
        restart()
        assertTrue(ClipHistoryStore.accepts(context, skip = false))
        assertTrue(prefs.disk["clip_history_ignore_up_to"] as Long >= now)
    }

    private fun copies() = ClipHistoryStore.get(context).items.map { it.text }

    /** パスワードなどの欄にいた間のコピーは、欄を離れた後に知らせが届いても履歴に入らない */
    @Test fun lateNoticeOfSecretCopyStaysSkipped() {
        val since = now - 1000
        // 欄に入った後・入ったのと同じ時刻・時刻が分からないコピー
        for (copiedAt in listOf(since + 1, since, 0L)) {
            tearDown(); setUp()
            ClipHistoryStore.leftSkipped(context, since, copiedAt)
            assertTrue("$copiedAt", prefs.disk["clip_history_ignore_up_to"] as Long >= now)
            // 遅れた知らせと、同じコピーの 2 度目の知らせ
            repeat(2) { ClipHistoryStore.record(context, "秘密", copiedAt) }
            assertEquals("$copiedAt", listOf("旧コピー"), copies())
            // 離れた後のコピーは入る
            ClipHistoryStore.record(context, "後のコピー", System.currentTimeMillis() + 1)
            assertEquals("$copiedAt", listOf("後のコピー", "旧コピー"), copies())
        }
    }

    /** 欄に入る前のコピーは、パスワードなどの欄を通っても、後から拾える */
    @Test fun copyBeforeSecretFieldIsKept() {
        val since = now - 1000
        ClipHistoryStore.leftSkipped(context, since, since - 1)
        assertEquals(5L, prefs.disk["clip_history_ignore_up_to"])
        ClipHistoryStore.record(context, "前のコピー", since - 1)
        assertEquals(listOf("前のコピー", "旧コピー"), copies())
    }

    /** 印を読めない間は、復元の途中のファイルを元の中身として見せない */
    @Test fun unreadableMarkerNeverShowsNewFiles() {
        interrupt()
        val text = marker().readText()
        marker().writeText("読めない")
        restart()
        assertTrue(AppFiles.restoreTransaction(context).pending)
        assertEquals("控えのあるものは読める", listOf("旧"), LearningStore.get(context).surfaces("きゅう"))
        assertEquals(emptyList<String>(), phrases())
        words()
        marker().writeText(text)
        assertEquals("元に戻った後は、元の中身を読み直す", listOf("旧辞書"), words())
        assertEquals(emptyList<String>(), phrases())
        assertEquals("", table(ConfigKind.KEYMAP))
    }

    /** 印を読めず空と見えている間の編集は断り、読めるようになった後の保存で元の辞書を消さない */
    @Test fun editsOnUnreadListsNeverReplaceTheFile() {
        interrupt()
        val text = marker().readText()
        marker().writeText("読めない")
        restart()
        // 編集の画面が開いたまま持っている参照
        val dict = UserDictionaryStore.get(context)
        val list = PhraseStore.get(context)
        val version = UserDictionaryStore.version
        assertEquals(0, dict.size)
        dict.add("べつ", "別", UserDictionary.Pos.NOUN)
        try { UserDictionaryStore.save(context); fail("断らなかった") } catch (e: IOException) { }
        assertEquals("断った追加は残さない", 0, dict.size)
        for (action in listOf<() -> Unit>({ BackupStore.export(context) }, { UserConfig.readUser(context, ConfigKind.KEYMAP) })) {
            try { action(); fail("断らなかった") } catch (e: IOException) { }
        }
        val stamp = UserConfig.stamp(context)

        // 空と見えていた一覧に足した後で、読めるようになった
        dict.add("べつ", "別", UserDictionary.Pos.NOUN)
        list.add("別の定型文")
        marker().writeText(text)
        for (save in listOf<() -> Unit>({ UserDictionaryStore.save(context) }, { PhraseStore.save(context) })) {
            try { save(); fail("断らなかった") } catch (e: IOException) { }
        }
        assertEquals(listOf("旧辞書"), dict.entries.map { it.word })
        assertEquals(emptyList<String>(), list.items)
        assertTrue("変換エンジンに入れ直す", UserDictionaryStore.version > version)
        assertFalse("表を読み直す", stamp == UserConfig.stamp(context))
        // やり直せば保存できる
        dict.add("べつ", "別", UserDictionary.Pos.NOUN)
        UserDictionaryStore.save(context)
        list.add("別の定型文")
        PhraseStore.save(context)
        restart()
        assertEquals(listOf("旧辞書", "別"), words())
        assertEquals(listOf("別の定型文"), phrases())
    }

    /** 読むのに失敗した学習と履歴の代わりの空は、覚えておかず、保存もしない */
    @Test fun emptyStandInsAreNotKept() {
        interrupt()
        File(dir, "${RestoreTransaction.DIR}/old/learning.tsv").renameTo(File(dir, "learning.tsv").also { it.delete() })
        val text = marker().readText()
        marker().writeText("読めない")
        restart()
        assertEquals(0, LearningStore.get(context).size)
        LearningStore.get(context).record("あと", "後", 20001)
        LearningStore.markDirty()
        LearningStore.save(context)
        assertEquals(emptyList<String>(), history())
        ClipHistoryStore.save(context)
        marker().writeText(text)
        LearningStore.save(context)
        ClipHistoryStore.save(context)
        assertEquals(listOf("旧"), LearningStore.get(context).surfaces("きゅう"))
        assertEquals(listOf("旧コピー"), history())
        restart()
        assertEquals(listOf("旧"), LearningStore.get(context).surfaces("きゅう"))
        assertEquals(listOf("旧コピー"), history())
    }

    /** 復旧を待つ間の 1 件だけの削除・忘れる・ピン留めも、断って何も変えない */
    @Test fun refusedSingleRemovalChangesNothing() {
        history(); LearningStore.get(context)
        leavePending()
        for (action in listOf<() -> Unit>({ ClipHistoryStore.remove(context, "旧コピー") }, { ClipHistoryStore.setPinned(context, "旧コピー", true) },
            { LearningStore.forget(context) { it.forget("きゅう", "旧") } })) {
            try { action(); fail("断らなかった") } catch (e: IOException) { }
        }
        assertFalse(ClipHistoryStore.get(context).items.single().pinned)
        assertOld()
        prefs.commitFails = false
        restart()
        assertOld()
        // 戻し終えたら、消せて、残らない
        ClipHistoryStore.setPinned(context, "旧コピー", true)
        assertTrue(ClipHistoryStore.get(context).items.single().pinned)
        ClipHistoryStore.remove(context, "旧コピー")
        assertTrue(LearningStore.forget(context) { it.forget("きゅう", "旧") })
        assertFalse(LearningStore.forget(context) { it.forget("きゅう", "旧") })
        LearningStore.save(context)
        restart()
        assertEquals(emptyList<String>(), history())
        assertFalse(LearningStore.get(context).contains("きゅう"))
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
        // 上下左右の字の設定は、面ごとに選べなかった版のバックアップなので補う
        assertEquals(setOf("others", "clip_history_ignore_up_to", "keyboard_all_labels_alpha", "keyboard_all_labels_number"), prefs.disk.keys)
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

    private val chrome = "com.android.chrome/com.google.android.apps.chrome.Main"
    private val maps = "com.google.android.apps.maps/com.google.android.maps.MapsActivity"
    private fun recentFile() = File(dir, "launcher_recent.txt")

    private fun launchBoth() {
        for (id in listOf(chrome, maps)) LauncherStore.launched(context, id, setOf(chrome, maps))
        assertEquals(listOf(maps, chrome), LauncherStore.recent(context))
        assertEquals("$maps\n$chrome\n", recentFile().readText())
    }

    /** 切ったら、起動し直しても、また入れても、前の順は戻らない */
    @Test fun launcherOrderIsGoneOnceSwitchedOff() {
        launchBoth()
        LauncherStore.setEnabled(context, false)
        assertFalse(recentFile().exists())
        LauncherStore.launched(context, chrome, setOf(chrome))
        assertFalse(recentFile().exists())
        restart()
        assertFalse(LauncherStore.enabled(context))
        LauncherStore.setEnabled(context, true)
        assertEquals(emptyList<String>(), LauncherStore.recent(context))
        restart()
        assertTrue(LauncherStore.enabled(context))
        assertEquals(emptyList<String>(), LauncherStore.recent(context))
    }

    /** 消せなければ、入ったままで、順も残る */
    @Test fun launcherStaysOnWhenItsOrderCannotBeDeleted() {
        launchBoth()
        val ops = AppFiles.ops
        AppFiles.ops = object : RestoreTransaction.FileOps() {
            override fun delete(file: File) = throw IOException("消せない")
        }
        AppFiles.setField("transaction", null)
        try {
            try { LauncherStore.setEnabled(context, false); fail("断らなかった") } catch (e: IOException) { }
            assertTrue(LauncherStore.enabled(context))
            assertEquals(listOf(maps, chrome), LauncherStore.recent(context))
        } finally {
            AppFiles.ops = ops
        }
        restart()
        assertTrue(LauncherStore.enabled(context))
        assertEquals(listOf(maps, chrome), LauncherStore.recent(context))
    }

    @Test fun launcherOrderIsNotUsedWhileSettingsAreUnknown() {
        launchBoth()
        val text = interruptWithUnknownSettings()
        assertFalse(LauncherStore.enabled(context))
        assertEquals(emptyList<String>(), LauncherStore.recent(context))
        LauncherStore.launched(context, chrome, setOf(chrome, maps))
        assertEquals("$maps\n$chrome\n", recentFile().readText())
        marker().writeText(text)
        assertEquals(listOf(maps, chrome), LauncherStore.recent(context))
    }

    /** 切る設定を戻したら、設定・ファイル・メモリの順がそろって消える。戻せなければ、どれも元のまま */
    @Test fun restoringOffClearsLauncherOrderTogether() {
        launchBoth()
        prefs.commitFails = true
        restoreFails(mapOf("launcher_recent" to false))
        prefs.commitFails = false
        restart()
        assertTrue(LauncherStore.enabled(context))
        assertEquals(listOf(maps, chrome), LauncherStore.recent(context))

        BackupStore.restore(context, load(mapOf("launcher_recent" to false)))
        assertFalse(recentFile().exists())
        assertFalse(LauncherStore.enabled(context))
        LauncherStore.setEnabled(context, true)
        assertEquals(emptyList<String>(), LauncherStore.recent(context))
        // 入れたままの設定を戻すときは、この端末の順を残す
        launchBoth()
        BackupStore.restore(context, load(mapOf("launcher_recent" to true)))
        assertEquals(listOf(maps, chrome), LauncherStore.recent(context))
    }

    /** 置き換える前に見せる「残る・消える」が、戻した後の結果と合う (設定が入っていなければ、どちらも残る) */
    @Test fun clearsAreToldBeforeRestoring() {
        for (history in listOf(true, false, null)) for (recent in listOf(true, false, null)) {
            val label = "履歴 $history、起動した順 $recent"
            ClipHistoryStore.setEnabled(context, true)
            LauncherStore.setEnabled(context, true)
            File(dir, "clip_history.tsv").writeText("$now\t1\t固定した文\n")
            restart()
            launchBoth()
            val loaded = load(buildMap {
                put("theme", "light")
                history?.let { put("clip_history_enabled", it) }
                recent?.let { put("launcher_recent", it) }
            })
            assertEquals(label, history == false, loaded.clearsHistory)
            assertEquals(label, recent == false, loaded.clearsRecentApps)
            BackupStore.restore(context, loaded)
            for (when_ in listOf("直後", "起動し直した後")) {
                assertEquals("$label $when_", if (loaded.clearsHistory) emptyList() else listOf("固定した文"), history())
                assertEquals("$label $when_", if (loaded.clearsRecentApps) emptyList() else listOf(maps, chrome), LauncherStore.recent(context))
                assertEquals("$label $when_", !loaded.clearsHistory, File(dir, "clip_history.tsv").exists())
                assertEquals("$label $when_", !loaded.clearsRecentApps, recentFile().exists())
                restart()
            }
        }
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
        list.remove("旧定型文")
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

    /** 辞書を書けないようにして [change] をし、保存が失敗することを確かめる */
    private fun failToSaveDictionary(change: (UserDictionary) -> Unit) {
        val tmp = File(dir, "userdict.tsv.tmp").apply { mkdir(); File(this, "x").writeText("x") }
        change(UserDictionaryStore.get(context))
        try { UserDictionaryStore.save(context); fail("失敗しなかった") } catch (e: IOException) { }
        tmp.deleteRecursively()
    }

    /** 普段の保存の失敗: 前のファイルを消さず、メモリの中身もファイルに合わせる */
    @Test fun failedSaveKeepsPreviousFile() {
        val held = UserDictionaryStore.get(context)
        val version = UserDictionaryStore.version
        failToSaveDictionary { it.add("べつ", "別", UserDictionary.Pos.NOUN) }
        assertEquals("きゅう\t旧辞書\t名詞\n", File(dir, "userdict.tsv").readText())
        assertEquals("画面が持っている参照からも、元の中身が見える", listOf("旧辞書"), held.entries.map { it.word })
        assertTrue("変換エンジンに入れ直す", UserDictionaryStore.version > version)
        assertFalse(UserDictionaryStore.unreadable(context))
        held.add("べつ", "別", UserDictionary.Pos.NOUN)
        UserDictionaryStore.save(context)
        restart()
        assertEquals(listOf("旧辞書", "別"), words())
        assertNull(dir.listFiles()!!.firstOrNull { it.name.endsWith(".tmp") })
    }

    /** パックの操作の保存に失敗したら、後の別の操作の保存で確定しない */
    @Test fun failedPackChangesAreNotSavedLater() {
        val dict = UserDictionaryStore.get(context)
        dict.addPack("仕事")
        dict.add("いち", "一", UserDictionary.Pos.NOUN, "仕事")
        dict.add("に", "二", UserDictionary.Pos.NOUN)
        dict.add("さん", "三", UserDictionary.Pos.NOUN, "仕事")
        UserDictionaryStore.save(context)
        val entries = dict.entries

        val changes = listOf<(UserDictionary) -> Unit>(
            { it.removePack("仕事", withWords = true) },
            { it.removePack("仕事", withWords = false) },
            { it.renamePack("仕事", "趣味") },
            { it.move(it.entries, "仕事") },
            { it.remove(it.entries[1]) },
            { it.clear(); it.addPack("別") },
        )
        changes.forEachIndexed { i, change ->
            failToSaveDictionary(change)
            assertEquals("$i", entries, dict.entries)
            assertEquals("$i", listOf("仕事") + (0 until i).map { "空$it" }, dict.packs)
            // 別の操作を保存して、起動し直しても残る
            assertNull(dict.addPack("空$i"))
            UserDictionaryStore.save(context)
            UserDictionaryStore.setField("cached", null)
            assertEquals("$i", entries, UserDictionaryStore.get(context).entries)
            UserDictionaryStore.setField("cached", dict)
        }
    }

    /** 定型文を [items] だけにして保存し、画面が持つのと同じ参照を返す */
    private fun startWithPhrases(vararg items: String): PhraseList {
        PhraseStore.replace(PhraseList(items.toList()))
        PhraseStore.save(context)
        return PhraseStore.get(context)
    }

    /** 定型文を書けないようにして [change] をし、保存が失敗して、前のファイルが残ることを確かめる */
    private fun failToSavePhrases(change: (PhraseList) -> Unit) {
        val before = File(dir, "phrases.txt").readText()
        val tmp = File(dir, "phrases.txt.tmp").apply { mkdir(); File(this, "x").writeText("x") }
        change(PhraseStore.get(context))
        try { PhraseStore.save(context); fail("失敗しなかった") } catch (e: IOException) { }
        tmp.deleteRecursively()
        assertEquals(before, File(dir, "phrases.txt").readText())
    }

    /** 保存して起動し直した後の定型文 */
    private fun savedPhrases(): List<String> {
        PhraseStore.save(context)
        assertNull(dir.listFiles()!!.firstOrNull { it.name.endsWith(".tmp") })
        restart()
        return phrases()
    }

    /** 定型文の保存に失敗したら、後の別の操作の保存で確定しない */
    @Test fun failedPhraseChangesAreNotSavedLater() {
        val changes = mapOf<String, (PhraseList) -> Unit>(
            "削除" to { assertTrue(it.remove("二")) },
            "直し" to { assertNull(it.replace("二", "に")) },
            "並べ替え" to { assertTrue(it.move("三") { 0 }) },
            "追加" to { assertNull(it.add("四")) },
            "読み込み" to { assertEquals(2, it.merge(PhraseList(listOf("五", "六")))) },
        )
        for ((name, change) in changes) {
            val held = startWithPhrases("一", "二", "三")
            failToSavePhrases(change)
            assertEquals("画面が持っている参照からも、元の中身が見える: $name", listOf("一", "二", "三"), held.items)
            assertFalse(name, PhraseStore.unreadable(context))
            assertNull(held.add("別"))
            assertEquals(name, listOf("一", "二", "三", "別"), savedPhrases())
        }
    }

    @Test fun failedPhraseCanBeAddedAgain() {
        val held = startWithPhrases("一")
        failToSavePhrases { assertNull(it.add("二")) }
        assertNull("登録済みとは言わない", held.add("二"))
        assertEquals(listOf("一", "二"), savedPhrases())
    }

    /** 改行の形だけが違う文は、読み直すと 1 つにまとまって番号がずれる。それでも、選んだ文だけを変える */
    @Test fun retriedPhraseChangesHitTheSamePhrase() {
        val lf = "A\nB"
        val crlf = "A\r\nB"
        val expected = mapOf<(PhraseList) -> Unit, List<String>>(
            { p: PhraseList -> assertNull(p.replace("C", "C2")) } to listOf(lf, "C2", "D"),
            { p: PhraseList -> assertTrue(p.remove("C")) } to listOf(lf, "D"),
            { p: PhraseList -> assertTrue(p.move("C") { 0 }) } to listOf("C", lf, "D"),
            { p: PhraseList -> assertTrue(p.move("C") { it - 1 }) } to listOf("C", lf, "D"),
            { p: PhraseList -> assertTrue(p.move("C") { it + 1 }) } to listOf(lf, "D", "C"),
        )
        for ((change, after) in expected) {
            // 同じ操作のやり直しと、別の操作 (クリップボードからの追加) が失敗した後の操作
            for (failed in listOf(change, { p: PhraseList -> assertNull(p.add("別")) })) {
                val held = startWithPhrases(lf, crlf, "C", "D")
                failToSavePhrases(failed)
                assertEquals(listOf(lf, "C", "D"), held.items)
                change(held)
                assertEquals(after, savedPhrases())
            }
        }

        // まとまって無くなった文は、ほかの文を変えずに断る
        val held = startWithPhrases(lf, crlf, "C", "D")
        failToSavePhrases { assertNull(it.replace(crlf, "E")) }
        assertEquals(PhraseList.Problem.MISSING, held.replace(crlf, "E"))
        assertFalse(held.remove(crlf))
        assertFalse(held.move(crlf) { 0 })
        assertEquals(listOf(lf, "C", "D"), held.items)
    }

    // ---- 上下左右の字の選び方の引き継ぎ ----

    /** かな・英字・数字の面で、添える上下左右の字 */
    private fun labels() = listOf(KeyboardLayout.KANA, KeyboardLayout.ALPHA, KeyboardLayout.NUMBER).map { KeyboardPrefs.keyLabels(context, it) }

    /** 設定が [settings] だけで、ファイルは [file] (null なら無し) だけの端末で起動する */
    private fun startWith(settings: Map<String, Any?>, file: String? = null, updated: Boolean) {
        dir.listFiles()!!.forEach { it.deleteRecursively() }
        if (file != null) File(dir, file).writeText("x")
        prefs.disk = settings
        restart()
        KeyboardPrefs.initFaceLabels(context) { updated }
    }

    @Test fun freshInstallShowsLabelsOnAlphaAndNumber() {
        startWith(emptyMap(), updated = false)
        assertEquals(listOf(KeyLabels.NONE, KeyLabels.ALL, KeyLabels.ALL), labels())
        // 次からの起動・更新では変えない
        restart()
        KeyboardPrefs.initFaceLabels(context) { fail("もう決めてある"); true }
        assertEquals(listOf(KeyLabels.NONE, KeyLabels.ALL, KeyLabels.ALL), labels())
    }

    @Test fun updateKeepsTheLabelsAsBefore() {
        for (updated in listOf(true, false)) for (before in listOf(true, false)) {
            startWith(mapOf("keyboard_all_labels" to before), updated = updated)
            assertEquals("$updated $before", List(3) { if (before) KeyLabels.ALL else KeyLabels.NONE }, labels())
            assertEquals(before, prefs.disk["keyboard_all_labels_alpha"])
        }
        // 切り替えたことが無い (値が無い) ときは、出さないまま
        startWith(emptyMap(), updated = true)
        assertEquals("設定もファイルも無い更新", listOf(KeyLabels.NONE, KeyLabels.NONE, KeyLabels.NONE), labels())
        startWith(mapOf("theme" to "dark"), updated = false)
        assertEquals("引き継いだ設定がある", listOf(KeyLabels.NONE, KeyLabels.NONE, KeyLabels.NONE), labels())
        for (file in Backup.FILES + ClipHistoryStore.FILE) {
            startWith(emptyMap(), file, updated = false)
            assertEquals("引き継いだ $file がある", listOf(KeyLabels.NONE, KeyLabels.NONE, KeyLabels.NONE), labels())
        }
    }

    @Test fun eachFaceIsSetOnItsOwn() {
        startWith(mapOf("keyboard_all_labels" to false), updated = true)
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.ALPHA, KeyLabels.ALL)
        restart()
        assertEquals(listOf(KeyLabels.NONE, KeyLabels.ALL, KeyLabels.NONE), labels())
        // 英字・数字の値がまだ無くても、かなの切り替えにつられない
        prefs.disk = mapOf("keyboard_all_labels" to true)
        restart()
        assertEquals(listOf(KeyLabels.ALL, KeyLabels.ALL, KeyLabels.ALL), labels())
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.KANA, KeyLabels.NONE)
        restart()
        assertEquals(listOf(KeyLabels.NONE, KeyLabels.ALL, KeyLabels.ALL), labels())
    }

    @Test fun backupFromBeforeFacesIsCarriedOver() {
        for ((before, expected) in listOf(mapOf("keyboard_all_labels" to true) to true, mapOf("keyboard_all_labels" to false) to false, mapOf("theme" to "light") to false)) {
            // 新しく入れた端末 (英字・数字の面だけオン) に戻しても、バックアップの方に合わせる
            startWith(emptyMap(), updated = false)
            BackupStore.restore(context, load(before))
            restart()
            assertEquals("$before", List(3) { if (expected) KeyLabels.ALL else KeyLabels.NONE }, labels())
        }
    }

    @Test fun symbolsOnlyIsSetOnItsOwn() {
        startWith(mapOf("keyboard_all_labels" to true), updated = true)
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.KANA, KeyLabels.SYMBOLS)
        restart()
        assertEquals(listOf(KeyLabels.SYMBOLS, KeyLabels.ALL, KeyLabels.ALL), labels())
        // この選び方が無い版で読むと、出さない
        assertEquals(false, prefs.disk["keyboard_all_labels"])
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.ALPHA, KeyLabels.SYMBOLS)
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.NUMBER, KeyLabels.NONE)
        restart()
        assertEquals(listOf(KeyLabels.SYMBOLS, KeyLabels.SYMBOLS, KeyLabels.NONE), labels())
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.KANA, KeyLabels.ALL)
        restart()
        assertEquals(listOf(KeyLabels.ALL, KeyLabels.SYMBOLS, KeyLabels.NONE), labels())
    }

    /** 数字の面が「記号と数字だけ」になっていたら「すべて」とみなし、次にどれかの面を選んだときに直す */
    @Test fun symbolsOnlyOnNumberCountsAsAll() {
        startWith(mapOf("keyboard_all_labels" to false, "keyboard_all_labels_alpha" to true, "keyboard_all_labels_number" to false, "keyboard_symbol_labels_number" to true), updated = true)
        assertEquals(listOf(KeyLabels.NONE, KeyLabels.ALL, KeyLabels.ALL), labels())
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.KANA, KeyLabels.SYMBOLS)
        restart()
        assertEquals(listOf(KeyLabels.SYMBOLS, KeyLabels.ALL, KeyLabels.ALL), labels())
        assertEquals(true, prefs.disk["keyboard_all_labels_number"])
        assertEquals(false, prefs.disk["keyboard_symbol_labels_number"])
    }

    @Test fun backupBringsBackSymbolsOnly() {
        startWith(emptyMap(), updated = false)
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.KANA, KeyLabels.SYMBOLS)
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.NUMBER, KeyLabels.NONE)
        val saved = BackupStore.export(context)
        startWith(mapOf("keyboard_all_labels" to true), updated = true)
        BackupStore.restore(context, BackupStore.load(ByteArrayInputStream(saved)))
        restart()
        assertEquals(listOf(KeyLabels.SYMBOLS, KeyLabels.ALL, KeyLabels.NONE), labels())
    }

    /** 記号と数字だけにした端末に、それが無かった版のバックアップを戻すと、そのときのオン・オフになる */
    @Test fun olderBackupReplacesSymbolsOnly() {
        val perFace = mapOf("keyboard_all_labels" to false, "keyboard_all_labels_alpha" to true, "keyboard_all_labels_number" to false)
        for ((before, expected) in listOf(
            perFace to listOf(KeyLabels.NONE, KeyLabels.ALL, KeyLabels.NONE),
            mapOf("keyboard_all_labels" to true) to List(3) { KeyLabels.ALL },
            mapOf("theme" to "light") to List(3) { KeyLabels.NONE },
        )) {
            startWith(emptyMap(), updated = false)
            for (face in listOf(KeyboardLayout.KANA, KeyboardLayout.ALPHA, KeyboardLayout.NUMBER)) KeyboardPrefs.setKeyLabels(context, face, KeyLabels.SYMBOLS)
            BackupStore.restore(context, load(before))
            restart()
            assertEquals("$before", expected, labels())
        }
    }

    @Test fun backupKeepsEachFace() {
        startWith(emptyMap(), updated = false)
        KeyboardPrefs.setKeyLabels(context, KeyboardLayout.NUMBER, KeyLabels.NONE)
        val saved = BackupStore.export(context)
        startWith(mapOf("keyboard_all_labels" to true), updated = true)
        BackupStore.restore(context, BackupStore.load(ByteArrayInputStream(saved)))
        restart()
        assertEquals(listOf(KeyLabels.NONE, KeyLabels.ALL, KeyLabels.NONE), labels())
    }

    @Test fun faceLabelsWaitForThePendingRestore() {
        interrupt()
        blockFiles(true)
        restart()
        val before = HashMap(prefs.memory)
        KeyboardPrefs.initFaceLabels(context) { true }
        assertEquals("戻し終えるまで書かない", before, prefs.memory)
        assertEquals(listOf(KeyLabels.NONE, KeyLabels.NONE, KeyLabels.NONE), labels())
        blockFiles(false)
        restart()
        KeyboardPrefs.initFaceLabels(context) { true }
        assertEquals(false, prefs.disk["keyboard_all_labels_number"])
    }

    // ---- AI 学習 ----

    private fun ai(v: Float) = AiLearningData(1, floatArrayOf(v), FloatArray(AiLearningData.WORDS).also { it[0] = v }).serialize()
    private fun aiValue() = AiLearningStore.require(context)?.let { it.model[0] to it.words[0] }

    private fun backup(ai: String?) = ByteArrayOutputStream().also {
        Backup.write(it, mapOf(Backup.LEARNING to "しん\t1\t20000\t新\n") + (ai?.let { t -> mapOf(Backup.AI_LEARNING to t) } ?: emptyMap()), mapOf("theme" to "light"), "1.0.5")
    }.toByteArray()

    @Test fun aiLearningIsExportedAndRestored() {
        File(dir, "ai_learning.txt").writeText(ai(0.5f))
        restart()
        AiLearningStore.setEnabled(context, true)
        val exported = BackupStore.export(context)
        val version = AiLearningStore.version
        File(dir, "ai_learning.txt").writeText(ai(0.25f))
        AiLearningStore.setEnabled(context, false)
        restart()
        BackupStore.restore(context, BackupStore.load(ByteArrayInputStream(exported)))
        assertTrue("エンジンに入れ直す", AiLearningStore.version > version)
        assertTrue(AiLearningStore.isOn(context))
        assertEquals(0.5f to 0.5f, aiValue())
        restart()
        assertEquals(0.5f to 0.5f, aiValue())
    }

    /** 前の版のバックアップ (項目が無い): AI 学習は空・オフになる */
    @Test fun oldBackupEmptiesAiLearning() {
        File(dir, "ai_learning.txt").writeText(ai(0.5f))
        restart()
        AiLearningStore.setEnabled(context, true)
        BackupStore.restore(context, BackupStore.load(ByteArrayInputStream(backup(null))))
        assertFalse(File(dir, "ai_learning.txt").exists())
        assertEquals(null, aiValue())
        assertFalse(AiLearningStore.isOn(context))
    }

    /** 壊れた AI 学習が入ったバックアップは、読むところで断り、ファイルも設定も変えない */
    @Test fun brokenAiLearningChangesNothing() {
        File(dir, "ai_learning.txt").writeText(ai(0.5f))
        restart()
        val files = dir.listFiles()!!.associate { it.name to it.readText() }
        val settings = HashMap(prefs.disk)
        for (text in listOf("壊れた中身", ai(1f).dropLast(9), ai(1f).replace("model\t00000001\t1\t", "model\t00000001\t2\t"))) {
            try { BackupStore.load(ByteArrayInputStream(backup(text))); fail("読めてしまった") } catch (e: IOException) { }
        }
        assertEquals(files, dir.listFiles()!!.associate { it.name to it.readText() })
        assertEquals(settings, prefs.disk)
        assertEquals(0.5f to 0.5f, aiValue())
    }

    /** 復元に失敗したら、AI 学習も元のまま */
    @Test fun failedRestoreKeepsAiLearning() {
        File(dir, "ai_learning.txt").writeText(ai(0.5f))
        restart()
        prefs.commitFails = true
        try { BackupStore.restore(context, BackupStore.load(ByteArrayInputStream(backup(ai(0.25f))))); fail("失敗しなかった") } catch (e: IOException) { }
        assertEquals(0.5f to 0.5f, aiValue())
        // 戻し終えるまでは書かない
        assertFalse(AiLearningStore.save(context, AiLearningData.parse(ai(0.25f))))
        prefs.commitFails = false
        restart()
        assertEquals(0.5f to 0.5f, aiValue())
    }
}
