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

    private var cached: UserDictionary? = null

    /** 前の復元を元に戻し終えていなくて読めず、[cached] が空のままか (次に使うときに読み直す) */
    private var unread = false

    /** 中身が変わるたびに増える (IME がエンジンに入れ直すかを決めるのに使う) */
    var version = 0
        private set

    /** 辞書 (初めて使うときにファイルから読む。読めない行は飛ばす) */
    fun get(context: Context): UserDictionary {
        cached?.let {
            if (unread) reload(context, it)
            return it
        }
        val d = try {
            read(context)
        } catch (e: Exception) {
            Log.w(TAG, "ユーザー辞書のファイルを読めませんでした: $e")
            unread = AppFiles.pending(context)
            UserDictionary()
        }
        cached = d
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
    }

    private fun read(context: Context): UserDictionary {
        val f = AppFiles.readable(context, FILE)
        return if (f.exists()) UserDictionary.parse(f.readText()).also {
            if (it.errors.isNotEmpty()) Log.w(TAG, "ユーザー辞書の読めない行: ${it.errors}")
        }.dictionary else UserDictionary()
    }

    /** メモリの中身を [d] に差し替える (バックアップから戻し、ファイルを置き換えた後に呼ぶ) */
    fun replace(d: UserDictionary) {
        cached = d
        unread = false
        version++
    }

    /**
     * 保存する (別名で書いてから置き換える)。空ならファイルを消す。できなければ例外。
     * 前の復元を元に戻し終えていなくて断るときは、変えた中身を元に戻す (後の保存に混ざらないように)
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
            throw IOException("前の復元を元に戻しました。もう一度やり直してください")
        }
        AppFiles.write(context, FILE, if (d.size == 0) null else d.serialize())
    }
}
