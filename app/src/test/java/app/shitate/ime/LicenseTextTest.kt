package app.shitate.ime

import app.shitate.ime.LicenseText.Block
import app.shitate.ime.LicenseText.Style
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenseTextTest {

    @Test
    fun markdownMarksAreNotShown() {
        val md = """
            # 題

            説明の 1 行目
            https://example.com/a

            - 項目 1
            - 項目 2

            ## 1. 見出し
            本文
            ### 小見出し

            ```
            # これはコードの中
            - これも
            ```
        """.trimIndent()
        assertEquals(
            listOf(
                Block(Style.TITLE, "題"),
                Block(Style.BODY, "説明の 1 行目\nhttps://example.com/a"),
                Block(Style.BODY, "・項目 1\n・項目 2"),
                Block(Style.HEADING, "1. 見出し"),
                Block(Style.BODY, "本文"),
                Block(Style.SUBHEADING, "小見出し"),
                Block(Style.CODE, "# これはコードの中\n- これも"),
            ),
            LicenseText.parseMarkdown(md),
        )
    }

    @Test
    fun urlsStopAtParenthesesAndJapanese() {
        fun urls(text: String) = LicenseText.urlRanges(text).map { (a, b) -> text.substring(a, b) }
        assertEquals(listOf("https://creativecommons.org/licenses/by-sa/4.0/"),
            urls("全体が CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/) で配布"))
        assertEquals(listOf("https://github.com/google/mozc"), urls("表 (https://github.com/google/mozc の src/data/)。"))
        assertEquals(listOf("http://wordlist.aspell.net/"), urls("http://wordlist.aspell.net/"))
        assertEquals(listOf("https://llvm.org/LICENSE.txt"), urls("見る: https://llvm.org/LICENSE.txt."))
        assertEquals(emptyList<String>(), urls("Toshinori Sato (@overlast)"))
    }

    /** 実際の一覧で、記号が残らず、URL がすべて見つかる */
    @Test
    fun noticesFileHasNoMarksLeft() {
        val text = File("src/main/assets/licenses/THIRD_PARTY_NOTICES.md").readText()
        val blocks = LicenseText.parseMarkdown(text)
        for (b in blocks.filter { it.style != Style.CODE }) {
            for (line in b.text.lines()) {
                assertFalse("記号が残っている: $line", line.startsWith("#") || line.startsWith("- ") || line.startsWith("```"))
            }
        }
        val urlsInFile = Regex("https?://").findAll(text).count()
        val linked = blocks.sumOf { LicenseText.urlRanges(it.text).size }
        assertEquals(urlsInFile, linked)
        assertTrue(blocks.first().style == Style.TITLE)
    }
}
