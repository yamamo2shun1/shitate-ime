package app.shitate.ime

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import android.widget.TextView
import app.shitate.ime.keyboard.KeyboardPrefs

/**
 * Shitate IME の設定のトップ。
 *
 * - Android の設定の「画面キーボード」を開く (Shitate IME を有効にする)
 * - キーボード (入力方法) を切り替える
 * - ローマ字表とキー設定の編集 ([ConfigEditorActivity]) を開く
 * - 句読点・記号・スペース ([InputStyleActivity]) を開く
 * - ユーザー辞書 ([UserDictionaryActivity]) を開く
 * - 画面のキーボードの、押していないキーの上下左右の字・押したキーの上下左右の字の表示とキーの振動 ([KeyboardPrefs]) を切り替える
 * - 画面の明るさ ([AppTheme]) を選ぶ
 * - 変換の学習 ([LearningStore]) を使うかを切り替え、覚えた中身を消す
 * - ライセンス ([LicenseActivity]) とバージョンを表示する
 *
 * システムの「画面キーボード」の設定 (method.xml の settingsActivity) からも開く。
 */
class SettingsActivity : ThemedActivity() {

    private lateinit var imeStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = dp(16)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        imeStatus = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, 0, 0, pad)
        }
        root.addView(imeStatus, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        fun item(label: Int, description: Int, onClick: () -> Unit) {
            root.addView(Button(this).apply {
                text = getString(label)
                isAllCaps = false
                setOnClickListener { onClick() }
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            root.addView(TextView(this).apply {
                text = getString(description)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(4), 0, dp(4), pad)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        item(R.string.menu_keyboard_settings, R.string.menu_keyboard_settings_desc) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        item(R.string.menu_switch_keyboard, R.string.menu_switch_keyboard_desc) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }
        item(R.string.menu_edit_config, R.string.menu_edit_config_desc) {
            startActivity(Intent(this, ConfigEditorActivity::class.java))
        }
        item(R.string.menu_input_style, R.string.menu_input_style_desc) {
            startActivity(Intent(this, InputStyleActivity::class.java))
        }
        item(R.string.menu_user_dict, R.string.menu_user_dict_desc) {
            startActivity(Intent(this, UserDictionaryActivity::class.java))
        }
        item(R.string.menu_licenses, R.string.menu_licenses_desc) {
            startActivity(Intent(this, LicenseActivity::class.java))
        }

        // 画面の明るさ。選んだらすぐ保存し、この画面を作り直して反映する
        root.addView(TextView(this).apply {
            text = getString(R.string.menu_theme)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(4), pad / 2, dp(4), 0)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val current = AppTheme.load(this)
        root.addView(RadioGroup(this).apply {
            AppTheme.entries.forEach { theme ->
                addView(RadioButton(this@SettingsActivity).apply {
                    id = View.generateViewId()
                    text = getString(theme.label)
                    minimumHeight = dp(TOUCH_HEIGHT)
                    isChecked = theme == current
                    setOnClickListener {
                        if (AppTheme.load(this@SettingsActivity) != theme) {
                            AppTheme.save(this@SettingsActivity, theme)
                            recreate()
                        }
                    }
                })
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(TextView(this).apply {
            text = getString(R.string.menu_theme_desc)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(4), 0, dp(4), pad)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        // 画面のキーボード: 押していないキーの上下左右の字、押したキーの上下左右の字の表示と、キーの振動
        root.addView(TextView(this).apply {
            text = getString(R.string.menu_keyboard)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(4), pad / 2, dp(4), 0)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(Switch(this).apply {
            text = getString(R.string.menu_keyboard_all_labels)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(4), 0, dp(4), 0)
            minimumHeight = dp(TOUCH_HEIGHT)
            isChecked = KeyboardPrefs.allLabels(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> KeyboardPrefs.setAllLabels(this@SettingsActivity, on) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(Switch(this).apply {
            text = getString(R.string.menu_keyboard_preview)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(4), 0, dp(4), 0)
            minimumHeight = dp(TOUCH_HEIGHT)
            isChecked = KeyboardPrefs.preview(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> KeyboardPrefs.setPreview(this@SettingsActivity, on) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(Switch(this).apply {
            text = getString(R.string.menu_keyboard_vibrate)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setPadding(dp(4), 0, dp(4), 0)
            minimumHeight = dp(TOUCH_HEIGHT)
            isChecked = KeyboardPrefs.vibrate(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> KeyboardPrefs.setVibrate(this@SettingsActivity, on) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(TextView(this).apply {
            text = getString(R.string.menu_keyboard_desc)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(4), 0, dp(4), pad / 2)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        // 変換の学習: 使うかの切り替えと、覚えた中身を消すボタン
        root.addView(Switch(this).apply {
            text = getString(R.string.menu_learning)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(4), pad / 4, dp(4), 0)
            minimumHeight = dp(TOUCH_HEIGHT)
            isChecked = LearningStore.isEnabled(this@SettingsActivity)
            setOnCheckedChangeListener { _, on -> LearningStore.setEnabled(this@SettingsActivity, on) }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(TextView(this).apply {
            text = getString(R.string.menu_learning_desc)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(4), 0, dp(4), pad / 2)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        item(R.string.menu_learning_reset, R.string.menu_learning_reset_desc) {
            AlertDialog.Builder(this)
                .setMessage(R.string.menu_learning_reset_confirm)
                .setPositiveButton(R.string.menu_learning_reset_ok) { _, _ ->
                    LearningStore.clear(this)
                    Toast.makeText(this, R.string.menu_learning_reset_done, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        root.addView(TextView(this).apply {
            text = getString(R.string.menu_version, BuildConfig.VERSION_NAME)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, pad, 0, 0)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val scroll = ScrollView(this).apply {
            addView(root)
            // 画面の下のシステムバーに重ならないようにする (Android 15 以降は端まで描く)
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars())
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                }
                insets
            }
        }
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
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private companion object {
        /** スイッチとラジオボタンの 1 行の高さ (dp)。押し間違えないよう、指で押しやすい高さにする */
        const val TOUCH_HEIGHT = 48
    }
}
