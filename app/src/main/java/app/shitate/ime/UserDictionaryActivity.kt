package app.shitate.ime

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.AbsListView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import app.shitate.ime.config.ConfigFile
import app.shitate.ime.conversion.UserDictionary
import java.io.IOException

/**
 * ユーザー辞書 ([UserDictionaryStore]) の一覧・登録・直し・削除と、ファイルへの書き出し・ファイルからの読み込み。
 * 語はパックに分けられる: 一覧に出すパックを選び ([filter])、パックを作る・名前を変える・消す。語は長押しで選んで、まとめて移せる。
 * 変えたらすぐ保存する (保存していない変更は持たない)。IME は次に入力欄を選んだときから使う。
 */
class UserDictionaryActivity : ThemedActivity() {

    private lateinit var dict: UserDictionary
    private lateinit var status: TextView
    private lateinit var adapter: ArrayAdapter<UserDictionary.Entry>
    private lateinit var list: ListView
    private lateinit var ui: SettingsUi

    /** 「空から始める」 (ファイルを読めないときだけ出す) */
    private lateinit var startEmpty: TextView

    /** 一覧に出すパックを選ぶボタン */
    private lateinit var filterButton: TextView

    /** 一覧に出すパックの名前 (null ならすべて、空ならパック無しの語) */
    private var filter: String? = null

    /** 一覧に出している並び (読みの順) */
    private var shown: List<UserDictionary.Entry> = emptyList()

    /** 語を選んでいる間の、上の帯 (選んでいなければ null) */
    private var selection: ActionMode? = null

    /** 「すべて選ぶ」の途中か (1 語ごとに帯の字を直さない) */
    private var selectingAll = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dict = UserDictionaryStore.get(this)
        filter = savedInstanceState?.getString(STATE_FILTER)

