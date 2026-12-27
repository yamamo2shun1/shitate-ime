package app.shitate.ime

import android.content.Context
import android.util.Log
import app.shitate.ime.conversion.Learning
import app.shitate.ime.conversion.UserDictionary
import java.io.IOException

/**
 * 組み立てて確定した未知語を数え、2 回目でユーザー辞書の「未知語」パックに登録する。メインスレッドだけで使う。
 * 数えかけの分は変換の学習 ([LearningStore]) に、登録した語はユーザー辞書 ([UserDictionaryStore]) に入る。
 * 入力欄を離れた後に呼ばれることがあるので、変えたらその場で保存する。
 */
object UnknownWordStore {
    private const val TAG = "ShitateUnknownWord"

    /**
     * 知らない語 (読み [reading]・表記 [surface]) を 1 回組み立てた。登録したら true。
     * いまの辞書か学習にある語・ファイルを読めないときは何もしない。
     * 登録できなければ (保存の失敗・数の上限)、数えかけの分を残し、次に組み立てたときにやり直す
     */
    fun learn(context: Context, reading: String, surface: String): Boolean {
        val learning: Learning
        val dictionary: UserDictionary
        try {
            learning = LearningStore.require(context)
            dictionary = UserDictionaryStore.require(context)
        } catch (e: IOException) {
            return false
        }
        val entry = UserDictionary.Entry(reading, surface)
        if (dictionary.contains(entry) || learning.has(reading, surface)) {
            forgetPending(context, learning, reading, surface)
            return false
        }
        if (!learning.isPending(reading, surface)) {
            LearningStore.update(learning) { it.addPending(reading, surface, Learning.today()) }
            LearningStore.save(context)
            return false
        }
        if (dictionary.addMissing(listOf(entry), UserDictionary.UNKNOWN_PACK) == 0) return false
        try {
            UserDictionaryStore.save(context)
        } catch (e: Exception) {
            // 語はログに残さない
            Log.w(TAG, "組み立てた語を登録できませんでした: $e")
            return false
        }
        forgetPending(context, learning, reading, surface)
        return true
    }

    private fun forgetPending(context: Context, learning: Learning, reading: String, surface: String) {
        if (!learning.isPending(reading, surface)) return
        LearningStore.update(learning) { it.removePending(reading, surface) }
        LearningStore.save(context)
    }
}
