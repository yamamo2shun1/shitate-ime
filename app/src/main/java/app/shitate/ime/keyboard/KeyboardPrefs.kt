package app.shitate.ime.keyboard

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import app.shitate.ime.AppFiles
import app.shitate.ime.ClipHistoryStore
import app.shitate.ime.backup.Backup
import java.nio.file.Files

/**
 * 画面のキーボードの設定 (アプリの設定 SharedPreferences に保存する): 押していないキーの字の出し方 (面ごと)、押したキーの上下左右の字の表示、キーの振動と音、
 * 変換中の ↵ の確定の範囲、最近使った記号、
 * 配色 ([KeyboardTheme]) と高さ、↵ の幅、候補の帯の字の大きさ、広い画面での置き場所 ([KeyboardSide])。
 * 変えるもの (set…・update…) は、前の復元を元に戻し終えていなければ例外で、何も変えない ([AppFiles.editSettings])。
 */
object KeyboardPrefs {
    private const val PREFS = "app_settings"
    private const val KEY_ALL_LABELS = "keyboard_all_labels"
    private const val KEY_ALL_LABELS_ALPHA = "keyboard_all_labels_alpha"
    private const val KEY_ALL_LABELS_NUMBER = "keyboard_all_labels_number"
    private const val KEY_SYMBOL_LABELS = "keyboard_symbol_labels"
    private const val KEY_SYMBOL_LABELS_ALPHA = "keyboard_symbol_labels_alpha"
    private const val KEY_SYMBOL_LABELS_NUMBER = "keyboard_symbol_labels_number"
    private const val KEY_PREVIEW = "keyboard_preview"
    private const val KEY_VIBRATE = "keyboard_vibrate"
    private const val KEY_RECENT = "keyboard_recent_symbols"
    private const val KEY_THEME = "keyboard_theme"
    private const val KEY_CUSTOM = "keyboard_custom_colors"
    private const val KEY_HEIGHT = "keyboard_height_percent"
    private const val KEY_ENTER_WIDTH = "keyboard_enter_width_percent"
    private const val KEY_SOUND = "keyboard_sound"
    private const val KEY_ENTER_SEGMENT = "keyboard_enter_segment"
    private const val KEY_BAR_TEXT = "bar_text_percent"
    private const val KEY_SIDE = "keyboard_side"

    /** キーボードの高さ (標準の高さに対する %) の範囲と刻み */
    const val HEIGHT_MIN = 80
    const val HEIGHT_MAX = 130
    const val HEIGHT_STEP = 5
    const val HEIGHT_DEFAULT = 100

    /** ↵ の幅 (標準の幅に対する %) の範囲と刻み。広げた分だけ左隣のキーが狭くなるので、そのキーを押せる幅が残るところまで */
    const val ENTER_WIDTH_MIN = 100
    const val ENTER_WIDTH_MAX = 150
    const val ENTER_WIDTH_STEP = 5
    const val ENTER_WIDTH_DEFAULT = 100

    /** 候補の帯の字の大きさ (標準の大きさに対する %) の範囲と刻み */
    const val BAR_TEXT_MIN = 80
    const val BAR_TEXT_MAX = 150
    const val BAR_TEXT_STEP = 10
    const val BAR_TEXT_DEFAULT = 100

    /** 最近使った記号を覚える数 */
    const val MAX_RECENT = 32

    /** 保存するときの区切り (記号・絵文字に出てこない字) */
    private const val SEP = '\u0001'

    /** 上下左右の字を出すかの設定の名前 (面 → 名前)。かなの面の名前は、全部の面で 1 つの設定だった版のもの */
    private val LABEL_KEYS = linkedMapOf(
        KeyboardLayout.KANA to KEY_ALL_LABELS,
        KeyboardLayout.ALPHA to KEY_ALL_LABELS_ALPHA,
        KeyboardLayout.NUMBER to KEY_ALL_LABELS_NUMBER,
    )

    /** 面ごとの、上下左右の字を記号と数字だけにするかの設定の名前 (この選び方が無かった版のデータには無い。無ければオフ) */
    private val SYMBOL_LABEL_KEYS = mapOf(
        KeyboardLayout.KANA to KEY_SYMBOL_LABELS,
        KeyboardLayout.ALPHA to KEY_SYMBOL_LABELS_ALPHA,
        KeyboardLayout.NUMBER to KEY_SYMBOL_LABELS_NUMBER,
    )

