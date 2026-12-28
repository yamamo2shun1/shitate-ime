package app.shitate.ime.backup

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 学習・AI 学習・ユーザー辞書・定型文・ローマ字テーブルとキーバインド設定・設定の値を 1 つの zip にまとめる形 (Android に依存しないので単体テストできる)。
 *
 * zip の中身:
 * - [MANIFEST]: 「Shitate IME backup」の 1 行目と、形の版 (format)・書き出したアプリの版 (app)
 * - [FILES] のうち中身があるもの: アプリの中のファイルと同じ名前・同じ中身 (UTF-8)
 * - [SETTINGS]: 設定の値。1 行に「名前 タブ 種類 (bool / int / string) タブ 値」。値の \ タブ 改行は \\ \t \n \r に置き換える。
 *   値が 1 つも無くても必ず最後に書くので、これが無い zip は書き出しが途中で止まったものとして断る
 *
 * クリップボードの履歴は、パスワードなどが混じるので入れない。
 * 読むときは、知っている名前の項目だけを読み、知らない項目・知らない設定・種類の合わない設定の値は飛ばす。
 */
object Backup {
    const val FORMAT = 1
    const val MANIFEST = "shitate_backup.txt"
    const val SETTINGS = "settings.tsv"
    private const val MAGIC = "Shitate IME backup"
    private const val BROKEN = "ファイルが途中で切れているか、壊れています"

    const val LEARNING = "learning.tsv"
    const val AI_LEARNING = "ai_learning.txt"
    const val USER_DICTIONARY = "userdict.tsv"
    const val PHRASES = "phrases.txt"
    const val ROMAJI = "romaji_user.tsv"
    const val KEYMAP = "keymap_user.tsv"
    val FILES = listOf(LEARNING, AI_LEARNING, USER_DICTIONARY, PHRASES, ROMAJI, KEYMAP)

    /** zip の中の 1 項目と、zip 全体の大きさの上限 (読むとき。壊れたファイルや大きすぎるファイルで止まらないように) */
    const val MAX_ENTRY_BYTES = 8_000_000
    const val MAX_TOTAL_BYTES = 24_000_000

    enum class Type(val key: String) { BOOL("bool"), INT("int"), STRING("string") }

    /** バックアップに入れる設定の名前と種類 (アプリの設定 app_settings のうち、これだけを書き・読む) */
    val SETTING_KEYS: Map<String, Type> = linkedMapOf(
        "punctuation" to Type.STRING,
        "full_width_digits" to Type.BOOL,
        "full_width_symbols" to Type.BOOL,
        "full_width_space" to Type.BOOL,
        "clip_history_enabled" to Type.BOOL,
        "launcher_recent" to Type.BOOL,
        "keyboard_theme" to Type.STRING,
        "keyboard_custom_colors" to Type.STRING,
        "keyboard_height_percent" to Type.INT,
        "keyboard_enter_width_percent" to Type.INT,
        "keyboard_side" to Type.STRING,
        "keyboard_all_labels" to Type.BOOL,
        "keyboard_all_labels_alpha" to Type.BOOL,
        "keyboard_all_labels_number" to Type.BOOL,
        "keyboard_symbol_labels" to Type.BOOL,
        "keyboard_symbol_labels_alpha" to Type.BOOL,
        "keyboard_symbol_labels_number" to Type.BOOL,
        "keyboard_preview" to Type.BOOL,
        "keyboard_vibrate" to Type.BOOL,
        "keyboard_sound" to Type.BOOL,
        "keyboard_enter_segment" to Type.BOOL,
        "bar_text_percent" to Type.INT,
        "keyboard_recent_symbols" to Type.STRING,
        "learning" to Type.BOOL,
        "learn_unknown_words" to Type.BOOL,
        "ai_learning" to Type.BOOL,
        "theme" to Type.STRING,
    )

    /** 読んだバックアップ: ファイルの中身 (名前 → 中身。入っていないものは無い) と設定の値、書き出したアプリの版 */
    class Contents(val files: Map<String, String>, val settings: Map<String, Any>, val appVersion: String?)

