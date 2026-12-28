package app.shitate.ime

import android.content.Context
import app.shitate.ime.backup.Backup
import app.shitate.ime.clip.PhraseList
import app.shitate.ime.config.ConfigKind
import app.shitate.ime.config.UserConfig
import app.shitate.ime.conversion.AiLearningData
import app.shitate.ime.conversion.Learning
import app.shitate.ime.conversion.UserDictionary
import app.shitate.ime.keyboard.KeyboardPrefs
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * バックアップ ([Backup]) の書き出しと読み込み。中身は学習・AI 学習・ユーザー辞書・定型文・ローマ字テーブルとキーバインド設定・設定の値
 * (クリップボードの履歴と、ランチャーで起動した順は入れない)。読み込みは、いまの中身をバックアップの中身に置き換える (入っていないものは空にする)。
 */
object BackupStore {
    private const val PREFS = "app_settings"

    /**
     * いまの中身をバックアップにしたもの (呼ぶ側が保存先に書く)。読めないものがあるか、
     * 前の復元を元に戻し終えていなくて元の設定が分からなければ例外なので、保存先を開く前に呼ぶ
     */
    fun export(context: Context): ByteArray {
        if (!AppFiles.settingsKnown(context)) throw IOException("前の復元を元に戻し終えていないので、読めません")
        val files = mapOf(
            Backup.LEARNING to LearningStore.require(context).serialize(),
            Backup.AI_LEARNING to AiLearningStore.require(context)?.serialize().orEmpty(),
            Backup.USER_DICTIONARY to UserDictionaryStore.require(context).let { if (it.isEmpty) "" else it.serialize() },
            Backup.PHRASES to PhraseStore.require(context).let { if (it.size == 0) "" else it.serialize() },
            Backup.ROMAJI to UserConfig.readUser(context, ConfigKind.ROMAJI),
            Backup.KEYMAP to UserConfig.readUser(context, ConfigKind.KEYMAP),
        )
        val settings = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        return ByteArrayOutputStream().also { Backup.write(it, files, settings, BuildConfig.VERSION_NAME) }.toByteArray()
    }

    /** 読んだバックアップ (置き換える前に中身の数を見せる) */
    class Loaded(
        val contents: Backup.Contents,
        val learning: Learning,
        val dictionary: UserDictionary,
        val phrases: PhraseList,
        val aiLearning: AiLearningData?,
    ) {
        /** 戻すと、クリップボードの履歴が消えるか (履歴を残さない設定になる。設定が入っていなければ、既定の「残す」) */
        val clearsHistory: Boolean get() = contents.settings[ClipHistoryStore.KEY_ENABLED] == false

        /** 戻すと、ランチャーで起動した順が消えるか (順を使わない設定になる) */
        val clearsRecentApps: Boolean get() = contents.settings[LauncherStore.KEY_ENABLED] == false
    }

    /** バックアップを読む (まだ置き換えない)。読めなければ例外 */
    fun load(input: InputStream): Loaded {
        val c = Backup.read(input)
        return Loaded(
            c,
            c.files[Backup.LEARNING]?.let { Learning.parse(it) } ?: Learning(),
            c.files[Backup.USER_DICTIONARY]?.let { UserDictionary.parse(it).dictionary } ?: UserDictionary(),
            c.files[Backup.PHRASES]?.let { PhraseList.parse(it).phrases } ?: PhraseList(),
            // 壊れていればここで例外になり、何も置き換えない
            c.files[Backup.AI_LEARNING]?.let { AiLearningData.parse(it) },
        )
    }

    /**
     * いまの中身を、読んだバックアップの中身に置き換える ([RestoreTransaction][app.shitate.ime.backup.RestoreTransaction])。
     * 途中で失敗したら、どれも元の中身のままにして例外
     */
    fun restore(context: Context, b: Loaded) {
        val c = b.contents
        val files = linkedMapOf(
            Backup.LEARNING to if (b.learning.isEmpty) null else b.learning.serialize(),
            Backup.AI_LEARNING to b.aiLearning?.serialize(),
            Backup.USER_DICTIONARY to if (b.dictionary.isEmpty) null else b.dictionary.serialize(),
            Backup.PHRASES to if (b.phrases.size == 0) null else b.phrases.serialize(),
            Backup.ROMAJI to c.files[Backup.ROMAJI],
            Backup.KEYMAP to c.files[Backup.KEYMAP],
        )
        // 履歴を残さない設定になるなら、いまの履歴も消す (設定で切ったときと同じ)。
        // どちらの設定でも、いままでのコピーは後から拾わない (設定で切り替えたときと同じ)
        if (b.clearsHistory) files[ClipHistoryStore.FILE] = null
        // 起動した順を使わない設定になるときも、同じ
        if (b.clearsRecentApps) files[LauncherStore.FILE] = null
        val settings = KeyboardPrefs.withFaceLabels(c.settings) + (ClipHistoryStore.KEY_IGNORE_UP_TO to ClipHistoryStore.ignoreUpToNow(context))
        AppFiles.restoreTransaction(context).run(files, settings)

        // ここからは復元が成立した後: メモリの中身だけを差し替える
        LearningStore.replace(b.learning)
        AiLearningStore.replace(b.aiLearning)
        UserDictionaryStore.replace(b.dictionary)
        PhraseStore.replace(b.phrases)
        if (b.clearsHistory) ClipHistoryStore.forgetCache()
        if (b.clearsRecentApps) LauncherStore.forgetCache()
    }
}
