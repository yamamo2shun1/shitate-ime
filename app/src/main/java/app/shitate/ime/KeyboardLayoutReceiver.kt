package app.shitate.ime

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 物理キーボードの配列 (res/xml/keyboard_layouts.xml) を Android に知らせるための receiver。
 * Android はマニフェストの meta-data を読むだけなので、受け取っても何もしない。
 *
 * 選んだ配列はこのクラスの名前とも結び付けて覚えられるので、名前とパッケージを変えない (変えると選択が外れる)。
 */
class KeyboardLayoutReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}
