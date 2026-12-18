package app.shitate.ime

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.shitate.ime.engine.KkcEngine
import java.util.concurrent.Executors

/**
 * 動作確認用の画面 (設定画面ができるまでの仮のもの)。
 * - IME を有効にする・選ぶボタンと、物理キーで打って試す欄
 * - 変換エンジン: 左の文脈と読みを入れて「変換」を押すと、候補・語の区切り・時間を表示する
 */
class EngineTestActivity : Activity() {
    // エンジンは 1 つのスレッドから使う
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var engine: KkcEngine? = null

    private lateinit var status: TextView
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        // IME を有効にする・選ぶ入口と、物理キーで打って試す欄
        val imeSettings = Button(this).apply {
            text = "入力方法の設定を開く (Shitate IME を有効にする)"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }
        val imePicker = Button(this).apply {
            text = "入力方法を選ぶ"
            setOnClickListener { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        }
        val userSettings = Button(this).apply {
            text = getString(R.string.settings_open)
            setOnClickListener { startActivity(Intent(this@EngineTestActivity, SettingsActivity::class.java)) }
        }
        val typing = EditText(this).apply { hint = "ここで外付けキーボードで打って試す"; inputType = InputType.TYPE_CLASS_TEXT }
        root.addView(imeSettings, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(imePicker, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(userSettings, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(typing, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        status = TextView(this).apply { text = "エンジンを開いています…" }
        val ctx = EditText(this).apply { hint = "左の文脈 (任意)"; inputType = InputType.TYPE_CLASS_TEXT }
        val kana = EditText(this).apply { hint = "読み (ひらがな)"; inputType = InputType.TYPE_CLASS_TEXT; setText("きょうはいいてんきですね") }
        val button = Button(this).apply { text = "変換" }
        output = TextView(this).apply { setTextIsSelectable(true) }
        root.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(ctx, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(kana, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(button, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        root.addView(output, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setContentView(ScrollView(this).apply {
            addView(root)
            // 上のステータスバー・タイトル、下のシステムバー・IME に重ならないようにする (Android 15 以降は端まで描く)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                }
                insets
            }
        })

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
}
