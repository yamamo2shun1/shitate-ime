package app.shitate.ime.keybind

/** IME の状態。キーバインド設定はこの状態ごとに引く (同じ Space でも、入力中なら変換、入力前なら空白) */
enum class ImeState {
    /** 直接入力 (英字のまま) */
    DIRECT,
    /** かな入力で、変換前の文字列が無い */
    PRECOMPOSITION,
    /** かな入力で、変換前の文字列がある */
    COMPOSITION,
    /** 変換して候補を選んでいる */
    CONVERSION,
}

/** キーに割り当てる動作 */
enum class KeyAction {
    /**
     * 確定する (入力中なら変換前の文字列、変換中なら選んでいる候補)。
     * 直接入力では、選んでいる英単語の予測を入れる (選んでいなければキーをアプリに渡す)
     */
    COMMIT,
    /** 変換中に、先頭から選んでいる文節までを確定する (残りは変換中のまま) */
    COMMIT_SEGMENT,
    /** 変換する */
    CONVERT,
    /** 次の候補 (変換中は選んでいる文節の候補、入力中は予測の候補、直接入力は英単語の予測。予測が無ければキーをアプリに渡す) */
    NEXT_CANDIDATE,
    /** 前の候補 (変換中は選んでいる文節の候補、入力中は予測の候補、直接入力は英単語の予測。予測が無ければキーをアプリに渡す) */
    PREV_CANDIDATE,
    /** 候補を 10 個先の組の頭へ送る (変換中) */
    NEXT_CANDIDATE_PAGE,
    /** 候補を 10 個前の組の頭へ戻す (変換中) */
    PREV_CANDIDATE_PAGE,
    /** 左の文節へ移る (変換中) */
    FOCUS_LEFT,
    /** 右の文節へ移る (変換中) */
    FOCUS_RIGHT,
    /** 選んでいる文節を 1 字縮める (変換中) */
    SHRINK_SEGMENT,
    /** 選んでいる文節を 1 字伸ばす (変換中) */
    EXTEND_SEGMENT,
    /** ひらがなにする (入力中は読み全体、変換中は選んでいる文節) */
    TO_HIRAGANA,
    /** 全角カタカナにする */
    TO_KATAKANA,
    /** 半角カタカナにする */
    TO_HALF_KATAKANA,
    /** 全角英数にする (打ったキーのまま。続けて押すと大文字・頭だけ大文字) */
    TO_FULL_ALNUM,
    /** 半角英数にする (打ったキーのまま。続けて押すと大文字・頭だけ大文字) */
    TO_HALF_ALNUM,
    /** いま出している字を半角にする (全角英数なら半角英数、カタカナ・ひらがななどなら半角カタカナ) */
    TO_HALF,
    /** 1 文字消す */
    BACKSPACE,
    /** 取り消す (入力中なら変換前の文字列を消す、変換中なら変換をやめて読みに戻る) */
    CANCEL,
    /** かな入力と直接入力を切り替える */
    TOGGLE_MODE,
    /** かな入力にする */
    KANA_MODE,
    /** 直接入力にする */
    DIRECT_MODE,
    /**
     * 再変換する (入力前)。選んでいる文字列を、選んでいなければカーソルの前の直前に確定した文字列を変換し直す。
     * 読みが分かるのは、この IME で最近確定した文字列と、かなだけの文字列。選んでいなくて対象が無ければキーをアプリに渡す
     */
    RECONVERT,
    /** 確定を取り消す (確定の直後)。確定した文字列を消して変換中 (かなの確定なら入力中) に戻す。直後でなければキーをアプリに渡す */
    UNDO_COMMIT,
    /**
     * クリップボードの履歴と定型文を候補の帯に並べる (入力前・直接入力)。
     * 矢印・Tab で選び、Enter か数字で入れ、Esc・⌫ でやめる
     */
    SHOW_CLIPBOARD,
    /**
     * 起動できるアプリを候補の帯に並べる (入力前・直接入力)。
     * 矢印・Tab で選び、Enter で起動し、Esc・⌫・同じキーでやめる
     */
    SHOW_LAUNCHER,
    /** 何もしない (キーをアプリに渡さない) */
    NONE,
    /** 割り当てを外す。表に行が無いのと同じに扱うので、[KeyMap.lookup] は返さない (多くのキーはアプリに渡る) */
    UNBIND,
}

