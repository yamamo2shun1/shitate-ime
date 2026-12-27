package app.shitate.ime.conversion

/**
 * 変換中の状態: 文節ごとの読みと候補、いま選んでいる (フォーカスのある) 文節。
 *
 * - 変換を始めると、文全体を変換して 1 位の候補を文節に分ける ([start])
 * - 文節を左右に移り ([focusLeft] / [focusRight])、選んでいる文節の候補を選ぶ ([next] / [prev] / [select])
 * - 選んでいる文節を 1 字縮める・伸ばす ([shrink] / [extend]) と、その文節を変換し直し、後ろは文として変換し直す
 * - 先頭から選んでいる文節までを確定し、残りを変換中のまま続ける ([splitAtFocus])
 * - [learning] があれば、覚えた表記を文節の 1 位にし、候補の並びの前に寄せる。覚えた表記は忘れさせられる ([isLearned] / [forget])。
 *   文節に覚えた表記が無くても、頭の語 (付属語の前まで) に覚えた表記があれば、それに付属語をつけて 1 位にする。
 *   覚えた文節の区切りがあれば、エンジンの区切りをその区切りに直す ([phrasesFor])
 * - [ai] (AI 学習を使うとき) なら、覚えた表記の中にエンジンの 1 位があれば、最後に選んだものではなくエンジンの 1 位を出す
 * - [dictionary] (ユーザー辞書) があれば、読みがちょうど一致する登録語を候補の並びの前に寄せる
 *   (読み全体が登録語の読みなら、1 つの文節にして登録語を 1 位にする)
 * - [emoji] (絵文字・顔文字の表) があれば、読みがちょうど一致する分をエンジンの候補の後ろに足す
 * - 数字だけの文節には、エンジンに無い数字の形 (丸数字・ローマ数字・大字など、[NumberForms]) をエンジンの候補の後ろに足す
 *
 * エンジンは [Converter] を通して呼ぶ (単体テストでは偽物に差し替える)。Android に依存しない。
 */
