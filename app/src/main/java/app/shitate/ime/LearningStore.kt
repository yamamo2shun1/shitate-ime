package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.conversion.Learning
import java.io.IOException

/**
 * 変換の学習 ([Learning]) を、アプリの中のファイル (filesDir/learning.tsv) に保存して読み出す。
 * IME と設定の画面は同じプロセスのメインスレッドで動くので、1 つの [Learning] を共有する。
 * 学習を使うか (既定は使う) は設定のトップで切り替える。
 */
object LearningStore {
    private const val FILE = "learning.tsv"
    private const val PREFS = "app_settings"
    private const val KEY_ENABLED = "learning"
    private const val KEY_UNKNOWN_WORDS = "learn_unknown_words"
    private const val TAG = "ShitateLearning"
    private const val LABEL = "学習"

    private var cached: Learning? = null
    private var dirty = false

    /** 前の読み取りに失敗したか (同じ記録を繰り返さない) */
    private var failed = false

    /**
     * 中身と設定の版: リセット・復元・設定の切り替えのたびに増える。
     * 組み立てた語の判定は裏で動くので、頼んだときと版が違えば、その結果を捨てる ([app.shitate.ime.engine.UnknownWordSync])
     */
    var version = 0
        private set

    /** 学習を使うか (覚える・覚えた表記を前に出す)。既定は使う。元の設定が分からない間は使わない ([AppFiles.settingsKnown]) */
    fun isEnabled(context: Context): Boolean =
        AppFiles.settingsKnown(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    /** 前の復元を元に戻し終えていなければ例外で、何も変えない */
    fun setEnabled(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_ENABLED, on).apply()
        version++
    }

    /** 「組み立てた語を覚える」の切り替えの値。既定は使う。元の設定が分からない間は使わない */
    fun isUnknownWordsOn(context: Context): Boolean =
        AppFiles.settingsKnown(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_UNKNOWN_WORDS, true)

    /** 組み立てた語を覚えるか。変換の学習を使うときだけ */
    fun learnsUnknownWords(context: Context): Boolean = isEnabled(context) && isUnknownWordsOn(context)

    /** 前の復元を元に戻し終えていなければ例外で、何も変えない */
    fun setUnknownWordsOn(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_UNKNOWN_WORDS, on).apply()
        version++
    }

    /**
     * 覚えた中身 (初めて使うときにファイルから読む)。
     * 読めないときは、その場かぎりの空を返し、次に使うときに読み直す。空は覚えないので、元のファイルを上書きしない
     */
    fun get(context: Context): Learning {
        cached?.let { return it }
        return try {
            (AppFiles.read(context, FILE, LABEL)?.let { Learning.parse(it) } ?: Learning()).also {
                cached = it
                failed = false
            }
        } catch (e: Exception) {
            if (!failed) Log.w(TAG, "学習を読めませんでした: $e (${e.cause})")
            failed = true
            Learning()
        }
    }

    /** ファイルを読めないか (先に読み直す) */
    fun unreadable(context: Context): Boolean {
        get(context)
        return cached == null
    }

    /** 覚えた中身。読めなければ例外 */
    fun require(context: Context): Learning {
        get(context)
        return cached ?: throw IOException("${LABEL}のファイルを読めません")
    }

    /**
     * [l] ([get] で得たもの) を [action] で変える (次の [save] で書く)。変えたら true。
     * [l] が、読めなかったときの仮の空か、もう差し替わった古いものなら、何もしない
     */
    fun update(l: Learning, action: (Learning) -> Unit): Boolean {
        if (l !== cached) return false
        action(l)
        markDirty()
        return true
    }

    /** 確定で覚える前の控え [s] に戻す。戻したら true。いまの中身から取った控えでなければ、何もしない ([update]) */
    fun restore(s: Learning.Snapshot): Boolean = update(s.owner) { it.restore(s) }

    /** 覚えた中身が変わった (次の [save] で書く) */
    fun markDirty() {
        dirty = true
    }

    /** 変わっていれば保存する (別名で書いてから置き換える)。できなければ記録だけして false (次の [save] でまた書く) */
    fun save(context: Context): Boolean {
        val l = cached ?: return true
        if (!dirty) return true
        try {
            AppFiles.write(context, FILE, l.serialize())
            dirty = false
        } catch (e: Exception) {
            Log.w(TAG, "学習を保存できませんでした: $e")
        }
        return !dirty
    }

    /**
     * 辞書から無くなる登録語 [words] から来た分 ([Learning.derivedFrom]) と、その数えかけの分を忘れて、すぐ保存する。
     * 忘れた分を戻して保存し直す処理を返す (忘れるものが無ければ、何も書かずに null)。
     * 読めないか保存できなければ例外で、何も忘れない
     */
    fun forgetWords(context: Context, words: Set<Pair<String, String>>, keep: Set<Pair<String, String>>): (() -> Unit)? {
        val l = try {
            require(context)
        } catch (e: IOException) {
            throw IOException("学習のファイルを読めないので、変えていません", e)
        }
        val records = l.derivedFrom(words, keep)
        val pending = words.filter { (r, w) -> l.isPending(r, w) }
        if (records.isEmpty() && pending.isEmpty()) return null
        val before = l.snapshot(records.map { it.first })
        val pendingBefore = l.pendingSnapshot()
        val undo = {
            l.restore(before)
            l.restorePending(pendingBefore)
            markDirty()
        }
        for ((r, s) in records) l.forget(r, s)
        for ((r, s) in pending) l.removePending(r, s)
        markDirty()
        if (!save(context)) {
            undo()
            throw IOException("学習を保存できないので、変えていません")
        }
        return {
            undo()
            save(context)
        }
    }

    /** メモリの中身を [l] に差し替える (バックアップから戻し、ファイルを置き換えた後に呼ぶ) */
    fun replace(l: Learning) {
        cached = l
        dirty = false
        version++
    }

    /**
     * 覚えた中身から [action] で忘れる ([action] は忘れたら true)。忘れたら true (次の [save] で書く)。
     * 前の復元を元に戻し終えていないか、ファイルを読めなければ例外で、何も忘れない
     */
    fun forget(context: Context, action: (Learning) -> Boolean): Boolean {
        AppFiles.requireWritable(context)
        if (!action(require(context))) return false
        markDirty()
        return true
    }

    /** 覚えた中身をすべて消す (ファイルも消す)。できなければ例外で、何も消さない */
    fun clear(context: Context) {
        AppFiles.write(context, FILE, null)
        cached?.clear()
        dirty = false
        version++
    }
}
