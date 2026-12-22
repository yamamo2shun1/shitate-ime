package app.shitate.ime

import android.app.Application

/** 起動したとき、IME や設定の画面がファイルと設定を読む前に、途中で終わったバックアップの復元を元に戻す ([AppFiles]) */
class ShitateApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppFiles.restoreTransaction(this)
    }
}