class Conversion private constructor(
    private val converter: Converter,
    /** 変換前の文字列の左右の文 (確定済み)。文節を変換し直すときの文脈に使う */
    val leftContext: String,
    private val rightContext: String,
    segments: List<Segment>,
    /** 打ったキーの並びと、読みの i 文字目がキーの何文字目までで決まったか (英数に変えるときに使う。分からなければ空) */
    private val keys: String = "",
    private val spanEnd: IntArray = IntArray(0),
    /** 変換の学習 (使わなければ null) */
    private val learning: Learning? = null,
    /** ユーザー辞書 (使わなければ null) */
    private val dictionary: UserDictionary? = null,
    /** 絵文字・顔文字の表 (使わなければ null) */
    private val emoji: EmojiTable? = null,
    /** 変換を始めたときの文節の区切り (読みの頭からの字数。頭と終わりは入れない)。区切りの学習で、変えたところを見る */
    private val startBounds: Set<Int> = emptySet(),
    /** AI 学習を使うか */
    private val ai: Boolean = false,
) {
    /** 変換エンジンの窓口 */
    interface Converter {
        /** 読みを文として変換し、1 位の候補を文節に分けたもの。変換できなければ空 */
        fun convertPhrases(left: String, reading: String, right: String, keys: String = "", spanEnd: IntArray = IntArray(0)): List<Phrase>

        /** 読みを 1 つの文節として変換した候補 (良い順)。変換できなければ空 */
        fun convertSegment(left: String, reading: String, right: String): List<String>
    }

    /**
     * 文節 1 つ。候補は、フォーカスが来たときにエンジンで引き直して増やす ([loaded])。
     * [headLength] / [tail] は、エンジンが文として変換したときの頭の語の読みの長さと付属語の表記 (分からなければ全体と空)。
     * [engine] は、覚えた表記・登録語などを当てる前のエンジンの 1 位 (エンジンの 1 位から作った文節でなければ null)。AI 学習で学ぶかを決めるのに使う
     */
    class Segment internal constructor(
        val reading: String,
        first: String,
        internal val headLength: Int = reading.length,
        internal val tail: String = "",
        internal val engine: String? = null,
    ) {
        /** 文節ができたときに 1 位に出した表記 (確定のときに、選び直したかを見る) */
        val initial: String = first
        var candidates: List<String> = buildCandidates(reading, first, emptyList())
            internal set
        var index: Int = 0
            internal set
        internal var loaded = false
        val current: String get() = candidates[index]
    }

    private val segs: MutableList<Segment> = segments.toMutableList()

    val segments: List<Segment> get() = segs

    /** いま選んでいる文節の番号 */
    var focus: Int = 0
        private set

    val focused: Segment get() = segs[focus]

    /** 読み全体 */
    val reading: String get() = segs.joinToString("") { it.reading }

    /** 入力欄に出す文字列 (文節ごとに選んでいる候補をつないだもの) */
    val text: String get() = segs.joinToString("") { it.current }

    /** [text] の中で、選んでいる文節の始まりと終わり */
    val focusStart: Int get() = segs.subList(0, focus).sumOf { it.current.length }
    val focusEnd: Int get() = focusStart + focused.current.length

    // ---- 候補 ----

    /** 選んでいる文節の候補を、エンジンで引き直していなければ引き直す (候補の帯に並べる前に呼ぶ) */
    fun loadFocused() {
        val s = focused
        if (s.loaded) return
        val current = s.current
        val more = order(s.reading, converter.convertSegment(leftOf(focus), s.reading, rightOf(focus)))
        s.candidates = buildCandidates(s.reading, current, more)
        s.index = 0
        s.loaded = true
    }

    fun next() {
        loadFocused()
        val s = focused
        s.index = (s.index + 1) % s.candidates.size
    }

    fun prev() {
        loadFocused()
        val s = focused
        s.index = (s.index - 1 + s.candidates.size) % s.candidates.size
    }

    fun select(i: Int) {
        loadFocused()
        if (i in focused.candidates.indices) focused.index = i
    }

    /** 選んでいる文節の候補 [i] が、覚えた表記か (文節の読みか、頭の語の読みで覚えたもの) */
    fun isLearned(i: Int): Boolean {
        val l = learning ?: return false
        val s = focused
        val surface = s.candidates.getOrNull(i) ?: return false
        if (l.has(s.reading, surface)) return true
        val (r, h) = headOf(s, surface) ?: return false
        return l.has(r, h)
    }

    /**
     * 選んでいる文節の候補 [i] を忘れる (文節の読みと、頭の語の読みで覚えた分)。忘れたら候補を並べ直して true。
     * 選んでいた候補は選んだまま (忘れた候補を選んでいたか、並びから消えたら 1 位を選ぶ)
     */
    fun forget(i: Int): Boolean {
        val l = learning ?: return false
        loadFocused()
        val s = focused
        val surface = s.candidates.getOrNull(i) ?: return false
        var forgot = l.forget(s.reading, surface)
        headOf(s, surface)?.let { (r, h) -> if (l.forget(r, h)) forgot = true }
        if (!forgot) return false
        val keep = s.current.takeIf { it != surface }
        val more = order(s.reading, converter.convertSegment(leftOf(focus), s.reading, rightOf(focus)))
        val list = buildCandidates(s.reading, more.firstOrNull { it.isNotEmpty() } ?: s.reading, more)
        s.candidates = list
        s.index = keep?.let { list.indexOf(it) }?.takeIf { it >= 0 } ?: 0
        return true
    }

    /** 文節 [s] の候補 [surface] の、頭の語の読みと表記 (付属語の前まで。頭の語が分からなければ null) */
    private fun headOf(s: Segment, surface: String): Pair<String, String>? {
        if (s.tail.isEmpty() || s.headLength !in MIN_HEAD until s.reading.length) return null
        if (surface.length <= s.tail.length || !surface.endsWith(s.tail)) return null
        return s.reading.substring(0, s.headLength) to surface.dropLast(s.tail.length)
    }

    /** 次の [PAGE] 個の頭の候補を選ぶ (最後の組なら最後の候補。最後の候補なら最初) */
    fun nextPage() {
        loadFocused()
        val s = focused
        s.index = when {
            s.index >= s.candidates.lastIndex -> 0
            else -> minOf((s.index / PAGE + 1) * PAGE, s.candidates.lastIndex)
        }
    }

    /** 前の [PAGE] 個の頭の候補を選ぶ (組の途中ならその組の頭。最初の候補なら最後の組の頭) */
    fun prevPage() {
        loadFocused()
        val s = focused
        s.index = when {
            s.index == 0 -> s.candidates.lastIndex / PAGE * PAGE
            s.index % PAGE != 0 -> s.index / PAGE * PAGE
            else -> s.index - PAGE
        }
    }

    /** 選んでいる文節に [text] を出す (候補に無ければ先頭に足して選ぶ)。F6〜F10 の変換キーで使う */
    fun setFocusedText(text: String) {
        if (text.isEmpty()) return
        val s = focused
        val i = s.candidates.indexOf(text)
        if (i >= 0) {
            s.index = i
        } else {
            s.candidates = listOf(text) + s.candidates
            s.index = 0
        }
    }

    /**
     * 選んでいる文節の読みに当たる、打ったキーの並び。読みとキーの対応が分からなければ null
     * (変換を始めたときの読みと区切りの合計が合わない、など)
     */
    fun focusedKeys(): String? {
        val total = segs.sumOf { it.reading.length }
        if (keys.isEmpty() || spanEnd.size != total) return null
        val start = segs.subList(0, focus).sumOf { it.reading.length }
        val end = start + focused.reading.length
        val k0 = if (start == 0) 0 else spanEnd[start - 1]
        val k1 = spanEnd[end - 1]
        return if (k0 in 0..k1 && k1 <= keys.length) keys.substring(k0, k1) else null
    }

    // ---- 文節ごとの確定 ----

    /**
     * [splitAtFocus] の結果: 確定する文字列と、その読みの長さ、変換中のまま残る文節 (残りが無ければ null)、
     * 確定する分にかかる区切りの変更 ([boundaryChanges])
     */
    class Split(
        val committed: String,
        val readingLength: Int,
        val rest: Conversion?,
        val segments: List<Segment>,
        val boundaries: List<Pair<String, String>> = emptyList(),
    )

    /**
     * 変換を始めたときから区切りを変えたところ: (区切り直した範囲の読み, 区切った読みを [Learning.BOUNDARY_SEPARATOR] でつないだもの)。
     * 範囲は、始めたときといまの両方で区切りになっているところで分ける。範囲の頭が [limit] より前のものだけ
     */
    fun boundaryChanges(limit: Int = reading.length): List<Pair<String, String>> =
        boundaryChanges(reading, startBounds, boundsOf(segs.map { it.reading }), limit)

    /**
     * 先頭から選んでいる文節までを確定する分として切り出す。残りの文節は選んでいる候補のまま、
     * 確定した文字列を左の文脈に足した新しい変換の状態にする (フォーカスは残りの先頭)
     */
    fun splitAtFocus(): Split {
        val head = segs.subList(0, focus + 1).toList()
        val committed = head.joinToString("") { it.current }
        val n = head.sumOf { it.reading.length }
        val restSegs = segs.subList(focus + 1, segs.size).toList()
        // 確定する分にかかる区切りの変更 (後ろの文節にまたがる範囲は、いまの後ろの区切りで覚える)
        val boundaries = boundaryChanges(limit = n)
        if (restSegs.isEmpty()) return Split(committed, n, null, head, boundaries)
        // 打ったキーの並びも、確定した読みの分を除いて残りに渡す (分からなければ空)
        val total = segs.sumOf { it.reading.length }
        var restKeys = ""
        var restSpans = IntArray(0)
        if (keys.isNotEmpty() && spanEnd.size == total) {
            val cut = spanEnd[n - 1]
            if (cut in 0..keys.length) {
                restKeys = keys.substring(cut)
                restSpans = IntArray(total - n) { spanEnd[n + it] - cut }
            }
        }
        // 残りは、いまの区切りを始めの区切りとして続ける (ここから変えたところを、次の確定で覚える)
        val rest = Conversion(converter, leftContext + committed, rightContext, restSegs, restKeys, restSpans, learning, dictionary, emoji,
            boundsOf(restSegs.map { it.reading }), ai)
        return Split(committed, n, rest, head, boundaries)
    }

    // ---- 文節の移動 ----

    /** 左の文節へ。左端なら何もしない (false) */
    fun focusLeft(): Boolean {
        if (focus == 0) return false
        focus--
        return true
    }

    /** 右の文節へ。右端なら何もしない (false) */
    fun focusRight(): Boolean {
        if (focus == segs.lastIndex) return false
        focus++
        return true
    }

    // ---- 区切り直し ----

    /** 選んでいる文節を 1 字縮める (縮めた字は後ろの文節の頭になる)。1 字の文節なら何もしない (false) */
    fun shrink(): Boolean {
        val s = focused
        if (s.reading.length <= 1) return false
        resegment(s.reading.dropLast(1))
        return true
    }

    /** 選んでいる文節を 1 字伸ばす (後ろの文節の頭の字を取り込む)。最後の文節なら何もしない (false) */
    fun extend(): Boolean {
        if (focus == segs.lastIndex) return false
        resegment(focused.reading + segs[focus + 1].reading.first())
        return true
    }

    /**
     * 選んでいる文節の読みを [newReading] にして変換し直す。残りの読みは文として変換し直して文節に分ける。
     * 前の文節で選んだ候補はそのまま残す。
     */
    private fun resegment(newReading: String) {
        val rest = segs.subList(focus, segs.size).joinToString("") { it.reading }.substring(newReading.length)
        val left = leftOf(focus)
        // 右の文脈には確定済みの文だけを渡す (後ろの読みはひらがなのままなので、文脈に入れると候補がひらがなに寄る)
        val engineCands = converter.convertSegment(left, newReading, rightContext)
        val focusCands = order(newReading, engineCands)
        val seg = Segment(newReading, focusCands.firstOrNull { it.isNotEmpty() } ?: newReading, engine = engineCands.firstOrNull { it.isNotEmpty() }).apply {
            candidates = buildCandidates(newReading, current, focusCands)
            loaded = true
        }
        val tail = if (rest.isEmpty()) emptyList() else phrasesOrWhole(left + seg.current, rest, rightContext).map { segmentOf(it, learning, ai) }
        while (segs.size > focus) segs.removeAt(segs.lastIndex)
        segs.add(seg)
        segs.addAll(tail)
    }

    /**
     * 候補の並び: 覚えた表記、ユーザー辞書の登録語、エンジンの候補、数字の形、絵文字・顔文字の表の順に寄せる。
     * エンジンの候補は、後ろに回った数字を前に戻してから使う ([NumberForms.liftTrailingDigits])
     */
    private fun order(reading: String, engineCandidates: List<String>): List<String> {
        val candidates = NumberForms.liftTrailingDigits(engineCandidates)
        val extra = NumberForms.extras(reading) + emoji?.lookup(reading).orEmpty()
        val withEmoji = if (extra.isEmpty()) candidates else candidates + extra.filter { it !in candidates }
        val user = dictionary?.lookup(reading).orEmpty()
        val withUser = if (user.isEmpty()) withEmoji else user + withEmoji.filter { it !in user }
        return learning?.order(reading, withUser, if (ai) engineCandidates.firstOrNull { it.isNotEmpty() } else null) ?: withUser
    }

    private fun phrasesOrWhole(left: String, reading: String, right: String): List<Phrase> =
        phrasesFor(converter, left, reading, right, learning = learning)

    /** 文節 i の左の文脈 (確定済みの文 + 前の文節で選んでいる候補) */
    private fun leftOf(i: Int): String = leftContext + segs.subList(0, i).joinToString("") { it.current }

    /** 文節 i の右の文脈 (後ろの文節で選んでいる候補 + 確定済みの文) */
    private fun rightOf(i: Int): String = segs.subList(i + 1, segs.size).joinToString("") { it.current } + rightContext

    companion object {
        /** [nextPage] / [prevPage] で送る候補の数 */
        const val PAGE = 10

        /**
         * 変換を始める: 読み全体を文として変換し、1 位の候補を文節に分ける。
         * エンジンが変換できなくても、読みのまま (ひらがな) の文節 1 つになるので、文節が空になることはない。
         */
        fun start(converter: Converter, left: String, reading: String, right: String,
                  keys: String = "", spanEnd: IntArray = IntArray(0), learning: Learning? = null,
                  dictionary: UserDictionary? = null, emoji: EmojiTable? = null, ai: Boolean = false): Conversion {
            // 読み全体が登録語の読み: 1 つの文節にして登録語 (覚えた表記があればそれ) を 1 位にする
            dictionary?.lookup(reading)?.firstOrNull()?.let { word ->
                val seg = Segment(reading, learning?.top(reading) ?: word)
                return Conversion(converter, left, right, listOf(seg), keys, spanEnd, learning, dictionary, emoji, ai = ai)
            }
            val phrases = phrasesFor(converter, left, reading, right, keys, spanEnd, learning)
            return Conversion(converter, left, right, phrases.map { segmentOf(it, learning, ai) }, keys, spanEnd, learning, dictionary, emoji,
                boundsOf(phrases.map { it.reading }), ai)
        }

        /** 頭の語の学習を使う、頭の語の読みの最短の字数 (1 字の語は、読みが同じ別の語が多すぎるので覚えない) */
        const val MIN_HEAD = 2

        /**
         * 読みを文として変換した文節。エンジンが変換できなければ読みのまま (ひらがな) の文節 1 つ。
         * [learning] に覚えた区切りがあれば、エンジンの区切りをその区切りに直す (直した文節はエンジンで変換し直す)
         */
        fun phrasesFor(converter: Converter, left: String, reading: String, right: String,
                       keys: String = "", spanEnd: IntArray = IntArray(0), learning: Learning? = null): List<Phrase> {
            val phrases = validPhrases(reading, converter.convertPhrases(left, reading, right, keys, spanEnd))
                ?: return listOf(Phrase(reading, reading).asFallback())
            return if (learning == null) phrases else applyLearnedBounds(converter, left, right, phrases, learning)
        }

        /**
         * エンジンの文節のうち、続いた文節の読みに覚えた区切りがあれば、その区切りに直す (長い範囲から当てる)。
         * 直した文節は 1 つの文節としてエンジンで変換し直す
         */
        private fun applyLearnedBounds(converter: Converter, left: String, right: String, phrases: List<Phrase>, learning: Learning): List<Phrase> {
            val out = ArrayList<Phrase>()
            var i = 0
            while (i < phrases.size) {
                var next = i + 1
                var replaced: List<Phrase>? = null
                for (j in phrases.lastIndex downTo i) {
                    val span = phrases.subList(i, j + 1)
                    val spanReading = span.joinToString("") { it.reading }
                    val parts = learning.top(Learning.BOUNDARY_PREFIX + spanReading)?.split(Learning.BOUNDARY_SEPARATOR) ?: continue
                    if (parts.any { it.isEmpty() } || parts.joinToString("") != spanReading) continue
                    next = j + 1
                    replaced = if (parts == span.map { it.reading }) {
                        span
                    } else {
                        var ctx = left + out.joinToString("") { it.surface }
                        parts.map { r ->
                            val p = converter.convertSegment(ctx, r, right).firstOrNull { it.isNotEmpty() }?.let { Phrase(r, it) } ?: Phrase(r, r).asFallback()
                            ctx += p.surface
                            p
                        }
                    }
                    break
                }
                out.addAll(replaced ?: listOf(phrases[i]))
                i = next
            }
            return out
        }

        /** 文節を作る。1 位は [firstOf] */
        private fun segmentOf(p: Phrase, learning: Learning?, ai: Boolean): Segment =
            Segment(p.reading, firstOf(p, learning, ai), p.headReading, p.tail, if (p.converted) p.surface else null)

        /**
         * 文節の 1 位: 覚えた表記、無ければ頭の語の覚えた表記 (英数記号だけのものは除く) + エンジンの付属語、無ければエンジンの表記。
         * [ai] なら、覚えた表記が 2 つ以上あるときに、エンジンの 1 位を優先する ([Learning.top])
         */
        private fun firstOf(p: Phrase, learning: Learning?, ai: Boolean): String {
            if (learning == null) return p.surface
            val byEngine = ai && p.converted
            learning.top(p.reading, if (byEngine) p.surface else null)?.let { return it }
            if (p.headReading in MIN_HEAD until p.reading.length) {
                learning.topForHead(p.reading.substring(0, p.headReading), if (byEngine) p.surface.substring(0, p.headSurface) else null)
                    ?.let { return it + p.tail }
            }
            return p.surface
        }

        /** 文節の読みの並びから、区切りの位置 (読みの頭からの字数。頭と終わりは入れない) */
        internal fun boundsOf(readings: List<String>): Set<Int> {
            val out = HashSet<Int>()
            var pos = 0
            for (r in readings.dropLast(1)) {
                pos += r.length
                out.add(pos)
            }
            return out
        }

        /** [before] の区切りから [after] の区切りへ変えた範囲 ([boundaryChanges] の中身) */
        internal fun boundaryChanges(reading: String, before: Set<Int>, after: Set<Int>, limit: Int): List<Pair<String, String>> {
            val stops = ((before intersect after) + 0 + reading.length).filter { it in 0..reading.length }.sorted()
            val out = ArrayList<Pair<String, String>>()
            for (k in 0 until stops.lastIndex) {
                val p = stops[k]
                val q = stops[k + 1]
                if (p >= limit) break
                val inside = (p + 1) until q
                val a = before.filter { it in inside }.toSet()
                val b = after.filter { it in inside }.sorted()
                if (a == b.toSet()) continue
                val cuts = listOf(p) + b + q
                val parts = (0 until cuts.lastIndex).map { reading.substring(cuts[it], cuts[it + 1]) }
                out.add(reading.substring(p, q) to parts.joinToString(Learning.BOUNDARY_SEPARATOR))
            }
            return out
        }

        /**
         * 確定したときに覚える中身 (学習の読み → 表記):
         * - 選び直した文節と、もう覚えている読みの文節の表記 (エンジンの 1 位のままの文節は、文脈で変わる 1 位を固定しないように覚えない)
         * - その文節の頭の語 (付属語の前まで。読みが [MIN_HEAD] 字以上) の表記。付属語が違う文節にも当てるため。
         *   英数記号だけを覚えている読みは、選び直していなければ覚え直さない (「転んで」の確定で「ころん」の 1 位が「：」から替わらないように)
         * - 変えた文節の区切り ([boundaryChanges])
         * 英字・数字を含む英数だけの表記と半角カタカナは覚えない ([Learning.learnable])
         */
        fun learningRecords(segments: List<Segment>, boundaries: List<Pair<String, String>>, learning: Learning): List<Pair<String, String>> {
            val out = ArrayList<Pair<String, String>>()
            for (s in segments) {
                val whole = (s.current != s.initial || learning.contains(s.reading)) && Learning.learnable(s.reading, s.current)
                if (whole) out.add(s.reading to s.current)
                val hasHead = s.tail.isNotEmpty() && s.headLength in MIN_HEAD until s.reading.length &&
                    s.current.length > s.tail.length && s.current.endsWith(s.tail)
                if (!hasHead) continue
                val headReading = s.reading.substring(0, s.headLength)
                val head = s.current.dropLast(s.tail.length)
                if ((whole || learning.topForHead(headReading) != null) && Learning.learnable(headReading, head)) out.add(headReading to head)
            }
            for ((span, parts) in boundaries) out.add(Learning.BOUNDARY_PREFIX + span to parts)
            return out
        }

        /**
         * 確定した文節 [segments] から AI 学習で学ぶ中身 (読み, 表記)。学ばないなら null。
         * エンジンの 1 位と違う表記を確定したか、区切りを変えた ([boundaryChanged]) ときだけ学ぶ。
         * エンジンの 1 位から作っていない文節 (登録語・F6〜F10・変換できなかったもの) か、
         * 学ばない表記 ([Learning.aiLearnable]) が混ざっていれば学ばない。
         * 数字の全角・半角は設定で決まり、エンジンは半角で変換する ([FullWidthNumberConverter]) ので、半角にそろえて比べて渡す
         */
        fun aiRecord(segments: List<Segment>, boundaryChanged: Boolean): Pair<String, String>? {
            if (segments.any { it.engine == null || !Learning.aiLearnable(it.current) }) return null
            if (!boundaryChanged && segments.all { NumberForms.toHalf(it.current) == NumberForms.toHalf(it.engine.orEmpty()) }) return null
            val reading = NumberForms.toHalf(segments.joinToString("") { it.reading })
            val text = NumberForms.toHalf(segments.joinToString("") { it.current })
            return if (text.isEmpty() || text == reading) null else reading to text
        }

        /**
         * 入力中に帯の先頭に出す、文全体の 1 位。変換を始めたとき ([start]) の 1 位と同じ決め方で、
         * エンジンが文として変換した文節 [phrases] から作る (エンジンを待たずに、メインスレッドで覚えた表記などを当てる)
         */
        fun previewText(reading: String, phrases: List<Phrase>, learning: Learning? = null, dictionary: UserDictionary? = null, ai: Boolean = false): String {
            dictionary?.lookup(reading)?.firstOrNull()?.let { word -> return learning?.top(reading) ?: word }
            val p = validPhrases(reading, phrases) ?: return reading
            return p.joinToString("") { firstOf(it, learning, ai) }
        }

        /**
         * 読み全体を 1 つの文節にして [text] を出した変換の状態を作る (入力中に F6〜F10 の変換キーを押したとき)。
         * 候補は、その文節にフォーカスが来たときにエンジンで引く ([loadFocused])
         */
        fun single(converter: Converter, left: String, reading: String, right: String, text: String,
                   keys: String = "", spanEnd: IntArray = IntArray(0), learning: Learning? = null,
                   dictionary: UserDictionary? = null, emoji: EmojiTable? = null, ai: Boolean = false): Conversion =
            Conversion(converter, left, right, listOf(Segment(reading, text.ifEmpty { reading })), keys, spanEnd, learning, dictionary, emoji, ai = ai)

        /** 文節の読みをつなぐと [reading] になり、どの文節も空でなければそのまま。そうでなければ null */
        private fun validPhrases(reading: String, phrases: List<Phrase>): List<Phrase>? =
            phrases.takeIf { p -> p.isNotEmpty() && p.all { it.reading.isNotEmpty() && it.surface.isNotEmpty() } && p.joinToString("") { it.reading } == reading }

        /**
         * 文節の候補の並び: [first] (いま出している候補) を先頭に、エンジンの候補、ひらがな、カタカナの順 (重なりは除く)。
         * ひらがな・カタカナは必ず入るので、候補が空になることはない。
         */
        fun buildCandidates(reading: String, first: String, engineCandidates: List<String>): List<String> {
            val list = LinkedHashSet<String>()
            if (first.isNotEmpty()) list.add(first)
            engineCandidates.filterTo(list) { it.isNotEmpty() }
            list.add(reading)
            list.add(toKatakana(reading))
            return list.toList()
        }

        /** ひらがなをカタカナにする (ぁ〜ゖ・ゝゞ。それ以外の字はそのまま) */
        fun toKatakana(s: String): String = buildString(s.length) {
            for (c in s) {
                append(
                    when (c) {
                        in 'ぁ'..'ゖ' -> c + 0x60
                        'ゝ', 'ゞ' -> c + 0x60
                        else -> c
                    }
                )
            }
        }
    }
}
