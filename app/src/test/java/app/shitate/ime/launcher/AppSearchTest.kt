package app.shitate.ime.launcher

import app.shitate.ime.romaji.RomajiTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppSearchTest {
    private val table = RomajiTable.parse(File("src/main/assets/romaji_default.tsv").readText())
    private val apps = listOf("1Password", "Calendar", "Chrome", "Google Maps", "YouTube", "カメラ", "カレンダー", "メモ", "設定", "電話", "連絡帳")

    private fun search(typed: String, vararg words: String): List<String> =
        AppSearch.search(apps, AppSearch.Query(typed, table), words.toList()) { it }

    @Test fun emptyQueryKeepsAll() = assertEquals(apps, search(""))

    @Test fun latinNames() {
        assertEquals(listOf("Chrome"), search("chr"))
        assertEquals(listOf("Chrome"), search("CHR"))
        assertEquals(listOf("1Password"), search("1pa"))
        // 途中の語の頭、続けて打った名前、名前の途中
        assertEquals(listOf("Google Maps"), search("maps"))
        assertEquals(listOf("Google Maps"), search("googlem"))
        assertEquals(listOf("YouTube"), search("tube"))
    }

    @Test fun kanaNames() {
        assertEquals(listOf("カメラ"), search("kamera"))
        assertEquals(listOf("カレンダー"), search("karenda-"))
        // 打ちかけのキーがあるときは、名前の先頭だけと比べる (mem の「め」でカメラを出さない)
        assertEquals(listOf("メモ"), search("mem"))
        // 英字の途中 (Chrome の me)、かなの途中 (カメラ の め) は後ろ
        assertEquals(listOf("メモ", "Chrome", "カメラ"), search("me"))
    }

    @Test fun kanjiNamesByWords() {
        assertEquals(emptyList<String>(), search("settei"))
        assertEquals(listOf("設定"), search("settei", "設定", "せってい", "セッテイ"))
        assertEquals(listOf("電話"), search("den", "電", "伝"))
        assertEquals(listOf("Chrome"), search("kuro-mu", "クローム", "Chrome"))
        // 英字の語は名前の途中とは比べない
        assertEquals(emptyList<String>(), search("tyu-bu", "tube"))
    }

    @Test fun betterMatchesComeFirst() {
        // ca: 先頭が合う Calendar だけ。読みは「か」にならない
        assertEquals("Calendar", search("ca").first())
        assertEquals(listOf("カメラ", "カレンダー"), search("ka"))
    }

    @Test fun reading() {
        assertEquals("せってい", AppSearch.Query("settei", table).reading)
        // 最後の n は「ん」として引く
        assertEquals("しゃしん", AppSearch.Query("syasin", table).reading)
        assertEquals("せっt", AppSearch.Query("sett", table).display)
        // 1 字の読みと、ローマ字として読めないものは引かない
        assertTrue(AppSearch.Query("se", table).reading.isEmpty())
        assertTrue(AppSearch.Query("chrome", table).kana.isEmpty())
    }
}
