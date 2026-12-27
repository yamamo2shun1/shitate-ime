package app.shitate.ime.conversion

/**
 * 変換の学習: 文節の読みごとに、確定した表記を新しい順に覚える。
 *
 * - 次に同じ読みの文節が出てきたら、いちばん新しく選んだ表記を 1 位にする ([top])
 * - 候補の並びも、覚えた表記を新しい順に前へ寄せる ([order])
 * - 予測では、読みが打った読みで始まる覚えた語を前に出す ([completions])
 * - 覚えた表記は 1 つずつ忘れさせられる ([forget] / [forgetCompletion])
 *
 * 読みは [maxReadings] 個まで (あふれたら、選んだ回数が少なく長く使っていない読みから捨てる)、
 * 1 つの読みに表記は [MAX_SURFACES] 個まで。保存はタブ区切りの文字列 ([serialize] / [parse])。
 * 文節の区切りも、[BOUNDARY_PREFIX] をつけた読みに、区切った読みを [BOUNDARY_SEPARATOR] でつないで覚える。
 * 組み立てて確定した未知語の、数えかけの分 ([addPending]) は、別の入れ物に [MAX_PENDING] 語まで持つ
 * (候補にも予測にも使わず、上の読みの数にも入れないので、互いに押し出さない)。
 * 入力中の候補を裏のスレッドで作るときにも読むので、読み書きはこの中で順番にする (synchronized)。
 * Android に依存しない (単体テストで確かめる)。
 */
class Learning(private val maxReadings: Int = MAX_READINGS) {
    private class Entry(val surfaces: ArrayList<String>, var count: Int, var day: Int)

    private val map = HashMap<String, Entry>()

    /** 数えかけの未知語 (読みと表記 → 数えた日。数えた順) */
    private val pending = LinkedHashMap<Pair<String, String>, Int>()

    val size: Int @Synchronized get() = map.size

    /** 覚えた中身も、数えかけの未知語も無いか (このときだけ、ファイルに残すものが無い) */
    val isEmpty: Boolean @Synchronized get() = map.isEmpty() && pending.isEmpty()

    /** 覚えている読みか */
    @Synchronized fun contains(reading: String): Boolean = map.containsKey(reading)

    /**
     * いちばん新しく選んだ表記 (覚えていなければ null)。
     * [engine] (AI 学習を使うときの、エンジンの 1 位) が覚えた表記の中にあれば、それ: 使い分けている表記のうち、どれが合うかは文脈で決めたいため
     */
    @Synchronized fun top(reading: String, engine: String? = null): String? = map[reading]?.surfaces?.let { s -> engine?.takeIf { it in s } ?: s.firstOrNull() }

    /**
     * 付属語の付いた文節の頭の語に当てる表記: 英数記号だけのもの ([isSymbols]) を除いて、いちばん新しく選んだもの (無ければ null)。
     * 「ころん」で「：」を覚えても、「転んで」を「：で」にしないため。[engine] は [top] と同じ
     */
    @Synchronized fun topForHead(reading: String, engine: String? = null): String? =
        map[reading]?.surfaces?.filter { !isSymbols(it) }?.let { s -> engine?.takeIf { it in s } ?: s.firstOrNull() }

    /** 覚えた表記 (新しい順) */
    @Synchronized fun surfaces(reading: String): List<String> = map[reading]?.surfaces?.toList().orEmpty()

    /** 候補の並びの前に、覚えた表記を新しい順に寄せる (重なりは除く)。先頭は [top] と同じ決め方 ([engine] も同じ) */
    @Synchronized fun order(reading: String, candidates: List<String>, engine: String? = null): List<String> {
        val learned = map[reading]?.surfaces ?: return candidates
        return (listOfNotNull(top(reading, engine)) + learned + candidates).distinct()
    }

    /** 確定した文節を覚える。表記にタブ・改行があるもの、読みか表記が空のものは覚えない */
    @Synchronized fun record(reading: String, surface: String, day: Int) {
        if (reading.isEmpty() || surface.isEmpty() || reading.any { it == '\t' || it == '\n' } || surface.any { it == '\t' || it == '\n' }) return
        val e = map[reading]
        if (e == null) {
            if (map.size >= maxReadings) evict()
            map[reading] = Entry(arrayListOf(surface), 1, day)
            return
        }
        e.surfaces.remove(surface)
        e.surfaces.add(0, surface)
        while (e.surfaces.size > MAX_SURFACES) e.surfaces.removeAt(e.surfaces.lastIndex)
        e.count++
        e.day = maxOf(e.day, day)
    }

