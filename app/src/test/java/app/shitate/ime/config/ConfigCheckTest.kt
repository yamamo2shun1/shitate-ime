package app.shitate.ime.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ConfigCheckTest {
    @Test fun defaultTablesHaveNoErrors() {
        // 単体テストの作業フォルダはモジュール (app/) の直下
        for (kind in ConfigKind.entries) {
            val check = kind.check(File("src/main/assets/${kind.defaultAsset}").readText())
            assertTrue("${kind.defaultAsset} の読めない行: ${check.errors}", check.errors.isEmpty())
            assertTrue(check.entries > 0)
        }
    }

    @Test fun romajiErrorsHaveLineNumberAndReason() {
        val text = listOf(
            "# コメント",
            "ca\tか",
            "ci き",            // スペース区切り (タブがない)
            "\tき",             // 入力が空
            "cx\t\t",           // 出力も残す文字も空
            "cc\tっ\tcc",       // 残す文字が入力と同じ
            "ce\tけ\t\textra",  // 列が多すぎる
            "",
            "cya\tきゃ",
        ).joinToString("\n")
        val check = ConfigKind.ROMAJI.check(text)
        assertEquals(2, check.entries)
        assertEquals(5, check.errors.size)
        assertTrue(check.errors[0], check.errors[0].startsWith("3 行目: タブ"))
        assertTrue(check.errors[1], check.errors[1].startsWith("4 行目: 入力が空"))
        assertTrue(check.errors[2], check.errors[2].startsWith("5 行目: 出力も"))
        assertTrue(check.errors[3], check.errors[3].startsWith("6 行目: 次の入力に残す文字が入力と同じ"))
        assertTrue(check.errors[4], check.errors[4].startsWith("7 行目: 列が多すぎます"))
    }

    @Test fun keymapErrorsSayWhichColumnIsWrong() {
        val text = listOf(
            "Direct\tCtrl+Backspace\tToggleMode",
            "Somewhere\tSpace\tConvert",
            "Composition\tCtrl+Hoge\tConvert",
            "Composition\tSpace\tFly",
            "Composition Space Convert",
        ).joinToString("\n")
        val check = ConfigKind.KEYMAP.check(text)
        assertEquals(1, check.entries)
        assertEquals(4, check.errors.size)
        assertTrue(check.errors[0], check.errors[0].startsWith("2 行目: 状態「Somewhere」"))
        assertTrue(check.errors[1], check.errors[1].startsWith("3 行目: キー「Ctrl+Hoge」"))
        assertTrue(check.errors[2], check.errors[2].startsWith("4 行目: 動作「Fly」"))
        assertTrue(check.errors[3], check.errors[3].startsWith("5 行目: タブ"))
    }

    @Test fun windowsLineEndingsAreFine() {
        val check = ConfigKind.ROMAJI.check("ca\tか\r\nci\tき\r\n")
        assertEquals(2, check.entries)
        assertTrue(check.errors.isEmpty())
    }
}
