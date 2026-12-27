package app.shitate.ime.engine

import app.shitate.ime.conversion.UnknownWords

/** 組み立てた語が、もう知っている語かを調べるのに使うエンジンの操作 (エンジンの専用スレッドで呼ぶ) */
interface WordJudge {
    /** 読み [reading]・表記 [surface] の語がエンジンの辞書にあるか */
    fun hasWord(reading: String, surface: String): Boolean

    /** 読みを、前後の文なしで変換した候補 (良い順)。変換できなければ空 */
    fun candidatesOf(reading: String): List<String>
}

/**
 * 組み立てた語 ([UnknownWords]) の判定をエンジンに頼み、知らない語なら数える・登録する。メインスレッドだけで使う。
 *
 * 判定は裏で動くので、結果が届いたときに、頼んだときから変わっていないかを見る:
 * リセット・設定の切り替え・復元 ([Store.version] が増える) か、IME の終わり ([finish]) を挟んだ結果は捨てる。
 * 入力欄を離れただけなら捨てない (覚えてよい欄だったことは、集めるときに確かめてある)。
 * ただし、登録した語の知らせは、その語を打った入力欄にいる間だけ出す (別のアプリや、覚えない欄に出さない)
 */
class UnknownWordSync(private val worker: Worker, private val store: Store) {
    interface Worker {
        /** [block] を専用のスレッドで動かす (待たずに戻る)。エンジンを開けていなければ動かさない */
        fun judge(block: (WordJudge) -> Unit)

        /** [block] をメインスレッドで動かす (待たずに戻る) */
        fun postMain(block: () -> Unit)
    }

    interface Store {
        /** 学習の中身と設定の版 */
        val version: Int

        /** 組み立てた語を覚える設定か */
        val enabled: Boolean

        /** 知らない語 [word] を 1 回組み立てた: 1 回目は数え、2 回目は登録する (いまの辞書か学習にあれば何もしない)。登録したら true */
        fun learn(word: UnknownWords.Word): Boolean

        /** [word] を登録したことを知らせる */
        fun showNotice(word: UnknownWords.Word)

        /** 出している知らせを消す */
        fun hideNotice()
    }

    private var finished = false

    /** いまの入力欄の番号 */
    private var field = 0

    /** 入力欄を離れた・別の入力欄に移った: 出している知らせを消し、これまでに頼んだ分の知らせも出さない (登録はする) */
    fun changeField() {
        field++
        store.hideNotice()
    }

    fun request(words: List<UnknownWords.Word>) {
        if (finished) return
        val from = field
        for (word in words) worker.judge { judge ->
            if (isKnown(judge, word)) return@judge
            worker.postMain {
                if (finished || store.version != word.version || !store.enabled) return@postMain
                if (store.learn(word) && from == field) store.showNotice(word)
            }
        }
    }

    /** IME が終わる: これから届く結果は捨てる */
    fun finish() {
        finished = true
    }

    companion object {
        /** 読み全体の変換でこの順位までに出る語は、組み立てなくても選べるので覚えない (候補の帯の 1 組) */
        const val REACHABLE = 10

        /** エンジンが知っている語か、ふつうの語を順に確定しただけか。変換できなければ、分からないので知っているとみなす */
        internal fun isKnown(judge: WordJudge, word: UnknownWords.Word): Boolean {
            if (judge.hasWord(word.reading, word.surface)) return true
            // 辞書にある 2 字以上の語だけをつないだもの (「田中」「工事」)
            if (word.parts.all { UnknownWords.length(it.surface) >= 2 && judge.hasWord(it.reading.orEmpty(), it.surface) }) return true
            val candidates = judge.candidatesOf(word.reading)
            return candidates.isEmpty() || word.surface in candidates.take(REACHABLE)
        }
    }
}
