package app.shitate.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class AppThemeTest {
    @Test
    fun keysRoundTrip() {
        AppTheme.entries.forEach { assertEquals(it, AppTheme.fromKey(it.key)) }
    }

    @Test
    fun unknownOrMissingKeyFollowsSystem() {
        assertEquals(AppTheme.SYSTEM, AppTheme.fromKey(null))
        assertEquals(AppTheme.SYSTEM, AppTheme.fromKey("sepia"))
    }
}
