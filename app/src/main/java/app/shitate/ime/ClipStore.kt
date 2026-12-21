package app.shitate.ime

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.util.Log
import app.shitate.ime.clip.ClipHistory
import app.shitate.ime.clip.PhraseList
import java.io.File
import java.io.IOException

/** ファイルを別名で書いてから置き換える。空なら消す。できなければ例外 */
private fun writeAtomically(f: File, text: String?) {
    if (text == null) {
        f.delete()
        return
    }
    val tmp = File(f.parentFile, f.name + ".tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(f)) {
        f.delete()
        if (!tmp.renameTo(f)) {
            tmp.delete()
            throw IOException("${f.name} を保存できませんでした")
        }
    }
}

/**
 * 定型文 ([PhraseList]) を、アプリの中のファイル (filesDir/phrases.txt) に保存して読み出す。
 * IME と設定の画面は同じプロセスのメインスレッドで動くので、1 つの [PhraseList] を共有する。中身を変えたら [save] を呼ぶ。
 */
object PhraseStore {
    private const val FILE = "phrases.txt"
    private const val TAG = "ShitatePhrases"

    private var cached: PhraseList? = null

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun get(context: Context): PhraseList {
        cached?.let { return it }
        val f = file(context)
        val p = try {
            if (f.exists()) PhraseList.parse(f.readText()).phrases else PhraseList()
        } catch (e: Exception) {
            Log.w(TAG, "定型文のファイルを読めませんでした: $e")
            PhraseList()
        }
        cached = p
        return p
    }

    /** 中身を [p] に置き換えて保存する (バックアップから戻すとき)。できなければ例外 */
    fun replace(context: Context, p: PhraseList) {
        cached = p
        save(context)
    }

    /** 保存する。できなければ例外 */
    fun save(context: Context) {
        val p = cached ?: return
        writeAtomically(file(context), if (p.size == 0) null else p.serialize())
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
    private const val FILE = "clip_history.tsv"
    private const val TAG = "ShitateClip"
    private const val PREFS = "app_settings"
    private const val KEY_ENABLED = "clip_history_enabled"

    /**
     * この時刻 (ミリ秒) までにコピーしたものは、[captureCurrent] で拾わない。
     * 履歴を消した・残さない設定だった・パスワードなどの欄で残さなかったコピーが、
     * クリップボードに残っていても後から履歴に戻らないようにする (バックアップには入れない)
     */
    private const val KEY_IGNORE_UP_TO = "clip_history_ignore_up_to"

    /** Android 13 の ClipDescription.EXTRA_IS_SENSITIVE (古い SDK でも名前で引けるように文字で持つ) */
    private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

    private var cached: ClipHistory? = null

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, on).apply()
        // 切ったら履歴を消す。入れたら、切っていた間のコピーを拾わない
        if (!on) clear(context) else ignoreCopiesUntilNow(context)
    }

    /** いままでにコピーしたものを、[captureCurrent] でも [watch] でも拾わないようにする */
    fun ignoreCopiesUntilNow(context: Context) {
        val now = System.currentTimeMillis()
        if (now > ignoreUpTo(context)) context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_IGNORE_UP_TO, now).apply()
    }

    private fun ignoreUpTo(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_IGNORE_UP_TO, 0L)

    /** 履歴 (1 時間たったものは消してから返す) */
    fun get(context: Context): ClipHistory {
        val h = cached ?: run {
            val f = file(context)
            val loaded = try {
                if (f.exists()) ClipHistory.parse(f.readText()) else ClipHistory()
            } catch (e: Exception) {
                Log.w(TAG, "クリップボードの履歴のファイルを読めませんでした: $e")
                ClipHistory()
            }
            cached = loaded
            loaded
        }
        if (h.trim(System.currentTimeMillis())) save(context)
        return h
    }

    /** 保存する (できなければ記録だけして続ける: 履歴は無くても困らない) */
    fun save(context: Context) {
        val h = cached ?: return
        try {
            writeAtomically(file(context), if (h.size == 0) null else h.serialize())
        } catch (e: Exception) {
            Log.w(TAG, "クリップボードの履歴を保存できませんでした: $e")
        }
    }

    /** 履歴を消す (クリップボードに残っているものも、後から拾わない) */
    fun clear(context: Context) {
        get(context).clear()
        save(context)
        ignoreCopiesUntilNow(context)
    }

    /** 履歴から 1 件消す (クリップボードに残っていても、後から拾わない) */
    fun remove(context: Context, text: String) {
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
            if (!enabled(context)) return@OnPrimaryClipChangedListener
            // パスワードなどの欄でのコピーは残さず、後から [captureCurrent] でも拾わない
            if (skip()) {
                ignoreCopiesUntilNow(context)
                return@OnPrimaryClipChangedListener
            }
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
