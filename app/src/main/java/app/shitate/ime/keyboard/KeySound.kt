package app.shitate.ime.keyboard

import android.content.Context
import android.media.AudioManager

/**
 * 画面のキーボードのキーを押したときの音 (端末のキーの音。[enabled] のときだけ鳴らす)。
 * 音量は端末の既定の音量。マナーモード・サイレントのときは鳴らさない。
 */
class KeySound(context: Context) {
    enum class Kind { STANDARD, DELETE, RETURN, SPACE }

    var enabled: Boolean = false

    private val audio: AudioManager? = context.getSystemService(AudioManager::class.java)

    fun play(kind: Kind = Kind.STANDARD) {
        if (!enabled) return
        val a = audio ?: return
        if (a.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        val effect = when (kind) {
            Kind.STANDARD -> AudioManager.FX_KEYPRESS_STANDARD
            Kind.DELETE -> AudioManager.FX_KEYPRESS_DELETE
            Kind.RETURN -> AudioManager.FX_KEYPRESS_RETURN
            Kind.SPACE -> AudioManager.FX_KEYPRESS_SPACEBAR
        }
        // 音量 -1 は端末の既定の音量 (音量つきで鳴らすと端末の「タッチ操作音」の設定には従わないので、鳴らすかはこの設定で決める)
        a.playSoundEffect(effect, -1f)
    }
}
