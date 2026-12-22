package app.shitate.ime.backup

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * バックアップの復元で、[filesDir] のファイルと設定 ([settings]) を「全部置き換えるか、まったく変えないか」にする
 * (Android に依存しないので単体テストできる)。
 *
 * 作業フォルダー ([DIR]) に新しい中身 (new/) といまの中身の控え (old/) をそろえてから、「元に戻す」印 ([MARKER]) を書き、
 * ファイルと設定を置き換え、最後に印を消す。**印が消えたときに復元が成立する。**
 * 読めなくて控えを取れないファイルは、印を書いた後に、元のファイルそのものを old/ へ移す。
 * 印がある間は、理由によらず元に戻す対象とする: 途中で失敗したらその場で、プロセスが終わったら次の起動 ([start]) で控えから戻す。
 *
 * 元に戻せない間 ([pending]) は、読むときは控えを読み ([readable])、書くのは断る ([writable])。どちらも、先に元に戻すのをやり直す。
 * 控えや元のファイルがあるか確かめられないときは、戻し終えたとみなさない (唯一の元のファイルを片付けてしまわないように)。
 * 設定も、次の起動でもう一度元の値を書くので、この間は変えない (呼ぶ側が [requireRecovered] で確かめる)。
 * メインスレッドだけで使う。
 */
