package app.shitate.ime.launcher

import app.shitate.ime.launcher.LauncherState.Step
import app.shitate.ime.romaji.RomajiTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LauncherStateTest {
    private val table = RomajiTable.parse(File("src/main/assets/romaji_default.tsv").readText())
    private var locked = false
    private val state = LauncherState({ table }, { locked })

    private fun app(name: String) = LauncherApp(name, "p/$name")
    private val calendar = app("Calendar")
    private val camera = app("Camera")
    private val settings = app("設定")
    private val apps = listOf(calendar, camera, app("Maps"), settings)

    private fun type(text: String) = text.forEach { assertEquals(Step.Stay, state.type(it)) }

    /** 一覧があり、フォーカスも得た状態で開く */
    private fun openActive(list: List<LauncherApp> = apps): Int {
        val s = state.open(null)
        state.loaded(s, list)
        assertEquals(Step.Stay, state.focusGained(s))
        return s
    }

    /** いま帯に出ている [app] を押す */
    private fun tap(app: LauncherApp) = state.pick(state.session, state.search, app)

    private fun assertClosed(expected: Step, actual: Step) {
        assertEquals(expected, actual)
        assertFalse(state.isOpen)
        // 打った文字は、どの閉じ方でも残さない
        assertEquals("", state.typed)
        assertNull(state.query)
        // 閉じた後のキーでは、何も起きない
        for (step in listOf(state.enter(), state.type('a'), state.move(1), state.backspace(), state.cancel(), tap(camera))) {
            assertEquals(Step.Stay, step)
        }
        assertFalse(state.isOpen)
    }

    @Test fun narrowsSelectsAndLaunches() {
        openActive()
        assertEquals(apps, state.found)
        assertEquals(calendar, state.selected)
        type("ca")
        assertEquals(listOf(calendar, camera), state.found)
        state.move(1)
        assertEquals(camera, state.selected)
        // 端まで行ったら反対の端へ
        state.move(1)
        assertEquals(calendar, state.selected)
        state.move(-1)
        assertEquals(camera, state.selected)
        assertClosed(Step.Launch(camera), state.enter())
    }

    @Test fun backspaceDeletesThenCloses() {
        openActive()
        type("cam")
        assertEquals(Step.Stay, state.backspace())
        assertEquals("ca", state.typed)
        assertEquals(listOf(calendar, camera), state.found)
        state.backspace(); state.backspace()
        assertEquals(apps, state.found)
        assertClosed(Step.Close(), state.backspace())
    }

    @Test fun cancelClosesAtOnceWhileNarrowing() {
        openActive()
        type("cam")
        assertClosed(Step.Close(), state.cancel())
    }

    @Test fun nothingMatchesDoesNothingOnEnter() {
        openActive()
        type("xyz")
        assertEquals(Step.Stay, state.enter())
        assertTrue(state.isOpen)
        state.backspace(); state.backspace(); state.backspace()
        type("cam")
        assertEquals(Step.Launch(camera), state.enter())
    }

    @Test fun wordsFromTheEngineAddApps() {
        val s = openActive()
        type("settei")
        assertEquals(emptyList<LauncherApp>(), state.found)
        val r = state.takeWordsRequest()!!
        assertEquals("せってい", r.reading)
        assertNull("頼みは 1 回だけ", state.takeWordsRequest())
        state.words(s, r.search, listOf("設定"))
        assertEquals(listOf(settings), state.found)
        assertEquals(Step.Launch(settings), state.enter())
    }

    @Test fun givesUpWhenTheKeyWindowNeverGetsFocus() {
        for (fail in listOf<(Int) -> Step>(state::windowFailed, state::expired)) {
            val s = state.open(apps)
            type("cam")
            assertEquals(Step.Stay, state.enter())
            assertClosed(Step.Close(failed = true), fail(s))
            // 後から来た知らせで、保留した Enter が動かない
            assertEquals(Step.Stay, state.focusGained(s))
            assertEquals(Step.Stay, state.loaded(s, apps))
            assertFalse(state.isOpen)
        }
    }

    @Test fun losingFocusClosesOnlyWhileActive() {
        val s = state.open(apps)
        assertEquals("得る前の喪失は、時間切れまで待つ", Step.Stay, state.focusLost(s))
        state.focusGained(s)
        assertEquals("使用中なら、時間切れでは閉じない", Step.Stay, state.expired(s))
        type("settei")
        state.enter()
        assertClosed(Step.Close(), state.focusLost(s))
    }

    @Test fun signalsOfThePreviousOpeningAreIgnored() {
        val old = state.open(apps)
        state.cancel()
        val now = state.open(apps)
        for (step in listOf(state.expired(old), state.windowFailed(old), state.focusGained(old), state.focusLost(old))) assertEquals(Step.Stay, step)
        assertEquals(LauncherState.Phase.PREPARING, state.phase)
        state.focusGained(now)
        assertEquals(Step.Stay, state.focusLost(old))
        assertTrue(state.isActive)
    }

    @Test fun reopeningWithTheSameReadingIgnoresOldResults() {
        val old = openActive()
        type("settei")
        val r = state.takeWordsRequest()!!
        assertEquals(Step.Stay, state.enter())
        state.cancel()
        val now = openActive()
        type("settei")
        assertEquals(Step.Stay, state.words(old, r.search, listOf("設定")))
        assertEquals(emptyList<LauncherApp>(), state.found)
        // 今の回の結果が届いても、前の回の Enter では起動しない
        assertEquals(Step.Stay, state.words(now, state.takeWordsRequest()!!.search, listOf("設定")))
        assertEquals(listOf(settings), state.found)
        assertTrue(state.isOpen)
    }

    @Test fun heldEnterWaitsForFocusListAndWordsInAnyOrder() {
        val signals = listOf("focus", "list", "words")
        val orders = signals.flatMap { a -> (signals - a).flatMap { b -> listOf(listOf(a, b, (signals - a - b).single())) } }
        assertEquals(6, orders.size)
        // 名前だけなら「setteX」、語も使うと「設定」が先頭になる
        val other = app("MySettei")
        for (order in orders) {
            val s = state.open(null)
            type("settei")
            val r = state.takeWordsRequest()!!
            assertEquals(Step.Stay, state.enter())
            assertEquals("連打", Step.Stay, state.enter())
            val steps = order.map {
                when (it) {
                    "focus" -> state.focusGained(s)
                    "list" -> state.loaded(s, listOf(other, settings))
                    else -> state.words(s, r.search, listOf("設定"))
                }
            }
            assertEquals("$order", listOf(Step.Stay, Step.Stay, Step.Launch(settings)), steps)
            assertFalse(state.isOpen)
        }
    }

    @Test fun heldEnterWithoutResultsIsDropped() {
        val s = openActive()
        type("settei")
        val r = state.takeWordsRequest()!!
        state.enter()
        assertEquals(Step.Stay, state.words(s, r.search, emptyList()))
        assertTrue(state.isOpen)
        // 後で一覧が変わって合うものが出ても、起動しない
        assertEquals(Step.Stay, state.loaded(s, listOf(app("settei"))))
        assertTrue(state.isOpen)
    }

    @Test fun changingAnythingDropsTheHeldEnter() {
        for (change in listOf<() -> Unit>({ state.type('r') }, { state.backspace() }, { state.move(1) })) {
            val s = state.open(apps)
            type("ca")
            state.enter()
            change()
            state.loaded(s, apps)
            assertEquals(Step.Stay, state.focusGained(s))
            assertTrue(state.isOpen)
            state.cancel()
        }
    }

    @Test fun enterBeforeSeeingAnythingLaunchesNothing() {
        val s = state.open(null)
        assertEquals(Step.Stay, state.enter())
        state.focusGained(s)
        assertEquals(Step.Stay, state.enter())
        assertEquals(Step.Stay, state.loaded(s, apps))
        assertTrue(state.isOpen)
        assertEquals(Step.Launch(calendar), state.enter())
    }

    @Test fun keyRepeatOfEnterIsIgnored() {
        openActive()
        assertEquals(Step.Stay, state.enter(repeat = true))
        assertTrue(state.isOpen)
        assertClosed(Step.Launch(calendar), state.enter())
    }

    /** 準備中に「ca」→ Tab で Camera → Enter。フォーカスと一覧のどちらが先でも、Camera だけを起動する */
    @Test fun heldEnterKeepsTheAppChosenWhilePreparing() {
        for (focusFirst in listOf(true, false)) for (stays in listOf(true, false)) {
            val s = state.open(apps)
            type("ca")
            state.move(1)
            assertEquals(camera, state.selected)
            assertEquals(Step.Stay, state.enter())
            // 並びが変わるか、Camera が消える
            val list = if (stays) listOf(camera, app("Car"), calendar) else listOf(app("Car"), calendar)
            val steps = if (focusFirst) listOf(state.focusGained(s), state.loaded(s, list)) else listOf(state.loaded(s, list), state.focusGained(s))
            assertEquals("focusFirst=$focusFirst stays=$stays", listOf(Step.Stay, if (stays) Step.Launch(camera) else Step.Stay), steps)
            if (!stays) {
                assertNull(state.selected)
                assertEquals("消えたら、ほかのアプリも起動しない", Step.Stay, state.enter())
                state.cancel()
            }
            assertFalse(state.isOpen)
        }
    }

    /** 一覧がまだ無い間の Tab では選べないので、続く Enter で先頭を起動しない */
    @Test fun tabWithoutAListNeverFallsBackToTheFirstApp() {
        val s = state.open(null)
        type("ca")
        state.move(1)
        assertEquals(Step.Stay, state.enter())
        state.focusGained(s)
        assertEquals(Step.Stay, state.loaded(s, apps))
        assertNull(state.selected)
        assertEquals(Step.Stay, state.enter())
        // 出てきた結果から選べば起動できる
        state.move(1)
        assertEquals(calendar, state.selected)
        // 打ち直しても起動できる
        type("m")
        assertEquals(Step.Launch(camera), state.enter())
    }

    @Test fun chosenAppStaysChosenWhenTheListChanges() {
        val s = state.open(apps)
        state.focusGained(s)
        // 先頭に戻したときも、自分で選んだものとして追う
        state.move(1); state.move(-1)
        state.loaded(s, listOf(app("Aa")) + apps)
        assertEquals(calendar, state.selected)
        state.loaded(s, apps - calendar)
        assertNull(state.selected)
        assertEquals(Step.Stay, state.enter())
        state.move(-1)
        assertEquals(settings, state.selected)
        assertEquals(Step.Launch(settings), state.enter())
    }

    @Test fun neverLaunchesOnTheLockScreen() {
        openActive()
        locked = true
        assertClosed(Step.Close(), state.enter())
        val s = state.open(apps)
        state.focusGained(s)
        assertClosed(Step.Close(), tap(camera))
        locked = false
        val t = state.open(apps)
        assertEquals("準備中のタップは使わない", Step.Stay, tap(camera))
        state.focusGained(t)
        assertClosed(Step.Launch(camera), tap(camera))
    }

    /** 知らせの間のどこで Enter を連打しても、起動するのは 1 回だけで、そろった結果の先頭になる */
    @Test fun repeatedEnterWhileHeldNeverChangesTheApp() {
        val signals = listOf("focus", "list", "words")
        for (a in signals) for (b in signals - a) {
            val order = listOf(a, b, (signals - a - b).single())
            val s = state.open(null)
            type("settei")
            val r = state.takeWordsRequest()!!
            val steps = mutableListOf(state.enter())
            for (signal in order) {
                steps += when (signal) {
                    "focus" -> state.focusGained(s)
                    "list" -> state.loaded(s, listOf(app("MySettei"), settings))
                    else -> state.words(s, r.search, listOf("設定"))
                }
                steps += state.enter()
            }
            assertEquals("$order", listOf(Step.Launch(settings)), steps.filter { it != Step.Stay })
        }
    }

    /** フォーカスの喪失か外側のタップで閉じた後に、先に並んでいた結果が届いても起動しない */
    @Test fun resultsArrivingAfterClosingNeverLaunchTheHeldEnter() {
        for (byFocus in listOf(true, false)) {
            val s = state.open(null)
            state.focusGained(s)
            type("settei")
            val r = state.takeWordsRequest()!!
            assertEquals(Step.Stay, state.enter())
            assertClosed(Step.Close(), if (byFocus) state.focusLost(s) else state.cancel())
            assertEquals(Step.Stay, state.loaded(s, apps))
            assertEquals(Step.Stay, state.words(s, r.search, listOf("設定")))
            assertFalse(state.isOpen)
        }
    }

    @Test fun marksTheAppOnTheScreen() {
        val claude = LauncherApp("Claude", "com.claude/com.claude.Main")
        val dialer = LauncherApp("電話", "com.phone/com.phone.Dialer")
        val contacts = LauncherApp("連絡先", "com.phone/com.phone.Contacts")
        val other = LauncherApp("Claude 2", "com.claude2/com.claude.Main")
        val list = listOf(claude, dialer, contacts, other)
        fun marked(front: String?): List<LauncherApp> {
            val s = state.open(null, front)
            assertFalse("一覧がまだ無い", state.isFront(claude))
            state.loaded(s, list)
            state.focusGained(s)
            return list.filter(state::isFront).also { state.cancel() }
        }
        assertEquals(listOf(claude), marked("com.claude"))
        assertEquals("入口が 2 つあるアプリには付けない", emptyList<LauncherApp>(), marked("com.phone"))
        assertEquals(emptyList<LauncherApp>(), marked("com.home"))
        assertEquals(emptyList<LauncherApp>(), marked(null))
        // 絞り込んでも変わらず、起動もできる
        val s = state.open(list, "com.claude")
        state.focusGained(s)
        type("cl")
        assertEquals(listOf(true, false), state.found.map(state::isFront))
        assertClosed(Step.Launch(claude), state.enter())
        assertFalse(state.isFront(claude))
    }

    @Test fun staleTapsLaunchNothing() {
        val s = openActive()
        val first = state.search
        // 一覧が替わって消えたアプリ
        state.loaded(s, apps - camera)
        assertEquals(Step.Stay, state.pick(s, first, camera))
        // 残っているアプリは、並びが変わっても起動できる
        state.loaded(s, listOf(app("Aa")) + apps)
        // 打ち直す前の帯
        type("ca")
        assertEquals(Step.Stay, state.pick(s, first, camera))
        // 閉じて開き直す前の帯
        val last = state.search
        state.cancel()
        val now = openActive()
        assertEquals(Step.Stay, state.pick(s, last, camera))
        assertTrue(state.isActive)
        val shown = state.search
        state.loaded(now, listOf(app("Aa")) + apps)
        assertClosed(Step.Launch(camera), state.pick(now, shown, camera))
    }
}
