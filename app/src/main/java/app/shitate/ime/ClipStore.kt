package app.shitate.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log
import app.shitate.ime.clip.ClipHistory
import app.shitate.ime.clip.PhraseList
import java.io.IOException

/**
 * 定型文 ([PhraseList]) を、アプリの中のファイル (filesDir/phrases.txt) に保存して読み出す。
 * IME と設定の画面は同じプロセスのメインスレッドで動くので、1 つの [PhraseList] を共有する。中身を変えたら [save] を呼ぶ。
 */
object PhraseStore {
    private const val FILE = "phrases.txt"
    private const val TAG = "ShitatePhrases"
    private const val LABEL = "定型文"
    private const val UNREADABLE = "${LABEL}のファイルを読めません"

    private var cached: PhraseList? = null

    /** 読めず、[cached] が空のままか (次に使うときに読み直す)。この間の [cached] は保存しない */
    private var unread = false

    /** 定型文 (初めて使うときにファイルから読む)。ファイルを読めない間は空で、使うたびに読み直す ([unreadable]) */
    fun get(context: Context): PhraseList {
        cached?.let {
            if (unread) reload(context, it)
            return it
        }
        val p = try {
            read(context)
        } catch (e: Exception) {
            Log.w(TAG, "定型文のファイルを読めませんでした: $e (${e.cause})")
            unread = true
            PhraseList()
        }
        cached = p
        return p
    }

    /** [p] の中身をファイルの中身にする (画面が持っている参照からも、そう見える)。読めなければ空にして、次に使うときに読み直す */
    private fun reload(context: Context, p: PhraseList) {
        try {
            p.resetTo(read(context))
            unread = false
        } catch (e: Exception) {
            p.resetTo(PhraseList())
            unread = true
        }
    }

    private fun read(context: Context): PhraseList {
        val text = AppFiles.read(context, FILE, LABEL) ?: return PhraseList()
        return PhraseList.parse(text).phrases
    }

    /** ファイルを読めないか (先に読み直す) */
    fun unreadable(context: Context): Boolean {
        get(context)
        return unread
    }

    /** 定型文。ファイルを読めなければ例外 */
    fun require(context: Context): PhraseList {
        val p = get(context)
        if (unread) throw IOException(UNREADABLE)
        return p
    }

    /**
     * ずっと読めないファイルを消して、空から始める。先にもう一度読み、読めたら消さずに false。消せなければ例外。
     * 前の復元を元に戻し終えてから読み直す (読んだ後に元に戻ると、戻ったばかりの元のファイルを消してしまう)
     */
    fun discardUnreadable(context: Context): Boolean {
        AppFiles.requireWritable(context)
        val p = get(context)
        if (!unread) return false
        AppFiles.write(context, FILE, null)
        p.resetTo(PhraseList())
        unread = false
        return true
    }

    /** メモリの中身を [p] に差し替える (バックアップから戻し、ファイルを置き換えた後に呼ぶ) */
    fun replace(p: PhraseList) {
        cached = p
        unread = false
    }

    /**
     * 保存する。できなければ例外。
     * できなかったときは、変えた中身をファイルの中身に戻す (消したつもりの無い定型文が、後の保存で消えたりしないように)
     */
    fun save(context: Context) {
        val p = cached ?: return
        try {
            AppFiles.requireWritable(context)
        } catch (e: IOException) {
            reload(context, p)
            throw e
        }
        if (unread) {
            // 空と見えていたところに加えた変更なので、元の中身を出し直して、やり直してもらう
            reload(context, p)
            throw IOException(if (unread) UNREADABLE else "定型文を読み直しました。もう一度やり直してください")
        }
        try {
            AppFiles.write(context, FILE, if (p.size == 0) null else p.serialize())
        } catch (e: Exception) {
            reload(context, p)
            throw e
        }
    }
}

/**
 * クリップボードの履歴 ([ClipHistory]) を、アプリの中のファイル (filesDir/clip_history.tsv) に保存して読み出す。
 * 履歴を残すかは設定で切れる ([enabled])。切ったら履歴も消す。
 *
 * クリップボードを読めるのは、いま選ばれている IME だけ (Android 10 以降)。IME が [watch] でコピーを聞き、文だけを残す。
 * ほかの IME を使っていた間のコピーは聞けないので、入力欄を選んだときに最後の 1 件だけを拾う ([captureCurrent])。
 * アプリが機密 (パスワードなど) と印を付けたもの ([EXTRA_IS_SENSITIVE]) と、
 * パスワードなどの欄に入力しているときのコピーは残さない。入力欄が無い画面でのコピーは残す。
 */
