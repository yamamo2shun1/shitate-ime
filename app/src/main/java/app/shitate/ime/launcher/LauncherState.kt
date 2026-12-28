package app.shitate.ime.launcher

import app.shitate.ime.romaji.RomajiTable

/** 起動できるアプリ 1 つ。[id] は部品名 (ComponentName) を文字にしたもの */
data class LauncherApp(val label: String, val id: String) {
    val packageName: String get() = id.substringBefore('/')
}

/**
 * ランチャーの状態: 開いているか、打ったキー、選んでいるアプリ、保留した Enter。Android に依存しない (単体テストで確かめる)。
 *
 * 開くと「準備中」になり、キーを受ける窓がフォーカスを得ると「使用中」になる。準備中は画面に出さず、アプリも起動しない
 * (フォーカスが無い間は Enter などをアプリが先に取ることがあるので、使えるように見せない)。
 * 一覧・語・フォーカスの知らせは後から届くので、開いた回の番号 [session] と検索の番号で、今のものかを確かめてから使う。
 *
 * 中身を変えるメソッドは、次にすること ([Step]) を返す。変えた後は [takeWordsRequest] で、引く語があるかも見る。
 * [locked] はロック画面か (起動の直前に確かめる)
 */
class LauncherState(private val table: () -> RomajiTable, private val locked: () -> Boolean) {
    enum class Phase { CLOSED, PREPARING, ACTIVE }

    sealed interface Step {
        /** そのまま (画面を描き直す) */
        data object Stay : Step

        /** [app] を起動して閉じる */
        data class Launch(val app: LauncherApp) : Step

        /** 閉じる。[failed] は、使えるようになる前に開くのをあきらめたか (知らせを出す) */
        data class Close(val failed: Boolean = false) : Step
    }

    /** エンジンで語を引く頼み。結果は、同じ番号を付けて [words] に渡す */
    data class WordsRequest(val session: Int, val search: Int, val reading: String)

    /** 保留した Enter。[id] は自分で選んだアプリ (null なら結果の先頭) */
    private class Held(val id: String?)

    var phase = Phase.CLOSED
        private set

    /** 開いた回の番号 */
    var session = 0
        private set

    /** 打ったキーの並び (アプリには渡さない) */
    var typed = ""
        private set

    /** [typed] の読み取り。閉じていれば null (打った文字を残さない) */
    var query: AppSearch.Query? = null
        private set

    /** 絞り込んだアプリ */
    var found: List<LauncherApp> = emptyList()
        private set

    private var apps: List<LauncherApp>? = null

    /** 開いたときに画面に出ていたアプリのパッケージ名 (分からなければ null) */
    private var front: String? = null

    /** 今の回に一覧を読み終えたか (前の回の一覧を出している間は false) */
    private var fresh = false

    /** 検索の番号 (打ったキーが変わるたびに増える) */
    var search = 0
        private set
    private var words: List<String> = emptyList()
    private var waitingWords = false
    private var request: WordsRequest? = null

    /** 矢印・Tab で自分で選んだアプリ */
    private var chosen: String? = null

    /** 何も選んでいないか: 選んだアプリが消えたか、結果が無いのに矢印・Tab を押した (先頭を選んだとはみなさない) */
    private var none = false
    private var held: Held? = null

    val isOpen: Boolean get() = phase != Phase.CLOSED
    val isActive: Boolean get() = phase == Phase.ACTIVE

    /** 一覧を読んでいるか (前の回の一覧も無い) */
    val loading: Boolean get() = apps == null

    /** 選んでいるアプリ。自分で選んでいなければ先頭 */
    val selected: LauncherApp?
        get() = when {
            none -> null
            chosen != null -> found.firstOrNull { it.id == chosen }
            else -> found.firstOrNull()
        }

    /**
     * いま画面に出ているアプリか (もう開いていると分かるように印を付ける)。
     * 1 つのパッケージに起動の入口がいくつもあると、どれが出ているかは分からないので、どれにも付けない
     */
    fun isFront(app: LauncherApp): Boolean =
        app.packageName == front && apps.orEmpty().count { it.packageName == front } == 1

    /**
     * 開く。[cached] は前の回に読んだ一覧 (無ければ null)、[front] は画面に出ているアプリのパッケージ名。
     * 開いた回の番号を返す
     */
    fun open(cached: List<LauncherApp>?, front: String? = null): Int {
        session++
        this.front = front
        phase = Phase.PREPARING
        apps = cached
        fresh = false
        typed = ""
        newSearch()
        return session
    }

    fun close() {
        phase = Phase.CLOSED
        typed = ""
        query = null
        apps = null
        front = null
        found = emptyList()
        words = emptyList()
        waitingWords = false
        request = null
        chosen = null
        none = false
        held = null
    }