class RestoreTransaction(
    private val filesDir: File,
    private val settings: Settings,
    private val ops: FileOps = FileOps(),
) {
    /** 復元で置き換える設定 */
    interface Settings {
        /** いまの値 (対象のキーのうち、値のあるものだけ) */
        fun current(): Map<String, Any>

        /**
         * 対象のキーを [values] だけにして (無いキーは未設定にして) 保存する。保存を確かめられたら true。
         * false でも、メモリは [values] になっていて、ディスクにも書けていることがある (SharedPreferences の commit と同じ)
         */
        fun write(values: Map<String, Any>): Boolean

        /** いまのメモリの値を保存し直す。保存を確かめられたら true */
        fun flush(): Boolean
    }

    /** ディスクを変える操作 (単体テストで失敗や停止を差し込めるように分ける)。できなければ例外 */
    open class FileOps {
        /** 書いてディスクに確定させる */
        open fun write(file: File, text: ByteArray) {
            FileOutputStream(file).use {
                it.write(text)
                it.fd.sync()
            }
        }

        /** 名前を変える (あれば置き換える) */
        open fun move(from: File, to: File) = replaceFile(from, to)

        open fun delete(file: File) = Files.delete(file.toPath())

        open fun read(file: File): ByteArray = file.readBytes()

        /** あるか。「無い」は無いと確かめられたときだけで、確かめられなければ例外 ([File.exists] は、どちらも false) */
        open fun exists(file: File): Boolean = when {
            Files.exists(file.toPath()) -> true
            Files.notExists(file.toPath()) -> false
            else -> throw IOException("${file.name} があるか確かめられません")
        }

        /** 消す (無ければ何もしない)。消せたか、無いと確かめられたとき以外は例外 */
        fun deleteIfPresent(file: File) {
            if (exists(file)) delete(file)
        }

        /** フォルダーの中の名前の変更・削除をディスクに確定させる */
        open fun syncDir(dir: File) {
            // Windows (単体テスト) ではフォルダーを開けない
            if (File.separatorChar == '\\') return
            FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
        }
    }

    /** 印の中身: 元のファイルがあったか (名前 → あったか) と、元の設定の値 */
    private class Undo(val files: Map<String, Boolean>, val settings: Map<String, Any>)

    private val work = File(filesDir, DIR)
    private val newDir = File(work, "new")
    private val oldDir = File(work, "old")
    private val marker = File(work, MARKER)

    private var undo: Undo? = null

    /** 元の設定をメモリに入れたか (やり直しでは保存だけをする) */
    private var settingsPut = false

    /** 元に戻す処理が残っているか */
    var pending = false
        private set

    /** 印を読めず、元の設定をまだメモリに戻せていないか (いまの設定は、復元の途中の新しい値かもしれない) */
    val settingsUnknown get() = pending && !settingsPut

    /** 起動したとき: 前の復元が途中で終わっていれば元に戻し、片付けの残りだけなら消す */
    fun start() {
        if (markerGone()) {
            if (work.exists()) work.deleteRecursively()
            return
        }
        pending = true
        recover()
    }

    /**
     * [files] (名前 → 新しい中身。null なら消す) と設定 [values] に置き換える。
     * できなければ例外。そのときは、元の中身に戻っているか、[pending] になっている (読むと元の中身が出る)
     */
    fun run(files: Map<String, String?>, values: Map<String, Any>) {
        requireRecovered()
        undo = null
        settingsPut = false
        try {
            val unreadable = prepare(files)
            // 読めなくて控えを取れなかったものは、元のファイルそのものを控えの場所へ移す (名前の変更だけなので、読めなくてもできる)。
            // 移したことを確定させてから、新しい中身を置く
            for (name in unreadable) ops.move(target(name), File(oldDir, name))
            if (unreadable.isNotEmpty()) {
                ops.syncDir(oldDir)
                ops.syncDir(filesDir)
            }
            for ((name, text) in files) {
                if (text != null) ops.move(File(newDir, name), target(name)) else ops.deleteIfPresent(target(name))
            }
            ops.syncDir(filesDir)
            if (!settings.write(values)) throw IOException("設定を保存できませんでした")
            deleteMarker()
        } catch (t: Throwable) {
            if (markerGone()) {
                // 印を書く前の失敗: まだ何も変えていない
                work.deleteRecursively()
            } else {
                pending = true
                recover()
            }
            throw t
        }
        cleanUp()
    }

    /** 元に戻す処理が残っていればやり直す。残っていなければ true */
    fun recover(): Boolean {
        if (!pending) return true
        try {
            val u = undo ?: parseUndo(marker.readText()).also { undo = it }
            var saved = if (settingsPut) settings.flush() else settings.write(u.settings).also { settingsPut = true }
            for ((name, existed) in u.files) {
                val old = File(oldDir, name)
                if (!existed) ops.deleteIfPresent(target(name))
                else if (ops.exists(old)) ops.move(old, target(name))
                // 控えが無ければ、もう戻してあるか、まだ移していない。どちらでも元の場所にあるはず
                else if (!ops.exists(target(name))) throw IOException("$name の元のファイルが見つかりません")
            }
            ops.syncDir(filesDir)
            // 新しいファイルを除いて空きができたかもしれないので、もう一度だけ試す
            if (!saved) saved = settings.flush()
            if (!saved) return false
            deleteMarker()
        } catch (e: Exception) {
            return false
        }
        pending = false
        cleanUp()
        return true
    }

    /** 元に戻す処理が残っていればやり直し、それでも残れば例外 */
    fun requireRecovered() {
        if (!recover()) throw IOException("前の復元を元に戻し終えていません。もう一度試してください")
    }

    /**
     * [name] を読むファイル (無いこともある)。元に戻せていなければ、元の中身のあるところ。
     * 印を読めないか、控えがあるか確かめられず、置いてあるのが元の中身か新しい中身か分からなければ例外
     */
    fun readable(name: String): File {
        if (recover()) return target(name)
        val old = File(oldDir, name)
        if (ops.exists(old)) return old
        val u = undo ?: throw IOException("前の復元を元に戻し終えていないので、読めません")
        return when (u.files[name]) {
            null -> target(name)
            false -> old
            true -> target(name).also { if (!ops.exists(it)) throw IOException("$name の元のファイルが見つかりません") }
        }
    }

    /** [name] を書く・消すファイル。元に戻せていなければ例外 */
    fun writable(name: String): File {
        requireRecovered()
        return target(name)
    }

    private fun target(name: String) = File(filesDir, name)

    /** 印が無いと確かめられたか (確かめられないときは、あるものとして扱う) */
    private fun markerGone() = Files.notExists(marker.toPath())

    private fun deleteMarker() {
        try {
            ops.delete(marker)
        } catch (e: IOException) {
            if (!markerGone()) throw e
        }
    }

    /**
     * 新しい中身と控えをそろえ、印を書く (元のファイルと設定にはまだ触らない)。
     * 返すのは、元のファイルを読めず、控えを取れなかったもの
     */
    private fun prepare(files: Map<String, String?>): List<String> {
        if (work.exists() && !work.deleteRecursively()) throw IOException("前の復元の作業フォルダーを消せません")
        for (d in listOf(newDir, oldDir)) if (!d.mkdirs()) throw IOException("復元の作業フォルダーを作れません")
        for ((name, text) in files) if (text != null) ops.write(File(newDir, name), text.toByteArray(Charsets.UTF_8))
        val existed = files.keys.associateWith { ops.exists(target(it)) }
        val unreadable = ArrayList<String>()
        for ((name, e) in existed) if (e) {
            val text = try {
                ops.read(target(name))
            } catch (x: IOException) {
                if (!target(name).isFile) throw x
                unreadable.add(name)
                continue
            }
            ops.write(File(oldDir, name), text)
        }
        val u = Undo(existed, settings.current())
        val tmp = File(work, "$MARKER.tmp")
        ops.write(tmp, serializeUndo(u).toByteArray(Charsets.UTF_8))
        ops.syncDir(newDir)
        ops.syncDir(oldDir)
        ops.move(tmp, marker)
        undo = u
        ops.syncDir(work)
        ops.syncDir(filesDir)
        return unreadable
    }

    /**
     * 印を消した後の片付け。ここで失敗しても結果は変わらない。
     * 印を消したことを確定できなければ、電源が落ちたときに印が戻るかもしれないので、控えを残す (次の [start] か [run] で消す)
     */
    private fun cleanUp() {
        undo = null
        try {
            ops.syncDir(work)
        } catch (e: Exception) {
            return
        }
        work.deleteRecursively()
    }

    private fun serializeUndo(u: Undo): String = buildString {
        for ((name, existed) in u.files) append("file\t").append(name).append('\t').append(existed).append('\n')
        for ((key, v) in u.settings) {
            val (type, text) = when (v) {
                is Boolean -> "bool" to v.toString()
                is Int -> "int" to v.toString()
                is Long -> "long" to v.toString()
                is String -> "string" to Backup.escape(v)
                else -> throw IOException("控えを取れない設定があります: $key")
            }
            append("set\t").append(key).append('\t').append(type).append('\t').append(text).append('\n')
        }
        append(END).append('\n')
    }

    private fun parseUndo(text: String): Undo {
        val lines = text.removeSuffix("\n").split('\n')
        if (lines.last() != END) throw IOException("復元の印を読めません")
        val files = LinkedHashMap<String, Boolean>()
        val values = LinkedHashMap<String, Any>()
        for (line in lines.dropLast(1)) {
            val f = line.split('\t', limit = 4)
            if (f[0] == "file" && f.size == 3) {
                files[f[1]] = f[2].toBooleanStrict()
            } else if (f[0] == "set" && f.size == 4) {
                values[f[1]] = when (f[2]) {
                    "bool" -> f[3].toBooleanStrict()
                    "int" -> f[3].toInt()
                    "long" -> f[3].toLong()
                    "string" -> Backup.unescape(f[3])
                    else -> throw IOException("復元の印を読めません")
                }
            } else {
                throw IOException("復元の印を読めません")
            }
        }
        return Undo(files, values)
    }

    companion object {
        const val DIR = "restore"
        const val MARKER = "undo.tsv"
        private const val END = "end"

        /** [from] の名前を [to] に変える ([to] があれば置き換える)。できなければ例外で、[to] は元のまま */
        fun replaceFile(from: File, to: File) {
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }
}
