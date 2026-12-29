package app.shitate.ime.clip

/**
 * コピーを履歴に残さない欄 (パスワードなど) にいるかと、その欄に入った時刻。Android に依存しない (単体テストで確かめる)。
 *
 * コピーの知らせは、欄を移った後に届くことがある。欄を離れたときに、欄にいた間のコピーを除けるように、入った時刻を持つ。
 */
class ClipSkip {
    /** 残さない欄にいるか */
    var active = false
        private set

    private var since = 0L

    /**
     * 欄が始まった (同じ欄の入力のやり直しでも呼ぶ)。[skip] は残さない欄か、[now] は始まった時刻。
     * 残さない欄を離れたのなら、その欄に入った時刻を返す。残さない欄どうしを移る間は、最初に入った時刻を持ち続ける
     */
    fun start(skip: Boolean, now: Long): Long? {
        val left = if (active && !skip) since else null
        if (skip && !active) since = now
        active = skip
        return left
    }
}
