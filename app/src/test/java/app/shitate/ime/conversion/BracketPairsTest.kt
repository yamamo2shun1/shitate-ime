package app.shitate.ime.conversion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BracketPairsTest {

    @Test fun pairs() {
        for (p in listOf("「」", "（）", "『』", "【】", "()", "[]", "“”", "｢｣")) assertTrue(p, BracketPairs.isPair(p))
    }

    @Test fun notPairs() {
        // 片方だけ・組み合わせが違う・中身やほかの字がある・対が 2 つ・開きと閉じが同じ字
        val others = listOf("", "「", "」", "」「", "「）", "（)", "「あ」", "二重「」", "「」「」", "（（））", "\"\"", "''", "括弧")
        for (t in others) assertFalse(t, BracketPairs.isPair(t))
    }

    @Test fun insidePair() {
        assertTrue(BracketPairs.isInside("「」", "彼は「", "」と"))
        // 対の後ろ・前にある、中に字がある、対でない
        assertFalse(BracketPairs.isInside("「」", "彼は「」", "と"))
        assertFalse(BracketPairs.isInside("「」", "彼は", "「」と"))
        assertFalse(BracketPairs.isInside("「」", "「あ", "」"))
        assertFalse(BracketPairs.isInside("「」", "", ""))
        assertFalse(BracketPairs.isInside("括弧", "括", "弧"))
    }
}