    /**
     * [face] の面 ([KeyboardLayout.KANA] など) で、押していないキーに添える上下左右の字。
     * 「すべて」は [LABEL_KEYS]、「記号と数字だけ」は [SYMBOL_LABEL_KEYS] の値で持つ (どちらもオフなら出さない。両方オンなら「すべて」)。
     * 数字の面が「記号と数字だけ」になっていたら、選べないので「すべて」とみなす ([KeyLabels.options])。
     * 英字・数字の面の値がまだ無ければ ([initFaceLabels] の前)、かなの面と同じ
     */
    fun keyLabels(context: Context, face: String): KeyLabels {
        val p = prefs(context)
        return when {
            p.getBoolean(LABEL_KEYS.getValue(face), p.getBoolean(KEY_ALL_LABELS, false)) -> KeyLabels.ALL
            p.getBoolean(SYMBOL_LABEL_KEYS.getValue(face), false) -> KeyLabels.SYMBOLS
            else -> KeyLabels.NONE
        }.let { if (it in KeyLabels.options(face)) it else KeyLabels.ALL }
    }

    /** ほかの面の値も一緒に書く (値の無い面が、かなの面の切り替えにつられて変わらないように) */
    fun setKeyLabels(context: Context, face: String, labels: KeyLabels) {
        val e = AppFiles.editSettings(context)
        for (f in LABEL_KEYS.keys) {
            val v = if (f == face) labels else keyLabels(context, f)
            e.putBoolean(LABEL_KEYS.getValue(f), v == KeyLabels.ALL)
            e.putBoolean(SYMBOL_LABEL_KEYS.getValue(f), v == KeyLabels.SYMBOLS)
        }
        e.apply()
    }

    /**
     * 起動したとき、英字・数字の面の値が無ければ決めて書く。新しく入れた人は、出す。
     * 面ごとに選べなかった版から更新した人・その版のデータを引き継いだ人は、見た目が変わらないように、そのときの値にする。
     * 新しく入れた人とみなすのは、設定もファイルも無く、入れてから更新されていない ([updated] が false) ときだけ。
     * 復元を元に戻し終えていなければ、書かずに次の起動でやり直す
     */
    fun initFaceLabels(context: Context, updated: () -> Boolean) {
        val settings = prefs(context).all
        if (LABEL_KEYS.values.all { it == KEY_ALL_LABELS || it in settings } || AppFiles.pending(context)) return
        val fresh = settings.isEmpty() && !updated() &&
            (Backup.FILES + ClipHistoryStore.FILE).all { Files.notExists(AppFiles.readable(context, it).toPath()) }
        val e = AppFiles.editSettings(context)
        for ((key, on) in missingFaceLabels(settings)) e.putBoolean(key, fresh || on)
        e.apply()
    }

    /** バックアップの設定の値 [settings] に、英字・数字の面の値が無ければ足す (面ごとに選べなかった版のもの。そのときの値にする) */
    fun withFaceLabels(settings: Map<String, Any>): Map<String, Any> = settings + missingFaceLabels(settings)

    /** [settings] に無い英字・数字の面の値を、かなの面の値 (無ければオフ) にしたもの */
    private fun missingFaceLabels(settings: Map<String, *>): Map<String, Boolean> =
        LABEL_KEYS.values.filter { it != KEY_ALL_LABELS && it !in settings }
            .associateWith { settings[KEY_ALL_LABELS] as? Boolean ?: false }

    fun preview(context: Context): Boolean = prefs(context).getBoolean(KEY_PREVIEW, true)

