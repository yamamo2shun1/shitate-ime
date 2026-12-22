package app.shitate.ime

import android.app.Application
import app.shitate.ime.keyboard.KeyboardPrefs

/** 起動したとき、IME や設定の画面がファイルと設定を読む前に、途中で終わったバックアップの復元を元に戻す ([AppFiles])。その後で、前の版に無かった設定の値を決める */
class ShitateApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppFiles.restoreTransaction(this)
        KeyboardPrefs.initFaceLabels(this) {
            packageManager.getPackageInfo(packageName, 0).let { it.lastUpdateTime > it.firstInstallTime }
        }
    }
}