    /** 読みが [prefix] で始まり、それより長い覚えた語の表記 (最近選んだ順に最大 [max] 個) */
    @Synchronized fun completions(prefix: String, max: Int): List<String> {
        if (prefix.isEmpty() || max <= 0) return emptyList()
        return map.entries
            .filter { it.key.length > prefix.length && it.key.startsWith(prefix) }
            .sortedWith(compareByDescending<Map.Entry<String, Entry>> { it.value.day }.thenByDescending { it.value.count })
            .mapNotNull { it.value.surfaces.firstOrNull() }
            .distinct()
            .take(max)
    }

    /** 読み [reading] で [surface] を覚えているか */
    @Synchronized fun has(reading: String, surface: String): Boolean = map[reading]?.surfaces?.contains(surface) == true

    /** 読み [reading] の覚えた表記から [surface] を忘れる (表記が無くなれば読みごと忘れる)。忘れたら true */
    @Synchronized fun forget(reading: String, surface: String): Boolean {
        val e = map[reading] ?: return false
        if (!e.surfaces.remove(surface)) return false
        if (e.surfaces.isEmpty()) map.remove(reading)
        return true
    }

    /** 読みが [prefix] で始まる覚えた語に、[completions] で出る表記 [surface] があるか ([ignoreCase] なら大文字・小文字を区別しない) */
    @Synchronized fun hasCompletion(prefix: String, surface: String, ignoreCase: Boolean = false): Boolean =
        prefix.isNotEmpty() && map.entries.any { (k, e) -> k.startsWith(prefix) && e.surfaces.any { it.equals(surface, ignoreCase) } }

