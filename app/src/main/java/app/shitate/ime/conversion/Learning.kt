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
 * 入力中の候補を裏のスレッドで作るときにも読むので、読み書きはこの中で順番にする (synchronized)。
 * Android に依存しない (単体テストで確かめる)。
 */
class Learning(private val maxReadings: Int = MAX_READINGS) {
    private class Entry(val surfaces: ArrayList<String>, var count: Int, var day: Int)

    private val map = HashMap<String, Entry>()

    val size: Int @Synchronized get() = map.size

    /** 覚えている読みか */
    @Synchronized fun contains(reading: String): Boolean = map.containsKey(reading)

    /** いちばん新しく選んだ表記 (覚えていなければ null) */
    @Synchronized fun top(reading: String): String? = map[reading]?.surfaces?.firstOrNull()

    /** 覚えた表記 (新しい順) */
    @Synchronized fun surfaces(reading: String): List<String> = map[reading]?.surfaces?.toList().orEmpty()

    /** 候補の並びの前に、覚えた表記を新しい順に寄せる (重なりは除く) */
    @Synchronized fun order(reading: String, candidates: List<String>): List<String> {
        val learned = map[reading]?.surfaces ?: return candidates
        return (learned + candidates).distinct()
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

    @Synchronized fun clear() = map.clear()

    /** [record] の前の、読みごとの覚えた中身 (確定を取り消したときに [restore] で戻す。覚えていなかった読みは null) */
    class Snapshot internal constructor(
        /** 控えを取った学習 */
        internal val owner: Learning,
        internal val entries: Map<String, Triple<List<String>, Int, Int>?>,
    )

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

    /** 保存する形: 1 行目は見出し、以降は 読み <TAB> 回数 <TAB> 日 <TAB> 表記 (新しい順) … */
    @Synchronized fun serialize(): String = buildString {
        append(HEADER).append('\n')
        for ((reading, e) in map) {
            append(reading).append('\t').append(e.count).append('\t').append(e.day)
            for (s in e.surfaces) append('\t').append(s)
            append('\n')
        }
    }

    companion object {
        const val MAX_READINGS = 10_000
        const val MAX_SURFACES = 5

        /** 文節の区切りを覚えるときの読みの頭 (かなの読みと分ける) と、区切った読みのつなぎ */
        const val BOUNDARY_PREFIX = "|"
        const val BOUNDARY_SEPARATOR = "|"
        private const val HEADER = "# Shitate IME learning v1"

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
                if (surfaces.isEmpty() || l.map.size >= maxReadings) continue
                l.map[f[0]] = Entry(ArrayList(surfaces), count.coerceAtLeast(1), day)
            }
            return l
        }

        /** 1970-01-01 からの日数 */
        fun today(): Int = (System.currentTimeMillis() / 86_400_000L).toInt()

        /**
         * 覚えてよい表記か。英数だけ (F9・F10 で変えたもの) と半角カタカナは、そのときだけの形なので覚えない
         */
        fun learnable(surface: String): Boolean {
            if (surface.isEmpty()) return false
            if (surface.all { it in '!'..'~' || it == ' ' || it in '！'..'～' || it == '\u3000' }) return false
            if (surface.any { it in '\uFF61'..'\uFF9F' }) return false
            return true
        }
    }
}
