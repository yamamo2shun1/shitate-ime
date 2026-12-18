package app.shitate.ime.config

import java.nio.charset.Charset
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ConfigFileTest {

    private val table = "# コメント\nca\tか\nkk\tっ\tk\n"

    @Test
    fun exportIsUtf8WithLfAndLastNewline() {
        assertArrayEquals("ca\tか\nci\tき\n".toByteArray(Charsets.UTF_8), ConfigFile.encode("ca\tか\r\nci\tき"))
        assertArrayEquals(ByteArray(0), ConfigFile.encode(""))
    }

    @Test
    fun exportedFileReadsBackTheSame() {
        assertEquals(table, ConfigFile.decode(ConfigFile.encode(table)))
    }

    @Test
    fun readsUtf8WithAndWithoutBom() {
        assertEquals(table, ConfigFile.decode(table.toByteArray(Charsets.UTF_8)))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        assertEquals(table, ConfigFile.decode(bom + table.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun readsUtf16WithBom() {
        assertEquals(table, ConfigFile.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + table.toByteArray(Charsets.UTF_16LE)))
        assertEquals(table, ConfigFile.decode(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + table.toByteArray(Charsets.UTF_16BE)))
    }

    @Test
    fun readsShiftJisMadeOnWindows() {
        val sjis = "ca\tか\r\nkk\tっ\tk\r\n".toByteArray(Charset.forName("windows-31j"))
        assertEquals("ca\tか\nkk\tっ\tk\n", ConfigFile.decode(sjis))
    }

    @Test
    fun crlfAndCrBecomeLf() {
        assertEquals("a\tあ\ni\tい\nu\tう", ConfigFile.decode("a\tあ\r\ni\tい\ru\tう".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun importedTableIsCheckedLikeTyped() {
        val check = ConfigKind.ROMAJI.check(ConfigFile.decode("ca\tか\r\nci\tき\r\n".toByteArray(Charsets.UTF_8)))
        assertEquals(2, check.entries)
        assertEquals(emptyList<String>(), check.errors)
    }
}
