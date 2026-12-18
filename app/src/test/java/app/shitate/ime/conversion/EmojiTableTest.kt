package app.shitate.ime.conversion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EmojiTableTest {
    @Test fun parseSkipsCommentsAndBlankLines() {
        val t = EmojiTable.parse("# コメント\n\nなく\t😢\t😭\r\nだめ\n\tx\nなく\t😭\t(T_T)\n")
        assertEquals(listOf("😢", "😭", "(T_T)"), t.lookup("なく"))
        assertEquals(emptyList<String>(), t.lookup("だめ"))
        assertEquals(1, t.size)
    }

    @Test fun keepsSpacesInKaomoji() {
        val t = EmojiTable.parse("ぺこり\tm(_ _)m\tm(__)m\n")
        assertEquals(listOf("m(_ _)m", "m(__)m"), t.lookup("ぺこり"))
    }

    @Test fun bundledTable() {
        val t = EmojiTable.parse(File("src/main/assets/emoji_table.tsv").readText())
        assertTrue(t.size > 500)
        assertTrue("😠" in t.lookup("おこる"))
        assertTrue("\\(^o^)/" in t.lookup("ばんざい"))
    }
}
