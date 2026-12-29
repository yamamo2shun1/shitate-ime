package app.shitate.ime

import android.app.KeyguardManager
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.inputmethodservice.InputMethodService
import android.inputmethodservice.InputMethodService.Insets
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.UnderlineSpan
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.window.OnBackInvokedDispatcher
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import app.shitate.ime.clip.ClipSkip
import app.shitate.ime.clip.ClipText
import app.shitate.ime.clip.PhraseList
import app.shitate.ime.config.ConfigKind
import app.shitate.ime.config.UserConfig
import app.shitate.ime.config.UserTables
import app.shitate.ime.conversion.AiLearningData
import app.shitate.ime.conversion.BracketPairs
import app.shitate.ime.conversion.CharForm
import app.shitate.ime.conversion.CharForms
import app.shitate.ime.conversion.Conversion
import app.shitate.ime.conversion.CursorWatch
import app.shitate.ime.conversion.FullWidthNumberConverter
import app.shitate.ime.conversion.EmojiTable
import app.shitate.ime.conversion.EnglishWords
import app.shitate.ime.conversion.Learning
import app.shitate.ime.conversion.Predictions
import app.shitate.ime.conversion.Reconversion
import app.shitate.ime.conversion.UnknownWords
import app.shitate.ime.engine.AiLearningSync
import app.shitate.ime.engine.EngineWorker
import app.shitate.ime.engine.KkcEngine
import app.shitate.ime.engine.UnknownWordSync
import app.shitate.ime.keybind.ImeState
import app.shitate.ime.keybind.KeyAction
import app.shitate.ime.keyboard.ClipPanelView
import app.shitate.ime.keyboard.FlickDirection
import app.shitate.ime.keyboard.FlickKeyboardView
import app.shitate.ime.keyboard.FlowLayout
import app.shitate.ime.keyboard.KeyboardLayout
import app.shitate.ime.keyboard.KeyboardFit
import app.shitate.ime.keyboard.KeyboardFrame
import app.shitate.ime.keyboard.KeyboardPrefs
import app.shitate.ime.keyboard.KeySound
import app.shitate.ime.keyboard.LineIconDrawable
import app.shitate.ime.keyboard.PaletteView
import app.shitate.ime.keybind.KeyMap
import app.shitate.ime.keybind.KeyStroke
import app.shitate.ime.keybind.Modifiers
import app.shitate.ime.keybind.PassedKeys
import app.shitate.ime.launcher.LauncherApp
import app.shitate.ime.launcher.LauncherRecent
import app.shitate.ime.launcher.LauncherState
import app.shitate.ime.romaji.InputStyle
import app.shitate.ime.romaji.KanaVariants
import app.shitate.ime.romaji.RomajiComposer
import app.shitate.ime.romaji.RomajiTable
import java.io.IOException
import java.text.Collator
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Shitate IME の本体。
 *
 * - 物理キーボードのキーを [onKeyDown] で受け、キーバインド設定 ([KeyMap]) とローマ字テーブル ([RomajiTable]) で処理する
 * - 変換前の文字列は入力欄に下線つきで出し (setComposingText)、Enter などで確定する
 * - 入力中は読みで始まる語 (予測) を候補の帯に並べ、Tab / ↓ で選んで Enter かタップで確定する
 * - F6〜F10 で読み (変換中は選んでいる文節) をひらがな・カタカナ・半角カタカナ・全角英数・半角英数にする
 * - 確定した文節の表記を覚え ([LearningStore])、次から変換の 1 位・予測の前に出す
 * - 続けて確定した断片を集め ([UnknownWords])、辞書に無い語なら 2 回目でユーザー辞書の「未知語」に登録する ([UnknownWordStore])
 * - ユーザー辞書 ([UserDictionaryStore]) の語を変換エンジンに入れ、読みが一致すれば候補・予測の前に出す
 * - 絵文字・顔文字の表 ([EmojiTable]、assets/emoji_table.tsv) の、読みが一致する分を変換の候補の後ろに足す
 * - 句読点・数字・記号・入力前のスペースの形は設定 ([InputStyleStore]) に従う (Shift+Space はスペースの幅が反対)
 * - 外付けキーボードが無いときは画面のキーボード (12 キーのフリック、英字・数字の面、記号・絵文字の一覧) を出す
 * - 押している修飾キー (Ctrl・Shift・Alt・Meta) と、入っている Caps Lock を候補の帯のモードの横に出す
 * - 確定した文字列が括弧の対だけ (「」など、[BracketPairs]) なら、カーソルをその間に置く
 * - 確定の直後なら確定を取り消して変換中に戻せる ([KeyAction.UNDO_COMMIT])。
 *   選んだ文字列 (選んでいなければ直前に確定した文字列) を再変換できる ([KeyAction.RECONVERT]、読みは [Reconversion])
 * - Space で変換エンジン ([EngineWorker]) が文全体を変換し、文節に分ける ([Conversion])。
 *   ← → で文節を移り、Shift+← → で選んでいる文節を縮める・伸ばす。選んでいる文節の候補を候補の帯に並べ、
 *   Space / Shift+Space で選び、Enter か候補のタップで確定する
 *
 * ローマ字テーブルとキーバインド設定は assets の既定のもの (romaji_default.tsv / keymap_default.tsv) に、
 * アプリの内部領域 (filesDir) に romaji_user.tsv / keymap_user.tsv があればその項目を上書きで足す。
 * ユーザーの表は設定の画面 ([ConfigEditorActivity]) で編集でき、保存されると次の入力欄から読み直す。
 */
class ShitateInputMethodService : InputMethodService() {

    private enum class Mode { KANA, DIRECT }

    private lateinit var keyMap: KeyMap
    private lateinit var composer: RomajiComposer
    private lateinit var engine: EngineWorker

    /** 変換に使う窓口: 全角の数字の読みは半角にしてエンジンに渡し、候補の数字を全角に戻す */
    private val numberConverter: Conversion.Converter by lazy { FullWidthNumberConverter(engine) }

