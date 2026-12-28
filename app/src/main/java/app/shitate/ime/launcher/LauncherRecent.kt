package app.shitate.ime.launcher

/**
 * ランチャーで起動したアプリの順 (新しい順の [LauncherApp.id])。Android に依存しない。
 * ファイルは 1 行に 1 つ。打った文字・時刻・どのアプリから開いたかは残さない
 */
object LauncherRecent {
    /** 覚える数 */
    const val MAX = 20

    /** [id] を起動した後の順。[installed] に無いもの (消したアプリ) は除く */
    fun add(recent: List<String>, id: String, installed: Set<String>): List<String> =
        (listOf(id) + recent.filter { it != id && it in installed }).take(MAX)

    /** 最近起動したものを前に、残りを [apps] の順のまま後ろに並べる */
    fun order(apps: List<LauncherApp>, recent: List<String>): List<LauncherApp> {
        val byId = apps.associateBy { it.id }
        val front = recent.distinct().mapNotNull { byId[it] }
        val ids = front.mapTo(HashSet()) { it.id }
        return front + apps.filter { it.id !in ids }
    }

    fun serialize(recent: List<String>): String = recent.joinToString("") { "$it\n" }

    /** 部品名 (パッケージ/クラス) でない行は読み飛ばす */
    fun parse(text: String): List<String> =
        text.lineSequence().map { it.trim() }.filter { it.indexOf('/') in 1 until it.length - 1 }.distinct().take(MAX).toList()
}
