package app.shitate.ime.clip

/**
 * 定型文 ([PhraseList]) とクリップボードの履歴 ([ClipHistory])。Android に依存しない (単体テストで確かめる)。
 *
 * ファイルには 1 行に 1 つ書く。文の中の改行・タブ・\ は \n・\t・\\ にし、# で始まる文は \# にする
 * (# で始まる行と空行は読み飛ばすため)。
 */
object ClipText {
    /** 文を 1 行に書ける形にする */
    fun escape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for ((i, c) in s.withIndex()) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\t' -> sb.append("\\t")
                '\r' -> Unit
                '#' -> if (i == 0) sb.append("\\#") else sb.append(c)
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    /** [escape] の逆。分からない \x は x のまま */
    fun unescape(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val n = s[i + 1]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    /** 候補の帯などに 1 行で出す形 (改行は ⏎、長ければ [max] 字で切って …) */
    fun preview(s: String, max: Int): String {
        val one = s.trim().replace("\r\n", "\n").replace('\n', '⏎').replace('\t', ' ')
        return if (one.length <= max) one else one.take(max) + "…"
    }
}

/** 定型文の並び (登録した順。並べ替えもできる)。同じ文は 1 つだけ */
class PhraseList(items: List<String> = emptyList()) {
    private val list = ArrayList<String>(items)

    val items: List<String> get() = list
    val size: Int get() = list.size

    /** 足せない・直せない理由。[MISSING] は、直す元の文がもう無い */
    enum class Problem { EMPTY, TOO_LONG, DUPLICATE, FULL, MISSING }

    fun contains(text: String): Boolean = text in list

    /** 末尾に足す。足せなければ理由 */
    fun add(text: String): Problem? {
        check(text)?.let { return it }
        if (text in list) return Problem.DUPLICATE
        if (list.size >= MAX_ENTRIES) return Problem.FULL
        list.add(text)
        return null
    }

    // 直し・削除・並べ替えは、番号ではなく文で指す。ファイルを読み直すと ([resetTo])、改行の形だけが違う文が 1 つにまとまって番号がずれるため

    /** [old] を [text] に替える (並びの位置はそのまま)。替えられなければ理由 (そのときは何も変えない) */
    fun replace(old: String, text: String): Problem? {
        val i = list.indexOf(old)
        if (i < 0) return Problem.MISSING
        check(text)?.let { return it }
        if (list.indexOf(text).let { it >= 0 && it != i }) return Problem.DUPLICATE
        list[i] = text
        return null
    }

    /** [text] を消す。無ければ false */
    fun remove(text: String): Boolean = list.remove(text)

    /** [text] を、いまの位置から [to] が返す位置へ動かす (はみ出す分は端に収める)。無ければ何も変えずに false */
    fun move(text: String, to: (Int) -> Int): Boolean {
        val from = list.indexOf(text)
        if (from < 0) return false
        val t = to(from).coerceIn(0, list.lastIndex)
        if (from != t) list.add(t, list.removeAt(from))
        return true
    }

    /** [other] のうち、まだ無いものを末尾に足す (入りきらない分は足さない)。足した数 */
    fun merge(other: PhraseList): Int = other.list.count { add(it) == null }

    /** 中身を [other] と同じにする (このオブジェクトを持っているところからも、そう見える) */
    fun resetTo(other: PhraseList) {
        list.clear()
        list.addAll(other.list)
    }

    /** ファイルの中身 */
    fun serialize(): String = buildString {
        append("# Shitate IME の定型文。1 行に 1 つ (改行は \\n、タブは \\t、\\ は \\\\ と書く)\n")
        for (s in list) append(ClipText.escape(s)).append('\n')
    }

    private fun check(text: String): Problem? = when {
        text.isBlank() -> Problem.EMPTY
        text.length > MAX_LENGTH -> Problem.TOO_LONG
        else -> null
    }

    /** 読んだ結果。[skipped] は空・長すぎ・重なり・入りきらないで飛ばした行の数 */
    class Parsed(val phrases: PhraseList, val skipped: Int)

    companion object {
        const val MAX_ENTRIES = 200
        const val MAX_LENGTH = 2000

        fun parse(text: String): Parsed {
            val p = PhraseList()
            var skipped = 0
            for (raw in text.lineSequence()) {
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.startsWith("#")) continue
                if (p.add(ClipText.unescape(line)) != null) skipped++
            }
            return Parsed(p, skipped)
        }
    }
}

