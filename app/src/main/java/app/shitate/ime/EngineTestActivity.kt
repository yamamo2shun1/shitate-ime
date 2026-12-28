package app.shitate.ime

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import app.shitate.ime.engine.KkcEngine
import java.util.concurrent.Executors

/**
 * 動作確認用の画面 (設定画面ができるまでの仮のもの)。
 * - IME を有効にする・選ぶボタンと、物理キーで打って試す欄
 * - 変換エンジン: 左の文脈と読みを入れて「変換」を押すと、候補・語の区切り・時間を表示する
 *   (開発用なので debug 版だけ。Play に出すリリース版では出さず、エンジンも開かない)
 */
class EngineTestActivity : ThemedActivity() {
    // エンジンは 1 つのスレッドから使う
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var engine: KkcEngine? = null

    private lateinit var status: TextView
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = SettingsUi(this)
        val (scroll, root) = ui.page()
        // 上のステータスバー・タイトル、下のシステムバー・IME に重ならないようにする (Android 15 以降は端まで描く)。
        // ScrollView は自分の余白も見えている範囲に数えるので、余白は外側の枠に付ける
        // (ScrollView に付けると、打って試す欄が長くなったときに、カーソルが IME の下に隠れる)
        scroll.setOnApplyWindowInsetsListener(null)
        val screen = FrameLayout(this).apply { addView(scroll) }
        ui.applySystemBars(screen, withIme = true)
        val gap = ui.dp(12)

        /** 角丸のまとまりの中に置く、下線の無い入力欄 */
        fun field(hint: String, text: String = ""): EditText = EditText(this).apply {
            this.hint = hint
            inputType = InputType.TYPE_CLASS_TEXT
            setText(text)
            background = null
            minHeight = ui.dp(56)
            setPadding(ui.dp(SettingsUi.ROW_PAD), ui.dp(14), ui.dp(SettingsUi.ROW_PAD), ui.dp(14))
        }

        // 設定と、IME を有効にする・選ぶ入口
        val start = ui.group(root).apply { setPadding(ui.dp(SettingsUi.ROW_PAD), ui.dp(20), ui.dp(SettingsUi.ROW_PAD), ui.dp(20)) }
        (start.layoutParams as LinearLayout.LayoutParams).topMargin = ui.dp(8)
        start.addView(ui.button(getString(R.string.settings_open)) {
            startActivity(Intent(this@EngineTestActivity, SettingsActivity::class.java))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        start.addView(ui.button("入力方法の設定を開く (Shitate IME を有効にする)", filled = false) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = gap })
        start.addView(ui.button("入力方法を選ぶ", filled = false) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = gap })

        // 物理キーで打って試す欄。改行や上下の移動も試せるように複数行にし、打った分だけ伸ばす
        // (高さに上限を付けると、送れるページの中でさらに欄の中も送ることになり、指で送りにくい)
        ui.header(root, "打って試す")
        ui.add(ui.group(root), field("ここで外付けキーボードで打って試す (Enter で改行)").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity = Gravity.TOP or Gravity.START
            minLines = TRY_LINES
        })

        // ここから下 (変換エンジンを試す欄) は開発用なので、リリース版では出さない
        if (!BuildConfig.DEBUG) {
            setContentView(screen)
            return
        }

        // 変換エンジン: 左の文脈と読みを入れて変換する
        ui.header(root, "変換エンジン")
        val engineGroup = ui.group(root)
        val ctx = field("左の文脈 (任意)")
        val kana = field("読み (ひらがな)", "きょうはいいてんきですね")
        ui.add(engineGroup, ctx)
        ui.add(engineGroup, kana)
        status = ui.note(root, "エンジンを開いています…")
        val button = ui.button("変換") { }
        root.addView(button, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = gap })
        output = TextView(this).apply {
            setTextIsSelectable(true)
            setTextColor(ui.textPrimary)
            setPadding(ui.dp(SettingsUi.ROW_PAD), gap, ui.dp(SettingsUi.ROW_PAD), 0)
        }
        root.addView(output, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setContentView(screen)

        worker.execute {
            val t0 = System.nanoTime()
            val e = KkcEngine.open(assets)
            val ms = (System.nanoTime() - t0) / 1e6
            engine = e
            main.post {
                status.text = if (e == null) {
                    "エンジンを開けませんでした (engine-assets/ の辞書とモデルを APK に入れたか確認してください)"
                } else {
                    "エンジンを開きました (%.0f ms、右の文脈: %s)".format(ms, if (e.usesRightContext) "使う" else "使わない")
                }
            }
        }

        button.setOnClickListener {
            val c = ctx.text.toString()
            val k = kana.text.toString()
            worker.execute {
                val e = engine ?: return@execute
                val r = e.convert(c, k, max = 10)
                val text = buildString {
                    r.candidates.forEachIndexed { i, s -> append("${i + 1}. $s\n") }
                    append("\n語の区切り (読みの終わり/表記の長さ): ")
                    append(r.segments.ends.indices.joinToString(" ") { "${r.segments.ends[it]}/${r.segments.lens[it]}" })
                    append("\n時間 (ms): ")
                    append(r.timesMs.joinToString(" ") { "%.1f".format(it) })
                    append("\n予測 (先頭 2 字): ")
                    append(e.complete(k.take(2)).joinToString(" "))
                }
                main.post { output.text = text }
            }
        }
    }

    override fun onDestroy() {
        worker.execute { engine?.close(); engine = null }
        worker.shutdown()
        super.onDestroy()
    }

    private companion object {
        /** 打って試す欄の、はじめの行数 */
        const val TRY_LINES = 5
    }
}