    /** キーを受ける窓がフォーカスを得た */
    fun focusGained(session: Int): Step {
        if (!current(session) || phase != Phase.PREPARING) return Step.Stay
        phase = Phase.ACTIVE
        return settle()
    }

    /** キーを受ける窓がフォーカスを失った (準備中なら、[expired] を待つ) */
    fun focusLost(session: Int): Step = if (current(session) && isActive) closing() else Step.Stay

    /** キーを受ける窓を出せなかった */
    fun windowFailed(session: Int): Step = if (current(session)) closing() else Step.Stay

    /** 開いてから決めた時間がたった。まだフォーカスを得ていなければ、あきらめる */
    fun expired(session: Int): Step = if (current(session) && phase == Phase.PREPARING) closing() else Step.Stay

    /** 一覧を読み終えた */
    fun loaded(session: Int, list: List<LauncherApp>): Step {
        if (!current(session)) return Step.Stay
        fresh = true
        apps = list
        refresh()
        return settle()
    }

    /** 語を引き終えた (引けなければ空) */
    fun words(session: Int, search: Int, list: List<String>): Step {
        if (!current(session) || search != this.search || !waitingWords) return Step.Stay
        waitingWords = false
        words = list
        refresh()
        return settle()
    }

    /** エンジンで引く語があれば、1 回だけ返す */
    fun takeWordsRequest(): WordsRequest? = request.also { request = null }

    fun type(c: Char): Step {
        if (!isOpen) return Step.Stay
        typed += c
        newSearch()
        return Step.Stay
    }

    /** 1 字消す。何も打っていなければ閉じる */
    fun backspace(): Step {
        if (!isOpen) return Step.Stay
        if (typed.isEmpty()) return cancel()
        typed = typed.dropLast(1)
        newSearch()
        return Step.Stay
    }

    fun cancel(): Step = if (isOpen) Step.Close().also { close() } else Step.Stay

    /** 選んでいるアプリを [step] だけ動かす (端まで行ったら反対の端へ) */
    fun move(step: Int): Step {
        if (!isOpen) return Step.Stay
        held = null
        if (found.isEmpty()) {
            chosen = null
            none = true
            return Step.Stay
        }
        val now = found.indexOf(selected)
        val next = if (now < 0) (if (step > 0) 0 else found.lastIndex) else (now + step).mod(found.size)
        chosen = found[next].id
        none = false
        return Step.Stay
    }

    /** Enter。まだ起動先が決まらなければ保留する。[repeat] は押し続けたときの繰り返し */
    fun enter(repeat: Boolean = false): Step {
        // 保留していれば、それが決まるのを待つ (連打しても、結果がそろう前の先頭を起動しない)
        if (!isOpen || repeat || none || held != null) return Step.Stay
        // 見えている結果から起動する (後から語が届くのは待たない)
        if (isActive && apps != null && (found.isNotEmpty() || !waitingWords)) {
            return selected?.let(::launching) ?: Step.Stay
        }
        // 何も打たず、選んでもいなければ、並びを見ていないので起動しない
        if (typed.isEmpty() && chosen == null) return Step.Stay
        held = Held(chosen)
        return settle()
    }

    /** 帯のアプリを押した。[session]・[search] は、それを帯に出したときの番号 (今の結果に残っているものだけを起動する) */
    fun pick(session: Int, search: Int, app: LauncherApp): Step =
        if (isActive && session == this.session && search == this.search && app in found) launching(app) else Step.Stay

    private fun current(session: Int) = isOpen && session == this.session

    private fun closing(): Step = Step.Close(failed = phase == Phase.PREPARING).also { close() }

    private fun launching(app: LauncherApp): Step {
        val step = if (locked()) Step.Close() else Step.Launch(app)
        // 先に閉じるので、続けて届いた Enter などでもう一度起動することはない
        close()
        return step
    }

    private fun newSearch() {
        search++
        val next = AppSearch.Query(typed, table())
        query = next
        words = emptyList()
        chosen = null
        none = false
        held = null
        waitingWords = next.reading.isNotEmpty()
        request = if (waitingWords) WordsRequest(session, search, next.reading) else null
        refresh()
    }

    /** 一覧か語が変わったので絞り込み直す。自分で選んだアプリは選んだままにし、消えていれば何も選ばない */
    private fun refresh() {
        found = query?.let { AppSearch.search(apps.orEmpty(), it, words) { app -> app.label } }.orEmpty()
        if (chosen != null && found.none { it.id == chosen }) {
            chosen = null
            none = true
            held = null
        }
    }

    /** フォーカス・一覧・語がそろっていれば、保留した Enter で起動する */
    private fun settle(): Step {
        val h = held ?: return Step.Stay
        if (!isActive || !fresh || waitingWords) return Step.Stay
        held = null
        val app = if (h.id != null) found.firstOrNull { it.id == h.id } else found.firstOrNull()
        return app?.let(::launching) ?: Step.Stay
    }
}
