package app.shitate.ime.engine

import app.shitate.ime.conversion.AiLearningData

/** AI 学習の操作 1 つずつ (エンジンの専用スレッドで呼ぶ) */
interface AiLearner {
    /** オンにして [data] を入れる (null なら初めの値)。前の中身と取り消しの控えは捨てる */
    fun aiLoad(data: AiLearningData?)

    /** オフにする (変換の点数に何も足さない) */
    fun aiOff()

    /** 確定した [text] (読み [reading]、左の文脈 [left]) から 1 回学び、学ぶ前の控えを取る。学べなければ false で、何も変えない */
    fun aiLearn(left: String, reading: String, text: String): Boolean

    /** 直前の 1 回を学ぶ前に戻す (1 度だけ)。控えが無ければ false */
    fun aiUndo(): Boolean

    /** いまの中身 */
    fun aiExport(): AiLearningData
}

/**
 * AI 学習の順番を守る: エンジンに入れる・学ぶ・取り消す・取り出して保存する。[finish] までメインスレッドだけで使う。
 *
 * - エンジンの操作は、頼んだ順に専用のスレッドで行う ([Worker])
 * - 学ぶ・取り消すを頼むたびに [seq] を進め、取り出した中身は、頼んだときの版と [seq] がどちらも最新のときだけ書く。
 *   取り消す前やリセットの前に取り出した古い中身が、後から届いて書かれることはない
 * - 前に書けなかった中身を書き直す ([Store.retry]) のは、エンジンにそれより新しい変更が無いと確かめてから
 * - 版は保存先の版 (リセットと復元で増える)。違う版の中身を入れたエンジンには、学ぶ・取り消す・取り出すを頼まない
 */
class AiLearningSync(private val worker: Worker, private val store: Store) {
    interface Worker {
        /** [block] を専用のスレッドで動かす (待たずに戻る)。エンジンを開けていなければ動かさない */
        fun submit(block: (AiLearner) -> Unit)

        /** [block] を専用のスレッドで動かして結果を待つ。動かせないか時間切れなら null */
        fun <T : Any> await(block: (AiLearner) -> T?): T?

        /** [block] をメインスレッドで動かす (待たずに戻る) */
        fun postMain(block: () -> Unit)
    }

    interface Store {
        /** 中身の版 (リセットと復元で増える) */
        val version: Int

        /** 保存する。できたら true */
        fun save(data: AiLearningData): Boolean

        /** 前の [save] で書けなかった中身が残っていれば、書き直す */
        fun retry()

        /** 前の [save] で書けなかった中身が残っていれば捨てる (次に入れる中身は、最後に書けたもの) */
        fun discard()
    }

    /** 確定した [text] (読み [reading]、左の文脈 [left]) */
    data class Record(val left: String, val reading: String, val text: String)

    /** 取り出した中身 (保存した後に変わっていなければ null) と、そのときの [changes] */
    private class Exported(val data: AiLearningData?, val changes: Long)

    /** エンジンに入れた中身の版 (オフなら null) */
    private var loaded: Int? = null
    private var seq = 0L

    /** 保存できている中身の [changes] */
    private var savedChanges = 0L

    // ここからはエンジンの専用スレッドだけで触る
    /** 学べた・取り消せた回数 */
    private var changes = 0L

    /** 中身を入れたときの [changes] (ここから変わっていなければ書かない) */
    private var base = 0L

    /** 控えを取ってある (取り消せる) 学習の番号 */
    private var undoable = 0L

    /** 学べた回数 (デバッグ版のログ用) */
    @Volatile var learned = 0
        private set

    private val current: Boolean get() = loaded != null && loaded == store.version

    /** 使うか ([on]) と保存先の版に、エンジンを合わせる。[data] は入れる中身 (要るときだけ呼ぶ) */
    fun sync(on: Boolean, data: () -> AiLearningData?) {
        if (on) {
            if (current) return
            val d = data()
            loaded = store.version
            seq++
            worker.submit {
                it.aiLoad(d)
                undoable = 0
                base = changes
            }
        } else if (loaded != null) {
            // まだ保存していない分を残してからオフにする
            finish()
            worker.submit { it.aiOff(); undoable = 0 }
        }
    }

    /** [commit] で入力先に確定し、できた (true を返した) ときだけ [record] から学ぶ ([learn])。[record] が null なら確定だけする */
    fun commitAndLearn(record: Record?, commit: () -> Boolean): Long? =
        if (commit() && record != null) learn(record.left, record.reading, record.text) else null

    /** 確定した [text] から学ぶ。取り消すとき ([undo]) に使う番号を返す (学ばないなら null) */
    fun learn(left: String, reading: String, text: String): Long? {
        if (!current) return null
        val n = ++seq
        worker.submit {
            if (it.aiLearn(left, reading, text)) {
                undoable = n
                changes++
                learned++
            }
        }
        return n
    }

    /** [learn] の番号 [n] の学習を取り消す。その後に別の学習をしたか、学べていなければ何もしない */
    fun undo(n: Long) {
        if (!current) return
        seq++
        worker.submit {
            if (undoable == n && it.aiUndo()) {
                undoable = 0
                changes++
            }
        }
    }

    /** 変わっていれば保存する (待たずに戻る)。できなければ、次の [save] でまた書く */
    fun save() {
        if (loaded == null) store.retry()
        if (!current) return
        val version = loaded
        val asked = seq
        val saved = savedChanges
        worker.submit {
            val x = export(it, saved)
            worker.postMain {
                if (loaded != version || !current) return@postMain
                // 取り出した後に、学んだか取り消した: 古い中身は捨てて、取り出し直す
                if (seq != asked) save() else write(x)
            }
        }
    }

    /**
     * 変わっていれば、終わるのを待って保存し、この後に届く中身は書かない。
     * 時間切れなら捨てる。前に書けなかった中身も、その後に取り消したかもしれないので捨てる
     */
    fun finish() {
        if (current) {
            val saved = savedChanges
            val x = worker.await { export(it, saved) }
            if (x == null) store.discard() else write(x)
        }
        loaded = null
    }

    private fun export(e: AiLearner, saved: Long): Exported =
        Exported(if (changes == saved || changes == base) null else e.aiExport(), changes)

    private fun write(x: Exported) {
        if (x.data == null) store.retry()
        else if (x.changes != savedChanges && store.save(x.data)) savedChanges = x.changes
    }
}
