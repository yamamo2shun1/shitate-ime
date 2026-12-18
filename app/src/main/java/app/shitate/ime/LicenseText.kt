package app.shitate.ime

/**
 * ライセンスの一覧 (assets/licenses/) を画面に出すために、塊 ([Block]) に分ける。
 *
 * 一覧で使う markdown の記法だけを扱う: 見出し (# / ## / ###)、箇条書き (- )、コードブロック (```)、段落。
 * 記号は表示しない (見出しは太字、箇条書きは「・」、コードブロックは等幅で出す)。
 * Android に頼らない形にして、単体テストで確かめられるようにしている。
 */
object LicenseText {

    enum class Style { TITLE, HEADING, SUBHEADING, BODY, CODE }

    data class Block(val style: Style, val text: String)

    /** markdown を塊に分ける。段落の中の改行はそのまま残す (URL を 1 行に置いているため) */
    fun parseMarkdown(markdown: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = mutableListOf<String>()
        val code = mutableListOf<String>()
        var inCode = false

        fun flushParagraph() {
            if (paragraph.isNotEmpty()) blocks += Block(Style.BODY, paragraph.joinToString("\n"))
            paragraph.clear()
        }

        for (raw in markdown.replace("\r\n", "\n").split('\n')) {
            if (raw.trim().startsWith("```")) {
                if (inCode) {
                    blocks += Block(Style.CODE, code.joinToString("\n").trimEnd('\n'))
                    code.clear()
                } else {
                    flushParagraph()
                }
                inCode = !inCode
                continue
            }
            if (inCode) {
                code += raw
                continue
            }
            val line = raw.trimEnd()
            when {
                line.isBlank() -> flushParagraph()
                HEADINGS.any { line.startsWith(it.first) } -> {
                    // 見出しより前の段落を先に出す
                    flushParagraph()
                    val (mark, style) = HEADINGS.first { line.startsWith(it.first) }
                    blocks += Block(style, line.substring(mark.length).trim())
                }
                line.startsWith("- ") -> paragraph += "・" + line.substring(2)
                else -> paragraph += line
            }
        }
        flushParagraph()
        if (inCode && code.isNotEmpty()) blocks += Block(Style.CODE, code.joinToString("\n").trimEnd('\n'))
        return blocks
    }

    /** URL の位置 (開始, 終わりの次)。かっこや句読点・空白で終わる */
    fun urlRanges(text: String): List<Pair<Int, Int>> =
        URL.findAll(text).map { m ->
            val trimmed = m.value.trimEnd('.', ',', ';', ':')
            m.range.first to m.range.first + trimmed.length
        }.toList()

    /** 長い記号から順に見る (### を # と取り違えないように) */
    private val HEADINGS = listOf("### " to Style.SUBHEADING, "## " to Style.HEADING, "# " to Style.TITLE)

    private val URL = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'*+,;=%]+""")
}
