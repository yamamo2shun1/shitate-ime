package app.shitate.ime

import android.content.Context
import app.shitate.ime.backup.Backup
import app.shitate.ime.clip.PhraseList
import app.shitate.ime.config.ConfigKind
import app.shitate.ime.config.UserConfig
import app.shitate.ime.conversion.Learning
import app.shitate.ime.conversion.UserDictionary
import java.io.InputStream
import java.io.OutputStream

/**
 * バックアップ ([Backup]) の書き出しと読み込み。中身は学習・ユーザー辞書・定型文・ローマ字テーブルとキーバインド設定・設定の値
 * (クリップボードの履歴は入れない)。読み込みは、いまの中身をバックアップの中身に置き換える (入っていないものは空にする)。
 */
object BackupStore {
    private const val PREFS = "app_settings"

    /** いまの中身をバックアップにして書く */
    fun export(context: Context, out: OutputStream) {
        val files = mapOf(
            Backup.LEARNING to LearningStore.get(context).serialize(),
            Backup.USER_DICTIONARY to UserDictionaryStore.get(context).let { if (it.size == 0) "" else it.serialize() },
            Backup.PHRASES to PhraseStore.get(context).let { if (it.size == 0) "" else it.serialize() },
            Backup.ROMAJI to UserConfig.readUser(context, ConfigKind.ROMAJI),
            Backup.KEYMAP to UserConfig.readUser(context, ConfigKind.KEYMAP),
        )
        val settings = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        Backup.write(out, files, settings, BuildConfig.VERSION_NAME)
    }

    /** 読んだバックアップ (置き換える前に中身の数を見せる) */
    class Loaded(
        val contents: Backup.Contents,
        val learning: Learning,
        val dictionary: UserDictionary,
        val phrases: PhraseList,
    )

    /** バックアップを読む (まだ置き換えない)。読めなければ例外 */
    fun load(input: InputStream): Loaded {
        val c = Backup.read(input)
        return Loaded(
            c,
            c.files[Backup.LEARNING]?.let { Learning.parse(it) } ?: Learning(),
            c.files[Backup.USER_DICTIONARY]?.let { UserDictionary.parse(it).dictionary } ?: UserDictionary(),
            c.files[Backup.PHRASES]?.let { PhraseList.parse(it).phrases } ?: PhraseList(),
        )
    }

    /** いまの中身を、読んだバックアップの中身に置き換える。保存できなければ例外 */
    fun restore(context: Context, b: Loaded) {
        val c = b.contents
        LearningStore.replace(context, b.learning)
        UserDictionaryStore.replace(context, b.dictionary)
        PhraseStore.replace(context, b.phrases)
        UserConfig.saveUser(context, ConfigKind.ROMAJI, c.files[Backup.ROMAJI].orEmpty())
        UserConfig.saveUser(context, ConfigKind.KEYMAP, c.files[Backup.KEYMAP].orEmpty())
        // 設定は、バックアップに入れる名前をいったんすべて消して (既定に戻して) から、入っている値を入れる
        val e = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        Backup.SETTING_KEYS.keys.forEach { e.remove(it) }
        for ((key, v) in c.settings) when (v) {
            is Boolean -> e.putBoolean(key, v)
            is Int -> e.putInt(key, v)
            is String -> e.putString(key, v)
        }
        e.commit()
        // 履歴を残さない設定にしたら、いまの履歴も消す (設定で切ったときと同じ)。
        // 残す設定なら、切っていた間などのコピーを後から拾わない (設定で入れたときと同じ)
        if (!ClipHistoryStore.enabled(context)) ClipHistoryStore.clear(context) else ClipHistoryStore.ignoreCopiesUntilNow(context)
    }
}
