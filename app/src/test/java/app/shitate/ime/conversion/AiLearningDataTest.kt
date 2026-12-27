package app.shitate.ime.conversion

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Base64
import java.util.Random
import java.util.zip.DeflaterOutputStream

class AiLearningDataTest {
    private val header = "# Shitate IME AI learning v1"

    private fun pack(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(ByteArrayOutputStream().also { o -> DeflaterOutputStream(o).use { it.write(bytes) } }.toByteArray())

    private val model = "model\t831ebece\t2\t${pack(ByteArray(8))}"
    private val words = "words\t${AiLearningData.WORDS}\t${pack(ByteArray(AiLearningData.WORDS * 4))}"

    private fun text(m: String = model, w: String = words, h: String = header) = "$h\n$m\n$w\n"

    private fun floats(n: Int, at: Int, v: Float) = ByteArray(n * 4).also { b ->
        val bits = v.toRawBits()
        for (i in 0 until 4) b[at * 4 + i] = (bits shr (8 * i)).toByte()
    }

    private fun assertBroken(label: String, text: String) {
        try {
            AiLearningData.parse(text)
        } catch (e: IOException) {
            return
        }
        fail("読めてしまった: $label")
    }

    @Test fun roundTrip() {
        val r = Random(1)
        // 値がすべて埋まっていても、バックアップの 1 項目の上限に収まる
        val d = AiLearningData(0x831ebece.toInt(), FloatArray(4160) { r.nextFloat() - 0.5f }, FloatArray(AiLearningData.WORDS) { r.nextFloat() * 4 - 2 })
        val s = d.serialize()
        assertTrue("${s.length}", s.length < 1_000_000)
        val e = AiLearningData.parse(s)
        assertEquals(d.modelTag, e.modelTag)
        assertArrayEquals(d.model, e.model, 0f)
        assertArrayEquals(d.words, e.words, 0f)
        assertEquals(s, e.serialize())
        assertEquals(2, AiLearningData.parse(text()).model.size)
        // 端の値は壊れていない
        val edge = AiLearningData.parse(text(w = "words\t${AiLearningData.WORDS}\t${pack(floats(AiLearningData.WORDS, 7, -2f))}"))
        assertEquals(-2f, edge.words[7], 0f)
    }

    @Test fun rejectsBrokenText() {
        val n = AiLearningData.WORDS
        assertBroken("空", "")
        assertBroken("見出し", text(h = "# other"))
        assertBroken("行が足りない", "$header\n$model\n")
        assertBroken("行が余る", text() + "x\n")
        assertBroken("印", text(m = "model\tzz\t2\t${pack(ByteArray(8))}"))
        for (count in listOf("0", "-1", "${AiLearningData.MAX_MODEL + 1}", "2147483647", "x")) {
            assertBroken("モデルの個数 $count", text(m = "model\t831ebece\t$count\t${pack(ByteArray(8))}"))
        }
        assertBroken("表の個数", text(w = "words\t${n * 2}\t${pack(ByteArray(n * 8))}"))
        assertBroken("Base64 でない", text(m = "model\t831ebece\t2\t***"))
        assertBroken("圧縮の形でない", text(m = "model\t831ebece\t2\t${Base64.getEncoder().encodeToString(ByteArray(20) { 7 })}"))
        assertBroken("足りない", text(m = "model\t831ebece\t2\t${pack(ByteArray(7))}"))
        assertBroken("余る", text(m = "model\t831ebece\t2\t${pack(ByteArray(9))}"))
        // 展開すると 64 MB になるもの (個数の分しか展開しない)
        assertBroken("大きすぎる", text(w = "words\t$n\t${pack(ByteArray(64 shl 20))}"))
        for ((label, v) in listOf("NaN" to Float.NaN, "無限大" to Float.POSITIVE_INFINITY)) {
            assertBroken("モデルに $label", text(m = "model\t831ebece\t2\t${pack(floats(2, 1, v))}"))
            assertBroken("表に $label", text(w = "words\t$n\t${pack(floats(n, n - 1, v))}"))
        }
        assertBroken("表の値の範囲", text(w = "words\t$n\t${pack(floats(n, 3, 2.01f))}"))
    }

    @Test fun rejectsEveryTruncation() {
        val s = text()
        // 最後の改行だけが欠けたものは、中身がそろっている
        for (n in 0 until s.length - 1) assertBroken("$n / ${s.length}", s.take(n))
    }
}
