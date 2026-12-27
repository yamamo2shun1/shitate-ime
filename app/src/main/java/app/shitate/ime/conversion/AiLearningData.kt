package app.shitate.ime.conversion

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.DataFormatException
import java.util.zip.Deflater
import java.util.zip.Inflater

/**
 * AI 学習で育てた中身 (数値だけ。確定した文は入っていない) と、その保存の形。Android に依存しない (単体テストで確かめる)。
 *
 * @param modelTag [model] を育てた変換モデルの印
 * @param model 変換の点数に上乗せする小さいモデルの数。変換モデルごとに別のもの
 * @param words 表記ごとの点数の表 ([WORDS] 個)。変換モデルを替えても引き継ぐ
 */
class AiLearningData(val modelTag: Int, val model: FloatArray, val words: FloatArray) {

    /**
     * 保存する形: 見出し、「model タブ 印 タブ 個数 タブ 中身」、「words タブ 個数 タブ 中身」の 3 行。
     * 中身は float (リトルエンディアン) の並びを圧縮して Base64 にしたもの
     */
    fun serialize(): String = "$HEADER\nmodel\t%08x\t%d\t%s\nwords\t%d\t%s\n".format(modelTag, model.size, pack(model), words.size, pack(words))

    companion object {
        private const val HEADER = "# Shitate IME AI learning v1"

        /** 表記ごとの点数の表の個数 (2^17。ai_learn.h の config と同じ) */
        const val WORDS = 1 shl 17

        /** モデルの分の個数の上限 (いまの標準のモデルは 4,160 個、軽量は 2,112 個) */
        const val MAX_MODEL = 16_384

        /** 表の点数の絶対値の上限 (ai_learn.h の config の cap と同じ) */
        const val WORD_CAP = 2.0f

        /**
         * [serialize] の形を読む。壊れていれば例外 ([IOException])。
         * 個数を先に確かめ、展開はその個数の分の入れ物にだけ行うので、壊れたファイルでもメモリを使い切らない
         */
        fun parse(text: String): AiLearningData {
            val lines = text.removeSuffix("\n").split('\n')
            if (lines.size != 3 || lines[0] != HEADER) broken()
            val m = lines[1].split('\t')
            val w = lines[2].split('\t')
            if (m.size != 4 || m[0] != "model" || w.size != 3 || w[0] != "words") broken()
            val tag = m[1].takeIf { it.length == 8 }?.toUIntOrNull(16)?.toInt() ?: broken()
            val modelSize = m[2].toIntOrNull()?.takeIf { it in 1..MAX_MODEL } ?: broken()
            if (w[1].toIntOrNull() != WORDS) broken()
            val model = unpack(m[3], modelSize)
            val words = unpack(w[2], WORDS)
            if (model.any { !it.isFinite() } || words.any { !it.isFinite() || it < -WORD_CAP || it > WORD_CAP }) broken()
            return AiLearningData(tag, model, words)
        }

        private fun broken(): Nothing = throw IOException("AI 学習の中身が壊れています")

        private fun pack(v: FloatArray): String {
            val raw = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN).also { it.asFloatBuffer().put(v) }.array()
            val d = Deflater()
            try {
                d.setInput(raw)
                d.finish()
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                while (!d.finished()) out.write(buf, 0, d.deflate(buf))
                return Base64.getEncoder().encodeToString(out.toByteArray())
            } finally {
                d.end()
            }
        }

        /** [pack] の逆。ちょうど [n] 個でなければ例外 */
        private fun unpack(text: String, n: Int): FloatArray {
            val packed = try {
                Base64.getDecoder().decode(text)
            } catch (e: IllegalArgumentException) {
                broken()
            }
            val raw = ByteArray(n * 4)
            val inflater = Inflater()
            try {
                inflater.setInput(packed)
                var len = 0
                while (len < raw.size) {
                    val k = inflater.inflate(raw, len, raw.size - len)
                    if (k == 0) broken()
                    len += k
                }
                // 終わりの印まで読めて、余りが無いことを確かめる
                if (!inflater.finished() && (inflater.inflate(ByteArray(1)) != 0 || !inflater.finished())) broken()
                if (inflater.remaining != 0) broken()
            } catch (e: DataFormatException) {
                broken()
            } finally {
                inflater.end()
            }
            return FloatArray(n).also { ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
        }
    }
}
