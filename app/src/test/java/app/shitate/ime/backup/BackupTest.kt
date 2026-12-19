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

    private fun assertFails(bytes: ByteArray) {
        try {
            read(bytes)
            fail("読めてしまった")
        } catch (e: IOException) {
            // 読めないとき
        }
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
            "bar_text_percent" to 130,
            "keyboard_side" to "left",
            "keyboard_sound" to true,
            "learning" to false,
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
            Backup.PHRASES to "\uFEFFこんにちは\n".toByteArray()))
        assertEquals(mapOf(Backup.PHRASES to "こんにちは\n"), c.files)
    }

    @Test fun rejectsNonBackups() {
        assertFails("not a zip".toByteArray())
        assertFails(zip(Backup.PHRASES to "x".toByteArray()))                       // 目印が無い
        assertFails(zip(Backup.MANIFEST to "something\nformat\t1\n".toByteArray()))  // 目印が違う
        assertFails(zip(manifest(format = 2)))                                     // 新しい形
    }

    @Test fun rejectsTooLargeEntries() {
        assertFails(zip(manifest(), Backup.LEARNING to ByteArray(Backup.MAX_ENTRY_BYTES + 1) { 'a'.code.toByte() }))
        assertTrue(read(zip(manifest(), Backup.LEARNING to ByteArray(1000) { 'a'.code.toByte() })).files.containsKey(Backup.LEARNING))
    }
}
