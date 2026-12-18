package app.shitate.ime

import android.graphics.Typeface
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import app.shitate.ime.keybind.ImeState
import app.shitate.ime.keybind.KeyAction
import app.shitate.ime.keybind.KeyMap
import app.shitate.ime.keybind.KeyStroke
import app.shitate.ime.romaji.RomajiComposer
import app.shitate.ime.romaji.RomajiTable
import java.io.File

/**
 * Shitate IME の本体 (最初の試作)。
 *
 * - 物理キーボードのキーを [onKeyDown] で受け、キー設定 ([KeyMap]) とローマ字表 ([RomajiTable]) で処理する
 * - 変換前の文字列は入力欄に下線つきで出し (setComposingText)、Enter などで確定する
 * - 変換エンジンはまだつないでいない (Space の「変換」は、かなのまま確定する)
 *
 * ローマ字表とキー設定は assets の既定のもの (romaji_default.tsv / keymap_default.tsv) に、
 * アプリの内部領域 (filesDir) に romaji_user.tsv / keymap_user.tsv があればその項目を上書きで足す。
 */
class ShitateInputMethodService : InputMethodService() {

    private enum class Mode { KANA, DIRECT }

    private lateinit var keyMap: KeyMap
    private lateinit var composer: RomajiComposer
    private var mode = Mode.KANA

    /** パスワード・数字の欄など、IME で手を加えずにキーをそのまま渡す欄か */
    private var passthrough = false

    /** onKeyDown で受け取ったキー。対になる onKeyUp もアプリに渡さない */
    private val consumedKeys = HashSet<Int>()

    private var modeLabel: TextView? = null
    private var preview: TextView? = null
    private var inputViewModeButton: Button? = null

    override fun onCreate() {
        super.onCreate()
        val table = loadTable("romaji_default.tsv", "romaji_user.tsv", RomajiTable::parse) { a, b -> a.overriddenBy(b) }
        keyMap = loadTable("keymap_default.tsv", "keymap_user.tsv", KeyMap::parse) { a, b -> a.overriddenBy(b) }
        if (keyMap.errors.isNotEmpty()) Log.w(TAG, "キー設定の読めない行: ${keyMap.errors}")
        composer = RomajiComposer(table)
        Log.i(TAG, "ローマ字表 ${table.size} 項目、キー設定 ${keyMap.size} 項目")
    }

    private fun <T> loadTable(asset: String, userFile: String, parse: (String) -> T, merge: (T, T) -> T): T {
        val base = parse(assets.open(asset).bufferedReader().use { it.readText() })
        val user = File(filesDir, userFile)
        return if (user.exists()) merge(base, parse(user.readText())) else base
    }

