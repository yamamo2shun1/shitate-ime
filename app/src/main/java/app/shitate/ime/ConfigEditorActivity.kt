package app.shitate.ime

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.method.ScrollingMovementMethod
import android.text.style.ReplacementSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import app.shitate.ime.config.ConfigFile
import app.shitate.ime.config.ConfigKind
import app.shitate.ime.config.UserConfig
import java.io.IOException
import java.io.InputStream

/**
 * ローマ字テーブルとキーバインド設定を編集する画面 (設定のトップ [SettingsActivity] から開く)。
 *
 * ここで書くのは「ユーザーの表」で、既定の表に上書きで足される (同じ入力・同じキーはユーザーの表が勝つ)。
 * 保存すると、IME は次に入力欄が始まったときに読み直す。空にして保存すると既定の表だけに戻る。
 *
 * タイトルの右の「読み込み」「書き出し」で、編集中の表をファイル (TSV) と行き来できる。
 * 読み込んだ中身は編集欄に入るだけで、「保存」を押すまで設定は変わらない。
 * 保存していない変更があるときは、どちらも始める前に確かめる。
 *
 * 詳しい書き方は、編集欄の上のリンクからサイトの説明書をブラウザで開いて読む。
 * 文字が大きいときや画面が低いときは、ボタンの列より上をページごと送れる ([EditorPage])。
 */
class ConfigEditorActivity : ThemedActivity() {

    private var kind = ConfigKind.ROMAJI

    /** 種類ごとの、保存してある中身と、編集中の中身 */
    private val saved = HashMap<ConfigKind, String>()
    private val drafts = HashMap<ConfigKind, String>()

    private lateinit var editor: EditText
    private lateinit var page: EditorPage
    private lateinit var help: TextView
    private lateinit var helpLink: TextView
    private lateinit var status: TextView
    private val tabButtons = HashMap<ConfigKind, TextView>()
    private lateinit var ui: SettingsUi