object ClipHistoryStore {
    const val FILE = "clip_history.tsv"
    private const val TAG = "ShitateClip"
    private const val LABEL = "クリップボードの履歴"
    private const val PREFS = "app_settings"
    const val KEY_ENABLED = "clip_history_enabled"

    /**
     * この時刻 (ミリ秒) までにコピーしたものは、[captureCurrent] で拾わない。
     * 履歴を消した・残さない設定だった・パスワードなどの欄で残さなかったコピーが、
     * クリップボードに残っていても後から履歴に戻らないようにする (バックアップには入れない)
     */
    const val KEY_IGNORE_UP_TO = "clip_history_ignore_up_to"

    /** ClipDescription.EXTRA_IS_SENSITIVE と同じ名前。定数は Android 13 からだが、12 でも、アプリがこの名前で付けた印を見る */
    private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    private var cached: ClipHistory? = null

    /** 保存できなかった中身が [cached] にあるか (次の [get] でまた書く) */
    private var unsaved = false

    /** 前の読み取りに失敗したか (同じ記録を繰り返さない) */
    private var failed = false

    /** 履歴を残すか。既定は残す。元の設定が分からない間は残さない ([AppFiles.settingsKnown]) */
    fun enabled(context: Context): Boolean =
        AppFiles.settingsKnown(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    /** 前の復元を元に戻し終えていないか、切るときに履歴を消せなければ例外で、何も変えない */
    fun setEnabled(context: Context, on: Boolean) {
        val e = AppFiles.editSettings(context)
        // 切るときは、先に履歴を消す (消せないのに切れたように見せない)
        if (!on) clear(context)
        e.putBoolean(KEY_ENABLED, on).apply()
        // 入れたら、切っていた間のコピーを拾わない
        if (on) ignoreCopiesUntilNow(context)
    }

    /**
     * いままでにコピーしたものを、[captureCurrent] でも [watch] でも拾わないようにする。
     * 前の復元を元に戻し終えていなくても覚える (元に戻すときも、この時刻は戻さない)
     */
    fun ignoreCopiesUntilNow(context: Context) {
        val now = System.currentTimeMillis()
        if (now > ignoreUpTo(context)) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_IGNORE_UP_TO, now).apply()
    }

    /** いままでにコピーしたものを拾わないようにする [KEY_IGNORE_UP_TO] の値 */
    fun ignoreUpToNow(context: Context): Long = maxOf(System.currentTimeMillis(), ignoreUpTo(context))

    private fun ignoreUpTo(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_IGNORE_UP_TO, 0L)

    /**
     * 履歴 (1 時間たったものは消してから返す)。
     * 読めないときは、その場かぎりの空を返し、次に使うときに読み直す。空は覚えないので、元のファイルを上書きしない
     */
    fun get(context: Context): ClipHistory {
        val h = cached ?: run {
            val loaded = try {
                AppFiles.read(context, FILE, LABEL)?.let { ClipHistory.parse(it) } ?: ClipHistory()
            } catch (e: Exception) {
                if (!failed) Log.w(TAG, "クリップボードの履歴を読めませんでした: $e (${e.cause})")
                failed = true
                return ClipHistory()
            }
            failed = false
            cached = loaded
            loaded
        }
        if (h.trim(System.currentTimeMillis()) || unsaved) save(context)
        return h
    }

    /** 履歴。読めなければ例外 */
    private fun require(context: Context): ClipHistory {
        val h = get(context)
        if (cached == null) throw IOException("${LABEL}のファイルを読めません")
        return h
    }

    /** 保存する (できなければ記録だけして続ける: 履歴は無くても困らない) */
    fun save(context: Context) {
        val h = cached ?: return
        try {
            AppFiles.write(context, FILE, if (h.size == 0) null else h.serialize())
            unsaved = false
        } catch (e: Exception) {
            unsaved = true
            Log.w(TAG, "クリップボードの履歴を保存できませんでした: $e")
        }
    }

    /** メモリの中身を捨てる (バックアップから戻し、履歴のファイルを消した後に呼ぶ) */
    fun forgetCache() {
        cached = null
        unsaved = false
    }

    /** 履歴を消す (クリップボードに残っているものも、後から拾わない)。読めないファイルも消す。できなければ例外で、何も消さない */
    fun clear(context: Context) {
        AppFiles.write(context, FILE, null)
        cached?.clear()
        unsaved = false
        ignoreCopiesUntilNow(context)
    }

    /** ピン留めするか外す。前の復元を元に戻し終えていないか、読めなければ例外で、何も変えない */
    fun setPinned(context: Context, text: String, pinned: Boolean) {
        AppFiles.requireWritable(context)
        require(context).setPinned(text, pinned)
        save(context)
    }

