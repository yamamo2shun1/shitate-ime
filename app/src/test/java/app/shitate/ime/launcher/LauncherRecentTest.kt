package app.shitate.ime.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class LauncherRecentTest {
    private val apps = listOf("a", "b", "c", "d").map { LauncherApp(it, "p/$it") }
    private val installed = apps.map { it.id }.toSet()

    @Test fun recentAppsComeFirstAndTheRestKeepTheirOrder() {
        assertEquals(listOf("c", "a", "b", "d"), LauncherRecent.order(apps, listOf("p/c", "p/a")).map { it.label })
        assertEquals(apps, LauncherRecent.order(apps, emptyList()))
        // 消したアプリと、重なった行
        assertEquals(listOf("b", "a", "c", "d"), LauncherRecent.order(apps, listOf("p/gone", "p/b", "p/b")).map { it.label })
    }

    @Test fun launchedAppMovesToTheFront() {
        assertEquals(listOf("p/a"), LauncherRecent.add(emptyList(), "p/a", installed))
        assertEquals(listOf("p/b", "p/a", "p/c"), LauncherRecent.add(listOf("p/a", "p/b", "p/c"), "p/b", installed))
        // 書くときに、消したアプリを除く
        assertEquals(listOf("p/a", "p/c"), LauncherRecent.add(listOf("p/gone", "p/c"), "p/a", installed))
    }

    @Test fun onlyTheNewestAreKept() {
        val many = (1..30).map { "p/$it" }
        val list = many.fold(emptyList<String>()) { r, id -> LauncherRecent.add(r, id, many.toSet()) }
        assertEquals(LauncherRecent.MAX, list.size)
        assertEquals("p/30", list.first())
        assertEquals("p/11", list.last())
    }

    @Test fun survivesTheFile() {
        val list = listOf("com.a/com.a.Main", "com.b/.X")
        assertEquals(list, LauncherRecent.parse(LauncherRecent.serialize(list)))
        assertEquals(list, LauncherRecent.parse("\r\ncom.a/com.a.Main\r\nbroken\n/x\ny/\ncom.b/.X\ncom.a/com.a.Main\n"))
        assertEquals(emptyList<String>(), LauncherRecent.parse(""))
    }
}
