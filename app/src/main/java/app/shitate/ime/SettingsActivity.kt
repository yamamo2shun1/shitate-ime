package app.shitate.ime

import android.app.AlertDialog
import android.content.ComponentName
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.MenuItem
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.Toast
import android.widget.TextView
import app.shitate.ime.keyboard.KeyboardPrefs

/**
 * Shitate IME の設定のトップ。部品は [SettingsUi] (Android の設定アプリ風)。
 *
 * - Android の設定で、使えるキーボードの一覧を開く (Shitate IME を有効にする)
 * - キーボード (入力方法) を切り替える
 * - ローマ字テーブルとキーバインド設定の編集 ([ConfigEditorActivity]) を開く
 * - 句読点・記号・スペース ([InputStyleActivity]) を開く
 * - ユーザー辞書 ([UserDictionaryActivity]) を開く
 * - 画面のキーボードの配色と高さ・上下左右の字を出す面・広い画面での置き場所、候補の帯の字の大きさ ([KeyboardAppearanceActivity]) を開く
 * - 画面のキーボードの、押したキーの上下左右の字の表示とキーの振動・音、変換中の ↵ の確定の範囲 ([KeyboardPrefs]) を切り替える
 * - 画面の明るさ ([AppTheme]) を選ぶ
 * - 変換の学習 ([LearningStore]) と AI 学習 ([AiLearningStore]) を使うかを切り替え、覚えた中身を消す
 * - 学習・AI 学習・ユーザー辞書・定型文・ローマ字テーブルとキーバインド設定・設定のバックアップ ([BackupStore]) を書き出す・戻す
 * - ライセンス ([LicenseActivity]) とバージョンを表示し、プライバシーポリシー (サイトの privacy.html) をブラウザで開く
 *
 * Android の設定の、使えるキーボードの一覧 (method.xml の settingsActivity) からも開く。
 */
class SettingsActivity : ThemedActivity() {

    private lateinit var imeStatus: TextView
    private lateinit var primaryAction: TextView
    private lateinit var secondaryAction: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = SettingsUi(this)
        val (scroll, root) = ui.page()

