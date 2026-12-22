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

    private var cached: PhraseList? = null

    /** 前の復元を元に戻し終えていなくて読めず、[cached] が空のままか (次に使うときに読み直す) */
    private var unread = false

    fun get(context: Context): PhraseList {
        cached?.let {
            if (unread) reload(context, it)
            return it
        }
        val p = try {
            read(context)
        } catch (e: Exception) {
            Log.w(TAG, "定型文のファイルを読めませんでした: $e")
            unread = AppFiles.pending(context)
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
        val f = AppFiles.readable(context, FILE)
        return if (f.exists()) PhraseList.parse(f.readText()).phrases else PhraseList()
    }

    /** メモリの中身を [p] に差し替える (バックアップから戻し、ファイルを置き換えた後に呼ぶ) */
    fun replace(p: PhraseList) {
        cached = p
        unread = false
    }

    /**
     * 保存する。できなければ例外。
     * 前の復元を元に戻し終えていなくて断るときは、変えた中身を元に戻す (後の保存に混ざらないように)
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
            throw IOException("前の復元を元に戻しました。もう一度やり直してください")
        }
        AppFiles.write(context, FILE, if (p.size == 0) null else p.serialize())
    }
}

/**
 * クリップボードの履歴 ([ClipHistory]) を、アプリの中のファイル (filesDir/clip_history.tsv) に保存して読み出す。
 * 履歴を残すかは設定で切れる ([enabled])。切ったら履歴も消す。
 *
 * クリップボードを読めるのは、いま選ばれている IME だけ (Android 10 以降)。IME が [watch] でコピーを聞き、文だけを残す。
 * ほかの IME を使っていた間のコピーは聞けないので、入力欄を選んだときに最後の 1 件だけを拾う ([captureCurrent])。
 * アプリが機密 (パスワードなど) と印を付けたもの (Android 13 以降の EXTRA_IS_SENSITIVE) と、
 * パスワードなどの欄に入力しているときのコピーは残さない。
 */
object ClipHistoryStore {
    const val FILE = "clip_history.tsv"
    private const val TAG = "ShitateClip"
    private const val PREFS = "app_settings"
    const val KEY_ENABLED = "clip_history_enabled"

    /**
     * この時刻 (ミリ秒) までにコピーしたものは、[captureCurrent] で拾わない。
     * 履歴を消した・残さない設定だった・パスワードなどの欄で残さなかったコピーが、
     * クリップボードに残っていても後から履歴に戻らないようにする (バックアップには入れない)
     */
    const val KEY_IGNORE_UP_TO = "clip_history_ignore_up_to"

    /** Android 13 の ClipDescription.EXTRA_IS_SENSITIVE (古い SDK でも名前で引けるように文字で持つ) */
    private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    private var cached: ClipHistory? = null

    /** 保存できなかった中身が [cached] にあるか (次の [get] でまた書く) */
    private var unsaved = false

    /** 履歴を残すか。既定は残す。元の設定が分からない間は残さない ([AppFiles.settingsKnown]) */
    fun enabled(context: Context): Boolean =
        AppFiles.settingsKnown(context) && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    /** 前の復元を元に戻し終えていなければ例外で、何も変えない */
    fun setEnabled(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_ENABLED, on).apply()
        // 切ったら履歴を消す。入れたら、切っていた間のコピーを拾わない
        if (!on) clear(context) else ignoreCopiesUntilNow(context)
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
     * 前の復元を元に戻し終えていなくて読めないときは、その場かぎりの空を返し、次に使うときに読み直す
     */
    fun get(context: Context): ClipHistory {
        val h = cached ?: run {
            val loaded = try {
                val f = AppFiles.readable(context, FILE)
                if (f.exists()) ClipHistory.parse(f.readText()) else ClipHistory()
            } catch (e: Exception) {
                Log.w(TAG, "クリップボードの履歴のファイルを読めませんでした: $e")
                if (AppFiles.pending(context)) return ClipHistory()
                ClipHistory()
            }
            cached = loaded
            loaded
        }
        if (h.trim(System.currentTimeMillis()) || unsaved) save(context)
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

    /** 履歴を消す (クリップボードに残っているものも、後から拾わない)。前の復元を元に戻し終えていなければ例外で、何も消さない */
    fun clear(context: Context) {
        AppFiles.requireWritable(context)
        get(context).clear()
        save(context)
        ignoreCopiesUntilNow(context)
    }

    /** ピン留めするか外す。前の復元を元に戻し終えていなければ例外で、何も変えない */
    fun setPinned(context: Context, text: String, pinned: Boolean) {
        AppFiles.requireWritable(context)
        get(context).setPinned(text, pinned)
        save(context)
    }

    /** 履歴から 1 件消す (クリップボードに残っていても、後から拾わない)。前の復元を元に戻し終えていなければ例外で、何も消さない */
    fun remove(context: Context, text: String) {
        AppFiles.requireWritable(context)
        get(context).remove(text)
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
            if (get(context).add(text, System.currentTimeMillis(), time, ignoreUpTo(context))) save(context)
        }
        cm.addPrimaryClipChangedListener(listener)
        return listener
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