    /** 読みが [prefix] で始まる覚えた語から、表記 [surface] を忘れる ([ignoreCase] なら大文字・小文字を区別しない)。忘れたら true */
    @Synchronized fun forgetCompletion(prefix: String, surface: String, ignoreCase: Boolean = false): Boolean {
        if (prefix.isEmpty()) return false
        var forgot = false
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val (k, e) = it.next()
            if (!k.startsWith(prefix)) continue
            if (e.surfaces.removeAll { s -> s.equals(surface, ignoreCase) }) forgot = true
            if (e.surfaces.isEmpty()) it.remove()
        }
        return forgot
    }

    @Synchronized fun clear() {
        map.clear()
        pending.clear()
    }

    // ---- 組み立てた未知語 ----

    /** 数えかけの未知語 (数えた順) */
    @Synchronized fun pendingWords(): List<Pair<String, String>> = pending.keys.toList()

    @Synchronized fun isPending(reading: String, surface: String): Boolean = (reading to surface) in pending

    /** 組み立てた未知語を 1 回数えた。[MAX_PENDING] 語を超えたら、いちばん前に数えたものから捨てる */
    @Synchronized fun addPending(reading: String, surface: String, day: Int) {
        if (reading.isEmpty() || surface.isEmpty() || (reading + surface).any { it == '\t' || it == '\n' }) return
        val word = reading to surface
        pending.remove(word)
        pending[word] = day
        while (pending.size > MAX_PENDING) pending.remove(pending.keys.first())
    }

    /** 数えかけの未知語から除く。除いたら true */
    @Synchronized fun removePending(reading: String, surface: String): Boolean = pending.remove(reading to surface) != null

    /**
     * 覚えた中身のうち、登録語 [words] (読みと単語) から来たもの (読みと表記): 登録語とちょうど同じものと、両方の後ろに同じひらがなが付いたもの
     * (「煌星学園」の「煌星学園に」)。[keep] (残す登録語とその活用形) の方が長く合うか、同じ長さで合えば、そちらから来たものとみなして入れない
     */
    @Synchronized fun derivedFrom(words: Set<Pair<String, String>>, keep: Set<Pair<String, String>>): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for ((reading, e) in map) for (surface in e.surfaces) {
            var r = reading.length
            var s = surface.length
            while (r > 0 && s > 0) {
                val word = reading.substring(0, r) to surface.substring(0, s)
                if (word in keep) break
                if (word in words) {
                    out.add(reading to surface)
                    break
                }
                // 終わりの同じひらがなを 1 字除いて、短い方を見る
                if (reading[r - 1] != surface[s - 1] || !isKana(reading[r - 1])) break
                r--
                s--
            }
        }
        return out
    }

    /** [record] の前の、読みごとの覚えた中身 (確定を取り消したときに [restore] で戻す。覚えていなかった読みは null) */
    class Snapshot internal constructor(
        /** 控えを取った学習 */
        internal val owner: Learning,
        internal val entries: Map<String, Triple<List<String>, Int, Int>?>,
    )

    /** 数えかけの未知語を [words] に戻す ([forgetWords][app.shitate.ime.LearningStore.forgetWords] を取り消すとき) */
    @Synchronized internal fun restorePending(words: Map<Pair<String, String>, Int>) {
        pending.clear()
        pending.putAll(words)
    }

    @Synchronized internal fun pendingSnapshot(): Map<Pair<String, String>, Int> = LinkedHashMap(pending)

    @Synchronized fun snapshot(readings: Collection<String>): Snapshot =
        Snapshot(this, readings.associateWith { r -> map[r]?.let { Triple(it.surfaces.toList(), it.count, it.day) } })

    @Synchronized fun restore(s: Snapshot) {
        for ((r, v) in s.entries) {
            if (v == null) map.remove(r) else map[r] = Entry(ArrayList(v.first), v.second, v.third)
        }
    }

    /** 選んだ回数が少なく、長く使っていない読みを 1 つ捨てる */
    private fun evict() {
        val victim = map.entries.minWithOrNull(compareBy<Map.Entry<String, Entry>> { it.value.count }.thenBy { it.value.day })
        if (victim != null) map.remove(victim.key)
    }

    /**
     * 保存する形: 1 行目は見出し、以降は 読み <TAB> 回数 <TAB> 日 <TAB> 表記 (新しい順) …。
     * 数えかけの未知語は、その後ろに [PENDING_PREFIX] を付けた読みで、数えた順に書く (前の版は読める分だけを先頭から読むので、後ろに置く)
     */
    @Synchronized fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for ((reading, e) in map) {
            append(reading).append('\t').append(e.count).append('\t').append(e.day)
            for (s in e.surfaces) append('\t').append(s)
            append('\n')
        }
        for ((word, day) in pending) {
            append(PENDING_PREFIX).append(word.first).append("\t1\t").append(day).append('\t').append(word.second).append('\n')
        }
    }

    companion object {
        const val MAX_READINGS = 10_000
        const val MAX_SURFACES = 5

        /** 文節の区切りを覚えるときの読みの頭 (かなの読みと分ける) と、区切った読みのつなぎ */
        const val BOUNDARY_PREFIX = "|"
        const val BOUNDARY_SEPARATOR = "|"
        private const val HEADER = "# Shitate IME learning v1"

        /** 数えかけの未知語の数の上限と、保存するときの読みの頭 (かなの読みと分ける) */
        const val MAX_PENDING = 200
        private const val PENDING_PREFIX = "new:"

        private fun isKana(c: Char) = c in 'ぁ'..'ゖ' || c == 'ー'

        /** [serialize] の形を読む。読めない行は飛ばす */
        fun parse(text: String, maxReadings: Int = MAX_READINGS): Learning {
            val l = Learning(maxReadings)
            for (line in text.lineSequence()) {
                if (line.isEmpty() || line.startsWith("#")) continue
                val f = line.split('\t')
                if (f.size < 4 || f[0].isEmpty()) continue
                val count = f[1].toIntOrNull() ?: continue
                val day = f[2].toIntOrNull() ?: continue
                val surfaces = f.drop(3).filter { it.isNotEmpty() }.distinct().take(MAX_SURFACES)
                if (surfaces.isEmpty()) continue
                if (f[0].startsWith(PENDING_PREFIX)) {
                    l.addPending(f[0].removePrefix(PENDING_PREFIX), surfaces[0], day)
                    continue
                }
                if (l.map.size >= maxReadings) continue
                l.map[f[0]] = Entry(ArrayList(surfaces), count.coerceAtLeast(1), day)
            }
            return l
        }

        /** 1970-01-01 からの日数 */
        fun today(): Int = (System.currentTimeMillis() / 86_400_000L).toInt()

        /**
         * 読み [reading] で覚えてよい表記か。英数だけ (F9・F10 で変えたもの) と半角カタカナは、そのときだけの形なので覚えない。
         * 英数記号だけ (「：」など) は、候補から選んだものなので覚える (読みにひらがなが無ければ、記号の形を変えただけなので覚えない)
         */
        fun learnable(reading: String, surface: String): Boolean {
            if (surface.isEmpty()) return false
            if (isSymbols(surface)) return reading.any { it in 'ぁ'..'ゖ' }
            if (surface.all { isAsciiForm(it) }) return false
            if (surface.any { it in '\uFF61'..'\uFF9F' }) return false
            return true
        }

        /** AI 学習で学んでよい文節の表記か。英数記号だけのもの (「：」など) と半角カタカナは、ほかの語の途中に混ざらないように学ばない */
        fun aiLearnable(surface: String): Boolean =
            surface.isNotEmpty() && !surface.all { isAsciiForm(it) } && surface.none { it in '\uFF61'..'\uFF9F' }

        /** 英数記号 (半角・全角の ASCII の記号) だけの表記か。空白は混ざっていてよいが、空白だけは除く */
        private fun isSymbols(surface: String): Boolean =
            surface.isNotBlank() && surface.all { isAsciiForm(it) && !it.isLetterOrDigit() }

        /** 半角・全角の英数・記号と空白 */
        private fun isAsciiForm(c: Char): Boolean = c in '!'..'~' || c == ' ' || c in '！'..'～' || c == '\u3000'
    }
}