        // Shitate IME が有効か・選ばれているかと、それを変えるボタン (状態に合わせて [showImeStatus] で替える)
        val card = ui.group(root).apply { setPadding(ui.dp(SettingsUi.ROW_PAD), ui.dp(20), ui.dp(SettingsUi.ROW_PAD), ui.dp(20)) }
        (card.layoutParams as LinearLayout.LayoutParams).topMargin = ui.dp(8)
        card.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = SettingsUi.MEDIUM
            setTextColor(ui.textPrimary)
        })
        imeStatus = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(ui.textSecondary)
            setPadding(0, ui.dp(6), 0, ui.dp(16))
        }
        card.addView(imeStatus, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        primaryAction = ui.button("") { }
        secondaryAction = ui.button("", filled = false) { }
        card.addView(primaryAction, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        card.addView(secondaryAction, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ui.dp(8) })

        // 入力: ローマ字テーブルとキーバインド設定・句読点など・ユーザー辞書
        ui.header(root, getString(R.string.section_input))
        val input = ui.group(root)
        ui.navRow(input, getString(R.string.menu_edit_config), getString(R.string.menu_edit_config_desc)) {
            startActivity(Intent(this, ConfigEditorActivity::class.java))
        }
        ui.navRow(input, getString(R.string.menu_input_style), getString(R.string.menu_input_style_desc)) {
            startActivity(Intent(this, InputStyleActivity::class.java))
        }
        ui.navRow(input, getString(R.string.menu_user_dict), getString(R.string.menu_user_dict_desc)) {
            startActivity(Intent(this, UserDictionaryActivity::class.java))
        }

        // 定型文とクリップボード: 定型文の編集、クリップボードの履歴を残すかと、履歴を消す
        ui.header(root, getString(R.string.section_clip))
        val clip = ui.group(root)
        ui.navRow(clip, getString(R.string.menu_phrases), getString(R.string.menu_phrases_desc)) {
            startActivity(Intent(this, PhrasesActivity::class.java))
        }
        ui.switchRow(clip, getString(R.string.menu_clip_history), getString(R.string.menu_clip_history_desc), ClipHistoryStore.enabled(this)) {
            saveSetting { ClipHistoryStore.setEnabled(this, it) }
        }
        ui.row(clip, getString(R.string.menu_clip_clear), getString(R.string.menu_clip_clear_desc),
            titleColor = getColor(if (isNight) R.color.ui_danger_night else R.color.ui_danger)) {
            AlertDialog.Builder(this)
                .setMessage(R.string.menu_clip_clear_confirm)
                .setPositiveButton(R.string.menu_clip_clear_ok) { _, _ ->
                    if (clearing { ClipHistoryStore.clear(this) }) Toast.makeText(this, R.string.menu_clip_clear_done, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        // ランチャー: 最近起動したアプリを前に出すか (切ると、覚えた順も消す)
        ui.header(root, getString(R.string.launcher_title))
        ui.switchRow(ui.group(root), getString(R.string.menu_launcher_recent), getString(R.string.menu_launcher_recent_desc), LauncherStore.enabled(this)) {
            saveSetting { LauncherStore.setEnabled(this, it) }
        }

        // 画面のキーボード: 見た目、押したキーの上下左右の字の表示と、キーの振動・音、変換中の ↵ の確定の範囲
        ui.header(root, getString(R.string.menu_keyboard))
        val keyboard = ui.group(root)
        ui.navRow(keyboard, getString(R.string.menu_keyboard_appearance), getString(R.string.menu_keyboard_appearance_desc)) {
            startActivity(Intent(this, KeyboardAppearanceActivity::class.java))
        }
        ui.switchRow(keyboard, getString(R.string.menu_keyboard_preview), checked = KeyboardPrefs.preview(this)) {
            saveSetting { KeyboardPrefs.setPreview(this, it) }
        }
        ui.switchRow(keyboard, getString(R.string.menu_keyboard_vibrate), checked = KeyboardPrefs.vibrate(this)) {
            saveSetting { KeyboardPrefs.setVibrate(this, it) }
        }
        ui.switchRow(keyboard, getString(R.string.menu_keyboard_sound), checked = KeyboardPrefs.sound(this)) {
            saveSetting { KeyboardPrefs.setSound(this, it) }
        }
        ui.switchRow(keyboard, getString(R.string.menu_keyboard_enter_segment), getString(R.string.menu_keyboard_enter_segment_desc),
            KeyboardPrefs.enterCommitsSegment(this)) {
            saveSetting { KeyboardPrefs.setEnterCommitsSegment(this, it) }
        }
        ui.note(root, getString(R.string.menu_keyboard_desc))

        // 変換の学習: 使うかの切り替えと、覚えた中身を消す
        ui.header(root, getString(R.string.section_learning))
        val learning = ui.group(root)
        ui.switchRow(learning, getString(R.string.menu_learning), getString(R.string.menu_learning_desc), LearningStore.isEnabled(this)) {
            saveSetting { LearningStore.setEnabled(this, it) }
        }
        ui.switchRow(learning, getString(R.string.menu_unknown_words), getString(R.string.menu_unknown_words_desc), LearningStore.isUnknownWordsOn(this)) {
            saveSetting { LearningStore.setUnknownWordsOn(this, it) }
        }
        ui.switchRow(learning, getString(R.string.menu_ai_learning), getString(R.string.menu_ai_learning_desc), AiLearningStore.isOn(this)) {
            saveSetting { AiLearningStore.setEnabled(this, it) }
        }
        // 読めない側だけが使えなくなる。リセットは、どの場合も両方を消す
        val unreadableDesc = when (LearningStore.unreadable(this) to AiLearningStore.unreadable(this)) {
            true to true -> R.string.menu_learning_reset_unreadable_both
            true to false -> R.string.menu_learning_reset_unreadable
            false to true -> R.string.menu_learning_reset_unreadable_ai
            else -> null
        }
        ui.row(learning, getString(R.string.menu_learning_reset),
            getString(unreadableDesc ?: R.string.menu_learning_reset_desc),
            titleColor = getColor(if (isNight) R.color.ui_danger_night else R.color.ui_danger)) {
            AlertDialog.Builder(this)
                .setMessage(R.string.menu_learning_reset_confirm)
                .setPositiveButton(R.string.menu_learning_reset_ok) { _, _ ->
                    if (clearing { AiLearningStore.clear(this); LearningStore.clear(this) }) {
                        Toast.makeText(this, R.string.menu_learning_reset_done, Toast.LENGTH_SHORT).show()
                        // 「読めません」の説明を出し直す
                        if (unreadableDesc != null) recreate()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        // バックアップ: 書き出す・戻す (戻すときは、いまの中身を置き換える)
        ui.header(root, getString(R.string.section_backup))
        val backup = ui.group(root)
        ui.row(backup, getString(R.string.menu_backup_export), getString(R.string.menu_backup_export_desc)) { startBackupExport() }
        ui.row(backup, getString(R.string.menu_backup_import), getString(R.string.menu_backup_import_desc)) { startBackupImport() }

        // 画面のテーマ。選んだらすぐ保存し、この画面を作り直して反映する
        ui.header(root, getString(R.string.menu_theme))
        val themes = ui.group(root)
        val current = AppTheme.load(this)
        ui.choiceRows(themes, AppTheme.entries.map { getString(it.label) }, AppTheme.entries.indexOf(current)) { i ->
            if (saveSetting { AppTheme.save(this, AppTheme.entries[i]) }) recreate()
        }
        ui.note(root, getString(R.string.menu_theme_desc))

        // このアプリについて: ライセンス・プライバシーポリシーとバージョン
        ui.header(root, getString(R.string.section_about))
        val about = ui.group(root)
        ui.navRow(about, getString(R.string.menu_licenses), getString(R.string.menu_licenses_desc)) {
            startActivity(Intent(this, LicenseActivity::class.java))
        }
        // このアプリはインターネットにつながないので、ポリシーはブラウザで開く
        ui.navRow(about, getString(R.string.menu_privacy), getString(R.string.menu_privacy_desc)) {
            ui.openInBrowser(PRIVACY_POLICY_URL)
        }
        ui.row(about, getString(R.string.menu_version_title), getString(R.string.menu_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))

        setContentView(scroll)
        actionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onResume() {
        super.onResume()
        showImeStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // キーボードを切り替える窓を閉じたときに、選ばれているかを出し直す
        if (hasFocus) showImeStatus()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    /** 学習か履歴を消す [action] をする。できなければ理由を出して false */
    private fun clearing(action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: Exception) {
        Toast.makeText(this, getString(R.string.menu_clear_failed, e.message), Toast.LENGTH_LONG).show()
        false
    }

    /** Shitate IME が有効か・いま選ばれているかを出す */
    private fun showImeStatus() {
        val id = ComponentName(this, ShitateInputMethodService::class.java).flattenToShortString()
        val enabled = getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.id == id }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        val selected = current == id
        imeStatus.text = getString(
            when {
                selected -> R.string.menu_status_selected
                enabled -> R.string.menu_status_enabled
                else -> R.string.menu_status_disabled
            }
        )
        // 有効でなければ「キーボードの設定を開く」を、有効なら「キーボードを切り替える」を先に (選ばれていれば両方とも淡く) 出す
        val openSettings = { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        val pick = { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        val ui = SettingsUi(this)
        if (enabled) {
            primaryAction.text = getString(R.string.menu_switch_keyboard)
            primaryAction.setOnClickListener { pick() }
            secondaryAction.text = getString(R.string.menu_keyboard_settings)
            secondaryAction.setOnClickListener { openSettings() }
        } else {
            primaryAction.text = getString(R.string.menu_keyboard_settings)
            primaryAction.setOnClickListener { openSettings() }
            secondaryAction.text = getString(R.string.menu_switch_keyboard)
            secondaryAction.setOnClickListener { pick() }
        }
        ui.setButtonStyle(primaryAction, filled = !selected)
    }

    // ---- バックアップ ----

    @Deprecated("Activity の結果の受け取り (AndroidX を使わないため)")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        when (requestCode) {
            REQ_BACKUP_EXPORT -> finishBackupExport(uri)
            REQ_BACKUP_IMPORT -> finishBackupImport(uri)
        }
    }

    private fun startBackupExport() {
        // 保存先を選ぶ前に、書き出すものがすべて読めるか確かめる (選んだ後で断ると、空のファイルが残る)
        try {
            BackupStore.export(this)
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_export_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date())
        launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
            putExtra(Intent.EXTRA_TITLE, "shitate_backup_$day.zip")
        }, REQ_BACKUP_EXPORT)
    }

    private fun finishBackupExport(uri: Uri) {
        try {
            // 書き出す中身を作ってから保存先を開く (読めないときに、選んだファイルを空にしない)
            val bytes = BackupStore.export(this)
            // "wt" は上書きのときに前の中身を切り詰める。対応していない保存先では "w" で開く
            val out = try {
                contentResolver.openOutputStream(uri, "wt")
            } catch (e: Exception) {
                contentResolver.openOutputStream(uri, "w")
            } ?: throw java.io.IOException(getString(R.string.settings_file_unwritable))
            out.use { it.write(bytes) }
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_export_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, R.string.backup_exported, Toast.LENGTH_LONG).show()
    }

    private fun startBackupImport() {
        launch(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // zip は端末によって種類 (MIME) の付き方がばらばらなので、すべてのファイルから選べるようにする
            type = "*/*"
        }, REQ_BACKUP_IMPORT)
    }

    /** 読んだバックアップの中身の数と、バックアップに入らないものが残るかを見せ、確かめてから置き換える */
    private fun finishBackupImport(uri: Uri) {
        val loaded = try {
            contentResolver.openInputStream(uri)?.use { BackupStore.load(it) }
                ?: throw java.io.IOException(getString(R.string.settings_file_unreadable))
        } catch (e: Exception) {
            Toast.makeText(this, getString(R.string.settings_import_failed, e.message), Toast.LENGTH_LONG).show()
            return
        }
        val c = loaded.contents
        fun has(name: String) = getString(if (name in c.files) R.string.backup_present else R.string.backup_absent)
        val message = getString(
            R.string.backup_import_confirm,
            c.appVersion ?: "?",
            loaded.learning.size,
            loaded.dictionary.size,
            loaded.phrases.size,
            has(app.shitate.ime.backup.Backup.ROMAJI),
            has(app.shitate.ime.backup.Backup.KEYMAP),
            c.settings.size,
            getString(if (loaded.aiLearning != null) R.string.backup_present else R.string.backup_ai_absent),
            getString(if (loaded.clearsHistory) R.string.backup_history_cleared else R.string.backup_kept),
            getString(if (loaded.clearsRecentApps) R.string.backup_recent_cleared else R.string.backup_kept),
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.menu_backup_import)
            .setMessage(message)
            .setPositiveButton(R.string.backup_import_ok) { _, _ ->
                try {
                    BackupStore.restore(this, loaded)
                } catch (e: Exception) {
                    Toast.makeText(this, getString(R.string.backup_restore_failed, e.message), Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                Toast.makeText(this, R.string.backup_imported, Toast.LENGTH_LONG).show()
                // 切り替えの状態と画面のテーマを出し直す
                recreate()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun launch(intent: Intent, request: Int) {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, request)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_no_file_picker, Toast.LENGTH_LONG).show()
        }
    }

    private companion object {
        /** プライバシーポリシー (サイトの site/privacy.html。Play ストアの掲載情報にも同じ URL を入れる) */
        const val PRIVACY_POLICY_URL = "https://shitate.jumbleq.io/privacy.html"

        const val REQ_BACKUP_EXPORT = 1
        const val REQ_BACKUP_IMPORT = 2
    }
}
