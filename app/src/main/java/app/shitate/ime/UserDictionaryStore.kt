package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.conversion.UserDictionary
import java.io.IOException

/**
 * ユーザー辞書 ([UserDictionary]) を、アプリの中のファイル (filesDir/userdict.tsv) に保存して読み出す。
 * IME と設定の画面は同じプロセスのメインスレッドで動くので、1 つの [UserDictionary] を共有する。
 * 中身を変えたら [save] を呼ぶ。[version] が変わるので、IME は次の入力欄で変換エンジンに入れ直す。
 */
object UserDictionaryStore {
    private const val FILE = "userdict.tsv"
    private const val TAG = "ShitateUserDict"
    private const val LABEL = "ユーザー辞書"
    private const val UNREADABLE = "${LABEL}のファイルを読めません"

    private var cached: UserDictionary? = null

    /** 読めず、[cached] が空のままか (次に使うときに読み直す)。この間の [cached] は保存しない */
    private var unread = false

    /** 最後に読んだか書いたときの語 (自動で登録した語が無くなったかを、[save] で見る) */
    private var saved: List<UserDictionary.Entry> = emptyList()

    /** 中身が変わるたびに増える (IME がエンジンに入れ直すかを決めるのに使う) */
    var version = 0
        private set

    /** 辞書 (初めて使うときにファイルから読む。読めない行は飛ばす)。ファイルを読めない間は空で、使うたびに読み直す ([unreadable]) */
    fun get(context: Context): UserDictionary {
        cached?.let {
            if (unread) reload(context, it)
            return it
        }
        val d = try {
            read(context)
        } catch (e: Exception) {
            Log.w(TAG, "ユーザー辞書のファイルを読めませんでした: $e (${e.cause})")
            unread = true
            UserDictionary()
        }
        cached = d
        saved = d.entries
        return d
    }

    /** [d] の中身をファイルの中身にする (画面が持っている参照からも、そう見える)。読めなければ空にして、次に使うときに読み直す */
    private fun reload(context: Context, d: UserDictionary) {
        try {
            d.resetTo(read(context))
            unread = false
            version++
        } catch (e: Exception) {
            d.resetTo(UserDictionary())
            unread = true
        }
        saved = d.entries
    }

    private fun read(context: Context): UserDictionary {
        val text = AppFiles.read(context, FILE, LABEL) ?: return UserDictionary()
        return UserDictionary.parse(text).also {
            // 行の中身 (読み・単語・パックの名前) はログに残さない
            if (it.errors.isNotEmpty()) Log.w(TAG, "ユーザー辞書の読めない行: ${it.errors.size} 行")
            if (it.packErrors.isNotEmpty()) Log.w(TAG, "ユーザー辞書のパックの名前が使えない行: ${it.packErrors.size} 行")
        }.dictionary
    }

    /** ファイルを読めないか (先に読み直す) */
    fun unreadable(context: Context): Boolean {
        get(context)
        return unread
    }

    /** 辞書。ファイルを読めなければ例外 */
    fun require(context: Context): UserDictionary {
        val d = get(context)
        if (unread) throw IOException(UNREADABLE)
        return d
    }

    /**
     * ずっと読めないファイルを消して、空から始める。先にもう一度読み、読めたら消さずに false。消せなければ例外。
     * 前の復元を元に戻し終えてから読み直す (読んだ後に元に戻ると、戻ったばかりの元のファイルを消してしまう)
     */
    fun discardUnreadable(context: Context): Boolean {
        AppFiles.requireWritable(context)
        val d = get(context)
        if (!unread) return false
        AppFiles.write(context, FILE, null)
        d.resetTo(UserDictionary())
        saved = emptyList()
        unread = false
        version++
        return true
    }

    /** メモリの中身を [d] に差し替える (バックアップから戻し、ファイルを置き換えた後に呼ぶ) */
    fun replace(d: UserDictionary) {
        cached = d
        saved = d.entries
        unread = false
        version++
    }

    /**
     * 保存する (別名で書いてから置き換える)。語もパックも無ければファイルを消す。できなければ例外。
     * できなかったときは、変えた中身をファイルの中身に戻す (消したつもりの無い語が、後の保存で消えたりしないように)。
     *
     * 自動で登録した語が無くなるときは、先に学習からも忘れさせて保存する ([forgetGone])。
     * 学習を保存できなければ、辞書も変えない (辞書からは消えたのに、学習から候補に出続けることが無いように)
     */
    fun save(context: Context) {
        val d = cached ?: return
        version++
        try {
            AppFiles.requireWritable(context)
        } catch (e: IOException) {
            reload(context, d)
            throw e
        }
        if (unread) {
            // 空と見えていたところに加えた変更なので、元の中身を出し直して、やり直してもらう
            reload(context, d)
            throw IOException(if (unread) UNREADABLE else "ユーザー辞書を読み直しました。もう一度やり直してください")
        }
        var undo: (() -> Unit)? = null
        try {
            undo = forgetGone(context, d)
            AppFiles.write(context, FILE, if (d.isEmpty) null else d.serialize())
        } catch (e: Exception) {
            undo?.invoke()
            reload(context, d)
            throw e
        }
        saved = d.entries
    }

    /**
     * 自動で登録した語のうち、[d] に無くなったものを、学習から忘れさせて保存する。戻す処理を返す (忘れるものが無ければ null)。
     * 残る語と、一緒に消える自分で登録した語の学習は残す
     */
    private fun forgetGone(context: Context, d: UserDictionary): (() -> Unit)? {
        if (saved.none { it.auto }) return null
        val left = d.entries
        val leftWords = left.mapTo(HashSet()) { it.reading to it.word }
        val (auto, own) = saved.filter { (it.reading to it.word) !in leftWords }.partition { it.auto }
        if (auto.isEmpty()) return null
        return LearningStore.forgetWords(context, auto.mapTo(HashSet()) { it.reading to it.word }, UserDictionary.surfacesOf(left + own))
    }
}
