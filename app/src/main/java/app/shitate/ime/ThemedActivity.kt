package app.shitate.ime

import android.app.Activity
import android.content.Context
import android.content.res.Configuration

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

    override fun onResume() {
        super.onResume()
        if (AppTheme.load(this) != appliedTheme) recreate()
    }

    /** いま暗い表示か */
    protected val isNight: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
}