    /**
     * 入力中の予測と文全体の 1 位を引くスレッド (エンジンの結果を待つので、メインスレッドでは引かない)。
     * 打つたびに頼むので、[predictionGen] が変わった (もっと新しい読みを頼んだ) 頼みは引かずに捨てる
     */
    private val predictionExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "predictions") }
    @Volatile private var predictionGen = 0
    private var mode = Mode.KANA

    /** 変換中の状態 (変換していなければ null) */
    private var conversion: Conversion? = null

    /** 確定を取り消すための控え: 確定した文字列と、確定する前の変換の状態 (かなの確定なら null)・読み・学習 */
    private class CommitUndo(
        val text: String,
        val conversion: Conversion?,
        val composer: RomajiComposer.State,
        val learning: Learning.Snapshot?,
        /** AI 学習の番号 ([AiLearningSync.learn])。学んでいなければ null */
        val aiLearned: Long?,
    )

    /** 直前の確定の控え (確定の直後だけ。次のキーで消す) */
    private var lastCommit: CommitUndo? = null

    /** この入力欄で最近確定した文字列 (再変換の読みに使う。メモリの中だけ) */
    private val history = Reconversion()

    /** 入力中の予測の候補 (読みが短い・直接入力のときは空) */
    private var predictions = Predictions.EMPTY

    /** パスワード・数字の欄など、IME で手を加えずにキーをそのまま渡す欄か */
    private var passthrough = false

    /** この入力欄で学習を使うか (設定でオン) と、覚えてよいか (パスワードなどの欄・覚えないでと頼まれた欄では覚えない) */
    private var learningOn = true
    private var learnAllowed = true
    private val mainHandler = Handler(Looper.getMainLooper())
    private val saveLearning = Runnable { saveLearningNow() }

    /** この入力欄で AI 学習を使うか (設定でオン。変換の学習を切っていれば使わない) */
    private var aiOn = false
    private lateinit var aiLearning: AiLearningSync

    /** この入力欄で続けて確定した断片 (組み立てた未知語を覚えるため。メモリの中だけ) と、知らない語かの判定 */
    private val unknownWords = UnknownWords()
    private val cursorWatch = CursorWatch()
    private lateinit var unknownWordSync: UnknownWordSync

    /** 何も打っていないときに、帯の案内の代わりに少しの間出す知らせ */
    private var notice: String? = null
    private val clearNotice = Runnable { showNotice(null) }

    /** onKeyDown で受け取ったキー。対になる onKeyUp もアプリに渡さない */
    private val consumedKeys = HashSet<Int>()

    /** 入力欄が選ばれていないときにアプリへ渡した文字 ([reclaimPassedKeys] で使う) */
    private val passedKeys = PassedKeys()

    private var modeLabel: TextView? = null
    private var modifierLabel: TextView? = null

    /** いま押している修飾キー (キーの知らせのたびに読み直す) */
    private var modifiers = Modifiers.NONE
    private var candidateScroll: HorizontalScrollView? = null
    private var candidateRow: LinearLayout? = null
    private var candidateBar: View? = null

    /**
     * 候補の帯の右端のボタン (真下の画面のキーボードの ⌫ の列と同じ幅)。
     * 候補が無いときは ⚙ (アプリの設定を開く)、候補があるときは ▾ / ▴ (候補の一覧を開く・閉じる)。
     * 外付けキーボードのときは候補の一覧を出せないので、候補があるときは隠す
     */
    private var settingsButton: TextView? = null

    /** 候補の帯の 📋 (入力前に、クリップボードの履歴と定型文を出す) */
    private var clipButton: TextView? = null

    /** 広い画面で、キーボードの横の空いた側に出す欄 ([sideMode]): モード・📋・⚙ の行と、候補を折り返して並べるところ */
    private var sideModeLabel: TextView? = null

    /** ランチャーを開いている間、モードの字の代わりに出す印 (帯・横の欄) */
    private var launcherBadge: View? = null
    private var sideLauncherBadge: View? = null
    private var sideModifierLabel: TextView? = null
    private var sideHint: TextView? = null
    private var sideClipButton: View? = null
    private var sideScroll: ScrollView? = null
    private var sideFlow: FlowLayout? = null

    /**
     * 候補の帯に並べているクリップボードの履歴と定型文 (外付けキーボードの帯の 📋・キーバインド設定の ShowClipboard)。
     * 出していなければ null。矢印・Tab で選び、Enter・数字で入れ、Esc・⌫ でやめる
     */
    private var clipChoices: List<String>? = null
    private var clipIndex = 0

    /** ランチャー (キーバインド設定の ShowLauncher) の状態 */
    private val launcher = LauncherState({ composer.table }, ::isLocked)

    /** 前に読んだ、起動できるアプリの一覧 (名前の順。起動した順には並べておかない) */
    private var launcherApps: List<LauncherApp>? = null

    /** 起動できるアプリの一覧を読むスレッド */
    private val launcherExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "launcher") }

    /** ランチャーを開いている間だけ、キーの入力先にする窓の View (アプリが IME より先にキーを取るのを防ぐ) */
    private var launcherKeyView: View? = null

    /** 隠れていた IME の窓を、ランチャーのために出したか (閉じるときに隠す) */
    private var launcherShowedWindow = false

    /**
     * アプリ (かランチャー) が IME の窓を出すよう頼んでいるか (ランチャーを閉じるときに、窓を隠すかを決める)。
     * 入力欄の無い画面や、欄を選んだまま窓を隠した画面では、帯の View が出ていても Android が窓を隠していることがあるので、
     * View の状態では決められない。アプリを移ったときは隠した知らせ ([onWindowHidden]) が来ないことがあるので、そこでも消す
     */
    private var windowRequested = false

    /** クリップボードのコピーの聞き手 (履歴に残す) */
    private var clipListener: ClipboardManager.OnPrimaryClipChangedListener? = null

    /** コピーを履歴に残さない欄 (パスワードなど) にいるか */
    private val clipSkip = ClipSkip()

    /** 候補の帯の下に空ける高さ (ナビゲーションバーの分。画面のキーボードを出しているときは 0) */
    private var barBottomInset = 0
    /** IME の窓の下端に重なるナビゲーションバーの高さ (帯に届いた最後の値) */
    private var navBottom = 0
    /** 帯の下の余白と設定のボタンの幅を、画面のキーボードを出している形で付けたか (まだ付けていなければ null) */
    private var barSoftApplied: Boolean? = null
    private var inputView: View? = null

    // ---- 画面のキーボード ----

    /** 画面のキーボードの面 (かなのフリック・英字・数字) */
    private enum class SoftPage { KANA, ALPHA, NUMBER }

    private var flickView: FlickKeyboardView? = null

    /** 候補の一覧 (帯の ▾ で、キーボードの場所に候補をすべて並べる) */
    private var candidateList: ScrollView? = null
    private var candidateFlow: FlowLayout? = null
    private var candidatesExpanded = false
    private var paletteView: PaletteView? = null

    /** クリップボードの履歴と定型文の画面 (帯の 📋 で、キーボードの場所に出す) */
    private var clipPanel: ClipPanelView? = null
    private var softPage = SoftPage.KANA

    /** 画面のキーボードの変換中の ↵ で、選んでいる文節までだけを確定するか (設定。上フリックはもう一方の確定) */
    private var enterCommitsSegment = false

    /** 英字の大文字: 0 = 小文字、1 = 次の 1 字だけ大文字、2 = ずっと大文字 */
    private var shift = 0

    /** 画面のキーボードの配置と、記号・絵文字の一覧 (初めて画面のキーボードを出すときに assets から読む) */
    private val keyboardLayout: KeyboardLayout by lazy {
        try {
            assets.open(KEYBOARD_LAYOUT).bufferedReader(Charsets.UTF_8).use { KeyboardLayout.parse(it.readText()) }
        } catch (e: IOException) {
            Log.w(TAG, "画面のキーボードの配置を読めませんでした: $e")
            KeyboardLayout.EMPTY
        }
    }

    override fun onCreate() {
        super.onCreate()
        loadSettings()
        // エンジンを開くのには 1 秒ほどかかるので、IME ができたときに裏で開いておく
        engine = EngineWorker { KkcEngine.open(assets) }.also { it.open() }
        aiLearning = AiLearningSync(engine, object : AiLearningSync.Store {
            override val version get() = AiLearningStore.version
            override fun save(data: AiLearningData): Boolean {
                val saved = AiLearningStore.save(this@ShitateInputMethodService, data)
                // 学んだ中身はログに出さない。デバッグ版でだけ、まとめて書けているかを回数で見る
                if (BuildConfig.DEBUG) Log.d(TAG, "AI 学習: 学んだ ${aiLearning.learned} 回、書いた ${AiLearningStore.writes} 回")
                return saved
            }
            override fun retry() { AiLearningStore.flush(this@ShitateInputMethodService) }
            override fun discard() = AiLearningStore.discardUnsaved()
        })
        unknownWordSync = UnknownWordSync(engine, object : UnknownWordSync.Store {
            override val version get() = LearningStore.version
            override val enabled get() = LearningStore.learnsUnknownWords(this@ShitateInputMethodService)
            override fun learn(word: UnknownWords.Word) = learnUnknownWord(word)
            override fun showNotice(word: UnknownWords.Word) = this@ShitateInputMethodService.showNotice(getString(R.string.unknown_word_added, word.surface))
            override fun hideNotice() = this@ShitateInputMethodService.showNotice(null)
        })
        syncUserDictionary()
        // パスワードなどの欄に入力しているときのコピーは残さない (入力欄が無い画面でのコピーは残す)
        clipListener = ClipHistoryStore.watch(this) { clipSkip.active }
    }

    /** 絵文字・顔文字の表 (初めて変換するときに assets から読む。読めなければ空) */
    private val emojiTable: EmojiTable by lazy {
        try {
            assets.open(EMOJI_TABLE).bufferedReader(Charsets.UTF_8).use { EmojiTable.parse(it.readText()) }
        } catch (e: IOException) {
            Log.w(TAG, "絵文字・顔文字の表を読めませんでした: $e")
            EmojiTable.EMPTY
        }
    }

    /** 英単語の予測に使う一覧 (初めて英字の面で打つときに assets から読む) */
    private val englishWords: EnglishWords by lazy {
        try {
            assets.open(ENGLISH_WORDS).bufferedReader(Charsets.UTF_8).use { EnglishWords.parse(it.readText()) }
        } catch (e: IOException) {
            Log.w(TAG, "英単語の一覧を読めませんでした: $e")
            EnglishWords.EMPTY
        }
    }

    /**
     * 画面のキーボードの英字の面で打っている英単語 (確定前。入力欄には下線付きで出す)。
     * 打つたびに英単語の予測を出し、空白・↵・英字でない字・候補のタップで確定する
     */
    private val alphaWord = StringBuilder()

    /**
     * 外付けキーボードの直接入力で、カーソルの前の打ちかけの英単語 (予測を出しているとき)。
     * 打った字はそのまま入力欄に入れ、予測を選んだらこの英単語を置き換える
     */
    private var directWord = ""

    /** 直前に外付けキーボードの直接入力で英字か ⌫ を打った (次のカーソルの知らせで打ちかけの英単語を読み直す) */
    private var directTyping = false

    /** エンジンに入れたユーザー辞書の版 ([UserDictionaryStore.version]) */
    private var dictionaryVersion = -1

    /** ユーザー辞書が設定の画面で変わっていたら、変換エンジンに入れ直す (裏のスレッドで) */
    private fun syncUserDictionary() {
        // 先に読む: 前に読めなかった辞書を読み直すと、版が変わる
        val dictionary = UserDictionaryStore.get(this)
        if (UserDictionaryStore.version == dictionaryVersion) return
        dictionaryVersion = UserDictionaryStore.version
        engine.setUserWords(dictionary.forms())
    }

    override fun onDestroy() {
        launcher.close()
        launcherCleanup = null
        dropLauncherWindow()
        mainHandler.removeCallbacks(launcherHide)
        launcherExecutor.shutdownNow()
        clipListener?.let { getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(it) }
        mainHandler.removeCallbacks(saveLearning)
        LearningStore.save(this)
        // エンジンを閉じる前に、AI 学習の中身を取り出して書く
        aiLearning.finish()
        unknownWordSync.finish()
        mainHandler.removeCallbacks(clearNotice)
        // 動いている予測に続きの変換を頼ませず、これから届く結果も捨てる
        predictionGen++
        predictionExecutor.shutdownNow()
        engine.close()
        super.onDestroy()
    }

    private val userTables = UserTables(this) { kind, e ->
        Log.w(TAG, "ユーザーの表 (${kind.userFile}) を読めないので、既定の表だけを使います: $e")
    }

    /** ローマ字テーブルとキーバインド設定を、変わっていれば作り直す (既定の表に、ユーザーの表があればその項目を上書きで足す) */
    private fun loadSettings() {
        if (!userTables.refresh()) return
        val table = loadTable(ConfigKind.ROMAJI, RomajiTable::parse) { a, b -> a.overriddenBy(b) }
        keyMap = loadTable(ConfigKind.KEYMAP, KeyMap::parse) { a, b -> a.overriddenBy(b) }
        if (table.errors.isNotEmpty()) Log.w(TAG, "ローマ字テーブルの読めない行: ${table.errors}")
        if (keyMap.errors.isNotEmpty()) Log.w(TAG, "キーバインド設定の読めない行: ${keyMap.errors}")
        composer = RomajiComposer(table)
        Log.i(TAG, "ローマ字テーブル ${table.size} 項目、キーバインド設定 ${keyMap.size} 項目")
    }

    private fun <T> loadTable(kind: ConfigKind, parse: (String) -> T, merge: (T, T) -> T): T {
        val base = parse(UserConfig.readDefault(this, kind))
        val user = userTables.text(kind)
        return if (user.isNotBlank()) merge(base, parse(user)) else base
    }

    // ---- 入力欄の開始と終了 ----

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        // 下の読み直しなどの間のコピーも、この欄に入った後のものとして扱う
        val startedAt = System.currentTimeMillis()
        super.onStartInput(attribute, restarting)
        if (noField()) windowRequested = false
        // 設定の画面でユーザーの表が保存されていたら読み直す (入力中の文字列は下で捨てるので、ここで差し替えてよい)
        loadSettings()
        // 設定で配色・帯の字の大きさを変えていたら、候補の帯を作り直す (外付けキーボードのときも、ここは通る)
        if (appliedBarAppearance != null && appliedBarAppearance != KeyboardPrefs.barAppearanceKey(this, isNight())) {
            setCandidatesView(onCreateCandidatesView())
        }
        syncUserDictionary()
        // 再変換の履歴と確定の控えは、その入力欄の中だけで使う
        if (!restarting) history.clear()
        lastCommit = null
        composer.clear()
        conversion = null
        predictions = Predictions.EMPTY
        consumedKeys.clear()
        passthrough = isPassthrough(attribute)
        // パスワードなどの欄を離れた: 欄にいた間のコピーの知らせが、まだ届いていないことがある
        clipSkip.start(passthrough && !noField(), startedAt)?.let { ClipHistoryStore.leftSkipped(this, it) }
        composer.style = InputStyleStore.load(this)
        learningOn = LearningStore.isEnabled(this)
        learnAllowed = learningOn && !passthrough &&
            (attribute.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0
        // 欄が変わったら空にする。同じ欄の入力のやり直しなら、残っているかを次の確定で確かめる
        if (restarting && learnAllowed) {
            unknownWords.unsure()
        } else {
            unknownWords.clear()
            unknownWordSync.changeField()
        }
        noteWrite()
        aiOn = AiLearningStore.isEnabled(this)
        aiLearning.sync(aiOn) { AiLearningStore.require(this) }
        // 同じ欄の入力のやり直しでは onFinishInput が来ない。パスワードなど手を加えない欄に変わっていたら、ここで閉じる
        if (launcher.isOpen && passthrough && !noField()) closeLauncher()
        // 物理キーボードのときは入力の画面 (ソフトキーボード) が出ないので、候補の帯でモード・変換前の文字列・候補を見せる
        // (広い画面で画面のキーボードを出すときは、帯の代わりに横の欄に出す)
        applyCandidatesShown(force = true)
        updateViews()
        reclaimPassedKeys(attribute)
    }

    override fun onUnbindInput() {
        // 別のアプリに移る: 前のアプリに渡した文字を持ち越さない
        passedKeys.clear()
        windowRequested = false
        super.onUnbindInput()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // 設定で配色・高さを変えていたら、画面のキーボードを作り直す (候補の帯は onStartInput で作り直している)
        if (appliedAppearance != null && appliedAppearance != KeyboardPrefs.appearanceKey(this, isNight())) {
            setInputView(onCreateInputView())
        }
        applyCandidatesShown()
        // 全画面入力の上の部分も、いまの配色で塗り直す (設定で配色を変えた・端末の明るさが変わったとき)
        applyExtractColors()
        // 画面のキーボードの面: パスワード・数字の欄はかなを使わない (数字の欄は数字の面)。それ以外はモードに合わせる
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        // ほかの IME を使っていた間にコピーした最後の 1 件を履歴に拾う (パスワードなどの欄では読まない)
        if (!passthrough) ClipHistoryStore.captureCurrent(this)
        softPage = when {
            passthrough && (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME) -> SoftPage.NUMBER
            passthrough -> if (softPage == SoftPage.KANA) SoftPage.ALPHA else softPage
            mode == Mode.KANA -> SoftPage.KANA
            softPage == SoftPage.KANA -> SoftPage.ALPHA
            else -> softPage
        }
        shift = 0
        flickView?.apply {
            showPreview = KeyboardPrefs.preview(this@ShitateInputMethodService)
            vibrate = KeyboardPrefs.vibrate(this@ShitateInputMethodService)
        }
        keySound.enabled = KeyboardPrefs.sound(this)
        enterCommitsSegment = KeyboardPrefs.enterCommitsSegment(this)
        hidePalette()
        // 外付けキーボードをつないだ・外したときに、候補の帯の下の余白と設定のボタンを付け直す
        candidateBar?.requestApplyInsets()
        // 面が決まったので、帯・横の欄の左の字と案内も合わせる
        updateViews()
    }

    override fun onFinishInput() {
        candidatesExpanded = false
        clipChoices = null
        if (launcher.isOpen) closeLauncher()
        directWord = ""
        directTyping = false
        // 欄を離れたら修飾キーの印を消す (次のキーの知らせで読み直す)
        modifiers = Modifiers.NONE
        // 欄を離れたら、変換前の文字列・選んでいる候補は見えているまま確定扱いにする
        val active = !composer.isEmpty || conversion != null || alphaWord.isNotEmpty()
        if (active) currentInputConnection?.finishComposingText()
        unknownWordSync.request(unknownWords.leave(active, LearningStore.version))
        unknownWordSync.changeField()
        alphaWord.setLength(0)
        composer.clear()
        conversion = null
        predictions = Predictions.EMPTY
        lastCommit = null
        mainHandler.removeCallbacks(saveLearning)
        saveLearningNow()
        super.onFinishInput()
    }

    override fun onUpdateSelection(oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
                                   candidatesStart: Int, candidatesEnd: Int) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // ランチャーを開いた後で、欄のカーソルが動いた (画面をタップしたなど)。準備中のものは、開く前に打った文字の知らせのことがある
        if (launcher.isActive && (oldSelStart != newSelStart || oldSelEnd != newSelEnd)) closeLauncher()
        // 欄が始まる前に、渡した文字が欄に入った知らせが来る
        if (passthrough) passedKeys.moved(oldSelStart, oldSelEnd, newSelStart, newSelEnd)
        // 文字列を選んだ: 次に消すか打つと、選んだ分が消える (何字かは分からない)
        if (newSelStart != newSelEnd) unknownWords.deleted(null)
        // 入力中・変換中にカーソルが変換前の文字列の外へ動いた (画面をタップしたなど): 見えているまま確定扱いにする。
        // 変換前の文字列が無い (candidatesStart < 0) 知らせは見ない: 確定 (commitText) の直後に次の文字を打つと、
        // 確定のときの古い知らせが新しい入力の後に届き、打ちかけの「k」などを確定してしまうため
        val active = !composer.isEmpty || conversion != null || alphaWord.isNotEmpty()
        // 組み立てた語の後で、書いていないのにカーソルが動いた (画面をタップしたなど)
        if (active || candidatesStart >= 0) {
            cursorWatch.composing()
        } else if (cursorWatch.moved(newSelEnd, SystemClock.uptimeMillis())) {
            unknownWords.moved()
        }
        if (active && candidatesStart >= 0 && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)) {
            alphaWord.setLength(0)
            composer.clear()
            conversion = null
            predictions = Predictions.EMPTY
            unknownWords.deleted(null)
            currentInputConnection?.finishComposingText()
            updateViews()
        }
        // 外付けキーボードの直接入力: 英字・⌫ を打った後なら打ちかけの英単語を読み直して予測を出す。
        // それ以外 (タップでカーソルを動かしたなど) で打ちかけの英単語がカーソルの前から無くなったら予測を消す
        if (directTyping || directWord.isNotEmpty()) {
            when {
                newSelStart != newSelEnd -> clearDirectPredictions()
                directTyping -> {
                    directTyping = false
                    refreshDirectPredictions()
                }
                directTrailingWord() != directWord -> clearDirectPredictions()
            }
        }
    }

    /**
     * 全画面入力 (上に、打っている欄の中身を大きく出す) にするか。高さの足りない横画面 (スマートフォン) で画面のキーボードを出すときだけ
     * (アプリの欄がキーボードに隠れないように。Gboard と同じ)。Android の既定と同じく、横画面で、欄が全画面入力を断っていないとき。
     * 外付けキーボードのとき (帯だけ) や、縦画面・高さのある広い画面 (折りたたみを開いたとき) では使わない
     */
    override fun onEvaluateFullscreenMode(): Boolean =
        onEvaluateInputViewShown() && resources.configuration.screenHeightDp < FULLSCREEN_MAX_HEIGHT_DP &&
            super.onEvaluateFullscreenMode()

    /** 全画面入力の上の部分 (欄の写しと「次へ」などのボタン)。[applyExtractColors] で塗る */
    private var extractView: View? = null

    override fun onCreateExtractTextView(): View {
        val v = super.onCreateExtractTextView()
        extractView = v
        applyExtractColors()
        return v
    }

    /**
     * 全画面入力の上の部分を、画面のキーボードの配色で塗る (塗らないと Android の既定の明るい色になる)。
     * 背景はキーボードの背景、字・カーソル・下線・選んだところはキーボードの字と差し色、「次へ」などのボタンは動作のキーの色
     */
    private fun applyExtractColors() {
        val v = extractView ?: return
        val c = keyboardColors
        v.setBackgroundColor(c.background)
        (v.parent as? View)?.setBackgroundColor(c.background)
        (v.findViewById<View>(android.R.id.inputExtractEditText) as? EditText)?.apply {
            setTextColor(c.text)
            setHintTextColor(c.hint)
            backgroundTintList = ColorStateList.valueOf(c.accent)
            highlightColor = (c.accent and 0x00FFFFFF) or 0x66000000
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                textCursorDrawable = GradientDrawable().apply {
                    setColor(c.accent)
                    setSize(dp(2), 0)
                }
            }
        }
        v.findViewById<View>(android.R.id.inputExtractAction)?.let { b ->
            b.backgroundTintList = ColorStateList.valueOf(c.actionKey)
            (b as? TextView)?.setTextColor(c.text)
        }
    }

    /**
     * 広い画面で画面のキーボードを出しているか。このときはキーボードの幅を抑えて片側に寄せ、上の候補の帯の代わりに
     * 反対の側の空いたところ (横の欄) にモード・候補・📋・⚙ を出す ([KeyboardFrame])
     */
    private fun sideMode(): Boolean =
        onEvaluateInputViewShown() && resources.configuration.screenWidthDp >= KeyboardFit.WIDE_MIN_DP

    /** いま候補の帯を出しているか ([applyCandidatesShown] で決めた値。まだ決めていなければ null) */
    private var candidatesShown: Boolean? = null

    /** 候補の帯を出すか: 手を加えない欄と、横の欄を出しているときは出さない (入力欄の無い画面でも、ランチャーを開いていれば出す) */
    private fun wantCandidates(): Boolean = (!passthrough || launcher.isOpen) && !sideMode()

    /** 候補の帯を出すか隠すかを合わせる ([wantCandidates]) */
    private fun applyCandidatesShown(force: Boolean = false) {
        val want = wantCandidates()
        if (!force && want == candidatesShown) return
        candidatesShown = want
        setCandidatesViewShown(want)
        if (want) showCandidatesParent()
    }

    /**
     * 候補の帯の親の領域 (Android の fullscreenArea) が隠れたままなら、出し直す。
     * Android がこの領域を帯に合わせるのは、窓を作り直した (IME の起動・画面の回転など) 後の最初の 1 回だけなので、
     * そのときパスワードの欄などで帯を隠していると、後で帯を出しても親が隠れたままになり、どのアプリでも帯が見えない。
     * [setExtractViewShown] は値が変わったときだけ領域の表示を合わせ直すので、false → true と続けて呼んで必ず 1 回は変える。
     * 公開の仕様は全画面入力のときのもので、全画面入力でないときにも帯に合わせ直されるのは Android の内部の実装に依る
     * (全画面入力のときは、この領域の表示は Android に任せる。抜けるときに帯に合わせ直される)
     */
    private fun showCandidatesParent() {
        if (isFullscreenMode) return
        if (candidateBar?.isShown == true) return   // 親まで含めて見えている
        setExtractViewShown(false)
        setExtractViewShown(true)
    }

    /**
     * 入力欄が IME を出すよう求めたときに、窓を出すか。既定では、外付けキーボードがあって画面のキーボードを出さないときは出さない。
     * それだと、画面のキーボードを出したまま外付けキーボードをつないだときに窓ごと閉じ、候補の帯も消えるので、
     * 外付けキーボードのときも窓を出す (画面のキーボードは出さず、帯だけを出す。パスワードなどの欄では帯を出さないので既定のまま)
     */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        val show = (!onEvaluateInputViewShown() && (!passthrough || launcher.isOpen)) || super.onShowInputRequested(flags, configChange)
        if (show) windowRequested = true
        return show
    }

    override fun onWindowShown() {
        super.onWindowShown()
        if (launcher.isOpen) addLauncherKeyWindow(retry = false)
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        windowRequested = false
        // 準備中なら、まだ出していないだけかもしれないので、時間切れを待つ
        if (launcher.isActive) closeLauncher()
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        // 外付けキーボードをつないだ・外した、画面を回したときに、候補の帯と横の欄のどちらを出すかを合わせ直す
        if (candidatesShown != null && wantCandidates() != candidatesShown) mainHandler.post { applyCandidatesShown() }
        // 全画面入力のときは既定のまま (上の打っている欄と「次へ」などのボタンもタッチできるように)
        if (isFullscreenMode) return
        // 候補の帯を出しているときは、アプリの画面を帯の上端までにする (画面のキーボードのときも、帯だけのときも)。
        // 候補の帯だけを出しているとき (物理キーボード) は、帯の全体をタッチできるようにし、アプリの画面を帯の上までにする。
        // 既定のままだと、IME が描くナビゲーションバーの帯しかタッチを受けず、候補をタップできない
        // (isInputViewShown は物理キーボードで入力の画面が出ていないときも true を返すので、画面そのものを見る)
        val bar = candidateBar ?: return
        if (!bar.isShown) return
        // 画面のキーボードを出した・閉じた (外付けキーボードをつないだ・外した) ときに、帯の下の余白と設定のボタンを付け直す
        // (画面のキーボードが出たかどうかを知らせる呼び出しは無いので、窓を並べ直すたびに呼ばれるここで見る)
        if (softKeyboardShown() != barSoftApplied) bar.post { applyBarForKeyboard() }
        val loc = IntArray(2)
        bar.getLocationInWindow(loc)
        // アプリの画面を帯の上端までにする (既定のままだと帯がアプリの下端のボタンなどに重なる)。
        // 画面のキーボードを出しているときも同じ: 既定ではキーボードの上端までしか上げず、帯が入力欄や送信ボタンに重なる
        outInsets.contentTopInsets = loc[1]
        outInsets.visibleTopInsets = loc[1]
        if (inputView?.isShown == true) {
            // 帯とキーボードの全体 (帯の上端から下) をタッチできるようにする
            outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE
            return
        }
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(loc[0], loc[1], loc[0] + bar.width, loc[1] + bar.height)
    }

    private fun isPassthrough(info: EditorInfo): Boolean {
        val type = info.inputType
        if (type == InputType.TYPE_NULL) return true   // 端末アプリなど、キーをそのまま受けたい欄
        val cls = type and InputType.TYPE_MASK_CLASS
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> true
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            else -> false
        }
    }

    // ---- 物理キー ----

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        trackModifiers(event, up = false)
        // ランチャーを開いているとき: キーを受ける窓がフォーカスを得る前のキーは、ここに届く (アプリには渡さない)
        if (launcher.isOpen && !KeyEvent.isModifierKey(keyCode)) {
            launcherKey(keyCode, event)
            consumedKeys.add(keyCode)
            return true
        }
        if (noField() && launcherStroke(event)) {
            showLauncher()
            consumedKeys.add(keyCode)
            return true
        }
        if (passthrough || currentInputConnection == null || KeyEvent.isModifierKey(keyCode)) {
            notePassedKey(keyCode, event)
            return super.onKeyDown(keyCode, event)
        }
        // 帯にクリップボードの履歴と定型文を並べているとき: 選ぶキーはここで受ける (ほかのキーなら閉じて続ける)
        if (clipChoices != null && clipKey(keyCode, event)) {
            consumedKeys.add(keyCode)
            return true
        }
        // 画面のキーボードの英字の面で打ちかけの英単語は、外付けキーボードのキーが来たら確定する
        if (alphaWord.isNotEmpty()) commitAlphaWord(null)
        val state = currentState()
        val action = keyMap.lookup(state, KeyStroke.from(event), KeyStroke.symbolFrom(event))
        // 確定の取り消しは確定の直後だけ: ほかのキーを押したら控えを消す (確定するキーなら、下で新しい控えを作る)
        val undo = lastCommit
        lastCommit = null
        if (action != null) {
            if (action == KeyAction.UNDO_COMMIT) lastCommit = undo
            if (perform(state, action) || insertSpace(state, event)) {
                consumedKeys.add(keyCode)
                return true
            }
            return passKey(state, keyCode, event)
        }
        if (insertSpace(state, event)) {
            consumedKeys.add(keyCode)
            return true
        }
        if (mode == Mode.KANA && !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed) {
            // キーボードの配列 (US / JIS) に合わせた文字。Shift も含めて KeyCharacterMap に任せる
            val ch = event.getUnicodeChar(event.metaState)
            if (ch in 0x21..0x7e) {
                // 変換中・予測を選んでいるときに文字を打ったら、選んでいる候補を確定してから次の入力を始める
                if (conversion != null) commitConversion() else if (predictions.selected != null) commitComposing()
                lastCommit = null
                composer.input(ch.toChar())
                updateComposing()
                consumedKeys.add(keyCode)
                return true
            }
        }
        if (state == ImeState.COMPOSITION || state == ImeState.CONVERSION) {
            // 入力中・変換中は、キーバインド設定に無いキーもアプリに渡さない (変換前の文字列が崩れないように)
            consumedKeys.add(keyCode)
            return true
        }
        return passKey(state, keyCode, event)
    }

    /** 入力欄が無いときにアプリへ渡す、かな入力の文字を控える ([reclaimPassedKeys] で使う)。ほかのキーなら控えを捨てる */
    private fun notePassedKey(keyCode: Int, event: KeyEvent) {
        if (KeyEvent.isModifierKey(keyCode)) return
        val info = currentInputEditorInfo
        val ch = event.getUnicodeChar(event.metaState)
        val kana = info != null && info.inputType == InputType.TYPE_NULL && mode == Mode.KANA &&
            !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed && ch in 0x21..0x7e &&
            keyMap.lookup(ImeState.PRECOMPOSITION, KeyStroke.from(event), KeyStroke.symbolFrom(event)) == null
        if (kana) passedKeys.add(ch.toChar(), info.packageName, SystemClock.uptimeMillis()) else passedKeys.clear()
    }

    /**
     * カーソルの無い画面から打ち始めたとき: 欄が選ばれる前にアプリへ渡し、そのまま欄に入った文字を、変換前の文字列として受け直す。
     * 欄に入ったと確かめられないとき ([PassedKeys.take]) は、欄を変えない。
     * 欄の文字は消さず、入っている範囲をそのまま変換前の文字列にする (途中で失敗しても、打った文字が消えないように)
     */
    private fun reclaimPassedKeys(info: EditorInfo) {
        if (info.inputType == InputType.TYPE_NULL) {
            // 文字の欄が始まる前に、欄の無い始まりが挟まることがあるので、同じアプリなら残す
            passedKeys.keepFor(info.packageName)
            return
        }
        val ic = currentInputConnection
        if (passthrough || mode != Mode.KANA || ic == null) {
            passedKeys.clear()
            return
        }
        val cursor = info.initialSelStart
        val text = passedKeys.take(info.packageName, cursor, info.initialSelEnd, SystemClock.uptimeMillis()) {
            readBeforeCursor(ic, it)
        } ?: return
        ic.beginBatchEdit()
        try {
            if (ic.setComposingRegion(cursor - text.length, cursor)) {
                text.forEach { composer.input(it) }
                updateComposing()
            }
        } finally {
            ic.endBatchEdit()
        }
    }

    /**
     * カーソルの前の [length] 文字を、カーソルの位置と一緒に読む (別々に読むと、間にアプリが欄を書き換えたときに食い違う)。
     * getSurroundingText で位置が分からない欄 (offset が -1。Compose の欄など) は、欄の全体を読む getExtractedText で読み直す
     */
    private fun readBeforeCursor(ic: InputConnection, length: Int): PassedKeys.Before? {
        val near = ic.getSurroundingText(length, 0, 0) ?: return null
        if (near.offset >= 0) return PassedKeys.Before.of(near.text, near.offset, near.selectionStart, near.selectionEnd, length)
        val all = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return null
        return PassedKeys.Before.of(all.text, all.startOffset, all.selectionStart, all.selectionEnd, length)
    }

    /** キーをアプリに渡す。直接入力なら、英単語の予測のために打ったキーを見ておく */
    private fun passKey(state: ImeState, keyCode: Int, event: KeyEvent): Boolean {
        if (state == ImeState.DIRECT) noteDirectKey(keyCode, event)
        noteWrite()
        when {
            keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> beforeEnter()
            keyCode in CURSOR_KEYS -> unknownWords.clear()
            keyCode == KeyEvent.KEYCODE_DEL && event.hasNoModifiers() -> unknownWords.deleted(1)
            // Ctrl+⌫・Delete (カーソルの後ろを消す)・切り取り・元に戻すなど、集めた語から何字消えるか分からないキー
            keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_FORWARD_DEL || keyCode == KeyEvent.KEYCODE_CUT ||
                ((event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) && !KeyEvent.isModifierKey(keyCode)) -> unknownWords.deleted(null)
            else -> unknownWords.unsure()
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        trackModifiers(event, up = true)
        if (consumedKeys.remove(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    /**
     * かな入力の入力前の Space (と、再変換するものが無かった Shift+Space): 設定が全角なら全角のスペースを入れる
     * (Shift なら幅が反対)。半角のときは false (キーをアプリに渡し、アプリが半角のスペースを入れる)
     */
    private fun insertSpace(state: ImeState, event: KeyEvent): Boolean {
        if (state != ImeState.PRECOMPOSITION || event.keyCode != KeyEvent.KEYCODE_SPACE) return false
        if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
        val space = composer.style.space(event.isShiftPressed)
        if (space != InputStyle.FULL_SPACE) return false
        insertText(currentInputConnection ?: return false, space)
        return true
    }

    /** キーの知らせから修飾キーの状態を読み、変わっていれば帯の印を直す (キーはこれまでどおりに処理する) */
    private fun trackModifiers(event: KeyEvent, up: Boolean) {
        val m = Modifiers.from(event.metaState, event.keyCode, up)
        if (m == modifiers) return
        modifiers = m
        updateModifierLabel()
    }

    private fun updateModifierLabel() {
        for (label in listOfNotNull(modifierLabel, sideModifierLabel)) {
            label.text = modifiers.labels.joinToString(" ")
            label.visibility = if (modifiers.isEmpty) View.GONE else View.VISIBLE
        }
    }

    private fun currentState(): ImeState = when {
        mode == Mode.DIRECT -> ImeState.DIRECT
        conversion != null -> ImeState.CONVERSION
        composer.isEmpty -> ImeState.PRECOMPOSITION
        else -> ImeState.COMPOSITION
    }

    /** キーの動作をする。動作に当たるものが無くてキーをアプリに渡すときは false (再変換・確定の取り消し) */
    private fun perform(state: ImeState, action: KeyAction): Boolean {
        // 直接入力の英単語の予測: 出ているときだけ選ぶ・入れる (出ていない・選んでいなければキーをアプリに渡す)
        if (state == ImeState.DIRECT &&
            (action == KeyAction.COMMIT || action == KeyAction.NEXT_CANDIDATE || action == KeyAction.PREV_CANDIDATE)
        ) {
            return directPredictionKey(action)
        }
        val converting = state == ImeState.CONVERSION
        when (action) {
            KeyAction.COMMIT -> if (converting) commitConversion() else commitComposing()
            KeyAction.COMMIT_SEGMENT -> if (converting) commitSegment()
            KeyAction.CONVERT -> when (state) {
                ImeState.COMPOSITION -> {
                    // 予測を選んでいたら読みに戻してから変換する
                    if (predictions.selected != null) {
                        predictions.clearSelection()
                        showComposing()
                    }
                    startConversion()
                }
                ImeState.CONVERSION -> moveCandidate(+1)
                else -> Unit
            }
            KeyAction.NEXT_CANDIDATE -> if (converting) moveCandidate(+1) else movePrediction(+1)
            KeyAction.PREV_CANDIDATE -> if (converting) moveCandidate(-1) else movePrediction(-1)
            KeyAction.NEXT_CANDIDATE_PAGE -> conversion?.let { it.nextPage(); showConversion() }
            KeyAction.PREV_CANDIDATE_PAGE -> conversion?.let { it.prevPage(); showConversion() }
            KeyAction.FOCUS_LEFT -> conversion?.let { if (it.focusLeft()) showConversion() }
            KeyAction.FOCUS_RIGHT -> conversion?.let { if (it.focusRight()) showConversion() }
            KeyAction.SHRINK_SEGMENT -> conversion?.let { if (it.shrink()) showConversion() }
            KeyAction.EXTEND_SEGMENT -> conversion?.let { if (it.extend()) showConversion() }
            KeyAction.BACKSPACE -> if (converting) {
                cancelConversion()
            } else if (predictions.selected != null) {
                // 予測を選んでいるときは、選ぶのをやめて読みに戻る
                predictions.clearSelection()
                showComposing()
            } else {
                composer.backspace()
                updateComposing()
            }
            KeyAction.CANCEL -> if (converting) {
                cancelConversion()
            } else if (predictions.selected != null) {
                predictions.clearSelection()
                showComposing()
            } else {
                composer.clear()
                updateComposing()
            }
            KeyAction.TO_HIRAGANA -> changeForm(state, CharForm.HIRAGANA)
            KeyAction.TO_KATAKANA -> changeForm(state, CharForm.KATAKANA)
            KeyAction.TO_HALF_KATAKANA -> changeForm(state, CharForm.HALF_KATAKANA)
            KeyAction.TO_FULL_ALNUM -> changeForm(state, CharForm.FULL_ALNUM)
            KeyAction.TO_HALF_ALNUM -> changeForm(state, CharForm.HALF_ALNUM)
            KeyAction.TO_HALF -> changeForm(state, CharForm.HALF)
            KeyAction.TOGGLE_MODE -> setMode(if (mode == Mode.KANA) Mode.DIRECT else Mode.KANA)
            KeyAction.KANA_MODE -> setMode(Mode.KANA)
            KeyAction.DIRECT_MODE -> setMode(Mode.DIRECT)
            // 入力前だけの動作。直接入力ではキーをアプリに渡し、入力中・変換中は何もしない
            KeyAction.RECONVERT -> when (state) {
                ImeState.PRECOMPOSITION -> return reconvert()
                ImeState.DIRECT -> return false
                else -> Unit
            }
            KeyAction.UNDO_COMMIT -> when (state) {
                ImeState.PRECOMPOSITION -> return undoCommit()
                ImeState.DIRECT -> return false
                else -> Unit
            }
            KeyAction.SHOW_CLIPBOARD -> when (state) {
                ImeState.PRECOMPOSITION, ImeState.DIRECT -> showClipChoices()
                else -> Unit
            }
            KeyAction.SHOW_LAUNCHER -> when (state) {
                ImeState.PRECOMPOSITION, ImeState.DIRECT -> showLauncher()
                else -> Unit
            }
            // UNBIND は KeyMap.lookup が返さない
            KeyAction.NONE, KeyAction.UNBIND -> Unit
        }
        return true
    }

    private fun setMode(m: Mode) {
        if (m == mode) return
        passedKeys.clear()
        clearDirectPredictions()
        if (alphaWord.isNotEmpty()) commitAlphaWord(null)
        if (conversion != null) commitConversion() else if (!composer.isEmpty) commitComposing()
        // モードを変えるときの確定は取り消せない (取り消すとモードと状態が食い違う)
        lastCommit = null
        mode = m
        updateViews()
    }

    // ---- 変換 ----

    /** 変換の左右の文脈: カーソルの前 (入力欄に出ている変換前の文字列 [shownLength] 字を除く) と後ろの文 */
    private fun conversionContext(ic: InputConnection, shownLength: Int): Pair<String, String> {
        val before = ic.getTextBeforeCursor(LEFT_CONTEXT + shownLength, 0)?.toString().orEmpty()
        val left = before.dropLast(shownLength).takeLast(LEFT_CONTEXT)
        val right = ic.getTextAfterCursor(RIGHT_CONTEXT, 0)?.toString().orEmpty()
        return left to right
    }

    /** 変換前の文字列を変換エンジンで変換して文節に分け、1 位の候補を入力欄に出す */
    private fun startConversion(form: CharForm? = null) {
        val ic = currentInputConnection ?: return
        // 入力欄に出ている変換前の文字列の長さ (左の文脈から除くため)。pending をかなにしきる前に測る
        val shownLength = composer.display.length
        composer.flushPending()
        val reading = composer.kana
        if (reading.isEmpty()) {
            updateComposing()
            return
        }
        val (left, right) = conversionContext(ic, shownLength)
        conversion = if (form == null) {
            Conversion.start(numberConverter, left, reading, right, composer.keys, composer.spanEnd, learningOrNull(),
                UserDictionaryStore.get(this), emojiTable, aiOn)
        } else {
            // F6〜F10: 読み全体を 1 つの文節にして、その字の種類で出す (Space で漢字の候補も選べる)
            Conversion.single(numberConverter, left, reading, right, CharForms.apply(form, reading, composer.keys, reading),
                composer.keys, composer.spanEnd, learningOrNull(), UserDictionaryStore.get(this), emojiTable, aiOn)
        }
        showConversion()
    }

    /**
     * F6〜F10: 入力中なら読み全体を、変換中なら選んでいる文節を [form] の字にする。
     * 英数は打ったキーから作り、続けて押すと大文字・頭だけ大文字に変わる
     */
    private fun changeForm(state: ImeState, form: CharForm) {
        when (state) {
            ImeState.COMPOSITION -> {
                // 予測を選んでいたら読みに戻してから (左の文脈から除く長さを合わせるため)
                if (predictions.selected != null) {
                    predictions.clearSelection()
                    showComposing()
                }
                startConversion(form)
            }
            ImeState.CONVERSION -> {
                val c = conversion ?: return
                val seg = c.focused
                c.setFocusedText(CharForms.apply(form, seg.reading, c.focusedKeys(), seg.current))
                showConversion()
            }
            else -> Unit
        }
    }

    private fun moveCandidate(delta: Int) {
        val c = conversion ?: return
        if (delta > 0) c.next() else c.prev()
        showConversion()
    }

    /** 変換中の文字列を入力欄に出す (全体に下線、選んでいる文節に背景の色)。選んでいる文節の候補を帯に並べる */
    private fun showConversion() {
        val c = conversion ?: return
        c.loadFocused()
        val text = SpannableString(c.text)
        text.setSpan(UnderlineSpan(), 0, text.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        if (c.segments.size > 1) {
            text.setSpan(BackgroundColorSpan(SELECTED_COLOR), c.focusStart, c.focusEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        currentInputConnection?.setComposingText(text, 1)
        updateViews()
    }

    /** 学習を使うときの覚えた中身 (使わなければ null) */
    private fun learningOrNull(): Learning? = if (learningOn) LearningStore.get(this) else null

    /**
     * 確定で覚えるときの覚えた中身 (覚えないときは null)。
     * 1 回の確定では 1 度だけ取り、覚えるものを決める・控える・覚えるのに同じものを使う (途中でファイルを読めるようになっても食い違わないように)
     */
    private fun learningToRecord(): Learning? = if (learnAllowed) LearningStore.get(this) else null

    /** [records] を [l] に覚える ([l] が、ファイルを読めなかったときの仮の空なら覚えない) */
    private fun learn(l: Learning?, records: List<Pair<String, String>>) {
        if (l == null || records.isEmpty()) return
        val day = Learning.today()
        if (LearningStore.update(l) { for ((reading, surface) in records) it.record(reading, surface, day) }) scheduleSaveLearning()
    }

    /**
     * [commit] で入力先に確定し、できたときだけ、確定した文節から AI 学習で学ぶ (待たずに戻る)。取り消すときの番号を返す (学ばないなら null)。
     * [left] は確定した文字列の左の文。覚えてはいけない欄では学ばない
     */
    private fun commitAndLearnAi(left: String, segments: List<Conversion.Segment>, boundaryChanged: Boolean, commit: () -> Boolean): Long? {
        val record = if (aiOn && learnAllowed) Conversion.aiRecord(segments, boundaryChanged) else null
        return aiLearning.commitAndLearn(record?.let { (reading, text) ->
            AiLearningSync.Record(left.takeLast(EngineWorker.LEFT_CONTEXT), reading, text)
        }, commit)?.also { scheduleSaveLearning() }
    }

    // ---- 組み立てた未知語 ----

    /**
     * 確定した文節 [segments] を、組み立てた語の断片として集める。[c] は確定した変換 (左右の文)、[done] は入力先に書けたか。
     * 覚えてはいけない欄と、設定を切っているときは集めない
     */
    private fun collectUnknownWords(c: Conversion, segments: List<Conversion.Segment>, done: Boolean) {
        noteWrite()
        if (!learnAllowed || !LearningStore.learnsUnknownWords(this)) {
            unknownWords.clear()
            return
        }
        unknownWordSync.request(unknownWords.commit(c.leftContext, c.rightContext, segments, LearningStore.version, done))
    }

    /** 入力欄に書いた・キーをアプリに渡した。この後に届くカーソルの位置の知らせを、書いた分とみなす */
    private fun noteWrite() = cursorWatch.wrote(SystemClock.uptimeMillis())

    /** Enter をアプリに渡す前: 組み立てた語が、いまカーソルの前に残っている分だけを数える (欄を送ると、後からは確かめられない) */
    private fun beforeEnter() {
        if (unknownWords.isEmpty) return
        val ic = currentInputConnection
        val before = ic?.getTextBeforeCursor(UnknownWords.WINDOW, 0)?.toString().orEmpty()
        // 右の字も見る: カーソルを語の途中に動かしただけなら、右に残りがある (拡張漢字は 2 つで 1 字)
        val after = ic?.getTextAfterCursor(2, 0)?.toString()
        unknownWordSync.request(unknownWords.enter(before, after, LearningStore.version))
    }

    /** 変換しない文字列をそのまま入れる (組み立てた語の切れ目になる) */
    private fun insertText(ic: InputConnection, text: String) {
        unknownWords.plain(text, ic.commitText(text, 1))
        noteWrite()
    }

    /** 知らない語 [word] を組み立てた: 数えるか登録し、登録したら変換エンジンにも入れて true */
    private fun learnUnknownWord(word: UnknownWords.Word): Boolean {
        if (!UnknownWordStore.learn(this, word.reading, word.surface)) return false
        syncUserDictionary()
        return true
    }

    /**
     * 帯の案内に [text] を [NOTICE_MS] の間出す (null なら消す)。
     * Toast は、通知を許していないアプリからは前面でないと出ない (IME は前面とみなされない)
     */
    private fun showNotice(text: String?) {
        mainHandler.removeCallbacks(clearNotice)
        if (text == null && notice == null) return
        notice = text
        updateViews()
        if (text != null) mainHandler.postDelayed(clearNotice, NOTICE_MS)
    }

    private fun saveLearningNow() {
        LearningStore.save(this)
        aiLearning.save()
    }

    /** 少し待ってから学習を保存する */
    private fun scheduleSaveLearning() {
        mainHandler.removeCallbacks(saveLearning)
        mainHandler.postDelayed(saveLearning, SAVE_DELAY_MS)
    }

    /** 文節ごとに選んでいる候補をつないで確定する */
    private fun commitConversion() {
        val c = conversion ?: return
        val l = learningToRecord()
        // 選び直した文節 (と、もう覚えている読みの文節) の表記、その頭の語の表記、変えた文節の区切り
        val boundaries = c.boundaryChanges()
        val records = l?.let { Conversion.learningRecords(c.segments, boundaries, it) }.orEmpty()
        // 確定を取り消したときに戻せるように、覚える前の中身を控える (AI 学習の控えはエンジンが取る)
        val before = composer.save()
        val snapshot = l?.snapshot(records.map { it.first })
        learn(l, records)
        // 書けたかは commit の結果で見る (AI 学習の番号は、書けても学ばなければ null)
        var done = false
        val aiLearned = commitAndLearnAi(c.leftContext, c.segments, boundaries.isNotEmpty()) {
            done = currentInputConnection?.let { commitPlacingCursor(it, c.text) } ?: false
            done
        }
        collectUnknownWords(c, c.segments, done)
        history.record(c.segments.map { Reconversion.Piece(it.reading, it.current) })
        lastCommit = CommitUndo(c.text, c, before, snapshot, aiLearned)
        conversion = null
        composer.clear()
        predictions = Predictions.EMPTY
        updateViews()
    }

    /** 先頭から選んでいる文節までを確定し、残りは変換中のまま続ける (残りが無ければ全体を確定する) */
    private fun commitSegment() {
        val c = conversion ?: return
        val split = c.splitAtFocus()
        val rest = split.rest
        if (rest == null) {
            commitConversion()
            return
        }
        val ic = currentInputConnection ?: return
        val l = learningToRecord()
        learn(l, l?.let { Conversion.learningRecords(split.segments, split.boundaries, it) }.orEmpty())
        ic.beginBatchEdit()
        var done = false
        commitAndLearnAi(c.leftContext, split.segments, split.boundaries.isNotEmpty()) {
            done = ic.commitText(split.committed, 1)
            done
        }
        collectUnknownWords(c, split.segments, done)
        history.record(split.segments.map { Reconversion.Piece(it.reading, it.current) })
        conversion = rest
        // 変換をやめたときに残りの読みへ戻れるように、確定した分を読みからも除く
        composer.dropKana(split.readingLength)
        showConversion()
        ic.endBatchEdit()
    }

    /** 変換をやめて読み (変換前の文字列) に戻る */
    private fun cancelConversion() {
        conversion = null
        updateComposing()
    }

    // ---- 入力欄への反映 ----

    /** 変換前の文字列が変わった: 入力欄に出し直し、予測を引き直す */
    private fun updateComposing() {
        predictions.clearSelection()
        showComposing()
        requestPredictions()
    }

    /** 入力欄に変換前の文字列 (予測を選んでいればその候補) を出す */
    private fun showComposing() {
        val ic = currentInputConnection ?: return
        val text = predictions.selected ?: composer.display
        if (text.isEmpty()) {
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } else {
            ic.setComposingText(text, 1)
        }
        updateViews()
    }

    /**
     * 読みで始まる語と、読み全体を文として変換した 1 位を引く (待たずに戻り、結果が来たら帯に並べる)。
     * 帯は 文全体の 1 位、覚えた語、ユーザー辞書の語、辞書の語 の順。
     * 結果が来るまでは前の予測を出しておく (打つたびに帯が消えてちらつかないように)。
     * ローマ字を打ちかけ (読みが変わらない) のときは引き直さず、前の候補を残す
     */
    private fun requestPredictions(force: Boolean = false) {
        val prefix = composer.kana
        if (mode != Mode.KANA || conversion != null || prefix.length < Predictions.MIN_PREFIX || !engine.isReady) {
            if (!predictions.isEmpty) {
                predictions = Predictions.EMPTY
                updateViews()
            }
            return
        }
        if (!force && prefix == predictions.prefix) return
        val ic = currentInputConnection ?: return
        val (left, right) = conversionContext(ic, composer.display.length)
        val keys = composer.keys
        val spanEnd = composer.spanEnd
        val converter = numberConverter
        val worker = engine
        // 覚えた区切りは裏のスレッドで当てる (Learning は読み書きを順番にするので、裏から読んでよい)
        val learning = learningOrNull()
        val ai = aiOn
        val gen = ++predictionGen
        try {
            predictionExecutor.execute {
                // もっと新しい読みを頼んでいたら引かない (速く打ったときに古い頼みが溜まらないように)
                if (gen != predictionGen) return@execute
                val items = worker.completeNow(prefix, MAX_PREDICTIONS)
                if (gen != predictionGen) return@execute
                val phrases = Conversion.phrasesFor(converter, left, prefix, right, keys, spanEnd, learning)
                mainHandler.post {
                    // 結果が来るまでに読みが変わった・変換を始めた・確定した: 捨てる
                    if (gen != predictionGen || conversion != null || composer.kana != prefix) return@post
                    val dictionary = UserDictionaryStore.get(this)
                    // 文全体の 1 位 (変換キーを押したときの 1 位と同じ)。読みのまま (ひらがな) なら出さない
                    val sentence = Conversion.previewText(prefix, phrases, learning, dictionary, ai)
                    // 覚えた語、ユーザー辞書の語の順に前に出す (読みが打った読みで始まるもの)
                    val learned = learning?.completions(prefix, MAX_LEARNED_PREDICTIONS).orEmpty()
                    val user = dictionary.completions(prefix, MAX_USER_PREDICTIONS)
                    predictions = Predictions.build(prefix, listOf(sentence) + learned + user + items, MAX_PREDICTIONS)
                    updateViews()
                }
            }
        } catch (_: RejectedExecutionException) {
            // 閉じた後 (IME の終わり) は何もしない
        }
    }

    /** 予測の候補を選ぶ (入力欄にもその候補を出す) */
    private fun movePrediction(delta: Int) {
        if (predictions.isEmpty) return
        if (delta > 0) predictions.next() else predictions.prev()
        showComposing()
    }

    /** 変換前の文字列を確定する (予測を選んでいればその候補を確定する) */
    private fun commitComposing() {
        val ic = currentInputConnection ?: return
        val before = composer.save()
        val selected = predictions.selected
        val text = if (selected != null) selected.also { composer.clear() } else composer.commit()
        predictions = Predictions.EMPTY
        if (text.isEmpty()) {
            ic.setComposingText("", 1)
            ic.finishComposingText()
        } else {
            unknownWords.plain(text, commitPlacingCursor(ic, text))
            noteWrite()
            lastCommit = CommitUndo(text, null, before, null, null)
        }
        updateViews()
    }

    /**
     * [text] を確定する。括弧の対だけ (「」など) なら、カーソルをその間に置く。
     * カーソルの位置が分からない欄では動かさない (確定した文字列の後ろのまま)。
     * 確定できたら true (入力先との接続が切れていれば false)
     */
    private fun commitPlacingCursor(ic: InputConnection, text: String): Boolean {
        if (!ic.commitText(text, 1)) return false
        if (!BracketPairs.isPair(text)) return true
        if (ic.getTextBeforeCursor(text.length, 0)?.toString() != text) return true
        val extracted = ic.getExtractedText(ExtractedTextRequest(), 0) ?: return true
        if (extracted.selectionStart < text.length || extracted.selectionStart != extracted.selectionEnd) return true
        val inside = extracted.startOffset + extracted.selectionStart - 1
        ic.setSelection(inside, inside)
        return true
    }

    // ---- 確定の取り消しと再変換 ----

    /**
     * 確定の直後なら、確定した文字列を消して、確定する前の変換中 (かなの確定なら入力中) に戻す。覚えた分も戻す。
     * カーソルの前が確定した文字列でない (直後でない) ときは false (キーをアプリに渡す)。
     * 括弧の対を確定してカーソルを間に置いたときは、両側の括弧を消す
     */
    private fun undoCommit(): Boolean {
        val u = lastCommit ?: return false
        lastCommit = null
        val ic = currentInputConnection ?: return false
        val before = ic.getTextBeforeCursor(u.text.length, 0)?.toString().orEmpty()
        if (!ic.getSelectedText(0).isNullOrEmpty()) return false
        when {
            before == u.text -> {
                ic.deleteSurroundingText(u.text.length, 0)
                unknownWords.deleted(UnknownWords.length(u.text))
            }
            BracketPairs.isInside(u.text, before, ic.getTextAfterCursor(1, 0)?.toString().orEmpty()) -> {
                ic.deleteSurroundingText(1, 1)
                unknownWords.deleted(1)
            }
            else -> return false
        }
        noteWrite()
        composer.restore(u.composer)
        u.learning?.let { if (LearningStore.restore(it)) scheduleSaveLearning() }
        u.aiLearned?.let {
            aiLearning.undo(it)
            scheduleSaveLearning()
        }
        if (u.conversion != null) {
            history.removeLast()
            conversion = u.conversion
            showConversion()
        } else {
            updateComposing()
        }
        return true
    }

    /**
     * 再変換: 選んでいる文字列 (選んでいなければ、カーソルの前の直前に確定した文字列か、カーソルを囲む直前に確定した括弧の対)
     * を読みにして変換し直す。
     * 選んでいるのに読みが分からなければ知らせてキーは渡さない。選んでいなくて対象が無ければ false (キーをアプリに渡す)
     */
    private fun reconvert(): Boolean {
        val ic = currentInputConnection ?: return false
        val selected = ic.getSelectedText(0)?.toString().orEmpty()
        val reading: String
        if (selected.isNotEmpty()) {
            reading = history.readingOf(selected) ?: run {
                Toast.makeText(this, R.string.reconvert_unknown, Toast.LENGTH_LONG).show()
                return true
            }
            // 選んでいる文字列は、変換前の文字列を出すと置き換わる
            unknownWords.deleted(null)
        } else {
            val before = ic.getTextBeforeCursor(RECONVERT_LOOKBACK, 0)?.toString().orEmpty()
            val last = history.lastBefore(before)
            if (last != null) {
                reading = last.reading
                ic.deleteSurroundingText(last.surface.length, 0)
                unknownWords.deleted(UnknownWords.length(last.surface))
            } else {
                val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
                reading = history.lastAround(before, after)?.reading ?: return false
                ic.deleteSurroundingText(1, 1)
                unknownWords.deleted(1)
            }
        }
        noteWrite()
        composer.setKana(reading)
        predictions = Predictions.EMPTY
        showComposing()
        startConversion()
        return true
    }

    // ---- 画面 ----

    /** 候補の帯 (物理キーボードのときも出る): モードと、案内か候補の並び。画面のキーボードのときは右端に設定のボタン */
    override fun onCreateCandidatesView(): View {
        appliedBarAppearance = KeyboardPrefs.barAppearanceKey(this, isNight())
        barTextScale = KeyboardPrefs.barTextPercent(this) / 100f
        val pad = dp(8)
        // 候補の帯の窓は既定で透明なので、背景を塗る (塗らないと後ろのアプリの画面に文字が重なって読みにくい)
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(pad, pad / 2, pad, pad / 2)
            setBackgroundColor(colors.background)
        }
        modeLabel = TextView(this).apply {
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, barSp(18f))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, pad, 0)
        }
        candidateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // 帯の高さを、候補を並べたときの高さにそろえる (入力前の案内のときや、候補がまだ無いときに帯が低くならないように)
            val probe = candidateChip(0, "あ", false) {}
            probe.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            minimumHeight = probe.measuredHeight
        }
        candidateScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(candidateRow, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        }
        // 押している修飾キーの印 (何も押していなければ隠す)
        modifierLabel = TextView(this).apply {
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, barSp(14f))
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            setPadding(pad / 2, pad / 4, pad / 2, pad / 4)
            setBackgroundColor(SELECTED_COLOR)
            visibility = View.GONE
        }
        bar.addView(modeLabel, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        launcherBadge = createLauncherBadge().also { bar.addView(it) }
        bar.addView(modifierLabel, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = pad })
        bar.addView(candidateScroll, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        settingsButton = TextView(this).apply {
            contentDescription = getString(R.string.key_settings)
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            setOnClickListener { if (hasCandidates()) toggleCandidateList() else openSettings() }
        }
        clipButton = TextView(this).apply {
            contentDescription = getString(R.string.clip_button)
            background = LineIconDrawable(LineIconDrawable.Kind.CLIPBOARD, colors.text, dp(ICON_SIZE), dp(ICON_STROKE) / 1f)
            setOnClickListener { toggleClip() }
        }
        bar.addView(clipButton, LinearLayout.LayoutParams(dp(BAR_BUTTON_WIDTH), MATCH_PARENT))
        bar.addView(settingsButton, LinearLayout.LayoutParams(dp(BAR_BUTTON_WIDTH), MATCH_PARENT))
        // 帯の幅が変わったら、設定のボタンの幅を合わせ直す ([applySettingsButtonWidth])
        bar.addOnLayoutChangeListener { _, l, _, r, _, ol, _, or, _ ->
            if (r - l != or - ol) applySettingsButtonWidth()
        }
        // IME の窓の下端にはシステムのナビゲーションバー (戻る・入力方法の切り替えのボタン) が重なるので、その分だけ上げる。
        // ジェスチャーナビゲーションでは navigationBars がジェスチャーの帯の高さしか返さず、
        // IME が描くボタンの帯 (候補をタップしようとして押してしまう) は tappableElement の方に入る
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            bar.setOnApplyWindowInsetsListener { v, insets ->
                navBottom = navigationBottom(insets)
                applyBarForKeyboard()
                insets
            }
        }
        candidateBar = bar
        updateSettingsButton()
        updateViews()
        return bar
    }

    /**
     * 画面のキーボードを、いま実際に出しているか。外付けキーボードを外した直後は、画面のキーボードを使える
     * ([onEvaluateInputViewShown] が true) が、入力欄をタップするまで帯だけを出していることがあるので、出ているかも見る
     */
    private fun softKeyboardShown(): Boolean = onEvaluateInputViewShown() && isInputViewShown

    /**
     * 帯の下の余白と設定のボタンの幅を、画面のキーボードを出しているかに合わせる。
     * 画面のキーボードを出しているときは、キーボードの方が下端 (ナビゲーションバー) の分を空ける。
     * 出していないときは、帯の下にナビゲーションバーの分を空け、帯が戻る・入力方法の切り替えのボタンに重ならないようにする
     */
    private fun applyBarForKeyboard() {
        val soft = softKeyboardShown()
        val changed = soft != barSoftApplied
        barSoftApplied = soft
        barBottomInset = if (soft) 0 else navBottom
        applySettingsButtonWidth()
        applyBarPadding()
        // 左の字と案内は、画面のキーボードを出しているかで変わる ([shownPage])。
        // [updateViews] からもここに来るので、変わったときだけ描き直す
        if (changed) candidateBar?.post { updateViews() }
    }

    /**
     * 設定のボタンの幅。画面のキーボードを出しているときは、真下の ⌫ の列と同じ幅にして ⌫ の真上に置く
     * (帯とキーボードは同じ幅。画面の端から離し、⌫ と横にずれて押し間違えないように)。
     * 外付けキーボードのときは下に ⌫ が無いので、📋 と同じ幅に詰める
     */
    private fun applySettingsButtonWidth() {
        val bar = candidateBar ?: return
        val button = settingsButton ?: return
        val w = if (softKeyboardShown()) {
            if (bar.width == 0) return   // 幅が決まったら、帯の幅の変化で呼び直される
            FlickKeyboardView.sideColumnWidth(KeyboardFit.contentWidth(bar.width, resources.displayMetrics.density))
        } else {
            dp(BAR_BUTTON_WIDTH)
        }
        if (button.layoutParams.width != w) {
            button.layoutParams = button.layoutParams.apply { width = w }
            bar.post { button.requestLayout() }
        }
    }

    /** 帯の右端の 📋 と ⚙ / ▾ を、いまの状態に合わせる (外付けキーボードのときは ▾ を出さない) */
    private fun updateSettingsButton() {
        // 📋 は何も打っていないときだけ (パスワードなどの欄では出さない)
        clipButton?.visibility = if (canShowClip()) View.VISIBLE else View.GONE
        sideClipButton?.visibility = if (canShowClip()) View.VISIBLE else View.INVISIBLE
        val button = settingsButton ?: return
        val soft = softKeyboardShown()
        button.visibility = if (soft || (!hasCandidates() && !launcher.isActive)) View.VISIBLE else View.GONE
        applyBarForKeyboard()
        val candidates = soft && hasCandidates()
        // ▾ / ▴ は文字だと下に寄るので、三角を描いてボタンの真ん中 (隣の候補の文字と同じ高さ) に置く
        button.text = ""
        button.background = if (candidates) {
            TriangleDrawable(colors.text, up = candidatesExpanded, dp(14), dp(9))
        } else {
            LineIconDrawable(LineIconDrawable.Kind.GEAR, colors.text, dp(ICON_SIZE), dp(ICON_STROKE) / 1f)
        }
        button.contentDescription = getString(
            when {
                !candidates -> R.string.key_settings
                candidatesExpanded -> R.string.key_close_candidates
                else -> R.string.key_open_candidates
            },
        )
        applyBarPadding()
    }

    /** 真ん中に塗りつぶしの三角 (幅 [w]、高さ [h]) を描く。[up] なら上向き (▴)、でなければ下向き (▾) */
    private class TriangleDrawable(color: Int, private val up: Boolean, private val w: Int, private val h: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        private val path = Path()

        override fun draw(canvas: Canvas) {
            val cx = bounds.exactCenterX()
            val cy = bounds.exactCenterY()
            val top = cy - h / 2f
            val bottom = cy + h / 2f
            path.reset()
            if (up) {
                path.moveTo(cx, top)
                path.lineTo(cx + w / 2f, bottom)
                path.lineTo(cx - w / 2f, bottom)
            } else {
                path.moveTo(cx - w / 2f, top)
                path.lineTo(cx + w / 2f, top)
                path.lineTo(cx, bottom)
            }
            path.close()
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** 帯に候補が並んでいるか (変換中か、入力中・英単語を打っている途中で予測があるとき) */
    private fun hasCandidates(): Boolean =
        conversion != null || ((!composer.isEmpty || alphaWord.isNotEmpty() || directWord.isNotEmpty()) && !predictions.isEmpty)

    /** 英字の面の候補を、打ちかけの英単語で作り直す: 打った字の大文字の形 (goo → Goo・GOO)、英単語の予測の順 */
    private fun updateAlphaPredictions() {
        val typed = alphaWord.toString()
        if (typed.isEmpty()) {
            predictions = Predictions.EMPTY
            return
        }
        predictions = englishPredictions(typed, EnglishWords.caseForms(typed))
    }

    /**
     * 打ちかけの英単語 [typed] の予測: 覚えた英単語、英単語の一覧 (よく使う順) の順。大文字は打った字に合わせる。
     * [head] は予測の前に置く候補 (予測の数の上限には数えない)
     */
    private fun englishPredictions(typed: String, head: List<String> = emptyList()): Predictions {
        val lower = typed.lowercase()
        val learned = learningOrNull()?.completions(EnglishWords.LEARNING_PREFIX + lower, MAX_LEARNED_PREDICTIONS).orEmpty()
        val words = englishWords.complete(lower, MAX_PREDICTIONS)
        return Predictions.build(typed, head + (learned + words).map { EnglishWords.applyCase(typed, it) }, head.size + MAX_PREDICTIONS)
    }

    // ---- 外付けキーボードの直接入力の英単語の予測 ----

    /** 直接入力で英単語の予測を出す欄か (外付けキーボードのとき。パスワードなどの欄・文字の欄でないものは出さない) */
    private fun directPredictionsAllowed(): Boolean =
        mode == Mode.DIRECT && !passthrough && !onEvaluateInputViewShown() &&
            (currentInputEditorInfo?.inputType ?: InputType.TYPE_NULL) != InputType.TYPE_NULL

    /** アプリに渡す直接入力のキーを見る: 英字・⌫ なら次のカーソルの知らせで読み直し、それ以外なら英単語の終わり */
    private fun noteDirectKey(keyCode: Int, event: KeyEvent) {
        val plain = !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
        val ch = event.getUnicodeChar(event.metaState)
        val typing = plain && (keyCode == KeyEvent.KEYCODE_DEL || (ch > 0 && EnglishWords.isWordChar(ch.toChar(), inWord = true)))
        if (typing) {
            directTyping = directPredictionsAllowed()
            return
        }
        directTyping = false
        // 空白・記号・Enter などで打ち終えた英単語は覚える (矢印などで離れただけなら覚えない)
        if (directWord.isNotEmpty() && plain && (ch > 0 || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            learnEnglish(directWord)
        }
        clearDirectPredictions()
    }

    /** カーソルの前の打ちかけの英単語 (読めなければ null) */
    private fun directTrailingWord(): String? {
        val before = currentInputConnection?.getTextBeforeCursor(DIRECT_WORD_CONTEXT, 0)?.toString() ?: return null
        val word = EnglishWords.trailingWord(before) ?: return null
        // 読んだ分が全部英字なら、もっと前から続く長い語かもしれないので出さない
        return word.takeIf { it.length < DIRECT_WORD_CONTEXT }
    }

    /** カーソルの前の打ちかけの英単語を読み直して、予測を出す */
    private fun refreshDirectPredictions() {
        val word = if (directPredictionsAllowed()) directTrailingWord() else null
        if (word == null) {
            clearDirectPredictions()
            return
        }
        directWord = word
        predictions = englishPredictions(word)
        updateViews()
    }

    private fun clearDirectPredictions() {
        directTyping = false
        if (directWord.isEmpty()) return
        directWord = ""
        predictions = Predictions.EMPTY
        updateViews()
    }

    /** 直接入力の Tab / Shift+Tab / Enter: 予測が出ていれば選ぶ・入れる。受けなければ false (キーをアプリに渡す) */
    private fun directPredictionKey(action: KeyAction): Boolean {
        if (directWord.isEmpty() || predictions.isEmpty) return false
        when (action) {
            KeyAction.NEXT_CANDIDATE -> predictions.next()
            KeyAction.PREV_CANDIDATE -> predictions.prev()
            else -> {
                if (predictions.selected == null) return false
                pickDirect(predictions.index)
                return true
            }
        }
        updateViews()
        return true
    }

    /** 直接入力の予測の候補 [i] で、カーソルの前の打ちかけの英単語を置き換え、空白を足す。入れた英単語は覚える */
    private fun pickDirect(i: Int) {
        val word = predictions.items.getOrNull(i) ?: return
        val ic = currentInputConnection ?: return
        val typed = directWord
        // 打ちかけの英単語がまだカーソルの前にあるときだけ置き換える (ずれていたら読み直す)
        if (ic.getTextBeforeCursor(typed.length, 0)?.toString() != typed) {
            refreshDirectPredictions()
            return
        }
        ic.beginBatchEdit()
        ic.deleteSurroundingText(typed.length, 0)
        unknownWords.unsure()
        insertText(ic, "$word ")
        ic.endBatchEdit()
        learnEnglish(word)
        clearDirectPredictions()
    }

    /** 打ちかけの英単語を確定する ([word] が null でなければ、その予測の候補で確定する)。確定した英単語は学習で覚える */
    private fun commitAlphaWord(word: String?) {
        val text = word ?: alphaWord.toString()
        alphaWord.setLength(0)
        predictions = Predictions.EMPTY
        val ic = currentInputConnection
        if (text.isEmpty()) ic?.finishComposingText() else ic?.let { insertText(it, text) }
        learnEnglish(text)
        updateViews()
    }

    /** 確定した英単語を覚える (2 字以上で、英字とアポストロフィだけのもの)。読みは「en:」と小文字の英単語 */
    private fun learnEnglish(word: String) {
        if (!learnAllowed || word.length < 2) return
        if (!word.withIndex().all { (i, c) -> EnglishWords.isWordChar(c, i > 0) }) return
        learn(learningToRecord(), listOf(EnglishWords.LEARNING_PREFIX + word.lowercase() to word))
    }

    /** 予測の候補を押した: その候補で確定する (英単語なら、確定して空白を入れる) */
    private fun pickPrediction(i: Int) {
        if (directWord.isNotEmpty()) {
            pickDirect(i)
            return
        }
        if (alphaWord.isNotEmpty()) {
            val word = predictions.items.getOrNull(i) ?: return
            commitAlphaWord(word)
            currentInputConnection?.let { insertText(it, " ") }
            return
        }
        predictions.select(i)
        commitComposing()
    }

    private fun toggleCandidateList() {
        candidatesExpanded = !candidatesExpanded
        updateViews()
    }

    // ---- 覚えた候補を忘れる ----

    /** 帯・一覧の候補 [i] ([text]) の長押し: 覚えた候補なら「忘れる」を出す (覚えていない候補なら何も出さない) */
    private fun showForgetMenu(anchor: View, i: Int, text: String) {
        if (!isLearnedCandidate(i, text)) return
        PopupMenu(this, anchor).apply {
            menu.add(getString(R.string.forget_candidate, text))
            setOnMenuItemClickListener {
                forgetCandidate(i, text)
                true
            }
            show()
        }
    }

    /** 帯の候補 [i] ([text]) が、学習で覚えたものか */
    private fun isLearnedCandidate(i: Int, text: String): Boolean {
        val l = learningOrNull() ?: return false
        conversion?.let { return it.focused.candidates.getOrNull(i) == text && it.isLearned(i) }
        val english = englishTyping()
        return if (english != null) l.hasCompletion(EnglishWords.LEARNING_PREFIX + english.lowercase(), text, ignoreCase = true)
        else predictions.items.getOrNull(i) == text && l.hasCompletion(predictions.prefix, text)
    }

    /** 打ちかけの英単語 (英字の面か、外付けキーボードの直接入力。無ければ null) */
    private fun englishTyping(): String? = when {
        alphaWord.isNotEmpty() -> alphaWord.toString()
        directWord.isNotEmpty() -> directWord
        else -> null
    }

    /** [action] をする。できなければ理由 ([message] の文) を出す */
    private fun orToast(message: Int, action: () -> Unit) {
        try {
            action()
        } catch (e: java.io.IOException) {
            Toast.makeText(this, getString(message, e.message), Toast.LENGTH_LONG).show()
        }
    }

    /** 帯の候補 [i] ([text]) を学習から忘れ、候補を並べ直す。忘れられなければ理由を出し、何も変えない */
    private fun forgetCandidate(i: Int, text: String) = orToast(R.string.menu_clear_failed) {
        if (learningOn) forgetAndShow(i, text)
    }

    private fun forgetAndShow(i: Int, text: String) {
        val c = conversion
        if (c != null) {
            if (c.focused.candidates.getOrNull(i) != text || !LearningStore.forget(this) { c.forget(i) }) return
            learningChanged()
            showConversion()
            return
        }
        val english = englishTyping()
        if (english != null) {
            if (!LearningStore.forget(this) { it.forgetCompletion(EnglishWords.LEARNING_PREFIX + english.lowercase(), text, ignoreCase = true) }) return
            learningChanged()
            if (alphaWord.isNotEmpty()) {
                updateAlphaPredictions()
                updateViews()
            } else {
                refreshDirectPredictions()
            }
            return
        }
        if (!LearningStore.forget(this) { it.forgetCompletion(predictions.prefix, text) }) return
        learningChanged()
        // いまの帯から除き、候補を選んでいなければ読みで引き直す (エンジン・辞書にもある語なら、その順の位置に戻る)
        predictions = predictions.without(text)
        showComposing()
        if (predictions.selected == null) requestPredictions(force = true)
    }

    /** 学習の中身を変えた (少し待ってから保存する) */
    private fun learningChanged() {
        LearningStore.markDirty()
        scheduleSaveLearning()
    }

    /**
     * 候補の一覧を、いまの候補で作り直す (開いているとき)。候補が無くなったら閉じる。
     * 一覧の候補を押したら、帯の候補を押したときと同じに確定して一覧を閉じる
     */
    private fun updateCandidateList() {
        val list = candidateList ?: return
        val flow = candidateFlow ?: return
        if (!hasCandidates() || !onEvaluateInputViewShown() || sideMode()) candidatesExpanded = false
        if (!candidatesExpanded) {
            if (list.visibility != View.GONE) {
                list.visibility = View.GONE
                flow.removeAllViews()
                if (paletteView?.visibility != View.VISIBLE && clipPanel?.visibility != View.VISIBLE) flickView?.visibility = View.VISIBLE
            }
            return
        }
        flow.removeAllViews()
        val c = conversion
        var selectedView: View? = null
        if (c != null) {
            val seg = c.focused
            seg.candidates.forEachIndexed { i, text ->
                val chip = candidateChip(i, text, i == seg.index, { v -> showForgetMenu(v, i, text) }) {
                    candidatesExpanded = false
                    conversion?.select(i)
                    commitSegment()
                }
                flow.addView(chip)
                if (i == seg.index) selectedView = chip
            }
        } else {
            predictions.items.forEachIndexed { i, text ->
                val chip = candidateChip(i, text, i == predictions.index, { v -> showForgetMenu(v, i, text) }) {
                    candidatesExpanded = false
                    pickPrediction(i)
                }
                flow.addView(chip)
                if (i == predictions.index) selectedView = chip
            }
        }
        // 一覧の候補は指で押しやすい大きさにする
        for (i in 0 until flow.childCount) {
            (flow.getChildAt(i) as TextView).apply {
                minHeight = dp(52)
                minWidth = dp(56)
                gravity = Gravity.CENTER
            }
        }
        paletteView?.visibility = View.GONE
        clipPanel?.visibility = View.GONE
        // 一覧の高さはキーボードと同じにする (キーボードは見えないだけで場所を取ったまま)
        val h = flickView?.height?.takeIf { it > 0 } ?: dp(KEYBOARD_FALLBACK_HEIGHT)
        if (list.layoutParams.height != h) list.layoutParams = list.layoutParams.apply { height = h }
        flickView?.visibility = View.INVISIBLE
        list.visibility = View.VISIBLE
        // 選んでいる候補が見えるように送る (はじめは先頭)
        val sel = selectedView
        list.post { list.scrollTo(0, if (sel == null) 0 else maxOf(0, sel.top - dp(52))) }
    }

    /** 候補の帯の余白。設定のボタンを出しているときは右端を空けない (ボタンを ⌫ の列にそろえる) */
    private fun applyBarPadding() {
        val bar = candidateBar ?: return
        val pad = dp(8)
        val end = if (settingsButton?.visibility == View.VISIBLE) 0 else pad
        bar.setPaddingRelative(pad, pad / 2, end, pad / 2 + barBottomInset)
    }

    /** アプリの設定を開く (入力中・変換中なら確定してから、キーボードを閉じて開く) */
    private fun openSettings() {
        closeLauncher()
        if (alphaWord.isNotEmpty()) commitAlphaWord(null)
        if (conversion != null) commitConversion() else if (!composer.isEmpty) commitComposing()
        lastCommit = null
        requestHideSelf(0)
        startActivity(
            Intent(this, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }

    /** 画面のキーボード (外付けキーボードが無いとき): 12 キーのフリックの画面と、記号・絵文字の一覧を重ねて、片方を出す */
    override fun onCreateInputView(): View {
        val c = keyboardColors
        appliedAppearance = KeyboardPrefs.appearanceKey(this, isNight())
        val flick = FlickKeyboardView(this, flickListener).apply {
            colors = c
            // 設定の高さに、縦の空きが少ない画面 (スマートフォンの横画面) で低くする分を掛ける
            heightScale = KeyboardPrefs.heightPercent(this@ShitateInputMethodService) / 100f *
                KeyboardFit.heightFit(resources.configuration.screenHeightDp, FlickKeyboardView.STANDARD_ROWS_HEIGHT_DP)
            enterScale = KeyboardPrefs.enterWidthPercent(this@ShitateInputMethodService) / 100f
            showPreview = KeyboardPrefs.preview(this@ShitateInputMethodService)
            vibrate = KeyboardPrefs.vibrate(this@ShitateInputMethodService)
            sound = keySound
        }
        val palette = PaletteView(this, keyboardLayout, paletteListener).apply {
            colors = c
            sound = keySound
            visibility = View.GONE
        }
        val clip = ClipPanelView(this, clipPanelListener).apply {
            colors = c
            sound = keySound
            visibility = View.GONE
        }
        flick.bottomInset = dp(KEYBOARD_BOTTOM_GAP)
        palette.bottomInset = dp(KEYBOARD_BOTTOM_GAP)
        clip.bottomInset = dp(KEYBOARD_BOTTOM_GAP)
        // 広い画面 (横画面・折りたたみを開いたとき) では、キーボードの幅を抑えて設定の側に寄せる
        val root = KeyboardFrame(this).apply {
            setBackgroundColor(c.background)
            side = KeyboardPrefs.side(this@ShitateInputMethodService)
        }
        root.addView(flick, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(palette, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(clip, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        // 候補の一覧: キーボードの場所に重ねる。高さは開くときにキーボードの高さに決める
        // (MATCH_PARENT や WRAP_CONTENT だと、候補が多いときに一覧が伸びて画面全体を覆ってしまう)
        val flow = FlowLayout(this)
        val list = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            setBackgroundColor(c.background)
            visibility = View.GONE
            addView(flow, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        root.addView(list, FrameLayout.LayoutParams(MATCH_PARENT, 0))
        // 広い画面で、キーボードの横の空いた側に出す欄 (狭い画面では枠が隠す)
        val side = createSidePanel()
        root.addView(side, FrameLayout.LayoutParams(0, 0))
        root.sidePanel = side
        // IME の窓の下端に重なるナビゲーションバーの分だけ、キーボードの下を空ける (候補の帯と同じ理由)。
        // さらに余白を足し、一番下の段のキー (↵ など) とナビゲーションバーの入力方法の切り替えボタンを離す
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            root.setOnApplyWindowInsetsListener { _, insets ->
                val bottom = navigationBottom(insets) + dp(KEYBOARD_BOTTOM_GAP)
                flick.bottomInset = bottom
                palette.bottomInset = bottom
                clip.bottomInset = bottom
                flow.setPadding(0, 0, 0, bottom)
                side.setPadding(side.paddingLeft, side.paddingTop, side.paddingRight, bottom)
                insets
            }
        }
        flickView = flick
        paletteView = palette
        clipPanel = clip
        candidateList = list
        candidateFlow = flow
        flow.setPadding(0, 0, 0, dp(KEYBOARD_BOTTOM_GAP))
        side.setPadding(side.paddingLeft, side.paddingTop, side.paddingRight, dp(KEYBOARD_BOTTOM_GAP))
        inputView = root
        refreshKeyboard()
        return root
    }

    /** IME の窓の下端に重なるナビゲーションバー (ジェスチャーの帯・ボタンの帯) の高さ */
    private fun navigationBottom(insets: WindowInsets): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            maxOf(
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom,
                insets.getInsets(WindowInsets.Type.tappableElement()).bottom,
            )
        } else {
            0
        }

    /** 画面のキーボードの面と、動作のキーの字を、いまの状態に合わせる */
    private fun refreshKeyboard() {
        val v = flickView ?: return
        // 外付けキーボードでモードを変えた後など、モードと面が食い違っていたら合わせる
        // (数字の面は、かな入力なら読みに入れ、直接入力ならそのまま入れるので、どちらのモードでもよい)
        if (!passthrough) {
            if (mode == Mode.KANA && softPage == SoftPage.ALPHA) softPage = SoftPage.KANA
            else if (mode == Mode.DIRECT && softPage == SoftPage.KANA) softPage = SoftPage.ALPHA
        }
        val face = when (softPage) {
            SoftPage.KANA -> KeyboardLayout.KANA
            SoftPage.ALPHA -> KeyboardLayout.ALPHA
            SoftPage.NUMBER -> KeyboardLayout.NUMBER
        }
        v.keys = keyboardLayout.flick[face].orEmpty()
        v.keyLabels = KeyboardPrefs.keyLabels(this, face)
        v.groupLabels = softPage == SoftPage.ALPHA
        v.upperCase = softPage == SoftPage.ALPHA && shift > 0
        v.caseLabel = when (shift) {
            1 -> FlickKeyboardView.CASE_ONCE
            2 -> FlickKeyboardView.CASE_LOCK
            else -> FlickKeyboardView.CASE_OFF
        }
        // 上に払うと、ずっと大文字を入れる・切る
        v.caseUpLabel = if (shift == 2) FlickKeyboardView.CASE_UNLOCK else FlickKeyboardView.CASE_LOCK
        val state = softState()
        v.labels = FlickKeyboardView.ActionLabels(
            space = when (state) {
                ImeState.COMPOSITION -> getString(R.string.key_convert)
                ImeState.CONVERSION -> getString(R.string.key_next_candidate)
                else -> getString(R.string.key_space)
            },
            enter = when {
                state == ImeState.COMPOSITION || state == ImeState.CONVERSION || alphaWord.isNotEmpty() -> getString(R.string.key_commit)
                else -> enterLabel()
            },
            undoEnabled = state == ImeState.PRECOMPOSITION && lastCommit != null,
            hints = buildMap {
                if (state == ImeState.CONVERSION) {
                    put(FlickKeyboardView.ActionKey.LEFT, FlickDirection.DOWN to getString(R.string.key_shrink))
                    put(FlickKeyboardView.ActionKey.RIGHT, FlickDirection.UP to getString(R.string.key_extend))
                    // ↵ の上: 設定で選ばなかった方の確定
                    val other = if (enterCommitsSegment) R.string.key_commit_all else R.string.key_commit_segment
                    put(FlickKeyboardView.ActionKey.ENTER, FlickDirection.UP to getString(other))
                }
                // かなの面の「あa1」の上: 入力中の読みを残したまま数字の面へ
                if (!passthrough && softPage == SoftPage.KANA) {
                    put(FlickKeyboardView.ActionKey.MODE, FlickDirection.UP to getString(R.string.key_number_page))
                }
            },
        )
    }

    /** 画面のキーボードから見た状態 (パスワード・数字の欄は直接入力と同じ) */
    private fun softState(): ImeState = if (passthrough) ImeState.DIRECT else currentState()

    /** 入力前の ↵ に出す字 (入力欄が求める動作: 検索・送信など) */
    private fun enterLabel(): String {
        val info = currentInputEditorInfo ?: return "↵"
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return "↵"
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> getString(R.string.key_search)
            EditorInfo.IME_ACTION_SEND -> getString(R.string.key_send)
            EditorInfo.IME_ACTION_GO -> getString(R.string.key_go)
            EditorInfo.IME_ACTION_NEXT -> getString(R.string.key_next)
            // 完了 (IME_ACTION_DONE。1 行の欄の多くがこれ) も、矢印で出す
            else -> "↵"
        }
    }

    /** 入力前の ↵: 入力欄が求める動作 (検索・送信など) があればそれを、無ければ改行のキーを送る */
    private fun editorEnter() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val action = (info?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        val noAction = info == null || (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0 ||
            action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED
        beforeEnter()
        if (noAction) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER) else ic.performEditorAction(action)
    }

    private val flickListener = object : FlickKeyboardView.Listener {
        override fun onFlick(key: KeyboardLayout.FlickKey, dir: FlickDirection) {
            clipChoices = null
            closeLauncher()
            softFlick(key, dir)
            refreshKeyboard()
        }

        override fun onAction(key: FlickKeyboardView.ActionKey, dir: FlickDirection) {
            clipChoices = null
            closeLauncher()
            softAction(key, dir)
            refreshKeyboard()
        }
    }

    private val paletteListener = object : PaletteView.Listener {
        override fun onPick(text: String) {
            lastCommit = null
            commitDirect(text)
            // 「最近使った字」も学習と同じ扱い: パスワードなどの欄・学習しないよう求めた欄・学習を切っているときは残さない
            if (!learnAllowed) return
            KeyboardPrefs.addRecent(this@ShitateInputMethodService, text, keyboardLayout.recentSymbols)
            paletteView?.recent = KeyboardPrefs.recent(this@ShitateInputMethodService, keyboardLayout.recentSymbols)
        }

        override fun onBack() {
            hidePalette()
            refreshKeyboard()
        }

        override fun onBackspace() {
            softAction(FlickKeyboardView.ActionKey.BACKSPACE, FlickDirection.CENTER)
        }
    }

    /** 文字のキーを離した: かなの面は変換前の文字列に足し、英字・数字の面はそのまま入力欄に入れる */
    private fun softFlick(key: KeyboardLayout.FlickKey, dir: FlickDirection) {
        if (currentInputConnection == null) return
        lastCommit = null
        when (softPage) {
            SoftPage.KANA -> when (key.special) {
                // 「゛゜小」: 押すと 濁点 → 半濁点 → 小書き → 元の字。上は半濁点、下は小書き。入力中の最後の字を変える
                "dakuten" -> {
                    val change: ((Char) -> Char?)? = when (dir) {
                        FlickDirection.CENTER -> KanaVariants::cycle
                        FlickDirection.UP -> KanaVariants::handakuten
                        FlickDirection.DOWN -> KanaVariants::small
                        else -> null
                    }
                    if (change != null && conversion == null && predictions.selected == null && composer.changeLast(change)) {
                        updateComposing()
                    }
                }
                else -> {
                    var text = key.at(dir) ?: return
                    // 句読点は設定の組 (、。／，． など) にする
                    if (key.special == "punct") text = composer.style.punctuate(text)
                    if (passthrough) {
                        commitDirect(text)
                        return
                    }
                    // 変換中・予測を選んでいるときは、選んでいる候補を確定してから次の入力を始める
                    if (conversion != null) commitConversion() else if (predictions.selected != null) commitComposing()
                    lastCommit = null
                    composer.inputKana(text)
                    updateComposing()
                }
            }
            SoftPage.ALPHA -> {
                // 「a/A」: 押すと打ちかけの英単語の最後の字の大文字・小文字を替える (打ちかけが無ければ大文字の切り替え)。
                // 上は ずっと大文字 (解除するまで) の入り切り
                if (key.special == "case") {
                    val toggled = if (dir == FlickDirection.CENTER) EnglishWords.toggleLastCase(alphaWord) else null
                    when {
                        toggled != null -> {
                            alphaWord.setLength(0)
                            alphaWord.append(toggled)
                            currentInputConnection?.setComposingText(alphaWord, 1)
                            updateAlphaPredictions()
                            updateViews()
                        }
                        dir == FlickDirection.CENTER && alphaWord.isNotEmpty() -> Unit
                        dir == FlickDirection.CENTER -> shift = (shift + 1) % 3
                        dir == FlickDirection.UP -> shift = if (shift == 2) 0 else 2
                    }
                    return
                }
                var text = key.at(dir) ?: return
                if (shift > 0 && text.length == 1 && text[0] in 'a'..'z') text = text.uppercase()
                if (shift == 1) shift = 0
                // 英字 (と語の途中のアポストロフィ) は英単語として確定前に持ち、予測を出す。
                // パスワードなどの欄は予測を出さず、そのまま入れる
                if (!passthrough && text.length == 1 && EnglishWords.isWordChar(text[0], alphaWord.isNotEmpty())) {
                    alphaWord.append(text)
                    currentInputConnection?.setComposingText(alphaWord, 1)
                    updateAlphaPredictions()
                    updateViews()
                    return
                }
                commitDirect(text)
            }
            SoftPage.NUMBER -> {
                val text = key.at(dir) ?: return
                // かな入力では、数字 (と数字に続く , .) を読みに入れ、かなと一緒に変換できるようにする (2000 → えん → 2000円)
                val c = text.singleOrNull()
                val toReading = !passthrough && mode == Mode.KANA && c != null &&
                    (c in '0'..'9' || (c in ",." && composer.pending.isEmpty() && composer.kana.lastOrNull()?.let { it in '0'..'9' || it in '０'..'９' } == true))
                if (!toReading) {
                    commitDirect(text)
                    return
                }
                // 変換中・予測を選んでいるときは、選んでいる候補を確定してから次の入力を始める
                if (conversion != null) commitConversion() else if (predictions.selected != null) commitComposing()
                lastCommit = null
                composer.input(c!!)
                updateComposing()
            }
        }
    }

    /** 動作のキーを離した (⌫・◀・▶ は押し続けると繰り返し呼ばれる) */
    private fun softAction(key: FlickKeyboardView.ActionKey, dir: FlickDirection) {
        val ic = currentInputConnection ?: return
        val state = softState()
        // 確定の取り消しは確定の直後だけ (物理キーと同じ)
        val undo = lastCommit
        lastCommit = null
        // 英字の面で打ちかけの英単語: ⌫ は 1 字消し、↵ は確定だけ。ほかのキーは確定してから動く (空白なら確定して空白を入れる)
        if (alphaWord.isNotEmpty()) {
            when (key) {
                FlickKeyboardView.ActionKey.BACKSPACE -> {
                    alphaWord.setLength(alphaWord.length - 1)
                    if (alphaWord.isEmpty()) {
                        ic.setComposingText("", 1)
                        ic.finishComposingText()
                    } else {
                        ic.setComposingText(alphaWord, 1)
                    }
                    updateAlphaPredictions()
                    updateViews()
                    return
                }
                FlickKeyboardView.ActionKey.ENTER -> {
                    commitAlphaWord(null)
                    return
                }
                else -> commitAlphaWord(null)
            }
        }
        when (key) {
            FlickKeyboardView.ActionKey.UNDO -> if (state == ImeState.PRECOMPOSITION) {
                lastCommit = undo
                perform(state, KeyAction.UNDO_COMMIT)
            }
            FlickKeyboardView.ActionKey.LEFT, FlickKeyboardView.ActionKey.RIGHT -> {
                val left = key == FlickKeyboardView.ActionKey.LEFT
                when (state) {
                    // 変換中: 文節を移る。◀ の下フリックで選んでいる文節を縮め、▶ の上フリックで伸ばす
                    ImeState.CONVERSION -> perform(
                        state,
                        when {
                            left && dir == FlickDirection.DOWN -> KeyAction.SHRINK_SEGMENT
                            !left && dir == FlickDirection.UP -> KeyAction.EXTEND_SEGMENT
                            // それ以外の向きにフリックしたときは何もしない (押し間違いで文節が動かないように)
                            dir != FlickDirection.CENTER -> KeyAction.NONE
                            left -> KeyAction.FOCUS_LEFT
                            else -> KeyAction.FOCUS_RIGHT
                        },
                    )
                    ImeState.COMPOSITION -> Unit
                    else -> {
                        unknownWords.clear()
                        sendDownUpKeyEvents(if (left) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
                    }
                }
            }
            FlickKeyboardView.ActionKey.SYMBOLS -> showPalette()
            FlickKeyboardView.ActionKey.MODE -> {
                // かなの面で上: 読みを残したまま数字の面へ (同じかな入力のまま)。それ以外は面を順に替える
                if (dir == FlickDirection.UP && !passthrough && softPage == SoftPage.KANA) {
                    softPage = SoftPage.NUMBER
                    shift = 0
                } else {
                    cyclePage()
                }
                // モードが変わらず面だけが替わったときも、帯・横の欄の左の字と案内を合わせる
                updateViews()
            }
            FlickKeyboardView.ActionKey.BACKSPACE -> when (state) {
                ImeState.COMPOSITION, ImeState.CONVERSION -> perform(state, KeyAction.BACKSPACE)
                else -> {
                    noteWrite()
                    unknownWords.deleted(1)
                    sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
                }
            }
            FlickKeyboardView.ActionKey.SPACE -> when (state) {
                ImeState.COMPOSITION -> perform(state, KeyAction.CONVERT)
                ImeState.CONVERSION -> perform(state, KeyAction.NEXT_CANDIDATE)
                ImeState.PRECOMPOSITION -> insertText(ic, composer.style.space(shift = false))
                ImeState.DIRECT -> insertText(ic, " ")
            }
            FlickKeyboardView.ActionKey.ENTER -> when (state) {
                ImeState.COMPOSITION -> perform(state, KeyAction.COMMIT)
                // 変換中: 設定で選んだ方 (全体か、選んでいる文節まで) を確定し、上フリックはもう一方。
                // ほかの向きは真ん中と同じ (指が少しずれても確定できるように)
                ImeState.CONVERSION -> {
                    val segment = enterCommitsSegment != (dir == FlickDirection.UP)
                    perform(state, if (segment) KeyAction.COMMIT_SEGMENT else KeyAction.COMMIT)
                }
                else -> editorEnter()
            }
        }
    }

    /** 文字列をそのまま入力欄に入れる (入力中・変換中なら先に確定する) */
    private fun commitDirect(text: String) {
        val ic = currentInputConnection ?: return
        if (alphaWord.isNotEmpty()) commitAlphaWord(null)
        if (conversion != null) commitConversion() else if (!composer.isEmpty) commitComposing()
        lastCommit = null
        insertText(ic, text)
    }

    /**
     * 面を かな → 英字 → 数字 の順に替える (パスワード・数字の欄は英字と数字だけ)。
     * 英字の面は直接入力、かな・数字の面はかな入力 (数字の面で打った数字は読みに入り、かなの面に戻っても続けて打てる)
     */
    private fun cyclePage() {
        if (alphaWord.isNotEmpty()) commitAlphaWord(null)
        val order = if (passthrough) listOf(SoftPage.ALPHA, SoftPage.NUMBER) else SoftPage.entries
        softPage = order[(order.indexOf(softPage) + 1) % order.size]
        shift = 0
        if (!passthrough) setMode(if (softPage == SoftPage.ALPHA) Mode.DIRECT else Mode.KANA)
    }

    private fun showPalette() {
        val p = paletteView ?: return
        candidatesExpanded = false
        updateCandidateList()
        p.vibrate = KeyboardPrefs.vibrate(this)
        p.recent = KeyboardPrefs.recent(this, keyboardLayout.recentSymbols)
        clipPanel?.visibility = View.GONE
        p.gridHeight = flickView?.let { it.height - it.bottomInset - dp(PALETTE_BOTTOM_ROW) } ?: dp(162)
        p.show(showEmoji = false)
        p.visibility = View.VISIBLE
        flickView?.visibility = View.INVISIBLE
    }

    private fun hidePalette() {
        paletteView?.visibility = View.GONE
        clipPanel?.visibility = View.GONE
        flickView?.visibility = View.VISIBLE
    }

    // ---- クリップボードの履歴と定型文 ----

    /** 📋 を出せるか: 何も打っていない入力前・直接入力 (パスワードなどの欄では出さない) */
    private fun canShowClip(): Boolean =
        !passthrough && !launcher.isActive && conversion == null && composer.isEmpty && alphaWord.isEmpty() && directWord.isEmpty()

    /** 帯の 📋: 画面のキーボードを出していればキーボードの場所に、外付けキーボードなら帯に並べる (もう一度押すと閉じる) */
    private fun toggleClip() {
        if (onEvaluateInputViewShown()) {
            if (clipPanel?.visibility == View.VISIBLE) hidePalette() else showClipPanel()
            refreshKeyboard()
        } else if (clipChoices != null) {
            closeClipChoices()
        } else {
            showClipChoices()
        }
    }

    private fun showClipPanel() {
        val p = clipPanel ?: return
        candidatesExpanded = false
        updateCandidateList()
        paletteView?.visibility = View.GONE
        p.vibrate = KeyboardPrefs.vibrate(this)
        p.gridHeight = flickView?.let { it.height - it.bottomInset - dp(PALETTE_BOTTOM_ROW) } ?: dp(162)
        loadClipPanel(p)
        p.show(showPhrases = false)
        p.visibility = View.VISIBLE
        flickView?.visibility = View.INVISIBLE
    }

    private fun loadClipPanel(p: ClipPanelView) {
        p.historyEnabled = ClipHistoryStore.enabled(this)
        p.history = ClipHistoryStore.get(this).items.toList()
        p.phrases = PhraseStore.get(this).items.toList()
    }

    /** 帯に並べる: 履歴 (新しい順) の後ろに定型文 */
    private fun showClipChoices() {
        clipChoices = (ClipHistoryStore.get(this).items.map { it.text } + PhraseStore.get(this).items).distinct()
        clipIndex = 0
        updateViews()
    }

    private fun closeClipChoices() {
        if (clipChoices == null) return
        clipChoices = null
        updateViews()
    }

    private fun pickClip(text: String) {
        clipChoices = null
        hidePalette()
        commitDirect(text)
        updateViews()
    }

    /** 帯に並べているときの外付けキーボードのキー。受けたら true (ほかのキーなら閉じて false) */
    private fun clipKey(keyCode: Int, event: KeyEvent): Boolean {
        val items = clipChoices ?: return false
        val plain = !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
        when {
            keyCode == KeyEvent.KEYCODE_ESCAPE || keyCode == KeyEvent.KEYCODE_DEL -> closeClipChoices()
            items.isEmpty() -> {
                closeClipChoices()
                return false
            }
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
                (keyCode == KeyEvent.KEYCODE_TAB && !event.isShiftPressed) -> {
                clipIndex = (clipIndex + 1) % items.size
                updateViews()
            }
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_UP ||
                (keyCode == KeyEvent.KEYCODE_TAB && event.isShiftPressed) -> {
                clipIndex = (clipIndex - 1 + items.size) % items.size
                updateViews()
            }
            keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER -> pickClip(items[clipIndex])
            plain && keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 && keyCode - KeyEvent.KEYCODE_1 < items.size ->
                pickClip(items[keyCode - KeyEvent.KEYCODE_1])
            else -> {
                closeClipChoices()
                return false
            }
        }
        return true
    }

    // ---- ランチャー ----

    /**
     * 入力欄にカーソルが無い画面か (クリップボードの履歴に残すかの判定でも使う)。端末アプリの欄も inputType は TYPE_NULL だが、欄の InputConnection がある。
     * 欄が無ければ、InputConnection は無いか、アプリとつないだときのもの (currentInputBinding) のまま
     */
    private fun noField(): Boolean {
        if (currentInputEditorInfo?.inputType != InputType.TYPE_NULL) return false
        val ic = currentInputConnection
        return ic == null || ic === currentInputBinding?.connection
    }

    /** ランチャーを開くキーか (入力欄が無いときと、開いているとき。ほかは [perform] で開く) */
    private fun launcherStroke(event: KeyEvent): Boolean = !KeyEvent.isModifierKey(event.keyCode) &&
        keyMap.lookup(if (mode == Mode.KANA) ImeState.PRECOMPOSITION else ImeState.DIRECT, KeyStroke.from(event), KeyStroke.symbolFrom(event)) ==
        KeyAction.SHOW_LAUNCHER

    /** ロック画面か (ランチャーを開かず、起動もしない) */
    private fun isLocked(): Boolean = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    private fun showLauncher() {
        cleanUpLauncher()
        if (launcher.isOpen || isLocked()) return
        clipChoices = null
        val session = launcher.open(launcherApps?.let { LauncherRecent.order(it, LauncherStore.recent(this)) }, currentInputEditorInfo?.packageName)
        launcherShowedWindow = !windowRequested
        // 続けて押した Enter・Esc をアプリが先に取らないよう、キーを受ける窓を先に出す。
        // IME の窓が隠れている間に足した窓は、その後で見えても入力先にならない (Android は足したときに入力先を選ぶ) ので、
        // そのときは出てから足す ([onWindowShown])
        if (windowRequested) addLauncherKeyWindow(retry = true)
        if (!launcher.isOpen) return
        applyCandidatesShown()
        // 窓が隠れていることがある (入力欄が無い、欄を選んだまま隠した) ので、いつも出すように頼む (出ていれば何も起きない)
        requestShowSelf(0)
        mainHandler.postDelayed(launcherTimeout, LAUNCHER_FOCUS_MS)
        if (launcherKeyView == null) mainHandler.postDelayed(launcherRenew, LAUNCHER_RENEW_MS)
        loadLauncherApps(session)
        updateViews()
    }

    /** 開いてから決めた時間がたっても、キーを受ける窓がフォーカスを得ていなければ閉じる (閉じるときに外すので、次に開いたときには残らない) */
    private val launcherTimeout = Runnable { launcherStep(launcher.expired(launcher.session)) }

    /**
     * しばらく待ってもフォーカスが来なければ、キーを受ける窓を足し直す。
     * フォーカスが移ったばかりの窓を外すと、入力欄が始め直しになって閉じてしまうので、待つ時間は窓を描いてから数える
     */
    private val launcherRenew = Runnable {
        if (launcher.phase == LauncherState.Phase.PREPARING) {
            removeLauncherKeyWindow()
            addLauncherKeyWindow(retry = true)
        }
    }

    /** 起動できるアプリの一覧を裏で読む (名前の順。2 回目からは前の一覧を出しておき、違っていれば替える) */
    private fun loadLauncherApps(session: Int) {
        val pm = packageManager
        val before = launcherApps
        launcherExecutor.execute {
            val list = try {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .map { LauncherApp(it.loadLabel(pm).toString(), ComponentName(it.activityInfo.packageName, it.activityInfo.name).flattenToString()) }
                    .distinctBy { it.id }
                    .sortedWith(compareBy(Collator.getInstance()) { it.label })
            } catch (e: RuntimeException) {
                Log.w(TAG, "アプリの一覧を読めませんでした: $e")
                before.orEmpty()
            }
            mainHandler.post {
                if (list.isNotEmpty()) launcherApps = list
                launcherStep(launcher.loaded(session, LauncherRecent.order(list, LauncherStore.recent(this))))
            }
        }
    }

    /** [launcher] を変えた後にすること: 語を引く・起動する・閉じる・描き直す */
    private fun launcherStep(step: LauncherState.Step) {
        when (step) {
            LauncherState.Step.Stay -> {
                if (!launcher.isOpen) return
                launcher.takeWordsRequest()?.let(::findLauncherWords)
                if (launcher.isActive) {
                    // 待つものはもう無い (残しておくと、期限が来たときに帯を作り直し、押している途中のタップが消える)
                    mainHandler.removeCallbacks(launcherTimeout)
                    mainHandler.removeCallbacks(launcherRenew)
                    updateViews()
                }
            }
            is LauncherState.Step.Launch -> launch(step.app)
            is LauncherState.Step.Close -> {
                afterLauncher()
                if (step.failed) Toast.makeText(this, R.string.launcher_open_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun closeLauncher() = launcherStep(launcher.cancel())

    /** 状態だけを先に閉じたときの、残りの片付け ([cleanUpLauncherLater]) */
    private var launcherCleanup: (() -> Unit)? = null

    /**
     * キーを受ける窓の知らせの中では窓を外せないので、片付けだけを後にする。
     * 状態は先に閉じておく: 後にすると、先に並んでいた一覧や語の結果で、保留した Enter のアプリが起動することがある
     */
    private fun cleanUpLauncherLater(cleanup: () -> Unit) {
        launcherCleanup = cleanup
        mainHandler.post { cleanUpLauncher() }
    }

    private fun cleanUpLauncher() {
        val cleanup = launcherCleanup ?: return
        launcherCleanup = null
        cleanup()
    }

    /**
     * アプリの画面に触れて閉じる。タップした欄のために、アプリがこの後で IME の窓を出すよう頼むことがあるので、
     * 出していた窓は少し待ってから、頼まれていなければ隠す
     */
    private fun closeLauncherByTouch() {
        val step = launcher.cancel()
        if (step == LauncherState.Step.Stay) return
        cleanUpLauncherLater {
            val showed = launcherShowedWindow
            launcherShowedWindow = false
            launcherStep(step)
            if (showed) {
                windowRequested = false
                mainHandler.removeCallbacks(launcherHide)
                mainHandler.postDelayed(launcherHide, LAUNCHER_HIDE_MS)
            }
        }
    }

    private val launcherHide = Runnable { if (!windowRequested && !launcher.isOpen) requestHideSelf(0) }

    /** ランチャーを閉じた後の片付け: キーを受ける窓を外し、IME の窓と帯を開く前に戻す */
    private fun afterLauncher() {
        dropLauncherWindow()
        applyCandidatesShown()
        updateViews()
        if (launcherShowedWindow) requestHideSelf(0)
        launcherShowedWindow = false
    }

    /** キーを受ける窓とタイマーだけを外す */
    private fun dropLauncherWindow() {
        mainHandler.removeCallbacks(launcherTimeout)
        mainHandler.removeCallbacks(launcherRenew)
        removeLauncherKeyWindow()
    }

    private fun removeLauncherKeyWindow() {
        val view = launcherKeyView ?: return
        launcherKeyView = null
        window?.window?.windowManager?.removeViewImmediate(view)
    }

    private fun launch(app: LauncherApp) {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName.unflattenFromString(app.id))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            startActivity(intent)
            LauncherStore.launched(this, app.id, launcherApps.orEmpty().mapTo(HashSet()) { it.id })
        } catch (e: RuntimeException) {
            // 一覧を読んだ後で消された・止められたアプリ (ActivityNotFoundException・SecurityException)
            Log.w(TAG, "アプリを起動できませんでした: $e")
            Toast.makeText(this, getString(R.string.launcher_launch_failed, app.label), Toast.LENGTH_SHORT).show()
        }
        afterLauncher()
    }

    /** 漢字などの名前を探す語を、裏でエンジンから引く。引けなければ、語が無いものとして続ける */
    private fun findLauncherWords(r: LauncherState.WordsRequest) {
        fun done(words: List<String>) = launcherStep(launcher.words(r.session, r.search, words))
        if (!engine.isReady) return done(emptyList())
        val worker = engine
        // 動いている予測の結果は要らないので捨てる
        predictionGen++
        try {
            predictionExecutor.execute {
                val words = try {
                    worker.convertSegment("", r.reading, "") + worker.completeNow(r.reading, LAUNCHER_WORDS)
                } catch (e: RuntimeException) {
                    Log.w(TAG, "ランチャーの語を引けませんでした: $e")
                    emptyList()
                }
                mainHandler.post { done(words) }
            }
        } catch (_: RejectedExecutionException) {
            done(emptyList())
        }
    }

    /**
     * ランチャーを開いている間のキーを受ける窓を足す。
     * IME がキーを受けるのはアプリの後なので、Enter・Esc を先に取るアプリでは、書きかけの文が送られたり、閉じられなかったりする。
     * IME の窓に付く小さな窓を入力先にすると、アプリにはキーが渡らない。入力欄とのつながりはそのまま残る (FLAG_ALT_FOCUSABLE_IM)。
     * IME の窓がまだ無ければ、[retry] なら出たとき ([onWindowShown]) にもう一度呼ぶ。そこでも出せなければあきらめて閉じる
     */
    private fun addLauncherKeyWindow(retry: Boolean) {
        if (launcherKeyView != null) return
        val session = launcher.session
        val ime = window?.window
        if (ime?.decorView?.windowToken == null) {
            if (!retry) launcherStep(launcher.windowFailed(session))
            return
        }
        val view = object : View(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                val up = event.action == KeyEvent.ACTION_UP
                trackModifiers(event, up)
                if (up) {
                    consumedKeys.remove(event.keyCode)
                } else if (!KeyEvent.isModifierKey(event.keyCode)) {
                    // このキーで閉じると、離した知らせは onKeyUp に届くので、そこで受ける
                    consumedKeys.add(event.keyCode)
                    launcherKey(event.keyCode, event)
                }
                return true
            }

            /**
             * アプリの画面に触れたら閉じる。この窓が入力先の間は、別の欄をタップしても欄が変わった知らせが来ないため。
             * 位置が分かるのは IME の窓 (帯・横の欄・画面のキーボード) に触れたときだけで、ほかのアプリなら 0 になる
             */
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (launcherKeyView === this && event.actionMasked == MotionEvent.ACTION_OUTSIDE && event.rawX == 0f && event.rawY == 0f) {
                    closeLauncherByTouch()
                }
                return true
            }

            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                // 外した窓の知らせは使わない
                if (launcherKeyView !== this) return
                if (hasWindowFocus) {
                    // 保留した Enter で起動すると窓を外すので、後で使う。それまでにフォーカスを失っていたら使わない
                    mainHandler.post { if (launcherKeyView === this && hasWindowFocus()) launcherStep(launcher.focusGained(session)) }
                } else {
                    val step = launcher.focusLost(session)
                    if (step != LauncherState.Step.Stay) cleanUpLauncherLater { launcherStep(step) }
                }
            }
        }
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        val params = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG,
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            title = "ShitateLauncherKeys"
        }
        try {
            ime.windowManager.addView(view, params)
        } catch (e: RuntimeException) {
            // 窓が消えるところだった (BadTokenException など)
            Log.w(TAG, "ランチャーのキーを受ける窓を出せませんでした: $e")
            launcherStep(launcher.windowFailed(session))
            return
        }
        launcherKeyView = view
        mainHandler.removeCallbacks(launcherRenew)
        view.post { if (launcherKeyView === view) mainHandler.postDelayed(launcherRenew, LAUNCHER_RENEW_MS) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            view.findOnBackInvokedDispatcher()
                ?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { closeLauncher() }
        }
        view.requestFocus()
    }

    /** ランチャーを開いているときのキー。修飾キーのほかは、使わないキーもアプリに渡さない */
    private fun launcherKey(keyCode: Int, event: KeyEvent) {
        if (!launcher.isOpen) return
        if (launcherStroke(event)) {
            // 開いたキーを押し続けているときの繰り返しでは閉じない
            if (event.repeatCount == 0) closeLauncher()
            return
        }
        launcherStep(
            when (keyCode) {
                KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK -> launcher.cancel()
                KeyEvent.KEYCODE_DEL -> launcher.backspace()
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> launcher.enter(repeat = event.repeatCount > 0)
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> launcher.move(1)
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> launcher.move(-1)
                KeyEvent.KEYCODE_TAB -> launcher.move(if (event.isShiftPressed) -1 else 1)
                else -> {
                    val ch = event.getUnicodeChar(event.metaState)
                    if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || ch !in 0x21..0x7e) return
                    launcher.type(ch.toChar())
                }
            },
        )
    }

    private val clipPanelListener = object : ClipPanelView.Listener {
        override fun onPick(text: String) {
            lastCommit = null
            pickClip(text)
        }

        override fun onBack() {
            hidePalette()
            refreshKeyboard()
        }

        override fun onBackspace() {
            softAction(FlickKeyboardView.ActionKey.BACKSPACE, FlickDirection.CENTER)
        }

        override fun onPin(text: String, pinned: Boolean) {
            orToast(R.string.settings_save_failed) { ClipHistoryStore.setPinned(this@ShitateInputMethodService, text, pinned) }
            reloadClipPanel()
        }

        override fun onRemove(text: String) {
            orToast(R.string.menu_clear_failed) { ClipHistoryStore.remove(this@ShitateInputMethodService, text) }
            reloadClipPanel()
        }

        override fun onAddPhrase(text: String) {
            val ctx = this@ShitateInputMethodService
            val message = when (PhraseStore.get(ctx).add(text)) {
                null -> try {
                    PhraseStore.save(ctx)
                    getString(R.string.clip_phrase_added)
                } catch (e: Exception) {
                    getString(R.string.settings_save_failed, e.message)
                }
                PhraseList.Problem.DUPLICATE -> getString(R.string.phrase_problem_duplicate)
                PhraseList.Problem.TOO_LONG -> getString(R.string.phrase_problem_too_long, PhraseList.MAX_LENGTH)
                PhraseList.Problem.FULL -> getString(R.string.phrase_problem_full, PhraseList.MAX_ENTRIES)
                PhraseList.Problem.EMPTY -> getString(R.string.phrase_problem_empty)
                PhraseList.Problem.MISSING -> getString(R.string.phrase_problem_missing)
            }
            Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
            reloadClipPanel()
        }

        override fun onEditPhrases() {
            hidePalette()
            requestHideSelf(0)
            startActivity(
                Intent(this@ShitateInputMethodService, PhrasesActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
    }

    private fun reloadClipPanel() {
        val p = clipPanel ?: return
        loadClipPanel(p)
        p.refresh()
    }

    /** 端末がいま暗い表示か */
    private fun isNight(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** 画面のキーボードの色 (設定の配色。標準・壁紙の色は端末の明るい・暗い表示に合わせる) */
    private val keyboardColors: FlickKeyboardView.Colors
        get() = KeyboardPrefs.colors(this, isNight())

    /** 画面のキーボードを作ったときの見た目 ([KeyboardPrefs.appearanceKey])。設定で変わっていたら作り直す */
    private var appliedAppearance: String? = null

    /** 候補の帯を作ったときの見た目 ([KeyboardPrefs.barAppearanceKey])。設定で変わっていたら作り直す */
    private var appliedBarAppearance: String? = null

    /** 候補の帯の字の大きさの倍率 ([KeyboardPrefs.barTextPercent]。帯を作るときに決める) */
    private var barTextScale = 1f

    /** 候補の帯の字の大きさ (sp)。標準の大きさ [sp] に、設定の倍率を掛ける */
    private fun barSp(sp: Float): Float = sp * barTextScale

    /** 画面のキーボードのキーを押したときの音 */
    private val keySound by lazy { KeySound(this) }

    /**
     * 帯・横の欄の左の字と案内に出す面。画面のキーボードを出しているときは、いまの面。
     * 外付けキーボードのとき (帯だけ) は面が見えないので、モードで決める
     */
    private fun shownPage(): SoftPage = when {
        softKeyboardShown() -> softPage
        mode == Mode.KANA -> SoftPage.KANA
        else -> SoftPage.ALPHA
    }

    private fun updateViews() {
        // モードと面の食い違いをここで合わせるので、左の字はその後に決める
        refreshKeyboard()
        val label = when (shownPage()) {
            SoftPage.KANA -> "あ"
            SoftPage.ALPHA -> "A"
            SoftPage.NUMBER -> "1"
        }
        modeLabel?.text = label
        sideModeLabel?.text = label
        showLauncherMark()
        updateModifierLabel()
        updateSettingsButton()
        updateCandidateList()
        val content = barContent()
        candidateRow?.let { renderBar(it, content) }
        renderSide(content)
    }

    /** ランチャーの印: アクセントの色で塗った角の丸い四角に、アプリの一覧の線の印 */
    private fun createLauncherBadge(c: BarColors = colors): View = View(this).apply {
        contentDescription = getString(R.string.launcher_title)
        background = LayerDrawable(arrayOf(
            GradientDrawable().apply { setColor(c.accent); cornerRadius = dp(8) / 1f },
            LineIconDrawable(LineIconDrawable.Kind.APPS, c.accentText, dp(ICON_SIZE), dp(ICON_STROKE) / 1f),
        ))
        layoutParams = LinearLayout.LayoutParams(dp(LAUNCHER_BADGE_SIZE), dp(LAUNCHER_BADGE_SIZE)).apply { marginEnd = dp(8) }
        visibility = View.GONE
    }

    /** ランチャーを開いていることを見せる: モードの字を印に替え、帯の上端にアクセントの色の線を引く */
    private fun showLauncherMark() {
        val on = launcher.isActive
        for (label in listOfNotNull(modeLabel, sideModeLabel)) label.visibility = if (on) View.GONE else View.VISIBLE
        for (badge in listOfNotNull(launcherBadge, sideLauncherBadge)) badge.visibility = if (on) View.VISIBLE else View.GONE
        candidateBar?.foreground = if (!on) null else LayerDrawable(arrayOf(ColorDrawable(colors.accent))).apply {
            setLayerGravity(0, Gravity.TOP or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, dp(LAUNCHER_LINE_HEIGHT))
        }
    }

    /** 帯・横の欄の候補 1 つ ([onLongClick] があれば長押しで呼ぶ。[dotLabel] があれば後ろに丸を付け、読み上げではこれを読む) */
    private class BarChip(
        val text: String, val selected: Boolean, val onLongClick: ((View) -> Unit)?, val numbered: Boolean = true,
        val dotLabel: String? = null, val onClick: () -> Unit,
    )

    /** 帯・横の欄に並べる中身: 案内 ([hint]。無ければ null) と、番号つきの候補 */
    private class BarContent(val hint: String?, val chips: List<BarChip>)

    /**
     * いまの帯の中身: クリップボードの履歴と定型文 (タップで入れる)、変換中なら選んでいる文節の候補 (タップでその文節までを確定)、
     * 入力中なら予測 (タップで確定)。何も打っていなければ案内。
     * 打ちかけの文字は入力欄に出ているので、ここには出さない (候補と並ぶと、押せると思ってタップしてしまう)
     */
    private fun barContent(): BarContent {
        if (launcher.isActive) {
            val typed = if (mode == Mode.KANA) launcher.query?.display.orEmpty() else launcher.typed
            if (launcher.found.isEmpty()) {
                val note = getString(if (launcher.loading) R.string.launcher_loading else R.string.launcher_empty)
                return BarContent("$typed  $note".trim(), emptyList())
            }
            val selected = launcher.selected
            val session = launcher.session
            val search = launcher.search
            return BarContent(typed.ifEmpty { null }, launcher.found.map { app ->
                val front = if (launcher.isFront(app)) getString(R.string.launcher_front, app.label) else null
                BarChip(app.label, app == selected, null, numbered = false, dotLabel = front) {
                    launcherStep(launcher.pick(session, search, app))
                }
            })
        }
        clipChoices?.let { items ->
            if (items.isEmpty()) return BarContent(getString(R.string.clip_bar_empty), emptyList())
            return BarContent(null, items.mapIndexed { i, text ->
                BarChip(ClipText.preview(text, CLIP_PREVIEW_CHARS), i == clipIndex, null) { pickClip(text) }
            })
        }
        val c = conversion
        if (c == null) {
            if (alphaWord.isEmpty() && directWord.isEmpty() && composer.isEmpty) {
                val hint = when (shownPage()) {
                    SoftPage.KANA -> R.string.ime_hint_kana
                    SoftPage.ALPHA -> R.string.ime_hint_direct
                    SoftPage.NUMBER -> R.string.ime_hint_number
                }
                return BarContent(notice ?: getString(hint), emptyList())
            }
            return BarContent(null, predictions.items.mapIndexed { i, text ->
                BarChip(text, i == predictions.index, { v -> showForgetMenu(v, i, text) }) { pickPrediction(i) }
            })
        }
        val seg = c.focused
        return BarContent(null, seg.candidates.mapIndexed { i, text ->
            BarChip(text, i == seg.index, { v -> showForgetMenu(v, i, text) }) {
                conversion?.select(i)
                commitSegment()
            }
        })
    }

    /** 候補の帯に [content] を横に並べ、選んでいる候補が見えるように帯を送る */
    private fun renderBar(row: LinearLayout, content: BarContent) {
        row.removeAllViews()
        val pad = dp(10)
        content.hint?.let { row.addView(hintText(it)) }
        var selectedView: View? = null
        content.chips.forEachIndexed { i, chip ->
            val v = candidateChip(i, chip.text, chip.selected, chip.onLongClick, chip.numbered, chip.dotLabel, chip.onClick)
            row.addView(v, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            if (chip.selected) selectedView = v
        }
        val scroll = candidateScroll ?: return
        val sel = selectedView
        if (sel == null) scroll.scrollTo(0, 0) else scroll.post { scroll.smoothScrollTo(maxOf(0, sel.left - pad * 2), 0) }
    }

    /** 横の欄に [content] を出す: 案内は上の行に、候補は折り返して並べ、選んでいる候補が見えるように送る */
    private fun renderSide(content: BarContent) {
        val flow = sideFlow ?: return
        sideHint?.text = content.hint.orEmpty()
        flow.removeAllViews()
        var selectedView: View? = null
        content.chips.forEachIndexed { i, chip ->
            val v = candidateChip(i, chip.text, chip.selected, chip.onLongClick, chip.numbered, chip.dotLabel, chip.onClick).apply {
                minHeight = dp(SIDE_CHIP_HEIGHT)
                gravity = Gravity.CENTER
            }
            flow.addView(v)
            if (chip.selected) selectedView = v
        }
        val scroll = sideScroll ?: return
        val sel = selectedView
        scroll.post { scroll.scrollTo(0, if (sel == null) 0 else maxOf(0, sel.top - dp(8))) }
    }

    /** 帯の案内 */
    private fun hintText(text: String): TextView = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, barSp(16f))
        isSingleLine = true
        setTextColor(colors.hint)
        this.text = text
    }

    /**
     * 横の欄を作る ([sideMode] のとき、キーボードの横の空いた側に出す): 上の行にモード・押している修飾キー・案内・📋・⚙、
     * その下に候補を折り返して並べる (多ければ縦に送る)
     */
    private fun createSidePanel(): LinearLayout {
        barTextScale = KeyboardPrefs.barTextPercent(this) / 100f
        val pad = dp(8)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(BAR_BUTTON_WIDTH)
        }
        val mode = TextView(this).apply {
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, barSp(18f))
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, pad, 0)
        }
        val modifier = TextView(this).apply {
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, barSp(14f))
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            setPadding(pad / 2, pad / 4, pad / 2, pad / 4)
            setBackgroundColor(SELECTED_COLOR)
            visibility = View.GONE
        }
        val hint = TextView(this).apply {
            setTextColor(colors.hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, barSp(16f))
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.START
        }
        val clip = TextView(this).apply {
            contentDescription = getString(R.string.clip_button)
            background = LineIconDrawable(LineIconDrawable.Kind.CLIPBOARD, colors.text, dp(ICON_SIZE), dp(ICON_STROKE) / 1f)
            setOnClickListener { toggleClip() }
        }
        val gear = TextView(this).apply {
            contentDescription = getString(R.string.key_settings)
            background = LineIconDrawable(LineIconDrawable.Kind.GEAR, colors.text, dp(ICON_SIZE), dp(ICON_STROKE) / 1f)
            setOnClickListener { openSettings() }
        }
        header.addView(mode, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
        sideLauncherBadge = createLauncherBadge().also { header.addView(it) }
        header.addView(modifier, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = pad })
        header.addView(hint, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        header.addView(clip, LinearLayout.LayoutParams(dp(BAR_BUTTON_WIDTH), dp(BAR_BUTTON_WIDTH)))
        header.addView(gear, LinearLayout.LayoutParams(dp(BAR_BUTTON_WIDTH), dp(BAR_BUTTON_WIDTH)))
        val flow = FlowLayout(this)
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(flow, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        sideModeLabel = mode
        sideModifierLabel = modifier
        sideHint = hint
        sideClipButton = clip
        sideScroll = scroll
        sideFlow = flow
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, 0)
            visibility = View.GONE
            addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
            addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        }
    }

    /**
     * 候補の帯の候補 1 つ (番号つき。[numbered] が false なら番号なし。選んでいれば色を付ける。[onLongClick] があれば長押しで呼ぶ。
     * [dotLabel] があれば後ろに丸を付ける ([BarChip]))
     */
    private fun candidateChip(
        i: Int, text: String, selected: Boolean, onLongClick: ((View) -> Unit)? = null, numbered: Boolean = true,
        dotLabel: String? = null, onClick: () -> Unit,
    ): TextView {
        val pad = dp(10)
        return TextView(this).apply {
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, barSp(18f))
            isSingleLine = true
            this.text = if (numbered) getString(R.string.ime_candidate, i + 1, text) else text
            setPadding(pad, pad / 2, pad, pad / 2)
            if (selected) setBackgroundColor(SELECTED_COLOR)
            dotLabel?.let {
                contentDescription = it
                val accent = colors.accent
                val dot = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(accent)
                    setSize(dp(DOT_SIZE), dp(DOT_SIZE))
                }
                setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, dot, null)
                compoundDrawablePadding = dp(6)
            }
            setOnClickListener { onClick() }
            if (onLongClick != null) setOnLongClickListener { v -> onLongClick(v); true }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** 候補の帯の色 (画面のキーボードの配色に合わせる) */
    private class BarColors(val background: Int, val text: Int, val hint: Int, val accent: Int, val accentText: Int)

    private val colors: BarColors
        get() = keyboardColors.let { BarColors(it.background, it.text, it.hint, it.accent, it.accentText) }

    private companion object {
        const val TAG = "ShitateIME"

        /** 絵文字・顔文字の表 (assets の中のファイル名) */
        const val EMOJI_TABLE = "emoji_table.tsv"

        /** 英単語の予測に使う一覧 (assets の中のファイル名) */
        const val ENGLISH_WORDS = "english_words.tsv"

        /** 画面のキーボードの配置と、記号・絵文字の一覧 (assets の中のファイル名) */
        const val KEYBOARD_LAYOUT = KeyboardLayout.ASSET

        /** 変換に使う左の文脈 (カーソルの前の文) の字数 */
        const val LEFT_CONTEXT = 40

        /** 変換に使う右の文脈 (カーソルの後ろの文) の字数 */
        const val RIGHT_CONTEXT = 80

        /** 選ばずに再変換するときに見る、カーソルの前の字数 (直前に確定した文字列が入る長さ) */
        const val RECONVERT_LOOKBACK = 200

        /** 画面のキーボードの高さが分からないときの、候補の一覧の高さ (dp) */
        const val KEYBOARD_FALLBACK_HEIGHT = 280

        /** 画面のキーボードの一番下の段とナビゲーションバーの間に空ける余白 (dp) */
        const val KEYBOARD_BOTTOM_GAP = 12

        /** 記号・絵文字の一覧の下の段 (戻る・記号・絵文字・⌫) の高さ (dp) */
        const val PALETTE_BOTTOM_ROW = 54

        /** 帯のクリップボードと設定の線の印の大きさと線の太さ (dp) */
        const val ICON_SIZE = 20
        const val ICON_STROKE = 2

        /** 帯のクリップボードのボタンと、外付けキーボードのときの設定のボタンの幅 (dp) */
        const val BAR_BUTTON_WIDTH = 48

        /** 画面の高さがこれより低い横画面では、画面のキーボードを全画面入力で出す (dp) */
        const val FULLSCREEN_MAX_HEIGHT_DP = 480

        /** 横の欄の候補の高さ (dp。指で押しやすく) */
        const val SIDE_CHIP_HEIGHT = 44

        /** 画面に出ているアプリに付ける丸の大きさ (dp) */
        const val DOT_SIZE = 8

        /** 直接入力の英単語の予測で、カーソルの前を読む字の数 (これより長い英単語には予測を出さない) */
        const val DIRECT_WORD_CONTEXT = 48

        /** 帯にクリップボードの履歴と定型文を並べるときに出す字の数 */
        const val CLIP_PREVIEW_CHARS = 20

        /** 予測の候補の数 */
        const val MAX_PREDICTIONS = 9

        /** 予測の前に出す覚えた語の数 */
        const val MAX_LEARNED_PREDICTIONS = 3

        /** 予測の前に出すユーザー辞書の語の数 */
        const val MAX_USER_PREDICTIONS = 3

        /** 覚えてから保存するまで待つ時間 (続けて確定したときにまとめて書く) */
        const val SAVE_DELAY_MS = 3000L

        /** カーソルを動かすキー (アプリに渡したら、組み立てかけの語を捨てる) */
        val CURSOR_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.KEYCODE_MOVE_END, KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN,
        )

        /** 帯の案内に知らせを出しておく時間 */
        const val NOTICE_MS = 4000L

        /** ランチャーを開いてから、キーを受ける窓がフォーカスを得るのを待つ時間 (ミリ秒) */
        const val LAUNCHER_FOCUS_MS = 1000L

        /** その間に、キーを受ける窓を足し直す間隔 (フォーカスが来るのにかかる時間より長くする) */
        const val LAUNCHER_RENEW_MS = 300L

        /** アプリの画面に触れて閉じた後、アプリが IME の窓を頼むのを待つ時間 (ミリ秒) */
        const val LAUNCHER_HIDE_MS = 400L

        /** ランチャーの印の大きさと、帯の上端の線の太さ (dp) */
        const val LAUNCHER_BADGE_SIZE = 32
        const val LAUNCHER_LINE_HEIGHT = 3

        /** ランチャーで、読みから始まる語をエンジンから引く数 */
        const val LAUNCHER_WORDS = 30

        /** 選んでいる候補の背景 (明るい画面でも暗い画面でも見えるよう半透明) */
        const val SELECTED_COLOR = 0x553D8BFD
    }
}