    fun setPreview(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_PREVIEW, on).apply()
    }

    fun vibrate(context: Context): Boolean = prefs(context).getBoolean(KEY_VIBRATE, true)

    fun setVibrate(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_VIBRATE, on).apply()
    }

    /** キーを押したときに音を鳴らすか (既定は鳴らさない) */
    fun sound(context: Context): Boolean = prefs(context).getBoolean(KEY_SOUND, false)

    fun setSound(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_SOUND, on).apply()
    }

    /** 変換中の ↵ で、選んでいる文節までだけを確定するか (既定は全体を確定する)。もう一方の確定は ↵ の上フリック */
    fun enterCommitsSegment(context: Context): Boolean = prefs(context).getBoolean(KEY_ENTER_SEGMENT, false)

    fun setEnterCommitsSegment(context: Context, on: Boolean) {
        AppFiles.editSettings(context).putBoolean(KEY_ENTER_SEGMENT, on).apply()
    }

    /** 候補の帯の字の大きさ (標準の大きさに対する %。[BAR_TEXT_MIN]〜[BAR_TEXT_MAX])。外付けキーボードのときの帯にも効く */
    fun barTextPercent(context: Context): Int =
        prefs(context).getInt(KEY_BAR_TEXT, BAR_TEXT_DEFAULT).coerceIn(BAR_TEXT_MIN, BAR_TEXT_MAX)

    fun setBarTextPercent(context: Context, percent: Int) {
        AppFiles.editSettings(context).putInt(KEY_BAR_TEXT, percent.coerceIn(BAR_TEXT_MIN, BAR_TEXT_MAX)).apply()
    }

    /** 広い画面で画面のキーボードを寄せる側 (既定は右) */
    fun side(context: Context): KeyboardSide = KeyboardSide.fromKey(prefs(context).getString(KEY_SIDE, null))

    fun setSide(context: Context, side: KeyboardSide) {
        AppFiles.editSettings(context).putString(KEY_SIDE, side.key).apply()
    }

    /** 最近使った記号 (まだ無ければ [initial]) */
    fun recent(context: Context, initial: List<String>): List<String> {
        val s = prefs(context).getString(KEY_RECENT, null) ?: return initial
        return s.split(SEP).filter { it.isNotEmpty() }
    }

    /** [text] を最近使った記号の先頭に足す (前の復元を元に戻し終えていなければ、足さない) */
    fun addRecent(context: Context, text: String, initial: List<String>) {
        if (AppFiles.pending(context)) return
        val list = pushRecent(recent(context, initial), text)
        AppFiles.editSettings(context).putString(KEY_RECENT, list.joinToString(SEP.toString())).apply()
    }

    /** [list] の先頭に [text] を移し、[MAX_RECENT] 個までにする */
    fun pushRecent(list: List<String>, text: String): List<String> =
        (listOf(text) + list.filter { it != text }).take(MAX_RECENT)

    fun theme(context: Context): KeyboardTheme = KeyboardTheme.fromKey(prefs(context).getString(KEY_THEME, null))

    /** 配色を選ぶ。カスタムを初めて選んだときは、いまの配色の色から始める */
    fun setTheme(context: Context, theme: KeyboardTheme, night: () -> Boolean = { systemNight() }) {
        AppFiles.requireWritable(context)
        if (theme == KeyboardTheme.CUSTOM && custom(context) == null) updateCustom(context, night) { it }
        AppFiles.editSettings(context).putString(KEY_THEME, theme.key).apply()
    }

    /** カスタムの 5 色 (まだ決めていなければ null) */
    fun custom(context: Context): CustomColors? {
        val f = prefs(context).getString(KEY_CUSTOM, null)?.split(',')?.mapNotNull { KeyboardPalette.parseHex(it) } ?: return null
        return if (f.size == 5) CustomColors(f[0], f[1], f[2], f[3], f[4]) else null
    }

    /**
     * カスタムの 5 色 (まだ決めていなければ、いまの配色の色) を [change] で変えて保存する。
     * 画面が持っている値ではなく、元に戻した後の値を変える (選んでいない色まで、復元の途中の値で書き換えないように)
     */
    fun updateCustom(context: Context, night: () -> Boolean = { systemNight() }, change: (CustomColors) -> CustomColors) {
        AppFiles.requireWritable(context)
        val c = change(custom(context) ?: KeyboardPalette.toCustom(colors(context, night())))
        val s = listOf(c.background, c.key, c.actionKey, c.text, c.accent).joinToString(",") { KeyboardPalette.toHex(it) }
        AppFiles.editSettings(context).putString(KEY_CUSTOM, s).apply()
    }

    /** キーボードの高さ (標準の高さに対する %。[HEIGHT_MIN]〜[HEIGHT_MAX]) */
    fun heightPercent(context: Context): Int =
        prefs(context).getInt(KEY_HEIGHT, HEIGHT_DEFAULT).coerceIn(HEIGHT_MIN, HEIGHT_MAX)

    fun setHeightPercent(context: Context, percent: Int) {
        AppFiles.editSettings(context).putInt(KEY_HEIGHT, percent.coerceIn(HEIGHT_MIN, HEIGHT_MAX)).apply()
    }

    /** ↵ の幅 (標準の幅に対する %。[ENTER_WIDTH_MIN]〜[ENTER_WIDTH_MAX])。広げた分だけ左隣のキーを狭くする */
    fun enterWidthPercent(context: Context): Int =
        prefs(context).getInt(KEY_ENTER_WIDTH, ENTER_WIDTH_DEFAULT).coerceIn(ENTER_WIDTH_MIN, ENTER_WIDTH_MAX)

    fun setEnterWidthPercent(context: Context, percent: Int) {
        AppFiles.editSettings(context).putInt(KEY_ENTER_WIDTH, percent.coerceIn(ENTER_WIDTH_MIN, ENTER_WIDTH_MAX)).apply()
    }

    /** 端末がいま暗い表示か (アプリの画面のテーマではなく、端末の設定) */
    fun systemNight(): Boolean =
        (Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** 選んでいる配色の色の組 ([night] は端末が暗い表示か) */
    fun colors(context: Context, night: Boolean = systemNight()): FlickKeyboardView.Colors = colorsFor(context, theme(context), night)

    /** [theme] の色の組 ([night] は端末が暗い表示か) */
    fun colorsFor(context: Context, theme: KeyboardTheme, night: Boolean): FlickKeyboardView.Colors = when (theme) {
        KeyboardTheme.STANDARD -> if (night) KeyboardPalette.DARK else KeyboardPalette.LIGHT
        KeyboardTheme.WALLPAPER ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) wallpaperColors(context, night)
            else if (night) KeyboardPalette.DARK else KeyboardPalette.LIGHT
        KeyboardTheme.INK_GOLD -> KeyboardPalette.INK_GOLD
        KeyboardTheme.LIGHT -> KeyboardPalette.LIGHT
        KeyboardTheme.DARK -> KeyboardPalette.DARK
        KeyboardTheme.CUSTOM -> custom(context)?.let { KeyboardPalette.fromCustom(it) } ?: KeyboardPalette.LIGHT
    }

    /** 画面のキーボードの見た目を変える設定をまとめた文字列 (変わったら IME が画面のキーボードを作り直す) */
    fun appearanceKey(context: Context, night: Boolean = systemNight()): String {
        val c = colors(context, night)
        return listOf(c.background, c.key, c.actionKey, c.pressed, c.text, c.hint, c.accent, c.accentText, heightPercent(context), enterWidthPercent(context), side(context).key)
            .joinToString(",")
    }

    /** 候補の帯の見た目を変える設定をまとめた文字列 (変わったら IME が候補の帯を作り直す) */
    fun barAppearanceKey(context: Context, night: Boolean = systemNight()): String {
        val c = colors(context, night)
        return listOf(c.background, c.key, c.actionKey, c.pressed, c.text, c.hint, c.accent, c.accentText, barTextPercent(context))
            .joinToString(",")
    }

    /** 端末の壁紙の色 (Material You) から作る色の組 */
    @android.annotation.TargetApi(Build.VERSION_CODES.S)
    private fun wallpaperColors(context: Context, night: Boolean): FlickKeyboardView.Colors {
        fun c(id: Int) = context.getColor(id)
        return if (night) {
            FlickKeyboardView.Colors(
                background = c(android.R.color.system_neutral1_900), key = c(android.R.color.system_neutral2_700),
                actionKey = c(android.R.color.system_neutral2_800), pressed = c(android.R.color.system_neutral2_500),
                text = c(android.R.color.system_neutral1_50), hint = c(android.R.color.system_neutral2_300),
                accent = c(android.R.color.system_accent1_200), accentText = c(android.R.color.system_accent1_800),
            )
        } else {
            FlickKeyboardView.Colors(
                background = c(android.R.color.system_neutral2_100), key = c(android.R.color.system_neutral1_10),
                actionKey = c(android.R.color.system_accent2_100), pressed = c(android.R.color.system_neutral2_300),
                text = c(android.R.color.system_neutral1_900), hint = c(android.R.color.system_neutral2_600),
                accent = c(android.R.color.system_accent1_600), accentText = c(android.R.color.system_accent1_0),
            )
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
