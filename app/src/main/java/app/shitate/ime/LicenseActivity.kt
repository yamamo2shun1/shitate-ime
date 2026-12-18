package app.shitate.ime

import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.URLSpan
import android.util.TypedValue
import android.view.MenuItem
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView

/**
 * ライセンスの表示。
 *
 * assets/licenses/ の一覧 (アプリに入っているものだけを手で保守する) を出す。
 * markdown の記号は表示せず ([LicenseText])、URL はリンクにする。
 * 一覧の保守のルールは docs/license-notices.md。
 */
class LicenseActivity : ThemedActivity() {

    private lateinit var ui: SettingsUi

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = SettingsUi(this)
        val (scroll, page) = ui.page()
        // 冒頭の要約は角丸のまとまりに入れる
        val intro = ui.group(page).apply {
            setPadding(ui.dp(SettingsUi.ROW_PAD), ui.dp(16), ui.dp(SettingsUi.ROW_PAD), ui.dp(8))
        }
        (intro.layoutParams as LinearLayout.LayoutParams).topMargin = ui.dp(8)
        intro.addView(block(LicenseText.Block(LicenseText.Style.BODY, getString(R.string.license_intro, BuildConfig.VERSION_NAME))))
        val root = ui.column().apply { setPadding(ui.dp(4), 0, ui.dp(4), 0) }
        page.addView(root, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        for ((title, file) in FILES) {
            val text = assets.open("licenses/$file").bufferedReader().use { it.readText() }
            // markdown は見出し・箇条書き・コードブロックに分けて出す。そのほか (Apache-2.0.txt) は書かれたとおり等幅で出す
            val blocks = if (file.endsWith(".md")) LicenseText.parseMarkdown(text)
            else listOf(LicenseText.Block(LicenseText.Style.CODE, text.trimEnd()))
            if (title != null) root.addView(block(LicenseText.Block(LicenseText.Style.TITLE, getString(title))))
            for (b in blocks) root.addView(block(b))
        }

        setContentView(scroll)
        actionBar?.setDisplayHomeAsUpEnabled(true)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) {
            finish()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    /** 塊を 1 つの TextView にする。URL はリンクにする (押すとブラウザで開く) */
    private fun block(b: LicenseText.Block): TextView {
        val pad = dp(16)
        val (size, top, bottom) = when (b.style) {
            LicenseText.Style.TITLE -> Triple(19f, pad * 2, pad / 2)
            LicenseText.Style.HEADING -> Triple(17f, pad * 2, pad / 2)
            LicenseText.Style.SUBHEADING -> Triple(15f, pad, pad / 4)
            LicenseText.Style.BODY -> Triple(14f, 0, pad / 2)
            LicenseText.Style.CODE -> Triple(11f, 0, pad / 2)
        }
        val text = SpannableString(b.text)
        for ((from, to) in LicenseText.urlRanges(b.text)) {
            text.setSpan(URLSpan(b.text.substring(from, to)), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            // 見出しは差し色、コードブロック (ライセンスの文) は角丸の地に置く
            when (b.style) {
                LicenseText.Style.TITLE, LicenseText.Style.HEADING -> setTextColor(getColor(R.color.ui_accent))
                LicenseText.Style.SUBHEADING -> setTextColor(ui.textPrimary)
                else -> setTextColor(ui.textSecondary)
            }
            setLinkTextColor(getColor(R.color.ui_accent))
            typeface = when (b.style) {
                LicenseText.Style.BODY -> Typeface.DEFAULT
                LicenseText.Style.CODE -> Typeface.MONOSPACE
                else -> Typeface.DEFAULT_BOLD
            }
            setPadding(0, top, 0, bottom)
            movementMethod = LinkMovementMethod.getInstance()
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            if (b.style == LicenseText.Style.CODE) {
                background = ui.rounded(getColor(R.color.ui_card), ui.dp(12).toFloat())
                setPadding(ui.dp(12), ui.dp(10), ui.dp(12), ui.dp(10))
                layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = pad / 2 }
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private companion object {
        /** 見出し (markdown は自分の見出しを持つので null) と、assets/licenses/ の中のファイル名 */
        val FILES = listOf<Pair<Int?, String>>(
            null to "THIRD_PARTY_NOTICES.md",
            R.string.license_apache to "Apache-2.0.txt",
        )
    }
}