    // ---- 入力欄の開始と終了 ----

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        composer.clear()
        consumedKeys.clear()
        passthrough = isPassthrough(attribute)
        // 物理キーボードのときは入力の画面 (ソフトキーボード) が出ないので、候補の帯でモードと変換前の文字列を見せる
        setCandidatesViewShown(!passthrough)
        updateViews()
    }

    override fun onFinishInput() {
        // 欄を離れたら、変換前の文字列は見えているまま確定扱いにする
        if (!composer.isEmpty) currentInputConnection?.finishComposingText()
        composer.clear()
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // 入力中にカーソルが変換前の文字列の外へ動いた (画面をタップしたなど): 見えているまま確定扱いにする
        if (!composer.isEmpty && (candidatesStart < 0 || newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            composer.clear()
            currentInputConnection?.finishComposingText()
            updateViews()
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    private fun isPassthrough(info: EditorInfo): Boolean {
        val type = info.inputType
        if (type == InputType.TYPE_NULL) return true   // 端末アプリなど、キーをそのまま受けたい欄
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> true
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            else -> false
        }
    }

    // ---- 物理キー ----

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (passthrough || currentInputConnection == null || KeyEvent.isModifierKey(keyCode)) {
            return super.onKeyDown(keyCode, event)
        }
        val state = currentState()
        val action = keyMap.lookup(state, KeyStroke.from(event))
        if (action != null) {
            perform(action)
            consumedKeys.add(keyCode)
            return true
        }
        if (mode == Mode.KANA && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed) {
            // キーボードの配列 (US / JIS) に合わせた文字。Shift も含めて KeyCharacterMap に任せる
            val ch = event.getUnicodeChar(event.metaState)
            if (ch in 0x21..0x7e) {
                composer.input(ch.toChar())
                updateComposing()
                consumedKeys.add(keyCode)
                return true
            }
        }
        if (state == ImeState.COMPOSITION) {
            // 入力中は、キー設定に無いキーもアプリに渡さない (変換前の文字列が崩れないように)
            consumedKeys.add(keyCode)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (consumedKeys.remove(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    private fun currentState(): ImeState = when {
        mode == Mode.DIRECT -> ImeState.DIRECT
        composer.isEmpty -> ImeState.PRECOMPOSITION
        else -> ImeState.COMPOSITION
    }

    private fun perform(action: KeyAction) {
        when (action) {
            // 変換エンジンをつなぐまでは、変換もかなのまま確定する
            KeyAction.COMMIT, KeyAction.CONVERT -> commitComposing()
            KeyAction.BACKSPACE -> {
                composer.backspace()
                updateComposing()
            }
            KeyAction.CANCEL -> {
                composer.clear()
                updateComposing()
            }
            KeyAction.TOGGLE_MODE -> setMode(if (mode == Mode.KANA) Mode.DIRECT else Mode.KANA)
            KeyAction.KANA_MODE -> setMode(Mode.KANA)
            KeyAction.DIRECT_MODE -> setMode(Mode.DIRECT)
            KeyAction.NONE -> Unit
        }
    }

    private fun setMode(m: Mode) {
        if (m == mode) return
        if (!composer.isEmpty) commitComposing()
        mode = m
        updateViews()
    }

    // ---- 入力欄への反映 ----

    private fun updateComposing() {
        val ic = currentInputConnection ?: return
        val text = composer.display
        if (text.isEmpty()) {
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } else {
            ic.setComposingText(text, 1)
        }
        updateViews()
    }

    private fun commitComposing() {
        val ic = currentInputConnection ?: return
        val text = composer.commit()
        if (text.isEmpty()) {
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } else {
            ic.commitText(text, 1)
        }
        updateViews()
    }

    // ---- 画面 ----

    /** 候補の帯 (物理キーボードのときも出る): モードと変換前の文字列 */
    override fun onCreateCandidatesView(): View {
        val pad = dp(8)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
        }
        modeLabel = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, pad, 0)
        }
        preview = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            isSingleLine = true
        }
        bar.addView(modeLabel, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        bar.addView(preview, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        // IME の窓の下端にはシステムのナビゲーションバー (戻る・入力方法の切り替え) が重なるので、その分だけ上げる
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            bar.setOnApplyWindowInsetsListener { v, insets ->
                val bottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                v.setPadding(pad, pad / 2, pad, pad / 2 + bottom)
                insets
            }
        }
        updateViews()
        return bar
    }

    /** ソフトキーボードの場所 (物理キーボードが無いとき)。画面のキーボードは次の段階で作る */
    override fun onCreateInputView(): View {
        val pad = dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.ime_no_soft_keyboard)
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        inputViewModeButton = Button(this).apply {
            setOnClickListener { setMode(if (mode == Mode.KANA) Mode.DIRECT else Mode.KANA) }
        }
        root.addView(inputViewModeButton, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        updateViews()
        return root
    }

    private fun updateViews() {
        val label = if (mode == Mode.KANA) "あ" else "A"
        modeLabel?.text = label
        preview?.text = if (composer.isEmpty) {
            getString(if (mode == Mode.KANA) R.string.ime_hint_kana else R.string.ime_hint_direct)
        } else {
            composer.display
        }
        inputViewModeButton?.text = getString(R.string.ime_mode_button, label)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val TAG = "ShitateIME"
    }
}