    /** 履歴から 1 件消す (クリップボードに残っていても、後から拾わない)。前の復元を元に戻し終えていないか、読めなければ例外で、何も消さない */
    fun remove(context: Context, text: String) {
        AppFiles.requireWritable(context)
        require(context).remove(text)
        save(context)
        ignoreCopiesUntilNow(context)
    }

    /**
     * クリップボードのコピーを聞き始める。止めるときは返した聞き手を [ClipboardManager.removePrimaryClipChangedListener] に渡す。
     * [skip] が true を返すあいだ (パスワードなどの欄に入力しているとき) のコピーは残さない。
     * 同じコピーの知らせが後からもう一度届くことがある (Android 12 以降の文の分類が済んだときなど) ので、
     * 履歴を消す前などにコピーしたもの ([KEY_IGNORE_UP_TO]) は、ここでも足さない
     */
    fun watch(context: Context, skip: () -> Boolean): ClipboardManager.OnPrimaryClipChangedListener? {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
        val listener = ClipboardManager.OnPrimaryClipChangedListener {
            if (!accepts(context, skip())) return@OnPrimaryClipChangedListener
            val (text, time) = try {
                val clip = cm.primaryClip ?: return@OnPrimaryClipChangedListener
                if (isSensitive(clip.description)) return@OnPrimaryClipChangedListener
                (clip.getItemAt(0)?.text?.toString() ?: return@OnPrimaryClipChangedListener) to (clip.description?.timestamp ?: 0L)
            } catch (e: Exception) {
                // 選ばれていない IME などで読めないときは残さない
                Log.w(TAG, "クリップボードを読めませんでした: $e")
                return@OnPrimaryClipChangedListener
            }
            record(context, text, time)
        }
        cm.addPrimaryClipChangedListener(listener)
        return listener
    }

    /** [copiedAt] (分からなければ 0) にコピーした文を履歴に足して保存する。[KEY_IGNORE_UP_TO] までのものは足さない */
    internal fun record(context: Context, text: String, copiedAt: Long) {
        if (get(context).add(text, System.currentTimeMillis(), copiedAt, ignoreUpTo(context))) save(context)
    }

    /**
     * パスワードなどの欄を離れたときに呼ぶ。[since] (欄に入った時刻) からのコピーを、後から拾わないようにする。
     * 欄にいた間のコピーの知らせは、欄を移った後に届くことがあり、そのときの欄だけを見ると残してしまう。
     * 欄に入る前のコピーには印を付けない (ほかの IME を使っていた間の最後の 1 件を、この後で拾えるように)
     */
    fun leftSkipped(context: Context, since: Long) {
        val copiedAt = try {
            context.getSystemService(ClipboardManager::class.java)?.primaryClipDescription?.timestamp ?: 0L
        } catch (e: Exception) {
            Log.w(TAG, "クリップボードの時刻を読めませんでした: $e")
            0L
        }
        leftSkipped(context, since, copiedAt)
    }

    /** [copiedAt] はいまクリップボードにあるもののコピーした時刻。分からなければ (0)、残さない側に倒す */
    internal fun leftSkipped(context: Context, since: Long, copiedAt: Long) {
        if (copiedAt <= 0L || copiedAt >= since) ignoreCopiesUntilNow(context)
    }

    /**
     * いまのコピーを履歴に残してよいか。[skip] (パスワードなどの欄) のコピーは残さず、後から [captureCurrent] でも拾わない。
     * 履歴を切っていても先に印を付ける: 元の設定が分からずに切っている間のものを、元に戻った後で拾わないように
     */
    internal fun accepts(context: Context, skip: Boolean): Boolean {
        if (skip) ignoreCopiesUntilNow(context)
        return !skip && enabled(context)
    }

    /**
     * いまクリップボードにある最後の 1 件を、まだ履歴に無ければコピーした時刻で足す
     * (ほかの IME を使っていた間は聞けないので、入力欄を選んだときに拾う)。
     * 時刻が分からない・1 時間より前のもの、履歴を消す前などにコピーしたもの ([KEY_IGNORE_UP_TO]) は足さない
     */
    fun captureCurrent(context: Context) {
        if (!enabled(context)) return
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val (text, time) = try {
            val clip = cm.primaryClip ?: return
            if (isSensitive(clip.description)) return
            val t = clip.description?.timestamp ?: 0L
            (clip.getItemAt(0)?.text?.toString() ?: return) to t
        } catch (e: Exception) {
            Log.w(TAG, "クリップボードを読めませんでした: $e")
            return
        }
        if (time <= 0L) return
        if (get(context).addIfMissing(text, time, System.currentTimeMillis(), ignoreUpTo(context))) save(context)
    }

    private fun isSensitive(d: ClipDescription?): Boolean {
        val extras = d?.extras ?: return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false)) return true
        }
        return extras.getBoolean(EXTRA_IS_SENSITIVE, false)
    }
}
