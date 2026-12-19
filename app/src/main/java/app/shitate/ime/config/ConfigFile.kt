package app.shitate.ime.config

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * ローマ字テーブル・キーバインド設定をファイルに書き出す・ファイルから読み込むときの文字コードと改行の扱い
 * (Android に依存しないので単体テストできる)。
 *
 * 書き出しは UTF-8 (BOM なし)・改行は LF。
 * 読み込みは、BOM があれば UTF-8 / UTF-16 として読み、無ければ UTF-8 として読めるかを見て、
 * 読めなければ Shift_JIS (Windows-31J) として読む (Windows で作った表を読めるように)。改行は LF にそろえる。
 */
object ConfigFile {

    /** 読み込めるファイルの大きさの上限 (既定のローマ字テーブルは約 3KB なので十分に大きい) */
    const val MAX_BYTES = 1_000_000

    fun encode(text: String): ByteArray {
        val lf = normalizeNewlines(text)
        return (if (lf.isEmpty() || lf.endsWith("\n")) lf else lf + "\n").toByteArray(Charsets.UTF_8)
    }

    fun decode(bytes: ByteArray): String {
        val text = when {
            bytes.startsWith(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.startsWith(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.startsWith(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> strictUtf8(bytes) ?: String(bytes, Charset.forName("windows-31j"))
        }
        return normalizeNewlines(text)
    }

    private fun normalizeNewlines(text: String): String = text.replace("\r\n", "\n").replace('\r', '\n')

    /** UTF-8 として正しく読めるときだけ読む (読めないバイトがあれば null) */
    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }

    private fun ByteArray.startsWith(vararg head: Int): Boolean =
        size >= head.size && head.indices.all { this[it] == head[it].toByte() }
}
