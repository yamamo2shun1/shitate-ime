package app.shitate.ime.keyboard

/**
 * 画面のキーボード (と候補の帯) の配色。設定の「画面のキーボードの見た目」で選ぶ ([KeyboardPrefs.theme])。
 *
 * - [STANDARD]: 端末の明るい・暗い表示に合わせて [KeyboardPalette.LIGHT] / [KeyboardPalette.DARK]
 * - [WALLPAPER]: 端末の壁紙の色 (Material You、Android 12 以降)。明るい・暗いは端末に合わせる
 * - [INK_GOLD]: アプリのアイコンの墨と黄金
 * - [LIGHT] / [DARK]: 端末の表示によらず明るい・暗い
 * - [CUSTOM]: 自分で決めた 5 色 ([CustomColors])
 */
enum class KeyboardTheme(val key: String) {
    STANDARD("standard"),
    WALLPAPER("wallpaper"),
    INK_GOLD("ink_gold"),
    LIGHT("light"),
    DARK("dark"),
    CUSTOM("custom");

    companion object {
        fun fromKey(key: String?): KeyboardTheme = entries.firstOrNull { it.key == key } ?: STANDARD
    }
}

/** カスタムの配色で自分で決める 5 色 (押したキーの色・薄い字の色・差し色の上の字の色は、ここから決める) */
data class CustomColors(val background: Int, val key: Int, val actionKey: Int, val text: Int, val accent: Int)

/** 配色の色の組と、色の計算。Android に依存しない (単体テストで確かめる) */
object KeyboardPalette {
    val LIGHT = FlickKeyboardView.Colors(
        background = 0xFFE8EAED.toInt(), key = 0xFFFFFFFF.toInt(), actionKey = 0xFFD3D6DB.toInt(),
        pressed = 0xFFBDC1C6.toInt(), text = 0xFF202124.toInt(), hint = 0xFF5F6368.toInt(),
        accent = 0xFF1A73E8.toInt(), accentText = 0xFFFFFFFF.toInt(),
    )
    val DARK = FlickKeyboardView.Colors(
        background = 0xFF202124.toInt(), key = 0xFF3C4043.toInt(), actionKey = 0xFF2D2F31.toInt(),
        pressed = 0xFF5F6368.toInt(), text = 0xFFE8EAED.toInt(), hint = 0xFF9AA0A6.toInt(),
        accent = 0xFF8AB4F8.toInt(), accentText = 0xFF202124.toInt(),
    )
    val INK_GOLD = FlickKeyboardView.Colors(
        background = 0xFF2B2827.toInt(), key = 0xFF3E3A39.toInt(), actionKey = 0xFF34302F.toInt(),
        pressed = 0xFF5A5553.toInt(), text = 0xFFEFEDEA.toInt(), hint = 0xFFA39E9A.toInt(),
        accent = 0xFFF8B62D.toInt(), accentText = 0xFF2B1E00.toInt(),
    )

    /** 5 色から、キーボードの色の組を作る */
    fun fromCustom(c: CustomColors): FlickKeyboardView.Colors = FlickKeyboardView.Colors(
        background = c.background, key = c.key, actionKey = c.actionKey,
        pressed = blend(c.key, c.text, 0.25f), text = c.text, hint = blend(c.text, c.background, 0.4f),
        accent = c.accent, accentText = contrastText(c.accent),
    )

    /** 色の組から、カスタムの 5 色を取り出す (カスタムを初めて選んだときの元にする) */
    fun toCustom(c: FlickKeyboardView.Colors): CustomColors = CustomColors(c.background, c.key, c.actionKey, c.text, c.accent)

    /** [a] から [b] へ [t] (0〜1) だけ寄せた色 (不透明) */
    fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val x = (a shr shift) and 0xFF
            val y = (b shr shift) and 0xFF
            return Math.round(x + (y - x) * t).coerceIn(0, 255)
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** 相対輝度 (0〜1) */
    fun luminance(c: Int): Double {
        fun lin(v: Int): Double {
            val s = v / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * lin((c shr 16) and 0xFF) + 0.7152 * lin((c shr 8) and 0xFF) + 0.0722 * lin(c and 0xFF)
    }

    /** [background] の上に読みやすい字の色 (暗い字か白) */
    fun contrastText(background: Int): Int = if (luminance(background) > 0.35) 0xFF202124.toInt() else 0xFFFFFFFF.toInt()

    /** 「#RRGGBB」 */
    fun toHex(c: Int): String = "#%06X".format(c and 0xFFFFFF)

    /** 「#RRGGBB」「RRGGBB」「#RGB」を読む (読めなければ null)。不透明にする */
    fun parseHex(text: String): Int? {
        var s = text.trim().removePrefix("#")
        if (s.length == 3) s = s.map { "$it$it" }.joinToString("")
        if (s.length != 6 || s.any { it.digitToIntOrNull(16) == null }) return null
        return (0xFF shl 24) or s.toInt(16)
    }
}
