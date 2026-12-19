package app.shitate.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import app.shitate.ime.R
import app.shitate.ime.clip.ClipHistory

/**
 * クリップボードの履歴と定型文の画面 (画面のキーボードの場所に出す)。
 * 上に見出し、真ん中に文の一覧 (押すと入れる、長押しで固定・定型文に登録・削除)、下に戻る・履歴と定型文の切り替え・⌫。
 * 高さは 12 キーの画面と同じ ([gridHeight] で渡す)。
 */
@SuppressLint("ViewConstructor")
class ClipPanelView(context: Context, private val listener: Listener) : LinearLayout(context) {

    interface Listener {
        /** 文を選んだ */
        fun onPick(text: String)

        /** 文字のキーの画面に戻る */
        fun onBack()

        /** ⌫ */
        fun onBackspace()

        /** 履歴の文を固定する・固定をやめる */
        fun onPin(text: String, pinned: Boolean)

        /** 履歴の文を消す */
        fun onRemove(text: String)

        /** 履歴の文を定型文に登録する */
        fun onAddPhrase(text: String)

        /** 定型文の設定の画面を開く */
        fun onEditPhrases()
    }

    var colors: FlickKeyboardView.Colors = FlickKeyboardView.Colors(0, 0, 0, 0, 0, 0, 0, 0)
    var vibrate: Boolean = true

    /** 押したときの音 (鳴らすかは [KeySound.enabled]) */
    var sound: KeySound? = null

    /** クリップボードの履歴 (新しい順) */
    var history: List<ClipHistory.Item> = emptyList()

    /** 定型文 */
    var phrases: List<String> = emptyList()

    /** 履歴を残す設定か (切っていれば、履歴の画面でそう知らせる) */
    var historyEnabled: Boolean = true

    /** 一覧と見出しの高さ (下の段を除く) */
    var gridHeight: Int = 0

    /** 画面の下に空ける高さ (ナビゲーションバーの分と、その上の余白) */
    var bottomInset: Int = 0

    private var phraseTab = false
    private val density = resources.displayMetrics.density

    init {
        orientation = VERTICAL
    }

    /** 履歴 ([showPhrases] = false) か定型文を出す */
    fun show(showPhrases: Boolean) {
        phraseTab = showPhrases
        rebuild()
    }

    /** いまの面を出し直す (中身を変えたとき) */
    fun refresh() = rebuild()

    private fun rebuild() {
        removeAllViews()
        setBackgroundColor(colors.background)
        val headHeight = dp(40)

        // 見出し: 何の一覧か。定型文なら右に「編集」
        val head = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), 0, dp(4), 0)
        }
        head.addView(TextView(context).apply {
            text = context.getString(if (phraseTab) R.string.clip_title_phrases else R.string.clip_title_history)
            setTextColor(colors.hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }, LayoutParams(0, WRAP_CONTENT, 1f))
        if (phraseTab) {
            head.addView(TextView(context).apply {
                text = context.getString(R.string.clip_edit_phrases)
                gravity = Gravity.CENTER
                setTextColor(colors.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(12), 0, dp(12), 0)
                background = rounded(colors.actionKey)
                setOnClickListener {
                    tap(this)
                    listener.onEditPhrases()
                }
            }, LayoutParams(WRAP_CONTENT, dp(32)))
        }
        addView(head, LayoutParams(MATCH_PARENT, headHeight))

        // 文の一覧 (1 行に 1 つ、2 行まで出す)
        val listView = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(6), 0, dp(6), dp(4))
        }
        val texts: List<Pair<String, Boolean>> =
            if (phraseTab) phrases.map { it to false } else history.map { it.text to it.pinned }
        for ((text, pinned) in texts) {
            listView.addView(TextView(context).apply {
                this.text = if (pinned) "📌 " + text.trim() else text.trim()
                setTextColor(colors.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                minHeight = dp(48)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = rounded(colors.key)
                setOnClickListener {
                    tap(this)
                    listener.onPick(text)
                }
                if (!phraseTab) {
                    setOnLongClickListener {
                        tap(this)
                        showMenu(this, text, pinned)
                        true
                    }
                }
            }, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(3), 0, dp(3)) })
        }
        if (texts.isEmpty()) {
            listView.addView(TextView(context).apply {
                text = context.getString(
                    when {
                        phraseTab -> R.string.clip_empty_phrases
                        !historyEnabled -> R.string.clip_history_off
                        else -> R.string.clip_empty_history
                    },
                )
                gravity = Gravity.CENTER
                setTextColor(colors.hint)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(dp(16), dp(24), dp(16), dp(24))
            }, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            addView(listView, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }, LayoutParams(MATCH_PARENT, (gridHeight - headHeight).coerceAtLeast(dp(48))))

        // 下の段: 戻る・履歴・定型文・⌫
        val bottom = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(0, 0, 0, bottomInset)
        }
        fun button(label: String, selected: Boolean, weight: Float, onClick: () -> Unit) {
            bottom.addView(TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(if (selected) colors.accentText else colors.text)
                background = rounded(if (selected) colors.accent else colors.actionKey)
                setOnClickListener {
                    tap(this)
                    onClick()
                }
            }, LayoutParams(0, dp(48), weight).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) })
        }
        button("あいう", false, 1.2f) { listener.onBack() }
        button(context.getString(R.string.clip_tab_history), !phraseTab, 1f) { if (phraseTab) show(false) }
        button(context.getString(R.string.clip_tab_phrases), phraseTab, 1f) { if (!phraseTab) show(true) }
        button("⌫", false, 1f) { listener.onBackspace() }
        addView(bottom, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    /** 履歴の文の長押し: 固定・定型文に登録・削除 */
    private fun showMenu(anchor: View, text: String, pinned: Boolean) {
        PopupMenu(context, anchor).apply {
            menu.add(0, MENU_PIN, 0, if (pinned) R.string.clip_unpin else R.string.clip_pin)
            menu.add(0, MENU_PHRASE, 1, R.string.clip_add_phrase)
            menu.add(0, MENU_REMOVE, 2, R.string.clip_remove)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    MENU_PIN -> listener.onPin(text, !pinned)
                    MENU_PHRASE -> listener.onAddPhrase(text)
                    MENU_REMOVE -> listener.onRemove(text)
                }
                true
            }
        }.show()
    }

    private fun tap(v: View) {
        if (vibrate) v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        sound?.play()
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = 6 * density
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    private companion object {
        const val MENU_PIN = 1
        const val MENU_PHRASE = 2
        const val MENU_REMOVE = 3
    }
}