    /** [files] (中身が空のものは入れない) と [settings] (知らない名前・種類の合わない値は入れない) を zip にして書く */
    fun write(out: OutputStream, files: Map<String, String>, settings: Map<String, Any?>, appVersion: String) {
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(MANIFEST, "$MAGIC\nformat\t$FORMAT\napp\t${escape(appVersion)}\n")
            for (name in FILES) {
                val text = files[name] ?: continue
                if (text.isNotBlank()) put(name, text)
            }
            put(SETTINGS, serializeSettings(settings))
        }
    }

    /** zip を読む。バックアップでない・途中で切れている・形が新しすぎる・大きすぎるときは例外 ([IOException]) */
    fun read(input: InputStream): Contents {
        val entries = try {
            readEntries(input)
        } catch (e: EOFException) {
            throw IOException(BROKEN, e)
        } catch (e: ZipException) {
            throw IOException(BROKEN, e)
        }
        val manifest = entries[MANIFEST] ?: throw IOException("Shitate IME のバックアップではありません")
        val lines = manifest.lines()
        if (lines.firstOrNull()?.trim() != MAGIC) throw IOException("Shitate IME のバックアップではありません")
        val fields = lines.drop(1).mapNotNull { l -> l.split('\t', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val format = fields["format"]?.trim()?.toIntOrNull() ?: throw IOException("バックアップの形が分かりません")
        if (format > FORMAT) throw IOException("新しい版のアプリで書き出したバックアップです。アプリを更新してください")
        val settings = entries[SETTINGS] ?: throw IOException(BROKEN)
        // AI 学習は中身が空になることが無いので、項目があって空白だけなら壊れている (無いのは、前の版で書き出したか、学んでいないとき)
        if (entries[AI_LEARNING]?.isBlank() == true) throw IOException(BROKEN)
        val files = FILES.mapNotNull { n -> entries[n]?.takeIf { it.isNotBlank() }?.let { n to it } }.toMap()
        return Contents(files, parseSettings(settings), fields["app"]?.let { unescape(it) })
    }

    /** zip の中の、知っている名前の項目 (名前 → 中身) */
    private fun readEntries(input: InputStream): Map<String, String> {
        val entries = HashMap<String, String>()
        var total = 0L
        ZipInputStream(input).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                val name = e.name
                if (e.isDirectory || (name != MANIFEST && name != SETTINGS && name !in FILES)) continue
                if (name in entries) throw IOException("同じ名前の項目が 2 つあります: $name")
                val bytes = readUpTo(zip, MAX_ENTRY_BYTES) ?: throw IOException("大きすぎる項目があります: $name")
                total += bytes.size
                if (total > MAX_TOTAL_BYTES) throw IOException("中身が大きすぎます")
                entries[name] = decode(bytes)
            }
        }
        return entries
    }

    /** 設定の値を [SETTINGS] の中身にする (知らない名前・種類の合わない値は書かない) */
    fun serializeSettings(settings: Map<String, Any?>): String = buildString {
        for ((key, type) in SETTING_KEYS) {
            val v = settings[key] ?: continue
            val text = when {
                type == Type.BOOL && v is Boolean -> v.toString()
                type == Type.INT && v is Int -> v.toString()
                type == Type.STRING && v is String -> escape(v)
                else -> continue
            }
            append(key).append('\t').append(type.key).append('\t').append(text).append('\n')
        }
    }

    /** [SETTINGS] の中身を読む (知らない名前・種類の合わない行・読めない値は飛ばす) */
    fun parseSettings(text: String): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        for (line in text.split('\n')) {
            val f = line.removeSuffix("\r").split('\t', limit = 3)
            if (f.size != 3) continue
            val type = SETTING_KEYS[f[0]] ?: continue
            if (f[1] != type.key) continue
            out[f[0]] = when (type) {
                Type.BOOL -> f[2].toBooleanStrictOrNull() ?: continue
                Type.INT -> f[2].toIntOrNull() ?: continue
                Type.STRING -> unescape(f[2])
            }
        }
        return out
    }

    internal fun escape(s: String): String = buildString {
        for (c in s) when (c) {
            '\\' -> append("\\\\")
            '\t' -> append("\\t")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            else -> append(c)
        }
    }

    internal fun unescape(s: String): String = buildString {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    't' -> append('\t')
                    'n' -> append('\n')
                    'r' -> append('\r')
                    else -> append(s[i + 1])
                }
                i += 2
            } else {
                append(c)
                i++
            }
        }
    }

    /** UTF-8 (頭の BOM は外す) */
    private fun decode(bytes: ByteArray): String {
        val bom = bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        return if (bom) String(bytes, 3, bytes.size - 3, Charsets.UTF_8) else String(bytes, Charsets.UTF_8)
    }

    /** [limit] バイトまで読む。超えたら null */
    private fun readUpTo(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            if (out.size() + n > limit) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
