package app.shitate.ime.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupTest {
    private fun written(files: Map<String, String>, settings: Map<String, Any?>, version: String = "0.7.3"): ByteArray =
        ByteArrayOutputStream().also { Backup.write(it, files, settings, version) }.toByteArray()

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { z ->
            for ((name, bytes) in entries) {
                z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry()
            }
        }
    }.toByteArray()

    private fun manifest(format: Int = 1) = Backup.MANIFEST to "Shitate IME backup\nformat\t$format\napp\t0.7.3\n".toByteArray()

    private fun read(bytes: ByteArray) = Backup.read(ByteArrayInputStream(bytes))

    /** 必ず最後に書く設定の項目 (値が 1 つも無いとき) */
    private val noSettings = Backup.SETTINGS to ByteArray(0)

    /** 読めずに、理由に [reason] が入った例外になるか */
    private fun assertFails(bytes: ByteArray, reason: String) {
        val message = try {
            read(bytes)
            null
        } catch (e: IOException) {
            e.message.orEmpty()
        }
        if (message == null) fail("読めてしまった")
        assertTrue("$message", message!!.contains(reason))
    }

    @Test fun roundTrip() {
        val files = mapOf(
            Backup.LEARNING to "がくしゅう\t1\t20260101\t学習\n",
            Backup.USER_DICTIONARY to "しったて\tShitate\n",
            Backup.PHRASES to "よろしくお願いします\n",
            Backup.ROMAJI to "",          // 空のものは入れない
            Backup.KEYMAP to "Direct\tF13\tToggle\n",
        )
        val settings = mapOf(
            "keyboard_height_percent" to 110,
            "keyboard_enter_width_percent" to 130,
            "bar_text_percent" to 130,
            "keyboard_side" to "left",
            "keyboard_sound" to true,
            "keyboard_enter_segment" to true,
            "keyboard_all_labels" to false,
            "keyboard_all_labels_alpha" to true,
            "keyboard_all_labels_number" to true,
            "keyboard_symbol_labels" to true,
            "keyboard_symbol_labels_alpha" to false,
            "keyboard_symbol_labels_number" to false,
            "learning" to false,
            "ai_learning" to true,
            "keyboard_recent_symbols" to "a\tb\\c\nd",   // タブ・\・改行も戻る
            "theme" to "dark",
        )
        val c = read(written(files, settings))
        assertEquals("0.7.3", c.appVersion)
        assertEquals(files.filterValues { it.isNotBlank() }, c.files)
        assertFalse(Backup.ROMAJI in c.files)
        assertEquals(settings, c.settings)
    }

    @Test fun clipHistoryAndUnknownSettingsAreNotWritten() {
        val bytes = written(emptyMap(), mapOf(
            "learning" to true,
            "keyboard_height_percent" to "110",   // 種類が違う
            "something_else" to true,             // 知らない名前
        ))
        val names = ZipInputStream(ByteArrayInputStream(bytes)).use { z -> generateSequence { z.nextEntry?.name }.toList() }
        assertEquals(listOf(Backup.MANIFEST, Backup.SETTINGS), names)
        assertEquals(mapOf<String, Any>("learning" to true), read(bytes).settings)
    }

    @Test fun badSettingLinesAreSkipped() {
        val text = "learning\tbool\tyes\nkeyboard_height_percent\tint\t120\ntheme\tint\t3\nunknown\tbool\ttrue\nbroken\n"
        assertEquals(mapOf<String, Any>("keyboard_height_percent" to 120), Backup.parseSettings(text))
    }

    @Test fun unknownEntriesAreIgnored() {
        val c = read(zip(manifest(), "../evil.tsv" to "x".toByteArray(), "clip_history.tsv" to "secret".toByteArray(),
            Backup.PHRASES to "\uFEFFこんにちは\n".toByteArray(), noSettings))
        assertEquals(mapOf(Backup.PHRASES to "こんにちは\n"), c.files)
    }

    @Test fun rejectsNonBackups() {
        assertFails("not a zip".toByteArray(), "バックアップではありません")
        assertFails(zip(Backup.PHRASES to "x".toByteArray(), noSettings), "バックアップではありません")                       // 目印が無い
        assertFails(zip(Backup.MANIFEST to "something\nformat\t1\n".toByteArray(), noSettings), "バックアップではありません")  // 目印が違う
        assertFails(zip(manifest(format = 2), noSettings), "新しい版")                                                      // 新しい形
    }

    @Test fun rejectsTooLargeEntries() {
        assertFails(zip(manifest(), Backup.LEARNING to ByteArray(Backup.MAX_ENTRY_BYTES + 1) { 'a'.code.toByte() }, noSettings), "大きすぎる")
        assertTrue(read(zip(manifest(), Backup.LEARNING to ByteArray(1000) { 'a'.code.toByte() }, noSettings)).files.containsKey(Backup.LEARNING))
    }

    /** どこで切れても、欠けたまま読めてしまわない (中身がすべて読めて、末尾の目次だけ欠けたものは読む) */
    @Test fun truncatedBackupsNeverLoseItems() {
        val files = Backup.FILES.associateWith { "$it の中身\n" }
        for (settings in listOf(mapOf("theme" to "dark", "learning" to false), emptyMap())) {
            val all = written(files, settings)
            var readable = 0
            for (n in 0 until all.size) {
                val c = try {
                    read(all.copyOf(n))
                } catch (e: IOException) {
                    continue
                }
                assertEquals("$n / ${all.size}", files, c.files)
                assertEquals("$n / ${all.size}", settings, c.settings)
                readable++
            }
            assertTrue(readable in 1 until all.size / 2)
        }
    }

    @Test fun cutRightAfterManifestIsRejected() {
        val all = written(mapOf(Backup.USER_DICTIONARY to "しったて\tShitate\n"), mapOf("theme" to "dark"))
        // 2 つ目の項目の頭 (PK\3\4) で切る
        val second = (4 until all.size).first { all[it] == 'P'.code.toByte() && all[it + 1] == 'K'.code.toByte() && all[it + 2] == 3.toByte() && all[it + 3] == 4.toByte() }
        assertFails(all.copyOf(second), "途中で切れている")
        assertFails(all.copyOf(second + 50), "途中で切れている")
    }

    @Test fun optionalItemsMayBeMissing() {
        val c = read(written(emptyMap(), emptyMap()))
        assertTrue(c.files.isEmpty())
        assertTrue(c.settings.isEmpty())
        assertEquals("0.7.3", c.appVersion)
    }

    @Test fun damagedItemIsRejected() {
        val all = written(mapOf(Backup.LEARNING to "がくしゅう\t1\t20260101\t学習\n".repeat(50)), emptyMap())
        val name = all.indices.first { i -> Backup.LEARNING.indices.all { all.getOrNull(i + it) == Backup.LEARNING[it].code.toByte() } }
        all[name + Backup.LEARNING.length + 8] = (all[name + Backup.LEARNING.length + 8] + 1).toByte()
        assertFails(all, "壊れています")
    }

    /** AI 学習の項目は、無ければ「無い」、あって空白だけなら壊れている */
    @Test fun blankAiLearningIsBroken() {
        assertFalse(Backup.AI_LEARNING in read(zip(manifest(), noSettings)).files)
        for (blank in listOf("", " \n", "\uFEFF")) assertFails(zip(manifest(), Backup.AI_LEARNING to blank.toByteArray(), noSettings), "壊れています")
        assertFalse("ほかの項目は今までどおり無いとみなす", Backup.LEARNING in read(zip(manifest(), Backup.LEARNING to ByteArray(0), noSettings)).files)
    }
}