    private val mainHandler = Handler(Looper.getMainLooper())
    private val checkLater = Runnable { showCheck() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        for (k in ConfigKind.entries) {
            saved[k] = try {
                UserConfig.readUser(this, k)
            } catch (e: IOException) {
                // 空の表として開くと、保存したときに元の表を消してしまう
                Toast.makeText(this, getString(R.string.settings_import_failed, e.message), Toast.LENGTH_LONG).show()
                finish()
                return
            }
            drafts[k] = savedInstanceState?.getString(k.name) ?: saved.getValue(k)
        }
        savedInstanceState?.getString(STATE_KIND)?.let { name -> kind = ConfigKind.valueOf(name) }

        ui = SettingsUi(this)
        val pad = ui.dp(12)
        val root = ui.column()
        // 画面の上下のシステムバーと、文字の入力の画面に重ならないようにする (Android 15 以降は端まで描く)
        ui.applySystemBars(root, extra = pad, withIme = true)

        // ボタンの列より上。高さが足りているときは編集欄が余りを使い、足りないときだけページごと送れる
        val body = ui.column()
        page = EditorPage(this).apply { addView(body) }
        root.addView(page, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        // 種類の切り替え (開いている種類を差し色で塗る)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (k in ConfigKind.entries) {
            val b = ui.button(getString(kindLabel(k)), filled = false) { switchTo(k) }
            tabButtons[k] = b
            tabs.addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                if (tabs.childCount > 0) marginStart = pad / 2
            })
        }
        body.addView(tabs, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        help = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(ui.textSecondary)
            setPadding(ui.dp(4), pad, ui.dp(4), 0)
        }
        body.addView(help, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        helpLink = ui.link(body) { ui.openInBrowser(if (kind == ConfigKind.ROMAJI) ROMAJI_GUIDE_URL else KEYMAP_GUIDE_URL) }
        (helpLink.layoutParams as LinearLayout.LayoutParams).bottomMargin = pad / 3

        editor = TableEditText(this).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = false
            setHorizontallyScrolling(false)
            hint = getString(R.string.settings_editor_hint)
            // 角丸のまとまりの中に書く (下線は出さない)
            background = ui.rounded(getColor(R.color.ui_card), ui.dp(16).toFloat())
            setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12))
            // 物理キーボードの Tab は、次の欄へ移るのではなく区切りのタブを入れる
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_TAB && event.hasNoModifiers()) {
                    if (event.action == KeyEvent.ACTION_DOWN) insertTab()
                    true
                } else {
                    false
                }
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    drafts[kind] = s?.toString() ?: ""
                    if (s != null) markTabs(s)
                    mainHandler.removeCallbacks(checkLater)
                    mainHandler.postDelayed(checkLater, CHECK_DELAY_MS)
                }
            })
        }
        body.addView(editor, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        status = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(ui.dp(4), pad / 2, ui.dp(4), pad / 2)
            // 読めない行が多いときに画面を占領しないよう、6 行までにして中で送る
            maxLines = 6
            movementMethod = ScrollingMovementMethod()
        }
        body.addView(status, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        page.scrollables = listOf(editor, status)

        // 操作のボタン (保存だけ差し色で塗る)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun action(label: Int, filled: Boolean = false, onClick: () -> Unit) =
            ui.button(getString(label), filled, onClick).apply {
                setPadding(ui.dp(6), paddingTop, ui.dp(6), paddingBottom)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            }.also {
                actions.addView(it, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply {
                    if (actions.childCount > 0) marginStart = pad / 2
                })
            }
        action(R.string.settings_insert_tab) { insertTab() }
        action(R.string.settings_show_default) { showDefault() }
        action(R.string.settings_revert) { revert() }
        action(R.string.settings_save, filled = true) { save() }
        root.addView(actions, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        setContentView(root)
        showKind()
        // タイトルの左に「←」を出し、押したら前の画面に戻る (戻る操作が分かりにくいので)
        actionBar?.setDisplayHomeAsUpEnabled(true)

        // 戻るときに保存していない変更があれば確かめる (Android 16 以降は予測型の「戻る」で受ける。
        // 13〜15 では、マニフェストで有効にしていないので登録は無視され、[onBackPressed] に届く)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { leave() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_KIND, kind.name)
        for (k in ConfigKind.entries) outState.putString(k.name, drafts[k])
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_IMPORT, Menu.NONE, R.string.settings_import)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
        menu.add(Menu.NONE, MENU_EXPORT, Menu.NONE, R.string.settings_export)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> leave()
            MENU_IMPORT -> confirmUnsaved(R.string.settings_import_unsaved, R.string.settings_import_anyway) { startImport() }
            MENU_EXPORT -> exportClicked()
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    @Deprecated("Activity の結果の受け取り (AndroidX を使わないため)")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        // 選ぶ画面に出ている間に作り直されても分かるよう、種類は要求の番号に入れておく
        val k = ConfigKind.entries.getOrNull(requestCode % 10) ?: return
        when (requestCode / 10) {
            REQ_IMPORT -> finishImport(k, uri)
            REQ_EXPORT -> finishExport(k, uri)
        }
    }

    // Android 16 以降の「戻る」は onCreate で登録したコールバックで受けるので、lint のエラーは抑える (AndroidX は使わない)
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Android 15 以前の「戻る」")
    override fun onBackPressed() = leave()

    override fun onDestroy() {
        mainHandler.removeCallbacks(checkLater)
        super.onDestroy()
    }

    // ---- 表示 ----

    private fun switchTo(k: ConfigKind) {
        if (k == kind) return
        kind = k
        showKind()
        page.showTop()
    }

    private fun showKind() {
        val romaji = kind == ConfigKind.ROMAJI
        help.text = getText(if (romaji) R.string.settings_help_romaji else R.string.settings_help_keymap)
        helpLink.setText(if (romaji) R.string.settings_help_romaji_link else R.string.settings_help_keymap_link)
        for ((k, b) in tabButtons) {
            // 今の種類のボタンは差し色で塗る (どれを開いているかが分かる)
            ui.setButtonStyle(b, filled = k == kind)
        }
        editor.setText(drafts[kind])
        editor.setSelection(editor.text.length)
        showCheck()
    }

    /** 項目の数と読めない行を出す */
    private fun showCheck() {
        val text = drafts[kind] ?: ""
        val check = kind.check(text)
        val dirty = text != saved[kind]
        val head = buildString {
            if (text.isBlank()) append(getString(R.string.settings_status_empty)) else append(getString(R.string.settings_status_entries, check.entries))
            if (dirty) append(getString(R.string.settings_status_unsaved))
        }
        status.text = if (check.errors.isEmpty()) head else head + "\n" + getString(R.string.settings_status_errors, check.errors.size) +
            "\n" + check.errors.joinToString("\n")
        if (check.errors.isEmpty()) status.setTextColor(ui.textSecondary) else status.setTextColor(if (isNight) ERROR_COLOR_NIGHT else ERROR_COLOR)
        status.scrollTo(0, 0)
    }

    private fun isDirty(): Boolean = ConfigKind.entries.any { drafts[it] != saved[it] }

    // ---- 操作 ----

    private fun insertTab() {
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        editor.text.replace(minOf(start, end), maxOf(start, end), "\t")
    }

    private fun showDefault() {
        val text = UserConfig.readDefault(this, kind)
        val view = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setTextIsSelectable(true)   // 長押しで選んでコピーし、編集欄に貼り付けられる
            this.text = SpannableString(text).also { markTabs(it) }
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.settings_default_title)
            .setView(ScrollView(this).apply { addView(view) })
            .setPositiveButton(R.string.settings_close, null)
            .show()
    }

    private fun revert() {
        if (drafts[kind] == saved[kind]) return
        AlertDialog.Builder(this)
            .setMessage(R.string.settings_revert_confirm)
            .setPositiveButton(R.string.settings_revert) { _, _ ->
                drafts[kind] = saved[kind] ?: ""
                showKind()
            }
            .setNegativeButton(R.string.settings_keep_editing, null)
            .show()
    }

    private fun save() {
        val text = drafts[kind] ?: ""
        val check = kind.check(text)
        if (check.errors.isEmpty()) {
            doSave(text)
            return
        }
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.settings_save_with_errors, check.errors.size))
            .setPositiveButton(R.string.settings_save_anyway) { _, _ -> doSave(text) }
            .setNegativeButton(R.string.settings_keep_editing, null)
            .show()
    }

    private fun doSave(text: String) {
        try {
            UserConfig.saveUser(this, kind, text)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_save_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        saved[kind] = text
        showCheck()
        Toast.makeText(this, if (text.isBlank()) R.string.settings_saved_default else R.string.settings_saved, Toast.LENGTH_LONG).show()
    }

    // ---- ファイルの読み込みと書き出し ----

    private fun startImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // .tsv / .txt は端末によって種類 (MIME) の付き方がばらばらなので、すべてのファイルから選べるようにする
            type = "*/*"
        }
        launch(intent, REQ_IMPORT)
    }

    private fun finishImport(k: ConfigKind, uri: Uri) {
        val text = try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytesUpTo(ConfigFile.MAX_BYTES + 1) }
                ?: throw IOException(getString(R.string.settings_file_unreadable))
            if (bytes.size > ConfigFile.MAX_BYTES) throw IOException(getString(R.string.settings_file_too_large))
            ConfigFile.decode(bytes)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_import_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        // 保存していない変更は読み込みを始める前に確かめてあるので、ここではそのまま置き換える
        // (保存してある中身は「取り消し」で戻せる)
        drafts[k] = text
        kind = k
        showKind()
        Toast.makeText(this, R.string.settings_imported, Toast.LENGTH_LONG).show()
    }

    private fun exportClicked() {
        if (drafts[kind].isNullOrBlank()) {
            Toast.makeText(this, R.string.settings_export_empty, Toast.LENGTH_LONG).show()
            return
        }
        confirmUnsaved(R.string.settings_export_unsaved, R.string.settings_export_anyway) { startExport() }
    }

    /** 今の種類に保存していない変更があれば、[message] で確かめてから [action] をする。無ければすぐする */
    private fun confirmUnsaved(message: Int, proceed: Int, action: () -> Unit) {
        if (drafts[kind] == saved[kind]) {
            action()
            return
        }
        AlertDialog.Builder(this)
            .setMessage(getString(message, getString(kindLabel(kind))))
            .setPositiveButton(proceed) { _, _ -> action() }
            .setNegativeButton(R.string.settings_keep_editing, null)
            .show()
    }

    private fun startExport() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/tab-separated-values"
            putExtra(Intent.EXTRA_TITLE, if (kind == ConfigKind.ROMAJI) "shitate_romaji.tsv" else "shitate_keymap.tsv")
        }
        launch(intent, REQ_EXPORT)
    }

    private fun finishExport(k: ConfigKind, uri: Uri) {
        try {
            // "wt" は上書きのときに前の中身を切り詰める。対応していない保存先では "w" で開く
            val out = try {
                contentResolver.openOutputStream(uri, "wt")
            } catch (e: Exception) {
                contentResolver.openOutputStream(uri, "w")
            } ?: throw IOException(getString(R.string.settings_file_unwritable))
            out.use { it.write(ConfigFile.encode(drafts[k] ?: "")) }
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_export_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, R.string.settings_exported, Toast.LENGTH_LONG).show()
    }

    private fun launch(intent: Intent, request: Int) {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, request * 10 + kind.ordinal)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_no_file_picker, Toast.LENGTH_LONG).show()
        }
    }

    private fun kindLabel(k: ConfigKind): Int = if (k == ConfigKind.ROMAJI) R.string.settings_romaji else R.string.settings_keymap

    /** 戻る: 保存していない変更があれば確かめる */
    private fun leave() {
        if (!isDirty()) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setMessage(R.string.settings_leave_confirm)
            .setPositiveButton(R.string.settings_leave) { _, _ -> finish() }
            .setNegativeButton(R.string.settings_keep_editing, null)
            .show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** タブ文字を「→」で見えるようにする (中身はタブのまま。普通に表示すると空白と見分けられない) */
    private fun markTabs(text: Spannable) {
        for (span in text.getSpans(0, text.length, TabMarkSpan::class.java)) text.removeSpan(span)
        for (i in text.indices) {
            if (text[i] == '\t') text.setSpan(TabMarkSpan(), i, i + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    /** タブを 3 文字分の幅の灰色の「→」で描く */
    private class TabMarkSpan : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
            (paint.measureText("m") * 3).toInt()

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float,
                          top: Int, y: Int, bottom: Int, paint: Paint) {
            val color = paint.color
            paint.color = Color.LTGRAY
            canvas.drawText("→", x, y.toFloat(), paint)
            paint.color = color
        }
    }

    /**
     * 表を書く欄。[EditorPage] の中で高さの制限なしに測られたときは、全文の高さではなく [MIN_LINES] 行分だけを求める
     * (長い表でページが伸びないように。画面の高さが余っていれば、その分まで広がる)
     */
    private class TableEditText(context: Context) : EditText(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                MeasureSpec.makeMeasureSpec(MIN_LINES * lineHeight + compoundPaddingTop + compoundPaddingBottom, MeasureSpec.EXACTLY)
            } else {
                heightMeasureSpec
            }
            super.onMeasure(widthMeasureSpec, height)
        }
    }

    /** 中身が画面に収まらないときだけ送れるページ。[scrollables] の上のドラッグは、その向きに中身を送れる間は中身に渡す */
    private class EditorPage(context: Context) : ScrollView(context) {
        var scrollables: List<View> = emptyList()
        private var touched: View? = null
        private var lastY = 0f
        private var holdTop = false

        init {
            isFillViewport = true
            // 続きがあると分かるように、送れるときは出したままにする
            isScrollbarFadingEnabled = false
            // フォーカスは中のボタンやリンクに当てる (枠に当たると、ページ全体に印が付く)
            isFocusable = false
        }

        /** 先頭に戻す。中身を替えた直後の描画で、編集欄がカーソルの行まで送り直すのは止める (次に打てばカーソルの行が出る) */
        fun showTop() {
            scrollTo(0, 0)
            holdTop = true
            postOnAnimation { post { holdTop = false } }
        }

        override fun requestChildRectangleOnScreen(child: View, rectangle: Rect, immediate: Boolean): Boolean =
            !holdTop && super.requestChildRectangleOnScreen(child, rectangle, immediate)

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val y = ev.y + scrollY
                    touched = scrollables.firstOrNull { y >= it.top && y < it.bottom }
                    lastY = ev.y
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = lastY - ev.y
                    lastY = ev.y
                    // 縦に動いていないときも中身に渡す (親は押し始めからの縦の動きで見るので、横に動いただけでページに移ってしまう)
                    if (touched?.let { dy == 0f || it.canScrollVertically(if (dy > 0) 1 else -1) } == true) return false
                }
            }
            return super.onInterceptTouchEvent(ev)
        }
    }

    private companion object {
        // アプリから開くので、サイトのページの URL は変えない (tools/build_site.py の PAGES)
        const val ROMAJI_GUIDE_URL = "https://shitate.jumbleq.io/romaji-table.html"
        const val KEYMAP_GUIDE_URL = "https://shitate.jumbleq.io/keybindings.html"
        const val MIN_LINES = 4
        const val STATE_KIND = "kind"
        const val MENU_IMPORT = 1
        const val MENU_EXPORT = 2
        const val REQ_IMPORT = 1
        const val REQ_EXPORT = 2
        const val CHECK_DELAY_MS = 300L
        const val ERROR_COLOR = 0xFFC62828.toInt()
        // 暗い背景で読めるよう、明るめの赤
        const val ERROR_COLOR_NIGHT = 0xFFEF5350.toInt()
    }
}

/** 多くても [limit] バイトまで読む (大きすぎるファイルを丸ごと読まないため) */
internal fun InputStream.readBytesUpTo(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    while (out.size() < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - out.size()))
        if (n < 0) break
        out.write(buf, 0, n)
    }
    return out.toByteArray()
}
