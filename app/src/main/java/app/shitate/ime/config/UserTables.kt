package app.shitate.ime.config

import android.content.Context
import java.io.IOException

/**
 * IME が使っているユーザーの表の中身。入力欄が始まるたびに [refresh] を呼ぶ。
 * [onUnreadable] は、表を読めなくなったときに 1 回だけ呼ぶ (読めないままの間は繰り返さない)
 */
class UserTables(private val context: Context, private val onUnreadable: (ConfigKind, IOException) -> Unit) {
    private var stamp: String? = null
    private val texts = HashMap<ConfigKind, String>()
    private val unread = HashSet<ConfigKind>()

    /** 中身。無い・空・読めないときは空 (既定の表だけを使う) */
    fun text(kind: ConfigKind): String = texts[kind] ?: ""

    /**
     * 印が変わっていれば両方を、変わっていなければ前に読めなかった表だけを読む。
     * 使う中身が変わったかもしれない (表を作り直す) なら true
     */
    fun refresh(): Boolean {
        // 印は読む前に取る: 読んでいる間に保存されたら、次に読み直す
        val now = UserConfig.stamp(context)
        val changed = now != stamp
        stamp = now
        var reload = changed
        for (kind in if (changed) ConfigKind.entries else unread.toList()) {
            try {
                texts[kind] = UserConfig.readUser(context, kind)
                unread.remove(kind)
                reload = true
            } catch (e: IOException) {
                texts.remove(kind)
                if (unread.add(kind)) onUnreadable(kind, e)
            }
        }
        return reload
    }
}
