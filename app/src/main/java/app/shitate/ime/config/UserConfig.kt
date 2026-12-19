package app.shitate.ime.config

import android.content.Context
import app.shitate.ime.keybind.KeyMap
import app.shitate.ime.romaji.RomajiTable
import java.io.File

/**
 * ユーザーの設定ファイル (ローマ字テーブル・キーバインド設定) の読み書き。
 *
 * 既定の表は assets にあり、ユーザーの表はアプリの内部領域 (filesDir) に置く。
 * IME はユーザーの表の項目で既定の表を上書きして使う。ユーザーの表が空なら既定の表だけを使う。
 */
enum class ConfigKind(val defaultAsset: String, val userFile: String) {
    ROMAJI("romaji_default.tsv", "romaji_user.tsv"),
    KEYMAP("keymap_default.tsv", "keymap_user.tsv");

    /** 書かれた中身を読んだときの、項目の数と読めない行 (Android に依存しないので単体テストできる) */
    fun check(text: String): Check = when (this) {
        ROMAJI -> RomajiTable.parse(text).let { Check(it.size, it.errors) }
        KEYMAP -> KeyMap.parse(text).let { Check(it.size, it.errors) }
    }

    data class Check(val entries: Int, val errors: List<String>)
}

object UserConfig {

    fun userFile(context: Context, kind: ConfigKind): File = File(context.filesDir, kind.userFile)

    fun readDefault(context: Context, kind: ConfigKind): String =
        context.assets.open(kind.defaultAsset).bufferedReader().use { it.readText() }

    /** ユーザーの表 (無ければ空) */
    fun readUser(context: Context, kind: ConfigKind): String =
        userFile(context, kind).takeIf { it.exists() }?.readText() ?: ""

    /**
     * ユーザーの表を保存する。空 (空白だけ) ならファイルを消して既定の表に戻す。
     * 書きかけのファイルを IME が読まないよう、別名で書いてから置き換える。
     */
    fun saveUser(context: Context, kind: ConfigKind, text: String) {
        val file = userFile(context, kind)
        if (text.isBlank()) {
            file.delete()
            return
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw java.io.IOException("${file.name} を保存できませんでした")
        }
    }

    /**
     * ユーザーの表が変わったかを見分けるための印 (ファイルの有無・更新時刻・大きさ)。
     * IME は入力欄が始まるたびにこれを比べ、変わっていれば読み直す。
     */
    fun stamp(context: Context): String = ConfigKind.entries.joinToString("|") { kind ->
        val f = userFile(context, kind)
        if (f.exists()) "${f.lastModified()}:${f.length()}" else "-"
    }
}