        ui = SettingsUi(this)
        val root = ui.column()
        ui.applySystemBars(root, extra = ui.dp(SettingsUi.PAGE_PAD))
        ui.note(root, getString(R.string.dict_help), top = 0)
        root.addView(ui.button(getString(R.string.dict_add)) { if (ready(R.string.settings_save_failed)) showEditor(null) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.dp(16) })
        filterButton = ui.button("", filled = false) { if (ready(R.string.settings_save_failed)) chooseFilter() }
        root.addView(filterButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.dp(8) })
        status = ui.note(root, "", top = 16)
        (status.layoutParams as LinearLayout.LayoutParams).bottomMargin = ui.dp(8)
        startEmpty = ui.button(getString(R.string.settings_start_empty), filled = false) { confirmStartEmpty() }
        root.addView(startEmpty, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        // 登録した語の一覧 (角丸のまとまりの中に、単語と「読み・品詞・パック」の 2 行で並べる)
        adapter = object : ArrayAdapter<UserDictionary.Entry>(this, 0, ArrayList()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val e = getItem(position)!!
                val row = (convertView as? LinearLayout) ?: entryRow()
                (row.getChildAt(0) as TextView).text = e.word
                (row.getChildAt(1) as TextView).text = when {
                    e.pack.isEmpty() -> getString(R.string.dict_item_sub, e.reading, e.pos.label)
                    e.auto -> getString(R.string.dict_item_sub_auto, e.reading, e.pos.label, packLabel(e.pack))
                    else -> getString(R.string.dict_item_sub_pack, e.reading, e.pos.label, packLabel(e.pack))
                }
                return row
            }
        }
        list = ListView(this).apply {
            adapter = this@UserDictionaryActivity.adapter
            background = ui.rounded(getColor(R.color.ui_card), ui.dp(SettingsUi.CORNER).toFloat())
            clipToOutline = true
            divider = ColorDrawable(getColor(R.color.ui_divider))
            dividerHeight = maxOf(1, ui.dp(1) / 2)
            setOnItemClickListener { _, _, i, _ -> shown.getOrNull(i)?.let { showEditor(it) } }
            choiceMode = ListView.CHOICE_MODE_MULTIPLE_MODAL
            setMultiChoiceModeListener(selectionListener)
        }
        root.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        setContentView(root)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_FILTER, filter)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(Menu.NONE, MENU_IMPORT, Menu.NONE, R.string.settings_import)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
        menu.add(Menu.NONE, MENU_EXPORT, Menu.NONE, R.string.settings_export)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
        menu.add(Menu.NONE, MENU_PACK_ADD, Menu.NONE, R.string.dict_pack_add).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_PACK_RENAME, Menu.NONE, R.string.dict_pack_rename).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        menu.add(Menu.NONE, MENU_PACK_REMOVE, Menu.NONE, R.string.dict_pack_remove).setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        // 名前の変更と削除は、そのパックを一覧に出しているときだけ
        val pack = !filter.isNullOrEmpty()
        menu.findItem(MENU_PACK_RENAME)?.isEnabled = pack
        menu.findItem(MENU_PACK_REMOVE)?.isEnabled = pack
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> finish()
            MENU_IMPORT -> startImport()
            MENU_EXPORT -> startExport()
            MENU_PACK_ADD -> if (ready(R.string.settings_save_failed)) editPackName(null)
            MENU_PACK_RENAME -> if (ready(R.string.settings_save_failed)) filter?.takeIf { it.isNotEmpty() }?.let { editPackName(it) }
            MENU_PACK_REMOVE -> if (ready(R.string.settings_save_failed)) filter?.takeIf { it.isNotEmpty() }?.let { confirmRemovePack(it) }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    @Deprecated("Activity の結果の受け取り (AndroidX を使わないため)")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_IMPORT -> finishImport(uri)
            REQ_EXPORT -> finishExport(uri)
        }
    }

    // ---- 一覧 ----

    private fun refresh() {
        // 先に読み直す (読めるようになっていれば、dict の中身も入れ替わる)
        val unreadable = UserDictionaryStore.unreadable(this)
        startEmpty.visibility = if (unreadable) View.VISIBLE else View.GONE
        // 選んでいる位置は、並びが変わると別の語を指すので、選ぶのをやめる
        selection?.finish()
        // 出していたパックが無くなっていれば、すべてに戻す
        if (!filter.isNullOrEmpty() && filter !in dict.packs) filter = null
        filterButton.text = getString(R.string.dict_filter, packLabel(filter))
        invalidateOptionsMenu()
        shown = dict.entries.filter { filter == null || it.pack == filter }.sortedWith(compareBy({ it.reading }, { it.word }))
        adapter.clear()
        adapter.addAll(shown)
        // 1 語も無いときは、空のまとまりを出さない
        list.visibility = if (shown.isEmpty()) View.INVISIBLE else View.VISIBLE
        status.text = when {
            unreadable -> getString(R.string.dict_unreadable)
            shown.isEmpty() -> getString(if (dict.size == 0) R.string.dict_empty else R.string.dict_pack_empty)
            else -> getString(R.string.dict_count, shown.size)
        }
    }

    /** ファイルを読めているか (先に読み直す)。読めなければ理由 ([message] の文) を出して false */
    private fun ready(message: Int): Boolean {
        val error = try {
            UserDictionaryStore.require(this)
            null
        } catch (e: IOException) {
            e
        }
        refresh()
        if (error != null) Toast.makeText(this, getString(message, error.message), Toast.LENGTH_LONG).show()
        return error == null
    }

    /** 読めないファイルを消して、空から始める (押したときに読めるようになっていれば消さない) */
    private fun confirmStartEmpty() {
        AlertDialog.Builder(this)
            .setMessage(R.string.dict_start_empty_confirm)
            .setPositiveButton(R.string.settings_start_empty) { _, _ ->
                try {
                    if (!UserDictionaryStore.discardUnreadable(this)) Toast.makeText(this, R.string.settings_became_readable, Toast.LENGTH_LONG).show()
                } catch (e: IOException) {
                    Toast.makeText(this, getString(R.string.menu_clear_failed, e.message), Toast.LENGTH_LONG).show()
                }
                refresh()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 保存して一覧を出し直す。保存できなければ (変えた中身は元に戻る) 理由を出して false */
    private fun persist(): Boolean {
        val saved = try {
            UserDictionaryStore.save(this)
            true
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_save_failed, e.message), Toast.LENGTH_LONG).show()
            false
        }
        refresh()
        return saved
    }

    /** 一覧の 1 行 (単語と、その下に読み・品詞・パック)。選んでいる語は地の色を変える */
    private fun entryRow(): LinearLayout = ui.column().apply {
        setPadding(ui.dp(SettingsUi.ROW_PAD), ui.dp(12), ui.dp(SettingsUi.ROW_PAD), ui.dp(12))
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_activated), ColorDrawable(getColor(R.color.ui_accent_container)))
        }
        addView(TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(ui.textPrimary)
        })
        addView(TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(ui.textSecondary)
            setPadding(0, ui.dp(2), 0, 0)
        })
    }

    // ---- パック ----

    /** 画面に出すパックの名前 (null は「すべて」、空は「パック無し」)。同じ名前のパックと見分けられるように、パックの名前はかぎ括弧で囲む */
    private fun packLabel(pack: String?): String = when {
        pack == null -> getString(R.string.dict_pack_all)
        pack.isEmpty() -> getString(R.string.dict_pack_none)
        else -> getString(R.string.dict_pack_quoted, pack)
    }

    /** 一覧に出すパックを選ぶ (語の数も出す) */
    private fun chooseFilter() {
        val counts = dict.entries.groupingBy { it.pack }.eachCount()
        val packs = listOf(null, "") + dict.packs
        val labels = packs.map { getString(R.string.dict_pack_count, packLabel(it), if (it == null) dict.size else counts[it] ?: 0) }
        AlertDialog.Builder(this)
            .setTitle(R.string.dict_filter_title)
            .setSingleChoiceItems(labels.toTypedArray(), packs.indexOf(filter)) { dialog, i ->
                filter = packs[i]
                refresh()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** パックを作る ([old] が null) か、名前を変える窓を出す。できたら、そのパックを一覧に出す */
    private fun editPackName(old: String?) {
        val name = EditText(this).apply {
            hint = getString(R.string.dict_pack_name)
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            setText(old.orEmpty())
            setSelection(text.length)
        }
        val pad = dp(16)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(name, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (old == null) R.string.dict_pack_add else R.string.dict_pack_rename)
            .setView(form)
            .setPositiveButton(if (old == null) R.string.dict_pack_create else R.string.dict_pack_change, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        // できないときは窓を閉じずに理由を出す
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            val problem = if (old == null) dict.addPack(n) else dict.renamePack(old, n)
            if (problem != null) {
                Toast.makeText(this, packProblemText(problem), Toast.LENGTH_LONG).show()
            } else {
                // 保存できなければ中身は元に戻るので、窓を残してやり直せるようにする
                val shownPack = filter
                filter = n
                if (persist()) {
                    dialog.dismiss()
                } else {
                    filter = shownPack
                    refresh()
                }
            }
        }
    }

    /** パックを消す前に、中の語をどうするかを選んでもらう (語が無ければ確かめるだけ) */
    private fun confirmRemovePack(pack: String) {
        val count = dict.entries.count { it.pack == pack }
        fun remove(withWords: Boolean) {
            dict.removePack(pack, withWords)
            persist()
        }
        val b = AlertDialog.Builder(this).setTitle(R.string.dict_pack_remove).setNegativeButton(android.R.string.cancel, null)
        if (count == 0) {
            b.setMessage(getString(R.string.dict_pack_remove_empty, pack))
                .setPositiveButton(R.string.dict_delete) { _, _ -> remove(withWords = false) }
        } else {
            b.setMessage(getString(R.string.dict_pack_remove_confirm, pack, count))
                .setPositiveButton(R.string.dict_pack_remove_keep) { _, _ -> remove(withWords = false) }
                .setNeutralButton(R.string.dict_pack_remove_words) { _, _ -> remove(withWords = true) }
        }
        b.show()
    }

    /** 選んだ語 [words] を移すパックを選ぶ */
    private fun chooseMoveTarget(words: List<UserDictionary.Entry>) {
        val packs = listOf("") + dict.packs
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dict_move_title, words.size))
            .setItems(packs.map { packLabel(it) }.toTypedArray()) { _, i ->
                if (!ready(R.string.settings_save_failed)) return@setItems
                val n = dict.move(words, packs[i])
                if (persist()) Toast.makeText(this, getString(R.string.dict_moved, n, packLabel(packs[i])), Toast.LENGTH_LONG).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 一覧の長押しで語を選んでいる間の、上の帯 */
    private val selectionListener = object : AbsListView.MultiChoiceModeListener {
        /** 「戻る」で画面を閉じずに、選ぶのをやめる (Android 16 からの戻る操作は、上の帯に届かない。前の版では登録しても使われない) */
        private var back: OnBackInvokedCallback? = null

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            selection = mode
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                back = OnBackInvokedCallback { mode.finish() }.also {
                    onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
                }
            }
            menu.add(Menu.NONE, MENU_MOVE, Menu.NONE, R.string.dict_move)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
            menu.add(Menu.NONE, MENU_SELECT_ALL, Menu.NONE, R.string.dict_select_all)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM or MenuItem.SHOW_AS_ACTION_WITH_TEXT)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

        override fun onItemCheckedStateChanged(mode: ActionMode, position: Int, id: Long, checked: Boolean) {
            if (!selectingAll) showCount(mode)
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            when (item.itemId) {
                MENU_MOVE -> chooseMoveTarget(shown.filterIndexed { i, _ -> list.isItemChecked(i) })
                MENU_SELECT_ALL -> {
                    selectingAll = true
                    for (i in shown.indices) list.setItemChecked(i, true)
                    selectingAll = false
                    showCount(mode)
                }
                else -> return false
            }
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            selection = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) back?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            back = null
        }

        private fun showCount(mode: ActionMode) {
            mode.title = getString(R.string.dict_selected, list.checkedItemCount)
        }
    }

    private fun packProblemText(p: UserDictionary.PackProblem): String = when (p) {
        UserDictionary.PackProblem.EMPTY -> getString(R.string.dict_pack_problem_empty)
        UserDictionary.PackProblem.CONTROL_CHAR -> getString(R.string.dict_problem_control)
        UserDictionary.PackProblem.TOO_LONG -> getString(R.string.dict_pack_problem_too_long, UserDictionary.MAX_PACK)
        UserDictionary.PackProblem.DUPLICATE -> getString(R.string.dict_pack_problem_duplicate)
        UserDictionary.PackProblem.FULL -> getString(R.string.dict_pack_problem_full, UserDictionary.MAX_PACKS)
    }

    // ---- 登録・直し・削除 ----

    /** 登録 ([old] が null) か直し ([old] を差し替える) の窓を出す */
    private fun showEditor(old: UserDictionary.Entry?) {
        val pad = dp(16)
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val reading = EditText(this).apply {
            hint = getString(R.string.dict_reading)
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            setText(old?.reading.orEmpty())
        }
        val word = EditText(this).apply {
            hint = getString(R.string.dict_word)
            inputType = InputType.TYPE_CLASS_TEXT
            isSingleLine = true
            setText(old?.word.orEmpty())
        }
        form.addView(reading, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        form.addView(word, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // 入れるパック (新しい語は、一覧に出しているパックを初めに選んでおく)
        val packs = listOf("") + dict.packs
        form.addView(TextView(this).apply {
            text = getString(R.string.dict_pack)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, pad / 2, 0, 0)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val pack = Spinner(this).apply {
            contentDescription = getString(R.string.dict_pack)
            adapter = ArrayAdapter(this@UserDictionaryActivity, android.R.layout.simple_spinner_item, packs.map { packLabel(it) }).apply {
                setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            setSelection(packs.indexOf(old?.pack ?: filter.orEmpty()).coerceAtLeast(0))
        }
        form.addView(pack, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)))
        val posButtons = HashMap<Int, UserDictionary.Pos>()
        val group = RadioGroup(this).apply {
            for (p in UserDictionary.Pos.entries) {
                val b = RadioButton(this@UserDictionaryActivity).apply {
                    id = View.generateViewId()
                    text = p.label
                }
                posButtons[b.id] = p
                addView(b)
                if (p == (old?.pos ?: UserDictionary.Pos.NOUN)) check(b.id)
            }
        }
        form.addView(group, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        form.addView(TextView(this).apply {
            text = getString(R.string.dict_pos_help)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val builder = AlertDialog.Builder(this)
            .setTitle(if (old == null) R.string.dict_add else R.string.dict_edit)
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton(R.string.dict_register, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (old != null) builder.setNeutralButton(R.string.dict_delete) { _, _ -> confirmDelete(old) }
        val dialog = builder.show()
        // 登録できないときは窓を閉じずに理由を出す (押したら閉じる既定の動きを置き換える)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val pos = posButtons[group.checkedRadioButtonId] ?: UserDictionary.Pos.NOUN
            val r = reading.text.toString()
            val w = word.text.toString()
            val p = packs.getOrElse(pack.selectedItemPosition) { "" }
            val problem = if (old == null) dict.add(r, w, pos, p) else dict.replace(old, r, w, pos, p)
            if (problem != null) {
                Toast.makeText(this, problemText(problem), Toast.LENGTH_LONG).show()
            } else if (persist()) {
                // 保存できなければ中身は元に戻るので、窓を残してやり直せるようにする
                dialog.dismiss()
            }
        }
    }

    private fun confirmDelete(e: UserDictionary.Entry) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.dict_delete_confirm, e.word, e.reading))
            .setPositiveButton(R.string.dict_delete) { _, _ ->
                dict.remove(e)
                persist()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun problemText(p: UserDictionary.Problem): String = when (p) {
        UserDictionary.Problem.EMPTY -> getString(R.string.dict_problem_empty)
        UserDictionary.Problem.READING_NOT_HIRAGANA -> getString(R.string.dict_problem_reading)
        UserDictionary.Problem.CONTROL_CHAR -> getString(R.string.dict_problem_control)
        UserDictionary.Problem.TOO_LONG -> getString(R.string.dict_problem_too_long, UserDictionary.MAX_READING, UserDictionary.MAX_WORD)
        UserDictionary.Problem.GODAN_FORM -> getString(R.string.dict_problem_godan)
        UserDictionary.Problem.ICHIDAN_FORM -> getString(R.string.dict_problem_ichidan)
        UserDictionary.Problem.ADJECTIVE_FORM -> getString(R.string.dict_problem_adjective)
        UserDictionary.Problem.DUPLICATE -> getString(R.string.dict_problem_duplicate)
        UserDictionary.Problem.FULL -> getString(R.string.dict_problem_full, UserDictionary.MAX_ENTRIES)
    }

    // ---- ファイルの読み込みと書き出し ----

    private fun startImport() {
        if (!ready(R.string.settings_import_failed)) return
        launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // .tsv / .txt は端末によって種類 (MIME) の付き方がばらばらなので、すべてのファイルから選べるようにする
            type = "*/*"
        }, REQ_IMPORT)
    }

    /** 読んだファイルから足すもの (語・パックの分け方) の数を見せてから足す */
    private fun finishImport(uri: Uri) {
        val parsed = try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytesUpTo(UserDictionary.MAX_FILE_BYTES + 1) }
                ?: throw IOException(getString(R.string.settings_file_unreadable))
            if (bytes.size > UserDictionary.MAX_FILE_BYTES) throw IOException(getString(R.string.dict_file_too_large))
            UserDictionary.parse(ConfigFile.decode(bytes))
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_import_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        // 写しに足してみて、実際に変わる数を出す
        val preview = UserDictionary().apply { resetTo(dict) }.merge(parsed.dictionary)
        val skipped = parsed.dictionary.size - preview.added - preview.packed + parsed.duplicates
        val message = buildString {
            append(getString(R.string.dict_import_summary, preview.added, skipped))
            if (preview.packed > 0) append('\n').append(getString(R.string.dict_import_packed, preview.packed))
            if (preview.packs > 0) append('\n').append(getString(R.string.dict_import_packs, preview.packs))
            if (preview.refusedPacks > 0) {
                append('\n').append(getString(R.string.dict_import_packs_refused, UserDictionary.MAX_PACKS, preview.refusedPacks))
            }
            if (parsed.packErrors.isNotEmpty()) append('\n').append(getString(R.string.dict_import_pack_errors, parsed.packErrors.size))
            if (parsed.errors.isNotEmpty()) {
                append("\n\n").append(getString(R.string.dict_import_errors, parsed.errors.size))
                parsed.errors.take(MAX_ERRORS_SHOWN).forEach { append('\n').append(it) }
                if (parsed.errors.size > MAX_ERRORS_SHOWN) append("\n…")
            }
        }
        val b = AlertDialog.Builder(this).setMessage(message)
        if (!preview.changed) {
            b.setPositiveButton(android.R.string.ok, null)
        } else {
            b.setPositiveButton(R.string.settings_import_anyway) { _, _ ->
                val n = dict.merge(parsed.dictionary).added
                val done = if (n > 0) getString(R.string.dict_imported, n) else getString(R.string.dict_imported_packs)
                if (persist()) Toast.makeText(this, done, Toast.LENGTH_LONG).show()
            }.setNegativeButton(android.R.string.cancel, null)
        }
        b.show()
    }

    private fun startExport() {
        if (!ready(R.string.settings_export_failed)) return
        if (dict.isEmpty) {
            Toast.makeText(this, R.string.dict_export_empty, Toast.LENGTH_LONG).show()
            return
        }
        launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/tab-separated-values"
            putExtra(Intent.EXTRA_TITLE, "shitate_userdict.tsv")
        }, REQ_EXPORT)
    }

    private fun finishExport(uri: Uri) {
        try {
            // 書き出す中身を作ってから保存先を開く (読めないときに、選んだファイルを空にしない)
            val bytes = ConfigFile.encode(UserDictionaryStore.require(this).serialize(marks = false))
            // "wt" は上書きのときに前の中身を切り詰める。対応していない保存先では "w" で開く
            val out = try {
                contentResolver.openOutputStream(uri, "wt")
            } catch (e: Exception) {
                contentResolver.openOutputStream(uri, "w")
            } ?: throw IOException(getString(R.string.settings_file_unwritable))
            out.use { it.write(bytes) }
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_export_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        val packs = dict.packs.size
        val done = if (packs == 0) getString(R.string.dict_exported, dict.size) else getString(R.string.dict_exported_packs, dict.size, packs)
        Toast.makeText(this, done, Toast.LENGTH_LONG).show()
    }

    private fun launch(intent: Intent, request: Int) {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, request)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_no_file_picker, Toast.LENGTH_LONG).show()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private companion object {
        const val MENU_IMPORT = 1
        const val MENU_EXPORT = 2
        const val MENU_PACK_ADD = 3
        const val MENU_PACK_RENAME = 4
        const val MENU_PACK_REMOVE = 5
        const val MENU_MOVE = 6
        const val MENU_SELECT_ALL = 7
        const val STATE_FILTER = "filter"
        const val REQ_IMPORT = 1
        const val REQ_EXPORT = 2

        /** 読み込みの確認に出す、読めない行の数 */
        const val MAX_ERRORS_SHOWN = 5
    }
}