/**
 * クリップボードの履歴。新しい順に、固定していないものは [MAX_UNPINNED] 件まで・[KEEP_MS] (1 時間) まで持つ。
 * 固定したもの ([Item.pinned]) は時間がたっても消さない。同じ文をもう一度コピーしたら先頭に寄せる。
 */
class ClipHistory(items: List<Item> = emptyList()) {
    data class Item(val text: String, val time: Long, val pinned: Boolean = false)

    private val list = ArrayList<Item>(items)

    /** 新しい順 (固定したものも同じ並びの中) */
    val items: List<Item> get() = list
    val size: Int get() = list.size

    /**
     * コピーした文を足す。空・長すぎるもの、[copiedAt] (コピーした時刻。分からなければ 0) が
     * [ignoreUpTo] まで (消した・残さなかったコピーの通知が遅れて届いたとき) のものは足さない。足したら true。
     * [ignoreUpTo] があれば、時刻が分からないものも足さない (残さなかったコピーかもしれない)
     */
    fun add(text: String, now: Long, copiedAt: Long = 0L, ignoreUpTo: Long = 0L): Boolean {
        if (ignoreUpTo > 0L && copiedAt <= ignoreUpTo) return false
        if (text.isBlank() || text.length > MAX_LENGTH) return false
        val i = list.indexOfFirst { it.text == text }
        val pinned = i >= 0 && list[i].pinned
        if (i >= 0) list.removeAt(i)
        list.add(0, Item(text, now, pinned))
        trim(now)
        return true
    }

    /**
     * [time] にコピーした文を、まだ履歴に無ければ時刻の順の場所に足す (ほかの IME を使っていた間のコピーを、後から拾うとき)。
     * すでにある・空・長すぎる・[KEEP_MS] より前のもの、[ignoreUpTo] までにコピーしたもの (消した・残さなかったコピー) は足さない。足したら true
     */
    fun addIfMissing(text: String, time: Long, now: Long, ignoreUpTo: Long = 0L): Boolean {
        if (time <= ignoreUpTo) return false
        if (text.isBlank() || text.length > MAX_LENGTH || list.any { it.text == text }) return false
        val t = minOf(time, now)
        if (now - t > KEEP_MS) return false
        val at = list.indexOfFirst { it.time < t }.let { if (it < 0) list.size else it }
        list.add(at, Item(text, t))
        trim(now)
        return list.any { it.text == text }
    }

    /** 古いもの (固定していなくて [KEEP_MS] より前) と、多すぎる分を消す。変わったら true */
    fun trim(now: Long): Boolean {
        val before = list.size
        list.removeAll { !it.pinned && now - it.time > KEEP_MS }
        var unpinned = 0
        list.removeAll { !it.pinned && ++unpinned > MAX_UNPINNED }
        return list.size != before
    }

    fun setPinned(text: String, pinned: Boolean) {
        val i = list.indexOfFirst { it.text == text }
        if (i >= 0) list[i] = list[i].copy(pinned = pinned)
    }

    fun remove(text: String) {
        list.removeAll { it.text == text }
    }

    fun clear() {
        list.clear()
    }

    /** ファイルの中身: 1 行に「時刻 (ミリ秒) TAB 固定 (1/0) TAB 文」 */
    fun serialize(): String = buildString {
        for (it in list) append(it.time).append('\t').append(if (it.pinned) '1' else '0').append('\t').append(ClipText.escape(it.text)).append('\n')
    }

    companion object {
        const val MAX_UNPINNED = 20
        const val MAX_LENGTH = 10000
        const val KEEP_MS = 60L * 60 * 1000

        /** 読めない行は飛ばす */
        fun parse(text: String): ClipHistory {
            val items = ArrayList<Item>()
            for (raw in text.lineSequence()) {
                val cols = raw.trimEnd('\r').split('\t', limit = 3)
                if (cols.size < 3) continue
                val time = cols[0].toLongOrNull() ?: continue
                val s = ClipText.unescape(cols[2])
                if (s.isEmpty() || items.any { it.text == s }) continue
                items.add(Item(s, time, cols[1] == "1"))
            }
            return ClipHistory(items)
        }
    }
}
