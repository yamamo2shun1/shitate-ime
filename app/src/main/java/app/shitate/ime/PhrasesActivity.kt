package app.shitate.ime

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import app.shitate.ime.clip.PhraseList
import app.shitate.ime.config.ConfigFile
import java.io.IOException

/**
 * 定型文 ([PhraseStore]) の一覧・追加・直し・削除・並べ替えと、ファイルへの書き出し・ファイルからの読み込み。
 * 変えたらすぐ保存する。IME は候補の帯の 📋 を押したときに読む。
 */
class PhrasesActivity : ThemedActivity() {

    private lateinit var phrases: PhraseList
    private lateinit var status: TextView
    private lateinit var adapter: ArrayAdapter<String>
    private lateinit var list: ListView
    private lateinit var ui: SettingsUi

    /** 「空から始める」 (ファイルを読めないときだけ出す) */
    private lateinit var startEmpty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        phrases = PhraseStore.get(this)

        ui = SettingsUi(this)
        val root = ui.column()
        ui.applySystemBars(root, extra = ui.dp(SettingsUi.PAGE_PAD))
        ui.note(root, getString(R.string.phrases_help), top = 0)
        root.addView(ui.button(getString(R.string.phrases_add)) { if (ready(R.string.settings_save_failed)) showEditor(null) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.dp(16) })
        status = ui.note(root, "", top = 16)
        (status.layoutParams as LinearLayout.LayoutParams).bottomMargin = ui.dp(8)
        startEmpty = ui.button(getString(R.string.settings_start_empty), filled = false) { confirmStartEmpty() }
        root.addView(startEmpty, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        // 定型文の一覧 (角丸のまとまりの中に、3 行まで出す)
        adapter = object : ArrayAdapter<String>(this, 0, ArrayList()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = (convertView as? TextView) ?: TextView(context).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setTextColor(ui.textPrimary)
                    maxLines = 3
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(ui.dp(SettingsUi.ROW_PAD), ui.dp(14), ui.dp(SettingsUi.ROW_PAD), ui.dp(14))
                }
                row.text = getItem(position)
                return row
            }
        }
        list = ListView(this).apply {
            adapter = this@PhrasesActivity.adapter
            background = ui.rounded(getColor(R.color.ui_card), ui.dp(SettingsUi.CORNER).toFloat())
            clipToOutline = true
            divider = ColorDrawable(getColor(R.color.ui_divider))
            dividerHeight = maxOf(1, ui.dp(1) / 2)
            setOnItemClickListener { _, _, i, _ -> showEditor(this@PhrasesActivity.adapter.getItem(i)) }
            setOnItemLongClickListener { _, v, i, _ ->
                showMoveMenu(v, i)
                true
            }
        }
        root.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        setContentView(root)
        actionBar?.setDisplayHomeAsUpEnabled(true)
        refresh()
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
            android.R.id.home -> finish()
            MENU_IMPORT -> startImport()
            MENU_EXPORT -> startExport()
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
        // 先に読み直す (読めるようになっていれば、phrases の中身も入れ替わる)
        val unreadable = PhraseStore.unreadable(this)
        startEmpty.visibility = if (unreadable) View.VISIBLE else View.GONE
        adapter.clear()
        adapter.addAll(phrases.items)
        list.visibility = if (phrases.size == 0) View.INVISIBLE else View.VISIBLE
        status.text = when {
            unreadable -> getString(R.string.phrases_unreadable)
            phrases.size == 0 -> getString(R.string.phrases_empty)
            else -> getString(R.string.phrases_count, phrases.size)
        }
    }

    /** ファイルを読めているか (先に読み直す)。読めなければ理由 ([message] の文) を出して false */
    private fun ready(message: Int): Boolean {
        val error = try {
            PhraseStore.require(this)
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
            .setMessage(R.string.phrases_start_empty_confirm)
            .setPositiveButton(R.string.settings_start_empty) { _, _ ->
                try {
                    if (!PhraseStore.discardUnreadable(this)) Toast.makeText(this, R.string.settings_became_readable, Toast.LENGTH_LONG).show()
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
            PhraseStore.save(this)
            true
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_save_failed, e.message), Toast.LENGTH_LONG).show()
            false
        }
        refresh()
        return saved
    }

    // ---- 追加・直し・削除・並べ替え (一覧に出ている文で指す。読み直すと番号がずれることがある) ----

    /** 追加 ([old] が null) か直し ([old] を差し替える) の窓を出す */
    private fun showEditor(old: String?) {
        val pad = dp(16)
        val text = EditText(this).apply {
            hint = getString(R.string.phrases_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 3
            maxLines = 8
            setText(old.orEmpty())
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(text, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val builder = AlertDialog.Builder(this)
            .setTitle(if (old == null) R.string.phrases_add else R.string.phrases_edit)
            .setView(form)
            .setPositiveButton(R.string.dict_register, null)
            .setNegativeButton(android.R.string.cancel, null)
        if (old != null) builder.setNeutralButton(R.string.dict_delete) { _, _ -> confirmDelete(old) }
        val dialog = builder.show()
        // 登録できないときは窓を閉じずに理由を出す
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!ready(R.string.settings_save_failed)) return@setOnClickListener
            val s = text.text.toString()
            val problem = if (old == null) phrases.add(s) else phrases.replace(old, s)
            if (problem != null) {
                Toast.makeText(this, problemText(problem), Toast.LENGTH_LONG).show()
            } else if (persist()) {
                // 保存できなければ中身は元に戻るので、窓を残してやり直せるようにする
                dialog.dismiss()
            }
        }
    }

    private fun confirmDelete(s: String) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.phrases_delete_confirm, s))
            .setPositiveButton(R.string.dict_delete) { _, _ ->
                change { phrases.remove(s) }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** 読み直してから [edit] で変えて保存する。変える文がもう無ければ ([edit] が false)、保存せずに理由を出す */
    private fun change(edit: () -> Boolean) {
        if (!ready(R.string.settings_save_failed)) return
        if (edit()) persist() else Toast.makeText(this, problemText(PhraseList.Problem.MISSING), Toast.LENGTH_LONG).show()
    }

    /** 長押し: 先頭へ・上へ・下へ ([i] は一覧に出ている位置) */
    private fun showMoveMenu(anchor: View, i: Int) {
        val s = adapter.getItem(i) ?: return
        PopupMenu(this, anchor).apply {
            if (i > 0) {
                menu.add(0, MOVE_TOP, 0, R.string.phrases_move_top)
                menu.add(0, MOVE_UP, 1, R.string.phrases_move_up)
            }
            if (i < adapter.count - 1) menu.add(0, MOVE_DOWN, 2, R.string.phrases_move_down)
            setOnMenuItemClickListener {
                val to: (Int) -> Int = when (it.itemId) {
                    MOVE_TOP -> { _ -> 0 }
                    MOVE_UP -> { at -> at - 1 }
                    else -> { at -> at + 1 }
                }
                change { phrases.move(s, to) }
                true
            }
        }.show()
    }

    private fun problemText(p: PhraseList.Problem): String = when (p) {
        PhraseList.Problem.EMPTY -> getString(R.string.phrase_problem_empty)
        PhraseList.Problem.TOO_LONG -> getString(R.string.phrase_problem_too_long, PhraseList.MAX_LENGTH)
        PhraseList.Problem.DUPLICATE -> getString(R.string.phrase_problem_duplicate)
        PhraseList.Problem.FULL -> getString(R.string.phrase_problem_full, PhraseList.MAX_ENTRIES)
        PhraseList.Problem.MISSING -> getString(R.string.phrase_problem_missing)
    }

    // ---- ファイルの読み込みと書き出し ----

    private fun startImport() {
        if (!ready(R.string.settings_import_failed)) return
        launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }, REQ_IMPORT)
    }

    /** 読んだファイルの定型文のうち、まだ無いものの数を見せてから足す */
    private fun finishImport(uri: Uri) {
        val parsed = try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytesUpTo(ConfigFile.MAX_BYTES + 1) }
                ?: throw IOException(getString(R.string.settings_file_unreadable))
            if (bytes.size > ConfigFile.MAX_BYTES) throw IOException(getString(R.string.settings_file_too_large))
            PhraseList.parse(ConfigFile.decode(bytes))
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_import_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        val incoming = parsed.phrases.items
        val newCount = incoming.count { !phrases.contains(it) }
        val skipped = incoming.size - newCount + parsed.skipped
        val b = AlertDialog.Builder(this).setMessage(getString(R.string.phrases_import_summary, newCount, skipped))
        if (newCount == 0) {
            b.setPositiveButton(android.R.string.ok, null)
        } else {
            b.setPositiveButton(R.string.settings_import_anyway) { _, _ ->
                val n = phrases.merge(parsed.phrases)
                if (persist()) Toast.makeText(this, getString(R.string.phrases_imported, n), Toast.LENGTH_LONG).show()
            }.setNegativeButton(android.R.string.cancel, null)
        }
        b.show()
    }

    private fun startExport() {
        if (!ready(R.string.settings_export_failed)) return
        if (phrases.size == 0) {
            Toast.makeText(this, R.string.phrases_export_empty, Toast.LENGTH_LONG).show()
            return
        }
        launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/plain"
            putExtra(Intent.EXTRA_TITLE, "shitate_phrases.txt")
        }, REQ_EXPORT)
    }

    private fun finishExport(uri: Uri) {
        try {
            // 書き出す中身を作ってから保存先を開く (読めないときに、選んだファイルを空にしない)
            val bytes = ConfigFile.encode(PhraseStore.require(this).serialize())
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
        Toast.makeText(this, getString(R.string.phrases_exported, phrases.size), Toast.LENGTH_LONG).show()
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
        const val REQ_IMPORT = 1
        const val REQ_EXPORT = 2
        const val MOVE_TOP = 1
        const val MOVE_UP = 2
        const val MOVE_DOWN = 3
    }
}
