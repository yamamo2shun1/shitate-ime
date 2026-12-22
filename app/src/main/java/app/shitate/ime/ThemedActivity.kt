package app.shitate.ime

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast

/**
 * [AppTheme] で選んだ明るさで表示する画面。
 * 選び直されていれば、画面に戻ってきたときに作り直して新しい明るさにする。
 */
abstract class ThemedActivity : Activity() {
    private var appliedTheme = AppTheme.SYSTEM

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        appliedTheme = AppTheme.load(newBase)
        appliedTheme.overrideConfiguration()?.let { applyOverrideConfiguration(it) }
    }

    /** 元の設定が分からない間に開いたか (復元の途中の値を表示しているかもしれない) */
    private var openedWithUnknownSettings = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openedWithUnknownSettings = !AppFiles.settingsKnown(this)
    }

    override fun onResume() {
        super.onResume()
        if (AppTheme.load(this) != appliedTheme) recreate()
    }

    /**
     * 設定を変える [action] をする。できなければ理由を出し、画面をいまの設定で作り直して false。
     * できても、元の設定が分からない間に開いた画面なら、元に戻った値を表示するために作り直して false
     */
    protected fun saveSetting(action: () -> Unit): Boolean = try {
        action()
        if (openedWithUnknownSettings) recreate()
        !openedWithUnknownSettings
    } catch (e: Exception) {
        Toast.makeText(this, getString(R.string.settings_save_failed, e.message), Toast.LENGTH_LONG).show()
        recreate()
        false
    }

    /** いま暗い表示か */
    protected val isNight: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}