/**
 * キーバインド設定。1 行 1 項目の TSV:
 *
 *     状態 <TAB> キー <TAB> 動作
 *
 * 状態は [ImeState] の名前 (Direct / Precomposition / Composition / Conversion、大文字小文字は区別しない)。
 * キーは [KeyStroke.parse] の書き方 (「Ctrl+Space」「Ctrl+\(」)、動作は [KeyAction] の名前 (ToggleMode のような書き方も可)。
 * `#` で始まる行と空行は読み飛ばす。同じ状態・キーが複数あれば後の行が勝つ。
 * 名前の行 (キーの位置) と記号の行 (打たれる文字) が同じキーに当たるときも、後の行が勝つ。
 */
class KeyMap private constructor(private val bindings: Map<Pair<ImeState, KeyStroke>, Binding>) {

    /** [order] は行の順番 (大きいほど後)。同じキーを書き直した行では新しくなる (Map の並びは変わらないので使えない) */
    private class Binding(val action: KeyAction, val order: Int)

    /** 読めなかった行 (行番号と内容)。設定画面で知らせるため */
    var errors: List<String> = emptyList()
        private set

    val size: Int get() = bindings.size

    /**
     * [stroke] は押したキーの位置、[symbol] はそのキーで打たれる記号 (無ければ null)。両方に行があれば後の行が勝つ。
     * 勝った行が [KeyAction.UNBIND] なら null (負けた行は生き返らない)
     */
    fun lookup(state: ImeState, stroke: KeyStroke, symbol: KeyStroke? = null): KeyAction? =
        listOfNotNull(bindings[state to stroke], symbol?.let { bindings[state to it] }).maxByOrNull { it.order }?.action
            ?.takeIf { it != KeyAction.UNBIND }

    /** [other] の行を、この表の最後の行より後に足す (どの行にも [other] が勝つ) */
    fun overriddenBy(other: KeyMap): KeyMap {
        val offset = (bindings.values.maxOfOrNull { it.order } ?: -1) + 1
        val added = other.bindings.mapValues { (_, b) -> Binding(b.action, b.order + offset) }
        return KeyMap(bindings + added).also { it.errors = errors + other.errors }
    }

    companion object {
        fun parse(tsv: String): KeyMap {
            val map = LinkedHashMap<Pair<ImeState, KeyStroke>, Binding>()
            val errors = ArrayList<String>()
            tsv.lineSequence().forEachIndexed { index, raw ->
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.startsWith("#")) return@forEachIndexed
                val cols = line.split('\t').map { it.trim() }
                val state = cols.getOrNull(0)?.let { parseEnum<ImeState>(it) }
                val key = cols.getOrNull(1)?.let { KeyStroke.read(it) }
                val stroke = key?.stroke
                val action = cols.getOrNull(2)?.let { parseEnum<KeyAction>(it) }
                val problem = when {
                    cols.size < 3 -> "タブ (TAB) で区切った「状態」「キー」「動作」の 3 つがありません"
                    cols.size > 3 -> "列が多すぎます (状態・キー・動作の 3 つ)"
                    state == null -> "状態「${cols[0]}」が分かりません"
                    stroke == null -> "キー「${cols[1]}」が分かりません" + (key?.hint?.let { " ($it)" } ?: "")
                    action == null -> "動作「${cols[2]}」が分かりません"
                    else -> null
                }
                if (problem != null || state == null || stroke == null || action == null) {
                    errors.add("${index + 1} 行目: $problem: $line")
                } else {
                    map[state to stroke] = Binding(action, index)
                }
            }
            return KeyMap(map).also { it.errors = errors }
        }

        /** 「ToggleMode」「toggle_mode」「TOGGLE_MODE」のどれでも読む */
        private inline fun <reified T : Enum<T>> parseEnum(text: String): T? {
            val key = text.replace("_", "").lowercase()
            return enumValues<T>().firstOrNull { it.name.replace("_", "").lowercase() == key }
        }
    }
}
